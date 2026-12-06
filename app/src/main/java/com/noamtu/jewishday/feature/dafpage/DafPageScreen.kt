// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

import android.content.ClipData
import android.content.Context
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.Typeface
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.dafpage.BlockKind
import com.noamtu.jewishday.core.dafpage.DafPage
import com.noamtu.jewishday.core.dafpage.DafPageContent
import com.noamtu.jewishday.core.dafpage.DafPageSpec
import com.noamtu.jewishday.core.dafpage.DafPaper
import com.noamtu.jewishday.core.dafpage.PageBlock
import com.noamtu.jewishday.core.dafpage.PageSelection
import com.noamtu.jewishday.core.dafpage.PageViewport
import com.noamtu.jewishday.core.dafpage.PlacedRun
import com.noamtu.jewishday.core.dafpage.RunStyle
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.TextMeasure
import com.noamtu.jewishday.core.dafpage.drag
import com.noamtu.jewishday.core.dafpage.hebrewName
import com.noamtu.jewishday.core.dafpage.layOutDafPage
import com.noamtu.jewishday.core.dafpage.selectWord
import com.noamtu.jewishday.core.dafpage.selectedText
import com.noamtu.jewishday.core.dafpage.selectionBoxes
import com.noamtu.jewishday.core.dafpage.wordBox
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.i18n.uiText
import com.noamtu.jewishday.ui.theme.glassBorder
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The page view (tzurat hadaf): one amud set as a Vilna page (core's DafPageLayout.kt), drawn as real text, so it stays
// sharp at any zoom. Two fingers zoom it, one moves it; a swipe at the page's own width turns to the next or previous
// amud (to the right for the next, as a Hebrew book's pages turn). A tap on the Gemara opens its daf in the reader;
// a tap on a commentary or a margin entry opens it whole, to read and select.

// How far a page can be zoomed in, from fitting the screen's width.
private const val MaxZoom = 8f

// A double tap zooms to this, about where Rashi's script reads comfortably on a phone.
private const val DoubleTapZoom = 3f

// A swipe turns the page once it has gone this share of the screen's width.
private const val SwipeShare = 0.2f

// The page's own text can be chosen and copied: a long press chooses a word, its handles stretch the choice within that
// work, and the toolbar copies it. The one switch for it: false takes it out, and the page is as it was.
private const val PageTextSelectable = true

@Composable
fun DafPageScreen(
    onBack: () -> Unit,
    onOpenPortal: (ShasPage) -> Unit,
    onOpenReader: (page: ShasPage, line: String?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DafPageViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var opened by remember { mutableStateOf<PageBlock?>(null) }

    // Like the reader: a page takes a while, and the screen should not go dark in the middle of it.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(ImageVector.vectorResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.reader_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.page.hebrewName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.dafpage_name),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val portalLabel = stringResource(R.string.dafpage_open_portal)
            IconButton(
                onClick = { onOpenPortal(state.page) },
                modifier = Modifier.semantics { contentDescription = portalLabel },
            ) {
                Icon(ImageVector.vectorResource(R.drawable.ic_open_in_new), contentDescription = null)
            }
        }
        // The page lies on the theme's calm surface; the page itself is its own black on white, in every theme
        // (DafPaper), as a printed daf is.
        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = glassBorder(),
        ) {
            when (state.load) {
                DafPageLoad.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                DafPageLoad.Missing -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.dafpage_missing),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                DafPageLoad.Failed -> PageFailed(onOpenPortal = { onOpenPortal(state.page) })
                DafPageLoad.Ready -> state.content?.let { content ->
                    PageCanvas(
                        content = content,
                        onOpenPortal = { onOpenPortal(state.page) },
                        onTap = { block -> if (block.kind == BlockKind.Gemara) onOpenReader(state.page, block.address) else opened = block },
                        onSwipe = { towardsNext -> if (towardsNext) viewModel.showNext() else viewModel.showPrevious() },
                    )
                }
            }
        }
        AmudBar(state, onPrevious = viewModel::showPrevious, onNext = viewModel::showNext)
    }
    opened?.let { block -> BlockSheet(block, onDismiss = { opened = null }) }
}

// What the page view shows when an amud could not be set: a short word, and the amud as printed, on the Portal.
@Composable
private fun PageFailed(onOpenPortal: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.dafpage_failed),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        TextButton(onClick = onOpenPortal, modifier = Modifier.padding(top = 12.dp)) {
            Text(stringResource(R.string.dafpage_open_portal))
        }
    }
}

@Composable
private fun AmudBar(state: DafPageUiState, onPrevious: () -> Unit, onNext: () -> Unit) {
    // A Hebrew book's next page is to the left: the bar is laid out right to left, whatever the app's language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onPrevious, enabled = state.hasPrevious) {
                Icon(ImageVector.vectorResource(R.drawable.ic_arrow_forward), contentDescription = stringResource(R.string.dafpage_previous_amud))
            }
            Text(
                text = state.page.hebrewName,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconButton(onClick = onNext, enabled = state.hasNext) {
                Icon(ImageVector.vectorResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.dafpage_next_amud))
            }
        }
    }
}

/**
 * The page's fonts as Android paints them: square letters in Mekorot-Vilna (its bold for the openings, the head and the
 * margins' letters and titles), Rashi script in Mekorot (Medium, as dark as the print's). The same in the screenshot test.
 */
private class PagePaints(context: Context, private val spec: DafPageSpec) {
    private val square: Typeface = requireNotNull(ResourcesCompat.getFont(context, R.font.mekorot_vilna))
    private val squareBold: Typeface = requireNotNull(ResourcesCompat.getFont(context, R.font.mekorot_vilna_bold))
    private val rashi: Typeface = requireNotNull(ResourcesCompat.getFont(context, R.font.mekorot_medium))
    private val paints = RunStyle.entries.associateWith { style ->
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = when (style) {
                RunStyle.Comment, RunStyle.Margin -> rashi
                RunStyle.Gemara, RunStyle.Marker -> square
                else -> squareBold
            }
            textSize = spec.size(style)
            // Measured and drawn without hinting to whole pixels, so the page sets the same at every zoom.
            isLinearText = true
            isSubpixelText = true
        }
    }

    fun paint(style: RunStyle): Paint = paints.getValue(style)

    @Synchronized
    fun measure(text: String, style: RunStyle): Float = paint(style).measureText(text)
}

@Composable
private fun PageCanvas(
    content: DafPageContent,
    onOpenPortal: () -> Unit,
    onTap: (PageBlock) -> Unit,
    onSwipe: (towardsNext: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val spec = remember { DafPageSpec() }
    // The fonts, the layout and the recording each fail as this page's failure, not the app's.
    val paints = remember(context) { runCatching { PagePaints(context, spec) } }
    // Laid out away from the main thread: a page is a few thousand words.
    val page by produceState<Result<DafPage>?>(null, content, paints) {
        value = withContext(Dispatchers.Default) {
            paints.mapCatching { layOutDafPage(content, spec, TextMeasure(it::measure)) }
        }
    }
    val result = page ?: run {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    // Recorded once per page, then replayed at each zoom: text in a recording stays text, drawn sharp.
    val recorded = remember(result) {
        result.mapCatching { laidOut -> laidOut to record(laidOut, paints.getOrThrow()) }
            .onFailure { Log.w("DafPage", "Could not set ${content.page}", it) }
    }
    val (laidOut, picture) = recorded.getOrNull() ?: run {
        // Off the paper, the notice is the theme's again.
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { PageFailed(onOpenPortal) }
        return
    }
    val tap by rememberUpdatedState(onTap)
    val swipe by rememberUpdatedState(onSwipe)
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val toolbar = LocalTextToolbar.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    BoxWithConstraints(modifier = Modifier.fillMaxSize().clipToBounds()) {
        val viewWidth = constraints.maxWidth.toFloat()
        val viewHeight = constraints.maxHeight.toFloat()
        // Zoom (1 fits the width) and where the page's top left is drawn, kept per page.
        var zoom by remember(laidOut) { mutableFloatStateOf(1f) }
        var offset by remember(laidOut) { mutableStateOf(Offset.Zero) }

        // Where the page is at [atZoom], its top left proposed at [proposed]: kept on the screen.
        fun viewport(atZoom: Float = zoom, proposed: Offset = offset): PageViewport =
            PageViewport.shown(viewWidth, viewHeight, laidOut.width, laidOut.height, atZoom, proposed.x, proposed.y)

        fun clamp(proposed: Offset, atZoom: Float): Offset = viewport(atZoom, proposed).let { Offset(it.left, it.top) }

        // The words chosen to copy, per page, and whether a handle is being dragged.
        var selection by remember(laidOut) { mutableStateOf<PageSelection?>(null) }
        var dragging by remember(laidOut) { mutableStateOf(false) }
        val chosenBoxes = remember(laidOut, selection) { selection?.let(laidOut::selectionBoxes).orEmpty() }
        val handleRadius = with(density) { 10.dp.toPx() }
        val handleReach = with(density) { 28.dp.toPx() }
        // Where the canvas is in the window, for the toolbar.
        var origin by remember { mutableStateOf(Offset.Zero) }

        fun toScreen(x: Float, y: Float): Offset = viewport().toScreen(x, y).let { (sx, sy) -> Offset(sx, sy) }

        fun toPage(at: Offset): Offset = viewport().toPage(at.x, at.y).let { (px, py) -> Offset(px, py) }

        // The handles, on the screen, each with the word whose end it is: the start's under the right of the first word
        // (Hebrew reads from the right), the end's under the left of the last.
        fun handles(chosen: PageSelection): List<Pair<Offset, Int>> = listOfNotNull(
            laidOut.wordBox(chosen.first)?.let { toScreen(it.right, it.bottom) to chosen.first },
            laidOut.wordBox(chosen.last)?.let { toScreen(it.left, it.bottom) to chosen.last },
        )

        // A handle's round, hanging outwards from its corner [at]: the start's to the right, the end's to the left.
        fun handleCentre(start: Boolean, at: Offset) = Offset(if (start) at.x + handleRadius else at.x - handleRadius, at.y + handleRadius)

        // The handle a touch at [at] takes: its word.
        fun handleAt(at: Offset): Int? {
            val chosen = selection ?: return null
            return handles(chosen).mapIndexed { i, (corner, word) -> (handleCentre(i == 0, corner) - at).getDistance() to word }
                .filter { (distance, _) -> distance < handleReach }
                .minByOrNull { (distance, _) -> distance }?.second
        }

        // The toolbar's Copy, over the chosen words while they are not being dragged.
        val current = selection
        if (PageTextSelectable) {
            var shown by remember { mutableStateOf(false) }
            LaunchedEffect(current, dragging, zoom, offset, origin, chosenBoxes) {
                if (current == null || dragging || chosenBoxes.isEmpty()) {
                    if (shown) toolbar.hide()
                    shown = false
                    return@LaunchedEffect
                }
                val topLeft = toScreen(chosenBoxes.minOf { it.left }, chosenBoxes.minOf { it.top })
                val bottomRight = toScreen(chosenBoxes.maxOf { it.right }, chosenBoxes.maxOf { it.bottom })
                val rect = Rect(
                    topLeft.x.coerceIn(0f, viewWidth), topLeft.y.coerceIn(0f, viewHeight),
                    bottomRight.x.coerceIn(0f, viewWidth), bottomRight.y.coerceIn(0f, viewHeight),
                ).translate(origin)
                toolbar.showMenu(rect, onCopyRequested = {
                    val text = laidOut.selectedText(current)
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("", text))) }
                    selection = null
                })
                shown = true
            }
            DisposableEffect(laidOut) { onDispose { if (shown) toolbar.hide() } }
        }

        fun zoomTo(newZoom: Float, around: Offset) {
            val target = newZoom.coerceIn(1f, MaxZoom)
            offset = clamp(around - (around - offset) * (target / zoom), target)
            zoom = target
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { origin = it.positionInRoot() }
                .pointerInput(laidOut, viewWidth, viewHeight) {
                    detectTapGestures(
                        onTap = { at ->
                            // While words are chosen, a tap only lets them go (one on a handle keeps them).
                            if (selection != null) {
                                if (handleAt(at) == null) selection = null
                                return@detectTapGestures
                            }
                            val point = toPage(at)
                            laidOut.blockAt(point.x, point.y)?.let(tap)
                        },
                        onDoubleTap = { at -> zoomTo(if (zoom > 1.5f) 1f else DoubleTapZoom, at) },
                        onLongPress = if (!PageTextSelectable) null else { at ->
                            val point = toPage(at)
                            laidOut.selectWord(point.x, point.y)?.let {
                                selection = it
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        },
                    )
                }
                .pointerInput(laidOut, viewWidth, viewHeight) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // A handle, taken, moves its end of the chosen words (aiming a little over the finger, at the
                        // line the handle hangs from), and nothing else.
                        val grabbed = if (PageTextSelectable) handleAt(down.position) else null
                        if (grabbed != null) {
                            var moving: Int = grabbed
                            dragging = true
                            down.consume()
                            try {
                                do {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    val chosen = selection ?: break
                                    if (change.positionChanged()) {
                                        val point = toPage(change.position - Offset(0f, handleRadius * 2))
                                        val next = laidOut.drag(chosen, moving, point.x, point.y)
                                        moving = next.focus
                                        selection = next
                                    }
                                    event.changes.forEach { it.consume() }
                                } while (event.changes.any { it.pressed })
                            } finally {
                                dragging = false
                            }
                            return@awaitEachGesture
                        }
                        var pinched = false
                        var swiped = 0f
                        // A finger held still trembles a little: until it has moved past the touch slop (or a second
                        // finger comes), nothing moves and nothing is consumed, so a tap and a long press still reach
                        // the tap detector, which gives either up on any consumed change.
                        var travel = Offset.Zero
                        var moving = false
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            val change = event.calculateZoom()
                            var pan = event.calculatePan()
                            if (pressed >= 2) pinched = true
                            if (!moving) {
                                travel += pan
                                if (!pinched && change == 1f && travel.getDistance() <= viewConfiguration.touchSlop) continue
                                moving = true
                                pan = travel
                            }
                            if (change != 1f) zoomTo(zoom * change, event.calculateCentroid())
                            if (pan != Offset.Zero) {
                                offset = clamp(offset + pan, zoom)
                                // At the page's own width it cannot move sideways: a sideways drag turns it.
                                if (zoom <= 1.01f && !pinched) swiped += pan.x
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (!pinched && abs(swiped) > viewWidth * SwipeShare) swipe(swiped > 0)
                    }
                },
        ) {
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                val shown = viewport()
                val scale = shown.scale
                native.withTranslation(shown.left, shown.top) {
                    scale(scale, scale)
                    // The paper, then the page on it.
                    drawRect(0f, 0f, laidOut.width, laidOut.height, paperPaint)
                    chosenBoxes.forEach { drawRect(it.left, it.top, it.right, it.bottom, chosenPaint) }
                    drawPicture(picture)
                }
            }
            // The handles: a drop each, its point at the chosen words' corner.
            current?.let { chosen ->
                val handles = handles(chosen)
                handles.forEachIndexed { i, (at, _) ->
                    val start = i == 0
                    drawCircle(HandleColour, handleRadius, handleCentre(start, at))
                    drawRect(HandleColour, Offset(if (start) at.x else at.x - handleRadius, at.y), Size(handleRadius, handleRadius))
                }
            }
        }
    }
}

// A wide letter as the compositor's wide cut: its right and left halves as cut, [PlacedRun.wide] apart, and between
// them a thin slice of its middle (only its bar) drawn out to join them.
private fun drawWide(canvas: android.graphics.Canvas, run: PlacedRun, paint: Paint) {
    val glyph = run.width - run.wide
    val mid = run.x + glyph / 2
    val slice = glyph * 0.06f
    val top = run.baseline - paint.textSize * 2
    val bottom = run.baseline + paint.textSize
    canvas.withClip(run.x - glyph, top, mid, bottom) { drawText(run.text, run.x, run.baseline, paint) }
    canvas.withClip(mid + run.wide, top, run.x + run.width + glyph, bottom) {
        drawText(run.text, run.x + run.wide, run.baseline, paint)
    }
    canvas.withClip(mid, top, mid + run.wide, bottom) {
        translate(mid, 0f)
        scale(run.wide / slice, 1f)
        translate(-(mid - slice / 2), 0f)
        drawText(run.text, run.x, run.baseline, paint)
    }
}

// Under the paints' lock: it changes their colour and width, which a page being laid out meanwhile must not see.
private val paperPaint = Paint().apply { color = DafPaper.Paper }
private val chosenPaint = Paint().apply { color = DafPaper.Chosen }
private val HandleColour = Color(DafPaper.Handle)

private fun record(page: DafPage, paints: PagePaints): Picture = synchronized(paints) {
    val picture = Picture()
    val canvas = picture.beginRecording(page.width.toInt() + 1, page.height.toInt() + 1)
    val color = DafPaper.Ink
    page.runs.forEach { run ->
        val paint = paints.paint(run.style)
        paint.color = color
        // A justified line's letters may be widened a little, as the print widens them.
        paint.textScaleX = run.scaleX
        if (run.wide > 0f) drawWide(canvas, run, paint) else canvas.drawText(run.text, run.x, run.baseline, paint)
        paint.textScaleX = 1f
    }
    val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
        this.color = color
    }
    page.frames.forEach {
        // A frame with no height is a rule between two margin works.
        if (it.top == it.bottom) canvas.drawLine(it.left, it.top, it.right, it.bottom, frame) else canvas.drawRect(it.left, it.top, it.right, it.bottom, frame)
    }
    // The frames' ornament: a chain of small lozenges.
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    val lozenge = Path()
    page.ornament.forEach {
        lozenge.reset()
        lozenge.moveTo(it.x - it.rx, it.y)
        lozenge.lineTo(it.x, it.y - it.ry)
        lozenge.lineTo(it.x + it.rx, it.y)
        lozenge.lineTo(it.x, it.y + it.ry)
        lozenge.close()
        canvas.drawPath(lozenge, fill)
    }
    picture.endRecording()
    picture
}

// The reader's Hebrew serif, for the sheet a tap opens.
private val SheetFont = FontFamily(
    Font(R.font.noto_serif_hebrew, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
)

/** What was tapped, whole: its text to read and select, and what it is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlockSheet(block: PageBlock, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
        ) {
            Text(
                text = blockTitle(block).resolve(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 12.dp).semantics { heading() },
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                SelectionContainer {
                    Text(
                        text = block.plain,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = SheetFont,
                            fontSize = 20.sp,
                            lineHeight = 1.7.em,
                            textDirection = TextDirection.Rtl,
                            localeList = LocaleList("he"),
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

// "רש״י · 2a:5": the work, and where on the amud it is.
private fun blockTitle(block: PageBlock): UiText {
    val source = if (block.kind == BlockKind.Gemara) uiText(R.string.dafpage_gemara) else UiText.Verbatim(block.source)
    val address = block.address ?: return source
    return uiText(R.string.dafpage_block_title, source, UiText.Verbatim(address))
}
