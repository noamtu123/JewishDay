// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.reader

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.model.DailyLearningType
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.CommentaryNote
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.core.reader.CommentaryRef
import com.noamtu.jewishday.core.reader.PackTier
import com.noamtu.jewishday.core.reader.ReaderBlock
import com.noamtu.jewishday.core.reader.ReaderPortion
import com.noamtu.jewishday.core.reader.TextBook
import com.noamtu.jewishday.core.reader.TextLibrary
import com.noamtu.jewishday.core.reader.readingPlan
import com.noamtu.jewishday.feature.commentary.CommentaryPackStore
import com.noamtu.jewishday.feature.commentary.CorpusRow
import com.noamtu.jewishday.feature.commentary.PackState
import com.noamtu.jewishday.feature.commentary.canDownload
import com.noamtu.jewishday.feature.commentary.corpusRows
import com.noamtu.jewishday.feature.commentary.inProgress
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The reader's route: one track's reading for one civil day, and optionally the [line] to open it at — a segment's
 * address in its book, as [ReaderBlock.Segment.address] gives it ("2a:5" in the Bavli), the first line of the portion
 * with that address. The reader opens with that line at the top and lights it for a moment; without one, where the
 * reader last left the day.
 */
object ReaderRoute {
    const val Pattern = "reader/{track}/{date}?line={line}"
    const val TrackArg = "track"
    const val DateArg = "date"
    const val LineArg = "line"

    fun of(track: OfflineLearningTrack, date: LocalDate, line: String? = null): String =
        "reader/${track.type.storageValue}/$date" + (line?.let { "?line=${Uri.encode(it)}" } ?: "")
}

/** One commentary in the sheet: the pack, and its comments on the line and on the line's whole amud or chapter. */
@Immutable
data class SheetSource(
    val pack: CommentaryPack,
    val comments: List<String>,
    val sectionComments: List<String> = emptyList(),
    // One short line on the name printed over it, where that is not sure.
    val note: CommentaryNote? = null,
)

/**
 * The sheet of a tapped line, or of a book's introduction: where its texts are filed, the book whose introduction it
 * is (null for a line), the commentaries on the phone that have something there, and the text's download of the
 * others ([more]: its commentaries by tier, to get the rest).
 */
@Immutable
data class CommentarySheet(
    val ref: CommentaryRef,
    val introducing: TextBook?,
    val sources: List<SheetSource>,
    val more: CorpusRow? = null,
)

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
    val lineSpacing: LineSpacing = LineSpacing.Normal,
    // Where to open the list: the remembered place in this day's portion, or the top.
    val scroll: ReaderScroll? = null,
    // The line the reader was opened at (see ReaderRoute), until it has been shown.
    val line: String? = null,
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
    private val packs: CommentaryPackStore,
    clock: Clock,
) : ViewModel() {
    private val track: OfflineLearningTrack = savedStateHandle.get<String>(ReaderRoute.TrackArg)
        ?.let { value -> OfflineLearningTrack.entries.firstOrNull { it.type == DailyLearningType.fromStorageValue(value) } }
        ?: OfflineLearningTrack.DafYomiBavli

    // The line asked for in the route: it belongs to the day the reader opens on, and is shown once.
    private var line: String? = savedStateHandle.get<String>(ReaderRoute.LineArg)

    private val _state = MutableStateFlow(
        stateFor(
            savedStateHandle.get<String>(ReaderRoute.DateArg)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: LocalDate.now(clock),
        ),
    )
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private var loading: Job? = null

    /** The lines of this portion that have commentary on the phone on the line itself: they carry a quiet mark. */
    val commented: StateFlow<Set<CommentaryRef>> = combine(_state, packs.states) { state, bundleStates ->
        val refs = state.portion?.blocks.orEmpty().mapNotNull { (it as? ReaderBlock.Segment)?.commentary }
        refs.filterTo(mutableSetOf()) { ref ->
            packs.manifest.packsFor(ref.corpus).any { pack ->
                packs.stateOf(pack, bundleStates) == PackState.Installed && packs.library.book(pack.id, ref.book)?.index?.lines(ref.address) != null
            }
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * The lines of this portion a tap opens: some commentary on the phone has something on the line or on its whole
     * amud or chapter. A tap on any other line does nothing.
     */
    val tappable: StateFlow<Set<CommentaryRef>> = combine(_state, packs.states) { state, bundleStates ->
        val refs = state.portion?.blocks.orEmpty().mapNotNull { (it as? ReaderBlock.Segment)?.commentary }
        val installed = { corpus: CommentaryCorpus ->
            packs.manifest.packsFor(corpus).filter { packs.stateOf(it, bundleStates) == PackState.Installed }
        }
        refs.filterTo(mutableSetOf()) { ref ->
            installed(ref.corpus).any { pack ->
                val index = packs.library.book(pack.id, ref.book)?.index
                index != null && (index.lines(ref.address) != null || ref.section?.let(index::lines) != null)
            }
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * The books beginning in this portion whose introduction can be opened: there is a pack of introductions to their
     * corpus, and it is either still to download or has one for the book.
     */
    val introduced: StateFlow<Set<CommentaryRef>> = combine(_state, packs.states) { state, bundleStates ->
        val refs = state.portion?.blocks.orEmpty().mapNotNull { (it as? ReaderBlock.Introduction)?.ref }
        refs.filterTo(mutableSetOf()) { ref ->
            packs.manifest.introductionsFor(ref.corpus).any { pack ->
                packs.stateOf(pack, bundleStates) != PackState.Installed || packs.library.book(pack.id, ref.book)?.index?.lines(ref.address) != null
            }
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val opened = MutableStateFlow<Opened?>(null)

    /** What a sheet is open on: a line's commentary, or a book's introduction. */
    private data class Opened(val ref: CommentaryRef, val introducing: TextBook?)

    /** The sheet open now (a line's commentary, or a book's introduction), or null when none is. */
    val commentary: StateFlow<CommentarySheet?> = combine(opened, packs.states) { open, bundleStates ->
        val ref = open?.ref ?: return@combine null
        val candidates = if (open.introducing != null) packs.manifest.introductionsFor(ref.corpus) else packs.manifest.packsFor(ref.corpus)
        val sources = candidates.filter { packs.stateOf(it, bundleStates) == PackState.Installed }.map { pack ->
            SheetSource(
                pack = pack,
                comments = packs.library.comments(pack.id, ref),
                sectionComments = if (open.introducing == null) packs.library.sectionComments(pack.id, ref) else emptyList(),
                note = packs.library.note(pack.id, ref),
            )
        }.filter { it.comments.isNotEmpty() || it.sectionComments.isNotEmpty() }
        val more = corpusRows(packs.manifest) { packs.stateOf(it, bundleStates) }.firstOrNull { it.corpus == ref.corpus }
        CommentarySheet(ref, open.introducing, sources, more)
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun openCommentary(line: ReaderBlock.Segment) {
        line.commentary?.let { opened.value = Opened(it, introducing = null) }
    }

    fun openIntroduction(introduction: ReaderBlock.Introduction) {
        opened.value = Opened(introduction.ref, introducing = introduction.book)
    }

    fun closeCommentary() {
        opened.value = null
    }

    /** Downloads the open sheet's text's simple pack: each of its commentaries not on the phone yet. */
    fun downloadPack() {
        commentary.value?.more?.pack(PackTier.Simple)?.filter { it.state.canDownload }?.forEach { packs.download(it.pack.id) }
    }

    /** Stops the simple pack's downloads under way or waiting. */
    fun cancelPack() {
        commentary.value?.more?.pack(PackTier.Simple)?.filter { it.state.inProgress }?.forEach { packs.cancel(it.pack.id) }
    }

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
        lineSpacing = preferences.lineSpacing,
        scroll = preferences.scroll(track)?.takeIf { it.date == date },
        line = line,
    )

    /** The line the reader was opened at has been shown: going on, the reader keeps its own place. */
    fun lineShown() {
        line = null
        _state.update { it.copy(line = null) }
    }

    private fun load(date: LocalDate) {
        if (date != _state.value.date) line = null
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

    /** Remembers how much room to leave between lines and verses, for the text and the sheet. */
    fun setLineSpacing(spacing: LineSpacing) {
        preferences.lineSpacing = spacing
        _state.update { it.copy(lineSpacing = spacing) }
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
