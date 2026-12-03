// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.TextBook
import com.noamtu.jewishday.core.reader.TextHeading
import com.noamtu.jewishday.feature.commentary.PackActions
import com.noamtu.jewishday.feature.commentary.PackList
import com.noamtu.jewishday.feature.commentary.PackState
import com.noamtu.jewishday.feature.commentary.message
import com.noamtu.jewishday.feature.commentary.nameText
import com.noamtu.jewishday.feature.commentary.orderedPacks
import com.noamtu.jewishday.feature.commentary.sizeText
import com.noamtu.jewishday.i18n.AppLocales
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.i18n.uiText

/**
 * A tapped line's commentary (or a book's introduction): a tab per downloaded commentary that has something on the
 * line, the comments selectable like the text, the dibbur hamatchil bold as the edition prints it; then a quiet last
 * tab, "More commentaries", listing every commentary on the text to download. With none downloaded that speaks to the
 * line, that list is all the sheet shows. An introduction's sheet has its one pack, which offers itself for download.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommentarySheetView(
    sheet: CommentarySheet,
    textStyle: TextStyle,
    showPoints: Boolean,
    onDismiss: () -> Unit,
    actions: PackActions,
    onDownloadAll: () -> Unit,
    onCancelAll: () -> Unit,
) {
    val introduction = sheet.introducing != null
    var selected by rememberSaveable(sheet.ref) { mutableIntStateOf(0) }
    // The tabs in the order the lists use: the most-learned first, then by name.
    val names = sheet.sources.associate { it.pack.id to it.pack.nameText.resolve() }
    val sources = orderedPacks(sheet.sources, { it.pack }, { names.getValue(it.pack.id) }, AppLocales.displayLocale(LocalConfiguration.current))
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = sheet.introducing?.let { introductionTitle(it).resolve() } ?: stringResource(R.string.reader_commentary),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .semantics { heading() },
            )
            if (introduction && sources.isEmpty()) {
                Text(
                    text = stringResource(R.string.reader_commentary_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(24.dp),
                )
                return@Column
            }
            if (!introduction && sources.isEmpty()) {
                MoreCommentaries(sheet, actions, onDownloadAll, onCancelAll, lead = true)
                return@Column
            }
            // The commentaries, then (for a line) "More commentaries".
            val tabs = sources.size + if (introduction) 0 else 1
            val index = selected.coerceIn(0, tabs - 1)
            PrimaryScrollableTabRow(selectedTabIndex = index, edgePadding = 16.dp) {
                sources.forEachIndexed { position, source ->
                    Tab(
                        selected = position == index,
                        onClick = { selected = position },
                        text = { Text(source.pack.nameText.resolve()) },
                    )
                }
                if (!introduction) {
                    Tab(
                        selected = index == sources.size,
                        onClick = { selected = sources.size },
                        text = { Text(stringResource(R.string.reader_commentary_more), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    )
                }
            }
            if (index < sources.size) {
                SourceContent(
                    source = sources[index],
                    introduction = introduction,
                    textStyle = textStyle,
                    showPoints = showPoints,
                    onDownload = actions.download,
                    onCancel = actions.cancel,
                )
            } else {
                MoreCommentaries(sheet, actions, onDownloadAll, onCancelAll, lead = false)
            }
        }
    }
}

/**
 * Every commentary on the line's text, to download: led, when it is all the sheet shows, by a word on why there is
 * nothing to read yet.
 */
@Composable
private fun MoreCommentaries(
    sheet: CommentarySheet,
    actions: PackActions,
    onDownloadAll: () -> Unit,
    onCancelAll: () -> Unit,
    lead: Boolean,
) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        if (lead) {
            val anyInstalled = sheet.more.any { it.state == PackState.Installed }
            Text(
                text = stringResource(if (anyInstalled) R.string.reader_commentary_none_downloaded else R.string.reader_commentary_get),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        PackList(rows = sheet.more, actions = actions, onDownloadAll = onDownloadAll, onCancelAll = onCancelAll)
    }
}

@Composable
private fun SourceContent(
    source: SheetSource,
    introduction: Boolean,
    textStyle: TextStyle,
    showPoints: Boolean,
    onDownload: (String) -> Unit,
    onCancel: (String) -> Unit,
) {
    val name = source.pack.nameText
    when (val state = source.state) {
        PackState.Installed -> if (source.comments.isEmpty() && source.sectionComments.isEmpty()) {
            Text(
                text = uiText(if (introduction) R.string.reader_introduction_none else R.string.reader_commentary_none, name).resolve(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
        } else {
            // Hebrew whatever language the app is in; selectable, and readable at the reader's own size.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                SelectionContainer {
                    LazyColumn(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp)) {
                        items(source.comments) { comment ->
                            val text = remember(comment, showPoints) { segmentText(comment, showPoints) }
                            Text(
                                text = text,
                                style = textStyle.copy(textDirection = TextDirection.Rtl),
                                modifier = Modifier.padding(bottom = 14.dp),
                            )
                        }
                        // What the work says of the amud or chapter as a whole, its line not known: after the line's own.
                        if (source.sectionComments.isNotEmpty()) {
                            item {
                                Text(
                                    text = stringResource(
                                        if (source.pack.corpus == CommentaryCorpus.Bavli) R.string.reader_commentary_on_amud else R.string.reader_commentary_on_chapter,
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(top = if (source.comments.isEmpty()) 0.dp else 8.dp, bottom = 10.dp)
                                        .semantics { heading() },
                                )
                            }
                        }
                        items(source.sectionComments) { comment ->
                            val text = remember(comment, showPoints) { segmentText(comment, showPoints) }
                            Text(
                                text = text,
                                style = textStyle.copy(textDirection = TextDirection.Rtl),
                                modifier = Modifier.padding(bottom = 14.dp),
                            )
                        }
                    }
                }
            }
        }
        PackState.Queued -> Column(modifier = Modifier.padding(24.dp)) {
            Text(stringResource(R.string.learning_texts_queued), style = MaterialTheme.typography.bodyMedium)
            DisableSelection {
                TextButton(onClick = { onCancel(source.pack.id) }) { Text(stringResource(R.string.learning_texts_cancel)) }
            }
        }
        is PackState.Downloading -> Column(modifier = Modifier.padding(24.dp)) {
            Text(uiText(R.string.learning_texts_downloading, UiText.Number(state.percent)).resolve(), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
            DisableSelection {
                TextButton(onClick = { onCancel(source.pack.id) }) { Text(stringResource(R.string.learning_texts_cancel)) }
            }
        }
        PackState.Installing -> Text(stringResource(R.string.learning_texts_installing), modifier = Modifier.padding(24.dp))
        PackState.NotInstalled, is PackState.Failed -> Column(modifier = Modifier.padding(24.dp)) {
            if (state is PackState.Failed) {
                Text(stringResource(state.reason.message), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(8.dp))
            }
            DisableSelection {
                OutlinedButton(onClick = { onDownload(source.pack.id) }) {
                    Text(uiText(R.string.reader_commentary_download, name, sizeText(source.pack.bytes)).resolve())
                }
            }
        }
    }
}

/** "Introduction to Hilchot Shabbat": what a book's introduction is called, in the sheet and where the book begins. */
internal fun introductionTitle(book: TextBook): UiText =
    uiText(R.string.reader_introduction, CalendarText.ReaderHeading(TextHeading.Book(book)).asUiText())
