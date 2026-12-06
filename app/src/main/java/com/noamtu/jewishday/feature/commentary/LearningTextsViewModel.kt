// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.CommentaryManifest
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.core.reader.PackTier
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** One downloadable commentary as the lists show it. */
@Immutable
data class CommentaryRow(val pack: CommentaryPack, val state: PackState)

/**
 * A corpus's commentaries, by tier: those built in and shown, those built in for the page (shown in the reader once
 * switched on), its simple pack, and the rest of its extended one.
 */
@Immutable
data class CorpusRow(
    val corpus: CommentaryCorpus,
    val builtIn: List<CommentaryPack>,
    val margin: List<CommentaryRow>,
    val simple: List<CommentaryRow>,
    val extended: List<CommentaryRow>,
) {
    val downloadable: List<CommentaryRow> get() = simple + extended

    /** How many of its downloadable commentaries are on the phone. */
    val installed: Int get() = downloadable.count { it.state == PackState.Installed }

    /** A pack's commentaries: the simple pack's, or the extended one's, which is all of them. */
    fun pack(tier: PackTier): List<CommentaryRow> = if (tier == PackTier.Simple) simple else downloadable

    /** What getting the rest of a pack takes. */
    fun missingBytes(tier: PackTier): Long = pack(tier).filter { it.state.canDownload }.sumOf { it.pack.bytes }

    fun packInstalled(tier: PackTier): Boolean = pack(tier).let { rows -> rows.isNotEmpty() && rows.all { it.state == PackState.Installed } }

    fun packInProgress(tier: PackTier): Boolean = pack(tier).any { it.state.inProgress }
}

/** Everything the Learning texts screen shows: each corpus's commentaries, and the space the downloaded ones take. */
@Immutable
data class LearningTextsUiState(val rows: List<CorpusRow> = emptyList(), val usedBytes: Long = 0) {
    val installed: Int get() = rows.sumOf { it.installed }
}

/** The rows of [manifest]'s corpora, in their order, each commentary's state from [stateOf]. */
fun corpusRows(manifest: CommentaryManifest, stateOf: (CommentaryPack) -> PackState): List<CorpusRow> =
    CommentaryCorpus.entries.map { corpus ->
        val rows = { tier: PackTier -> manifest.tier(corpus, tier).map { CommentaryRow(it, stateOf(it)) } }
        CorpusRow(
            corpus = corpus,
            builtIn = manifest.tier(corpus, PackTier.Basic),
            margin = rows(PackTier.Margin),
            simple = rows(PackTier.Simple),
            extended = rows(PackTier.Extended),
        )
    }

@HiltViewModel
class LearningTextsViewModel @Inject constructor(private val store: CommentaryPackStore) : ViewModel() {
    val uiState: StateFlow<LearningTextsUiState> = combine(store.states, store.usedBytes) { states, used ->
        LearningTextsUiState(corpusRows(store.manifest) { store.stateOf(it, states) }, used)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LearningTextsUiState(corpusRows(store.manifest) { store.stateOf(it) }))

    /** The built-in commentaries, for the credits. */
    val builtIn: List<CommentaryPack> get() = store.manifest.packs.filter { it.builtIn }

    fun download(id: String) = store.download(id)

    fun cancel(id: String) = store.cancel(id)

    fun remove(id: String) = store.remove(id)

    /** Shows a built-in work for the page in the reader too, or stops showing it. */
    fun show(id: String, shown: Boolean) = store.show(id, shown)

    /** Downloads [corpus]'s simple or extended pack: each of its commentaries not on the phone yet, a few at a time. */
    fun downloadPack(corpus: CommentaryCorpus, tier: PackTier) = packOf(corpus, tier).filter { it.state.canDownload }.forEach { store.download(it.pack.id) }

    /** Stops the pack's downloads under way or waiting. */
    fun cancelPack(corpus: CommentaryCorpus, tier: PackTier) = packOf(corpus, tier).filter { it.state.inProgress }.forEach { store.cancel(it.pack.id) }

    /** Removes the pack's commentaries, freeing their space. */
    fun removePack(corpus: CommentaryCorpus, tier: PackTier) =
        packOf(corpus, tier).filter { it.state == PackState.Installed }.forEach { store.remove(it.pack.id) }

    // From the store's states as they are now, not the screen's, which follow a moment later.
    private fun packOf(corpus: CommentaryCorpus, tier: PackTier) =
        corpusRows(store.manifest) { store.stateOf(it) }.first { it.corpus == corpus }.pack(tier)
}

/** Whether a commentary in this state can be asked for: it is not on the phone, or its last try failed. */
val PackState.canDownload: Boolean get() = this == PackState.NotInstalled || this is PackState.Failed

/** Whether a commentary is on its way: waiting its turn, downloading or being unpacked. */
val PackState.inProgress: Boolean get() = this == PackState.Queued || this is PackState.Downloading || this == PackState.Installing
