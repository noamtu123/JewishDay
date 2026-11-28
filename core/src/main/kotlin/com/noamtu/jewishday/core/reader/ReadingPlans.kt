// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import androidx.compose.runtime.Immutable
import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.hebrewcalendar.YerushalmiYomiCalculator
import com.kosherjava.zmanim.hebrewcalendar.YomiCalculator
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import com.noamtu.jewishday.core.model.kitzurShulchanAruch
import com.noamtu.jewishday.core.model.mishnahYomi
import com.noamtu.jewishday.core.model.rambamYomi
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
    /**
     * A whole daf: both amudim in the Bavli, from the start of its Vilna page to the next daf's in the
     * Yerushalmi. [fromBookStart] takes in what the book prints before it (Tamid opens on 25b, read with 26).
     */
    public data class Daf(val daf: Int, val fromBookStart: Boolean = false) : TextSpan

    /**
     * From [from] (its first segment when [SegmentRef.segment] is null) through [to] (its last), or to the
     * end of the book when [to] is null.
     */
    public data class Segments(val from: SegmentRef, val to: SegmentRef?) : TextSpan
}

/** One book's share of a day's reading. */
@Immutable
public data class ReadingPart(val book: TextBook, val span: TextSpan)

/** A day's reading on one track, in order: usually one part, more when it crosses books. */
@Immutable
public data class ReadingPlan(val track: OfflineLearningTrack, val date: LocalDate, val parts: List<ReadingPart>)

/**
 * The text [track] reads on [date], or null when the reader has none for it: a day the track rests,
 * Shemirat HaLashon (not bundled), and the few dafim the bundled editions cannot place (see [BavliBooks]).
 */
public fun readingPlan(track: OfflineLearningTrack, date: LocalDate): ReadingPlan? {
    val parts = when (track) {
        OfflineLearningTrack.DafYomiBavli -> bavliParts(date)
        OfflineLearningTrack.DafYomiYerushalmi -> yerushalmiParts(date)
        OfflineLearningTrack.MishnahYomi -> mishnahParts(date)
        OfflineLearningTrack.RambamYomi -> rambamParts(date, 1)
        OfflineLearningTrack.RambamYomiThreeChapters -> rambamParts(date, 3)
        OfflineLearningTrack.TehillimYomi -> tehillimParts(date)
        OfflineLearningTrack.TanakhYomi -> tanakhYomi(date)?.let { tanakhParts(it.verses) }
        OfflineLearningTrack.ShemiratHaLashon -> null
        OfflineLearningTrack.KitzurShulchanAruch -> kitzurParts(date)
    }
    return parts?.takeIf { it.isNotEmpty() }?.let { ReadingPlan(track, date, it) }
}

/** Whether [track]'s row opens the reader at all (some tracks still do not on some days). */
public fun OfflineLearningTrack.hasReader(): Boolean = this != OfflineLearningTrack.ShemiratHaLashon

private fun bavliParts(date: LocalDate): List<ReadingPart>? {
    val daf = runCatching { YomiCalculator.getDafYomiBavli(JewishCalendar(date)) }.getOrNull() ?: return null
    val name = BavliBooks.getOrNull(daf.masechtaNumber) ?: return null
    val span = TextSpan.Daf(daf.daf, fromBookStart = daf.masechtaNumber == BavliTamid && daf.daf == 26)
    return listOf(ReadingPart(TextBook(TextCollection.Bavli, name), span))
}

// The edition breaks off in Niddah's fourth chapter without marking its last page, 13a.
private const val YerushalmiNiddah = 38
private const val YerushalmiNiddahUnmarked = 13

private fun yerushalmiParts(date: LocalDate): List<ReadingPart>? {
    val daf = runCatching { YerushalmiYomiCalculator.getDafYomiYerushalmi(JewishCalendar(date)) }.getOrNull() ?: return null
    if (daf.masechtaNumber == YerushalmiNiddah && daf.daf == YerushalmiNiddahUnmarked) return null
    val name = YerushalmiBooks.getOrNull(daf.masechtaNumber) ?: return null
    return listOf(ReadingPart(TextBook(TextCollection.Yerushalmi, name), TextSpan.Daf(daf.daf)))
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
