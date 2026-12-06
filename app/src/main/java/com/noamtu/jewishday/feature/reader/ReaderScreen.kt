// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.reader

import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.SelectionState
import androidx.compose.foundation.text.selection.rememberSelectionState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.dafpage.Amud
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.dafYomiPage
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.i18n.HebrewLanguageFormatter
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import com.noamtu.jewishday.core.reader.CommentaryRef
import com.noamtu.jewishday.core.reader.Completion
import com.noamtu.jewishday.core.reader.ReaderBlock
import com.noamtu.jewishday.core.reader.ReadingNote
import com.noamtu.jewishday.core.reader.TextBook
import com.noamtu.jewishday.core.reader.TextCollection
import com.noamtu.jewishday.core.reader.TextHeading
import com.noamtu.jewishday.core.reader.styledSegment
import com.noamtu.jewishday.i18n.DateStyle
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.i18n.title
import com.noamtu.jewishday.i18n.uiText
import com.noamtu.jewishday.ui.components.readableWidth
import com.noamtu.jewishday.ui.theme.glassBorder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// The reader's body size at scale 1; pinching or the size buttons scale it.
private val BaseTextSize = 21.sp

// One press of the smaller or larger button.
private const val TextScaleStep = 0.1f

// Room for the Tanakh's teamim, in ems, over the chosen spacing.
private const val TanakhLeading = 0.15f

// Two sizes closer than this are one.
private const val ScaleTolerance = 0.001f

// A comfortable measure for Hebrew: about 60 characters at the base size, wherever the screen is wider.
private val ReadingMeasure = 640.dp

// The list's first item is the portion's own header; the blocks follow it.
private const val HeaderItems = 1

// A serif drawn for Hebrew, whose nikud and teamim sit where they belong (Noto Serif Hebrew, OFL).
private val ReaderFont = FontFamily(
    Font(R.font.noto_serif_hebrew, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.noto_serif_hebrew, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPageView: (ShasPage) -> Unit = {},
    onOpenPortal: (ShasPage) -> Unit = {},
    onOpenLearningTexts: () -> Unit = {},
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val commented by viewModel.commented.collectAsStateWithLifecycle()
    val tappable by viewModel.tappable.collectAsStateWithLifecycle()
    val commentary by viewModel.commentary.collectAsStateWithLifecycle()
    val introduced by viewModel.introduced.collectAsStateWithLifecycle()
    var sizeControlShown by rememberSaveable { mutableStateOf(false) }

    // Reading takes a while; the screen should not go dark in the middle of a daf.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    key(state.date, state.load) {
        // The line the reader was opened at, if it is in the portion: the list opens on it (the header is item 0).
        val line = state.line?.let { address -> state.portion?.blocks?.indexOfFirst { it is ReaderBlock.Segment && it.address == address } }?.takeIf { it >= 0 }
        val listState = if (line != null) rememberLazyListState(line + 1) else rememberLazyListState(state.scroll?.item ?: 0, state.scroll?.offset ?: 0)
        if (state.load == ReaderLoad.Ready) {
            RememberScroll(listState) { item, offset -> viewModel.saveScroll(state.date, item, offset) }
        }
        Column(modifier = modifier.fillMaxSize()) {
            ReaderTopBar(
                state = state,
                listState = listState,
                sizeControlShown = sizeControlShown,
                introduced = introduced,
                onOpenIntroduction = viewModel::openIntroduction,
                onBack = onBack,
                onOpenPageView = onOpenPageView,
                onOpenPortal = onOpenPortal,
                onShowPoints = viewModel::setShowPoints,
                onToggleSizeControl = { sizeControlShown = !sizeControlShown },
            )
            if (sizeControlShown) {
                ReadingControls(
                    scale = state.textScale,
                    spacing = state.lineSpacing,
                    onScale = viewModel::setTextScale,
                    onDone = viewModel::commitTextScale,
                    onSpacing = viewModel::setLineSpacing,
                )
            }
            // The text sits on a calm, solid page; the sky (under the Glass theme) shows only around it.
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface,
                border = glassBorder(),
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    when (state.load) {
                        ReaderLoad.Loading -> CircularProgressIndicator(modifier = Modifier.padding(top = 48.dp))
                        ReaderLoad.Missing -> Text(
                            text = stringResource(R.string.reader_missing),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(32.dp),
                        )
                        ReaderLoad.Ready -> ReaderText(
                            state = state,
                            listState = listState,
                            commented = commented,
                            tappable = tappable,
                            introduced = introduced,
                            line = line,
                            onLineShown = viewModel::lineShown,
                            onOpenCommentary = viewModel::openCommentary,
                            onOpenIntroduction = viewModel::openIntroduction,
                            onScale = { zoom -> viewModel.setTextScale(state.textScale * zoom) },
                            onScaleDone = viewModel::commitTextScale,
                        )
                    }
                }
            }
            DayBar(state = state, onPrevious = viewModel::showPreviousDay, onNext = viewModel::showNextDay)
        }
    }
    commentary?.let { sheet ->
        CommentarySheetView(
            sheet = sheet,
            textStyle = readerBodyStyle(state.textScale * CommentaryScale, state.lineSpacing),
            commentGap = state.lineSpacing.paragraphGap,
            showPoints = state.showPoints,
            onDismiss = viewModel::closeCommentary,
            onDownloadPack = viewModel::downloadPack,
            onCancelPack = viewModel::cancelPack,
            onChoose = onOpenLearningTexts,
        )
    }
}

// Commentary reads a little smaller than the text it explains.
private const val CommentaryScale = 0.85f

/** The reader's Hebrew body text at [scale]. */
@Composable
internal fun readerBodyStyle(scale: Float, spacing: LineSpacing, leading: Float = 0f): TextStyle = MaterialTheme.typography.bodyLarge.copy(
    fontFamily = ReaderFont,
    fontSize = BaseTextSize * scale,
    lineHeight = (spacing.lineHeight + leading).em,
    textDirection = TextDirection.Rtl,
    // Read aloud as Hebrew, whatever language the app is in.
    localeList = LocaleList("he"),
    color = MaterialTheme.colorScheme.onSurface,
)

/**
 * What the title's list offers, by list position: every perek, section, page and book in the portion to jump to, and
 * the introduction of each book beginning in it (in [introduced]) to open.
 */
private fun ReaderUiState.contents(introduced: Set<CommentaryRef>): List<Pair<Int, ReaderBlock>> =
    portion?.blocks.orEmpty().mapIndexedNotNull { index, block ->
        val listed = block is ReaderBlock.Heading || (block is ReaderBlock.Introduction && block.ref in introduced)
        if (listed) index + HeaderItems to block else null
    }

@Composable
private fun ReaderTopBar(
    state: ReaderUiState,
    listState: LazyListState,
    sizeControlShown: Boolean,
    introduced: Set<CommentaryRef>,
    onOpenIntroduction: (ReaderBlock.Introduction) -> Unit,
    onBack: () -> Unit,
    onOpenPageView: (ShasPage) -> Unit,
    onOpenPortal: (ShasPage) -> Unit,
    onShowPoints: (Boolean) -> Unit,
    onToggleSizeControl: () -> Unit,
) {
    val contents = remember(state.portion, introduced) { state.contents(introduced) }
    // On the Daf Yomi, the amud as a page: the page view's button beside the title, and Portal HaDaf HaYomi's in its menu.
    val pages = state.track == OfflineLearningTrack.DafYomiBavli && state.load == ReaderLoad.Ready
    var contentsShown by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(ImageVector.vectorResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.reader_back))
        }
        Box(modifier = Modifier.weight(1f)) {
            // With more than one place in the portion, the title opens a short list of them.
            val canJump = contents.size > 1 || pages
            val jumpLabel = stringResource(R.string.reader_contents)
            Text(
                text = state.title.resolve(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .then(if (canJump) Modifier.clickable(onClickLabel = jumpLabel, role = Role.Button) { contentsShown = true } else Modifier)
                    .semantics { heading() },
            )
            DropdownMenu(expanded = contentsShown, onDismissRequest = { contentsShown = false }) {
                contents.forEach { (index, block) ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                when (block) {
                                    is ReaderBlock.Introduction -> introductionTitle(block.book).resolve()
                                    is ReaderBlock.Heading -> CalendarText.ReaderHeading(block.heading).asUiText().resolve()
                                    else -> ""
                                },
                            )
                        },
                        onClick = {
                            contentsShown = false
                            if (block is ReaderBlock.Introduction) onOpenIntroduction(block) else scope.launch { listState.scrollToItem(index) }
                        },
                    )
                }
                if (pages) {
                    if (contents.isNotEmpty()) HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.dafpage_open_portal)) },
                        onClick = {
                            contentsShown = false
                            state.shownPage(listState)?.let(onOpenPortal)
                        },
                    )
                }
            }
        }
        // The page view, named and in plain sight wherever the reader shows a Bavli daf: one tap from the text, and
        // nowhere else, so the screens without a daf stay as they were.
        if (pages) {
            TextButton(
                onClick = { state.shownPage(listState)?.let(onOpenPageView) },
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Icon(ImageVector.vectorResource(R.drawable.ic_daf_page), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.dafpage_name))
            }
        }
        // Always there: every track is read pointed now, and the switch shows it with or without.
        run {
            val pointsLabel = stringResource(R.string.reader_points)
            IconToggleButton(
                checked = state.showPoints,
                onCheckedChange = onShowPoints,
                modifier = Modifier.semantics { contentDescription = pointsLabel },
            ) {
                Text(
                    text = if (state.showPoints) "אָ" else "א",
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = ReaderFont),
                    color = if (state.showPoints) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val sizeLabel = stringResource(R.string.reader_text_size)
        IconToggleButton(
            checked = sizeControlShown,
            onCheckedChange = { onToggleSizeControl() },
            modifier = Modifier.semantics { contentDescription = sizeLabel },
        ) {
            Text(
                text = "Aa",
                style = MaterialTheme.typography.titleMedium,
                color = if (sizeControlShown) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The amud the reader is showing: the day's daf, on the amud whose heading is the last one scrolled past (the
 * daf's first amud at the top, and on a day of Kinnim or Middot, read from the Mishnah).
 */
private fun ReaderUiState.shownPage(listState: LazyListState): ShasPage? {
    val day = dafYomiPage(date) ?: return null
    val blocks = portion?.blocks.orEmpty()
    val shown = (listState.firstVisibleItemIndex - HeaderItems).coerceAtMost(blocks.lastIndex)
    val amud = (shown downTo 0).firstNotNullOfOrNull { ((blocks[it] as? ReaderBlock.Heading)?.heading as? TextHeading.Section)?.key }
        ?.let(Amud::parse)
    return if (amud != null && amud in day.tractate) ShasPage(day.tractate, amud) else day
}

/**
 * The reader's one place for how the text looks, under its title with the text still in view, so each change shows
 * at once: its size on a slider between a small and a large letter (the same steps as pinching the text), and the
 * space between lines as three pictures of lines, close, usual and wide. The pattern of Kindle's and Apple Books' Aa
 * panel: a picture says spacing better than a word, and a slider is one gesture where buttons are many taps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadingControls(
    scale: Float,
    spacing: LineSpacing,
    onScale: (Float) -> Unit,
    onDone: () -> Unit,
    onSpacing: (LineSpacing) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
        val sizeLabel = stringResource(R.string.reader_text_size)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "א", fontSize = 15.sp, fontFamily = ReaderFont, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // The slider and a pinch both change the size: each follows the other.
            val sliderState = remember {
                SliderState(scale, ((MaxTextScale - MinTextScale) / TextScaleStep).roundToInt() - 1, MinTextScale..MaxTextScale)
            }
            LaunchedEffect(scale) { if (abs(sliderState.value - scale) > ScaleTolerance) sliderState.value = scale }
            Slider(
                state = sliderState,
                onValueChange = { value ->
                    sliderState.value = value
                    onScale((value / TextScaleStep).roundToInt() * TextScaleStep)
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
                    .semantics { contentDescription = sizeLabel },
                onValueChangeFinished = onDone,
            )
            Text(text = "א", fontSize = 26.sp, fontFamily = ReaderFont, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val spacingLabel = stringResource(R.string.reader_line_spacing)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .semantics { contentDescription = spacingLabel },
            horizontalArrangement = Arrangement.Center,
        ) {
            LineSpacing.entries.forEach { option ->
                val name = stringResource(option.label)
                val selected = option == spacing
                val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Box(
                    modifier = Modifier
                        .padding(horizontal = 10.dp)
                        .size(48.dp)
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onSpacing(option) })
                        .semantics { contentDescription = name },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.size(24.dp)) {
                        val gap = size.height * (0.14f + 0.11f * option.ordinal)
                        for (line in -1..1) {
                            val y = size.height / 2 + line * gap
                            drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = (if (selected) 2.5f else 1.5f).dp.toPx())
                        }
                    }
                }
            }
        }
    }
}

/** The spoken name of each spacing, for TalkBack. */
@get:StringRes
private val LineSpacing.label: Int
    get() = when (this) {
        LineSpacing.Compact -> R.string.reader_line_spacing_compact
        LineSpacing.Normal -> R.string.reader_line_spacing_normal
        LineSpacing.Airy -> R.string.reader_line_spacing_airy
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReaderText(
    state: ReaderUiState,
    listState: LazyListState,
    commented: Set<CommentaryRef>,
    tappable: Set<CommentaryRef>,
    introduced: Set<CommentaryRef>,
    line: Int?,
    onLineShown: () -> Unit,
    onOpenCommentary: (ReaderBlock.Segment) -> Unit,
    onOpenIntroduction: (ReaderBlock.Introduction) -> Unit,
    onScale: (Float) -> Unit,
    onScaleDone: () -> Unit,
) {
    val portion = state.portion ?: return
    // The line the reader was opened at is lit for a moment, then fades; after that the reader keeps its own place.
    val lit = remember { line }
    val glow = remember { Animatable(if (lit != null) 1f else 0f) }
    val glowColor = MaterialTheme.colorScheme.primary
    val lineShown by rememberUpdatedState(onLineShown)
    LaunchedEffect(Unit) {
        if (state.line == null) return@LaunchedEffect
        if (lit != null) {
            delay(LineLitMillis)
            glow.animateTo(0f, tween(LineFadeMillis))
        }
        lineShown()
    }
    val openLabel = stringResource(R.string.reader_commentary_open)
    val markColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    // The pinch handler outlives this composition; it must call the latest lambdas, not the first.
    val scale by rememberUpdatedState(onScale)
    val scaleDone by rememberUpdatedState(onScaleDone)
    val context = LocalContext.current
    val shareLabel = stringResource(R.string.reader_share)
    val reference = "${state.title.resolve()} · ${state.reading.resolve()}"
    val selection = rememberSelectionState()
    // The same steps everywhere; the Tanakh, with its teamim above and below the letters, takes a little more room
    // between lines (its verses, short as they are, keep close: see the segments' padding).
    val tanakh = portion.blocks.firstNotNullOfOrNull { (it as? ReaderBlock.Segment)?.book?.collection } == TextCollection.Tanakh
    val bodyStyle = readerBodyStyle(state.textScale, state.lineSpacing, leading = if (tanakh) TanakhLeading else 0f)
    val noteStyle = bodyStyle.copy(fontSize = bodyStyle.fontSize * 0.85f, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // The text is Hebrew whatever language the app is in, so it is laid out right to left.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        // The whole portion selects like any text: Copy as usual, and Share with where the text is from.
        SelectionContainer(
            selection,
            Modifier.appendTextContextMenuComponents {
                item(key = ShareKey, label = shareLabel) {
                    shareSelection(context, selection, reference)
                    close()
                }
            },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .readableWidth(ReadingMeasure)
                    .fillMaxSize()
                    .pinchToScale({ scale(it) }, { scaleDone() }),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp),
            ) {
                item(key = "header") { PortionHeader(state) }
                // Keyed by position: stage 2 hangs commentary on a segment's address, tapped from here.
                itemsIndexed(portion.blocks, key = { index, _ -> index }) { index, block ->
                    when (block) {
                        is ReaderBlock.Heading -> BlockHeading(block.heading)
                        is ReaderBlock.Segment -> {
                            val text = remember(block.text, state.showPoints) { segmentText(block.text, state.showPoints) }
                            // A footnote reads smaller, set in under the paragraph it belongs to.
                            val hasCommentary = block.commentary in commented
                            Text(
                                text = text,
                                style = if (block.note) noteStyle else bodyStyle,
                                modifier = Modifier
                                    // A verse of Nach is short, a line or two: it keeps close to the next.
                                    .padding(
                                        start = if (block.note) 16.dp else 0.dp,
                                        bottom = if (block.book.collection == TextCollection.Tanakh) state.lineSpacing.verseGap else state.lineSpacing.paragraphGap,
                                    )
                                    .then(if (index == lit) Modifier.drawBehind { drawRect(glowColor.copy(alpha = LineGlow * glow.value)) } else Modifier)
                                    // A quiet mark at the line's start: there is commentary on it on the phone.
                                    .then(if (hasCommentary) Modifier.startMark(markColor) else Modifier)
                                    .then(
                                        // Only a line with something to show opens a sheet; a tap elsewhere does nothing.
                                        if (block.commentary == null || block.commentary !in tappable) {
                                            Modifier
                                        } else {
                                            Modifier
                                                // A tap opens its commentary; a long press is left to selection.
                                                .quickTap(enabled = { selection.selectedTexts.isEmpty() }) { onOpenCommentary(block) }
                                                .semantics { onClick(label = openLabel) { onOpenCommentary(block); true } }
                                        },
                                    ),
                            )
                        }
                        is ReaderBlock.Finished -> FinishedNote(block.completion, bodyStyle)
                        // Where a set of laws begins: its introduction, a tap away.
                        is ReaderBlock.Introduction -> if (block.ref in introduced) {
                            DisableSelection {
                                TextButton(onClick = { onOpenIntroduction(block) }, modifier = Modifier.padding(bottom = 8.dp)) {
                                    Text(introductionTitle(block.book).resolve(), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val ShareKey = Any()

private fun shareSelection(context: Context, selection: SelectionState, reference: String) {
    val text = selection.selectedTexts.joinToString("\n") { it.text }.trim()
    if (text.isEmpty()) return
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "$text\n\n— $reference")
    }
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun PortionHeader(state: ReaderUiState) {
    Column(modifier = Modifier.padding(bottom = 12.dp)) {
        Text(
            text = state.reading.resolve(),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = state.hebrewDate.resolve(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Said plainly where the text shown is not the day's scheduled reading.
        val note = when (state.portion?.plan?.note) {
            ReadingNote.KitzurKlalim -> R.string.reader_note_kitzur_klalim
            ReadingNote.KitzurAdarII -> R.string.reader_note_kitzur_adar_ii
            null -> null
        }
        if (note != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
    }
}

@Composable
private fun BlockHeading(heading: TextHeading) {
    val text = CalendarText.ReaderHeading(heading).asUiText().resolve()
    val (style, top) = when (heading) {
        is TextHeading.Book -> MaterialTheme.typography.titleLarge to 24.dp
        is TextHeading.Perek -> MaterialTheme.typography.titleLarge to 20.dp
        is TextHeading.Section -> MaterialTheme.typography.titleMedium to 14.dp
        is TextHeading.Page -> MaterialTheme.typography.labelLarge to 6.dp
    }
    Text(
        text = text,
        style = style.copy(fontFamily = ReaderFont),
        color = if (heading is TextHeading.Page) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(top = top, bottom = 8.dp)
            .semantics { heading() },
    )
}

/**
 * Where the reading finishes a tractate (the Hadran, in its traditional short form), a book, or a whole
 * cycle: a quiet line set apart from the text, nothing more.
 */
@Composable
private fun FinishedNote(completion: Completion, bodyStyle: TextStyle) {
    val text = when (completion) {
        // The Hadran is said in Aramaic, naming the tractate in Hebrew, whatever language the app is in.
        is Completion.Tractate -> uiText(R.string.reader_hadran, hebrewName(completion.book))
        is Completion.Book -> uiText(R.string.reader_finished_book, CalendarText.ReaderHeading(TextHeading.Book(completion.book)).asUiText())
        is Completion.Cycle -> uiText(R.string.reader_finished_cycle, uiText(completion.track.title))
    }.resolve()
    Column(modifier = Modifier.padding(top = 12.dp, bottom = 20.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(16.dp))
        Text(
            text = text,
            style = if (completion is Completion.Tractate) bodyStyle.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun hebrewName(book: TextBook): UiText =
    UiText.Verbatim(HebrewLanguageFormatter().format(CalendarText.ReaderHeading(TextHeading.Book(book))))

internal fun segmentText(line: String, points: Boolean): AnnotatedString {
    val styled = styledSegment(line, points)
    return buildAnnotatedString {
        append(styled.text)
        styled.bold.forEach { range -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), range.first, range.last + 1) }
    }
}

@Composable
private fun DayBar(state: ReaderUiState, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(onClick = onPrevious, enabled = state.previousDay != null) {
            Icon(ImageVector.vectorResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.reader_previous_day))
        }
        Text(
            text = UiText.Date(state.date, DateStyle.DayMonth).resolve(),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconButton(onClick = onNext, enabled = state.nextDay != null) {
            Icon(ImageVector.vectorResource(R.drawable.ic_arrow_forward), contentDescription = stringResource(R.string.reader_next_day))
        }
    }
}

private const val LineLitMillis = 1_200L
private const val LineFadeMillis = 1_000
private const val LineGlow = 0.16f

/** Saves where the list rests, a moment after it stops moving. */
@Composable
private fun RememberScroll(listState: LazyListState, onSave: (Int, Int) -> Unit) {
    val save by rememberUpdatedState(onSave)
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collectLatest { (item, offset) ->
                delay(400)
                save(item, offset)
            }
    }
}

/**
 * Two fingers scale the text; one finger is left to the list to scroll (and a long press to selection).
 * The pinch is read before the list sees it, so the list does not scroll while the text is being sized.
 */
private fun Modifier.pinchToScale(onScale: (Float) -> Unit, onDone: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var pinched = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                val zoom = event.calculateZoom()
                if (zoom != 1f) {
                    onScale(zoom)
                    pinched = true
                }
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
        if (pinched) onDone()
    }
}

/** A thin bar beside the start of the line (its right edge, in Hebrew), for a line that has commentary. */
private fun Modifier.startMark(color: Color): Modifier = drawBehind {
    val x = if (layoutDirection == LayoutDirection.Rtl) size.width + 8.dp.toPx() else -8.dp.toPx()
    drawLine(color, Offset(x, 4.dp.toPx()), Offset(x, size.height - 4.dp.toPx()), strokeWidth = 2.dp.toPx())
}

/**
 * A tap, and only a tap: released before the long-press timeout without moving. A long press goes on to select
 * text as usual, and a tap that only clears a selection ([enabled] false) opens nothing.
 */
private fun Modifier.quickTap(enabled: () -> Boolean, onTap: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        val wasEnabled = enabled()
        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
        if (up != null && wasEnabled) onTap()
    }
}
