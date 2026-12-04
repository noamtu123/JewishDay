// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

import androidx.navigation.NavHostController
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.dafYomiDate
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import com.noamtu.jewishday.feature.reader.ReaderRoute
import java.time.LocalDate

/**
 * Opens [page]'s daf in the reader, which reads the Daf Yomi by day: on the day of the running cycle that studies it.
 * Come from the reader on that very day, it goes back there rather than opening a second reader over the page view.
 */
internal fun NavHostController.openDafInReader(page: ShasPage, today: LocalDate = LocalDate.now()) {
    val date = dafYomiDate(page, today) ?: return
    val track = OfflineLearningTrack.DafYomiBavli
    val previous = previousBackStackEntry
    val cameFromIt = previous?.destination?.route == ReaderRoute.Pattern &&
        previous.arguments?.getString(ReaderRoute.TrackArg) == track.type.storageValue &&
        previous.arguments?.getString(ReaderRoute.DateArg) == date.toString()
    if (cameFromIt) {
        popBackStack()
    } else {
        navigate(ReaderRoute.of(track, date)) { launchSingleTop = true }
    }
}
