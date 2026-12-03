// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.mizrach

import com.noamtu.jewishday.core.model.CompassDiagnostics

/**
 * Screen-relative *true* heading (declination-corrected, display-rotation-corrected, filtered),
 * plus Android's quality signals about why the reading might not be trustworthy right now.
 */
data class CompassSensorState(
    val headingDegrees: Float? = null,
    /** Whether the phone has a compass that answers at all; see [CompassAvailability]. */
    val availability: CompassAvailability = CompassAvailability.Available,
    /** The platform reports the sensor needs recalibration. */
    val needsCalibration: Boolean = false,
    /** The fused heading's own error estimate is too large for confident alignment. */
    val lowConfidence: Boolean = false,
    /** The platform says the data cannot be trusted at all. */
    val unreliableStatus: Boolean = false,
    /** Supplementary Android accuracy has not arrived yet; remain visually cautious. */
    val qualityPending: Boolean = false,
    /** Live pipeline internals for the developer overlay; null unless monitoring is enabled. */
    val diagnostics: CompassDiagnostics? = null,
) {
    /** Anything that must block *confident* alignment (green needle, haptic). */
    val hasLowAccuracy: Boolean
        get() = unreliableStatus || needsCalibration || lowConfidence || qualityPending
}

/**
 * Whether a direction can be shown at all. Not a quality level: an uncalibrated or disturbed
 * compass is still [Available] and gets the calibration guidance instead.
 */
enum class CompassAvailability {
    Available,

    /** No rotation-vector source and no accelerometer+magnetometer pair. */
    NoSensor,

    /** The hardware exists but sends nothing, or one frozen reading (see `CompassSignalWatch`). */
    NotResponding,
}
