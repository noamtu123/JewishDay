// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import androidx.compose.runtime.Immutable

// Nikud and teamim, which the books keep and the reader can hide. Punctuation that only looks like a
// point stays: maqaf (־), paseq (׀), sof pasuq (׃) and the inverted nun (׆).

private const val MAQAF = '־'
private const val PASEQ = '׀'
private const val SOF_PASUQ = '׃'
private const val NUN_HAFUKHA = '׆'
private const val GRAPHEME_JOINER = '͏'

/** A vowel point, dagesh, shin/sin dot or cantillation mark. */
internal fun Char.isHebrewPoint(): Boolean =
    this in '֑'..'ׇ' && this != MAQAF && this != PASEQ && this != SOF_PASUQ && this != NUN_HAFUKHA

internal fun String.hasHebrewPoints(): Boolean = any { it.isHebrewPoint() }

/** The text with its nikud and teamim taken out. */
public fun String.withoutHebrewPoints(): String = filterNot { it.isHebrewPoint() || it == GRAPHEME_JOINER }

/** A segment ready to draw: its [text], and the [bold] stretches of it. */
@Immutable
public data class StyledSegment(val text: String, val bold: List<IntRange>)

private const val BOLD_START = "<b>"
private const val BOLD_END = "</b>"

/** A segment's line as the reader shows it: <b>…</b> turned into [StyledSegment.bold], points hidden unless [points]. */
public fun styledSegment(line: String, points: Boolean): StyledSegment {
    val text = StringBuilder()
    val bold = mutableListOf<IntRange>()
    var index = 0
    var boldFrom = -1
    while (index < line.length) {
        when {
            line.startsWith(BOLD_START, index) -> {
                boldFrom = text.length
                index += BOLD_START.length
            }
            line.startsWith(BOLD_END, index) -> {
                if (boldFrom in 0 until text.length) bold += boldFrom until text.length
                boldFrom = -1
                index += BOLD_END.length
            }
            else -> {
                val char = line[index]
                if (points || !(char.isHebrewPoint() || char == GRAPHEME_JOINER)) text.append(char)
                index++
            }
        }
    }
    if (boldFrom in 0 until text.length) bold += boldFrom until text.length
    return StyledSegment(text.toString(), bold)
}
