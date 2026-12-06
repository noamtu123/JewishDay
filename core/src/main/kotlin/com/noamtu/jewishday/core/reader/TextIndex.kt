// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

/**
 * A book's index (its .idx file, see tools/learning-texts/build.py): where each section and Vilna page
 * starts, and which lines carry on a segment cut at a page. Lines are the book's .txt lines, from 0.
 */
public class TextIndex private constructor(
    public val lineCount: Int,
    internal val sections: List<Section>,
    internal val pages: List<Page>,
    private val pereks: Map<Int, String>,
    private val origins: Map<Int, String>,
    private val sectionOfLine: IntArray,
    private val segmentOfLine: IntArray,
    private val noteLines: BooleanArray,
) {
    internal data class Section(val key: String, val start: Int, val title: String?)

    internal data class Page(val page: String, val start: Int) {
        val daf: Int get() = dafNumber(page)
    }

    /** Whether [line] is a footnote to the segment above it rather than the segment itself. */
    public fun isNote(line: Int): Boolean = noteLines[line]

    /** Where [line]'s segment sits in the book it was taken from, if the book records it (Bavli Shekalim). */
    public fun originAddress(line: Int): String? = origins[line]

    /** The name of the perek starting at [line], if one does. */
    internal fun perekStartingAt(line: Int): String? = pereks[line]

    /** The name of the perek [line] is in, if the book names its perakim. */
    internal fun perekAt(line: Int): String? = pereks.entries.filter { it.key <= line }.maxByOrNull { it.key }?.value

    /** The section [line] belongs to. */
    internal fun sectionAt(line: Int): Section = sections[sectionOfLine[line]]

    /**
     * The address of the segment on [line], as Sefaria numbers it: "2a:5", "1:2:7", "3:12", or just "84"
     * in a book of one unnamed section. Commentary is keyed by it (a comment adds ":n").
     */
    public fun address(line: Int): String {
        val key = sectionAt(line).key
        val number = segmentOfLine[line]
        return if (key.isEmpty()) number.toString() else "$key:$number"
    }

    /** The section starting at [line], if one does. */
    internal fun sectionStartingAt(line: Int): Section? =
        sectionAt(line).takeIf { it.start == line }

    /** The Vilna page starting at [line], if one does. */
    internal fun pageStartingAt(line: Int): Page? = pages.firstOrNull { it.start == line }

    /** The page [line] is on, if the book marks pages. */
    internal fun pageAt(line: Int): Page? = pages.lastOrNull { it.start <= line }

    /** The lines [span] covers, or null when the book has no such place. */
    public fun lines(span: TextSpan): IntRange? = when (span) {
        is TextSpan.Daf -> dafLines(span)
        is TextSpan.Segments -> segmentLines(span)
        is TextSpan.Note -> noteLines(span)
    }

    private fun noteLines(span: TextSpan.Note): IntRange? {
        val section = sectionIndex(span.of.section) ?: return null
        val notes = (sections[section].start until sectionEnd(section))
            .filter { segmentOfLine[it] == span.of.segment && noteLines[it] }
        return notes.takeIf { it.isNotEmpty() }?.let { it.first()..it.last() }
    }

    private fun dafLines(span: TextSpan.Daf): IntRange? {
        val starts = if (pages.isEmpty()) sections.map { dafNumber(it.key) to it.start } else pages.map { it.daf to it.start }
        val first = starts.firstOrNull { it.first == span.daf } ?: return null
        val end = starts.firstOrNull { it.first > span.daf }?.second ?: lineCount
        return first.second until end
    }

    private fun segmentLines(span: TextSpan.Segments): IntRange? {
        val from = sectionIndex(span.from.section) ?: return null
        val start = span.from.segment?.let { firstLineOf(from, it) ?: return null } ?: sections[from].start
        val end = when (val to = span.to) {
            null -> lineCount - 1
            else -> {
                val section = sectionIndex(to.section) ?: return null
                to.segment?.let { lastLineOf(section, it) ?: return null } ?: (sectionEnd(section) - 1)
            }
        }
        return (start..end).takeUnless { it.isEmpty() }
    }

    private fun sectionIndex(key: String): Int? = sections.indexOfFirst { it.key == key }.takeIf { it >= 0 }

    private fun sectionEnd(section: Int): Int = sections.getOrNull(section + 1)?.start ?: lineCount

    private fun firstLineOf(section: Int, segment: Int): Int? =
        (sections[section].start until sectionEnd(section)).firstOrNull { segmentOfLine[it] == segment && !noteLines[it] }

    private fun lastLineOf(section: Int, segment: Int): Int? =
        (sections[section].start until sectionEnd(section)).lastOrNull { segmentOfLine[it] == segment }

    public companion object {
        /** Reads an .idx file for a book of [lineCount] lines. */
        public fun parse(index: String, lineCount: Int): TextIndex {
            val sections = mutableListOf<Section>()
            val pages = mutableListOf<Page>()
            val continues = BooleanArray(lineCount)
            val notes = BooleanArray(lineCount)
            val pereks = mutableMapOf<Int, String>()
            val origins = mutableMapOf<Int, String>()
            index.lineSequence().filter(String::isNotEmpty).forEach { entry ->
                val fields = entry.split('\t')
                when (fields[0]) {
                    "S" -> sections += Section(fields[1], fields[2].toInt(), fields.getOrNull(3)?.takeIf(String::isNotBlank))
                    "P" -> pages += Page(fields[1], fields[2].toInt())
                    "C" -> continues[fields[1].toInt()] = true
                    "N" -> notes[fields[1].toInt()] = true
                    "H" -> pereks[fields[1].toInt()] = fields[2]
                    "O" -> origins[fields[1].toInt()] = fields[2]
                    else -> error("Unknown index entry: $entry")
                }
            }
            require(sections.isNotEmpty() && sections.first().start == 0) { "The index must start with a section" }
            val sectionOfLine = IntArray(lineCount)
            val segmentOfLine = IntArray(lineCount)
            var section = 0
            var segment = 0
            for (line in 0 until lineCount) {
                if (section + 1 < sections.size && sections[section + 1].start == line) {
                    section++
                    segment = 0
                }
                if (line == sections[section].start) segment = 0
                if (!(continues[line] || notes[line]) || segment == 0) segment++
                sectionOfLine[line] = section
                segmentOfLine[line] = segment
            }
            return TextIndex(lineCount, sections, pages.sortedBy { it.start }, pereks, origins, sectionOfLine, segmentOfLine, notes)
        }
    }
}

/** "2a" → 2; "2" → 2. */
internal fun dafNumber(page: String): Int = page.takeWhile(Char::isDigit).toIntOrNull() ?: 0
