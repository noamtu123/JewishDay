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
    // A Tosafot dibbur's first word, in bold square letters about twice as tall as the Rashi script's, as measured on
    // the Vilna's Tosafot ("מברך" on Berakhot 39b).
    val commentHeadSize: Float = 38f,
    val commentLine: Float = 30f,
    val marginSize: Float = 17.5f,
    val marginLine: Float = 21f,
    val marginTitleSize: Float = 21f,
    val marginNumberSize: Float = 26f,
    val headerSize: Float = 52f,
    // The Arabic page number in the head, a little smaller than the head's letters, as on the Vilna 39b scan ("78").
    val pageNumberSize: Float = 34f,
    val headerLine: Float = 72f,
    val hadranSize: Float = 48f,
    // The Gemara's bold words (מתני׳, גמ׳, a perek's first word under its Hadran), heavier and a little larger than its
    // text, as on the Vilna's Bava Metzia 59b.
    val gemaraBoldSize: Float = 40f,
    val openingSize: Float = 72f,
    val tractateOpeningSize: Float = 80f,
    val markerSize: Float = 16f,
    val openingLines: Int = 4,
    // A perek's opening box stands four Gemara lines high, as the Vilna's do (Berakhot 13a's "היה").
    val openingFrameLines: Int = 4,
    // The room the tractate's opening frame takes, in Gemara lines; the frame itself is a little lower and shorter.
    val tractateOpeningLines: Int = 7,
    // A commentary's large first word: its size, and how many of the column's lines it stands beside.
    val leadSize: Float = 44f,
    val leadLines: Int = 2,
    // The space between the end of one column's text and the start of another's below it.
    val blockGap: Float = 2f,
    // As measured on the Vilna scans' Gemara lines: a compositor tightened a line's spaces to [minSpace] of a space to
    // take one more word, and opened them up to [maxSpace] (its widest gap, about 24 px of the scan) to fill one.
    val minSpace: Float = 0.75f,
    val maxSpace: Float = 2.5f,
    // Past that, a line's letters widen, by up to [maxStretch].
    val maxStretch: Float = 1.04f,
    // A Gemara line that would still open wider than [wideFrom] spaces takes the rest in one wide letter in its last
    // word, as the compositor's wide letters did, by up to [maxWide] times its width. On the scans this is rare.
    val wideFrom: Float = 2.5f,
    val maxWide: Float = 1.9f,
    // How far down the page its text runs, from the top of its header to the foot's last line, as measured on the
    // print: a margin work's lines past it run on in the next amud's margin.
    val textHeight: Float = 2340f,
) {
    public fun size(style: RunStyle): Float = when (style) {
        RunStyle.Gemara -> gemaraSize
        RunStyle.GemaraBold -> gemaraBoldSize
        RunStyle.Hadran, RunStyle.SiyumWord -> hadranSize
        RunStyle.Opening -> openingSize
        RunStyle.TractateOpening -> tractateOpeningSize
        RunStyle.Comment -> commentSize
        RunStyle.CommentHead -> commentHeadSize
        RunStyle.CommentLead -> leadSize
        RunStyle.Margin, RunStyle.MarginBold -> marginSize
        RunStyle.MarginTitle -> marginTitleSize
        RunStyle.MarginNumber -> marginNumberSize
        RunStyle.Marker -> markerSize
        RunStyle.Header, RunStyle.Folio -> headerSize
        RunStyle.PageNumber -> pageNumberSize
    }
}

/**
 * A word (or part of one, in a style of its own) set on the page: drawn from [x] (its left edge) on [baseline], its
 * letters widened by [scaleX] where its line is justified so. A wide letter ([wide] > 0) is drawn as the compositor's
 * wide cut: its two halves as they are, and its middle (the bar between them) drawn out [wide] longer.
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
    val wide: Float = 0f,
    // The word it is (part of), in [DafPage.words]; -1 for what is not the text (titles, the running head).
    val word: Int = -1,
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
    // Each word of the text as written, by [PlacedRun.word], numbered in reading order within each work: the page draws
    // the printable forms, with its line's wide letters and spacing, and a copy takes these.
    val words: List<String> = emptyList(),
) {
    /** The block whose text is at ([x], [y]), for a tap: the nearest word on that line, within a little. */
    public fun blockAt(x: Float, y: Float): PageBlock? {
        val hit = runs.filter { it.block >= 0 }.minByOrNull { distance(it, x, y) } ?: return null
        val size = spec.size(hit.style)
        val near = x in hit.x - size..hit.x + hit.width + size && y in hit.baseline - size * 1.6f..hit.baseline + size
        return if (near) blocks[hit.block] else null
    }

    // The block of each word, by its number.
    internal val wordBlocks: IntArray by lazy {
        IntArray(words.size).also { array -> runs.forEach { if (it.word >= 0) array[it.word] = it.block } }
    }
}

/**
 * [text] as the page's fonts can draw it: they have no Hebrew geresh and gershayim (׳ ״), and draw the apostrophe and
 * the quotation mark in their place, shaped as the print's; nor a maqaf or an ellipsis.
 */
public fun printable(text: String): String =
    text.replace('׳', '\'').replace('״', '"').replace('־', '-').replace("…", "...")

/** Sets [content] on a page of [spec]'s proportions, measuring its text with [measure]. */
public fun layOutDafPage(content: DafPageContent, spec: DafPageSpec, measure: TextMeasure): DafPage {
    // What runs on from the amudim before: each that may run over is set in turn, with what ran on into it. Only the
    // last few before this one that may run over count: an amud that cannot breaks the chain.
    val chain = content.before.takeLastWhile { mayRunOver(it, spec, measure) }
    var carried = emptyList<MarginWork>()
    for (before in chain) carried = runOn(before, spec, measure, carried)
    return DafPageSetter(content, spec, measure, carried).set()
}

// Whether [content]'s long margin works might be too long for its page: their text, set in the outer margin, against
// the margin's height (generously: what runs on into it is not counted, and the margin's other works are).
private fun mayRunOver(content: DafPageContent, spec: DafPageSpec, measure: TextMeasure): Boolean {
    val long = content.margins.filter { it.fixedSide == null }.flatMap { it.blocks }
    if (long.isEmpty()) return false
    val width = long.sumOf { block -> block.runs.sumOf { measure.width(it.text, RunStyle.Margin).toDouble() } }
    val lines = width / spec.outerMarginWidth
    return lines * spec.marginLine > spec.textHeight * 0.7f
}

// What runs on from [content] into the next amud, remembered for the amudim most recently set (paging on sets one more).
private fun runOn(content: DafPageContent, spec: DafPageSpec, measure: TextMeasure, carried: List<MarginWork>): List<MarginWork> {
    val key = RunOnKey(content.page, spec, content.copy(before = emptyList()).hashCode(), carried.hashCode())
    synchronized(RunOnCache) { RunOnCache[key] }?.let { return it }
    val rest = DafPageSetter(content.copy(before = emptyList()), spec, measure, carried).also { it.set() }.runsOn
    synchronized(RunOnCache) { RunOnCache[key] = rest }
    return rest
}

private data class RunOnKey(val page: ShasPage, val spec: DafPageSpec, val content: Int, val carried: Int)

private val RunOnCache = object : LinkedHashMap<RunOnKey, List<MarginWork>>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RunOnKey, List<MarginWork>>): Boolean = size > 12
}

// One word as the line breaker sees it: its pieces (a word may change style midway, as a headword's full stop does), its
// width, its block. A break ends the line before it; an opening word goes in its frame.
// The letter of a line's [token] (its [piece], at [index]) set wide, [width] wide as cut, by [extra] more.
private data class WideLetter(val token: Int, val piece: Int, val index: Int, val width: Float, val extra: Float)

// The letters a Hebrew compositor had in wide cuts, to fill out a justified line: each with a bar across its middle,
// nothing upright there, to draw out.
private const val WideLetters = "הםתרד"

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
    // Its pieces' text as written, before [printable]: what a copy of it gives.
    val written: List<String> = pieces.map { it.text },
    val captionWritten: List<String> = caption.map { it.text },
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

    // Across the foot, a margin work's entries run on, one after another, rather than each starting a line.
    var runOn = false

    // The Gemara's Torah Or: references waiting for a line beside the gutter (each with its block), the addresses
    // already taken, whether the gutter's label is set, and where the gutter is free under it.
    val gutter = ArrayDeque<Pair<String, Int>>()
    val gutterSeen = mutableSetOf<String>()
    var labelled = false
    var gutterFrom = Float.NEGATIVE_INFINITY

    val done: Boolean get() = position >= tokens.size

    fun copy(): Flow = Flow(tokens, lineHeight, baseStyle).also {
        it.position = position
        it.y = y
        it.column = column
        it.frameBottom = frameBottom
        it.frameIndent = frameIndent
        it.runOn = runOn
        it.gutter.addAll(gutter)
        it.gutterSeen.addAll(gutterSeen)
        it.labelled = labelled
        it.gutterFrom = gutterFrom
    }
}

private class DafPageSetter(
    private val content: DafPageContent,
    private val spec: DafPageSpec,
    private val measure: TextMeasure,
    // The rest of the long works the amud before had no room for.
    private val carried: List<MarginWork> = emptyList(),
) {
    // The rest of the long works this amud has no room for, once [set].
    var runsOn: List<MarginWork> = emptyList()
        private set

    private val runs = mutableListOf<PlacedRun>()
    private val words = mutableListOf<String>()
    private val frames = mutableListOf<Frame>()
    private val ornament = mutableListOf<Lozenge>()
    private val blocks = mutableListOf<PageBlock>()
    private val spaces = mutableMapOf<RunStyle, Float>()

    // Torah Or, as the Vilna sets it (Berakhot 39b, Bava Metzia 59b): not in a margin but in the gutter between the
    // inner commentary and the Gemara, its label at the gutter's head and each reference beside the Gemara line its
    // verse is on, that line cut short to make room. By the Gemara address it belongs to.
    private val torahOr: Map<String, PageBlock> = content.margins.flatMap { it.blocks }
        .filter { it.kind == BlockKind.TorahOr }
        .mapNotNull { block -> block.address?.let { it to block } }
        .toMap()
    private val torahOrIndex = mutableMapOf<String, Int>()
    private var bodyLeftEdge = 0f
    private var bodyRightEdge = 0f

    // A new word of the text, as written, for the runs that draw it; none for a title's.
    private fun newWord(text: String, block: Int): Int = if (block < 0) -1 else words.size.also { words += text }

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
        // The outer corner, as the Vilna Shas prints it: on amud a the daf's number and, outside it, the page's number
        // in Arabic figures ("צז 193" on Chullin 97a); on amud b that page number alone ("78" on Berakhot 39b, "4" on 2b).
        val amudA = content.folio.endsWith('.')
        val daf = content.page.amud.daf
        val pageNumber = (if (amudA) daf * 2 - 1 else daf * 2).toString()
        val numberWidth = measure.width(pageNumber, RunStyle.PageNumber)
        val folio = content.folio.trimEnd('.', ':').takeIf { amudA }
        val folioWidth = folio?.let { measure.width(it, RunStyle.Folio) } ?: 0f
        val gap = if (folio != null) spec.headerSize * 0.3f else 0f
        val outerX = if (content.innerOnRight) bodyLeft else bodyRight - numberWidth
        runs += PlacedRun(pageNumber, RunStyle.PageNumber, outerX, headBaseline, numberWidth, -1)
        folio?.let {
            val folioX = if (content.innerOnRight) bodyLeft + numberWidth + gap else bodyRight - numberWidth - gap - folioWidth
            runs += PlacedRun(it, RunStyle.Folio, folioX, headBaseline, folioWidth, -1)
        }
        val bodyTop = top + spec.headerLine

        bodyLeftEdge = bodyLeft
        bodyRightEdge = bodyRight
        val bodyBottom = setBody(bodyLeft, bodyRight, bodyTop)
        val marginsBottom = setMargins(top, bodyBottom)
        var bottom = maxOf(bodyBottom, marginsBottom)
        // The catchword, under the last line at the page's left, as printed.
        content.catchword?.let { word ->
            val printed = printable(word)
            val width = measure.width(printed, RunStyle.Gemara)
            runs += PlacedRun(printed, RunStyle.Gemara, bodyLeft, bottom + spec.gemaraLine * 0.78f, width, -1)
            bottom += spec.gemaraLine
        }
        val height = bottom + p
        return DafPage(spec.pageWidth, height, runs.toList(), frames.toList(), blocks.toList(), spec, ornament.toList(), words.toList())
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

    // Whether [token] starts a line of its own in [flow]: a margin entry does not where the entries run on.
    private fun breaks(flow: Flow, token: Token): Boolean = token.breakBefore && !(flow.runOn && token.block >= 0 && !token.centred)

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
                placeCaption(first, (frame.left + frame.right) / 2, inner + captionSize * 1.3f)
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
        // A Hadran line, in its larger type, stands apart from the lines about it.
        val hadran = tokens[start].pieces.any { it.style == RunStyle.Hadran }
        if (hadran) flow.y += flow.lineHeight * 0.3f
        // So does each prayer of a siyum, its large first word clear of the line before.
        if (tokens[start].pieces.any { it.style == RunStyle.SiyumWord }) flow.y += flow.lineHeight * 0.3f
        val indent = if (flow.y < flow.frameBottom - 0.5f) flow.frameIndent else 0f
        val spaceWidth = space(flow.baseStyle)

        // As many words as fit; a break, or an opening word, ends the line before itself.
        // A word fits if the line's spaces, tightened as far as the print tightened them, leave it room.
        var end = start
        var natural = 0f
        var letterWidth = 0f
        fun fit(room: Float) {
            end = start
            natural = 0f
            letterWidth = 0f
            while (end < tokens.size) {
                val token = tokens[end]
                if (end > start && (breaks(flow, token) || token.opening)) break
                if (end > start && letterWidth + token.width + (end - start) * spaceWidth * spec.minSpace > room) break
                natural += if (end == start) token.width else spaceWidth + token.width
                letterWidth += token.width
                end++
            }
        }

        // Torah Or in the gutter on the Gemara's inner side: where there is a commentary beside it, the gutter takes
        // most of a reference, and the Gemara line gives up the rest.
        val gutterLine = flow.baseStyle == RunStyle.Gemara && torahOr.isNotEmpty()
        val innerRight = content.innerOnRight
        val edge = if (innerRight) flow.column.right else flow.column.right - flow.column.width
        val besideGutter = if (innerRight) edge < bodyRightEdge - 1f else edge > bodyLeftEdge + 1f
        val gutterRoom = if (besideGutter) spec.columnGap - 8f else 0f
        if (gutterLine && !flow.labelled) {
            flow.labelled = true
            // The label heads the gutter, its two words one over the other, as on 39b; with no gutter there, it goes
            // first among the references.
            if (besideGutter) {
                if (place) {
                    val centre = if (innerRight) edge + spec.columnGap / 2 else edge - spec.columnGap / 2
                    TorahOrLabel.split(' ').forEachIndexed { i, word ->
                        val w = measure.width(word, RunStyle.MarginBold)
                        runs += PlacedRun(word, RunStyle.MarginBold, centre - w / 2, flow.y + spec.marginLine * (0.8f + i), w, -1)
                    }
                }
                flow.gutterFrom = flow.y + spec.marginLine * 2.2f
            } else {
                flow.gutter.addFirst(TorahOrLabel to -1)
            }
        }
        val baselineAt = flow.y + flow.lineHeight * 0.74f
        val canNotch = gutterLine && (indent == 0f || !innerRight) && baselineAt - spec.marginSize >= flow.gutterFrom
        fun notchFor(item: Pair<String, Int>?): Float =
            item?.let { maxOf(0f, measure.width(it.first, RunStyle.Margin) + 10f - gutterRoom) } ?: 0f
        var item = if (canNotch) flow.gutter.firstOrNull() else null
        var notch = notchFor(item)
        fit(flow.column.width - indent - notch)
        if (gutterLine) {
            // The references of the segments this line starts wait their turn, one to a line.
            val before = flow.gutter.size
            for (i in start until end) {
                val block = tokens[i].block.takeIf { it >= 0 }?.let { blocks[it] } ?: continue
                val address = block.address ?: continue
                val reference = torahOr[address] ?: continue
                if (block.kind != BlockKind.Gemara || !flow.gutterSeen.add(address)) continue
                val index = torahOrIndex.getOrPut(address) { blocks.size.also { blocks += reference } }
                // A verse to a line; the full stop before a new book is for references run on, not stacked.
                reference.runs.map { it.text.trim().removePrefix(".").trim() }.filter { it.isNotEmpty() }.forEach { flow.gutter.addLast(it to index) }
            }
            if (item == null && canNotch && flow.gutter.size > before) {
                item = flow.gutter.first()
                notch = notchFor(item)
                fit(flow.column.width - indent - notch)
            }
            if (item != null) {
                flow.gutter.removeFirst()
                if (place) {
                    val w = measure.width(item.first, RunStyle.Margin)
                    val from = if (innerRight) edge - notch else edge - gutterRoom
                    val to = if (innerRight) edge + gutterRoom else edge + notch
                    runs += PlacedRun(item.first, RunStyle.Margin, (from + to) / 2 - w / 2, baselineAt, w, item.second, word = newWord(item.first, item.second))
                }
            }
        }
        val available = flow.column.width - indent - notch
        // The amud's last line of Gemara, where its sentence goes on over the page, is set full like any other.
        val runsOver = end >= tokens.size && flow.baseStyle == RunStyle.Gemara && content.catchword != null &&
            natural > available * 0.7f
        val endsParagraph = (end >= tokens.size && !runsOver) || (end < tokens.size && (breaks(flow, tokens[end]) || tokens[end].opening))
        if (place) {
            val line = tokens.subList(start, end)
            val baseline = flow.y + flow.lineHeight * 0.74f
            val lineRight = flow.column.right - indent - if (innerRight) notch else 0f
            val centred = line.first().centred
            // Justified: the spaces open, and where they would open too far, the letters widen a little instead.
            var scale = 1f
            var gap = spaceWidth
            var wide: WideLetter? = null
            // A line set tighter than its natural spaces is closed up even where it ends a paragraph.
            val tight = natural > available
            if ((tight || (!endsParagraph && !centred)) && line.size > 1) {
                val spaces = line.size - 1
                var letters = natural - spaces * spaceWidth
                // The Gemara's spaces stay close: past a little, one wide letter near the line's end takes up the rest.
                val slack = available - letters - spaces * spaceWidth * spec.wideFrom
                if (flow.baseStyle == RunStyle.Gemara && slack > 0f) {
                    wide = wideLetter(line)?.let { it.copy(extra = minOf(slack, it.width * (spec.maxWide - 1f))) }
                    letters += wide?.extra ?: 0f
                }
                gap = (available - letters) / spaces
                if (gap > spaceWidth * spec.maxSpace) {
                    scale = ((available - spaces * spaceWidth * spec.maxSpace) / letters).coerceIn(1f, spec.maxStretch)
                    gap = (available - letters * scale) / spaces
                }
            }
            var x = if (centred && !tight) lineRight - (available - natural) / 2 else lineRight
            line.forEachIndexed { i, token ->
                val widened = wide?.takeIf { it.token == i }
                if (widened != null) placeWide(token, x, baseline, scale, widened) else placeToken(token, x, baseline, scale)
                x -= token.width * scale + (widened?.extra ?: 0f) * scale + gap
            }
        }
        flow.position = end
        flow.y += flow.lineHeight
        if (hadran) flow.y += flow.lineHeight * 0.3f
        // A margin work's title stands apart from its first entry, as a heading.
        val head = tokens[start]
        val titleGoesOn = end < tokens.size && tokens[end].centred && tokens[end].block < 0
        if (head.centred && head.block < 0 && !titleGoesOn) flow.y += flow.lineHeight * 0.3f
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

    // A frame as a printed opening's, our own pattern in the spirit of the Vilna's boxes: a double rule outside, a thin
    // rule inside, and between them a chain of lozenges, large and small by turns, a square one at each corner.
    private fun ornateFrame(frame: Frame, band: Float) {
        frames += frame
        val double = band * 0.16f
        frames += Frame(frame.left + double, frame.top + double, frame.right - double, frame.bottom - double)
        frames += Frame(frame.left + band, frame.top + band, frame.right - band, frame.bottom - band)
        val half = band / 2
        val left = frame.left + half
        val right = frame.right - half
        val top = frame.top + half
        val bottom = frame.bottom - half
        listOf(left to top, right to top, left to bottom, right to bottom).forEach { (x, y) -> ornament += Lozenge(x, y, half * 0.8f, half * 0.8f) }
        // Along each side, lozenges close enough to touch, filling the band as a printed border's chain does.
        fun run(from: Float, to: Float, at: (Float, Float) -> Lozenge) {
            val count = ((to - from) / (band * 0.8f)).toInt().coerceAtLeast(1)
            val step = (to - from) / count
            for (i in 0 until count) ornament += at(from + step * (i + 0.5f), if (i % 2 == 0) 0.62f else 0.88f)
        }
        run(left + half, right - half) { x, k -> Lozenge(x, top, half * 0.75f * k, half * 0.85f * k) }
        run(left + half, right - half) { x, k -> Lozenge(x, bottom, half * 0.75f * k, half * 0.85f * k) }
        run(top + half, bottom - half) { y, k -> Lozenge(left, y, half * 0.85f * k, half * 0.75f * k) }
        run(top + half, bottom - half) { y, k -> Lozenge(right, y, half * 0.85f * k, half * 0.75f * k) }
    }

    // An opening word's caption (its reference letters, מתני׳), centred on [centre].
    private fun placeCaption(token: Token, centre: Float, baseline: Float) {
        val kept = token.caption.indices.filter { token.caption[it].text.isNotBlank() }
        val words = kept.map { token.caption[it].copy(text = token.caption[it].text.trim()) }
        val written = kept.map { token.captionWritten[it].trim() }
        if (words.isEmpty()) return
        val widths = words.map { measure.width(it.text, it.style) }
        val total = widths.sum() + space(RunStyle.Marker) * (words.size - 1)
        var x = centre + total / 2
        words.forEachIndexed { i, word ->
            x -= widths[i]
            runs += PlacedRun(word.text, word.style, x, baseline, widths[i], token.block, word = newWord(written[i], token.block))
            x -= space(RunStyle.Marker)
        }
    }

    // Places a word's pieces right to left from [right], their letters widened by [scale].
    private fun placeToken(token: Token, right: Float, baseline: Float, scale: Float = 1f) {
        val word = newWord(token.written.joinToString(""), token.block)
        var x = right
        for (piece in token.pieces) {
            val w = measure.width(piece.text, piece.style) * scale
            x -= w
            // A marker sits raised, as a printed page's small reference letters do.
            val lift = if (piece.style == RunStyle.Marker) spec.gemaraSize * 0.3f else 0f
            runs += PlacedRun(piece.text, piece.style, x, baseline - lift, w, token.block, scale, word = word)
        }
    }

    // The letter a compositor would set wide: the last letter of one of the line's last words (at its left), where it
    // is one of ה ם ת ר ד, in plain Gemara type. [WideLetter.extra] is left for the caller to fill.
    private fun wideLetter(line: List<Token>): WideLetter? {
        // As the print widens it: in the line's last word only.
        line.indices.lastOrNull()?.let { i ->
            val token = line[i]
            if (token.opening || token.lead || token.tractateOpening) return null
            token.pieces.indices.reversed().forEach { p ->
                val piece = token.pieces[p]
                if (piece.style != RunStyle.Gemara) return@forEach
                // Only a word's last letter, past any stop or mark after it.
                val at = piece.text.indexOfLast { it.isLetter() }
                if (at >= 0 && piece.text[at] in WideLetters && (at == 0 || piece.text[at - 1].isLetter())) {
                    return WideLetter(i, p, at, measure.width(piece.text[at].toString(), piece.style), 0f)
                }
                return@forEach
            }
        }
        return null
    }

    // [token] at [right], its wide letter drawn [WideLetter.extra] wider.
    private fun placeWide(token: Token, right: Float, baseline: Float, scale: Float, wide: WideLetter) {
        val word = newWord(token.written.joinToString(""), token.block)
        var x = right
        token.pieces.forEachIndexed { p, piece ->
            val parts = if (p != wide.piece) listOf(piece.text to 0f) else listOf(
                piece.text.substring(0, wide.index) to 0f,
                piece.text.substring(wide.index, wide.index + 1) to wide.extra * scale,
                piece.text.substring(wide.index + 1) to 0f,
            )
            for ((text, extra) in parts) {
                if (text.isEmpty()) continue
                val w = measure.width(text, piece.style) * scale + extra
                x -= w
                val lift = if (piece.style == RunStyle.Marker) spec.gemaraSize * 0.3f else 0f
                runs += PlacedRun(text, piece.style, x, baseline - lift, w, token.block, scale, wide = extra, word = word)
            }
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
            // A long title (עין משפט נר מצוה) is set in two lines, as printed.
            val words = centredTitle.split(' ').filter(String::isNotEmpty)
            val secondLine = if (words.size >= 4) (words.size + 1) / 2 else -1
            words.forEachIndexed { i, word ->
                val printed = printable(word)
                tokens += Token(listOf(Run(printed, RunStyle.MarginTitle)), measure.width(printed, RunStyle.MarginTitle), -1, breakBefore = i == secondLine, centred = true)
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
            val written = mutableListOf<MutableList<String>>()
            var joinNext = false
            for (run in block.runs) {
                val parts = run.text.split(' ')
                parts.forEachIndexed { i, part ->
                    if (part.isNotEmpty()) {
                        val piece = Run(printable(part), run.style)
                        if (i == 0 && joinNext && words.isNotEmpty()) {
                            words.last() += piece
                            written.last() += part
                        } else {
                            words += mutableListOf(piece)
                            written += mutableListOf(part)
                        }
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
            val captionWritten = if (framed) written.take(openingWord).flatten().map { "$it " } else emptyList()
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
                    (block.standalone || block.startsLine || (margin && !runOn) || block.opensPerek || (blockNumber > 0 && source[blockNumber - 1].standalone))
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
                    written = written[i],
                    captionWritten = if (opening) captionWritten else emptyList(),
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
            val works = content.margins.filter { it.fixedSide == side && !it.foot && it.blocks.none { b -> b.kind == BlockKind.TorahOr } }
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
            val head = y
            // Each entry level with its line; but where that would carry the margin past the body's foot, the entries
            // close up under one another, as the print sets a margin with more references than room.
            fun stack(levelled: Boolean, place: Boolean): Float {
                var at = head
                val seen = titled.toMutableSet()
                for ((work, block) in entries) {
                    val newTitle = work !in seen
                    seen += work
                    // The outer margin's works are parted by a printer's rule; the inner one's only by their titles.
                    if (newTitle) at = (if (place && !beside) rule(column, at + gap / 2) else at + gap / 2) + gap / 2
                    // Beside the Gemara a later work's title (תורה אור) stands just over its first entry, at the line it
                    // belongs to, as on the Vilna's Bava Metzia 59b, so the entry itself stays level with its line.
                    val titleOver = newTitle && beside
                    val flow = flow(listOf(block), spec.marginLine, RunStyle.Margin, centredTitle = work.title.takeIf { newTitle && !beside })
                    flow.column = column
                    val level = anchors[block.address]?.takeIf { beside && levelled }?.let { it - spec.marginLine * 0.74f } ?: at
                    if (titleOver) {
                        val title = flow(emptyList(), spec.marginLine, RunStyle.Margin, centredTitle = work.title)
                        title.column = column
                        title.y = 0f
                        title.y = maxOf(at, level - endOf(title))
                        if (place) setLinesUntil(title, Float.POSITIVE_INFINITY) else title.y = endOf(title)
                        at = title.y
                    }
                    flow.y = maxOf(at, level)
                    if (place) setLinesUntil(flow, Float.POSITIVE_INFINITY) else flow.y = endOf(flow)
                    at = flow.y
                }
                return at
            }
            val levelled = !beside || stack(levelled = true, place = false) <= bodyBottom
            y = stack(levelled, place = true)
            bottoms[side] = y
        }

        // The long works, down the margins beside the body: a line starts only where it ends above the body's foot.
        val limit = bodyBottom - spec.marginLine + 0.5f
        val overflow = mutableListOf<Flow>()
        // The foot works (Gilyon HaShas) come last: in a margin where one has room, else across the foot.
        // What runs on from the amud before comes first, at the head of the outer margin, untitled.
        val longWorks = carried + content.margins.filter { it.fixedSide == null }.sortedBy { it.foot }
        val flows = mutableListOf<Pair<MarginWork, Flow>>()
        for (work in longWorks) {
            val title = work.title.takeUnless { work.continued }
            // The inner margin is too narrow for a long work's lines: the print keeps them to the outer one.
            val side = MarginSide.Outer.takeIf { bottoms.getValue(it) + spec.marginLine * 3 < limit }
            if (side == null) {
                val flow = flow(work.blocks, spec.marginLine, RunStyle.Margin, runOn = true, inlineTitle = title)
                overflow += flow
                flows += work to flow
                continue
            }
            val start = bottoms.getValue(side)
            // Its entries run on, one after another, as the print sets a long work in a narrow column.
            val flow = flow(work.blocks, spec.marginLine, RunStyle.Margin, runOn = true, centredTitle = title)
            flow.column = columns.getValue(side)
            flow.y = if (start > top) start + gap else start
            // A foot work (Gilyon HaShas) is not split: if it does not fit whole in the margin, it goes whole to the foot
            // under its title, as on the Vilna's Berakhot 2a.
            if (work.foot && endOf(flow) > limit + spec.marginLine) {
                val foot = flow(work.blocks, spec.marginLine, RunStyle.Margin, runOn = true, inlineTitle = title)
                overflow += foot
                flows += work to foot
                continue
            }
            if (start > top) rule(columns.getValue(side), start + gap / 2)
            setLinesUntil(flow, limit)
            bottoms[side] = flow.y
            flows += work to flow
            if (!flow.done) overflow += flow
        }

        // The foot: across the whole page, under the body and the margins, down to the print's last line. What it
        // has no room for runs on in the next amud's margin.
        var y = maxOf(bodyBottom, bottoms.values.max())
        val last = top + spec.textHeight
        val footRoom = last - (y + gap * 2)
        if (overflow.isNotEmpty() && footRoom >= spec.marginLine) {
            y = rule(Column(spec.pageWidth - p, spec.pageWidth - 2 * p), y + gap) + gap
            val foot = Column(spec.pageWidth - p, spec.pageWidth - 2 * p)
            for (flow in overflow) {
                flow.column = foot
                flow.y = y
                flow.frameBottom = Float.NEGATIVE_INFINITY
                flow.runOn = true
                setLinesUntil(flow, last - spec.marginLine + 0.5f)
                y = flow.y
            }
        }
        runsOn = flows.filter { (_, flow) -> !flow.done }.map { (work, flow) -> work.copy(blocks = rest(flow), continued = true, foot = false) }
        return y
    }

    // What of [flow] is not yet set, as blocks again: its words from where it stopped, each in the block it came from.
    private fun rest(flow: Flow): List<PageBlock> {
        val left = flow.tokens.drop(flow.position).filter { it.block >= 0 }
        return left.groupBy { it.block }.map { (block, tokens) ->
            val runs = tokens.flatMap { token ->
                token.pieces.mapIndexed { i, piece -> piece.copy(text = token.written[i]) } + Run(" ", token.pieces.last().style)
            }
            blocks[block].copy(runs = runs)
        }
    }

    // A printer's rule centred in [column] at [y], as set between two works in a margin: a hairline with a lozenge at
    // its middle, two smaller ones either side, and a dot at each end. Returns [y].
    private fun rule(column: Column, y: Float): Float {
        val centre = column.right - column.width / 2
        val line = spec.marginLine
        val half = minOf(column.width * 0.38f, line * 3.4f)
        frames += Frame(centre - half, y, centre + half, y)
        ornament += Lozenge(centre, y, line * 0.42f, line * 0.3f)
        for (side in listOf(-1f, 1f)) {
            ornament += Lozenge(centre + side * line * 0.78f, y, line * 0.24f, line * 0.18f)
            ornament += Lozenge(centre + side * line * 1.18f, y, line * 0.14f, line * 0.1f)
            ornament += Lozenge(centre + side * half, y, line * 0.09f, line * 0.09f)
        }
        return y
    }

    private companion object {
        const val TorahOrLabel = "תורה אור"
        // The ornamental band of a perek's opening frame and of the tractate's.
        const val OpeningBand = 13f
        const val TractateBand = 17f
    }
}
