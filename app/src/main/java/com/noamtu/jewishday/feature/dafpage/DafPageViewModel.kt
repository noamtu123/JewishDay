// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noamtu.jewishday.core.dafpage.Amud
import com.noamtu.jewishday.core.dafpage.DafPageContent
import com.noamtu.jewishday.core.dafpage.DafPageSource
import com.noamtu.jewishday.core.dafpage.InnerPacks
import com.noamtu.jewishday.core.dafpage.OuterPacks
import com.noamtu.jewishday.core.dafpage.PagePacks
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.VilnaShas
import com.noamtu.jewishday.core.dafpage.nextPage
import com.noamtu.jewishday.core.dafpage.previousPage
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.core.reader.TextLibrary
import com.noamtu.jewishday.core.reader.TextStore
import com.noamtu.jewishday.feature.commentary.CommentaryPackStore
import com.noamtu.jewishday.feature.commentary.PackState
import com.noamtu.jewishday.feature.commentary.canDownload
import com.noamtu.jewishday.feature.commentary.inProgress
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The experimental page view's route: one amud of one tractate ("dafpage/Berakhot/2a"). */
object DafPageRoute {
    const val Pattern = "dafpage/{tractate}/{amud}"
    const val TractateArg = "tractate"
    const val AmudArg = "amud"

    /** The route to [page]. The tractate goes by its English name, which has no slash. */
    fun of(page: ShasPage): String = "dafpage/${page.tractate.english}/${page.amud.key}"
}

/** Whether an amud is still being gathered, is there, or has no Gemara to show (Kinnim, Middot). */
enum class DafPageLoad { Loading, Ready, Missing }

/** The page view's screen: the amud, its content, and the page view's own packs not on the phone yet. */
@Immutable
data class DafPageUiState(
    val page: ShasPage,
    val load: DafPageLoad = DafPageLoad.Loading,
    val content: DafPageContent? = null,
    // Rashi or Tosafot (the page's columns) is not on the phone.
    val columnsMissing: Boolean = false,
    // The page's packs that can be downloaded now, and how many bytes they take.
    val downloadable: List<CommentaryPack> = emptyList(),
    val downloading: Boolean = false,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
)

@HiltViewModel
class DafPageViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val source: DafPageSource,
    private val packs: CommentaryPackStore,
) : ViewModel() {
    private val page = MutableStateFlow(
        run {
            val tractate = VilnaShas.firstOrNull { it.english == savedStateHandle.get<String>(DafPageRoute.TractateArg) } ?: VilnaShas.first()
            val amud = savedStateHandle.get<String>(DafPageRoute.AmudArg)?.let(Amud::parse)?.takeIf { it in tractate } ?: tractate.first
            ShasPage(tractate, amud)
        },
    )

    // The installed packs the page reads: a download finishing redraws it.
    private val pageStates = packs.states.map { states -> PagePacks.associate { it.id to (states[it.id] ?: PackState.NotInstalled) } }.distinctUntilChanged()

    val state: StateFlow<DafPageUiState> = combine(page, pageStates) { page, states ->
        val content = source.content(page)
        val installed = states.filterValues { it == PackState.Installed }.keys
        val ofPage = PagePacks.mapNotNull { packs.manifest.pack(it.id) }
        DafPageUiState(
            page = page,
            load = if (content == null) DafPageLoad.Missing else DafPageLoad.Ready,
            content = content,
            columnsMissing = InnerPacks.first().id !in installed || OuterPacks.first().id !in installed,
            downloadable = ofPage.filter { states[it.id]?.canDownload == true },
            downloading = ofPage.any { states[it.id]?.inProgress == true },
            hasPrevious = previousPage(page) != null,
            hasNext = nextPage(page) != null,
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DafPageUiState(page.value))

    fun showNext() {
        nextPage(page.value)?.let { page.value = it }
    }

    fun showPrevious() {
        previousPage(page.value)?.let { page.value = it }
    }

    /** Downloads the page's commentaries not on the phone yet: Rashi, Tosafot, and the margins'. */
    fun downloadPacks() {
        state.value.downloadable.forEach { packs.download(it.id) }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DafPageModule {
    @Provides
    @Singleton
    fun provideDafPageSource(texts: TextLibrary, packs: CommentaryPackStore, store: TextStore): DafPageSource =
        DafPageSource(texts, packs.library, store)
}
