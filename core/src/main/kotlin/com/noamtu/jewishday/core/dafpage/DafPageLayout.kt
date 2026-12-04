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
// The margins list their works one under another, their titles level with the running head: Ein Mishpat and Gilyon
// HaShas in the outer margin, Masoret HaShas and Torah Or in the inner one, each entry there beside its Gemara line;
// the long works (Rabbeinu Chananel …) go to whichever margin is shorter so far.
//
// The proportions are the Vilna page's own, measured on a public-domain scan of its 1884 printing (Berakhot 2a): the
// columns' widths, each text's line pitch, the margins' widths. Only measurements were taken, nothing of the page.

/** Measures text in a style, in page units: the app's fonts on the phone, AWT's in the tests. */
public fun interface TextMeasure {
    public fun width(text: String, style: RunStyle): Float
}

/** The page's proportions and type sizes, in page units. */
@Immutable
public data class DafPageSpec(
    val pageWidth: Float = 1000f,
    val pagePadding: Float = 20f,
    // The outer margin (Ein Mishpat, the long commentaries) is wider than the inner one (Masoret HaShas, Torah Or).
    val outerMarginWidth: Float = 112f,
    val innerMarginWidth: Float = 74f,
    val marginGap: Float = 12f,
    // The Gemara's share of the body while both commentaries run beside it.
    val gemaraShare: Float = 0.417f,
    val columnGap: Float = 15f,
    // Font size and line pitch per style group. Vilna sets its lines close: Rashi's pitch is 0.84 of the Gemara's,
    // the margins' 0.67 of Rashi's.
    val gemaraSize: Float = 20f,
    val gemaraLine: Float = 23.4f,
    val commentSize: Float = 14.4f,
    val commentLine: Float = 19.7f,
    val marginSize: Float = 9.6f,
    val marginLine: Float = 13.2f,
    val marginTitleSize: Float = 10.6f,
    val headerSize: Float = 26f,
    val headerLine: Float = 40f,
    val openingSize: Float = 46f,
    val tractateOpeningSize: Float = 64f,
    val markerSize: Float = 10f,
    val openingLines: Int = 4,
    val openingFrameLines: Int = 3,
    // The tractate's opening frame, in Gemara lines.
    val tractateOpeningLines: Int = 7,
    // A commentary's large first word: its size, and how many of the column's lines it stands beside.
    val leadSize: Float = 27f,
    val leadLines: Int = 2,
    // The space between the end of one column's text and the start of another's below it.
    val blockGap: Float = 5f,
) {
    public fun size(style: RunStyle): Float = when (style) {
        RunStyle.Gemara, RunStyle.GemaraBold -> gemaraSize
        RunStyle.Opening -> openingSize
        RunStyle.TractateOpening -> tractateOpeningSize
        RunStyle.Comment, RunStyle.CommentHead -> commentSize
        RunStyle.CommentLead -> leadSize
        RunStyle.Margin, RunStyle.MarginBold -> marginSize
        RunStyle.MarginTitle -> marginTitleSize
        RunStyle.Marker -> markerSize
        RunStyle.Header, RunStyle.Folio -> headerSize
    }
}

/** A word (or part of one, in a style of its own) set on the page: drawn from [x] (its left edge) on [baseline]. */
@Immutable
public data class PlacedRun(
    val text: String,
    val style: RunStyle,
    val x: Float,
    val baseline: Float,
    val width: Float,
    // The block it belongs to, in [DafPage.blocks]; -1 for the running head.
    val block: Int,
)

/** A frame drawn round a perek's opening word. */
@Immutable
public data class Frame(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** An amud set on its page. */
@Immutable
public data class DafPage(
    val width: Float,
    val height: Float,
    val runs: List<PlacedRun>,
    val frames: List<Frame>,
    val blocks: List<PageBlock>,
    val spec: DafPageSpec,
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

        // The running head: the perek and tractate centred over the body, the folio at its outer end.
        val headBaseline = top + spec.headerSize * 0.9f
        placeCentred(content.header, RunStyle.Header, (bodyLeft + bodyRight) / 2, headBaseline)
        val folioWidth = measure.width(content.folio, RunStyle.Folio)
        val folioX = if (content.innerOnRight) bodyLeft else bodyRight - folioWidth
        runs += PlacedRun(content.folio, RunStyle.Folio, folioX, headBaseline, folioWidth, -1)
        val bodyTop = top + spec.headerLine

        val bodyBottom = setBody(bodyLeft, bodyRight, bodyTop)
        val marginsBottom = setMargins(top)
        val height = maxOf(bodyBottom, marginsBottom) + p
        return DafPage(spec.pageWidth, height, runs.toList(), frames.toList(), blocks.toList(), spec)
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
                // The commentaries meet under the Gemara.
                rest.forEach {
                    it.column = if (rest.size == 1) whole else halfColumn(onRight.getValue(it))
                    it.y = maxOf(it.y, end + spec.blockGap)
                }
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
            if (place) placeToken(first, flow.column.right, flow.y + flow.lineHeight * (spec.leadLines - 1 + 0.74f))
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
            val pad = spec.gemaraSize * 0.4f
            val frameWidth = first.width + pad * 2
            if (place) {
                val frameRight = flow.column.right
                val frame = Frame(frameRight - frameWidth, flow.y + pad * 0.3f, frameRight, flow.y + frameHeight - pad * 0.3f)
                frames += frame
                val captionSize = spec.gemaraSize * 0.7f
                val baseline = (frame.top + frame.bottom) / 2 + spec.openingSize * 0.32f + if (first.caption.isEmpty()) 0f else captionSize * 0.5f
                placeToken(first, frame.right - pad, baseline)
                placeCaption(first, (frame.left + frame.right) / 2, frame.top + captionSize * 1.15f)
            }
            flow.frameBottom = flow.y + frameHeight
            flow.frameIndent = frameWidth + spec.gemaraSize * 0.4f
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
            val stretch = if (!endsParagraph && !centred && line.size > 1) (available - natural) / (line.size - 1) else 0f
            var x = if (centred) lineRight - (available - natural) / 2 else lineRight
            line.forEachIndexed { i, token ->
                placeToken(token, x, baseline)
                x -= token.width + spaceWidth + (if (i < line.size - 1) stretch else 0f)
            }
        }
        flow.position = end
        flow.y += flow.lineHeight
        // A flow ends below an opening frame it has not filled.
        if (flow.done) flow.y = maxOf(flow.y, flow.frameBottom)
    }

    // The tractate's first word: in a tall frame centred in the column, its caption (מתני׳ …) small over it; the column
    // goes on under the frame.
    private fun setTractateOpening(flow: Flow, token: Token, place: Boolean) {
        val height = spec.tractateOpeningLines * flow.lineHeight
        if (place) {
            val column = flow.column
            val width = minOf(column.width, maxOf(token.width + spec.tractateOpeningSize * 0.9f, column.width * 0.72f))
            val right = column.right - (column.width - width) / 2
            val gap = flow.lineHeight * 0.3f
            val frame = Frame(right - width, flow.y + gap, right, flow.y + height - gap)
            frames += frame
            // An inner frame, as a printed opening's border is double.
            val inset = spec.gemaraSize * 0.22f
            frames += Frame(frame.left + inset, frame.top + inset, frame.right - inset, frame.bottom - inset)
            val centre = (frame.left + frame.right) / 2
            val baseline = (frame.top + frame.bottom) / 2 + spec.tractateOpeningSize * 0.36f
            placeToken(token, centre + token.width / 2, baseline)
            placeCaption(token, centre, frame.top + inset + spec.markerSize * 1.4f)
        }
        flow.y += height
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

    // Places a word's pieces right to left from [right].
    private fun placeToken(token: Token, right: Float, baseline: Float) {
        var x = right
        for (piece in token.pieces) {
            val w = measure.width(piece.text, piece.style)
            x -= w
            // A marker sits raised, as a printed page's small reference letters do.
            val lift = if (piece.style == RunStyle.Marker) spec.gemaraSize * 0.35f else 0f
            runs += PlacedRun(piece.text, piece.style, x, baseline - lift, w, token.block)
        }
    }

    private fun placeCentred(text: String, style: RunStyle, centre: Float, baseline: Float) {
        val w = measure.width(text, style)
        runs += PlacedRun(text, style, centre - w / 2, baseline, w, -1)
    }

    // Splits blocks into words. Runs that meet without a space join into one word (a headword and its full stop).
    // A margin work's title is centred over it. A [lead] flow's first word is set large ([RunStyle.CommentLead]).
    private fun flow(source: List<PageBlock>, lineHeight: Float, baseStyle: RunStyle, centredTitle: String? = null, lead: Boolean = false): Flow {
        val tokens = mutableListOf<Token>()
        if (centredTitle != null) {
            centredTitle.split(' ').filter(String::isNotEmpty).forEach { word ->
                tokens += Token(listOf(Run(word, RunStyle.MarginTitle)), measure.width(word, RunStyle.MarginTitle), -1, centred = true)
            }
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
                        if (i == 0 && joinNext && words.isNotEmpty()) words.last() += Run(part, run.style) else words += mutableListOf(Run(part, run.style))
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
                    (block.standalone || margin || block.opensPerek || (blockNumber > 0 && source[blockNumber - 1].standalone))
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

    // The margins. The fixed works keep to their own side, the outer one's stacked from the top (Ein Mishpat, Gilyon
    // HaShas), the inner one's each level with the Gemara line it refers to, or as close under it as the entries before
    // allow (Masoret HaShas, Torah Or). A side's first work is titled at its head, a later one where its first entry
    // is. The long works follow, each under its title, in whichever margin is shorter.
    private fun setMargins(top: Float): Float {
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
        val gap = spec.marginLine * 0.6f
        for ((side, column) in columns) {
            val works = content.margins.filter { it.fixedSide == side }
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
                val flow = flow(listOf(block), spec.marginLine, RunStyle.Margin, centredTitle = work.title.takeIf { newTitle })
                flow.column = column
                val level = anchors[block.address]?.takeIf { beside }?.let { it - spec.marginLine * 0.74f } ?: y
                flow.y = maxOf(y + if (newTitle) gap else 0f, level)
                setLinesUntil(flow, Float.POSITIVE_INFINITY)
                y = flow.y
            }
            bottoms[side] = y
        }
        for (work in content.margins.filter { it.fixedSide == null }) {
            val side = bottoms.minBy { it.value }.key
            val flow = flow(work.blocks, spec.marginLine, RunStyle.Margin, centredTitle = work.title)
            flow.column = columns.getValue(side)
            flow.y = bottoms.getValue(side) + if (bottoms.getValue(side) > top) gap else 0f
            setLinesUntil(flow, Float.POSITIVE_INFINITY)
            bottoms[side] = flow.y
        }
        return bottoms.values.max()
    }
}
