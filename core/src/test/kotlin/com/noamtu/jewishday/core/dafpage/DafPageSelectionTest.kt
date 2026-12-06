// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.dafpage

import com.noamtu.jewishday.core.reader.CommentaryLibrary
import com.noamtu.jewishday.core.reader.DirectoryTextStore
import com.noamtu.jewishday.core.reader.TextBook
import com.noamtu.jewishday.core.reader.TextCollection
import com.noamtu.jewishday.core.reader.TextLibrary
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Choosing the page's words with a long press and handles, and what a copy of them gives. */
class DafPageSelectionTest {
    private val store = DirectoryTextStore(File(System.getProperty("learningTexts")))
    private val texts = TextLibrary(store)
    private val spec = DafPageSpec()
    private val measure = TextMeasure { text, style -> text.length * spec.size(style) * 0.5f }

    // A fake Rashi and Tosafot: on each of the amud's lines, a comment of numbered words ("רש1 רש2 …"), so their
    // order shows.
    private val packs = CommentaryLibrary { path ->
        val (pack, file) = path.split('/')
        val mark = when (pack) {
            "bavli-rashi" -> "רש"
            "bavli-tosafot" -> "תו"
            else -> return@CommentaryLibrary null
        }
        val loaded = texts.book(TextBook(TextCollection.Bavli, file.substringBeforeLast('.').replace('_', ' '))) ?: return@CommentaryLibrary null
        val addresses = (0 until loaded.index.lineCount).map(loaded.index::address).distinct()
        when {
            file.endsWith(".blk") -> null
            file.endsWith(".txt") -> addresses.withIndex().joinToString("\n") { (i, _) -> List(30) { w -> "$mark$i.$w" }.joinToString(" ") }
            else -> addresses.withIndex().joinToString("\n") { (i, address) -> "$address\t$i\t1" }
        }
    }

    private fun page(tractate: String, amud: String): Pair<DafPageContent, DafPage> {
        val content = DafPageSource(texts, packs, store).content(ShasPage(vilnaTractate(tractate)!!, Amud.parse(amud)!!))!!
        return content to layOutDafPage(content, spec, measure)
    }

    private fun DafPage.kindOf(word: Int): BlockKind = blocks[runs.first { it.word == word }.block].kind

    // The middle of [run]'s letters.
    private fun middle(run: PlacedRun) = (run.x + run.width / 2) to (run.baseline - spec.size(run.style) * 0.4f)

    @Test
    fun aLongPressChoosesTheWordUnderTheFinger() {
        val (_, page) = page("Berakhot", "2b")
        for (run in page.runs.filter { it.word >= 0 }.shuffled(kotlin.random.Random(1)).take(300)) {
            val (x, y) = middle(run)
            assertEquals(run.toString(), PageSelection(run.word, run.word), page.selectWord(x, y))
        }
        // Off the text, nothing is chosen.
        assertNull(page.selectWord(1f, 1f))
        assertNull(page.selectWord(page.width - 1f, page.height - 1f))
    }

    @Test
    fun theGemarasCopyIsItsTextAsWrittenInReadingOrder() {
        val (content, page) = page("Berakhot", "2b")
        val gemara = page.runs.filter { it.word >= 0 && page.kindOf(it.word) == BlockKind.Gemara }.map { it.word }
        val all = PageSelection(gemara.min(), gemara.max())
        val written = content.gemara.joinToString(" ") { block -> block.runs.joinToString("") { it.text } }
            .split(' ').filter(String::isNotEmpty)
        assertEquals(written, page.selectedText(all).split(' '))
        // Chosen the other way round, the same.
        assertEquals(page.selectedText(all), page.selectedText(PageSelection(all.focus, all.anchor)))
    }

    @Test
    fun aCopyHasTheWrittenLettersNotTheDrawnOnes() {
        // The page draws ׳ and ״ as the fonts' apostrophe and quotation mark; a copy has them as written.
        val pages = listOf("2a", "2b", "3a", "3b", "4a").map { page("Berakhot", it).second }
        val marked = pages.flatMap { page -> page.runs.filter { it.word >= 0 && ('\'' in it.text || '"' in it.text) }.map { page to it } }
        assertTrue(marked.isNotEmpty())
        for ((page, run) in marked) {
            val copy = page.selectedText(PageSelection(run.word, run.word))
            assertEquals(copy, copy.replace('\'', '׳').replace('"', '״'))
            assertEquals(printable(copy), page.runs.filter { it.word == run.word }.sortedByDescending { it.x }.joinToString("") { it.text })
        }
    }

    @Test
    fun aWideLetterIsCopiedOnceAndJustificationAddsNoSpaces() {
        val widened = (2..20).flatMap { daf -> listOf("${daf}a", "${daf}b") }.asSequence()
            .map { page("Berakhot", it).second }
            .mapNotNull { page -> page.runs.firstOrNull { it.wide > 0f }?.let { page to it } }
            .first()
        val (page, run) = widened
        val copy = page.selectedText(PageSelection(run.word, run.word))
        // The word's runs from right to left, its wide letter one letter among them.
        assertEquals(page.runs.filter { it.word == run.word }.sortedByDescending { it.x }.joinToString("") { it.text }, printable(copy))
        assertEquals(1, run.text.length)
        // A justified line's words, copied, are one space apart.
        val line = page.runs.filter { it.baseline == run.baseline && it.word >= 0 && page.kindOf(it.word) == BlockKind.Gemara }.map { it.word }
        val text = page.selectedText(PageSelection(line.min(), line.max()))
        assertTrue(text, "  " !in text && text.split(' ').size == line.distinct().size)
    }

    @Test
    fun aTouchFindsTheWordUnderItAtAnyZoomAndPan() {
        val (_, page) = page("Berakhot", "2b")
        // A 1080 by 2000 pixel view: the page fitted to its width, then zoomed and moved about, past its edges too.
        val views = listOf(
            PageViewport.shown(1080f, 2000f, page.width, page.height, 1f, 0f, 0f),
            PageViewport.shown(1080f, 2000f, page.width, page.height, 1f, 0f, -900f),
            PageViewport.shown(1080f, 2000f, page.width, page.height, 2.5f, -700f, -1500f),
            PageViewport.shown(1080f, 2000f, page.width, page.height, 8f, -5000f, -9000f),
            PageViewport.shown(1080f, 2000f, page.width, page.height, 3f, 500f, 400f),
            PageViewport.shown(1080f, 2000f, page.width, page.height, 3f, -1e6f, -1e6f),
        )
        for (view in views) {
            // Kept on the screen: never past the page's edges.
            assertTrue(view.toString(), view.left <= 0.01f && view.left + page.width * view.scale >= 1080f - 0.01f)
            assertTrue(view.toString(), view.top <= 0.01f && view.top + page.height * view.scale >= 2000f - 0.01f)
            val shown = page.runs.filter { run ->
                val (x, y) = view.toScreen(run.x + run.width / 2, run.baseline)
                run.word >= 0 && x in 0f..1080f && y in 0f..2000f
            }
            assertTrue(view.toString(), shown.isNotEmpty())
            for (run in shown.take(200)) {
                val (px, py) = middle(run)
                val (sx, sy) = view.toScreen(px, py)
                val (backX, backY) = view.toPage(sx, sy)
                assertEquals(px, backX, 0.01f)
                assertEquals(py, backY, 0.01f)
                assertEquals("$view $run", run.word, page.selectWord(backX, backY)?.anchor)
            }
        }
        // Zoomed out to fit, the screen's pixels map to the page's units by the view's width.
        val fitted = views.first()
        assertEquals(page.width, fitted.toPage(1080f, 0f).first, 0.01f)
    }

    @Test
    fun aHandleExtendsTheChoiceWithinItsWorkOnly() {
        val (_, page) = page("Berakhot", "2b")
        val rashi = page.runs.filter { it.word >= 0 && page.kindOf(it.word) == BlockKind.Inner }
        val gemara = page.runs.filter { it.word >= 0 && page.kindOf(it.word) == BlockKind.Gemara }
        val start = rashi.first()
        val chosen = PageSelection(start.word, start.word)
        // Dragged onto the Gemara, the end stays in Rashi, at its word nearest the finger.
        val (gx, gy) = middle(gemara[gemara.size / 2])
        val dragged = page.drag(chosen, chosen.focus, gx, gy)
        assertEquals(start.word, dragged.anchor)
        assertEquals(BlockKind.Inner, page.kindOf(dragged.focus))
        val copy = page.selectedText(dragged)
        assertTrue(copy, copy.split('\n', ' ').all { it.startsWith("רש") })
        // Dragged to Rashi's later words, it takes them all, in their order, each comment on a line of its own.
        val far = rashi.maxBy { it.word }
        val (fx, fy) = middle(far)
        val all = page.drag(chosen, chosen.focus, fx, fy)
        assertEquals(far.word, all.focus)
        val lines = page.selectedText(all).split('\n')
        assertTrue(lines.size > 1)
        lines.forEach { line ->
            val numbers = line.split(' ').map { it.removePrefix("רש").split('.').map(String::toInt) }
            assertEquals(numbers.map { it[0] }.distinct().size, 1)
            assertEquals(numbers.map { it[1] }, numbers.map { it[1] }.sorted())
        }
        // The other handle moves the start, the end staying.
        val (sx, sy) = middle(rashi.first { page.blocks[it.block] != page.blocks[start.block] })
        val moved = page.drag(all, all.anchor, sx, sy)
        assertEquals(far.word, moved.anchor)
        assertNotNull(page.wordBox(moved.focus))
        assertTrue(page.selectionBoxes(moved).isNotEmpty())
    }
}
