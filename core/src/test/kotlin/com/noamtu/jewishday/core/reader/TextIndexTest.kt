// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.i18n.EnglishLanguageFormatter
import com.noamtu.jewishday.core.i18n.HebrewLanguageFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextIndexTest {
    // Two halachot; the second segment of 1:1 is cut by page 1b, and 2a starts with halacha 1:2.
    private val index = TextIndex.parse("S\t1:1\t0\nP\t1a\t0\nP\t1b\t2\nC\t2\nS\t1:2\t3\nP\t2a\t3\n", 5)

    @Test
    fun aCutSegmentKeepsOneAddress() {
        assertEquals(listOf("1:1:1", "1:1:2", "1:1:2", "1:2:1", "1:2:2"), (0 until 5).map(index::address))
    }

    @Test
    fun aDafRunsToTheNextDafsPage() {
        assertEquals(0..2, index.lines(TextSpan.Daf(1)))
        assertEquals(3..4, index.lines(TextSpan.Daf(2)))
        assertEquals(null, index.lines(TextSpan.Daf(3)))
    }

    @Test
    fun segmentsAndWholeSections() {
        assertEquals(1..2, index.lines(TextSpan.Segments(SegmentRef("1:1", 2), SegmentRef("1:1", 2))))
        assertEquals(0..4, index.lines(TextSpan.Segments(SegmentRef("1:1"), SegmentRef("1:2"))))
        assertEquals(3..4, index.lines(TextSpan.Segments(SegmentRef("1:2", 1), null)))
        assertEquals(null, index.lines(TextSpan.Segments(SegmentRef("9:9"), null)))
    }

    @Test
    fun aFootnoteKeepsItsParagraphsAddressAndCanBeReadAlone() {
        val book = TextIndex.parse("S\t2.C.19\t0\nN\t2\n", 4)
        assertEquals(listOf("2.C.19:1", "2.C.19:2", "2.C.19:2", "2.C.19:3"), (0 until 4).map(book::address))
        assertEquals(2..2, book.lines(TextSpan.Note(SegmentRef("2.C.19", 2))))
        assertEquals(1..2, book.lines(TextSpan.Segments(SegmentRef("2.C.19", 2), SegmentRef("2.C.19", 2))))
        assertEquals(null, book.lines(TextSpan.Note(SegmentRef("2.C.19", 1))))
    }

    @Test
    fun boldAndPoints() {
        val line = "מתני׳ <b>מֵאֵימָתַי</b> קוֹרִין"
        assertEquals(StyledSegment("מתני׳ מֵאֵימָתַי קוֹרִין", listOf(6 until 16)), styledSegment(line, points = true))
        assertEquals(StyledSegment("מתני׳ מאימתי קורין", listOf(6 until 12)), styledSegment(line, points = false))
        assertTrue("אַ֥שְֽׁרֵי".hasHebrewPoints())
        assertFalse("אשרי־האיש ׀ לא׃".hasHebrewPoints())
        assertEquals("אשרי־האיש ׀", "אַ֥שְֽׁרֵי־הָאִ֗ישׁ ׀".withoutHebrewPoints())
    }

    @Test
    fun headingsInBothLanguages() {
        fun both(heading: TextHeading) = CalendarText.ReaderHeading(heading).let {
            HebrewLanguageFormatter().format(it) to EnglishLanguageFormatter().format(it)
        }
        assertEquals("דף ב׳ ע״א" to "Daf 2a", both(TextHeading.Section(TextCollection.Bavli, "2a", null)))
        assertEquals("דף י״ב ע״ב" to "Daf 12b", both(TextHeading.Page("12b")))
        assertEquals("פרק א׳ הלכה ב׳" to "Chapter 1, Halacha 2", both(TextHeading.Section(TextCollection.Yerushalmi, "1:2", null)))
        assertEquals("סימן י״ב — דין" to "Siman 12 — דין", both(TextHeading.Section(TextCollection.Kitzur, "12", "דין")))
        assertEquals("ברכות" to "Berakhot", both(TextHeading.Book(TextBook(TextCollection.Mishnah, "Berakhot"))))
        assertEquals("יואל" to "Joel", both(TextHeading.Book(TextBook(TextCollection.Tanakh, "Joel"))))
        assertEquals(
            "שער הזכירה, פרק ג׳" to "The Gate of Remembering, Chapter 3",
            both(TextHeading.Section(TextCollection.ShemiratHaLashon, "1.Z.3", null)),
        )
        assertEquals("פרק י״ט" to "Chapter 19", both(TextHeading.Section(TextCollection.ShemiratHaLashon, "2.C.19", null)))
    }
}
