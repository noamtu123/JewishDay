// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.CommentaryPack
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** One pack as Settings lists it. */
@Immutable
data class PackRow(val pack: CommentaryPack, val state: PackState)

/** Everything Settings shows of the packs: each one's state, and the space the installed ones take. */
@Immutable
data class LearningTextsUiState(val rows: List<PackRow> = emptyList(), val usedBytes: Long = 0)

@HiltViewModel
class LearningTextsViewModel @Inject constructor(private val store: CommentaryPackStore) : ViewModel() {
    val uiState: StateFlow<LearningTextsUiState> = combine(store.states, store.usedBytes) { states, used ->
        LearningTextsUiState(store.manifest.packs.map { PackRow(it, states[it.id] ?: PackState.NotInstalled) }, used)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LearningTextsUiState(store.manifest.packs.map { PackRow(it, PackState.NotInstalled) }))

    fun download(id: String) = store.download(id)

    fun cancel(id: String) = store.cancel(id)

    fun remove(id: String) = store.remove(id)

    /** Downloads every pack of [corpus] not on the phone yet; they go a few at a time. */
    fun downloadAll(corpus: CommentaryCorpus) = uiState.value.rows.forEach { row ->
        if (row.pack.corpus == corpus && row.state.canDownload) store.download(row.pack.id)
    }

    /** Stops every download of [corpus] under way or waiting. */
    fun cancelAll(corpus: CommentaryCorpus) = uiState.value.rows.forEach { row ->
        if (row.pack.corpus == corpus && row.state.inProgress) store.cancel(row.pack.id)
    }
}

/** Whether a pack in this state can be asked for: it is not on the phone, or its last try failed. */
val PackState.canDownload: Boolean get() = this == PackState.NotInstalled || this is PackState.Failed

/** Whether a pack is on its way: waiting its turn, downloading or being unpacked. */
val PackState.inProgress: Boolean get() = this == PackState.Queued || this is PackState.Downloading || this == PackState.Installing
