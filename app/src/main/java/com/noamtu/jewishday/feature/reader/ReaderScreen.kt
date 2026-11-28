// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.reader.ReaderBlock
import com.noamtu.jewishday.core.reader.ReadingNote
import com.noamtu.jewishday.core.reader.TextHeading
import com.noamtu.jewishday.core.reader.styledSegment
import com.noamtu.jewishday.i18n.DateStyle
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.ui.components.readableWidth
import com.noamtu.jewishday.ui.theme.LocalGlassTheme
import com.noamtu.jewishday.ui.theme.glassBorder
import com.noamtu.jewishday.ui.theme.glassOr
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// The reader's body size at scale 1; pinching or the slider scales it.
private val BaseTextSize = 21.sp

// One press of the smaller or larger button.
private const val TextScaleStep = 0.1f

@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var sizeControlShown by rememberSaveable { mutableStateOf(false) }

    // Reading takes a while; the screen should not go dark in the middle of a daf.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Column(modifier = modifier.fillMaxSize()) {
        ReaderTopBar(
            title = state.title,
            hasPoints = state.portion?.hasPoints == true,
            showPoints = state.showPoints,
            sizeControlShown = sizeControlShown,
            onBack = onBack,
            onShowPoints = viewModel::setShowPoints,
            onToggleSizeControl = { sizeControlShown = !sizeControlShown },
        )
        if (sizeControlShown) {
            TextSizeControl(
                scale = state.textScale,
                onScale = viewModel::setTextScale,
                onDone = viewModel::commitTextScale,
            )
        }
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            shape = RoundedCornerShape(26.dp),
            color = glassOr(MaterialTheme.colorScheme.background),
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
                    ReaderLoad.Ready -> key(state.date) {
                        val listState = rememberLazyListState(state.scroll?.item ?: 0, state.scroll?.offset ?: 0)
                        RememberScroll(listState) { item, offset -> viewModel.saveScroll(state.date, item, offset) }
                        ReaderText(
                            state = state,
                            listState = listState,
                            onScale = { zoom -> viewModel.setTextScale(state.textScale * zoom) },
                            onScaleDone = viewModel::commitTextScale,
                        )
                    }
                }
            }
        }
        DayBar(
            state = state,
            onPrevious = viewModel::showPreviousDay,
            onNext = viewModel::showNextDay,
        )
    }
}

@Composable
private fun ReaderTopBar(
    title: UiText,
    hasPoints: Boolean,
    showPoints: Boolean,
    sizeControlShown: Boolean,
    onBack: () -> Unit,
    onShowPoints: (Boolean) -> Unit,
    onToggleSizeControl: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(ImageVector.vectorResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.reader_back))
        }
        Text(
            text = title.resolve(),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        // Only where the text is pointed: on an unpointed daf the switch would do nothing.
        if (hasPoints) {
            val pointsLabel = stringResource(R.string.reader_points)
            IconToggleButton(
                checked = showPoints,
                onCheckedChange = onShowPoints,
                modifier = Modifier.semantics { contentDescription = pointsLabel },
            ) {
                Text(
                    text = if (showPoints) "אָ" else "א",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (showPoints) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun TextSizeControl(scale: Float, onScale: (Float) -> Unit, onDone: () -> Unit) {
    fun step(by: Float) {
        onScale(scale + by)
        onDone()
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val smaller = stringResource(R.string.reader_text_smaller)
        val larger = stringResource(R.string.reader_text_larger)
        IconButton(
            onClick = { step(-TextScaleStep) },
            enabled = scale > MinTextScale,
            modifier = Modifier.semantics { contentDescription = smaller },
        ) {
            Text(text = "א", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
        }
        Spacer(Modifier.width(32.dp))
        IconButton(
            onClick = { step(TextScaleStep) },
            enabled = scale < MaxTextScale,
            modifier = Modifier.semantics { contentDescription = larger },
        ) {
            Text(text = "א", fontSize = 26.sp, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun ReaderText(
    state: ReaderUiState,
    listState: LazyListState,
    onScale: (Float) -> Unit,
    onScaleDone: () -> Unit,
) {
    val portion = state.portion ?: return
    // The pinch handler outlives this composition; it must call the latest lambdas, not the first.
    val scale by rememberUpdatedState(onScale)
    val scaleDone by rememberUpdatedState(onScaleDone)
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = BaseTextSize * state.textScale,
        lineHeight = 1.75.em,
        textDirection = TextDirection.Rtl,
        color = MaterialTheme.colorScheme.onSurface,
    )
    val noteStyle = bodyStyle.copy(fontSize = bodyStyle.fontSize * 0.85f, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // The text is Hebrew whatever language the app is in, so it is laid out right to left.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .readableWidth()
                .fillMaxSize()
                .pinchToScale({ scale(it) }, { scaleDone() }),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        ) {
            item(key = "header") { PortionHeader(state) }
            itemsIndexed(portion.blocks, key = { index, _ -> index }) { _, block ->
                when (block) {
                    is ReaderBlock.Heading -> BlockHeading(block.heading)
                    is ReaderBlock.Segment -> {
                        val text = remember(block.text, state.showPoints) { segmentText(block.text, state.showPoints) }
                        // A footnote reads smaller, set in under the paragraph it belongs to.
                        val style = if (block.note) noteStyle else bodyStyle
                        val padding = if (block.note) Modifier.padding(start = 16.dp, bottom = 14.dp) else Modifier.padding(bottom = 14.dp)
                        Text(text = text, style = style, modifier = padding)
                    }
                }
            }
        }
    }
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
        // Said plainly where the text shown is not exactly the day's daf.
        val note = when (state.portion?.plan?.note) {
            ReadingNote.WholeChapters -> R.string.reader_note_whole_chapters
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
        is TextHeading.Book -> MaterialTheme.typography.titleLarge to 20.dp
        is TextHeading.Section -> MaterialTheme.typography.titleMedium to 14.dp
        is TextHeading.Page -> MaterialTheme.typography.labelLarge to 6.dp
    }
    Text(
        text = text,
        style = style,
        color = if (heading is TextHeading.Page) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(top = top, bottom = 8.dp)
            .semantics { heading() },
    )
}

private fun segmentText(line: String, points: Boolean): AnnotatedString {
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
 * Two fingers scale the text; one finger is left to the list to scroll. The pinch is read before the
 * list sees it, so the list does not scroll while the text is being sized.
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
