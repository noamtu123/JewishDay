// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.hebrewcalendar.YerushalmiYomiCalculator
import com.kosherjava.zmanim.hebrewcalendar.YomiCalculator
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import com.noamtu.jewishday.core.model.ShemiratHaLashonSection
import com.noamtu.jewishday.core.model.kitzurShulchanAruch
import com.noamtu.jewishday.core.model.mishnahYomi
import com.noamtu.jewishday.core.model.rambamYomi
import com.noamtu.jewishday.core.model.shemiratHaLashon
import com.noamtu.jewishday.core.model.tanakhYomi
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Every track's reading, for every day of 2026-2028 (and every daf of a whole Bavli and Yerushalmi cycle),
 * opens the right stretch of the bundled texts: not empty, starting and ending where the schedule says.
 */
class ReaderPortionsTest {
    private val assets = File(System.getProperty("learningTexts"))
    private val library = TextLibrary(DirectoryTextStore(assets))

    private val start = LocalDate.of(2026, 1, 1)
    private val end = LocalDate.of(2028, 12, 31)

    private fun days(from: LocalDate, until: LocalDate) =
        generateSequence(from) { it.plusDays(1) }.takeWhile { it <= until }

    private fun portion(track: OfflineLearningTrack, date: LocalDate): ReaderPortion {
        val plan = assertNotNull("$track has no plan on $date", readingPlan(track, date)).let { readingPlan(track, date)!! }
        return library.portion(plan) ?: fail("$track on $date: $plan does not resolve").let { error("") }
    }

    private fun ReaderPortion.segments() = blocks.filterIsInstance<ReaderBlock.Segment>()

    private fun ReaderPortion.firstAddress() = segments().first().address

    private fun ReaderPortion.lastAddress() = segments().last().address

    /** The line after the part's span, in its book: nothing, or a new section (or page). */
    private fun assertEndsAtBoundary(part: ReadingPart, what: String) {
        val book = library.book(part.book)!!
        val lines = book.index.lines(part.span)!!
        val next = lines.last + 1
        if (next == book.index.lineCount) return
        val boundary = book.index.sectionStartingAt(next) != null || book.index.pageStartingAt(next) != null
        assertTrue("$what ends inside a section", boundary)
    }

    @Test
    fun everyBavliDafOfACycleResolves() {
        // The 12th cycle: 5 January 2020 to 7 June 2027.
        val special = mutableMapOf<String, MutableList<String>>()
        for (date in days(LocalDate.of(2020, 1, 5), LocalDate.of(2027, 6, 7))) {
            val daf = YomiCalculator.getDafYomiBavli(JewishCalendar(date))
            val portion = portion(OfflineLearningTrack.DafYomiBavli, date)
            if (BavliBooks[daf.masechtaNumber] == null || daf.masechtaNumber == 35 && daf.daf == 22) {
                // Shekalim, Kinnim, Middot, and Meilah 22 (which goes on into Kinnim): see the next test.
                val parts = portion.plan.parts.joinToString(" + ") { "${it.book.name} ${portion.firstAddressIn(it.book)}-${portion.lastAddressIn(it.book)}" }
                special.getOrPut("${daf.masechtaNumber}") { mutableListOf() } += "${daf.daf}: $parts"
                continue
            }
            val first = portion.firstAddress().substringBefore(':')
            val last = portion.lastAddress().substringBefore(':')
            assertEquals("$date $daf starts at $first", daf.daf, dafNumber(first))
            assertEquals("$date ${portion.plan}", daf.daf, dafNumber(last))
            assertEndsAtBoundary(portion.plan.parts.single(), "$date")
        }
        assertEquals(
            listOf(
                "22: Meilah 22a:1-22a:4 + Kinnim 1:1-1:4",
                "23: Kinnim 2:1-2:5", "24: Kinnim 3:1-3:5", "25: Kinnim 3:6-3:6 + Tamid 25b:1-25b:${tamid25bEnd()}",
            ),
            special.getValue("35") + special.getValue("36"),
        )
        assertEquals(
            listOf("34: Middot 1:1-2:2", "35: Middot 2:3-3:1", "36: Middot 3:2-4:2", "37: Middot 4:3-5:4"),
            special.getValue("38"),
        )
    }

    @Test
    fun shekalimsDafimTileTheWholeText() {
        // Read from a scan of the Vilna Shas (tools/learning-texts/shekalim-bavli-pages.tsv): 2a-22b, every
        // line of the text on exactly one daf, in order.
        val book = library.book(TextBook(TextCollection.Bavli, "Shekalim"))!!
        var next = 0
        for (daf in 2..22) {
            val lines = book.index.lines(TextSpan.Daf(daf))!!
            assertEquals("daf $daf", next, lines.first)
            next = lines.last + 1
        }
        assertEquals(book.index.lineCount, next)
        val opening = library.portion(
            ReadingPlan(OfflineLearningTrack.DafYomiBavli, start, listOf(ReadingPart(TextBook(TextCollection.Bavli, "Shekalim"), TextSpan.Daf(13)))),
        )!!.segments().first().text.withoutHebrewPoints()
        assertTrue(opening, opening.startsWith("אמר רבי יוסה. קיימתיה"))
    }

    private fun tamid25bEnd(): Int =
        library.book(TextBook(TextCollection.Bavli, "Tamid"))!!.let { book ->
            val lines = book.index.lines(TextSpan.Daf(25))!!
            book.index.address(lines.last).substringAfter(':').toInt()
        }

    private fun ReaderPortion.firstAddressIn(book: TextBook) = segments().first { it.book == book }.address

    private fun ReaderPortion.lastAddressIn(book: TextBook) = segments().last { it.book == book }.address

    @Test
    fun everyYerushalmiDafOfACycleResolves() {
        // More than a whole cycle (1,554 dafim).
        var dafim = 0
        for (date in days(LocalDate.of(2022, 1, 16), LocalDate.of(2026, 6, 12))) {
            val daf = YerushalmiYomiCalculator.getDafYomiYerushalmi(JewishCalendar(date)) ?: continue
            if (daf.masechtaNumber == 38 && daf.daf >= 12) {
                // Niddah's end: the edition's text to its end, then the mishnayot it leaves out (13a = 4:6).
                val portion = portion(OfflineLearningTrack.DafYomiYerushalmi, date)
                val mishnah = portion.segments().filter { it.book.collection == TextCollection.Mishnah }.map { it.address }
                assertEquals(if (daf.daf == 12) listOf("4:2", "4:3", "4:4", "4:5") else listOf("4:6", "4:7"), mishnah)
                continue
            }
            dafim++
            val portion = portion(OfflineLearningTrack.DafYomiYerushalmi, date)
            val pages = portion.blocks.filterIsInstance<ReaderBlock.Heading>().mapNotNull { (it.heading as? TextHeading.Page)?.page }
            assertEquals("$date $daf", daf.daf, dafNumber(pages.first()))
            assertTrue("$date $daf", pages.all { dafNumber(it) == daf.daf })
            assertEndsAtBoundary(portion.plan.parts.single(), "$date")
        }
        assertTrue("$dafim", dafim > 1500)
    }

    @Test
    fun mishnahYomiReadsItsTwoMishnayot() {
        for (date in days(start, end)) {
            val reading = mishnahYomi(date)!!
            val portion = portion(OfflineLearningTrack.MishnahYomi, date)
            assertEquals("$date", "${reading.first.chapter}:${reading.first.mishnah}", portion.firstAddress())
            assertEquals("$date", "${reading.second.chapter}:${reading.second.mishnah}", portion.lastAddress())
            assertEquals("$date", 2, portion.segments().size)
        }
    }

    @Test
    fun rambamReadsItsChapters() {
        for (chapters in listOf(1, 3)) {
            val track = if (chapters == 1) OfflineLearningTrack.RambamYomi else OfflineLearningTrack.RambamYomiThreeChapters
            for (date in days(start, end)) {
                val parts = rambamYomi(date, chapters)!!
                val portion = portion(track, date)
                val segments = portion.segments()
                for (part in parts) {
                    val mine = segments.filter { it.book.name == part.book.english }
                    assertTrue("$date ${part.book.english}", mine.isNotEmpty())
                    val first = mine.first().address
                    val last = mine.last().address
                    when {
                        ':' in part.first -> {
                            assertEquals("$date", part.first, first)
                            assertEquals("$date", part.last, last)
                        }
                        part.first.toInt() > 30 || part.book.english.endsWith("Mitzvot") ||
                            part.book.english == "Transmission of the Oral Law" -> {
                            assertEquals("$date", part.first, first)
                            assertEquals("$date", part.last, last)
                        }
                        else -> {
                            assertEquals("$date", "${part.first}:1", first)
                            assertEquals("$date", part.last, last.substringBefore(':'))
                        }
                    }
                }
                portion.plan.parts.filter { (it.span as TextSpan.Segments).to?.segment == null }
                    .forEach { assertEndsAtBoundary(it, "$date") }
            }
        }
    }

    @Test
    fun tehillimReadsItsChapters() {
        for (date in days(start, end)) {
            val portion = portion(OfflineLearningTrack.TehillimYomi, date)
            val span = portion.plan.parts.single().span as TextSpan.Segments
            assertEquals("$date", "${span.from.section}:${span.from.segment ?: 1}", portion.firstAddress())
            assertEquals("$date", span.to!!.section, portion.lastAddress().substringBefore(':'))
            span.to.segment?.let { assertEquals("$date", "${span.to.section}:$it", portion.lastAddress()) }
                ?: assertEndsAtBoundary(portion.plan.parts.single(), "$date")
        }
    }

    @Test
    fun tanakhYomiReadsItsSeder() {
        val range = Regex("(\\d+):(\\d+)-(?:\\D+ )?(?:(\\d+):)?(\\d+)$")
        for (date in days(start, end)) {
            val reading = tanakhYomi(date) ?: continue
            val portion = portion(OfflineLearningTrack.TanakhYomi, date)
            val (chapter, verse, endChapter, endVerse) = range.find(reading.verses)!!.destructured
            assertEquals("$date ${reading.verses}", "$chapter:$verse", portion.firstAddress())
            assertEquals("$date ${reading.verses}", "${endChapter.ifEmpty { chapter }}:$endVerse", portion.lastAddress())
        }
    }

    @Test
    fun kitzurReadsItsSeifim() {
        val range = Regex("^(\\d+):(\\d+)-(?:(\\d+):)?(\\d+|E)$")
        var days = 0
        for (date in days(start, end)) {
            val reading = kitzurShulchanAruch(date) ?: continue
            val match = range.find(reading.alternative ?: reading.reading)
            if (match == null) {
                // Only "Klalim" (15 Elul), which the edition does not have: the reader opens to say so.
                assertEquals("$date", "Klalim", reading.reading)
                val plan = readingPlan(OfflineLearningTrack.KitzurShulchanAruch, date)!!
                assertEquals(ReadingNote.KitzurKlalim, plan.note)
                assertTrue(plan.parts.isEmpty())
                assertNotNull(library.portion(plan))
                continue
            }
            // Adar II shows the calendar's other track, and says why.
            val note = readingPlan(OfflineLearningTrack.KitzurShulchanAruch, date)!!.note
            assertEquals("$date", if (reading.alternative != null) ReadingNote.KitzurAdarII else null, note)
            days++
            val (siman, seif, endSiman, endSeif) = match.destructured
            val portion = portion(OfflineLearningTrack.KitzurShulchanAruch, date)
            assertEquals("$date", "$siman:$seif", portion.firstAddress())
            val last = endSiman.ifEmpty { siman }
            if (endSeif == "E") {
                assertEquals("$date", last, portion.lastAddress().substringBefore(':'))
                assertEndsAtBoundary(portion.plan.parts.single(), "$date")
            } else {
                assertEquals("$date", "$last:$endSeif", portion.lastAddress())
            }
        }
        assertTrue(days > 1000)
    }

    @Test
    fun shemiratHaLashonReadsItsParagraphs() {
        var footnoteDays = 0
        for (date in days(start, end)) {
            val reading = shemiratHaLashon(date) ?: continue
            val portion = portion(OfflineLearningTrack.ShemiratHaLashon, date)
            val segments = portion.segments()
            if (reading.first == "19.Footnote_in_11") {
                footnoteDays++
                assertTrue("$date", segments.isNotEmpty() && segments.all { it.note && it.address == "2.C.19:11" })
                continue
            }
            val part = "${reading.book}.${reading.section.code()}"
            fun address(place: String) = if (reading.section == ShemiratHaLashonSection.Introduction) {
                "$part:$place"
            } else {
                place.split('.').let { (chapter, paragraph) -> "$part.$chapter:$paragraph" }
            }
            assertEquals("$date $reading", address(reading.first), segments.first { !it.note }.address)
            assertEquals("$date $reading", address(reading.last), segments.last { !it.note }.address)
            // The day that reads 19:11 leaves its footnote to the day after.
            if (part == "2.C" && reading.first.startsWith("19.")) assertTrue("$date", segments.none { it.note })
        }
        assertTrue("$footnoteDays", footnoteDays >= 3)
    }

    private fun ShemiratHaLashonSection.code() = when (this) {
        ShemiratHaLashonSection.Introduction -> "H"
        ShemiratHaLashonSection.Remembering -> "Z"
        ShemiratHaLashonSection.Discerning -> "V"
        ShemiratHaLashonSection.Torah -> "T"
        ShemiratHaLashonSection.Epilogue -> "E"
        ShemiratHaLashonSection.Chapters -> "C"
    }

    // ---- Moments, headings, speed ----

    private fun ReaderPortion.finished() = blocks.filterIsInstance<ReaderBlock.Finished>().map { it.completion }

    @Test
    fun theHadranAndSiyumimComeWhereTheReadingFinishes() {
        val finishedTractates = mutableListOf<String>()
        for (date in days(LocalDate.of(2020, 1, 5), LocalDate.of(2027, 6, 7))) {
            val portion = portion(OfflineLearningTrack.DafYomiBavli, date)
            portion.finished().forEach { completion ->
                when (completion) {
                    is Completion.Tractate -> finishedTractates += completion.book.name
                    is Completion.Cycle -> assertEquals(LocalDate.of(2027, 6, 7), date)
                    is Completion.Book -> fail("$date: a Bavli tractate is not a book")
                }
            }
        }
        // Every tractate of the cycle, once each, Shekalim, Kinnim and Middot included.
        assertEquals(40, finishedTractates.size)
        assertEquals(finishedTractates.size, finishedTractates.toSet().size)
        assertTrue(finishedTractates.containsAll(listOf("Shekalim", "Kinnim", "Middot", "Tamid", "Niddah")))

        var books = 0
        var cycles = 0
        for (date in days(start, end)) {
            portion(OfflineLearningTrack.RambamYomiThreeChapters, date).finished().forEach {
                if (it is Completion.Book) books++
                if (it is Completion.Cycle) cycles++
            }
        }
        assertTrue("$books", books > 150)
        assertTrue("$cycles", cycles >= 3)
        // Tehillim finishes every month.
        val tehillim = days(start, start.plusDays(59)).count { date ->
            portion(OfflineLearningTrack.TehillimYomi, date).finished() == listOf(Completion.Cycle(OfflineLearningTrack.TehillimYomi))
        }
        assertEquals(2, tehillim)
    }

    @Test
    fun perakimAreNamedAtTheirStart() {
        val berakhot = library.portion(
            ReadingPlan(OfflineLearningTrack.DafYomiBavli, start, listOf(ReadingPart(TextBook(TextCollection.Bavli, "Berakhot"), TextSpan.Daf(2)))),
        )!!
        assertEquals(TextHeading.Perek("מאימתי"), (berakhot.blocks.first() as ReaderBlock.Heading).heading)
        val mishnah = library.portion(
            ReadingPlan(
                OfflineLearningTrack.MishnahYomi,
                start,
                listOf(ReadingPart(TextBook(TextCollection.Mishnah, "Berakhot"), TextSpan.Segments(SegmentRef("2", 1), SegmentRef("2", 1)))),
            ),
        )!!
        assertEquals(TextHeading.Perek("היה קורא"), (mishnah.blocks.first() as ReaderBlock.Heading).heading)
    }

    @Test
    fun theLargestPortionsLayOutQuickly() {
        // The heaviest days over the years tested, each from a cold library (nothing read yet).
        val heaviest = listOf(OfflineLearningTrack.RambamYomiThreeChapters, OfflineLearningTrack.DafYomiBavli, OfflineLearningTrack.DafYomiYerushalmi)
            .map { track ->
                track to days(start, end).filter { readingPlan(track, it) != null }.maxBy { date -> portion(track, date).segments().sumOf { it.text.length } }
            }
        for ((track, date) in heaviest) {
            val cold = TextLibrary(DirectoryTextStore(assets))
            val began = System.nanoTime()
            val portion = cold.portion(readingPlan(track, date)!!)!!
            val millis = (System.nanoTime() - began) / 1_000_000
            println("$track $date: ${portion.segments().sumOf { it.text.length }} characters in $millis ms")
            assertTrue("$track took $millis ms", millis < 2_000)
        }
    }

    @Test
    fun aDafOpensFromItsBlocksAsQuicklyAsFromPlainText() {
        // The same tractate, read cold from its brotli blocks and from the same lines written out plainly.
        val book = TextBook(TextCollection.Bavli, "Shabbat")
        val plain = kotlin.io.path.createTempDirectory("plain").toFile()
        try {
            val folder = File(plain, "texts/bavli").apply { mkdirs() }
            File(folder, "Shabbat.txt").writeText(TextLibrary(DirectoryTextStore(assets)).book(book)!!.lines.joinToString("\n", postfix = "\n"))
            File(assets, book.indexPath).copyTo(File(plain, book.indexPath))
            val plan = ReadingPlan(OfflineLearningTrack.DafYomiBavli, start, listOf(ReadingPart(book, TextSpan.Daf(80))))
            fun coldMillis(store: TextStore): Double {
                repeat(5) { TextLibrary(store).portion(plan) } // warm the JIT
                val runs = 20
                val began = System.nanoTime()
                repeat(runs) { TextLibrary(store).portion(plan)!! }
                return (System.nanoTime() - began) / 1e6 / runs
            }
            val blocks = coldMillis(DirectoryTextStore(assets))
            val text = coldMillis(DirectoryTextStore(plain))
            println("Shabbat 80, opened cold: %.2f ms from blocks, %.2f ms from plain text".format(blocks, text))
            assertTrue("Blocks took $blocks ms, plain text $text ms", blocks < text * 2 + 5)
        } finally {
            plain.deleteRecursively()
        }
    }

    // ---- The text itself, at a few known places ----

    private fun text(book: TextBook, span: TextSpan): List<String> =
        library.portion(ReadingPlan(OfflineLearningTrack.DafYomiBavli, start, listOf(ReadingPart(book, span))))!!
            .segments().map { it.text.withoutHebrewPoints() }

    @Test
    fun bavliBerakhotOpensAndNiddahCloses() {
        val berakhot = text(TextBook(TextCollection.Bavli, "Berakhot"), TextSpan.Daf(2))
        assertTrue(berakhot.first(), berakhot.first().startsWith("<b>מתני׳</b> <b>מאימתי</b> קורין את שמע בערבין"))
        val niddah = text(TextBook(TextCollection.Bavli, "Niddah"), TextSpan.Daf(73))
        assertTrue(niddah.takeLast(3).toString(), niddah.takeLast(3).any { it.contains("הליכות עולם לו") })
    }

    @Test
    fun yerushalmiBerakhotOpensWithItsMishnah() {
        val daf = text(TextBook(TextCollection.Yerushalmi, "Berakhot"), TextSpan.Daf(1))
        assertTrue(daf.first(), daf.first().startsWith("<b>משנה:</b> מאימתי קורין את שמע בערבין"))
    }

    @Test
    fun mishnahPsalmsKitzurAndRambamAtKnownPlaces() {
        val mishnah = text(TextBook(TextCollection.Mishnah, "Berakhot"), TextSpan.Segments(SegmentRef("1", 1), SegmentRef("1", 1)))
        assertTrue(mishnah.single(), mishnah.single().startsWith("מאמתי קורין את שמע בערבים"))
        val psalm = text(TextBook(TextCollection.Tanakh, "Psalms"), TextSpan.Segments(SegmentRef("150"), null))
        assertTrue(psalm.last(), psalm.last().startsWith("כל הנשמה תהלל יה"))
        val kitzur = text(KitzurBook, TextSpan.Segments(SegmentRef("1", 1), SegmentRef("1", 1)))
        assertTrue(kitzur.single(), kitzur.single().startsWith("שויתי ה' לנגדי תמיד, הוא כלל גדול בתורה"))
        val kings = text(TextBook(TextCollection.Rambam, "Kings and Wars"), TextSpan.Segments(SegmentRef("12"), SegmentRef("12")))
        assertTrue(kings.last(), kings.last().contains("כמים לים מכסים"))
    }
}
