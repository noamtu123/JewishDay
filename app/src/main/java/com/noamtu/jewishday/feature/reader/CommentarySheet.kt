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
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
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
import com.noamtu.jewishday.core.reader.TextBook
import com.noamtu.jewishday.core.reader.TextHeading
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.feature.commentary.PackState
import com.noamtu.jewishday.feature.commentary.message
import com.noamtu.jewishday.feature.commentary.nameText
import com.noamtu.jewishday.feature.commentary.sizeText
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.i18n.uiText

/**
 * A tapped line's commentary (or a book's introduction): one tab per commentary on its text, the comments selectable like the text, the
 * dibbur hamatchil bold as the edition prints it; a commentary not on the phone yet offers itself for download.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommentarySheetView(
    sheet: CommentarySheet,
    textStyle: TextStyle,
    showPoints: Boolean,
    onDismiss: () -> Unit,
    onDownload: (String) -> Unit,
    onCancel: (String) -> Unit,
) {
    // Open on the first commentary that has something to say here, else the first one.
    var selected by rememberSaveable(sheet.ref) {
        mutableIntStateOf(sheet.sources.indexOfFirst { it.comments.isNotEmpty() }.coerceAtLeast(0))
    }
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
            if (sheet.sources.isEmpty()) {
                Text(
                    text = stringResource(R.string.reader_commentary_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(24.dp),
                )
                return@Column
            }
            val index = selected.coerceIn(0, sheet.sources.lastIndex)
            PrimaryScrollableTabRow(selectedTabIndex = index, edgePadding = 16.dp) {
                sheet.sources.forEachIndexed { position, source ->
                    Tab(
                        selected = position == index,
                        onClick = { selected = position },
                        text = { Text(source.pack.nameText.resolve()) },
                    )
                }
            }
            SourceContent(
                source = sheet.sources[index],
                introduction = sheet.introducing != null,
                textStyle = textStyle,
                showPoints = showPoints,
                onDownload = onDownload,
                onCancel = onCancel,
            )
        }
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
        PackState.Installed -> if (source.comments.isEmpty()) {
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
                    }
                }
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
