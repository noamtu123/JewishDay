// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class CompassSignalWatchTest {
    private val start = 10_000L

    private fun started() = CompassSignalWatch().apply { start(start) }

    /** Feeds a fused heading event every 20 ms and a magnetometer sample every 200 ms. */
    private fun CompassSignalWatch.feed(
        fromMillis: Long,
        untilMillis: Long,
        status: Int = SensorStatusAccuracyHigh,
        magnetometer: (Long) -> FloatArray,
    ) {
        var t = fromMillis
        while (t <= untilMillis) {
            onHeadingEvent(t)
            if ((t - fromMillis) % 200L == 0L) {
                val m = magnetometer(t)
                onMagnetometerSample(t, m[0], m[1], m[2], status)
            }
            t += 20L
        }
    }

    private fun noisy(t: Long) = floatArrayOf(20f + (t % 7) * 0.15f, -5f - (t % 3) * 0.15f, -40f)
    private val frozen: (Long) -> FloatArray = { floatArrayOf(20f, -5f, -40f) }

    @Test
    fun beforeStartNothingIsClaimed() {
        assertEquals(CompassSignal.Healthy, CompassSignalWatch().signal(1_000_000L))
    }

    @Test
    fun aStreamThatNeverArrivesBecomesSilentAfterTheTimeout() {
        val watch = started()
        assertEquals(CompassSignal.Healthy, watch.signal(start + CompassSilentAfterMillis - 1))
        assertEquals(CompassSignal.Silent, watch.signal(start + CompassSilentAfterMillis))
    }

    @Test
    fun aStreamThatStopsBecomesSilentAndRecoversOnTheNextEvent() {
        val watch = started()
        watch.feed(start, start + 3_000L, magnetometer = ::noisy)
        val lastEvent = start + 3_000L
        assertEquals(CompassSignal.Healthy, watch.signal(lastEvent + CompassSilentAfterMillis - 1))
        assertEquals(CompassSignal.Silent, watch.signal(lastEvent + CompassSilentAfterMillis))
        watch.onHeadingEvent(lastEvent + 20_000L)
        assertEquals(CompassSignal.Healthy, watch.signal(lastEvent + 20_000L))
    }

    @Test
    fun noisyReadingsStayHealthyIndefinitely() {
        val watch = started()
        watch.feed(start, start + 60_000L, magnetometer = ::noisy)
        assertEquals(CompassSignal.Healthy, watch.signal(start + 60_000L))
    }

    @Test
    fun constantMagnetometerReadingsAreStuckAfterTheTimeout() {
        val watch = started()
        watch.feed(start, start + CompassStuckAfterMillis - 200L, magnetometer = frozen)
        assertEquals(CompassSignal.Healthy, watch.signal(start + CompassStuckAfterMillis - 200L))
        watch.feed(start + CompassStuckAfterMillis, start + CompassStuckAfterMillis, magnetometer = frozen)
        assertEquals(CompassSignal.Stuck, watch.signal(start + CompassStuckAfterMillis))
    }

    @Test
    fun oneChangedReadingEndsStuck() {
        val watch = started()
        watch.feed(start, start + 8_000L, magnetometer = frozen)
        assertEquals(CompassSignal.Stuck, watch.signal(start + 8_000L))
        watch.onMagnetometerSample(start + 8_200L, 20.15f, -5f, -40f, SensorStatusAccuracyHigh)
        assertEquals(CompassSignal.Healthy, watch.signal(start + 8_200L))
    }

    @Test
    fun aSaturatedSensorFlaggedUnreliableIsNotCalledStuck() {
        // A strong magnet pins the reading too, but Android says UNRELIABLE; the magnet warning wins.
        val watch = started()
        watch.feed(start, start + 8_000L, status = SensorStatusUnreliable, magnetometer = frozen)
        assertEquals(CompassSignal.Healthy, watch.signal(start + 8_000L))
    }

    @Test
    fun tooFewIdenticalSamplesAreNotStuck() {
        // Two samples five seconds apart prove nothing about a frozen driver.
        val watch = started()
        watch.onHeadingEvent(start + 5_000L)
        watch.onMagnetometerSample(start, 20f, -5f, -40f, SensorStatusAccuracyHigh)
        watch.onMagnetometerSample(start + 5_000L, 20f, -5f, -40f, SensorStatusAccuracyHigh)
        assertEquals(CompassSignal.Healthy, watch.signal(start + 5_000L))
    }

    @Test
    fun aMagnetometerThatWentQuietSaysNothingAboutBeingStuck() {
        // The fused source keeps the heading alive; an old run of identical samples is not evidence.
        val watch = started()
        watch.feed(start, start + 6_000L, magnetometer = frozen)
        val later = start + 6_000L + CompassStuckSampleMaxAgeMillis + 1
        watch.onHeadingEvent(later)
        assertEquals(CompassSignal.Healthy, watch.signal(later))
    }

    @Test
    fun restartingForgetsEverything() {
        val watch = started()
        watch.feed(start, start + 8_000L, magnetometer = frozen)
        assertEquals(CompassSignal.Stuck, watch.signal(start + 8_000L))
        watch.start(start + 9_000L)
        assertEquals(CompassSignal.Healthy, watch.signal(start + 9_000L))
    }
}
