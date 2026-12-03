// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.model

import androidx.compose.runtime.Immutable
import kotlin.math.abs

/**
 * Pure, testable quality reduction for the prayer compass.
 *
 * Only objective platform signals are used: Android's sensor accuracy status and the fused
 * source's own heading-error estimate. Magnetic conditions are left to Android's calibration and
 * accuracy reporting rather than inferred from raw field magnitude.
 */

// SensorManager.SENSOR_STATUS_* values (stable public API constants), mirrored here so this
// file stays JVM-pure. NO_CONTACT = -1, UNRELIABLE = 0, LOW = 1, MEDIUM = 2, HIGH = 3.
internal const val SensorStatusNoContact = -1
internal const val SensorStatusUnreliable = 0
internal const val SensorStatusAccuracyLow = 1
internal const val SensorStatusAccuracyMedium = 2
internal const val SensorStatusAccuracyHigh = 3

/** Human-readable form of a SENSOR_STATUS_* value for the developer diagnostics overlay. */
public fun sensorStatusLabel(status: Int?): String = when (status) {
    null -> "—"
    SensorStatusNoContact -> "No contact (-1)"
    SensorStatusUnreliable -> "Unreliable (0)"
    SensorStatusAccuracyLow -> "Low (1)"
    SensorStatusAccuracyMedium -> "Medium (2)"
    SensorStatusAccuracyHigh -> "High (3)"
    else -> "Unknown ($status)"
}

/**
 * A read-only snapshot of the compass pipeline internals, populated only while the hidden
 * developer "monitor compass" switch is on. Everything here is what the app actually reads from
 * the Android sensors and derives — the active source, each sensor's reported accuracy status and
 * delivery rate, the fused heading-error estimate, the raw vs. declination-corrected heading, and
 * the quality verdict that drives the needle. It exists purely for on-device diagnosis.
 */
@Immutable
public data class CompassDiagnostics(
    val activeSource: String,
    /** SENSOR_STATUS_* of the fused rotation-vector source, or null when not the active source. */
    val fusedStatus: Int?,
    val accelerometerStatus: Int?,
    val magnetometerStatus: Int?,
    /** Fused source's own heading-error estimate (values[4]), in degrees; NaN when unreported. */
    val headingErrorDegrees: Float,
    /** Screen-relative magnetic heading before declination; null at an ambiguous attitude. */
    val magneticHeadingDegrees: Float?,
    /** Filtered, declination-corrected true heading; null before the first usable sample. */
    val trueHeadingDegrees: Float?,
    val declinationDegrees: Float,
    val fusedRateHz: Float,
    val accelerometerRateHz: Float,
    val magnetometerRateHz: Float,
    val needsCalibration: Boolean,
    val lowConfidence: Boolean,
    val unreliable: Boolean,
    /** Android's supplementary accuracy has not arrived yet, so the needle stays cautious. */
    val qualityPending: Boolean,
    /** Whether the streams are arriving and moving at all (see [CompassSignalWatch]). */
    val signal: CompassSignal,
)

/** Fused heading error (values[4]) above this suppresses directional guidance and alignment. */
internal const val LowConfidenceHeadingErrorDegrees = 10f

@Immutable
public data class CompassQuality(
    /** Android reports degraded accuracy, so show the figure-eight calibration hint. */
    val needsCalibration: Boolean,
    /** The platform says the data cannot be trusted at all — no directional claims. */
    val unreliableStatus: Boolean,
    /** The fused heading's own error estimate is too large for confident alignment. */
    val lowConfidence: Boolean,
)

/**
 * Reduces the platform quality signals to UI-facing flags.
 *
 * [primaryStatus] is the active fused-source accuracy, or the accelerometer in raw fallback;
 * [magnetometerStatus] is the raw/monitor magnetometer status. The worst known status wins: a LOW
 * magnetometer is a genuine
 * calibration signal even while gyro fusion keeps the fused status higher. Unknown (null) statuses
 * make no claim in either direction. [headingErrorDegrees] is the fused source's own error
 * estimate (rotation-vector values[4], in degrees; NaN when unreported) — it signals uncertainty,
 * not a calibration need, so it feeds a separate flag.
 */
public fun compassQuality(
    primaryStatus: Int?,
    magnetometerStatus: Int?,
    headingErrorDegrees: Float,
): CompassQuality {
    val worst = listOfNotNull(primaryStatus, magnetometerStatus).minOrNull()
    return CompassQuality(
        needsCalibration = worst != null && worst <= SensorStatusAccuracyLow,
        unreliableStatus = worst != null && worst <= SensorStatusUnreliable,
        lowConfidence = headingErrorDegrees.isFinite() &&
            headingErrorDegrees > LowConfidenceHeadingErrorDegrees,
    )
}

/** Both vectors used by the raw fallback must be present and recent in one elapsed-time domain. */
public fun sensorPairIsFresh(
    nowNanos: Long,
    firstSampleNanos: Long,
    secondSampleNanos: Long,
    maxAgeNanos: Long,
    maxSkewNanos: Long = maxAgeNanos,
): Boolean = firstSampleNanos > 0L && secondSampleNanos > 0L &&
    nowNanos >= firstSampleNanos && nowNanos >= secondSampleNanos &&
    nowNanos - firstSampleNanos <= maxAgeNanos &&
    nowNanos - secondSampleNanos <= maxAgeNanos &&
    abs(firstSampleNanos - secondSampleNanos) <= maxSkewNanos

/** Rejects callbacks that predate this registration, arrived stale, or repeat an old sample. */
public fun sensorEventIsCurrent(
    nowNanos: Long,
    eventTimestampNanos: Long,
    sourceStartedNanos: Long,
    previousTimestampNanos: Long,
    maxAgeNanos: Long,
): Boolean = sourceStartedNanos > 0L &&
    eventTimestampNanos >= sourceStartedNanos &&
    eventTimestampNanos > previousTimestampNanos &&
    nowNanos >= eventTimestampNanos &&
    nowNanos - eventTimestampNanos <= maxAgeNanos

/** Whether the compass hardware is delivering anything the needle could follow. */
public enum class CompassSignal {
    /** Readings are arriving and moving, or it is still too early to say otherwise. */
    Healthy,

    /** No heading-source event has arrived for [CompassSilentAfterMillis]. */
    Silent,

    /** The magnetometer keeps repeating one exact reading, so the heading cannot follow the phone. */
    Stuck,
}

/**
 * Long enough for the controller to try every source (each gets 2 s before failing over to the
 * next), short enough that a phone whose compass never answers is told so almost at once.
 */
public const val CompassSilentAfterMillis: Long = 6_000L

/**
 * A real magnetometer's noise changes its reading on nearly every sample, even lying still on a
 * table; five seconds of bit-identical vectors (25 samples at the 5 Hz monitor rate) is a frozen
 * driver or a fake sensor, not a quiet room.
 */
public const val CompassStuckAfterMillis: Long = 5_000L

/** At least this many identical samples, so a slow stream can't look stuck from a handful. */
internal const val CompassStuckMinimumSamples = 10

/** A stuck verdict needs the magnetometer to still be reporting; an older sample says nothing. */
internal const val CompassStuckSampleMaxAgeMillis = 2_000L

/**
 * Watches the compass streams for the two failures that otherwise look like a frozen needle: a
 * sensor that never (or no longer) delivers events, and one that delivers the same values forever.
 * Times are a monotonic clock in milliseconds. Every verdict is reversible: the first real event,
 * or the first changed magnetometer value, makes the signal [CompassSignal.Healthy] again.
 *
 * Mutable, so deliberately not `@Immutable`.
 */
public class CompassSignalWatch {
    private var startedMillis = Long.MIN_VALUE
    private var lastHeadingEventMillis = Long.MIN_VALUE
    private var lastMagnetometerMillis = Long.MIN_VALUE
    private var magnetometerUnchangedSinceMillis = Long.MIN_VALUE
    private var unchangedMagnetometerSamples = 0
    private var magnetometerUnreliable = false
    private val lastMagnetometer = FloatArray(3)

    /** Begins a new watch; nothing heard before this counts. */
    public fun start(nowMillis: Long) {
        startedMillis = nowMillis
        lastHeadingEventMillis = Long.MIN_VALUE
        lastMagnetometerMillis = Long.MIN_VALUE
        magnetometerUnchangedSinceMillis = Long.MIN_VALUE
        unchangedMagnetometerSamples = 0
        magnetometerUnreliable = false
    }

    /** An accepted event from whichever source drives the heading (fused vector or accel+mag). */
    public fun onHeadingEvent(nowMillis: Long) {
        lastHeadingEventMillis = nowMillis
    }

    /**
     * An accepted magnetometer sample. [status] is its SENSOR_STATUS_*: a magnet strong enough to
     * saturate the sensor also pins its reading, and Android flags that as UNRELIABLE — that case
     * keeps the "a magnet is interfering" warning rather than being called a broken sensor.
     */
    public fun onMagnetometerSample(nowMillis: Long, x: Float, y: Float, z: Float, status: Int) {
        magnetometerUnreliable = status <= SensorStatusUnreliable
        val unchanged = lastMagnetometerMillis != Long.MIN_VALUE &&
            x.toRawBits() == lastMagnetometer[0].toRawBits() &&
            y.toRawBits() == lastMagnetometer[1].toRawBits() &&
            z.toRawBits() == lastMagnetometer[2].toRawBits()
        if (unchanged) {
            unchangedMagnetometerSamples++
        } else {
            lastMagnetometer[0] = x
            lastMagnetometer[1] = y
            lastMagnetometer[2] = z
            magnetometerUnchangedSinceMillis = nowMillis
            unchangedMagnetometerSamples = 1
        }
        lastMagnetometerMillis = nowMillis
    }

    /** The verdict at [nowMillis]; [CompassSignal.Healthy] before [start]. */
    public fun signal(nowMillis: Long): CompassSignal {
        if (startedMillis == Long.MIN_VALUE) return CompassSignal.Healthy
        val lastHeard = maxOf(startedMillis, lastHeadingEventMillis)
        if (nowMillis - lastHeard >= CompassSilentAfterMillis) return CompassSignal.Silent
        val stuck = lastMagnetometerMillis != Long.MIN_VALUE &&
            !magnetometerUnreliable &&
            nowMillis - lastMagnetometerMillis <= CompassStuckSampleMaxAgeMillis &&
            unchangedMagnetometerSamples >= CompassStuckMinimumSamples &&
            lastMagnetometerMillis - magnetometerUnchangedSinceMillis >= CompassStuckAfterMillis
        return if (stuck) CompassSignal.Stuck else CompassSignal.Healthy
    }
}
