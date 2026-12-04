// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

import androidx.navigation.NavHostController
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.dafYomiDate
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import com.noamtu.jewishday.feature.reader.ReaderRoute
import java.time.LocalDate

/**
 * The key under which the page view leaves, on the reader's back-stack entry, the Gemara line tapped ("39b:3"), for the
 * reader to show that line.
 */
const val DafPageLineKey = "dafpage_line"

/**
 * Opens [page]'s daf in the reader, which reads the Daf Yomi by day: on the day of the running cycle that studies it,
 * with [line] (the tapped segment's address), if any, left for it under [DafPageLineKey]. Come from the reader on that very day,
 * it goes back there rather than opening a second reader over the page view.
 */
internal fun NavHostController.openDafInReader(page: ShasPage, line: String?, today: LocalDate = LocalDate.now()) {
    val date = dafYomiDate(page, today) ?: return
    val track = OfflineLearningTrack.DafYomiBavli
    val previous = previousBackStackEntry
    val cameFromIt = previous?.destination?.route == ReaderRoute.Pattern &&
        previous.arguments?.getString(ReaderRoute.TrackArg) == track.type.storageValue &&
        previous.arguments?.getString(ReaderRoute.DateArg) == date.toString()
    if (cameFromIt) {
        previous.savedStateHandle[DafPageLineKey] = line
        popBackStack()
    } else {
        navigate(ReaderRoute.of(track, date)) { launchSingleTop = true }
        currentBackStackEntry?.savedStateHandle?.set(DafPageLineKey, line)
    }
}
