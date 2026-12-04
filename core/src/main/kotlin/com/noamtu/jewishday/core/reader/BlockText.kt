// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import org.brotli.dec.BrotliInputStream

// A book's lines are stored as brotli blocks (tools/learning-texts/blocks.py): "<book>.tb", each block of about 64 KB of
// lines, written with a byte per Hebrew character and then compressed on its own, and "<book>.blk", a line per block:
// "first-line line-count offset length". Only the blocks holding the lines asked for are read and decoded, so opening a
// daf decodes a block or two, not the tractate.

/** One block of a book: its lines' range, and where its compressed bytes are in the .tb file. */
internal data class TextBlock(val firstLine: Int, val lineCount: Int, val offset: Long, val length: Int)

/**
 * A book's lines, decoding each block the first time one of its lines is asked for and keeping the last few decoded.
 * [fetch] gives a block's compressed bytes.
 */
internal class BlockLines(private val blocks: List<TextBlock>, private val fetch: (TextBlock) -> ByteArray?) : AbstractList<String>() {
    override val size: Int = blocks.sumOf { it.lineCount }

    private val decoded = object : LinkedHashMap<Int, List<String>>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, List<String>>): Boolean = size > KeptBlocks
    }

    override fun get(index: Int): String {
        if (index !in 0 until size) throw IndexOutOfBoundsException("Line $index of $size")
        var low = 0
        var high = blocks.lastIndex
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (blocks[middle].firstLine <= index) low = middle else high = middle - 1
        }
        val block = blocks[low]
        return lines(low, block)[index - block.firstLine]
    }

    @Synchronized
    private fun lines(number: Int, block: TextBlock): List<String> = decoded.getOrPut(number) {
        val bytes = checkNotNull(fetch(block)) { "Block at ${block.offset} is missing" }
        val text = hebrewBytes(BrotliInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() })
        text.removeSuffix("\n").split('\n').also { check(it.size == block.lineCount) { "Block at ${block.offset} has ${it.size} lines" } }
    }

    private companion object {
        const val KeptBlocks = 4
    }
}

/**
 * A block's text from its bytes: below 0x80 a character of its own; 0x80-0xEF the Hebrew block, U+0590 + (byte - 0x80);
 * 0xFF a character in UTF-8 after it (tools/learning-texts/blocks.py, ENCODING).
 */
internal fun hebrewBytes(bytes: ByteArray): String {
    val out = StringBuilder(bytes.size)
    var i = 0
    while (i < bytes.size) {
        val byte = bytes[i].toInt() and 0xFF
        when {
            byte < 0x80 -> {
                out.append(byte.toChar())
                i++
            }
            byte < 0xF0 -> {
                out.append((0x0590 + byte - 0x80).toChar())
                i++
            }
            byte == 0xFF -> {
                val lead = bytes[i + 1].toInt() and 0xFF
                val size = when {
                    lead < 0x80 -> 1
                    lead < 0xE0 -> 2
                    lead < 0xF0 -> 3
                    else -> 4
                }
                out.append(String(bytes, i + 1, size, Charsets.UTF_8))
                i += 1 + size
            }
            else -> error("Byte $byte is not in the encoding")
        }
    }
    return out.toString()
}

/**
 * The lines of the book at [base] ("texts/bavli/Berakhot", "bavli-rashi/Berakhot"): from its brotli blocks
 * ("<base>.tb", "<base>.blk") where it has them, else from "<base>.txt". Null if the store has neither.
 */
public fun TextStore.lines(base: String): List<String>? {
    val table = read("$base.blk")
    if (table != null) {
        val blocks = table.lineSequence().filter(String::isNotBlank).map { row ->
            val (first, count, offset, length) = row.split('\t')
            TextBlock(first.toInt(), count.toInt(), offset.toLong(), length.toInt())
        }.toList()
        return BlockLines(blocks) { block -> bytes("$base.tb", block.offset, block.length) }
    }
    return read("$base.txt")?.removeSuffix("\n")?.split('\n')
}

/** A [TextStore] over a folder on disk: what tests read the app's assets with, and the downloaded commentaries. */
public class DirectoryTextStore(private val root: File) : TextStore {
    override fun read(path: String): String? = File(root, path).takeIf(File::isFile)?.readText()

    override fun bytes(path: String, offset: Long, length: Int): ByteArray? {
        val file = File(root, path).takeIf(File::isFile) ?: return null
        return RandomAccessFile(file, "r").use { access ->
            ByteArray(length).also { buffer ->
                access.seek(offset)
                access.readFully(buffer)
            }
        }
    }
}
