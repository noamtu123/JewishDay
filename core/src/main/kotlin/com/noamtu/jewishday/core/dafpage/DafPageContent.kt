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

    /** A perek's or the tractate's closing line ("הדרן עלך …"), in bold display type larger than the Gemara's. */
    Hadran,

    /** The large first word of each prayer of a tractate's siyum. */
    SiyumWord,

    /** The large first word of a perek, in its frame. */
    Opening,

    /** The tractate's own first word, larger still, in the tall frame centred over the Gemara of its first amud. */
    TractateOpening,

    /** Rashi, Tosafot and the margins' commentaries, in Rashi script. */
    Comment,

    /** A comment's dibbur hamatchil, in bold square letters as the Vilna page sets it. */
    CommentHead,

    /** A commentary's first word on the amud, large and bold, two lines high (Tosafot's always, Rashi's at a perek). */
    CommentLead,

    /** The margin apparatus, in Rashi script. */
    Margin,

    /** A margin entry's letter, and the names in a margin entry that a Vilna page sets in square letters. */
    MarginBold,

    /** A margin work's title. */
    MarginTitle,

    /** An Ein Mishpat entry's running number, in large square letters. */
    MarginNumber,

    /** The small letter in the Gemara that sends to an Ein Mishpat or Masoret HaShas entry. */
    Marker,

    /** The running head: the perek and the tractate. */
    Header,

    /** The running head's page number. */
    Folio,

    /** The volume's page number in Arabic figures, beside the folio, as the Vilna Shas prints it. */
    PageNumber,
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
    // A paragraph that starts a line of its own, as each prayer of a tractate's siyum does.
    val startsLine: Boolean = false,
) {
    val plain: String get() = runs.joinToString("") { it.text }.trim()
}

/**
 * One work in a margin: its title and its entries, each starting a line of its own. [fixedSide] keeps it to one margin;
 * a [foot] work comes after the others, and goes across the foot of the page when the margins are full, as a Vilna page
 * sets Gilyon HaShas.
 */
@Immutable
public data class MarginWork(
    val title: String,
    val blocks: List<PageBlock>,
    val fixedSide: MarginSide? = null,
    val foot: Boolean = false,
    // The rest of a work the amud before had no room for: it opens this amud's outer margin, untitled, as printed.
    val continued: Boolean = false,
)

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
    // The next amud's first word, under the page's last line as a printed page has it; null at a tractate's end.
    val catchword: String? = null,
    // The amudim before this one in its tractate, nearest last: a margin work too long for its page runs on in the next
    // one's margin, so they are set first to know what runs on here.
    val before: List<DafPageContent> = emptyList(),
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

/** The folder of [book]'s Gemara in the Vilna wording ("Bava Metzia" → "vilna-bava-metzia"). */
public fun vilnaWordingPack(book: String): String = "vilna-" + book.lowercase().replace(' ', '-').replace("'", "")

/** The packs the page shows in the inner column, the first with comments on the amud winning. */
public val InnerPacks: List<PagePack> = listOf(
    PagePack("bavli-rashi", "רש״י"),
    PagePack("bavli-rashbam", "רשב״ם"),
    PagePack("bavli-riban", "ריב״ן"),
    // Makkot 24, where the Vilna prints Rabbeinu Gershom in Rashi's column.
    PagePack("bavli-rabbeinu-gershom-makkot", "רבינו גרשום"),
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
    // The Gemara in the Vilna print's own wording, a folder per tractate ([vilnaWordingPack]), built into the app; where
    // a tractate has none, the page sets the reader's text.
    private val wording: CommentaryLibrary? = null,
) {
    private val margins = object : LinkedHashMap<String, Map<String, List<Pair<Char, String>>>>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, List<Pair<Char, String>>>>): Boolean =
            size > 2
    }

    /**
     * The amud's segments in the Vilna wording, by address, when [bookName]'s wording is there and has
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
        val own = amudContent(page) ?: return null
        // A long margin work runs on from the amudim before; [RunOnAmudim] back is as far as one is looked for.
        if (page.amud == page.tractate.first) return own
        val before = generateSequence(page) { previousPage(it)?.takeIf { p -> p.tractate == page.tractate } }
            .drop(1).take(RunOnAmudim).toList().reversed()
            .mapNotNull(::amudContent)
        return own.copy(before = before)
    }

    private fun amudContent(page: ShasPage): DafPageContent? {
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
        var perekStart = 0
        for (line in 0..lines.first) {
            index.perekStartingAt(line)?.let {
                perekNumber++
                perekName = it
                perekStart = line
            }
        }
        // Ein Mishpat numbers its entries through the perek in large square letters, before the page's letter, as the Vilna
        // page does ("סו א"): the entries of the perek's amudim before this one, each amud's own entries (filed under its key) after its segments'.
        var einMishpatBefore = 0
        val countedAmudim = mutableSetOf<String>()
        fun countEinMishpat(address: String) {
            einMishpatBefore += references[address].orEmpty().count { it.first == 'E' }
        }
        (perekStart until lines.first).map(index::address).distinct().forEach { address ->
            val amud = address.substringBefore(':')
            if (countedAmudim.isNotEmpty() && amud !in countedAmudim) countEinMishpat(countedAmudim.last())
            countedAmudim += amud
            countEinMishpat(address)
        }
        if (countedAmudim.isNotEmpty() && countedAmudim.last() != page.amud.key) countEinMishpat(countedAmudim.last())
        // Where a perek starts on this amud, its numbering starts again there.
        val perekOpens = lines.filter { index.perekStartingAt(it) != null && it != lines.first }.map(index::address).toSet()
        val gemara = mutableListOf<PageBlock>()
        val segments = mutableListOf<String>()
        var opens = index.perekStartingAt(lines.first) != null
        var einMishpat = 0
        var masoret = 0
        // A perek ending on the amud: its Hadran line, and how many of the amud's segments come before it.
        var hadranLine: String? = null
        var hadranAt = 0
        for (line in lines) {
            val address = index.address(line)
            val text = vilna?.get(address) ?: loaded.lines[line]
            if (text.isBlank()) continue
            if (HadranPattern.containsMatchIn(text)) {
                val hadran = text.cleanGemara()
                gemara += PageBlock(BlockKind.Gemara, listOf(Run(hadran, RunStyle.Hadran)), Gemara, address, standalone = true)
                hadranLine = hadran
                hadranAt = segments.size
                // At a tractate's end the print sets its siyum under the Hadran.
                TractateEnd.find(hadran)?.let { gemara += siyum(it.groupValues[1], address, Gemara) }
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
            fun blocksOf(addresses: List<String>) = addresses.flatMap { address ->
                loadedPack.comments(address).map { PageBlock(kind, commentRuns(it, firstWordHead = kind == BlockKind.Outer, plainHead = kind == BlockKind.Inner), pack.title, address) }
            }
            // Where a perek ends between its comments, the commentary repeats the Hadran line, as the Vilna does.
            val before = blocksOf(segments.take(hadranAt))
            val after = blocksOf(segments.drop(hadranAt) + amudKey)
            val hadran = hadranLine?.takeIf { before.isNotEmpty() && after.isNotEmpty() }?.let {
                PageBlock(kind, listOf(Run(it, RunStyle.CommentHead)), pack.title, before.last().address, standalone = true)
            }
            val blocks = before + listOfNotNull(hadran) + after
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
        var einMishpatNumber = einMishpatBefore
        var einMishpatLetter = 0
        val einMishpatBlocks = (segments + amudKey).flatMap { address ->
            if (address in perekOpens) einMishpatNumber = 0
            references[address].orEmpty().filter { it.first == 'E' }.map { (_, text) ->
                val number = Run(gematriaLetters(++einMishpatNumber) + " ", RunStyle.MarginNumber)
                val letter = Run(gematriaLetters(++einMishpatLetter) + " ", RunStyle.Margin)
                // Its references parted by spaces, and the entry closed by a colon, as the Vilna sets them.
                val printed = text.replace(EntryComma, " ").trimEnd(' ', ',', '.', ':') + " :"
                PageBlock(BlockKind.EinMishpat, listOf(number, letter, Run(printed, RunStyle.Margin)), "עין משפט נר מצוה", address)
            }
        }
        if (einMishpatBlocks.isNotEmpty()) marginWorks += MarginWork("עין משפט נר מצוה", einMishpatBlocks, MarginSide.Outer)
        referenceWork('M', "מסורת הש״ס", BlockKind.MasoretHaShas, MarginSide.Inner) { "(" + gematriaLetters(it) + ")" }
        // Torah Or as the Vilna sets it (Bava Metzia 59b, Berakhot 39b): in the gutter beside the Gemara (the layout
        // places it), each verse's reference by its line; book and chapter, "שם" for the book just cited, "שם שם" for its
        // chapter too, a full stop before a new book ("ישעיה נד . תהלים קיט"). One run to a verse.
        var cited: Pair<String, String>? = null
        val torahOr = (segments + amudKey).mapNotNull { address ->
            val printed = references[address].orEmpty().filter { it.first == 'T' }.flatMap { (_, text) -> text.split(';') }
                .map { it.trim() }.filter { it.isNotEmpty() }
                .mapIndexed { i, reference ->
                    val match = VerseReference.matchEntire(reference) ?: return@mapIndexed reference
                    val (bookName, chapter) = match.destructured
                    when {
                        cited == bookName to chapter -> "שם שם"
                        cited?.first == bookName -> "שם $chapter"
                        else -> (if (i > 0) ". " else "") + "$bookName $chapter"
                    }.also { cited = bookName to chapter }
                }
            printed.takeIf { it.isNotEmpty() }?.let { verses ->
                val runs = verses.mapIndexed { i, verse -> Run(if (i < verses.lastIndex) "$verse " else verse, RunStyle.Margin) }
                PageBlock(BlockKind.TorahOr, runs, "תורה אור", address)
            }
        }
        if (torahOr.isNotEmpty()) marginWorks += MarginWork("תורה אור", torahOr, MarginSide.Inner)
        MarginPacks.forEach { pack ->
            val loadedPack = commentary.book(pack.id, book.assetName) ?: return@forEach
            val blocks = (segments + amudKey).flatMap { address ->
                loadedPack.comments(address).map { PageBlock(BlockKind.MarginCommentary, commentRuns(it, margin = true), pack.title, address) }
            }
            if (blocks.isEmpty()) return@forEach
            val same = marginWorks.indexOfFirst { it.title == pack.title }
            if (same >= 0) marginWorks[same] = marginWorks[same].copy(blocks = marginWorks[same].blocks + blocks) else marginWorks += MarginWork(pack.title, blocks, pack.side, pack.foot)
        }

        // The catchword: the next amud's first word of Gemara (past its reference letters and מתני׳ / גמ׳).
        val catchword = (lines.last + 1).takeIf { it < loaded.lines.size }?.let { next ->
            val address = index.address(next)
            val text = wording?.book(vilnaWordingPack(bookName), book.assetName)?.comments(address)?.firstOrNull() ?: loaded.lines[next]
            if (HadranPattern.containsMatchIn(text)) return@let null
            text.cleanGemara().replace(SentenceMarks, "").split(' ')
                .firstOrNull { it.isNotEmpty() && it !in Labels && !it.startsWith("(") && it.any(Char::isLetter) }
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
            catchword = catchword,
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
        val Labels = setOf("מתני׳", "גמ׳", "מתני'", "גמ'")
        const val RunOnAmudim = 4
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
    // מתני׳ and גמ׳ are bold on the page whether or not the text marks them so.
    val labelled = runs.flatMap { run ->
        if (run.style != RunStyle.Gemara) return@flatMap listOf(run)
        val pieces = mutableListOf<Run>()
        var from = 0
        LabelWord.findAll(run.text).forEach { match ->
            if (match.range.first > from) pieces += Run(run.text.substring(from, match.range.first), RunStyle.Gemara)
            pieces += Run(match.value, RunStyle.GemaraBold)
            from = match.range.last + 1
        }
        if (from < run.text.length) pieces += Run(run.text.substring(from), RunStyle.Gemara)
        pieces
    }
    runs.clear()
    runs += labelled
    // The bundled text marks a mishnah or its Gemara twice (מתני׳ מתני׳, גמ׳ גמ׳: Wikisource's label, then its own):
    // one is enough. The second gives way to a space, so the words either side stay apart.
    val labels = runs.filter { it.text.isNotBlank() }
    if (labels.size >= 2 && labels[0].text.trim() == labels[1].text.trim() && labels[0].style == RunStyle.GemaraBold) {
        runs[runs.indexOf(labels[1])] = Run(" ", RunStyle.Gemara)
    }
    // Each segment runs on from the last, a space between them.
    return runs.map { it.copy(text = it.text.replace(Spaces, " ")) }.filter { it.text.isNotEmpty() } + Run(" ", RunStyle.Gemara)
}

// A mishnah's or its Gemara's label as a word of its own.
private val LabelWord = Regex("""(?<![\u05d0-\u05ea])(?:מתני|גמ)['׳](?![\u05d0-\u05ea])""")

// A pack's comment is "<b>dibbur hamatchil</b> – the comment": on the page, the dibbur hamatchil in square letters, then
// a full stop, as the Vilna page sets it.
private val HeadSeparator = Regex("""^\s*[–—-]\s*""")
private val HeadEnds = setOf('.', ':', '\'', '׳', ',')

// A verse cited by chapter and verse, as the digital texts add it ("(במדבר כ״א:י״א)"): the print has none such in its
// commentaries (its own references, "(ברכות דף ז:)", stay).
// A comma between an Ein Mishpat entry's references.
private val EntryComma = Regex(",\\s*")

// A Hadran line that ends the tractate: "הדרן עלך הרואה וסליקא לה מסכת ברכות".
private val TractateEnd = Regex("""וסליקא\s+לה\s+מסכת\s+(.+?)[\s:.]*$""")

/**
 * The siyum the Vilna Shas (Romm, 1880–1886, public domain) prints at the end of every tractate, worded as on its
 * Berakhot 64a: its instructions small, in Rashi script; each prayer a paragraph whose first word is large.
 */
private fun siyum(tractate: String, address: String, source: String): List<PageBlock> {
    fun note(text: String) = PageBlock(BlockKind.Gemara, listOf(Run(text, RunStyle.Comment)), source, address, standalone = true)
    fun prayer(text: String): PageBlock {
        val first = text.substringBefore(' ')
        val runs = listOf(Run("$first ", RunStyle.SiyumWord), Run(text.substringAfter(' '), RunStyle.Gemara))
        return PageBlock(BlockKind.Gemara, runs, source, address, startsLine = true)
    }
    val masechet = "מסכת $tractate"
    return listOf(
        note("אחר השלמת המסכתא יאמר זה ויועיל לשכחה בעזרת השם יתברך"),
        prayer(
            "הדרן עלך $masechet והדרך עלן דעתן עלך $masechet ודעתך עלן לא נתנשי מינך $masechet ולא תתנשי מינן " +
                "לא בעלמא הדין ולא בעלמא דאתי:",
        ),
        note("יאמר כן שלשה פעמים ואחר כך יאמר"),
        prayer(
            "יהי רצון מלפניך יי אלהינו ואלהי אבותינו שתהא תורתך אומנותנו בעולם הזה ותהא עמנו לעולם הבא חנינא בר פפא " +
                "רמי בר פפא נחמן בר פפא אחאי בר פפא אבא מרי בר פפא רפרם בר פפא רכיש בר פפא סורחב בר פפא אדא בר פפא " +
                "דרו בר פפא:",
        ),
        prayer(
            "הערב נא יי אלהינו את דברי תורתך בפינו ובפיפיות עמך בית ישראל ונהיה כולנו אנחנו וצאצאינו וצאצאי עמך בית " +
                "ישראל כולנו יודעי שמך ולומדי תורתך: מאויבי תחכמני מצותיך כי לעולם היא לי: יהי לבי תמים בחקיך למען לא " +
                "אבוש: לעולם לא אשכח פקודיך כי בם חייתני: ברוך אתה יי למדני חקיך: אמן אמן אמן סלה ועד:",
        ),
        prayer(
            "מודים אנחנו לפניך ה׳ אלהינו ואלהי אבותינו ששמת חלקנו מיושבי בית המדרש ולא מיושבי קרנות שאנו משכימים והם " +
                "משכימים אנו משכימים לדברי תורה והם משכימים לדברים בטלים אנו עמלים והם עמלים אנו עמלים ומקבלים שכר והם " +
                "עמלים ואינן מקבלים שכר אנו רצים והם רצים אנו רצים לחיי העולם הבא והם רצים לבאר שחת שנאמר ואתה אלהים " +
                "תורידם לבאר שחת אנשי דמים ומרמה לא יחצו ימיהם ואני אבטח בך:",
        ),
        prayer(
            "יהי רצון לפניך יי אלהי כשם שעזרתני לסיים $masechet כן תעזרני להתחיל מסכתות וספרים אחרים ולסיימם ללמוד " +
                "וללמד לשמור ולעשות ולקיים את כל דברי תלמוד תורתך באהבה וזכות כל התנאים ואמוראים ותלמידי חכמים יעמוד לי " +
                "ולזרעי שלא ימוש התורה מפי ומפי זרעי וזרע זרעי עד עולם ותתקיים בי בהתהלכך תנחה אותך בשכבך תשמור עליך " +
                "והקיצות היא תשיחך כי בי ירבו ימיך ויוסיפו לך שנות חיים: אורך ימים בימינה עושר וכבוד בשמאלה: יי עוז " +
                "לעמו יתן יי יברך את עמו בשלום:",
        ),
        prayer(
            "יתגדל ויתקדש שמיה רבא בעלמא דהוא עתיד לאתחדתא ולאחיא מתיא ולאסקא לחיי עלמא ולמבני קרתא דירושלם ולשכלל " +
                "היכליה בגוה ולמעקר פולחנא נוכראה מארעא ולאתבא פולחנא דשמיא לאתריה וימליך קודשא בריך הוא במלכותיה " +
                "ויקריה בחייכון וביומיכון ובחיי דכל בית ישראל בעגלא ובזמן קריב ואמרו אמן: יתברך וכו׳ על ישראל וכו׳ " +
                "יהא שלמא וכו׳:",
        ),
    )
}

// A Torah Or reference as the references file has it: "תהלים קיט, סב".
private val VerseReference = Regex("""(.+)\s(\S+),\s*\S+""")

private val VerseCitation = Regex("""\s*\([^()]{0,40}?[\u05d0-\u05ea]{1,3}["״׳']?[\u05d0-\u05ea]?:[\u05d0-\u05ea]{1,3}["״׳']?[\u05d0-\u05ea]?(?:-[^()]{0,12})?\)""")

// Tosafot ([firstWordHead]) as the Vilna page sets it: only its dibbur's first word in bold square letters, the rest of
// the dibbur hamatchil in Rashi script like the comment. Rashi ([plainHead]) sets its dibbur in the comment's own Rashi
// script, set off only by the full stop after it.
private fun commentRuns(comment: String, margin: Boolean = false, firstWordHead: Boolean = false, plainHead: Boolean = false): List<Run> {
    val styled = styledSegment(comment.replace(VerseCitation, ""), points = false)
    val body = if (margin) RunStyle.Margin else RunStyle.Comment
    val head = if (margin) RunStyle.MarginBold else if (plainHead) body else RunStyle.CommentHead
    val runs = mutableListOf<Run>()
    var at = 0
    for (range in styled.bold) {
        if (range.first > at) runs += Run(styled.text.substring(at, range.first), body)
        val headText = styled.text.substring(range).trim()
        val firstSpace = headText.indexOf(' ')
        if (firstWordHead && firstSpace > 0) {
            runs += Run(headText.substring(0, firstSpace), head)
            runs += Run(headText.substring(firstSpace), body)
        } else {
            runs += Run(headText, head)
        }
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
    "ראשון", "שני", "שלישי", "רביעי", "חמישי", "ששי", "שביעי", "שמיני", "תשיעי", "עשירי",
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
