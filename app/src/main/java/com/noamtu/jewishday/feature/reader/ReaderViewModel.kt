// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.reader

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.model.DailyLearningType
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import com.noamtu.jewishday.core.reader.ReaderPortion
import com.noamtu.jewishday.core.reader.TextLibrary
import com.noamtu.jewishday.core.reader.readingPlan
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.title
import com.noamtu.jewishday.i18n.uiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The reader's route: one track's reading for one civil day. */
object ReaderRoute {
    const val Pattern = "reader/{track}/{date}"
    const val TrackArg = "track"
    const val DateArg = "date"

    fun of(track: OfflineLearningTrack, date: LocalDate): String = "reader/${track.type.storageValue}/$date"
}

/** Whether the day's text is still being read, is there, or is missing from the bundle. */
enum class ReaderLoad { Loading, Ready, Missing }

@Immutable
data class ReaderUiState(
    val track: OfflineLearningTrack,
    val date: LocalDate,
    val title: UiText,
    val reading: UiText,
    val hebrewDate: UiText,
    val load: ReaderLoad = ReaderLoad.Loading,
    val portion: ReaderPortion? = null,
    val showPoints: Boolean = true,
    val textScale: Float = 1f,
    // Where to open the list: the remembered place in this day's portion, or the top.
    val scroll: ReaderScroll? = null,
    val previousDay: LocalDate? = null,
    val nextDay: LocalDate? = null,
)

// How far to look for the next day with a reading (Tanakh Yomi rests on Shabbat and festivals).
private const val StepSearchDays = 14L

@HiltViewModel
class ReaderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val library: TextLibrary,
    private val preferences: ReaderPreferences,
    clock: Clock,
) : ViewModel() {
    private val track: OfflineLearningTrack = savedStateHandle.get<String>(ReaderRoute.TrackArg)
        ?.let { value -> OfflineLearningTrack.entries.firstOrNull { it.type == DailyLearningType.fromStorageValue(value) } }
        ?: OfflineLearningTrack.DafYomiBavli

    private val _state = MutableStateFlow(
        stateFor(
            savedStateHandle.get<String>(ReaderRoute.DateArg)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: LocalDate.now(clock),
        ),
    )
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private var loading: Job? = null

    init {
        load(_state.value.date)
    }

    private fun stateFor(date: LocalDate) = ReaderUiState(
        track = track,
        date = date,
        title = uiText(track.title),
        reading = track.readingText(date).asUiText(),
        hebrewDate = CalendarText.HebrewDate(date).asUiText(),
        showPoints = preferences.showPoints,
        textScale = preferences.textScale,
        scroll = preferences.scroll(track)?.takeIf { it.date == date },
    )

    private fun load(date: LocalDate) {
        loading?.cancel()
        _state.value = stateFor(date)
        loading = viewModelScope.launch {
            val (portion, previous, next) = withContext(Dispatchers.IO) {
                Triple(
                    readingPlan(track, date)?.let(library::portion),
                    nearestReadingDay(date, -1),
                    nearestReadingDay(date, 1),
                )
            }
            _state.update {
                it.copy(
                    load = if (portion == null) ReaderLoad.Missing else ReaderLoad.Ready,
                    portion = portion,
                    previousDay = previous,
                    nextDay = next,
                )
            }
        }
    }

    private fun nearestReadingDay(date: LocalDate, direction: Long): LocalDate? =
        (1..StepSearchDays).asSequence().map { date.plusDays(it * direction) }.firstOrNull { readingPlan(track, it) != null }

    fun showPreviousDay() {
        _state.value.previousDay?.let(::load)
    }

    fun showNextDay() {
        _state.value.nextDay?.let(::load)
    }

    fun setShowPoints(show: Boolean) {
        preferences.showPoints = show
        _state.update { it.copy(showPoints = show) }
    }

    fun setTextScale(scale: Float) {
        val clamped = scale.coerceIn(MinTextScale, MaxTextScale)
        if (clamped == _state.value.textScale) return
        _state.update { it.copy(textScale = clamped) }
    }

    /** The scale is written once a pinch or a step ends, not at every frame of it. */
    fun commitTextScale() {
        preferences.textScale = _state.value.textScale
    }

    fun saveScroll(date: LocalDate, item: Int, offset: Int) {
        if (date != _state.value.date) return
        preferences.saveScroll(track, ReaderScroll(date, item, offset))
    }
}

/** The reading as the zmanim screen's row names it. */
private fun OfflineLearningTrack.readingText(date: LocalDate): CalendarText = when (this) {
    OfflineLearningTrack.DafYomiBavli -> CalendarText.DafYomiBavli(date, inIsrael = false)
    OfflineLearningTrack.DafYomiYerushalmi -> CalendarText.DafYomiYerushalmi(date, inIsrael = false)
    OfflineLearningTrack.MishnahYomi -> CalendarText.MishnahYomi(date)
    OfflineLearningTrack.RambamYomi -> CalendarText.RambamYomi(date, 1)
    OfflineLearningTrack.RambamYomiThreeChapters -> CalendarText.RambamYomi(date, 3)
    OfflineLearningTrack.TehillimYomi -> CalendarText.TehillimYomi(date, inIsrael = false)
    OfflineLearningTrack.TanakhYomi -> CalendarText.TanakhYomi(date)
    OfflineLearningTrack.ShemiratHaLashon -> CalendarText.ShemiratHaLashon(date)
    OfflineLearningTrack.KitzurShulchanAruch -> CalendarText.KitzurShulchanAruch(date)
}
