// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

import android.util.Log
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
import com.noamtu.jewishday.core.reader.CommentaryLibrary
import com.noamtu.jewishday.core.reader.TextLibrary
import com.noamtu.jewishday.core.reader.TextStore
import com.noamtu.jewishday.feature.commentary.CommentaryPackStore
import com.noamtu.jewishday.feature.reader.AssetTextStore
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

/**
 * Whether an amud is still being gathered, is there, has no Gemara to show (Kinnim, Middot), or could not be set (a
 * fault in its data or its layout: the screen then offers Portal HaDaf HaYomi's page instead of closing the app).
 */
enum class DafPageLoad { Loading, Ready, Missing, Failed }

/** The page view's screen: the amud and its content, all of it built into the app. */
@Immutable
data class DafPageUiState(
    val page: ShasPage,
    val load: DafPageLoad = DafPageLoad.Loading,
    val content: DafPageContent? = null,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
)

@HiltViewModel
class DafPageViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val source: DafPageSource,
) : ViewModel() {
    private val page = MutableStateFlow(
        routedPage(savedStateHandle.get<String>(DafPageRoute.TractateArg), savedStateHandle.get<String>(DafPageRoute.AmudArg)),
    )

    val state: StateFlow<DafPageUiState> = page.map { page ->
        // An experimental screen: whatever goes wrong in gathering a page shows as that page's failure, and the next
        // amud is tried afresh.
        val content = try {
            source.content(page)
        } catch (failure: Exception) {
            Log.w(Tag, "Could not gather $page", failure)
            return@map DafPageUiState(page, load = DafPageLoad.Failed, hasPrevious = previousPage(page) != null, hasNext = nextPage(page) != null)
        }
        DafPageUiState(
            page = page,
            load = if (content == null) DafPageLoad.Missing else DafPageLoad.Ready,
            content = content,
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

    private companion object {
        const val Tag = "DafPage"
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DafPageModule {
    // The Gemara in the Vilna print's own wording is built in for every tractate (tools/learning-texts/vilna_wording.py),
    // in its own folder, so the reader's commentaries and their lists never see it.
    @Provides
    @Singleton
    fun provideDafPageSource(texts: TextLibrary, packs: CommentaryPackStore, store: TextStore, assets: AssetTextStore): DafPageSource =
        DafPageSource(texts, packs.library, store, CommentaryLibrary(WordingFolder(assets)))

    private class WordingFolder(private val assets: TextStore) : TextStore {
        override fun read(path: String): String? = assets.read("$Folder/$path")
        override fun bytes(path: String, offset: Long, length: Int): ByteArray? = assets.bytes("$Folder/$path", offset, length)
    }

    private const val Folder = "tzurat-hadaf/vilna-wording"
}
