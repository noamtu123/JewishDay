// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.i18n.AppLocales
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.i18n.uiText
import com.noamtu.jewishday.i18n.verbatim
import com.noamtu.jewishday.ui.components.InfoCard

/**
 * Settings' "Learning texts": the space the packs take, then one group per body of text, closed until opened, each
 * listing its commentaries (the most-learned first) with a way to get them all at once.
 */
@Composable
fun LearningTextsCard(
    modifier: Modifier = Modifier,
    viewModel: LearningTextsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(emptySet<String>()) }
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
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(top = 12.dp))
            PackGroup(
                corpus = corpus,
                rows = rows,
                expanded = corpus.id in open,
                onToggle = { open = if (corpus.id in open) open - corpus.id else open + corpus.id },
                actions = PackActions(viewModel::download, viewModel::cancel, viewModel::remove),
                onDownloadAll = { viewModel.downloadAll(corpus) },
                onCancelAll = { viewModel.cancelAll(corpus) },
            )
        }
    }
}

/** What can be done with one pack in a list. */
class PackActions(val download: (String) -> Unit, val cancel: (String) -> Unit, val remove: (String) -> Unit)

/** One body of text's packs: a header that opens and closes the list, and, once open, the packs. */
@Composable
fun PackGroup(
    corpus: CommentaryCorpus,
    rows: List<PackRow>,
    expanded: Boolean,
    onToggle: () -> Unit,
    actions: PackActions,
    onDownloadAll: () -> Unit,
    onCancelAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val installed = rows.count { it.state == PackState.Installed }
    Column(modifier = modifier.fillMaxWidth()) {
        GroupHeader(
            title = stringResource(corpus.title),
            subtitle = if (installed == 0) {
                pluralStringResource(R.plurals.learning_texts_count, rows.size, rows.size)
            } else {
                pluralStringResource(R.plurals.learning_texts_count_installed, rows.size, rows.size, installed)
            },
            expanded = expanded,
            onToggle = onToggle,
        )
        if (expanded) {
            PackList(rows = rows, actions = actions, onDownloadAll = onDownloadAll, onCancelAll = onCancelAll)
        }
    }
}

/** The heading of a group that opens and closes: its title, a line under it, and an arrow that turns. */
@Composable
fun GroupHeader(title: String, subtitle: String, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val expandedText = stringResource(R.string.learning_texts_expanded)
    val collapsedText = stringResource(R.string.learning_texts_collapsed)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(vertical = 12.dp)
            .semantics { stateDescription = if (expanded) expandedText else collapsedText },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() },
            )
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            imageVector = ImageVector.vectorResource(R.drawable.ic_expand_more),
            // The row says what it is and whether it is open.
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.rotate(if (expanded) 180f else 0f),
        )
    }
}

/** A group's packs, the most-learned first and the rest by name, under a button to get (or stop getting) them all. */
@Composable
fun PackList(
    rows: List<PackRow>,
    actions: PackActions,
    onDownloadAll: () -> Unit,
    onCancelAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val names = rows.associate { it.pack.id to it.pack.nameText.resolve() }
    val locale = AppLocales.displayLocale(LocalConfiguration.current)
    val ordered = orderedPacks(rows, { it.pack }, { names.getValue(it.pack.id) }, locale)
    val missing = rows.filter { it.state.canDownload }
    Column(modifier = modifier.fillMaxWidth()) {
        DisableSelection {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (missing.isNotEmpty()) {
                    OutlinedButton(onClick = onDownloadAll) {
                        Text(uiText(R.string.learning_texts_download_all, sizeText(missing.sumOf { it.pack.bytes })).resolve())
                    }
                }
                if (rows.any { it.state.inProgress }) {
                    TextButton(onClick = onCancelAll) { Text(stringResource(R.string.learning_texts_cancel_all)) }
                }
            }
        }
        ordered.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PackRowView(
                row = row,
                onDownload = { actions.download(row.pack.id) },
                onCancel = { actions.cancel(row.pack.id) },
                onRemove = { actions.remove(row.pack.id) },
            )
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
                PackState.Queued -> Text(
                    stringResource(R.string.learning_texts_queued),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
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
                    stringResource(R.string.learning_texts_installed),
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
                PackState.Queued, is PackState.Downloading -> TextButton(onClick = onCancel) { Text(stringResource(R.string.learning_texts_cancel)) }
                PackState.Installing -> Unit
                PackState.Installed -> TextButton(onClick = onRemove) { Text(stringResource(R.string.learning_texts_remove)) }
                PackState.NotInstalled, is PackState.Failed ->
                    OutlinedButton(onClick = onDownload) { Text(stringResource(R.string.learning_texts_download)) }
            }
        }
    }
}
