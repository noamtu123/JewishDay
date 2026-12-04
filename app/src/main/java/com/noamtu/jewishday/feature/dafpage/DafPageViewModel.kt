// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noamtu.jewishday.core.dafpage.Amud
import com.noamtu.jewishday.core.dafpage.DafPageContent
import com.noamtu.jewishday.core.dafpage.DafPageSource
import com.noamtu.jewishday.core.dafpage.MarginPacks
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.VilnaShas
import com.noamtu.jewishday.core.dafpage.nextPage
import com.noamtu.jewishday.core.dafpage.previousPage
import com.noamtu.jewishday.core.dafpage.vilnaWordingPack
import com.noamtu.jewishday.core.reader.CommentaryManifest
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.core.reader.TextLibrary
import com.noamtu.jewishday.core.reader.TextStore
import com.noamtu.jewishday.di.ApplicationScope
import com.noamtu.jewishday.feature.commentary.CommentaryPackStore
import com.noamtu.jewishday.feature.commentary.CommentarySettings
import com.noamtu.jewishday.feature.commentary.PackDownloader
import com.noamtu.jewishday.feature.commentary.PackState
import com.noamtu.jewishday.feature.commentary.canDownload
import com.noamtu.jewishday.feature.commentary.inProgress
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

/**
 * Whether an amud is still being gathered, is there, has no Gemara to show (Kinnim, Middot), or could not be set (a
 * fault in its data or its layout: the screen then offers Portal HaDaf HaYomi's page instead of closing the app).
 */
enum class DafPageLoad { Loading, Ready, Missing, Failed }

/** The page view's screen: the amud, its content, and what of the page's own downloads is not on the phone yet. */
@Immutable
data class DafPageUiState(
    val page: ShasPage,
    val load: DafPageLoad = DafPageLoad.Loading,
    val content: DafPageContent? = null,
    // The bytes still to download for the page as printed: the margins' commentaries (Rashi and Tosafot are built in)
    // and the tractate's Gemara in the Vilna wording, 0 when all are here; and whether any is on its way.
    val missingBytes: Long = 0,
    val downloading: Boolean = false,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
)

@HiltViewModel
class DafPageViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val source: DafPageSource,
    private val packs: CommentaryPackStore,
    private val wording: VilnaWordingStore,
) : ViewModel() {
    private val page = MutableStateFlow(
        routedPage(savedStateHandle.get<String>(DafPageRoute.TractateArg), savedStateHandle.get<String>(DafPageRoute.AmudArg)),
    )

    // The margins' commentaries that are downloads (Rashi and Tosafot, and a few of the margins', come with the app).
    private val margins = MarginPacks.mapNotNull { packs.manifest.pack(it.id) }.filterNot { it.builtIn }.distinctBy { it.id }

    // A download finishing redraws the page.
    private val marginStates = packs.states.map { states -> margins.map { states[it.id] ?: PackState.NotInstalled } }.distinctUntilChanged()

    init {
        // Once the reader has fetched the print's wording, each tractate's (some 50-150 KB) follows as it is opened.
        viewModelScope.launch {
            combine(page, wording.packs.states) { page, states -> page to states }
                .catch { Log.w(Tag, "Stopped fetching the Vilna wording", it) }
                .collect { (page, states) ->
                    val id = wordingPack(page)?.id ?: return@collect
                    if (states[id]?.canDownload == true && states.values.any { it == PackState.Installed }) wording.packs.download(id)
                }
        }
    }

    val state: StateFlow<DafPageUiState> = combine(page, marginStates, wording.packs.states) { page, marginStates, wordingStates ->
        // An experimental screen: whatever goes wrong in gathering a page shows as that page's failure, and the next
        // amud is tried afresh.
        val content = try {
            source.content(page)
        } catch (failure: Exception) {
            Log.w(Tag, "Could not gather $page", failure)
            return@combine DafPageUiState(page, load = DafPageLoad.Failed, hasPrevious = previousPage(page) != null, hasNext = nextPage(page) != null)
        }
        val wordingPack = wordingPack(page)
        val missing = margins.zip(marginStates).filter { (_, state) -> state != PackState.Installed } +
            listOfNotNull(wordingPack?.let { it to (wordingStates[it.id] ?: PackState.NotInstalled) }).filter { (_, state) -> state != PackState.Installed }
        DafPageUiState(
            page = page,
            load = if (content == null) DafPageLoad.Missing else DafPageLoad.Ready,
            content = content,
            missingBytes = missing.sumOf { (pack, _) -> pack.bytes },
            downloading = missing.any { (_, state) -> state.inProgress },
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

    /** Downloads what the page lacks: the margins' commentaries, and the tractate's Gemara in the Vilna wording. */
    fun downloadPacks() {
        margins.filter { packs.stateOf(it).canDownload }.forEach { packs.download(it.id) }
        wordingPack(page.value)?.takeIf { wording.packs.stateOf(it).canDownload }?.let { wording.packs.download(it.id) }
    }

    private fun wordingPack(page: ShasPage): CommentaryPack? = page.tractate.book?.let { wording.packs.manifest.pack(vilnaWordingPack(it)) }

    private companion object {
        const val Tag = "DafPage"
    }
}

/**
 * The Gemara in the Vilna print's own wording, for the page view only: a download per tractate, listed in its own
 * manifest and kept in its own folder, so the reader's commentaries and their lists never see it.
 */
class VilnaWordingStore(val packs: CommentaryPackStore)

@Module
@InstallIn(SingletonComponent::class)
object DafPageModule {
    @Provides
    @Singleton
    fun provideDafPageSource(texts: TextLibrary, packs: CommentaryPackStore, store: TextStore, wording: VilnaWordingStore): DafPageSource =
        DafPageSource(texts, packs.library, store, wording.packs.library)

    @Provides
    @Singleton
    fun provideVilnaWordingStore(
        @ApplicationContext context: Context,
        downloader: PackDownloader,
        @ApplicationScope scope: CoroutineScope,
        settings: CommentarySettings,
    ): VilnaWordingStore {
        // A manifest the app cannot read (a test guards against one) costs the page its print wording, not the app.
        val manifest = try {
            CommentaryManifest.parse(context.assets.open(WordingManifest).bufferedReader().use { it.readText() })
        } catch (failure: Exception) {
            Log.w("DafPage", "Could not read $WordingManifest", failure)
            CommentaryManifest(baseUrl = "", packs = emptyList())
        }
        return VilnaWordingStore(
            CommentaryPackStore(
                manifest = manifest,
                // Not backed up: downloads, fetched again on a new phone.
                root = File(context.noBackupFilesDir, "vilna-wording"),
                // Nothing of it is built in.
                builtIn = TextStore { null },
                downloader = downloader,
                scope = scope,
                io = Dispatchers.IO,
                // From the same place as the commentaries, the developer tools' own address included.
                baseUrl = { settings.baseUrlOverride.ifBlank { manifest.baseUrl }.let { if (it.endsWith("/")) it else "$it/" } },
            ),
        )
    }

    private const val WordingManifest = "tzurat-hadaf/vilna-wording.tsv"
}
