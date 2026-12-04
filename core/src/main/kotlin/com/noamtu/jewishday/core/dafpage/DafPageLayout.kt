// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.dafpage

import androidx.compose.runtime.Immutable

// Sets an amud on a page the way the Vilna Shas does, from the text alone: our own layout, computed line by line with
// the fonts' real measurements; nothing is taken from any printed or digital page.
//
// The page, in page units (any scale; the app draws it to fit the screen and zooms it as a whole):
//
//   ┌ inner margin ┬──────────────── body ────────────────┬ outer margin ┐
//   │ Masoret      │ Rashi ─ 4 lines ─┬─ Tosafot 4 lines   │ Ein Mishpat   │
//   │ HaShas,      │ Rashi │ Gemara    │ Tosafot           │ …             │
//   │ Torah Or …   │ Rashi │ Gemara    │ Tosafot           │               │
//
// Rashi is always on the inner side (the binding's: the right of amud aleph, the left of amud bet), Tosafot on the outer.
// The two commentaries open the page with [DafPageSpec.openingLines] lines each across half the body, over the
// Gemara; then the Gemara runs down the middle between them. When one of the three runs out, the others take its room
// from there down, as on a printed page:
// - the Gemara ends first: Rashi and Tosafot widen to meet under it, each across half the body (one alone, the whole);
// - a commentary ends first: the Gemara widens into its column ("stairs"), and to the whole body once both have ended;
//   the other commentary, if the Gemara has ended too, takes the whole body.
// Every line is justified to its column but a paragraph's last. A perek opens with its first word large, in a frame
// [DafPageSpec.openingFrameLines] lines high, the column's lines set in beside it; the tractate's first amud opens
// with its first word larger still, in a tall frame centred over the Gemara, which begins under it.
// The margins list their works one under another, their titles level with the running head: Ein Mishpat in the outer
// margin, Masoret HaShas and Torah Or in the inner one, each entry there beside its Gemara line; the long works
// (Rabbeinu Chananel, Rav Nissim Gaon …, Gilyon HaShas last) fill the outer margin down to the body's foot, and run on
// across the foot of the page. A line is justified as the print justifies it: its spaces open,
// and past a point its letters widen a little instead, so no line gapes. An opening word stands in an ornamental frame.
//
// The proportions are the Vilna page's own, measured on a public-domain scan of its 1884 printing (Berakhot 2a, in
// that scan's pixels): the columns' widths and gutters, each text's line pitch, the margins' widths, the type sizes at
// which the page's fonts (Mekorot-Vilna for square letters, Mekorot for Rashi script) set the print's own lines in its
// columns. Only measurements were taken, nothing of the page.

/** Measures text in a style, in page units: the app's fonts on the phone, AWT's in the tests. */
public fun interface TextMeasure {
    public fun width(text: String, style: RunStyle): Float
}

/** The page's proportions and type sizes, in page units (the pixels of a 1687-pixel-wide scan of the print). */
@Immutable
public data class DafPageSpec(
    val pageWidth: Float = 1460f,
    val pagePadding: Float = 30f,
    // The outer margin (Ein Mishpat, the long commentaries) is wider than the inner one (Masoret HaShas, Torah Or).
    val outerMarginWidth: Float = 155f,
    val innerMarginWidth: Float = 65f,
    val marginGap: Float = 15f,
    // The Gemara's share of the body while both commentaries run beside it, and the gutters between the columns.
    val gemaraShare: Float = 0.405f,
    val columnGap: Float = 37f,
    // Type size and line pitch per text. The print sets its lines close: the Gemara's letters fill most of its pitch.
    val gemaraSize: Float = 34.5f,
    val gemaraLine: Float = 34f,
    val commentSize: Float = 22f,
    // A comment's dibbur hamatchil, in square letters as tall as the Rashi script's.
    val commentHeadSize: Float = 28f,
    val commentLine: Float = 30f,
    val marginSize: Float = 17.5f,
    val marginLine: Float = 21f,
    val marginTitleSize: Float = 21f,
    val headerSize: Float = 52f,
    val headerLine: Float = 72f,
    val openingSize: Float = 62f,
    val tractateOpeningSize: Float = 80f,
    val markerSize: Float = 16f,
    val openingLines: Int = 4,
    val openingFrameLines: Int = 3,
    // The room the tractate's opening frame takes, in Gemara lines; the frame itself is a little lower and shorter.
    val tractateOpeningLines: Int = 7,
    // A commentary's large first word: its size, and how many of the column's lines it stands beside.
    val leadSize: Float = 44f,
    val leadLines: Int = 2,
    // The space between the end of one column's text and the start of another's below it.
    val blockGap: Float = 2f,
    // A justified line's spaces open up to this many times a space; past that its letters widen, by up to [maxStretch].
    val maxSpace: Float = 2f,
    val maxStretch: Float = 1.08f,
) {
    public fun size(style: RunStyle): Float = when (style) {
        RunStyle.Gemara, RunStyle.GemaraBold -> gemaraSize
        RunStyle.Opening -> openingSize
        RunStyle.TractateOpening -> tractateOpeningSize
        RunStyle.Comment -> commentSize
        RunStyle.CommentHead -> commentHeadSize
        RunStyle.CommentLead -> leadSize
        RunStyle.Margin, RunStyle.MarginBold -> marginSize
        RunStyle.MarginTitle -> marginTitleSize
        RunStyle.Marker -> markerSize
        RunStyle.Header, RunStyle.Folio -> headerSize
    }
}

/**
 * A word (or part of one, in a style of its own) set on the page: drawn from [x] (its left edge) on [baseline], its
 * letters widened by [scaleX] where its line is justified so.
 */
@Immutable
public data class PlacedRun(
    val text: String,
    val style: RunStyle,
    val x: Float,
    val baseline: Float,
    val width: Float,
    // The block it belongs to, in [DafPage.blocks]; -1 for the running head.
    val block: Int,
    val scaleX: Float = 1f,
)

/** A thin rule round a rectangle: an opening word's frame; with no height, a rule between two margin works. */
@Immutable
public data class Frame(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** A small filled lozenge of a frame's ornament: its centre and its half-widths across and down. */
@Immutable
public data class Lozenge(val x: Float, val y: Float, val rx: Float, val ry: Float)

/** An amud set on its page. */
@Immutable
public data class DafPage(
    val width: Float,
    val height: Float,
    val runs: List<PlacedRun>,
    val frames: List<Frame>,
    val blocks: List<PageBlock>,
    val spec: DafPageSpec,
    val ornament: List<Lozenge> = emptyList(),
) {
    /** The block whose text is at ([x], [y]), for a tap: the nearest word on that line, within a little. */
    public fun blockAt(x: Float, y: Float): PageBlock? {
        val hit = runs.filter { it.block >= 0 }.minByOrNull { run ->
            val size = spec.size(run.style)
            val dy = when {
                y < run.baseline - size -> run.baseline - size - y
                y > run.baseline + size * 0.35f -> y - run.baseline - size * 0.35f
                else -> 0f
            }
            val dx = when {
                x < run.x -> run.x - x
                x > run.x + run.width -> x - run.x - run.width
                else -> 0f
            }
            dx + dy * 2
        } ?: return null
        val size = spec.size(hit.style)
        val near = x in hit.x - size..hit.x + hit.width + size && y in hit.baseline - size * 1.6f..hit.baseline + size
        return if (near) blocks[hit.block] else null
    }
}

/**
 * [text] as the page's fonts can draw it: they have no Hebrew geresh and gershayim (׳ ״), and draw the apostrophe and
 * the quotation mark in their place, shaped as the print's; nor a maqaf or an ellipsis.
 */
public fun printable(text: String): String =
    text.replace('׳', '\'').replace('״', '"').replace('־', '-').replace("…", "...")

/** Sets [content] on a page of [spec]'s proportions, measuring its text with [measure]. */
public fun layOutDafPage(content: DafPageContent, spec: DafPageSpec, measure: TextMeasure): DafPage =
    DafPageSetter(content, spec, measure).set()

// One word as the line breaker sees it: its pieces (a word may change style midway, as a headword's full stop does), its
// width, its block. A break ends the line before it; an opening word goes in its frame.
private class Token(
    val pieces: List<Run>,
    val width: Float,
    val block: Int,
    val breakBefore: Boolean = false,
    val centred: Boolean = false,
    val opening: Boolean = false,
    // The tractate's own first word: centred in a tall frame, the column starting under it.
    val tractateOpening: Boolean = false,
    // A commentary's first word on the amud, large, the lines beside it set in.
    val lead: Boolean = false,
    // What comes before an opening word in its block (its reference letters, מתני׳), set small over it in its frame.
    val caption: List<Run> = emptyList(),
)

// A column's horizontal place: its right edge (Hebrew lines start there) and its width.
private data class Column(val right: Float, val width: Float)

private class Flow(val tokens: List<Token>, val lineHeight: Float, val baseStyle: RunStyle) {
    var position = 0
    var y = 0f
    var column = Column(0f, 0f)

    // The frame of an opening word: lines above its bottom are set beside it, indented by its width.
    var frameBottom = Float.NEGATIVE_INFINITY
    var frameIndent = 0f

    val done: Boolean get() = position >= tokens.size

    fun copy(): Flow = Flow(tokens, lineHeight, baseStyle).also {
        it.position = position
        it.y = y
        it.column = column
        it.frameBottom = frameBottom
        it.frameIndent = frameIndent
    }
}

private class DafPageSetter(private val content: DafPageContent, private val spec: DafPageSpec, private val measure: TextMeasure) {
    private val runs = mutableListOf<PlacedRun>()
    private val frames = mutableListOf<Frame>()
    private val ornament = mutableListOf<Lozenge>()
    private val blocks = mutableListOf<PageBlock>()
    private val spaces = mutableMapOf<RunStyle, Float>()

    private fun space(style: RunStyle): Float = spaces.getOrPut(style) { measure.width(" ", style).takeIf { it > 0f } ?: (spec.size(style) * 0.25f) }

    fun set(): DafPage {
        val p = spec.pagePadding
        val leftMargin = if (content.innerOnRight) spec.outerMarginWidth else spec.innerMarginWidth
        val rightMargin = if (content.innerOnRight) spec.innerMarginWidth else spec.outerMarginWidth
        val bodyLeft = p + leftMargin + spec.marginGap
        val bodyRight = spec.pageWidth - p - rightMargin - spec.marginGap
        val top = p

        // The running head: the perek and tractate centred over the body, its words set wide apart as printed, and the
        // folio at its outer end.
        val headBaseline = top + spec.headerSize * 0.85f
        placeSpread(printable(content.header), RunStyle.Header, (bodyLeft + bodyRight) / 2, headBaseline, spec.headerSize * 0.9f)
        // The corner has the daf's number alone, as printed ("ב"; the amud bar below the page says which side).
        val folio = content.folio.trimEnd('.', ':')
        val folioWidth = measure.width(folio, RunStyle.Folio)
        val folioX = if (content.innerOnRight) bodyLeft else bodyRight - folioWidth
        runs += PlacedRun(folio, RunStyle.Folio, folioX, headBaseline, folioWidth, -1)
        val bodyTop = top + spec.headerLine

        val bodyBottom = setBody(bodyLeft, bodyRight, bodyTop)
        val marginsBottom = setMargins(top, bodyBottom)
        val height = maxOf(bodyBottom, marginsBottom) + p
        return DafPage(spec.pageWidth, height, runs.toList(), frames.toList(), blocks.toList(), spec, ornament.toList())
    }

    // The body: Rashi, the Gemara and Tosafot. Returns its bottom.
    private fun setBody(left: Float, right: Float, top: Float): Float {
        val width = right - left
        val gap = spec.columnGap
        val gemaraWidth = width * spec.gemaraShare
        val side = (width - gemaraWidth - 2 * gap) / 2
        val half = (width - gap) / 2
        val innerRight = content.innerOnRight

        fun sideColumn(onRight: Boolean) = if (onRight) Column(right, side) else Column(left + side, side)
        fun halfColumn(onRight: Boolean) = if (onRight) Column(right, half) else Column(left + half, half)
        val whole = Column(right, width)
        val centre = Column(right - side - gap, gemaraWidth)

        val gemara = flow(content.gemara, spec.gemaraLine, RunStyle.Gemara)
        // Tosafot's first word on the amud is set large, as is Rashi's where the amud opens a perek.
        val inner = flow(content.inner, spec.commentLine, RunStyle.Comment, lead = content.gemara.firstOrNull()?.opensPerek == true)
        val outer = flow(content.outer, spec.commentLine, RunStyle.Comment, lead = true)
        // Which side each commentary is on, to widen the Gemara into the right one.
        val onRight = mapOf(inner to innerRight, outer to !innerRight)
        listOf(gemara, inner, outer).forEach { it.y = top }

        // The Gemara's column, given which commentaries still run beside it.
        fun gemaraColumn(): Column {
            val besideRight = listOf(inner, outer).any { !it.done && onRight.getValue(it) }
            val besideLeft = listOf(inner, outer).any { !it.done && !onRight.getValue(it) }
            val r = if (besideRight) right - side - gap else right
            val l = if (besideLeft) left + side + gap else left
            return Column(r, r - l)
        }

        // The opening: the commentaries across the top of the body over the Gemara, half each, or one alone the whole.
        val opening = listOf(inner, outer).filterNot { it.done }
        if (opening.isNotEmpty() && !gemara.done) {
            opening.forEach { it.column = if (opening.size == 1) whole else halfColumn(onRight.getValue(it)) }
            val openingBottom = top + spec.openingLines * spec.commentLine
            opening.forEach { setLinesUntil(it, openingBottom) }
            gemara.y = opening.maxOf { it.y } + spec.blockGap
            if (!inner.done) inner.column = sideColumn(innerRight)
            if (!outer.done) outer.column = sideColumn(!innerRight)
        } else {
            if (!inner.done) inner.column = sideColumn(innerRight)
            if (!outer.done) outer.column = sideColumn(!innerRight)
        }
        // Commentary without a Gemara beside it (there is none on the amud) takes half the body, or the whole.
        if (gemara.done) {
            val alone = listOf(inner, outer).filterNot { it.done }
            alone.forEach { it.column = if (alone.size == 1) whole else halfColumn(onRight.getValue(it)) }
        } else {
            gemara.column = gemaraColumn()
        }

        // Then down the page: whichever runs out first gives up its room to the others.
        while (true) {
            val active = listOf(gemara, inner, outer).filterNot { it.done }
            if (active.isEmpty()) break
            val ends = active.associateWith { endOf(it) }
            val first = active.minBy { ends.getValue(it) }
            val end = ends.getValue(first)
            setLinesUntil(first, Float.POSITIVE_INFINITY)
            active.filter { it !== first }.forEach { setLinesUntil(it, end) }
            val rest = active.filter { !it.done }
            if (first === gemara) {
                // Under the Gemara, as printed: the commentary with more still to come widens over the Gemara's place,
                // the other runs on down its own column (one alone takes the whole body).
                if (rest.size == 1) {
                    rest.single().column = whole
                } else if (rest.size > 1) {
                    val longer = rest.maxBy { endOf(it) }
                    longer.column = if (onRight.getValue(longer)) Column(right, width - side - gap) else Column(right - side - gap, width - side - gap)
                }
                rest.forEach { it.y = maxOf(it.y, end + spec.blockGap) }
            } else if (!gemara.done) {
                gemara.column = gemaraColumn()
                gemara.y = maxOf(gemara.y, end + spec.blockGap)
            } else {
                rest.forEach {
                    it.column = whole
                    it.y = maxOf(it.y, end + spec.blockGap)
                }
            }
        }
        return listOf(gemara, inner, outer).maxOf { it.y }
    }

    // Where [flow] would end, set to its end in its present column.
    private fun endOf(flow: Flow): Float {
        val trial = flow.copy()
        while (!trial.done) setLine(trial, place = false)
        return trial.y
    }

    // Sets [flow]'s lines while each starts above [limit].
    private fun setLinesUntil(flow: Flow, limit: Float) {
        while (!flow.done && flow.y < limit) setLine(flow, place = true)
    }

    // Sets one line of [flow] at its present place (or only measures it, when not [place]), and moves it down.
    private fun setLine(flow: Flow, place: Boolean) {
        val tokens = flow.tokens
        var start = flow.position
        // An opening word takes its frame at the line's start, and the lines beside it are indented.
        val first = tokens[start]
        if (first.tractateOpening) {
            setTractateOpening(flow, first, place)
            flow.position = start + 1
            return
        }
        if (first.lead) {
            // Level with the first line, as printed, reaching a little into the second, which is set in beside it too.
            if (place) placeToken(first, flow.column.right, flow.y + flow.lineHeight * 1.02f)
            flow.frameBottom = flow.y + spec.leadLines * flow.lineHeight
            flow.frameIndent = first.width + space(flow.baseStyle) * 1.5f
            start++
            flow.position = start
            if (flow.done) {
                flow.y = flow.frameBottom
                return
            }
        } else if (first.opening) {
            val frameHeight = spec.openingFrameLines * flow.lineHeight
            val band = OpeningBand
            val pad = spec.gemaraSize * 0.3f
            val frameWidth = first.width + (pad + band) * 2
            if (place) {
                val frameRight = flow.column.right
                val frame = Frame(frameRight - frameWidth, flow.y + 3f, frameRight, flow.y + frameHeight - 3f)
                ornateFrame(frame, band)
                val inner = frame.top + band
                val captionSize = spec.markerSize
                val captioned = first.caption.isNotEmpty()
                val baseline = (inner + frame.bottom - band) / 2 + spec.openingSize * 0.3f + if (captioned) captionSize * 0.45f else 0f
                placeToken(first, frame.right - band - pad, baseline)
                placeCaption(first, (frame.left + frame.right) / 2, inner + captionSize * 1.05f)
            }
            flow.frameBottom = flow.y + frameHeight
            flow.frameIndent = frameWidth + spec.gemaraSize * 0.3f
            start++
            flow.position = start
            if (flow.done) {
                flow.y = flow.frameBottom
                return
            }
        }
        val indent = if (flow.y < flow.frameBottom - 0.5f) flow.frameIndent else 0f
        val available = flow.column.width - indent
        val spaceWidth = space(flow.baseStyle)

        // As many words as fit; a break, or an opening word, ends the line before itself.
        var end = start
        var natural = 0f
        while (end < tokens.size) {
            val token = tokens[end]
            if (end > start && (token.breakBefore || token.opening)) break
            val added = if (end == start) token.width else spaceWidth + token.width
            if (end > start && natural + added > available) break
            natural += added
            end++
        }
        val endsParagraph = end >= tokens.size || tokens[end].breakBefore || tokens[end].opening
        if (place) {
            val line = tokens.subList(start, end)
            val baseline = flow.y + flow.lineHeight * 0.74f
            val lineRight = flow.column.right - indent
            val centred = line.first().centred
            // Justified: the spaces open, and where they would open too far, the letters widen a little instead.
            var scale = 1f
            var gap = spaceWidth
            if (!endsParagraph && !centred && line.size > 1) {
                val spaces = line.size - 1
                val letters = natural - spaces * spaceWidth
                gap = (available - letters) / spaces
                if (gap > spaceWidth * spec.maxSpace) {
                    scale = ((available - spaces * spaceWidth * spec.maxSpace) / letters).coerceIn(1f, spec.maxStretch)
                    gap = (available - letters * scale) / spaces
                }
            }
            var x = if (centred) lineRight - (available - natural) / 2 else lineRight
            line.forEach { token ->
                placeToken(token, x, baseline, scale)
                x -= token.width * scale + gap
            }
        }
        flow.position = end
        flow.y += flow.lineHeight
        // A flow ends below an opening frame it has not filled.
        if (flow.done) flow.y = maxOf(flow.y, flow.frameBottom)
    }

    // The tractate's first word: in a tall frame centred in the column, the column going on under it. The print sets
    // nothing else in that frame, so the word's caption (מתני׳, its reference letters) is left out there.
    private fun setTractateOpening(flow: Flow, token: Token, place: Boolean) {
        val height = spec.tractateOpeningLines * flow.lineHeight
        if (place) {
            val column = flow.column
            val band = TractateBand
            val width = minOf(column.width, maxOf(token.width + spec.tractateOpeningSize * 0.9f + band * 2, column.width * 0.56f))
            val right = column.right - (column.width - width) / 2
            // As printed: an empty line or so over the frame, less under it.
            val frame = Frame(right - width, flow.y + flow.lineHeight * 1.3f, right, flow.y + height - flow.lineHeight * 0.8f)
            ornateFrame(frame, band)
            val centre = (frame.left + frame.right) / 2
            val baseline = (frame.top + frame.bottom) / 2 + spec.tractateOpeningSize * 0.28f
            placeToken(token, centre + token.width / 2, baseline)
        }
        flow.y += height
    }

    // A frame as a printed opening's: two thin rules, and between them a chain of lozenges, a square one at each corner.
    private fun ornateFrame(frame: Frame, band: Float) {
        frames += frame
        frames += Frame(frame.left + band, frame.top + band, frame.right - band, frame.bottom - band)
        val half = band / 2
        val left = frame.left + half
        val right = frame.right - half
        val top = frame.top + half
        val bottom = frame.bottom - half
        listOf(left to top, right to top, left to bottom, right to bottom).forEach { (x, y) -> ornament += Lozenge(x, y, half * 0.8f, half * 0.8f) }
        // Along each side, lozenges long that way, as many as fit at a pitch near the band's width.
        fun run(from: Float, to: Float, at: (Float) -> Lozenge) {
            val count = ((to - from) / (band * 1.15f)).toInt().coerceAtLeast(1)
            val step = (to - from) / count
            for (i in 0 until count) ornament += at(from + step * (i + 0.5f))
        }
        run(left + half, right - half) { x -> Lozenge(x, top, half * 0.95f, half * 0.45f) }
        run(left + half, right - half) { x -> Lozenge(x, bottom, half * 0.95f, half * 0.45f) }
        run(top + half, bottom - half) { y -> Lozenge(left, y, half * 0.45f, half * 0.95f) }
        run(top + half, bottom - half) { y -> Lozenge(right, y, half * 0.45f, half * 0.95f) }
    }

    // An opening word's caption (its reference letters, מתני׳), centred on [centre].
    private fun placeCaption(token: Token, centre: Float, baseline: Float) {
        val words = token.caption.map { it.copy(text = it.text.trim()) }.filter { it.text.isNotEmpty() }
        if (words.isEmpty()) return
        val widths = words.map { measure.width(it.text, it.style) }
        val total = widths.sum() + space(RunStyle.Marker) * (words.size - 1)
        var x = centre + total / 2
        words.forEachIndexed { i, word ->
            x -= widths[i]
            runs += PlacedRun(word.text, word.style, x, baseline, widths[i], token.block)
            x -= space(RunStyle.Marker)
        }
    }

    // Places a word's pieces right to left from [right], their letters widened by [scale].
    private fun placeToken(token: Token, right: Float, baseline: Float, scale: Float = 1f) {
        var x = right
        for (piece in token.pieces) {
            val w = measure.width(piece.text, piece.style) * scale
            x -= w
            // A marker sits raised, as a printed page's small reference letters do.
            val lift = if (piece.style == RunStyle.Marker) spec.gemaraSize * 0.3f else 0f
            runs += PlacedRun(piece.text, piece.style, x, baseline - lift, w, token.block, scale)
        }
    }

    // A line of words centred on [centre], [gap] apart, right to left.
    private fun placeSpread(text: String, style: RunStyle, centre: Float, baseline: Float, gap: Float) {
        val words = text.split(' ').filter(String::isNotEmpty)
        val widths = words.map { measure.width(it, style) }
        var x = centre + (widths.sum() + gap * (words.size - 1)) / 2
        words.forEachIndexed { i, word ->
            x -= widths[i]
            runs += PlacedRun(word, style, x, baseline, widths[i], -1)
            x -= gap
        }
    }

    // Splits blocks into words. Runs that meet without a space join into one word (a headword and its full stop).
    // A margin work's title is centred over it. A [lead] flow's first word is set large ([RunStyle.CommentLead]).
    // A [runOn] flow's entries run on, one after another, as across the foot of the page; its [inlineTitle] opens it.
    private fun flow(
        source: List<PageBlock>,
        lineHeight: Float,
        baseStyle: RunStyle,
        centredTitle: String? = null,
        lead: Boolean = false,
        runOn: Boolean = false,
        inlineTitle: String? = null,
    ): Flow {
        val tokens = mutableListOf<Token>()
        if (centredTitle != null) {
            centredTitle.split(' ').filter(String::isNotEmpty).forEach { word ->
                val printed = printable(word)
                tokens += Token(listOf(Run(printed, RunStyle.MarginTitle)), measure.width(printed, RunStyle.MarginTitle), -1, centred = true)
            }
        }
        inlineTitle?.split(' ')?.filter(String::isNotEmpty)?.forEachIndexed { i, word ->
            val printed = printable(word)
            tokens += Token(listOf(Run(printed, RunStyle.MarginTitle)), measure.width(printed, RunStyle.MarginTitle), -1, breakBefore = i == 0)
        }
        var atTop = tokens.isEmpty()
        source.forEachIndexed { blockNumber, block ->
            val blockIndex = blocks.size
            blocks += block
            val words = mutableListOf<MutableList<Run>>()
            var joinNext = false
            for (run in block.runs) {
                val parts = run.text.split(' ')
                parts.forEachIndexed { i, part ->
                    if (part.isNotEmpty()) {
                        val piece = Run(printable(part), run.style)
                        if (i == 0 && joinNext && words.isNotEmpty()) words.last() += piece else words += mutableListOf(piece)
                    }
                }
                joinNext = !run.text.endsWith(' ')
            }
            // A standalone line ("הדרן עלך …") and a margin entry start a line; a perek opens after one.
            val margin = baseStyle == RunStyle.Margin
            // A perek's opening word is its first real word: its reference letters and a מתני׳ go over it, small.
            val framed = block.opensPerek && !margin
            val tractateFirst = framed && atTop && content.page.amud == content.page.tractate.first
            val openingWord = if (block.opensPerek) words.indexOfFirst { pieces -> !isLabel(pieces) }.coerceAtLeast(0) else 0
            val caption = if (framed) words.take(openingWord).flatten().map { it.copy(text = it.text + " ") } else emptyList()
            words.forEachIndexed { i, pieces ->
                if (framed && i < openingWord) return@forEachIndexed
                val opening = i == openingWord && framed
                val boldOpening = i == openingWord && block.opensPerek && !opening
                val leadWord = lead && tokens.isEmpty()
                val styled = when {
                    leadWord -> pieces.map { it.copy(style = RunStyle.CommentLead) }
                    opening && tractateFirst -> pieces.map { it.copy(style = RunStyle.TractateOpening) }
                    opening -> pieces.map { it.copy(style = RunStyle.Opening) }
                    boldOpening -> pieces.map { if (it.style == RunStyle.Gemara) it.copy(style = RunStyle.GemaraBold) else it }
                    else -> pieces
                }
                val breakBefore = i == (if (framed) openingWord else 0) &&
                    (block.standalone || (margin && !runOn) || block.opensPerek || (blockNumber > 0 && source[blockNumber - 1].standalone))
                tokens += Token(
                    pieces = styled,
                    width = styled.sumOf { measure.width(it.text, it.style).toDouble() }.toFloat(),
                    block = blockIndex,
                    breakBefore = breakBefore || (centredTitle != null && i == 0 && blockNumber == 0),
                    centred = block.standalone,
                    opening = opening,
                    tractateOpening = opening && tractateFirst,
                    lead = leadWord,
                    caption = if (opening) caption else emptyList(),
                )
            }
            if (words.isNotEmpty()) atTop = false
        }
        return Flow(tokens, lineHeight, baseStyle)
    }

    // A reference letter, or the bold מתני׳ / גמ׳ that opens a mishnah or its Gemara.
    private fun isLabel(pieces: List<Run>): Boolean =
        pieces.all { it.style == RunStyle.Marker } || pieces.joinToString("") { it.text } in setOf("מתני׳", "גמ׳", "מתני'", "גמ'")

    // The margins. The fixed works keep to their own side, the outer one's stacked from the top (Ein Mishpat), the
    // inner one's each level with the Gemara line it refers to, or as close under it as the entries before allow
    // (Masoret HaShas, Torah Or). A side's first work is titled at its head, a later one where its first entry is. The
    // long works follow, each under its title and a rule, in the outer margin while it has room beside the body, the
    // foot works (Gilyon HaShas) last; what does not fit runs on across the foot of the page, a work that starts there
    // opening with its title. Returns the bottom of it all.
    private fun setMargins(top: Float, bodyBottom: Float): Float {
        val p = spec.pagePadding
        val inner = spec.innerMarginWidth
        val outer = spec.outerMarginWidth
        val columns = mapOf(
            MarginSide.Inner to if (content.innerOnRight) Column(spec.pageWidth - p, inner) else Column(p + inner, inner),
            MarginSide.Outer to if (content.innerOnRight) Column(p + outer, outer) else Column(spec.pageWidth - p, outer),
        )
        // Where each Gemara segment's first line is, by its address: the baseline its margin entries line up with.
        val anchors = runs.filter { it.block >= 0 && blocks[it.block].kind == BlockKind.Gemara }
            .groupBy { blocks[it.block].address }
            .mapValues { (_, placed) -> placed.minOf { it.baseline } }
        val bottoms = mutableMapOf(MarginSide.Inner to top, MarginSide.Outer to top)
        val gap = spec.marginLine * 0.5f
        for ((side, column) in columns) {
            val works = content.margins.filter { it.fixedSide == side && !it.foot }
            if (works.isEmpty()) continue
            val titled = mutableSetOf(works.first())
            var y = flow(emptyList(), spec.marginLine, RunStyle.Margin, centredTitle = works.first().title).let { title ->
                title.column = column
                title.y = top
                setLinesUntil(title, Float.POSITIVE_INFINITY)
                title.y
            }
            val beside = side == MarginSide.Inner
            val entries = works.flatMap { work -> work.blocks.map { work to it } }
                .let { all -> if (beside) all.sortedBy { (_, block) -> anchors[block.address] ?: top } else all }
            for ((work, block) in entries) {
                val newTitle = work !in titled
                titled += work
                if (newTitle) y = rule(column, y + gap / 2) + gap / 2
                val flow = flow(listOf(block), spec.marginLine, RunStyle.Margin, centredTitle = work.title.takeIf { newTitle })
                flow.column = column
                val level = anchors[block.address]?.takeIf { beside }?.let { it - spec.marginLine * 0.74f } ?: y
                flow.y = maxOf(y, level)
                setLinesUntil(flow, Float.POSITIVE_INFINITY)
                y = flow.y
            }
            bottoms[side] = y
        }

        // The long works, down the margins beside the body: a line starts only where it ends above the body's foot.
        val limit = bodyBottom - spec.marginLine + 0.5f
        val overflow = mutableListOf<Flow>()
        // The foot works (Gilyon HaShas) come last: in a margin where one has room, else across the foot.
        for (work in content.margins.filter { it.fixedSide == null }.sortedBy { it.foot }) {
            // The inner margin is too narrow for a long work's lines: the print keeps them to the outer one.
            val side = MarginSide.Outer.takeIf { bottoms.getValue(it) + spec.marginLine * 3 < limit }
            if (side == null) {
                overflow += flow(work.blocks, spec.marginLine, RunStyle.Margin, runOn = true, inlineTitle = work.title)
                continue
            }
            val start = bottoms.getValue(side)
            val y = if (start > top) rule(columns.getValue(side), start + gap / 2) + gap / 2 else start
            val flow = flow(work.blocks, spec.marginLine, RunStyle.Margin, centredTitle = work.title)
            flow.column = columns.getValue(side)
            flow.y = y
            setLinesUntil(flow, limit)
            bottoms[side] = flow.y
            if (!flow.done) overflow += flow
        }

        // The foot: across the whole page, under the body and the margins.
        var y = maxOf(bodyBottom, bottoms.values.max())
        if (overflow.isEmpty()) return y
        y = rule(Column(spec.pageWidth - p, spec.pageWidth - 2 * p), y + gap) + gap
        val foot = Column(spec.pageWidth - p, spec.pageWidth - 2 * p)
        for (flow in overflow) {
            flow.column = foot
            flow.y = y
            flow.frameBottom = Float.NEGATIVE_INFINITY
            setLinesUntil(flow, Float.POSITIVE_INFINITY)
            y = flow.y
        }
        return y
    }

    // A short rule centred in [column] at [y], as between two works in a margin; returns [y].
    private fun rule(column: Column, y: Float): Float {
        val centre = column.right - column.width / 2
        val half = minOf(column.width * 0.3f, spec.marginLine * 2.5f)
        frames += Frame(centre - half, y, centre + half, y)
        ornament += Lozenge(centre, y, spec.marginLine * 0.22f, spec.marginLine * 0.16f)
        return y
    }

    private companion object {
        // The ornamental band of a perek's opening frame and of the tractate's.
        const val OpeningBand = 9f
        const val TractateBand = 17f
    }
}
