// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import androidx.compose.runtime.Immutable
import com.noamtu.jewishday.core.model.MishnahTractates
import com.noamtu.jewishday.core.model.OfflineLearningTrack

/** What a heading in the reader names; worded by each language (`CalendarText.ReaderHeading`). */
@Immutable
public sealed interface TextHeading {
    /** The book a part of the reading is in, when the reading crosses books. */
    public data class Book(val book: TextBook) : TextHeading

    /** A section: an amud, a chapter, a chapter and halacha, a siman (with its [title], if the edition has one). */
    public data class Section(val collection: TextCollection, val key: String, val title: String?) : TextHeading

    /** A Vilna page of the Yerushalmi ("2b"). */
    public data class Page(val page: String) : TextHeading

    /** A perek, by the name it is known by (its opening words): "מאימתי". */
    public data class Perek(val name: String) : TextHeading
}

/** What finishing the day's reading also finishes. */
@Immutable
public sealed interface Completion {
    /** A tractate of Talmud or Mishnah: the Hadran is said. */
    public data class Tractate(val book: TextBook) : Completion

    /** A book (a Rambam hilchot, a book of Nach). */
    public data class Book(val book: TextBook) : Completion

    /** The whole cycle of [track]. */
    public data class Cycle(val track: OfflineLearningTrack) : Completion
}

/** One thing the reader shows, in order. */
@Immutable
public sealed interface ReaderBlock {
    public data class Heading(val heading: TextHeading) : ReaderBlock

    /**
     * One segment's text (a line of the book, with <b>…</b> where the edition bolds), and its [address]
     * in [book] — what commentary will hang on.
     */
    public data class Segment(
        val book: TextBook,
        val address: String,
        val text: String,
        val note: Boolean = false,
        // Where its commentary is filed, for a book that has commentary.
        val commentary: CommentaryRef? = null,
    ) : ReaderBlock

    /**
     * [book] begins here (a Rambam hilchot): its introduction, filed under [ref] in a pack of introductions, can be
     * opened here.
     */
    public data class Introduction(val book: TextBook, val ref: CommentaryRef) : ReaderBlock

    /** The reading finishes a tractate, a book or a whole cycle, here. */
    public data class Finished(val completion: Completion) : ReaderBlock
}

/** A day's reading laid out for the reader. */
@Immutable
public data class ReaderPortion(val plan: ReadingPlan, val blocks: List<ReaderBlock>) {
    /** Whether any of it is pointed (nikud or teamim), so a switch to hide them means something. */
    public val hasPoints: Boolean = blocks.any { it is ReaderBlock.Segment && it.text.hasHebrewPoints() }
}

/** Where the reader's books are kept: the app's assets, and the commentaries downloaded. */
public fun interface TextStore {
    /** The file at [path] (e.g. "texts/bavli/Berakhot.idx"), as text, or null if there is none. */
    public fun read(path: String): String?

    /** [length] bytes of the file at [path] from [offset] (a book's brotli block), or null if there is none. */
    public fun bytes(path: String, offset: Long, length: Int): ByteArray? = null
}

/** One book, read and indexed. */
public class LoadedBook(public val lines: List<String>, public val index: TextIndex)

/**
 * Lays out reading plans from a [TextStore], keeping the last few books it read: stepping a day forward
 * usually stays in the same tractate.
 */
public class TextLibrary(private val store: TextStore) {
    private val cache = object : LinkedHashMap<TextBook, LoadedBook>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TextBook, LoadedBook>): Boolean = size > 3
    }

    /** [book], or null if the store does not have it. */
    @Synchronized
    public fun book(book: TextBook): LoadedBook? {
        cache[book]?.let { return it }
        val lines = store.lines(book.textPath.removeSuffix(".txt")) ?: return null
        val index = store.read(book.indexPath) ?: return null
        return LoadedBook(lines, TextIndex.parse(index, lines.size)).also { cache[book] = it }
    }

    /** The day's reading as headings and segments, or null if a book or a place in it is missing. */
    public fun portion(plan: ReadingPlan): ReaderPortion? {
        val blocks = mutableListOf<ReaderBlock>()
        val crossesBooks = plan.parts.map { it.book }.distinct().size > 1
        for ((position, part) in plan.parts.withIndex()) {
            val loaded = book(part.book) ?: return null
            val lines = loaded.index.lines(part.span) ?: return null
            if (crossesBooks) blocks += ReaderBlock.Heading(TextHeading.Book(part.book))
            if (lines.first == 0) introductionRef(part.book, loaded.index)?.let { blocks += ReaderBlock.Introduction(part.book, it) }
            val notesOnly = part.span is TextSpan.Note
            blocks += partBlocks(part.book, loaded, lines, part.showPages, withNotes = part.withNotes || notesOnly)
            // The book ends here, unless the reading goes on into more of the same tractate (Yerushalmi
            // Niddah's last mishnayot, read from the Mishnah).
            val continues = plan.parts.getOrNull(position + 1)?.book?.name == part.book.name
            if (lines.last == loaded.index.lineCount - 1 && !continues && !notesOnly) {
                blocks += completions(plan.track, part.book).map(ReaderBlock::Finished)
            }
        }
        // A day whose reading the edition does not have still opens, to say so (its note).
        return ReaderPortion(plan, blocks).takeIf { portion -> plan.note != null || portion.blocks.any { it is ReaderBlock.Segment } }
    }

    private fun completions(track: OfflineLearningTrack, book: TextBook): List<Completion> = buildList {
        val cycle = book.name == CycleEnds[track] || book.collection in SingleBookCollections
        when {
            book.collection in TractateCollections -> add(Completion.Tractate(book))
            !cycle -> add(Completion.Book(book))
        }
        if (cycle) add(Completion.Cycle(track))
    }

    private fun partBlocks(
        book: TextBook,
        loaded: LoadedBook,
        lines: IntRange,
        showPages: Boolean,
        withNotes: Boolean,
    ): List<ReaderBlock> = buildList {
        val index = loaded.index
        for (line in lines) {
            // The first line names where the reading starts, even mid-section; later ones only what starts there.
            val perek = if (line == lines.first) index.perekAt(line) else index.perekStartingAt(line)
            if (perek != null) add(ReaderBlock.Heading(TextHeading.Perek(perek)))
            val section = if (line == lines.first) index.sectionAt(line) else index.sectionStartingAt(line)
            if (section != null && section.key.isNotEmpty()) {
                add(ReaderBlock.Heading(TextHeading.Section(book.collection, section.key, section.title)))
            }
            val page = if (line == lines.first) index.pageAt(line) else index.pageStartingAt(line)
            if (page != null && showPages) add(ReaderBlock.Heading(TextHeading.Page(page.page)))
            val text = loaded.lines[line]
            val note = index.isNote(line)
            if (text.isNotBlank() && (withNotes || !note)) {
                add(ReaderBlock.Segment(book, index.address(line), text, note, commentaryRef(book, index, line)))
            }
        }
    }
}

private val TractateCollections = setOf(TextCollection.Bavli, TextCollection.Yerushalmi, TextCollection.Mishnah)

// Books that are a whole cycle by themselves.
private val SingleBookCollections = setOf(TextCollection.Kitzur, TextCollection.ShemiratHaLashon)

// The book each track's cycle ends with. Tehillim's is Psalms, finished each month.
private val CycleEnds: Map<OfflineLearningTrack, String> by lazy {
    mapOf(
        OfflineLearningTrack.DafYomiBavli to "Niddah",
        OfflineLearningTrack.DafYomiYerushalmi to "Niddah",
        OfflineLearningTrack.MishnahYomi to MishnahTractates.last().english,
        OfflineLearningTrack.RambamYomi to "Kings and Wars",
        OfflineLearningTrack.RambamYomiThreeChapters to "Kings and Wars",
        OfflineLearningTrack.TehillimYomi to "Psalms",
        OfflineLearningTrack.TanakhYomi to "II Chronicles",
    )
}

// Books with introductions: the Rambam's sets of laws, and his introduction (books of chapters and halachot), not the
// lists that open the work: the mitzvot, one by one, and the overview of its contents (in chapters, but no set of laws).
internal fun introductionRef(book: TextBook, index: TextIndex): CommentaryRef? {
    if (book.collection != TextCollection.Rambam || ':' !in index.address(0) || book.name == RambamOverview) return null
    return CommentaryRef.introduction(CommentaryCorpus.Rambam, book.assetName)
}

private const val RambamOverview = "Overview of Mishneh Torah Contents"

// Bavli Shekalim is the Yerushalmi's text: its commentary is the Yerushalmi's, at the line's Yerushalmi address.
internal fun commentaryRef(book: TextBook, index: TextIndex, line: Int): CommentaryRef? {
    index.originAddress(line)?.let { return CommentaryRef(CommentaryCorpus.Yerushalmi, book.assetName, it) }
    val corpus = book.collection.commentaryCorpus() ?: return null
    return CommentaryRef(corpus, book.assetName, index.address(line))
}
