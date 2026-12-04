// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.dafpage

import androidx.compose.runtime.Immutable
import com.noamtu.jewishday.core.i18n.gematriaLetters
import com.noamtu.jewishday.core.reader.CommentaryLibrary
import com.noamtu.jewishday.core.reader.LoadedBook
import com.noamtu.jewishday.core.reader.SegmentRef
import com.noamtu.jewishday.core.reader.TextBook
import com.noamtu.jewishday.core.reader.TextCollection
import com.noamtu.jewishday.core.reader.TextIndex
import com.noamtu.jewishday.core.reader.TextLibrary
import com.noamtu.jewishday.core.reader.TextSpan
import com.noamtu.jewishday.core.reader.TextStore
import com.noamtu.jewishday.core.reader.styledSegment

// What one amud's page shows, gathered from the bundled Gemara, the commentary packs on the phone and the margins
// built from Sefaria's links (tools/learning-texts/tzurat_hadaf.py). DafPageLayout.kt sets it on the page.

/** How a stretch of the page's text is set. */
public enum class RunStyle {
    /** The Gemara, in square letters. */
    Gemara,

    /** מתני׳ and גמ׳, a perek's last words ("הדרן עלך"), and the first word of a perek that opens mid-page. */
    GemaraBold,

    /** The large first word of a perek, in its frame. */
    Opening,

    /** The tractate's own first word, larger still, in the tall frame centred over the Gemara of its first amud. */
    TractateOpening,

    /** Rashi, Tosafot and the margins' commentaries, in Rashi script. */
    Comment,

    /** A comment's dibbur hamatchil, in square letters as the Vilna page sets it. */
    CommentHead,

    /** A commentary's first word on the amud, large and bold, two lines high (Tosafot's always, Rashi's at a perek). */
    CommentLead,

    /** The margin apparatus, in Rashi script. */
    Margin,

    /** A margin entry's letter, and the names in a margin entry that a Vilna page sets in square letters. */
    MarginBold,

    /** A margin work's title. */
    MarginTitle,

    /** The small letter in the Gemara that sends to an Ein Mishpat or Masoret HaShas entry. */
    Marker,

    /** The running head: the perek and the tractate. */
    Header,

    /** The running head's page number. */
    Folio,
}

/** A stretch of text in one style. */
@Immutable
public data class Run(val text: String, val style: RunStyle)

/** What a block of the page is, for the sheet that shows it whole and for its credit. */
public enum class BlockKind { Gemara, Inner, Outer, EinMishpat, MasoretHaShas, TorahOr, MarginCommentary }

/**
 * A block of text that is one thing to its reader: a Gemara segment, a comment, a margin entry. [runs] is what the page
 * draws; [plain] the block's text as one string, for the sheet that shows it (and lets it be copied). [source] names
 * its work ("רש״י"), [address] where it is ("2a:5"), when it has one.
 */
@Immutable
public data class PageBlock(
    val kind: BlockKind,
    val runs: List<Run>,
    val source: String,
    val address: String? = null,
    // This block opens a perek: its first word is set large ([RunStyle.Opening] at the top of the Gemara column, bold
    // further down), after a "הדרן עלך" line.
    val opensPerek: Boolean = false,
    // A line of its own, centred: "הדרן עלך …".
    val standalone: Boolean = false,
) {
    val plain: String get() = runs.joinToString("") { it.text }.trim()
}

/**
 * One work in a margin: its title and its entries, each starting a line of its own. [fixedSide] keeps it to one margin;
 * a [foot] work comes after the others, and goes across the foot of the page when the margins are full, as a Vilna page
 * sets Gilyon HaShas.
 */
@Immutable
public data class MarginWork(val title: String, val blocks: List<PageBlock>, val fixedSide: MarginSide? = null, val foot: Boolean = false)

/** Which margin: the inner one (by the binding, beside Rashi) or the outer one (beside Tosafot). */
public enum class MarginSide { Inner, Outer }

/** Everything one amud's page shows. */
@Immutable
public data class DafPageContent(
    val page: ShasPage,
    // The running head: "מאימתי פרק ראשון ברכות".
    val header: String,
    // "ב." or "ב:", the folio in the outer corner.
    val folio: String,
    val gemara: List<PageBlock>,
    val inner: List<PageBlock>,
    val innerTitle: String?,
    val outer: List<PageBlock>,
    val outerTitle: String?,
    val margins: List<MarginWork>,
) {
    /** Amud aleph has the binding on its right: Rashi and the inner margin are on the right there, on the left of amud bet. */
    val innerOnRight: Boolean get() = page.amud.side == AmudSide.A
}

/**
 * A commentary pack the page can show, by the pack's id: in its column or in a margin ([side], when it has a fixed one;
 * [foot], the margins' last, across the foot of the page when they are full).
 */
@Immutable
public data class PagePack(val id: String, val title: String, val side: MarginSide? = null, val foot: Boolean = false)

/** The id of [book]'s download of the Gemara in the Vilna wording ("Bava Metzia" → "vilna-bava-metzia"). */
public fun vilnaWordingPack(book: String): String = "vilna-" + book.lowercase().replace(' ', '-').replace("'", "")

/** The packs the page shows in the inner column, the first with comments on the amud winning. */
public val InnerPacks: List<PagePack> = listOf(
    PagePack("bavli-rashi", "רש״י"),
    PagePack("bavli-rashbam", "רשב״ם"),
    PagePack("bavli-riban", "ריב״ן"),
    PagePack("bavli-mefaresh-tamid", "המפרש"),
)

/** The pack the page shows in the outer column. */
public val OuterPacks: List<PagePack> = listOf(PagePack("bavli-tosafot", "תוספות"))

/** The commentaries the page sets in its margins, as the Vilna page does, wherever a pack has them. */
public val MarginPacks: List<PagePack> = listOf(
    PagePack("bavli-rabbeinu-chananel", "רבינו חננאל"),
    PagePack("bavli-rav-nissim-gaon", "רב נסים גאון"),
    PagePack("bavli-rabbeinu-gershom", "רבינו גרשום"),
    PagePack("bavli-tosafot-yeshanim", "תוספות ישנים"),
    // The margins' last work: beside the body where a margin has room, else across the foot, as the Vilna page sets it.
    PagePack("bavli-gilyon-hashas", "גליון הש״ס", foot = true),
)


/**
 * Gathers an amud's page: the Gemara from [texts], the commentaries from the packs [commentary] reads (those not on the
 * phone are simply missing), the margins' references from [store] ("tzurat-hadaf/<book>.tsv").
 */
public class DafPageSource(
    private val texts: TextLibrary,
    private val commentary: CommentaryLibrary,
    private val store: TextStore,
    // The Gemara in the Vilna print's own wording, a download per tractate ([vilnaWordingPack]); where a tractate has
    // none, the page sets the reader's text.
    private val wording: CommentaryLibrary? = null,
) {
    private val margins = object : LinkedHashMap<String, Map<String, List<Pair<Char, String>>>>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, List<Pair<Char, String>>>>): Boolean =
            size > 2
    }

    /**
     * The amud's segments in the Vilna wording, by address, when the download for [bookName] is on the phone and has
     * exactly the amud's segments, as it has wherever both follow Sefaria's numbering: else null.
     */
    private fun vilnaWording(bookName: String, assetName: String, index: TextIndex, lines: IntRange): Map<String, String>? {
        val pack = wording?.book(vilnaWordingPack(bookName), assetName) ?: return null
        val addresses = lines.map(index::address).distinct()
        val amud = addresses.firstOrNull()?.substringBefore(':') ?: return null
        val theirs = pack.index.addresses.filter { it.substringBefore(':') == amud }.toSet()
        if (theirs != addresses.toSet()) return null
        return addresses.associateWith { address -> pack.comments(address).singleOrNull() ?: return null }
    }

    /** The page of [page], or null when its Gemara is not bundled (Kinnim, Middot) or the amud is missing. */
    public fun content(page: ShasPage): DafPageContent? {
        val bookName = page.tractate.book ?: return null
        val book = TextBook(TextCollection.Bavli, bookName)
        val loaded = texts.book(book) ?: return null
        val index = loaded.index
        val lines = index.lines(TextSpan.Segments(SegmentRef(page.amud.key), SegmentRef(page.amud.key))) ?: return null
        val references = marginReferences(book.assetName)
        val vilna = vilnaWording(bookName, book.assetName, index, lines)

        // The perek of the amud's first line, and its number (its place among the book's perakim).
        var perekNumber = 0
        var perekName: String? = null
        for (line in 0..lines.first) {
            index.perekStartingAt(line)?.let {
                perekNumber++
                perekName = it
            }
        }
        val gemara = mutableListOf<PageBlock>()
        val segments = mutableListOf<String>()
        var opens = index.perekStartingAt(lines.first) != null
        var einMishpat = 0
        var masoret = 0
        for (line in lines) {
            val address = index.address(line)
            val text = vilna?.get(address) ?: loaded.lines[line]
            if (text.isBlank()) continue
            if (HadranPattern.containsMatchIn(text)) {
                gemara += PageBlock(BlockKind.Gemara, listOf(Run(text.cleanGemara(), RunStyle.GemaraBold)), Gemara, address, standalone = true)
                opens = true
                continue
            }
            val runs = mutableListOf<Run>()
            // The letters sending to this segment's Ein Mishpat and Masoret HaShas entries, before its first word.
            references[address]?.forEach { (kind, _) ->
                when (kind) {
                    'E' -> runs += Run(gematriaLetters(++einMishpat) + " ", RunStyle.Marker)
                    'M' -> runs += Run("(" + gematriaLetters(++masoret) + ") ", RunStyle.Marker)
                }
            }
            runs += gemaraRuns(if (vilna != null) text else printedMarks(text, passageEnds = endsPassage(loaded, index, line)))
            gemara += PageBlock(BlockKind.Gemara, runs, Gemara, address, opensPerek = opens)
            opens = false
            if (address !in segments) segments += address
        }

        val amudKey = page.amud.key
        fun comments(packs: List<PagePack>, kind: BlockKind): Pair<PagePack, List<PageBlock>>? = packs.firstNotNullOfOrNull { pack ->
            val loadedPack = commentary.book(pack.id, book.assetName) ?: return@firstNotNullOfOrNull null
            val blocks = (segments + amudKey).flatMap { address ->
                loadedPack.comments(address).map { PageBlock(kind, commentRuns(it), pack.title, address) }
            }
            blocks.takeIf { it.isNotEmpty() }?.let { pack to it }
        }
        val inner = comments(InnerPacks, BlockKind.Inner)
        val outer = comments(OuterPacks, BlockKind.Outer)

        val marginWorks = mutableListOf<MarginWork>()
        fun referenceWork(kind: Char, title: String, blockKind: BlockKind, side: MarginSide, label: (Int) -> String?) {
            var count = 0
            val blocks = (segments + amudKey).flatMap { address ->
                references[address].orEmpty().filter { it.first == kind }.map { (_, text) ->
                    val letter = label(++count)
                    PageBlock(blockKind, listOfNotNull(letter?.let { Run("$it ", RunStyle.MarginBold) }, Run(text, RunStyle.Margin)), title, address)
                }
            }
            if (blocks.isNotEmpty()) marginWorks += MarginWork(title, blocks, side)
        }
        referenceWork('E', "עין משפט נר מצוה", BlockKind.EinMishpat, MarginSide.Outer) { gematriaLetters(it) }
        referenceWork('M', "מסורת הש״ס", BlockKind.MasoretHaShas, MarginSide.Inner) { "(" + gematriaLetters(it) + ")" }
        referenceWork('T', "תורה אור", BlockKind.TorahOr, MarginSide.Inner) { null }
        MarginPacks.forEach { pack ->
            val loadedPack = commentary.book(pack.id, book.assetName) ?: return@forEach
            val blocks = (segments + amudKey).flatMap { address ->
                loadedPack.comments(address).map { PageBlock(BlockKind.MarginCommentary, commentRuns(it, margin = true), pack.title, address) }
            }
            if (blocks.isEmpty()) return@forEach
            val same = marginWorks.indexOfFirst { it.title == pack.title }
            if (same >= 0) marginWorks[same] = marginWorks[same].copy(blocks = marginWorks[same].blocks + blocks) else marginWorks += MarginWork(pack.title, blocks, pack.side, pack.foot)
        }

        val tractate = page.tractate.hebrew
        val header = listOfNotNull(perekName, perekNumber.takeIf { it > 0 }?.let { "פרק ${perekOrdinal(it)}" }, tractate).joinToString(" ")
        val folio = gematriaLetters(page.amud.daf) + if (page.amud.side == AmudSide.A) "." else ":"
        return DafPageContent(
            page = page,
            header = header,
            folio = folio,
            gemara = gemara,
            inner = inner?.second.orEmpty(),
            innerTitle = inner?.first?.title,
            outer = outer?.second.orEmpty(),
            outerTitle = outer?.first?.title,
            margins = marginWorks,
        )
    }

    // A tractate's references, by the address they are filed under: (kind, text), in the file's order.
    @Synchronized
    private fun marginReferences(asset: String): Map<String, List<Pair<Char, String>>> = margins.getOrPut(asset) {
        val text = store.read("tzurat-hadaf/$asset.tsv") ?: return@getOrPut emptyMap()
        val references = linkedMapOf<String, MutableList<Pair<Char, String>>>()
        text.lineSequence().filter(String::isNotBlank).forEach { line ->
            val fields = line.split('\t')
            if (fields.size == 3 && fields[1].length == 1) references.getOrPut(fields[0]) { mutableListOf() } += fields[1][0] to fields[2]
        }
        references
    }

    /** Whether the passage ends with [line]: the next one opens a perek, a mishnah or its Gemara, or ends the perek. */
    private fun endsPassage(book: LoadedBook, index: TextIndex, line: Int): Boolean {
        val next = book.lines.getOrNull(line + 1) ?: return true
        return index.perekStartingAt(line + 1) != null || PassageStart.containsMatchIn(next) || HadranPattern.containsMatchIn(next)
    }

    private companion object {
        const val Gemara = "גמרא"
        val HadranPattern = Regex("^(<b>)?הדרן עלך")
    }
}

// The bundled Gemara is the William Davidson edition, pointed and punctuated in a modern way; a Vilna page has neither.
// Its points go, and the punctuation a Vilna page does not use: question and exclamation marks, commas, semicolons,
// dashes, and the quotation marks around a verse (״ between letters, as in רש״י, stays).
private val ModernPunctuation = Regex("""[?!,;—–]|(?<![\p{L}])״|״(?![\p{L}])|[“”"]""")
private val Spaces = Regex("""\s+""")

private fun String.cleanGemara(): String = styledSegment(this, points = false).text.cleanText()

private fun String.cleanText(): String = replace(ModernPunctuation, "").replace(Spaces, " ").trim()

/**
 * The reader's text with a printed page's marks: its translation's periods and colons go (a printed Gemara has neither
 * after "אמר רבא" or between sentences), and a colon ends the segment where a passage does ([passageEnds]).
 */
private fun printedMarks(line: String, passageEnds: Boolean): String {
    val bare = line.replace(SentenceMarks, "").trimEnd()
    return if (passageEnds) "$bare:" else bare
}

// A period or colon of the translation's (not the ׳ of an abbreviation), and an ellipsis.
private val SentenceMarks = Regex("""\s*(?:[.:]|…)(?=\s|$|<)""")

// A segment that opens with its label: a mishnah (מתני׳) or the Gemara on it (גמ׳).
private val PassageStart = Regex("""^(?:<b>)?\s*(?:מתני|גמ)['׳]""")

private fun gemaraRuns(line: String): List<Run> {
    val styled = styledSegment(line, points = false)
    val runs = mutableListOf<Run>()
    var at = 0
    for (range in styled.bold) {
        if (range.first > at) runs += Run(styled.text.substring(at, range.first).replace(ModernPunctuation, ""), RunStyle.Gemara)
        runs += Run(styled.text.substring(range).replace(ModernPunctuation, ""), RunStyle.GemaraBold)
        at = range.last + 1
    }
    if (at < styled.text.length) runs += Run(styled.text.substring(at).replace(ModernPunctuation, ""), RunStyle.Gemara)
    // The bundled text marks a mishnah or its Gemara twice (מתני׳ מתני׳, גמ׳ גמ׳: Wikisource's label, then its own):
    // one is enough. The second gives way to a space, so the words either side stay apart.
    val labels = runs.filter { it.text.isNotBlank() }
    if (labels.size >= 2 && labels[0].text.trim() == labels[1].text.trim() && labels[0].style == RunStyle.GemaraBold) {
        runs[runs.indexOf(labels[1])] = Run(" ", RunStyle.Gemara)
    }
    // Each segment runs on from the last, a space between them.
    return runs.map { it.copy(text = it.text.replace(Spaces, " ")) }.filter { it.text.isNotEmpty() } + Run(" ", RunStyle.Gemara)
}

// A pack's comment is "<b>dibbur hamatchil</b> – the comment": on the page, the dibbur hamatchil in square letters, then
// a full stop, as the Vilna page sets it.
private val HeadSeparator = Regex("""^\s*[–—-]\s*""")
private val HeadEnds = setOf('.', ':', '\'', '׳', ',')

private fun commentRuns(comment: String, margin: Boolean = false): List<Run> {
    val styled = styledSegment(comment, points = false)
    val body = if (margin) RunStyle.Margin else RunStyle.Comment
    val head = if (margin) RunStyle.MarginBold else RunStyle.CommentHead
    val runs = mutableListOf<Run>()
    var at = 0
    for (range in styled.bold) {
        if (range.first > at) runs += Run(styled.text.substring(at, range.first), body)
        val headText = styled.text.substring(range).trim()
        runs += Run(headText, head)
        at = range.last + 1
        // The dash after a headword gives way to the Vilna page's full stop.
        val rest = styled.text.substring(at)
        val dash = HeadSeparator.find(rest)
        if (dash != null) {
            at += dash.value.length
            runs += Run(if (headText.lastOrNull() in HeadEnds) " " else ". ", body)
        }
    }
    if (at < styled.text.length) runs += Run(styled.text.substring(at), body)
    return runs.map { it.copy(text = it.text.replace(Spaces, " ")) }.filter { it.text.isNotEmpty() } + Run(" ", body)
}

private val PerekOrdinals = listOf(
    "ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שביעי", "שמיני", "תשיעי", "עשירי",
)

// "פרק ראשון" … "פרק עשירי", then as a Vilna page counts on: "אחד עשר", "שנים עשר" … "עשרים וארבעה".
private fun perekOrdinal(number: Int): String = when {
    number <= PerekOrdinals.size -> PerekOrdinals[number - 1]
    else -> {
        val units = listOf("", "אחד", "שנים", "שלשה", "ארבעה", "חמשה", "ששה", "שבעה", "שמונה", "תשעה")
        when (number) {
            in 11..19 -> "${units[number - 10]} עשר"
            20 -> "עשרים"
            else -> "עשרים ו${units[number - 20]}"
        }
    }
}
