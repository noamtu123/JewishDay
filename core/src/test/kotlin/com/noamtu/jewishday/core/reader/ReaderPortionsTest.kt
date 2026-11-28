// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.hebrewcalendar.YerushalmiYomiCalculator
import com.kosherjava.zmanim.hebrewcalendar.YomiCalculator
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import com.noamtu.jewishday.core.model.kitzurShulchanAruch
import com.noamtu.jewishday.core.model.mishnahYomi
import com.noamtu.jewishday.core.model.rambamYomi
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
    private val library = TextLibrary { path ->
        File(System.getProperty("learningTexts"), path).takeIf(File::exists)?.readText()
    }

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
        var unavailable = 0
        for (date in days(LocalDate.of(2020, 1, 5), LocalDate.of(2027, 6, 7))) {
            val daf = YomiCalculator.getDafYomiBavli(JewishCalendar(date))
            if (BavliBooks[daf.masechtaNumber] == null) {
                assertNull(readingPlan(OfflineLearningTrack.DafYomiBavli, date))
                unavailable++
                continue
            }
            val portion = portion(OfflineLearningTrack.DafYomiBavli, date)
            val first = portion.firstAddress().substringBefore(':')
            val last = portion.lastAddress().substringBefore(':')
            val expectedFirst = if (daf.masechtaNumber == BavliTamid && daf.daf == 26) "25b" else null
            assertTrue("$date $daf starts at $first", first == expectedFirst || dafNumber(first) == daf.daf)
            assertEquals("$date ${portion.plan}", daf.daf, dafNumber(last))
            assertEndsAtBoundary(portion.plan.parts.single(), "$date")
        }
        // Shekalim 2-22, Kinnim 23-25, Middot 34-37.
        assertEquals(21 + 3 + 4, unavailable)
    }

    @Test
    fun everyYerushalmiDafOfACycleResolves() {
        // More than a whole cycle (1,554 dafim).
        var dafim = 0
        for (date in days(LocalDate.of(2022, 1, 16), LocalDate.of(2026, 6, 12))) {
            val daf = YerushalmiYomiCalculator.getDafYomiYerushalmi(JewishCalendar(date)) ?: continue
            if (daf.masechtaNumber == 38 && daf.daf == 13) {
                assertNull(readingPlan(OfflineLearningTrack.DafYomiYerushalmi, date))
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
                // Only "Klalim" (15 Elul), which the edition does not have.
                assertEquals("$date", "Klalim", reading.reading)
                assertNull(readingPlan(OfflineLearningTrack.KitzurShulchanAruch, date))
                continue
            }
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
    fun shemiratHaLashonHasNoReader() {
        assertNull(readingPlan(OfflineLearningTrack.ShemiratHaLashon, start))
    }

    // ---- The text itself, at a few known places ----

    private fun text(book: TextBook, span: TextSpan): List<String> =
        library.portion(ReadingPlan(OfflineLearningTrack.DafYomiBavli, start, listOf(ReadingPart(book, span))))!!
            .segments().map { it.text.withoutHebrewPoints() }

    @Test
    fun bavliBerakhotOpensAndNiddahCloses() {
        val berakhot = text(TextBook(TextCollection.Bavli, "Berakhot"), TextSpan.Daf(2))
        assertTrue(berakhot.first().startsWith("מתני׳ <b>מאימתי</b> קורין את שמע בערבין"))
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
        assertTrue(kitzur.single(), kitzur.single().startsWith("\"שויתי יי לנגדי תמיד\""))
        val kings = text(TextBook(TextCollection.Rambam, "Kings and Wars"), TextSpan.Segments(SegmentRef("12"), SegmentRef("12")))
        assertTrue(kings.last(), kings.last().contains("כמים לים מכסים"))
    }
}
