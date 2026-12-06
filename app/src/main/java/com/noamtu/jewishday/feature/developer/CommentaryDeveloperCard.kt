// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.developer

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.noamtu.jewishday.feature.commentary.CommentaryPackStore
import com.noamtu.jewishday.feature.commentary.CommentarySettings
import com.noamtu.jewishday.ui.components.InfoCard
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Developer tools for the commentary packs: where they are fetched from, and installing one from a file. */
@HiltViewModel
class CommentaryDeveloperViewModel @Inject constructor(
    private val store: CommentaryPackStore,
    private val settings: CommentarySettings,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val baseUrl: StateFlow<String> = settings.baseUrl

    private val _result = MutableStateFlow<String?>(null)
    val result: StateFlow<String?> = _result.asStateFlow()

    val releaseUrl: String get() = store.manifest.baseUrl

    fun setBaseUrl(url: String) {
        settings.baseUrlOverride = url
    }

    fun installFrom(uri: Uri) {
        viewModelScope.launch {
            _result.value = runCatching {
                val stream = requireNotNull(context.contentResolver.openInputStream(uri)) { "Could not open the file" }
                store.installFromStream(stream)?.let { "Installed $it" } ?: "Not one of the manifest's packs (its SHA-256 matches none)"
            }.getOrElse { "Failed: ${it.message}" }
        }
    }
}

// A pack address, short enough to read beside its label: a GitHub release by its tag ("texts-3"), anything else by its
// host and path, without the scheme.
internal fun shortAddress(url: String): String {
    val bare = url.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
    val release = Regex("^github\\.com/[^/]+/[^/]+/releases/download/([^/]+)$").find(bare)
    return release?.groupValues?.get(1) ?: bare
}

@Composable
internal fun CommentaryDeveloperCard(viewModel: CommentaryDeveloperViewModel = hiltViewModel()) {
    val baseUrl by viewModel.baseUrl.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::installFrom) }
    InfoCard(modifier = Modifier.fillMaxWidth()) {
        SectionTitle("Commentary packs")
        ValueRow(
            label = "Download from",
            value = if (baseUrl.isBlank()) "Release ${shortAddress(viewModel.releaseUrl)}" else shortAddress(baseUrl),
            onClick = { editing = true },
        )
        Spacer(Modifier.height(8.dp))
        // A pack built by tools/learning-texts/commentary.py, before it is published: it must match the manifest.
        OutlinedButton(onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream")) }) {
            Text("Install a pack from a file")
        }
        result?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
    if (editing) {
        var text by rememberSaveable { mutableStateOf(baseUrl) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Download commentary packs from") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "An https folder URL that holds the pack files (a test release of your own, say). " +
                            "Android refuses plain http: for files on the computer, install them from a file. " +
                            "Empty means the release:",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    // The release's full address, to copy.
                    SelectionContainer {
                        Text(viewModel.releaseUrl, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setBaseUrl(text)
                    editing = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }
}
