// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.PackTier
import com.noamtu.jewishday.core.reader.TextBook
import com.noamtu.jewishday.core.reader.TextHeading
import com.noamtu.jewishday.feature.commentary.CorpusRow
import com.noamtu.jewishday.feature.commentary.PackState
import com.noamtu.jewishday.feature.commentary.nameText
import com.noamtu.jewishday.feature.commentary.orderedPacks
import com.noamtu.jewishday.feature.commentary.sizeText
import com.noamtu.jewishday.i18n.AppLocales
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.i18n.uiText

/**
 * A tapped line's commentary (or a book's introduction): a tab for each commentary on the phone that has something on
 * the line or its amud (or chapter), the comments selectable like the text, the dibbur hamatchil bold as the edition
 * prints it, those on the whole amud after the line's own under a small heading. Below them, while the text's simple
 * pack is not on the phone, a quiet row offers it, with its size, and the way to every other commentary.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommentarySheetView(
    sheet: CommentarySheet,
    textStyle: TextStyle,
    commentGap: Dp,
    showPoints: Boolean,
    onDismiss: () -> Unit,
    onDownloadPack: () -> Unit,
    onCancelPack: () -> Unit,
    onChoose: () -> Unit,
) {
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
            if (sources.isNotEmpty()) {
                val index = selected.coerceIn(0, sources.lastIndex)
                if (sources.size > 1) {
                    PrimaryScrollableTabRow(selectedTabIndex = index, edgePadding = 16.dp) {
                        sources.forEachIndexed { position, source ->
                            Tab(
                                selected = position == index,
                                onClick = { selected = position },
                                text = { Text(source.pack.nameText.resolve()) },
                            )
                        }
                    }
                } else {
                    Text(
                        text = sources.single().pack.nameText.resolve(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
                Comments(sources[index], textStyle, commentGap, showPoints, Modifier.weight(1f, fill = false))
            }
            sheet.more?.let { row ->
                MoreCommentaries(row, onDownloadPack, onCancelPack, onChoose)
            }
        }
    }
}

/**
 * The quiet line under the commentaries: the text's pack to get in one step (or stop getting), and the way to choose
 * any one commentary. Nothing while all of them are here.
 */
@Composable
private fun MoreCommentaries(row: CorpusRow, onDownloadPack: () -> Unit, onCancelPack: () -> Unit, onChoose: () -> Unit) {
    if (row.downloadable.all { it.state == PackState.Installed }) return
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    DisableSelection {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                row.packInProgress(PackTier.Simple) -> TextButton(onClick = onCancelPack) { Text(stringResource(R.string.reader_more_stop)) }
                !row.packInstalled(PackTier.Simple) -> TextButton(onClick = onDownloadPack) {
                    Text(uiText(R.string.reader_more_pack, sizeText(row.missingBytes(PackTier.Simple))).resolve())
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onChoose) { Text(stringResource(R.string.reader_more_choose)) }
        }
    }
}

/** A commentary's comments on the line, then those on its whole amud or chapter, in Hebrew whatever the app's language. */
@Composable
private fun Comments(source: SheetSource, textStyle: TextStyle, gap: Dp, showPoints: Boolean, modifier: Modifier = Modifier) {
    val hebrew = AppLocales.displayLocale(LocalConfiguration.current).language in setOf("he", "iw")
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        SelectionContainer(modifier = modifier) {
            LazyColumn(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp)) {
                source.note?.let { note ->
                    item {
                        Text(
                            text = if (hebrew) note.hebrew else note.english,
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }
                items(source.comments) { comment -> Comment(comment, textStyle, gap, showPoints) }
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
                    items(source.sectionComments) { comment -> Comment(comment, textStyle, gap, showPoints) }
                }
            }
        }
    }
}

@Composable
private fun Comment(comment: String, textStyle: TextStyle, gap: Dp, showPoints: Boolean) {
    val text = remember(comment, showPoints) { segmentText(comment, showPoints) }
    Text(text = text, style = textStyle.copy(textDirection = TextDirection.Rtl), modifier = Modifier.padding(bottom = gap))
}

/** "Introduction to Hilchot Shabbat": what a book's introduction is called, in the sheet and where the book begins. */
internal fun introductionTitle(book: TextBook): UiText =
    uiText(R.string.reader_introduction, CalendarText.ReaderHeading(TextHeading.Book(book)).asUiText())
