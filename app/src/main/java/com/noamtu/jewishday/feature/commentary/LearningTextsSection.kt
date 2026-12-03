// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.DisableSelection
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
import com.noamtu.jewishday.core.reader.CommentaryPack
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
 * Learning texts, opened from Settings: each corpus's one download of its commentaries, with what it holds, and the
 * space the downloaded ones take.
 */
@Composable
fun LearningTextsScreen(
    modifier: Modifier = Modifier,
    viewModel: LearningTextsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ScreenSurface(modifier = modifier) {
        LazyColumn(
            modifier = Modifier
                .readableWidth()
                .fillMaxSize(),
            contentPadding = ScreenPaddingValues,
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                )
            }
            state.rows.forEach { row ->
                item(key = row.bundle.id) {
                    BundleRowView(
                        row = row,
                        onDownload = { viewModel.download(row.bundle.id) },
                        onCancel = { viewModel.cancel(row.bundle.id) },
                        onRemove = { viewModel.remove(row.bundle.id) },
                    )
                }
            }
        }
    }
}

/** Settings' one line on the learning texts: how many of the downloads are on the phone, and their size. */
@Composable
fun learningTextsSummary(viewModel: LearningTextsViewModel = hiltViewModel()): String {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    return if (state.installed == 0) {
        stringResource(R.string.learning_texts_summary_none)
    } else {
        uiText(R.string.learning_texts_summary, UiText.Number(state.installed), UiText.Number(state.rows.size), sizeText(state.usedBytes)).resolve()
    }
}

/**
 * One corpus's download: its name and size, where it stands, its button, and (opened) every commentary in it with its
 * credit and licence, and those built into the app.
 */
@Composable
fun BundleRowView(
    row: BundleRow,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(row.bundle.corpus.title),
) {
    var open by rememberSaveable(row.bundle.id) { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = sizeText(row.bundle.bytes).resolve(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BundleState(row.state)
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
        ContentsToggle(open = open, count = row.contents.size, onToggle = { open = !open })
        if (open) {
            if (row.builtIn.isNotEmpty()) {
                Text(
                    text = uiText(R.string.learning_texts_built_in, verbatim(row.builtIn.map { it.nameText.resolve() }.joinToString(", "))).resolve(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            CommentaryCredits(row.contents)
        }
    }
}

@Composable
private fun BundleState(state: PackState) {
    when (state) {
        PackState.Queued -> Text(stringResource(R.string.learning_texts_queued), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        is PackState.Downloading -> {
            Text(
                uiText(R.string.learning_texts_downloading, UiText.Number(state.percent)).resolve(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        PackState.Installing -> Text(stringResource(R.string.learning_texts_installing), style = MaterialTheme.typography.bodySmall)
        PackState.Installed -> Text(stringResource(R.string.learning_texts_installed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        is PackState.Failed -> Text(stringResource(state.reason.message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        PackState.NotInstalled -> Unit
    }
}

/** "What it holds", opening and closing the list of a download's commentaries. */
@Composable
fun ContentsToggle(open: Boolean, count: Int, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val openText = stringResource(R.string.learning_texts_expanded)
    val closedText = stringResource(R.string.learning_texts_collapsed)
    Row(
        modifier = modifier
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(vertical = 6.dp)
            .semantics { stateDescription = if (open) openText else closedText },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = pluralStringResource(R.plurals.learning_texts_count, count, count),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Icon(
            imageVector = ImageVector.vectorResource(R.drawable.ic_expand_more),
            // The row says what it holds and whether it is open.
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.rotate(if (open) 180f else 0f),
        )
    }
}

/**
 * Each commentary of [packs], the most-learned first and the rest by name: its name, who it is by and the edition,
 * and its licence (each pack also carries its NOTICE.txt).
 */
@Composable
fun CommentaryCredits(packs: List<CommentaryPack>, modifier: Modifier = Modifier) {
    val names = packs.associate { it.id to it.nameText.resolve() }
    val locale = AppLocales.displayLocale(LocalConfiguration.current)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        orderedPacks(packs, { it }, { names.getValue(it.id) }, locale).forEach { pack ->
            Text(
                text = uiText(
                    R.string.about_commentary_credit,
                    verbatim(names.getValue(pack.id)),
                    CalendarText.CommentaryCredit(pack).asUiText(),
                    verbatim(pack.licence),
                ).resolve(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
