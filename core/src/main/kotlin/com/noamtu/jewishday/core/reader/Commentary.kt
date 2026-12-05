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
 * Where a commentary is: built into the app and shown ([Basic]); built in for the Bavli's page and shown in the reader
 * once switched on ([Margin]); in its corpus's simple pack, downloaded in one step ([Simple]); or in the extended one,
 * whose step gets the simple pack too, so everything ([Extended]). Each downloadable one can also be had on its own.
 */
public enum class PackTier(public val id: String) {
    Basic("basic"),
    Margin("margin"),
    Simple("simple"),
    Extended("extended"),
}

/**
 * One commentary (a "pack" of its comments), as the manifest lists it: built into the app ([builtIn]), or a file
 * of its own to download ([file], [bytes], [sha256]), alone or with the rest of its corpus's pack.
 */
@Immutable
public data class CommentaryPack(
    val id: String,
    val corpus: CommentaryCorpus,
    val nameEn: String,
    val nameHe: String,
    // As the English and the Hebrew page word it (see CommentaryLicence in the app, which picks by language).
    val licence: String,
    val licenceHe: String,
    val licenceUrl: String,
    val nonCommercial: Boolean,
    val tier: PackTier,
    val file: String,
    val bytes: Long,
    val sha256: String,
    val books: Int,
    // Who it is by and which edition, for the credits: as the English and the Hebrew page word it (see
    // CalendarText.CommentaryCredit, which picks by language).
    val credit: String,
    val creditHe: String,
    val kind: PackKind = PackKind.Commentary,
) {
    /** Whether it comes with the app rather than as a download. */
    val builtIn: Boolean get() = tier == PackTier.Basic || tier == PackTier.Margin
}

/** Every commentary, and where the downloadable ones are published. */
@Immutable
public data class CommentaryManifest(val baseUrl: String, val packs: List<CommentaryPack>) {
    public fun pack(id: String): CommentaryPack? = packs.firstOrNull { it.id == id }

    /** [corpus]'s commentaries in [tier]. */
    public fun tier(corpus: CommentaryCorpus, tier: PackTier): List<CommentaryPack> =
        packs.filter { it.corpus == corpus && it.tier == tier }

    /** The commentaries on [corpus]'s segments. */
    public fun packsFor(corpus: CommentaryCorpus): List<CommentaryPack> =
        packs.filter { it.corpus == corpus && it.kind == PackKind.Commentary }

    /** The introductions to [corpus]'s books. */
    public fun introductionsFor(corpus: CommentaryCorpus): List<CommentaryPack> =
        packs.filter { it.corpus == corpus && it.kind == PackKind.Introduction }

    public companion object {
        private const val Columns = 16

        /** Reads commentary-packs.tsv: a row for each commentary. */
        public fun parse(text: String): CommentaryManifest {
            var baseUrl = ""
            val packs = mutableListOf<CommentaryPack>()
            text.lineSequence().filter(String::isNotBlank).forEach { line ->
                val fields = line.split('\t')
                when {
                    line.startsWith("#base\t") -> baseUrl = fields[1]
                    line.startsWith("#") -> Unit
                    else -> {
                        require(fields.size == Columns) { "A manifest row has ${fields.size} fields: $line" }
                        packs += CommentaryPack(
                            id = fields[0],
                            corpus = requireNotNull(CommentaryCorpus.fromId(fields[1])) { "Unknown corpus ${fields[1]}" },
                            nameEn = fields[2],
                            nameHe = fields[3],
                            licence = fields[4],
                            licenceHe = fields[5],
                            licenceUrl = fields[6],
                            nonCommercial = fields[7] == "true",
                            tier = requireNotNull(PackTier.entries.firstOrNull { it.id == fields[8] }) { "Unknown tier ${fields[8]}" },
                            file = fields[9],
                            bytes = fields[10].toLong(),
                            sha256 = fields[11],
                            books = fields[12].toInt(),
                            credit = fields[13],
                            creditHe = fields[14],
                            kind = requireNotNull(PackKind.entries.firstOrNull { it.id == fields[15] }) { "Unknown kind ${fields[15]}" },
                        )
                    }
                }
            }
            return CommentaryManifest(baseUrl, packs)
        }
    }
}

/** One short line about a commentary's book, shown above its comments: the name printed over it is not sure. */
@Immutable
public data class CommentaryNote(val english: String, val hebrew: String)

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
        val lines = store.lines("$packId/$book") ?: return null
        val index = store.read("$packId/$book.idx") ?: return null
        return CommentaryBook(lines, CommentaryIndex.parse(index)).also { cache[packId to book] = it }
    }

    /** [packId]'s comments on [ref]'s segment. */
    public fun comments(packId: String, ref: CommentaryRef): List<String> = book(packId, ref.book)?.comments(ref.address).orEmpty()

    /**
     * [packId]'s comments filed under the amud or chapter [ref]'s segment is in ([CommentaryRef.section]), not under
     * one of its lines: a work whose comments could not each be placed on a line, but whose amud or chapter is sure.
     */
    public fun sectionComments(packId: String, ref: CommentaryRef): List<String> =
        ref.section?.let { book(packId, ref.book)?.comments(it) }.orEmpty()

    /**
     * [packId]'s note on [ref]'s book from its "notes.tsv" (book, from address or blank for all of it, English,
     * Hebrew), where [ref] is at or after that address; or null.
     */
    @Synchronized
    public fun note(packId: String, ref: CommentaryRef): CommentaryNote? {
        val rows = notes.getOrPut(packId) {
            store.read("$packId/notes.tsv")?.lineSequence()?.filter(String::isNotBlank)?.map { it.split('\t') }?.toList().orEmpty()
        }
        val row = rows.firstOrNull { it[0] == ref.book && (it[1].isEmpty() || !before(ref.address, it[1])) } ?: return null
        return CommentaryNote(row[2], row[3])
    }

    private val notes = mutableMapOf<String, List<List<String>>>()

    /** Whether the Bavli address [address] ("99a:3") comes before the amud [from] ("99b"). */
    private fun before(address: String, from: String): Boolean {
        fun key(amud: String): Int = amud.dropLast(1).toInt() * 2 + if (amud.endsWith('b')) 1 else 0
        val amud = address.substringBefore(':')
        return runCatching { key(amud) < key(from) }.getOrDefault(false)
    }

    /** Forgets what it read of [packId] (it was removed or replaced). */
    @Synchronized
    public fun forget(packId: String) {
        cache.keys.removeAll { it.first == packId }
        notes.remove(packId)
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
