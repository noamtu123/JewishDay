// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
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
import com.noamtu.jewishday.core.dafpage.DafPaper
import com.noamtu.jewishday.core.dafpage.DafPageContent
import com.noamtu.jewishday.core.dafpage.DafPageSpec
import com.noamtu.jewishday.core.dafpage.PageBlock
import com.noamtu.jewishday.core.dafpage.PlacedRun
import com.noamtu.jewishday.core.dafpage.RunStyle
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.TextMeasure
import com.noamtu.jewishday.core.dafpage.hebrewName
import com.noamtu.jewishday.core.dafpage.layOutDafPage
import com.noamtu.jewishday.feature.commentary.sizeText
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.i18n.uiText
import com.noamtu.jewishday.ui.theme.glassBorder
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The experimental page view: one amud set as a Vilna page (core's DafPageLayout.kt), drawn as real text, so it stays
// sharp at any zoom. Two fingers zoom it, one moves it; a swipe at the page's own width turns to the next or previous
// amud (to the right for the next, as a Hebrew book's pages turn). A tap on the Gemara opens its daf in the reader;
// a tap on a commentary or a margin entry opens it whole, to read and select.

// How far a page can be zoomed in, from fitting the screen's width.
private const val MaxZoom = 8f

// A double tap zooms to this, about where Rashi's script reads comfortably on a phone.
private const val DoubleTapZoom = 3f

// A swipe turns the page once it has gone this share of the screen's width.
private const val SwipeShare = 0.2f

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
                    text = stringResource(R.string.dafpage_experimental),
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
        if (state.missingBytes > 0 && state.load == DafPageLoad.Ready) {
            PacksNotice(state, onDownload = viewModel::downloadPacks)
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

// Rashi and Tosafot come with the app; the margins' commentaries (Rabbeinu Chananel, Gilyon HaShas …) are in the
// Bavli's download, and appear once it is on the phone.
@Composable
private fun PacksNotice(state: DafPageUiState, onDownload: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.dafpage_packs_missing),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (state.downloading) {
            CircularProgressIndicator(modifier = Modifier.padding(12.dp).padding(2.dp), strokeWidth = 2.dp)
        } else {
            TextButton(onClick = onDownload) {
                Text(uiText(R.string.dafpage_download_packs, sizeText(state.missingBytes)).resolve())
            }
        }
    }
}

// What the page view shows when an amud could not be set: a short word, and the amud as printed, on the Portal.
@Composable
private fun PageFailed(onOpenPortal: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SelectionContainer {
            Text(
                text = stringResource(R.string.dafpage_failed),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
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

    BoxWithConstraints(modifier = Modifier.fillMaxSize().clipToBounds()) {
        val viewWidth = constraints.maxWidth.toFloat()
        val viewHeight = constraints.maxHeight.toFloat()
        val fit = viewWidth / laidOut.width
        // Zoom (1 fits the width) and where the page's top left is drawn, kept per page.
        var zoom by remember(laidOut) { mutableFloatStateOf(1f) }
        var offset by remember(laidOut) { mutableStateOf(Offset.Zero) }

        fun clamp(proposed: Offset, scale: Float): Offset {
            val width = laidOut.width * scale
            val height = laidOut.height * scale
            val x = if (width <= viewWidth) (viewWidth - width) / 2 else proposed.x.coerceIn(viewWidth - width, 0f)
            val y = if (height <= viewHeight) 0f else proposed.y.coerceIn(viewHeight - height, 0f)
            return Offset(x, y)
        }

        fun zoomTo(newZoom: Float, around: Offset) {
            val target = newZoom.coerceIn(1f, MaxZoom)
            val old = fit * zoom
            val new = fit * target
            offset = clamp(around - (around - offset) * (new / old), new)
            zoom = target
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(laidOut) {
                    detectTapGestures(
                        onTap = { at ->
                            val scale = fit * zoom
                            laidOut.blockAt((at.x - offset.x) / scale, (at.y - offset.y) / scale)?.let(tap)
                        },
                        onDoubleTap = { at -> zoomTo(if (zoom > 1.5f) 1f else DoubleTapZoom, at) },
                    )
                }
                .pointerInput(laidOut) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var pinched = false
                        var swiped = 0f
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            val change = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (pressed >= 2) pinched = true
                            if (change != 1f) zoomTo(zoom * change, event.calculateCentroid())
                            if (pan != Offset.Zero) {
                                offset = clamp(offset + pan, fit * zoom)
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
                val scale = fit * zoom
                val shown = clamp(offset, scale)
                native.withTranslation(shown.x, shown.y) {
                    scale(scale, scale)
                    // The paper, then the page on it.
                    drawRect(0f, 0f, laidOut.width, laidOut.height, paperPaint)
                    drawPicture(picture)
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
