// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.i18n.uiText
import com.noamtu.jewishday.i18n.verbatim
import com.noamtu.jewishday.ui.components.InfoCard

/** Settings' "Learning texts": every commentary pack, grouped by what it comments on, with its state and a button. */
@Composable
fun LearningTextsCard(
    modifier: Modifier = Modifier,
    viewModel: LearningTextsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    InfoCard(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_learning_texts_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = uiText(R.string.learning_texts_used, sizeText(state.usedBytes)).resolve(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CommentaryCorpus.entries.forEach { corpus ->
            val rows = state.rows.filter { it.pack.corpus == corpus }
            if (rows.isEmpty()) return@forEach
            Text(
                text = stringResource(corpus.title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 16.dp, bottom = 4.dp)
                    .semantics { heading() },
            )
            rows.forEachIndexed { index, row ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PackRowView(
                    row = row,
                    onDownload = { viewModel.download(row.pack.id) },
                    onCancel = { viewModel.cancel(row.pack.id) },
                    onRemove = { viewModel.remove(row.pack.id) },
                )
            }
        }
    }
}

/** One pack: its name, size and licence, where it stands, and what can be done with it. */
@Composable
fun PackRowView(
    row: PackRow,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pack = row.pack
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(pack.nameText.resolve(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                text = uiText(R.string.learning_texts_details, sizeText(pack.bytes), verbatim(pack.licence)).resolve(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = CalendarText.CommentaryCredit(pack).asUiText().resolve(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (pack.nonCommercial) {
                Text(
                    text = uiText(R.string.learning_texts_non_commercial, verbatim(pack.licence)).resolve(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            when (val state = row.state) {
                is PackState.Downloading -> {
                    Text(
                        uiText(R.string.learning_texts_downloading, UiText.Number(state.percent)).resolve(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
                PackState.Installing -> Text(stringResource(R.string.learning_texts_installing), style = MaterialTheme.typography.bodySmall)
                PackState.Installed -> Text(
                    stringResource(if (row.bundled) R.string.learning_texts_bundled else R.string.learning_texts_installed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                is PackState.Failed -> Text(stringResource(state.reason.message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                PackState.NotInstalled -> Unit
            }
        }
        Spacer(Modifier.width(12.dp))
        // Buttons are controls: long-pressing them should not start selecting their words.
        DisableSelection {
            when (row.state) {
                is PackState.Downloading -> TextButton(onClick = onCancel) { Text(stringResource(R.string.learning_texts_cancel)) }
                PackState.Installing -> Unit
                // A pack built into a test build stays: it would only be unpacked again.
                PackState.Installed -> if (!row.bundled) TextButton(onClick = onRemove) { Text(stringResource(R.string.learning_texts_remove)) }
                PackState.NotInstalled, is PackState.Failed ->
                    OutlinedButton(onClick = onDownload) { Text(stringResource(R.string.learning_texts_download)) }
            }
        }
    }
}
