package com.noamtu.jewishday.core.dafpage

import androidx.compose.runtime.Immutable

/**
 * Words of the page chosen to copy: from [anchor] to [focus] (word numbers, [PlacedRun.word]), either way round, and of
 * one work only (the Gemara, Rashi, Tosafot, a margin work): a long press chooses a word, a handle moves one end.
 */
@Immutable
public data class PageSelection(val anchor: Int, val focus: Int) {
    val first: Int get() = minOf(anchor, focus)
    val last: Int get() = maxOf(anchor, focus)
}

/** A word's box on the page, in page units: from the top of its letters to below them. */
@Immutable
public data class WordBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** The word whose letters are at ([x], [y]), as [DafPage.blockAt] finds a block: the nearest word there, within a little. */
public fun DafPage.wordAt(x: Float, y: Float): Int? {
    val hit = runs.filter { it.word >= 0 }.minByOrNull { distance(it, x, y) } ?: return null
    val size = spec.size(hit.style)
    val near = x in hit.x - size..hit.x + hit.width + size && y in hit.baseline - size * 1.6f..hit.baseline + size
    return if (near) hit.word else null
}

/** The word a long press at ([x], [y]) chooses, alone. */
public fun DafPage.selectWord(x: Float, y: Float): PageSelection? = wordAt(x, y)?.let { PageSelection(it, it) }

/**
 * [selection] with its [moving] end ([PageSelection.anchor] or [PageSelection.focus]) dragged to ([x], [y]): to the
 * nearest word there of the same work, wherever on the page the finger is.
 */
public fun DafPage.drag(selection: PageSelection, moving: Int, x: Float, y: Float): PageSelection {
    val fixed = if (moving == selection.anchor) selection.focus else selection.anchor
    val work = workOf(fixed)
    val to = runs.filter { it.word >= 0 && workOf(it.word) == work }.minByOrNull { distance(it, x, y) }?.word ?: return selection
    return PageSelection(fixed, to)
}

/**
 * The text of [selection] as written: each word's own letters (not the page's printable forms, nor its spacing or wide
 * letters), in reading order, a space between words and a new line between a commentary's entries.
 */
public fun DafPage.selectedText(selection: PageSelection): String {
    val chosen = selectedWords(selection)
    return buildString {
        chosen.forEachIndexed { i, word ->
            if (i > 0) append(if (blockOf(word) != blockOf(chosen[i - 1]) && blocks[blockOf(word)].kind != BlockKind.Gemara) '\n' else ' ')
            append(words[word])
        }
    }.trim()
}

/** The boxes of [selection]'s words on the page, to mark it: one to a run drawn. */
public fun DafPage.selectionBoxes(selection: PageSelection): List<WordBox> {
    val chosen = selectedWords(selection).toSet()
    return runs.filter { it.word in chosen }.map { box(it) }
}

/** The box of [word]: its runs' together. */
public fun DafPage.wordBox(word: Int): WordBox? {
    val boxes = runs.filter { it.word == word }.map { box(it) }
    if (boxes.isEmpty()) return null
    return WordBox(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
}

// The words of [selection], of its work only, in reading order.
private fun DafPage.selectedWords(selection: PageSelection): List<Int> {
    val work = workOf(selection.anchor)
    return (selection.first..selection.last).filter { it in words.indices && workOf(it) == work }
}

private fun DafPage.blockOf(word: Int): Int = wordBlocks[word]

// The work a word is of: the Gemara column as one, any other by its kind and its source (Rashi, Tosafot, each margin
// work, Torah Or's references).
private fun DafPage.workOf(word: Int): Pair<BlockKind, String> {
    val block = blocks[blockOf(word)]
    return if (block.kind == BlockKind.Gemara) BlockKind.Gemara to "" else block.kind to block.source
}

private fun DafPage.box(run: PlacedRun): WordBox {
    val size = spec.size(run.style)
    return WordBox(run.x, run.baseline - size * 0.95f, run.x + run.width, run.baseline + size * 0.3f)
}

// How far ([x], [y]) is from [run]'s letters, the height counting double: the nearest is the one tapped.
internal fun DafPage.distance(run: PlacedRun, x: Float, y: Float): Float {
    val size = spec.size(run.style)
    val dy = when {
        y < run.baseline - size -> run.baseline - size - y
        y > run.baseline + size * 0.35f -> y - run.baseline - size * 0.35f
        else -> 0f
    }
    val dx = when {
        x < run.x -> run.x - x
        x > run.x + run.width -> x - run.x - run.width
        else -> 0f
    }
    return dx + dy * 2
}
