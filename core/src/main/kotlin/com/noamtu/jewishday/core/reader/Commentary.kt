// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import androidx.compose.runtime.Immutable

// Commentary, downloaded one pack per commentary per corpus (tools/learning-texts/commentary.py). A pack holds, per
// base book, <book>.txt (a comment a line) and <book>.idx ("address first count": the base segment and its comments'
// lines). Comments are found by the base segment's address, the same one the reader gives each segment.

/** The bodies of text commentary is written on, each with its own address scheme. */
public enum class CommentaryCorpus(public val id: String) {
    Bavli("bavli"),
    Yerushalmi("yerushalmi"),
    Mishnah("mishnah"),
    Rambam("rambam"),
    Tanakh("tanakh"),
    ;

    public companion object {
        public fun fromId(id: String): CommentaryCorpus? = entries.firstOrNull { it.id == id }
    }
}

/** Where a base segment's commentary is filed: the corpus, the book (as its files are named), the address. */
@Immutable
public data class CommentaryRef(val corpus: CommentaryCorpus, val book: String, val address: String) {
    /**
     * The address a pack files comments on the whole of a segment's amud or chapter under, when it cannot say which of
     * its lines they are on: the amud of a Bavli segment ("2a" of "2a:5"), the chapter of a mishnah, a verse or a
     * halacha of the Mishneh Torah ("3" of "3:20"). Null for the Yerushalmi (numbered within each halacha) and a book
     * without chapters.
     */
    val section: String? get() = if (corpus != CommentaryCorpus.Yerushalmi && address.count { it == ':' } == 1) address.substringBefore(':') else null

    public companion object {
        /** The address a book's introduction is filed under, in a pack of introductions. */
        public const val IntroductionAddress: String = "intro"

        /** Where [book]'s introduction is filed. */
        public fun introduction(corpus: CommentaryCorpus, book: String): CommentaryRef = CommentaryRef(corpus, book, IntroductionAddress)
    }
}

/** What a pack holds: comments on the text's segments, or an introduction to each book, shown where it begins. */
public enum class PackKind(public val id: String) {
    Commentary("commentary"),
    Introduction("introduction"),
}

/**
 * One commentary (a "pack" of its comments), as the manifest lists it: built into the app, or in its corpus's one
 * download ([location] is [BuiltIn] or that download's id).
 */
@Immutable
public data class CommentaryPack(
    val id: String,
    val corpus: CommentaryCorpus,
    val nameEn: String,
    val nameHe: String,
    val licence: String,
    val licenceUrl: String,
    val nonCommercial: Boolean,
    val location: String,
    val books: Int,
    // Who it is by and which edition, for the credits: as the English and the Hebrew page word it (see
    // CalendarText.CommentaryCredit, which picks by language).
    val credit: String,
    val creditHe: String,
    val kind: PackKind = PackKind.Commentary,
) {
    /** Whether it comes with the app rather than in a download. */
    val builtIn: Boolean get() = location == BuiltIn

    public companion object {
        public const val BuiltIn: String = "builtin"
    }
}

/** A corpus's one download: every commentary on it that is not built in, a folder for each. */
@Immutable
public data class CommentaryBundle(
    val id: String,
    val corpus: CommentaryCorpus,
    val file: String,
    val bytes: Long,
    val unpackedBytes: Long,
    val sha256: String,
    val works: Int,
)

/** Every commentary, the downloads that hold those not built in, and where they are published. */
@Immutable
public data class CommentaryManifest(val baseUrl: String, val bundles: List<CommentaryBundle>, val packs: List<CommentaryPack>) {
    public fun pack(id: String): CommentaryPack? = packs.firstOrNull { it.id == id }

    public fun bundle(id: String): CommentaryBundle? = bundles.firstOrNull { it.id == id }

    /** [corpus]'s download, if any of its commentaries are not built in. */
    public fun bundleFor(corpus: CommentaryCorpus): CommentaryBundle? = bundles.firstOrNull { it.corpus == corpus }

    /** The commentaries a download holds. */
    public fun packsIn(bundle: CommentaryBundle): List<CommentaryPack> = packs.filter { it.location == bundle.id }

    /** The commentaries on [corpus]'s segments. */
    public fun packsFor(corpus: CommentaryCorpus): List<CommentaryPack> =
        packs.filter { it.corpus == corpus && it.kind == PackKind.Commentary }

    /** The introductions to [corpus]'s books. */
    public fun introductionsFor(corpus: CommentaryCorpus): List<CommentaryPack> =
        packs.filter { it.corpus == corpus && it.kind == PackKind.Introduction }

    public companion object {
        private const val BundleColumns = 8
        private const val PackColumns = 13

        /** Reads commentary-packs.tsv: a "P" row for each download, a "W" row for each commentary. */
        public fun parse(text: String): CommentaryManifest {
            var baseUrl = ""
            val bundles = mutableListOf<CommentaryBundle>()
            val packs = mutableListOf<CommentaryPack>()
            text.lineSequence().filter(String::isNotBlank).forEach { line ->
                val fields = line.split('\t')
                when {
                    line.startsWith("#base\t") -> baseUrl = fields[1]
                    line.startsWith("#") -> Unit
                    fields[0] == "P" -> {
                        require(fields.size == BundleColumns) { "A download row has ${fields.size} fields: $line" }
                        bundles += CommentaryBundle(
                            id = fields[1],
                            corpus = corpus(fields[2]),
                            file = fields[3],
                            bytes = fields[4].toLong(),
                            unpackedBytes = fields[5].toLong(),
                            sha256 = fields[6],
                            works = fields[7].toInt(),
                        )
                    }
                    fields[0] == "W" -> {
                        require(fields.size == PackColumns) { "A commentary row has ${fields.size} fields: $line" }
                        packs += CommentaryPack(
                            id = fields[1],
                            corpus = corpus(fields[2]),
                            nameEn = fields[3],
                            nameHe = fields[4],
                            licence = fields[5],
                            licenceUrl = fields[6],
                            nonCommercial = fields[7] == "true",
                            location = fields[8],
                            books = fields[9].toInt(),
                            credit = fields[10],
                            creditHe = fields[11],
                            kind = requireNotNull(PackKind.entries.firstOrNull { it.id == fields[12] }) { "Unknown kind ${fields[12]}" },
                        )
                    }
                    else -> error("Not a manifest row: $line")
                }
            }
            return CommentaryManifest(baseUrl, bundles, packs)
        }

        private fun corpus(id: String) = requireNotNull(CommentaryCorpus.fromId(id)) { "Unknown corpus $id" }
    }
}

/** One book's comment index: for each base address, its comments' first line and how many there are. */
public class CommentaryIndex private constructor(private val entries: Map<String, IntRange>) {
    /** The lines of [address]'s comments, or null if it has none. */
    public fun lines(address: String): IntRange? = entries[address]

    /** Every address with comments. */
    public val addresses: Set<String> get() = entries.keys

    public companion object {
        public fun parse(index: String): CommentaryIndex = CommentaryIndex(
            index.lineSequence().filter(String::isNotBlank).associate { line ->
                val (address, first, count) = line.split('\t')
                address to (first.toInt() until first.toInt() + count.toInt())
            },
        )
    }
}

/** A pack's book, read and indexed. */
public class CommentaryBook(public val lines: List<String>, public val index: CommentaryIndex) {
    public fun comments(address: String): List<String> = index.lines(address)?.map { lines[it] }.orEmpty()
}

/**
 * Reads commentaries through a [TextStore] that finds "<pack>/<book>.txt" wherever that pack is (built in, or in an
 * installed download), keeping the last few books it read.
 */
public class CommentaryLibrary(private val store: TextStore) {
    private val cache = object : LinkedHashMap<Pair<String, String>, CommentaryBook>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, CommentaryBook>): Boolean = size > 6
    }

    /** [book] of the pack [packId], or null if the pack does not cover it (or is not installed). */
    @Synchronized
    public fun book(packId: String, book: String): CommentaryBook? {
        cache[packId to book]?.let { return it }
        val text = store.read("$packId/$book.txt") ?: return null
        val index = store.read("$packId/$book.idx") ?: return null
        return CommentaryBook(text.removeSuffix("\n").split('\n'), CommentaryIndex.parse(index)).also { cache[packId to book] = it }
    }

    /** [packId]'s comments on [ref]'s segment. */
    public fun comments(packId: String, ref: CommentaryRef): List<String> = book(packId, ref.book)?.comments(ref.address).orEmpty()

    /**
     * [packId]'s comments filed under the amud or chapter [ref]'s segment is in ([CommentaryRef.section]), not under
     * one of its lines: a work whose comments could not each be placed on a line, but whose amud or chapter is sure.
     */
    public fun sectionComments(packId: String, ref: CommentaryRef): List<String> =
        ref.section?.let { book(packId, ref.book)?.comments(it) }.orEmpty()

    /** Forgets what it read of [packId] (it was removed or replaced). */
    @Synchronized
    public fun forget(packId: String) {
        cache.keys.removeAll { it.first == packId }
    }
}

/** The corpus whose commentary a bundled book takes, if any. */
internal fun TextCollection.commentaryCorpus(): CommentaryCorpus? = when (this) {
    TextCollection.Bavli -> CommentaryCorpus.Bavli
    TextCollection.Yerushalmi -> CommentaryCorpus.Yerushalmi
    TextCollection.Mishnah -> CommentaryCorpus.Mishnah
    TextCollection.Rambam -> CommentaryCorpus.Rambam
    TextCollection.Tanakh -> CommentaryCorpus.Tanakh
    TextCollection.Kitzur, TextCollection.ShemiratHaLashon -> null
}
