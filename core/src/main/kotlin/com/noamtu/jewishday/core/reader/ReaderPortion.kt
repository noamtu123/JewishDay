// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import androidx.compose.runtime.Immutable

/** What a heading in the reader names; worded by each language (`CalendarText.ReaderHeading`). */
@Immutable
public sealed interface TextHeading {
    /** The book a part of the reading is in, when the reading crosses books. */
    public data class Book(val book: TextBook) : TextHeading

    /** A section: an amud, a chapter, a chapter and halacha, a siman (with its [title], if the edition has one). */
    public data class Section(val collection: TextCollection, val key: String, val title: String?) : TextHeading

    /** A Vilna page of the Yerushalmi ("2b"). */
    public data class Page(val page: String) : TextHeading
}

/** One thing the reader shows, in order. */
@Immutable
public sealed interface ReaderBlock {
    public data class Heading(val heading: TextHeading) : ReaderBlock

    /**
     * One segment's text (a line of the book, with <b>…</b> where the edition bolds), and its [address]
     * in [book] — what commentary will hang on.
     */
    public data class Segment(val book: TextBook, val address: String, val text: String, val note: Boolean = false) : ReaderBlock
}

/** A day's reading laid out for the reader. */
@Immutable
public data class ReaderPortion(val plan: ReadingPlan, val blocks: List<ReaderBlock>) {
    /** Whether any of it is pointed (nikud or teamim), so a switch to hide them means something. */
    public val hasPoints: Boolean = blocks.any { it is ReaderBlock.Segment && it.text.hasHebrewPoints() }
}

/** Where the reader's books are kept: the app's assets today, perhaps a downloaded pack tomorrow. */
public fun interface TextStore {
    /** The file at [path] (e.g. "texts/bavli/Berakhot.txt"), or null if there is none. */
    public fun read(path: String): String?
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
        val text = store.read(book.textPath) ?: return null
        val index = store.read(book.indexPath) ?: return null
        val lines = text.removeSuffix("\n").split('\n')
        return LoadedBook(lines, TextIndex.parse(index, lines.size)).also { cache[book] = it }
    }

    /** The day's reading as headings and segments, or null if a book or a place in it is missing. */
    public fun portion(plan: ReadingPlan): ReaderPortion? {
        val blocks = mutableListOf<ReaderBlock>()
        val crossesBooks = plan.parts.map { it.book }.distinct().size > 1
        for (part in plan.parts) {
            val loaded = book(part.book) ?: return null
            val lines = loaded.index.lines(part.span) ?: return null
            if (crossesBooks) blocks += ReaderBlock.Heading(TextHeading.Book(part.book))
            val notesOnly = part.span is TextSpan.Note
            blocks += partBlocks(part.book, loaded, lines, part.showPages, withNotes = part.withNotes || notesOnly)
        }
        return ReaderPortion(plan, blocks).takeIf { portion -> portion.blocks.any { it is ReaderBlock.Segment } }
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
            val section = if (line == lines.first) index.sectionAt(line) else index.sectionStartingAt(line)
            if (section != null && section.key.isNotEmpty()) {
                add(ReaderBlock.Heading(TextHeading.Section(book.collection, section.key, section.title)))
            }
            val page = if (line == lines.first) index.pageAt(line) else index.pageStartingAt(line)
            if (page != null && showPages) add(ReaderBlock.Heading(TextHeading.Page(page.page)))
            val text = loaded.lines[line]
            val note = index.isNote(line)
            if (text.isNotBlank() && (withNotes || !note)) add(ReaderBlock.Segment(book, index.address(line), text, note))
        }
    }
}
