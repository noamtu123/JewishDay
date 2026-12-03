// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noamtu.jewishday.core.reader.CommentaryBundle
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.CommentaryManifest
import com.noamtu.jewishday.core.reader.CommentaryPack
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** A corpus's one download as the lists show it: where it stands, and the commentaries in it and built in. */
@Immutable
data class BundleRow(
    val bundle: CommentaryBundle,
    val state: PackState,
    val contents: List<CommentaryPack>,
    val builtIn: List<CommentaryPack>,
)

/** Everything the Learning texts screen shows: each corpus's download, and the space the installed ones take. */
@Immutable
data class LearningTextsUiState(val rows: List<BundleRow> = emptyList(), val usedBytes: Long = 0) {
    val installed: Int get() = rows.count { it.state == PackState.Installed }
}

/** The rows of [manifest]'s downloads, in the order of the corpora. */
fun bundleRows(manifest: CommentaryManifest, states: Map<String, PackState>): List<BundleRow> =
    CommentaryCorpus.entries.mapNotNull { corpus ->
        manifest.bundleFor(corpus)?.let { bundle ->
            BundleRow(
                bundle = bundle,
                state = states[bundle.id] ?: PackState.NotInstalled,
                contents = manifest.packsIn(bundle),
                builtIn = manifest.packs.filter { it.corpus == corpus && it.builtIn },
            )
        }
    }

@HiltViewModel
class LearningTextsViewModel @Inject constructor(private val store: CommentaryPackStore) : ViewModel() {
    val uiState: StateFlow<LearningTextsUiState> = combine(store.states, store.usedBytes) { states, used ->
        LearningTextsUiState(bundleRows(store.manifest, states), used)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LearningTextsUiState(bundleRows(store.manifest, store.states.value)))

    /** The built-in commentaries, for the credits. */
    val builtIn: List<CommentaryPack> get() = store.manifest.packs.filter { it.builtIn }

    fun download(id: String) = store.download(id)

    fun cancel(id: String) = store.cancel(id)

    fun remove(id: String) = store.remove(id)
}

/** Whether a download in this state can be asked for: it is not on the phone, or its last try failed. */
val PackState.canDownload: Boolean get() = this == PackState.NotInstalled || this is PackState.Failed

/** Whether a download is on its way: waiting its turn, downloading or being unpacked. */
val PackState.inProgress: Boolean get() = this == PackState.Queued || this is PackState.Downloading || this == PackState.Installing
