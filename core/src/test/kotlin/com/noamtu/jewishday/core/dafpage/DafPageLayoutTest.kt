// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.dafpage

import com.noamtu.jewishday.core.reader.CommentaryLibrary
import com.noamtu.jewishday.core.reader.CommentaryManifest
import com.noamtu.jewishday.core.reader.DirectoryTextStore
import com.noamtu.jewishday.core.reader.TextBook
import com.noamtu.jewishday.core.reader.TextCollection
import com.noamtu.jewishday.core.reader.TextLibrary
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page view's content and layout, with a stand-in for the fonts: every letter the same width in its style. */
class DafPageLayoutTest {
    private val assets = File(System.getProperty("learningTexts"))
    private val store = DirectoryTextStore(assets)
    private val texts = TextLibrary(store)
    private val spec = DafPageSpec()
    private val measure = TextMeasure { text, style -> text.length * spec.size(style) * 0.5f }

    // Packs are downloaded, not bundled: here a fake Rashi and Tosafot, a comment on each of the amud's lines.
    private fun fakePacks(rashiWords: Int, tosafotWords: Int) = CommentaryLibrary { path ->
        val (pack, file) = path.split('/')
        val words = when (pack) {
            "bavli-rashi" -> rashiWords
            "bavli-tosafot" -> tosafotWords
            else -> return@CommentaryLibrary null
        }
        val book = file.substringBeforeLast('.')
        val loaded = texts.book(TextBook(TextCollection.Bavli, book.replace('_', ' '))) ?: return@CommentaryLibrary null
        val addresses = (0 until loaded.index.lineCount).map(loaded.index::address).distinct()
        if (file.endsWith(".blk")) {
            null
        } else if (file.endsWith(".txt")) {
            addresses.joinToString("\n") { "<b>דבור המתחיל</b> – " + List(words) { "מלה" }.joinToString(" ") }
        } else {
            addresses.withIndex().joinToString("\n") { (i, address) -> "$address\t$i\t1" }
        }
    }

    private fun page(tractate: String, amud: String, rashi: Int = 0, tosafot: Int = 0): Pair<DafPageContent, DafPage> {
        val source = DafPageSource(texts, fakePacks(rashi, tosafot), store)
        val content = source.content(ShasPage(vilnaTractate(tractate)!!, Amud.parse(amud)!!))
        assertNotNull("$tractate $amud", content)
        return content!! to layOutDafPage(content, spec, measure)
    }

    // A stand-in for the Vilna wording's download of Berakhot: "נוסח" and the address on each of its segments, or, with
    // [skipping], without the segment it names.
    private fun fakeWording(skipping: String? = null) = CommentaryLibrary { path ->
        val (pack, file) = path.split('/')
        if (pack != vilnaWordingPack("Berakhot") || file.endsWith(".blk")) return@CommentaryLibrary null
        val loaded = texts.book(TextBook(TextCollection.Bavli, "Berakhot")) ?: return@CommentaryLibrary null
        val addresses = (0 until loaded.index.lineCount).map(loaded.index::address).distinct().filter { it != skipping }
        if (file.endsWith(".txt")) {
            addresses.joinToString("\n") { "נוסח $it" }
        } else {
            addresses.withIndex().joinToString("\n") { (i, address) -> "$address\t$i\t1" }
        }
    }

    @Test
    fun theGemaraIsSetInTheVilnaWordingWhereItsDownloadIsOnThePhone() {
        val page = ShasPage(vilnaTractate("Berakhot")!!, Amud.parse("39b")!!)
        val vilna = DafPageSource(texts, fakePacks(0, 0), store, fakeWording()).content(page)!!
        val text = vilna.gemara.joinToString(" ") { block -> block.runs.joinToString("") { it.text } }
        assertTrue(text, text.contains("נוסח 39b:1"))
        assertEquals(vilna.gemara.size, Regex("נוסח 39b:").findAll(text).count())
        // Another tractate's page, and an amud whose segments the download does not match, keep the reader's text.
        val other = DafPageSource(texts, fakePacks(0, 0), store, fakeWording()).content(ShasPage(vilnaTractate("Shabbat")!!, Amud.parse("21b")!!))!!
        assertFalse(other.gemara.any { block -> block.runs.any { "נוסח" in it.text } })
        val short = DafPageSource(texts, fakePacks(0, 0), store, fakeWording(skipping = "39b:2")).content(page)!!
        assertFalse(short.gemara.any { block -> block.runs.any { "נוסח" in it.text } })
    }

    // Torah Or's references are stacked in the gutter, so the full stop that runs one on after another is left out.
    private fun wordsOf(blocks: List<PageBlock>) = blocks.sumOf { block ->
        block.runs.joinToString("") { it.text }.split(' ').count { it.isNotEmpty() && !(block.kind == BlockKind.TorahOr && it == ".") }
    }

    @Test
    fun everyWordIsSetOnceAndInsideThePage() {
        for ((rashi, tosafot) in listOf(0 to 0, 40 to 40, 5 to 120, 120 to 5, 200 to 200)) {
            val (content, page) = page("Berakhot", "2a", rashi, tosafot)
            val all = content.gemara + content.inner + content.outer + content.margins.flatMap { it.blocks }
            // Runs joined into one word (a headword and its full stop) count as one.
            val placedWords = page.runs.filter { it.block >= 0 }.groupBy { it.block to it.baseline }.values.sumOf { line ->
                line.sortedByDescending { it.x }.zipWithNext().count { (a, b) -> b.x + b.width < a.x - 0.01f } + 1 +
                    // A Torah Or reference in the gutter is one run of a few words ("ישעיהו מג").
                    line.sumOf { run -> run.text.trim().split(' ').count(String::isNotEmpty) - 1 }
            }
            // The tractate's first word stands alone in its frame, as printed: what comes before it (its reference
            // letter, מתני׳) is left out.
            val captionLeftOut = content.gemara.first().runs.joinToString("") { it.text }.split(' ').filter(String::isNotEmpty).indexOf("מאימתי")
            assertEquals("rashi $rashi, tosafot $tosafot", wordsOf(all) - captionLeftOut, placedWords)
            page.runs.forEach { run ->
                assertTrue(run.text, run.x >= -0.01f && run.x + run.width <= page.width + 0.01f)
                assertTrue(run.text, run.baseline in 0f..page.height)
            }
        }
    }

    @Test
    fun noTwoWordsOverlap() {
        for ((rashi, tosafot) in listOf(40 to 40, 5 to 120, 120 to 5, 200 to 200)) {
            val (_, page) = page("Berakhot", "2b", rashi, tosafot)
            val boxes = page.runs.map { run ->
                val size = spec.size(run.style)
                floatArrayOf(run.x, run.baseline - size * 0.75f, run.x + run.width, run.baseline)
            }
            for (i in boxes.indices) for (j in i + 1 until boxes.size) {
                val a = boxes[i]
                val b = boxes[j]
                val overlap = a[0] < b[2] - 0.01f && b[0] < a[2] - 0.01f && a[1] < b[3] - 0.01f && b[1] < a[3] - 0.01f
                assertFalse("${page.runs[i]} and ${page.runs[j]} (rashi $rashi, tosafot $tosafot)", overlap)
            }
        }
    }

    @Test
    fun rashiIsOnTheBindingSideAndTosafotOnTheOuter() {
        for ((amud, rashiOnRight) in listOf("2a" to true, "2b" to false)) {
            val (_, page) = page("Berakhot", amud, 120, 120)
            val middle = page.width / 2
            val inner = page.runs.filter { page.blocks.getOrNull(it.block)?.kind == BlockKind.Inner }
            val outer = page.runs.filter { page.blocks.getOrNull(it.block)?.kind == BlockKind.Outer }
            assertTrue(inner.isNotEmpty() && outer.isNotEmpty())
            // Their first lines (the opening) sit each on its own half.
            val innerFirst = inner.minBy { it.baseline }
            val outerFirst = outer.minBy { it.baseline }
            assertEquals(rashiOnRight, innerFirst.x > middle)
            assertEquals(!rashiOnRight, outerFirst.x > middle)
        }
    }

    @Test
    fun theTractatesFirstAmudOpensWithItsWordInATallFrameOverTheGemara() {
        val (content, page) = page("Berakhot", "2a")
        assertTrue(content.gemara.first().opensPerek)
        // An ornamented frame of three rules (a frame's rules have height; a margin's dividing rule has none), the word
        // alone in it, and the Gemara under it.
        val frames = page.frames.filter { it.bottom > it.top }
        assertEquals(3, frames.size)
        val word = page.runs.single { it.style == RunStyle.TractateOpening }
        assertEquals("מאימתי", word.text)
        assertEquals(0, page.runs.count { it.style == RunStyle.Opening })
        val frame = frames.first()
        val gemara = page.runs.filter { it.block >= 0 && page.blocks[it.block].kind == BlockKind.Gemara && it.style == RunStyle.Gemara }
        assertTrue(gemara.all { it.baseline > frame.bottom })
        // Rashi's first word is large where the amud opens a perek, Tosafot's on every amud.
        assertEquals(2, page.runs.count { it.style == RunStyle.CommentLead })
        assertTrue(content.header, content.header.startsWith("מאימתי פרק ראשון ברכות"))
        assertEquals("ב.", content.folio)
    }

    @Test
    fun aPerekEndingMidPageGetsItsHadranLineAndTheNextAFramedOpening() {
        // Berakhot's first perek ends on 13a.
        val (content, page) = page("Berakhot", "13a")
        val hadran = content.gemara.indexOfFirst { it.standalone }
        assertTrue(hadran >= 0)
        assertTrue(content.gemara[hadran + 1].opensPerek)
        assertEquals(3, page.frames.count { it.bottom > it.top })
        // The perek's first word, with its מתני׳ once, small over it.
        assertEquals(listOf("היה"), page.runs.filter { it.style == RunStyle.Opening }.map { it.text })
        val opening = content.gemara[hadran + 1].plain
        assertTrue(opening, "מתני׳ היה קורא" in opening && "מתני׳ מתני׳" !in opening)
        // Rashi's first word is not large here: the amud does not open with the perek.
        assertEquals(1, page.runs.count { it.style == RunStyle.CommentLead })
    }

    @Test
    fun theInnerMarginsEntriesStandBesideTheirLines() {
        val (_, page) = page("Berakhot", "2a")
        val lineOf = page.runs.filter { it.block >= 0 && page.blocks[it.block].kind == BlockKind.Gemara }
            .groupBy { page.blocks[it.block].address }.mapValues { (_, runs) -> runs.minOf { it.baseline } }
        val masoret = page.runs.filter { it.block >= 0 && page.blocks[it.block].kind == BlockKind.MasoretHaShas }
            .groupBy { it.block }.values.map { runs -> runs.minOf { it.baseline } to page.blocks[runs.first().block].address }
        assertTrue(masoret.isNotEmpty())
        masoret.forEach { (baseline, address) ->
            val line = lineOf[address] ?: return@forEach
            // Level with its line, or pushed a little lower by the entries before it; never above it.
            assertTrue("$address: $baseline against $line", baseline >= line - 1f)
        }
    }

    @Test
    fun theMarginsCarryTheLinksReferences() {
        val (content, _) = page("Berakhot", "2a")
        val titles = content.margins.map { it.title }
        assertTrue(titles.toString(), "עין משפט נר מצוה" in titles && "מסורת הש״ס" in titles && "תורה אור" in titles)
        val einMishpat = content.margins.single { it.title == "עין משפט נר מצוה" }.blocks.first().plain
        // Its running number through the perek, then the page's letter, as the Vilna page sets them.
        assertTrue(einMishpat, einMishpat.startsWith("א א מיי׳ פ״א מהל׳ קריאת שמע"))
        // The Gemara carries the letters sending to them.
        assertTrue(content.gemara.any { block -> block.runs.any { it.style == RunStyle.Marker && it.text.trim() == "א" } })
    }

    @Test
    fun theGemaraLosesItsModernPunctuationAndPoints() {
        val (content, _) = page("Berakhot", "2a")
        val text = content.gemara.joinToString(" ") { it.plain }
        assertFalse(text, text.any { it in "?,;—" || it in '֑'..'ׇ' && it != '־' })
        assertTrue(text.contains("מאימתי קורין את שמע בערבין"))
    }

    @Test
    fun everyBundledTractateRunsOverItsVilnaAmudim() {
        for (tractate in VilnaShas) {
            val book = tractate.book ?: continue
            val loaded = texts.book(TextBook(TextCollection.Bavli, book)) ?: error(book)
            val first = loaded.index.address(0).substringBefore(':')
            val last = loaded.index.address(loaded.index.lineCount - 1).substringBefore(':')
            assertEquals(book, tractate.first.key, first)
            assertEquals(book, tractate.last.key, last)
        }
    }

    // The page view's own manifest is read when its screen opens: a row the parser refuses (as when the pack manifest
    // gained its Hebrew licence column and this one did not) closed the app there. Every tractate with a Gemara has its
    // download, under the id the page asks for, at the release the commentary packs are on.
    @Test
    fun theVilnaWordingManifestReadsWithADownloadForEveryTractate() {
        val manifest = CommentaryManifest.parse(File(assets, "tzurat-hadaf/vilna-wording.tsv").readText())
        val packs = CommentaryManifest.parse(File(assets, "commentary-packs.tsv").readText())
        assertEquals(packs.baseUrl, manifest.baseUrl)
        val books = VilnaShas.mapNotNull { it.book }.filter { it != "Shekalim" }
        assertEquals(books.map(::vilnaWordingPack).sorted(), manifest.packs.map { it.id }.sorted())
        manifest.packs.forEach { pack ->
            assertFalse(pack.id, pack.builtIn)
            assertTrue(pack.id, pack.bytes > 0 && pack.sha256.length == 64 && pack.file == pack.id + ".zip")
            assertTrue(pack.id, pack.licenceHe.isNotBlank())
        }
    }
}
