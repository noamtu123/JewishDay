// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noamtu.jewishday.core.dafpage.Amud
import com.noamtu.jewishday.core.dafpage.DafPageContent
import com.noamtu.jewishday.core.dafpage.DafPageSource
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.VilnaShas
import com.noamtu.jewishday.core.dafpage.nextPage
import com.noamtu.jewishday.core.dafpage.previousPage
import com.noamtu.jewishday.core.reader.CommentaryBundle
import com.noamtu.jewishday.core.reader.CommentaryCorpus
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

/** Portal HaDaf HaYomi's page of one amud, in the app's own window ("portal/Berakhot/2a"). */
object PortalRoute {
    const val Pattern = "portal/{${DafPageRoute.TractateArg}}/{${DafPageRoute.AmudArg}}"

    fun of(page: ShasPage): String = "portal/${page.tractate.english}/${page.amud.key}"
}

/** The page a route's arguments name: its tractate by English name and its amud ("2a"), else the Shas's first. */
fun routedPage(tractateArg: String?, amudArg: String?): ShasPage {
    val tractate = VilnaShas.firstOrNull { it.english == tractateArg } ?: VilnaShas.first()
    val amud = amudArg?.let(Amud::parse)?.takeIf { it in tractate } ?: tractate.first
    return ShasPage(tractate, amud)
}

/** Whether an amud is still being gathered, is there, or has no Gemara to show (Kinnim, Middot). */
enum class DafPageLoad { Loading, Ready, Missing }

/** The page view's screen: the amud, its content, and the page view's own packs not on the phone yet. */
@Immutable
data class DafPageUiState(
    val page: ShasPage,
    val load: DafPageLoad = DafPageLoad.Loading,
    val content: DafPageContent? = null,
    // The Bavli's download, which holds the margins' commentaries (Rashi and Tosafot are built in), when it is not on
    // the phone: what it is, and whether it is on its way.
    val marginsDownload: CommentaryBundle? = null,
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
        routedPage(savedStateHandle.get<String>(DafPageRoute.TractateArg), savedStateHandle.get<String>(DafPageRoute.AmudArg)),
    )

    // Rashi and Tosafot come with the app; the margins' commentaries are in the Bavli's one download. Its state
    // finishing redraws the page.
    private val bundle = packs.manifest.bundleFor(CommentaryCorpus.Bavli)
    private val bundleState = packs.states.map { states -> bundle?.let { states[it.id] } ?: PackState.NotInstalled }.distinctUntilChanged()

    val state: StateFlow<DafPageUiState> = combine(page, bundleState) { page, bundleState ->
        val content = source.content(page)
        DafPageUiState(
            page = page,
            load = if (content == null) DafPageLoad.Missing else DafPageLoad.Ready,
            content = content,
            marginsDownload = bundle?.takeIf { bundleState != PackState.Installed },
            downloading = bundleState.inProgress,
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

    /** Downloads the Bavli's commentaries, the margins' among them. */
    fun downloadPacks() {
        state.value.marginsDownload?.takeIf { packs.states.value[it.id]?.canDownload != false }?.let { packs.download(it.id) }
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
