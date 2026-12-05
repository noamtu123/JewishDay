// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.core.reader.PackTier
import com.noamtu.jewishday.i18n.AppLocales
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.i18n.uiText
import com.noamtu.jewishday.i18n.verbatim
import com.noamtu.jewishday.ui.components.ScreenPaddingValues
import com.noamtu.jewishday.ui.components.ScreenSurface
import com.noamtu.jewishday.ui.components.readableWidth

/**
 * Learning texts, opened from Settings: for each text, the commentaries that come with the app (those for the page with
 * a switch for the reader), its simple pack and its extended one (each gotten in one step or one by one, each
 * commentary to download or remove); and the space the downloaded ones take.
 */
@Composable
fun LearningTextsScreen(
    modifier: Modifier = Modifier,
    viewModel: LearningTextsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(emptySet<String>()) }
    ScreenSurface(modifier = modifier) {
        SelectionContainer {
            LazyColumn(
                modifier = Modifier
                    .readableWidth()
                    .fillMaxSize(),
                contentPadding = ScreenPaddingValues,
            ) {
                item {
                    Text(
                        text = stringResource(R.string.settings_learning_texts),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = uiText(R.string.learning_texts_used, sizeText(state.usedBytes)).resolve(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                    )
                }
                state.rows.forEach { row ->
                    item(key = row.corpus.id) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        CorpusHeader(row, expanded = row.corpus.id in open) {
                            open = if (row.corpus.id in open) open - row.corpus.id else open + row.corpus.id
                        }
                        if (row.corpus.id in open) {
                            CorpusList(row, viewModel)
                        }
                    }
                }
            }
        }
    }
}

/** Settings' one line on the learning texts: how many commentaries are downloaded, and their size. */
@Composable
fun learningTextsSummary(viewModel: LearningTextsViewModel = hiltViewModel()): String {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    return if (state.installed == 0) {
        stringResource(R.string.learning_texts_summary_none)
    } else {
        uiText(R.string.learning_texts_summary, UiText.Number(state.installed), sizeText(state.usedBytes)).resolve()
    }
}

@Composable
private fun CorpusHeader(row: CorpusRow, expanded: Boolean, onToggle: () -> Unit) {
    val openText = stringResource(R.string.learning_texts_expanded)
    val closedText = stringResource(R.string.learning_texts_collapsed)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(vertical = 14.dp)
            .semantics { stateDescription = if (expanded) openText else closedText },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(row.corpus.title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            val total = row.builtIn.size + row.margin.size + row.downloadable.size
            Text(
                text = pluralStringResource(R.plurals.learning_texts_count, total, total),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = ImageVector.vectorResource(R.drawable.ic_expand_more),
            // The row says what it is and whether it is open.
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.rotate(if (expanded) 180f else 0f),
        )
    }
}

/**
 * A corpus's list: a line naming those built in, then those built in for the page, each with its switch for the
 * reader, then its simple pack and its extended one (everything), each under a one-step action. Also what the reader's
 * sheet offers, for the text being read.
 */
@Composable
fun CorpusList(row: CorpusRow, viewModel: LearningTextsViewModel, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        if (row.builtIn.isNotEmpty()) {
            Text(
                text = uiText(R.string.learning_texts_built_in, verbatim(ordered(row.builtIn).joinToString(", ") { it.second })).resolve(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (row.margin.isNotEmpty()) {
            SectionHeading(stringResource(R.string.learning_texts_margin))
            Text(
                text = stringResource(R.string.learning_texts_margin_detail),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MarginRows(row.margin, viewModel)
        }
        if (row.simple.isNotEmpty()) {
            PackHeader(row, PackTier.Simple, viewModel)
            CommentaryRows(row.simple, viewModel)
        }
        if (row.extended.isNotEmpty()) {
            PackHeader(row, PackTier.Extended, viewModel)
            CommentaryRows(row.extended, viewModel)
        }
    }
}

@Composable
private fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
    )
}

/**
 * "Simple pack" (or "Extended pack, everything") with one action: get the rest of it, with what that takes; stop
 * getting it; or remove it.
 */
@Composable
private fun PackHeader(row: CorpusRow, tier: PackTier, viewModel: LearningTextsViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionHeading(
            stringResource(if (tier == PackTier.Simple) R.string.learning_texts_simple else R.string.learning_texts_extended),
            Modifier.weight(1f),
        )
        DisableSelection {
            when {
                row.packInProgress(tier) -> TextButton(onClick = { viewModel.cancelPack(row.corpus, tier) }) { Text(stringResource(R.string.learning_texts_cancel)) }
                row.packInstalled(tier) -> TextButton(onClick = { viewModel.removePack(row.corpus, tier) }) { Text(stringResource(R.string.learning_texts_remove_all)) }
                else -> TextButton(onClick = { viewModel.downloadPack(row.corpus, tier) }) {
                    Text(uiText(R.string.learning_texts_download_all, sizeText(row.missingBytes(tier))).resolve())
                }
            }
        }
    }
}

/** The works built in for the page, each with its switch: shown in the reader too, or not. */
@Composable
private fun MarginRows(rows: List<CommentaryRow>, viewModel: LearningTextsViewModel) {
    val names = rows.associate { it.pack.id to it.pack.nameText.resolve() }
    val locale = AppLocales.displayLocale(LocalConfiguration.current)
    orderedPacks(rows, { it.pack }, { names.getValue(it.pack.id) }, locale).forEach { row ->
        val shown = row.state == PackState.Installed
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = shown, role = Role.Switch) { viewModel.show(row.pack.id, it) }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(names.getValue(row.pack.id), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            DisableSelection { Switch(checked = shown, onCheckedChange = null) }
        }
    }
}

@Composable
private fun CommentaryRows(rows: List<CommentaryRow>, viewModel: LearningTextsViewModel) {
    val names = rows.associate { it.pack.id to it.pack.nameText.resolve() }
    val locale = AppLocales.displayLocale(LocalConfiguration.current)
    orderedPacks(rows, { it.pack }, { names.getValue(it.pack.id) }, locale).forEach { row ->
        CommentaryRowView(row, names.getValue(row.pack.id), viewModel)
    }
}

/** One commentary: its name and size, and its one button; tapped, who it is by and its licence. */
@Composable
private fun CommentaryRowView(row: CommentaryRow, name: String, viewModel: LearningTextsViewModel) {
    var details by rememberSaveable(row.pack.id) { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(role = Role.Button) { details = !details }
                    .padding(vertical = 6.dp),
            ) {
                Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = when (val state = row.state) {
                        is PackState.Failed -> stringResource(state.reason.message)
                        PackState.Queued -> stringResource(R.string.learning_texts_queued)
                        else -> sizeText(row.pack.bytes).resolve()
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (row.state is PackState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DisableSelection { RowButton(row, name, viewModel) }
        }
        if (details) {
            Text(
                text = uiText(R.string.learning_texts_credit, CalendarText.CommentaryCredit(row.pack).asUiText(), verbatim(licenceText(row.pack))).resolve(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
    }
}

/** Download; a ring while it comes (tap to stop); remove once it is here. */
@Composable
private fun RowButton(row: CommentaryRow, name: String, viewModel: LearningTextsViewModel) {
    val id = row.pack.id
    when (val state = row.state) {
        PackState.NotInstalled, is PackState.Failed -> {
            val label = uiText(R.string.learning_texts_download_one, verbatim(name)).resolve()
            IconButton(onClick = { viewModel.download(id) }, modifier = Modifier.semantics { contentDescription = label }) {
                Icon(ImageVector.vectorResource(R.drawable.ic_download), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        PackState.Queued, is PackState.Downloading, PackState.Installing -> {
            val label = uiText(R.string.learning_texts_cancel_one, verbatim(name)).resolve()
            IconButton(onClick = { viewModel.cancel(id) }, modifier = Modifier.semantics { contentDescription = label }) {
                Box(contentAlignment = Alignment.Center) {
                    if (state is PackState.Downloading) {
                        CircularProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
        PackState.Installed -> {
            val label = uiText(R.string.learning_texts_remove_one, verbatim(name)).resolve()
            IconButton(onClick = { viewModel.remove(id) }, modifier = Modifier.semantics { contentDescription = label }) {
                Icon(ImageVector.vectorResource(R.drawable.ic_delete_outline), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** [packs] with their names, most-learned first, as the lists order them. */
@Composable
private fun ordered(packs: List<CommentaryPack>): List<Pair<CommentaryPack, String>> {
    val names = packs.associate { it.id to it.nameText.resolve() }
    val locale = AppLocales.displayLocale(LocalConfiguration.current)
    return orderedPacks(packs, { it }, { names.getValue(it.id) }, locale).map { it to names.getValue(it.id) }
}

/** A commentary's licence, as the manifest words it in the app's language. */
@Composable
fun licenceText(pack: CommentaryPack): String =
    if (AppLocales.displayLocale(LocalConfiguration.current).language in setOf("he", "iw")) pack.licenceHe else pack.licence
