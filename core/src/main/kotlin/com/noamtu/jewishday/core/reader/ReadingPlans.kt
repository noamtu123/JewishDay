// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import androidx.compose.runtime.Immutable
import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.hebrewcalendar.YerushalmiYomiCalculator
import com.kosherjava.zmanim.hebrewcalendar.YomiCalculator
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import com.noamtu.jewishday.core.model.kitzurShulchanAruch
import com.noamtu.jewishday.core.model.mishnahYomi
import com.noamtu.jewishday.core.model.ShemiratHaLashonSection
import com.noamtu.jewishday.core.model.rambamYomi
import com.noamtu.jewishday.core.model.shemiratHaLashon
import com.noamtu.jewishday.core.model.tanakhYomi
import com.noamtu.jewishday.core.model.tehillimRangeForDay
import java.time.LocalDate

// What a day's reading is, as places in the bundled books: the same schedules the zmanim screen lists
// (LearningSchedules.kt, TehillimYomi.kt, KosherJava's daf calculators), turned into spans of text.

/** A place inside a book: a [section]'s key and one of its segments, or the whole section when [segment] is null. */
@Immutable
public data class SegmentRef(val section: String, val segment: Int? = null)

/** A stretch of one book. */
@Immutable
public sealed interface TextSpan {
    /** A whole daf: both amudim in the Bavli, from the start of its Vilna page to the next daf's in the Yerushalmi. */
    public data class Daf(val daf: Int) : TextSpan

    /** The footnote (or notes) to one segment, on its own: Shemirat HaLashon reads one on a day of its own. */
    public data class Note(val of: SegmentRef) : TextSpan

    /**
     * From [from] (its first segment when [SegmentRef.segment] is null) through [to] (its last), or to the
     * end of the book when [to] is null.
     */
    public data class Segments(val from: SegmentRef, val to: SegmentRef?) : TextSpan
}

/** One book's share of a day's reading. */
@Immutable
public data class ReadingPart(
    val book: TextBook,
    val span: TextSpan,
    val showPages: Boolean = true,
    // Whether the footnotes within the span are shown; not where one is read on a day of its own.
    val withNotes: Boolean = true,
    // Whether reaching the book's end here finishes it (not for a Shekalim perek shown on its first daf too).
    val canFinish: Boolean = true,
)

/** Where the text shown is not exactly the day's reading, what it is instead. */
public enum class ReadingNote {
    /** The Bavli's Shekalim: the edition does not mark the Bavli's pages, so the whole perek (or two) the daf is in. */
    WholeChapters,
}

/** A day's reading on one track, in order: usually one part, more when it crosses books. */
@Immutable
public data class ReadingPlan(
    val track: OfflineLearningTrack,
    val date: LocalDate,
    val parts: List<ReadingPart>,
    val note: ReadingNote? = null,
)

/**
 * The text [track] reads on [date], or null when the reader has none for it: a day the track rests,
 * Shemirat HaLashon (not bundled), and the few dafim the bundled editions cannot place (see [BavliBooks]).
 */
public fun readingPlan(track: OfflineLearningTrack, date: LocalDate): ReadingPlan? {
    val parts = when (track) {
        OfflineLearningTrack.DafYomiBavli -> return bavliPlan(date)
        OfflineLearningTrack.DafYomiYerushalmi -> return yerushalmiPlan(date)
        OfflineLearningTrack.MishnahYomi -> mishnahParts(date)
        OfflineLearningTrack.RambamYomi -> rambamParts(date, 1)
        OfflineLearningTrack.RambamYomiThreeChapters -> rambamParts(date, 3)
        OfflineLearningTrack.TehillimYomi -> tehillimParts(date)
        OfflineLearningTrack.TanakhYomi -> tanakhYomi(date)?.let { tanakhParts(it.verses) }
        OfflineLearningTrack.ShemiratHaLashon -> shemiratHaLashonParts(date)
        OfflineLearningTrack.KitzurShulchanAruch -> kitzurParts(date)
    }
    return parts?.takeIf { it.isNotEmpty() }?.let { ReadingPlan(track, date, it) }
}

private fun plan(track: OfflineLearningTrack, date: LocalDate, vararg parts: ReadingPart, note: ReadingNote? = null) =
    ReadingPlan(track, date, parts.toList(), note)

private fun bavliPlan(date: LocalDate): ReadingPlan? {
    val daf = runCatching { YomiCalculator.getDafYomiBavli(JewishCalendar(date)) }.getOrNull() ?: return null
    val track = OfflineLearningTrack.DafYomiBavli
    fun bavli(name: String, daf: Int) = ReadingPart(TextBook(TextCollection.Bavli, name), TextSpan.Daf(daf))
    fun mishnah(name: String, from: String, to: String) =
        ReadingPart(TextBook(TextCollection.Mishnah, name), TextSpan.Segments(mishnahRef(from), mishnahRef(to)))
    return when (daf.masechtaNumber) {
        BavliShekalim -> shekalimPlan(date, daf.daf)
        // Meilah ends on 22a; the rest of the daf is Kinnim's first perek.
        BavliMeilah -> if (daf.daf == KinnimFirstDaf) {
            plan(track, date, bavli("Meilah", daf.daf), mishnah("Kinnim", "1:1", "1:4"))
        } else {
            plan(track, date, bavli("Meilah", daf.daf))
        }
        BavliKinnim -> {
            val (from, to) = KinnimDafim[daf.daf] ?: return null
            // Kinnim ends on 25a, and Tamid begins on 25b.
            val tamid = listOfNotNull(bavli("Tamid", daf.daf).takeIf { daf.daf == TamidFirstDaf })
            plan(track, date, mishnah("Kinnim", from, to), *tamid.toTypedArray())
        }
        BavliMiddot -> MiddotDafim[daf.daf]?.let { (from, to) -> plan(track, date, mishnah("Middot", from, to)) }
        else -> BavliBooks.getOrNull(daf.masechtaNumber)?.let { plan(track, date, bavli(it, daf.daf)) }
    }
}

private fun mishnahRef(place: String): SegmentRef = chapterAndNumber(place)

// KosherJava's masechta numbers for the tractates the Vilna Shas prints without a Bavli of their own.
private const val BavliShekalim = 4
private const val BavliMeilah = 35
private const val BavliKinnim = 36
private const val BavliMiddot = 38
private const val KinnimFirstDaf = 22
private const val TamidFirstDaf = 25

// The mishnayot of Kinnim and Middot (Kaufmann's numbering) on each Vilna daf, each given to the daf it ends
// on. From the Kollel Iyun Hadaf outlines of each amud (dafyomi.co.il, "Point by Point" and "Background").
private val KinnimDafim = mapOf(23 to ("2:1" to "2:5"), 24 to ("3:1" to "3:5"), 25 to ("3:6" to "3:6"))
private val MiddotDafim = mapOf(
    34 to ("1:1" to "2:2"),
    35 to ("2:3" to "3:1"),
    36 to ("3:2" to "4:2"),
    37 to ("4:3" to "5:4"),
)

// Where each perek of Shekalim starts in the Vilna Shas (daf, and whether at its top): the same outlines.
// The Guggenheimer text does not mark these pages, so a daf shows the whole perek it is in, or both where
// one ends and the next begins on it.
private val ShekalimPerekStarts = listOf(2 to true, 5 to false, 7 to false, 9 to false, 13 to false, 15 to false, 19 to true, 21 to false)

private fun shekalimPlan(date: LocalDate, daf: Int): ReadingPlan? {
    val last = ShekalimPerekStarts.indexOfLast { it.first <= daf }.takeIf { it >= 0 } ?: return null
    val (start, atTop) = ShekalimPerekStarts[last]
    val first = if (start == daf && !atTop) last - 1 else last
    val book = TextBook(TextCollection.Yerushalmi, "Shekalim")
    val span = TextSpan.Segments(SegmentRef("${first + 1}:1"), ShekalimChapterEnds[last])
    val part = ReadingPart(book, span, showPages = false, canFinish = daf == ShekalimLastDaf)
    return plan(OfflineLearningTrack.DafYomiBavli, date, part, note = ReadingNote.WholeChapters)
}

private const val ShekalimLastDaf = 22

// The last halacha of each of Shekalim's eight chapters in the edition.
private val ShekalimChapterEnds = listOf("1:4", "2:5", "3:3", "4:5", "5:4", "6:4", "7:3", "8:4").map { SegmentRef(it) }

// Guggenheimer's Niddah stops after 4:1: the Yerushalmi has no gemara on the rest of chapter four, only its
// mishnayot, which the edition leaves out. Vilna 12b runs on through 4:5, and 13a begins at 4:6 (Mechon-Mamre's
// Yerushalmi on Sefaria marks it there); those mishnayot are read from the Kaufmann Mishnah.
private const val YerushalmiNiddah = 38
private const val NiddahLastDaf = 13

private fun yerushalmiPlan(date: LocalDate): ReadingPlan? {
    val daf = runCatching { YerushalmiYomiCalculator.getDafYomiYerushalmi(JewishCalendar(date)) }.getOrNull() ?: return null
    val name = YerushalmiBooks.getOrNull(daf.masechtaNumber) ?: return null
    val book = TextBook(TextCollection.Yerushalmi, name)
    val track = OfflineLearningTrack.DafYomiYerushalmi
    fun niddahMishnah(from: String, to: String) =
        ReadingPart(TextBook(TextCollection.Mishnah, "Niddah"), TextSpan.Segments(chapterAndNumber(from), chapterAndNumber(to)))
    return when {
        daf.masechtaNumber != YerushalmiNiddah -> plan(track, date, ReadingPart(book, TextSpan.Daf(daf.daf)))
        daf.daf == NiddahLastDaf - 1 -> plan(track, date, ReadingPart(book, TextSpan.Daf(daf.daf)), niddahMishnah("4:2", "4:5"))
        daf.daf == NiddahLastDaf -> plan(track, date, niddahMishnah("4:6", "4:7"))
        else -> plan(track, date, ReadingPart(book, TextSpan.Daf(daf.daf)))
    }
}

private fun mishnahParts(date: LocalDate): List<ReadingPart>? {
    val reading = mishnahYomi(date) ?: return null
    val (first, second) = reading.first to reading.second
    fun ref(chapter: Int, mishnah: Int) = SegmentRef(chapter.toString(), mishnah)
    val start = ref(first.chapter, first.mishnah)
    val end = ref(second.chapter, second.mishnah)
    return if (first.tractate == second.tractate) {
        listOf(ReadingPart(TextBook(TextCollection.Mishnah, first.tractate.english), TextSpan.Segments(start, end)))
    } else {
        // The first tractate's last mishnah, then the next tractate's first.
        listOf(
            ReadingPart(TextBook(TextCollection.Mishnah, first.tractate.english), TextSpan.Segments(start, start)),
            ReadingPart(TextBook(TextCollection.Mishnah, second.tractate.english), TextSpan.Segments(end, end)),
        )
    }
}

// The three introductory books read by mitzvah or paragraph are one unnamed section each.
private val RambamSingleSectionBooks = setOf("Transmission of the Oral Law", "Positive Mitzvot", "Negative Mitzvot")

private fun rambamParts(date: LocalDate, chaptersPerDay: Int): List<ReadingPart>? =
    rambamYomi(date, chaptersPerDay)?.map { part ->
        val book = TextBook(TextCollection.Rambam, part.book.english)
        val span = when {
            part.book.english in RambamSingleSectionBooks ->
                TextSpan.Segments(SegmentRef("", part.first.toInt()), SegmentRef("", part.last.toInt()))
            ':' in part.first -> TextSpan.Segments(chapterAndNumber(part.first), chapterAndNumber(part.last))
            else -> TextSpan.Segments(SegmentRef(part.first), SegmentRef(part.last))
        }
        ReadingPart(book, span)
    }

private fun chapterAndNumber(place: String): SegmentRef {
    val (chapter, number) = place.split(':')
    return SegmentRef(chapter, number.toInt())
}

private val Psalms = TextBook(TextCollection.Tanakh, "Psalms")

private fun tehillimParts(date: LocalDate): List<ReadingPart> {
    val calendar = JewishCalendar(date)
    val range = tehillimRangeForDay(calendar.jewishDayOfMonth, calendar.daysInJewishMonth)
    val span = TextSpan.Segments(
        SegmentRef(range.chapterStart.toString(), range.verseStart),
        SegmentRef(range.chapterEnd.toString(), range.verseEnd),
    )
    return listOf(ReadingPart(Psalms, span))
}

// "I Kings 7:21-8:10", "Joshua 10:8-41", "Hosea 14:6-Joel 2:26".
private val VerseRange = Regex("^(.+?) (\\d+):(\\d+)-(?:(\\D+?) )?(?:(\\d+):)?(\\d+)$")

internal fun tanakhParts(verses: String): List<ReadingPart>? {
    val match = VerseRange.find(verses) ?: return null
    val (book, chapter, verse, endBook, endChapter, endVerse) = match.destructured
    val start = SegmentRef(chapter, verse.toInt())
    val end = SegmentRef(endChapter.ifEmpty { chapter }, endVerse.toInt())
    return if (endBook.isEmpty() || endBook == book) {
        listOf(ReadingPart(TextBook(TextCollection.Tanakh, book), TextSpan.Segments(start, end)))
    } else {
        listOf(
            ReadingPart(TextBook(TextCollection.Tanakh, book), TextSpan.Segments(start, null)),
            ReadingPart(TextBook(TextCollection.Tanakh, endBook), TextSpan.Segments(SegmentRef("1", 1), end)),
        )
    }
}

// "133:27-134:1", "40:14-40:E", "50:1-10".
private val KitzurRange = Regex("^(\\d+):(\\d+)-(?:(\\d+):)?(\\d+|E)$")

private fun kitzurParts(date: LocalDate): List<ReadingPart>? {
    val reading = kitzurShulchanAruch(date) ?: return null
    // A leap year's Adar II reads Hilchot Shmita v'Terumah, which the edition does not have; the review of
    // Hilchot Brachot offered beside it does. ("Klalim", on 15 Elul, is not in it either.)
    val match = KitzurRange.find(reading.alternative ?: reading.reading) ?: return null
    val (siman, seif, endSiman, endSeif) = match.destructured
    val start = SegmentRef(siman, seif.toInt())
    val end = SegmentRef(endSiman.ifEmpty { siman }, endSeif.toIntOrNull())
    return listOf(ReadingPart(KitzurBook, TextSpan.Segments(start, end)))
}

// The schedule's places: "8.4" (chapter.paragraph), the introduction's plain "13", and the one footnote
// read on a day of its own, chelek bet 19:11's.
private const val ShemiratFootnote = "19.Footnote_in_11"

private fun shemiratHaLashonParts(date: LocalDate): List<ReadingPart>? {
    val reading = shemiratHaLashon(date) ?: return null
    val part = when (reading.section) {
        ShemiratHaLashonSection.Introduction -> "H"
        ShemiratHaLashonSection.Remembering -> "Z"
        ShemiratHaLashonSection.Discerning -> "V"
        ShemiratHaLashonSection.Torah -> "T"
        ShemiratHaLashonSection.Epilogue -> "E"
        ShemiratHaLashonSection.Chapters -> "C"
    }
    val prefix = "${reading.book}.$part"
    if (reading.first == ShemiratFootnote) {
        return listOf(ReadingPart(ShemiratHaLashonBook, TextSpan.Note(SegmentRef("$prefix.19", 11))))
    }
    fun place(place: String): SegmentRef = if (part == "H") {
        SegmentRef(prefix, place.toInt())
    } else {
        val (chapter, paragraph) = place.split('.')
        SegmentRef("$prefix.$chapter", paragraph.toInt())
    }
    val from = place(reading.first)
    val to = place(reading.last)
    // The day that reads 19:11 leaves its footnote to the next day.
    val footnoteOnItsOwn = prefix == "2.C" && reading.first.startsWith("19.") && reading.first != ShemiratFootnote
    return listOf(ReadingPart(ShemiratHaLashonBook, TextSpan.Segments(from, to), withNotes = !footnoteOnItsOwn))
}
