// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.mizrach

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.noamtu.jewishday.core.model.CompassDiagnostics
import com.noamtu.jewishday.core.model.CompassMinimumHorizontalStrength
import com.noamtu.jewishday.core.model.CompassQuality
import com.noamtu.jewishday.core.model.CompassRecoverHorizontalStrength
import com.noamtu.jewishday.core.model.CompassSignal
import com.noamtu.jewishday.core.model.CompassSignalWatch
import com.noamtu.jewishday.core.model.HeadingFilter
import com.noamtu.jewishday.core.model.angularDistanceDegrees
import com.noamtu.jewishday.core.model.compassQuality
import com.noamtu.jewishday.core.model.isFiniteVector
import com.noamtu.jewishday.core.model.screenRelativeHeadingDegrees
import com.noamtu.jewishday.core.model.sensorEventIsCurrent
import com.noamtu.jewishday.core.model.sensorPairIsFresh
import com.noamtu.jewishday.core.model.trueHeadingDegrees
import kotlin.math.max
import kotlin.math.min

internal class CompassSensorController(
    private val sensorManager: SensorManager,
    private val displayRotationDegrees: Int,
    private val declinationDegrees: () -> Float,
    private val diagnosticsEnabled: Boolean,
    private val onState: (CompassSensorState) -> Unit,
) : SensorEventListener {
    private val rotationMatrix = FloatArray(9)
    private val rotationVector4 = FloatArray(4)
    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasGeomagnetic = false
    private var usingRotationVector = false
    private var rawFallbackActive = false
    private var hasMagnetometer = false

    private val filter = HeadingFilter()
    private val mainHandler = Handler(Looper.getMainLooper())

    // Outlives source switches on purpose: failover and retries restart the sources, but the
    // question "has this phone's compass said anything lately?" spans all of them.
    private val signalWatch = CompassSignalWatch()
    private var signal = CompassSignal.Healthy
    private val signalCheck = object : Runnable {
        override fun run() {
            if (stopped) return
            refreshSignal()
            mainHandler.postDelayed(this, SignalCheckIntervalMillis)
        }
    }

    private val staleTimeout = Runnable { invalidateHeading(clearQuality = true) }
    private val sourceFailoverTimeout = Runnable { failoverToNextSource() }
    private val sourceRetryTimeout = Runnable { retrySources() }
    private val initialQualityTimeout = Runnable {
        if (!waitingForInitialMagnetometerStatus) return@Runnable
        magnetometerSensor?.let { sensorManager.unregisterListener(this, it) }
        hasMagnetometer = false
        waitingForInitialMagnetometerStatus = false
        magnetometerStatus = null
        magnetometerStatusNanos = 0L
        publish()
    }
    private var requiredStrength = CompassMinimumHorizontalStrength
    private var lastUsableHeadingNanos = 0L
    private var sourceStartedNanos = 0L
    private var lastFusedSampleNanos = 0L
    private var lastAccelerometerSampleNanos = 0L
    private var lastMagnetometerSampleNanos = 0L
    private var lastHeadingSupportNanos = 0L
    private var gravitySampleNanos = 0L
    private var geomagneticSampleNanos = 0L
    private var fusedCandidates: List<Sensor> = emptyList()
    private var nextFusedCandidateIndex = 0
    private var accelerometerSensor: Sensor? = null
    private var magnetometerSensor: Sensor? = null
    private var activeFusedSensor: Sensor? = null
    private var rawFallbackAttempted = false
    private var waitingForInitialMagnetometerStatus = false
    private var stopped = false

    // null = the platform has made no claim yet. Read from every event, not only
    // onAccuracyChanged: the framework fires that callback only on *changes* against a cache
    // that defaults to UNRELIABLE, so an initially-unreliable sensor never triggers it.
    private var fusedStatus: Int? = null
    private var accelerometerStatus: Int? = null
    private var magnetometerStatus: Int? = null

    private var accelerometerStatusNanos = 0L
    private var magnetometerStatusNanos = 0L
    private var headingAccuracyDegrees = Float.NaN
    private var published = CompassSensorState()

    // Diagnostics only: accepted-event counts (for a delivery-rate estimate over the current
    // source's lifetime), the last raw magnetic heading, and a throttle so the live overlay
    // refreshes a few times a second instead of at the full sensor rate.
    private var fusedSampleCount = 0L
    private var accelerometerSampleCount = 0L
    private var magnetometerSampleCount = 0L
    private var lastMagneticHeadingDegrees: Float? = null
    private var lastDiagnosticsNanos = 0L

    fun start(): Boolean {
        // registerListener can fail even when the sensor object exists; try each fused source,
        // then the accel+mag pair, rather than waiting forever for events that never come.
        fusedCandidates = listOfNotNull(
            sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR),
            sensorManager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR),
        )
        accelerometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        stopped = false
        val hasViableHardware = fusedCandidates.isNotEmpty() ||
            (accelerometerSensor != null && magnetometerSensor != null)
        if (!hasViableHardware) return false
        signalWatch.start(SystemClock.elapsedRealtime())
        signal = CompassSignal.Healthy
        mainHandler.postDelayed(signalCheck, SignalCheckIntervalMillis)
        if (!startNextSource()) {
            mainHandler.postDelayed(sourceRetryTimeout, SourceRetryTimeoutMillis)
        }
        return true
    }

    fun stop() {
        stopped = true
        mainHandler.removeCallbacks(staleTimeout)
        mainHandler.removeCallbacks(sourceFailoverTimeout)
        mainHandler.removeCallbacks(sourceRetryTimeout)
        mainHandler.removeCallbacks(initialQualityTimeout)
        mainHandler.removeCallbacks(signalCheck)
        sensorManager.unregisterListener(this)
    }

    private fun startNextSource(): Boolean {
        mainHandler.removeCallbacks(staleTimeout)
        mainHandler.removeCallbacks(sourceFailoverTimeout)
        mainHandler.removeCallbacks(sourceRetryTimeout)
        mainHandler.removeCallbacks(initialQualityTimeout)
        sensorManager.unregisterListener(this)
        resetSourceState()

        while (nextFusedCandidateIndex < fusedCandidates.size) {
            val candidate = fusedCandidates[nextFusedCandidateIndex++]
            val registrationNanos = SystemClock.elapsedRealtimeNanos()
            if (sensorManager.registerListener(this, candidate, HeadingSamplingPeriodMicros)) {
                sourceStartedNanos = registrationNanos
                usingRotationVector = true
                activeFusedSensor = candidate
                hasMagnetometer = magnetometerSensor?.let {
                    sensorManager.registerListener(this, it, MonitorSamplingPeriodMicros)
                } == true
                if (hasMagnetometer) {
                    waitingForInitialMagnetometerStatus = true
                    mainHandler.postDelayed(initialQualityTimeout, InitialQualityWaitMillis)
                }
                armSourceTimeouts()
                return true
            }
        }

        if (rawFallbackAttempted) return false
        rawFallbackAttempted = true
        val accelerometer = accelerometerSensor ?: return false
        val magnetometer = magnetometerSensor ?: return false
        val registrationNanos = SystemClock.elapsedRealtimeNanos()
        val accelerometerRegistered =
            sensorManager.registerListener(this, accelerometer, HeadingSamplingPeriodMicros)
        val magnetometerRegistered = accelerometerRegistered &&
            sensorManager.registerListener(this, magnetometer, HeadingSamplingPeriodMicros)
        if (!magnetometerRegistered) {
            sensorManager.unregisterListener(this)
            return false
        }
        sourceStartedNanos = registrationNanos
        usingRotationVector = false
        rawFallbackActive = true
        hasMagnetometer = true
        armSourceTimeouts()
        return true
    }

    private fun resetSourceState() {
        usingRotationVector = false
        rawFallbackActive = false
        hasMagnetometer = false
        activeFusedSensor = null
        hasGravity = false
        hasGeomagnetic = false
        sourceStartedNanos = 0L
        lastFusedSampleNanos = 0L
        lastAccelerometerSampleNanos = 0L
        lastMagnetometerSampleNanos = 0L
        lastHeadingSupportNanos = 0L
        gravitySampleNanos = 0L
        geomagneticSampleNanos = 0L
        fusedStatus = null
        accelerometerStatus = null
        magnetometerStatus = null
        accelerometerStatusNanos = 0L
        magnetometerStatusNanos = 0L
        headingAccuracyDegrees = Float.NaN
        requiredStrength = CompassMinimumHorizontalStrength
        lastUsableHeadingNanos = 0L
        waitingForInitialMagnetometerStatus = false
        fusedSampleCount = 0L
        accelerometerSampleCount = 0L
        magnetometerSampleCount = 0L
        lastMagneticHeadingDegrees = null
        lastDiagnosticsNanos = 0L
        filter.reset()
        // Keep the availability verdict across the switch, so retrying a silent compass every few
        // seconds doesn't flash the normal dial back for a moment each time.
        published = CompassSensorState(availability = availability())
        onState(published)
    }

    private fun availability(): CompassAvailability =
        if (signal == CompassSignal.Healthy) CompassAvailability.Available else CompassAvailability.NotResponding

    /** Re-reads the watch's verdict and republishes only when it changed. */
    private fun refreshSignal() {
        val now = signalWatch.signal(SystemClock.elapsedRealtime())
        if (now == signal) return
        signal = now
        if (now != CompassSignal.Healthy) filter.reset()
        publish(forceHeadingNull = now != CompassSignal.Healthy)
    }

    private fun armSourceTimeouts() {
        mainHandler.postDelayed(staleTimeout, StaleHeadingTimeoutMillis)
        mainHandler.postDelayed(sourceFailoverTimeout, SourceFailoverTimeoutMillis)
    }

    private fun noteHeadingSourceEvent(supportTimestampNanos: Long) {
        signalWatch.onHeadingEvent(SystemClock.elapsedRealtime())
        if (signal != CompassSignal.Healthy) refreshSignal()
        val ageMillis = (
            (SystemClock.elapsedRealtimeNanos() - supportTimestampNanos)
                .coerceAtLeast(0L) / NanosPerMillisecond
            )
        mainHandler.removeCallbacks(sourceFailoverTimeout)
        mainHandler.postDelayed(
            sourceFailoverTimeout,
            (SourceFailoverTimeoutMillis - ageMillis).coerceAtLeast(0L),
        )
        mainHandler.removeCallbacks(staleTimeout)
        mainHandler.postDelayed(
            staleTimeout,
            (StaleHeadingTimeoutMillis - ageMillis).coerceAtLeast(0L),
        )
    }

    private fun failoverToNextSource() {
        if (stopped) return
        if (!startNextSource()) {
            // At least one source registered earlier in this cycle, so this is a runtime failure,
            // not proof that the device lacks compass hardware. Stay unavailable and retry.
            mainHandler.postDelayed(sourceRetryTimeout, SourceRetryTimeoutMillis)
        }
    }

    private fun retrySources() {
        if (stopped) return
        nextFusedCandidateIndex = 0
        rawFallbackAttempted = false
        if (!startNextSource()) {
            mainHandler.postDelayed(sourceRetryTimeout, SourceRetryTimeoutMillis)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (stopped) return
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR,
            Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR,
            -> {
                if (event.sensor !== activeFusedSensor) return
                val vectorLength = minOf(event.values.size, 4)
                if (vectorLength < 3 || !isFiniteVector(event.values, vectorLength)) return
                if (!acceptSensorEvent(event.timestamp, lastFusedSampleNanos)) return
                lastFusedSampleNanos = event.timestamp
                fusedSampleCount++
                // Some devices deliver 5 values; getRotationMatrixFromVector accepts only 3 or 4.
                if (event.values.size >= 4) {
                    event.values.copyInto(rotationVector4, endIndex = 4)
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, rotationVector4)
                } else {
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                }
                // values[4] is the OS's own estimated heading error in radians (-1 = unknown).
                headingAccuracyDegrees = event.values.getOrNull(4)
                    ?.takeIf { it.isFinite() && it >= 0f }
                    ?.let { Math.toDegrees(it.toDouble()).toFloat() }
                    ?: Float.NaN
                fusedStatus = event.accuracy
                updateHeading(event.timestamp, event.timestamp)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (!rawFallbackActive || !isFiniteVector(event.values)) return
                if (!acceptSensorEvent(event.timestamp, lastAccelerometerSampleNanos)) return
                lastAccelerometerSampleNanos = event.timestamp
                accelerometerSampleCount++
                accelerometerStatus = event.accuracy
                accelerometerStatusNanos = event.timestamp
                lowPassInto(event.values, gravity, seeded = hasGravity)
                hasGravity = true
                gravitySampleNanos = event.timestamp
                updateRawHeadingIfSupported()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                if (!hasMagnetometer || !isFiniteVector(event.values)) return
                if (!acceptSensorEvent(event.timestamp, lastMagnetometerSampleNanos)) return
                lastMagnetometerSampleNanos = event.timestamp
                magnetometerSampleCount++
                magnetometerStatus = event.accuracy
                magnetometerStatusNanos = event.timestamp
                signalWatch.onMagnetometerSample(
                    SystemClock.elapsedRealtime(),
                    event.values[0],
                    event.values[1],
                    event.values[2],
                    event.accuracy,
                )
                if (signal == CompassSignal.Stuck) refreshSignal()
                noteInitialMagnetometerStatus()
                if (!usingRotationVector) {
                    lowPassInto(event.values, geomagnetic, seeded = hasGeomagnetic)
                    hasGeomagnetic = true
                    geomagneticSampleNanos = event.timestamp
                    updateRawHeadingIfSupported()
                } else {
                    publishQualityOnly()
                }
            }
        }
    }

    // Accuracy is read from timestamped events. Untimestamped callbacks can arrive after a source
    // switch and must not revive an old generation's quality state.
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun updateHeading(timestampNanos: Long, supportTimestampNanos: Long) {
        if (supportTimestampNanos <= lastHeadingSupportNanos) return
        lastHeadingSupportNanos = supportTimestampNanos
        noteHeadingSourceEvent(supportTimestampNanos)

        val magnetic = screenRelativeHeadingDegrees(rotationMatrix, displayRotationDegrees, requiredStrength)
        lastMagneticHeadingDegrees = magnetic
        val declination = declinationDegrees()
        // Ambiguous-attitude hysteresis: after a null, demand a clearly valid reference before
        // resuming so noise at the singularity cannot flip the needle between opposite readings.
        requiredStrength =
            if (magnetic != null) CompassMinimumHorizontalStrength else CompassRecoverHorizontalStrength

        val quality = currentQuality()
        // Keep tracking degraded Android readings so the user still has a faded directional
        // reference. Quality suppresses alignment and turn claims; it does not hide the needle.
        if (magnetic != null && declination.isFinite()) {
            lastUsableHeadingNanos = timestampNanos
            filter.filter(trueHeadingDegrees(magnetic, declination), timestampNanos)
        } else {
            // Ambiguous attitude: hold the last heading briefly; a prolonged hold becomes
            // "unavailable" (filter reset), so recovery re-seeds instantly from the next sample.
            if (lastUsableHeadingNanos != 0L &&
                timestampNanos - lastUsableHeadingNanos > DegenerateHoldNanos
            ) {
                invalidateHeading(clearQuality = false)
                return
            }
        }
        publish(quality = quality)
    }

    /** Drops the heading so the next valid sample re-seeds instantly. */
    private fun invalidateHeading(clearQuality: Boolean) {
        filter.reset()
        if (clearQuality) {
            fusedStatus = null
            if (!usingRotationVector) {
                accelerometerStatus = null
                magnetometerStatus = null
            }
        }
        val quality = if (clearQuality) {
            compassQuality(null, null, Float.NaN)
        } else {
            currentQuality()
        }
        publish(quality = quality, forceHeadingNull = true)
    }

    private fun publishQualityOnly() {
        val quality = currentQuality()
        publish(quality = quality)
    }

    private fun publish(
        quality: CompassQuality = currentQuality(),
        forceHeadingNull: Boolean = false,
    ) {
        val filtered = filter.current
        val previousHeading = published.headingDegrees
        // Skip sub-visible needle movement so a resting compass doesn't redraw at sensor rate.
        val heading = when {
            forceHeadingNull || signal != CompassSignal.Healthy -> null
            filtered == null -> previousHeading
            previousHeading == null -> filtered
            angularDistanceDegrees(filtered, previousHeading) < PublishThresholdDegrees -> previousHeading
            else -> filtered
        }
        val state = CompassSensorState(
            headingDegrees = heading,
            availability = availability(),
            needsCalibration = quality.needsCalibration,
            lowConfidence = quality.lowConfidence,
            unreliableStatus = quality.unreliableStatus,
            qualityPending = waitingForInitialMagnetometerStatus,
            diagnostics = diagnosticsFor(quality, forceHeadingNull),
        )
        if (state != published) {
            published = state
            onState(state)
        }
    }

    /**
     * A diagnostics snapshot when monitoring is on, throttled to a few refreshes a second so the
     * overlay stays readable and doesn't recompose the screen at the full sensor rate. Reuses the
     * previously published snapshot between refreshes; null when monitoring is off.
     */
    private fun diagnosticsFor(quality: CompassQuality, forceRefresh: Boolean): CompassDiagnostics? {
        if (!diagnosticsEnabled) return null
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val previous = published.diagnostics
        if (previous != null && !forceRefresh &&
            nowNanos - lastDiagnosticsNanos < DiagnosticsRefreshIntervalNanos
        ) {
            return previous
        }
        lastDiagnosticsNanos = nowNanos
        val elapsedSeconds = (nowNanos - sourceStartedNanos).coerceAtLeast(0L) / 1e9
        fun rateHz(count: Long): Float =
            if (sourceStartedNanos > 0L && elapsedSeconds > 0.0) (count / elapsedSeconds).toFloat() else 0f
        return CompassDiagnostics(
            activeSource = activeSourceLabel(),
            fusedStatus = if (usingRotationVector) fusedStatus else null,
            accelerometerStatus = if (rawFallbackActive) accelerometerStatus else null,
            magnetometerStatus = magnetometerStatus,
            headingErrorDegrees = headingAccuracyDegrees,
            magneticHeadingDegrees = lastMagneticHeadingDegrees,
            trueHeadingDegrees = filter.current,
            declinationDegrees = declinationDegrees(),
            fusedRateHz = rateHz(fusedSampleCount),
            accelerometerRateHz = rateHz(accelerometerSampleCount),
            magnetometerRateHz = rateHz(magnetometerSampleCount),
            needsCalibration = quality.needsCalibration,
            lowConfidence = quality.lowConfidence,
            unreliable = quality.unreliableStatus,
            qualityPending = waitingForInitialMagnetometerStatus,
            signal = signal,
        )
    }

    private fun activeSourceLabel(): String = when {
        rawFallbackActive -> "Accelerometer + magnetometer"
        activeFusedSensor?.type == Sensor.TYPE_ROTATION_VECTOR -> "Rotation vector (fused)"
        activeFusedSensor?.type == Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> "Geomagnetic rotation vector"
        else -> "—"
    }

    /**
     * The platform's current quality verdict. The magnetometer monitor's status counts only
     * while fresh: if the monitor stalls after reporting LOW, its stale claim must not pin the
     * calibration warning while healthy fused events keep flowing (unknown makes no claim).
     */
    private fun currentQuality(): CompassQuality {
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val freshAccelerometerStatus = accelerometerStatus.takeIf {
            rawFallbackActive && statusIsFresh(nowNanos, accelerometerStatusNanos)
        }
        val freshMagnetometerStatus = magnetometerStatus.takeIf {
            hasMagnetometer && statusIsFresh(nowNanos, magnetometerStatusNanos)
        }
        return compassQuality(
            primaryStatus = if (usingRotationVector) fusedStatus else freshAccelerometerStatus,
            magnetometerStatus = freshMagnetometerStatus,
            headingErrorDegrees = headingAccuracyDegrees,
        )
    }

    private fun noteInitialMagnetometerStatus() {
        if (!waitingForInitialMagnetometerStatus) return
        waitingForInitialMagnetometerStatus = false
        mainHandler.removeCallbacks(initialQualityTimeout)
    }

    private fun acceptSensorEvent(timestampNanos: Long, previousTimestampNanos: Long): Boolean =
        sensorEventIsCurrent(
            nowNanos = SystemClock.elapsedRealtimeNanos(),
            eventTimestampNanos = timestampNanos,
            sourceStartedNanos = sourceStartedNanos,
            previousTimestampNanos = previousTimestampNanos,
            maxAgeNanos = MaximumSensorEventAgeNanos,
        )

    private fun updateRawHeadingIfSupported() {
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        if (!hasGravity || !hasGeomagnetic || !fallbackVectorsFresh(nowNanos) ||
            !SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)
        ) {
            publishQualityOnly()
            return
        }
        updateHeading(
            timestampNanos = max(gravitySampleNanos, geomagneticSampleNanos),
            supportTimestampNanos = min(gravitySampleNanos, geomagneticSampleNanos),
        )
    }

    private fun statusIsFresh(nowNanos: Long, statusTimestampNanos: Long): Boolean =
        statusTimestampNanos > 0L && nowNanos >= statusTimestampNanos &&
            nowNanos - statusTimestampNanos <= MagnetometerStatusFreshnessNanos

    private fun fallbackVectorsFresh(nowNanos: Long): Boolean =
        sensorPairIsFresh(
            nowNanos = nowNanos,
            firstSampleNanos = gravitySampleNanos,
            secondSampleNanos = geomagneticSampleNanos,
            maxAgeNanos = FallbackVectorFreshnessNanos,
            maxSkewNanos = FallbackVectorMaxSkewNanos,
        )

    private fun lowPassInto(values: FloatArray, output: FloatArray, seeded: Boolean) {
        // Re-seed on the first sample — or if the stored vector somehow went non-finite, since
        // low-passing can never pull it back from NaN.
        if (!seeded || !isFiniteVector(output)) {
            values.copyInto(output, endIndex = 3)
            return
        }
        repeat(3) { index ->
            output[index] += (values[index] - output[index]) * FallbackVectorAlpha
        }
    }

    private companion object {
        /** 50 Hz for the heading source: smooth needle, still cheap for a foreground screen. */
        const val HeadingSamplingPeriodMicros = 20_000

        /** 5 Hz is plenty for calibration-status monitoring. */
        const val MonitorSamplingPeriodMicros = 200_000

        const val PublishThresholdDegrees = 0.05f

        /**
         * How long a heading may survive without support before it stops being shown as live.
         * Sensors run at 50 Hz (20 Hz on slow devices), so a full second without a usable
         * sample means the stream stopped or the attitude stayed ambiguous — either way the
         * needle must not keep claiming a direction.
         */
        const val StaleHeadingTimeoutMillis = 1_000L
        const val SourceFailoverTimeoutMillis = 2_000L
        const val SourceRetryTimeoutMillis = 5_000L
        const val InitialQualityWaitMillis = 1_000L
        const val DegenerateHoldNanos = 1_000_000_000L
        const val NanosPerMillisecond = 1_000_000L

        /** How often the silent/stuck verdict is re-read while no event would trigger it. */
        const val SignalCheckIntervalMillis = 500L

        /** ~15 monitor periods at 5 Hz; a status older than this is treated as unknown. */
        const val MagnetometerStatusFreshnessNanos = 3_000_000_000L
        const val FallbackVectorFreshnessNanos = 1_000_000_000L
        const val FallbackVectorMaxSkewNanos = 200_000_000L
        const val MaximumSensorEventAgeNanos = 500_000_000L

        /** ~4 Hz refresh for the developer diagnostics overlay; readable without churning compose. */
        const val DiagnosticsRefreshIntervalNanos = 250_000_000L

        /** Mild pre-smoothing for the raw accel/mag fallback; HeadingFilter does the real work. */
        const val FallbackVectorAlpha = 0.5f
    }
}
