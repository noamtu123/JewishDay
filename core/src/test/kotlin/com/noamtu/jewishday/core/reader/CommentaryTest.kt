// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.i18n.EnglishLanguageFormatter
import com.noamtu.jewishday.core.i18n.HebrewLanguageFormatter
import com.noamtu.jewishday.core.model.OfflineLearningTrack
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each segment knows where its commentary is filed, in every corpus; packs are read by that address. */
class CommentaryTest {
    private val library = TextLibrary(DirectoryTextStore(File(System.getProperty("learningTexts"))))
    private val date = LocalDate.of(2026, 1, 1)

    private fun refs(book: TextBook, span: TextSpan): List<CommentaryRef?> =
        library.portion(ReadingPlan(OfflineLearningTrack.DafYomiBavli, date, listOf(ReadingPart(book, span))))!!
            .blocks.filterIsInstance<ReaderBlock.Segment>().map { it.commentary }

    @Test
    fun everyCorpusFilesCommentaryByTheSegmentsOwnAddress() {
        assertEquals(
            CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:1"),
            refs(TextBook(TextCollection.Bavli, "Berakhot"), TextSpan.Daf(2)).first(),
        )
        assertEquals(
            CommentaryRef(CommentaryCorpus.Yerushalmi, "Berakhot", "1:1:1"),
            refs(TextBook(TextCollection.Yerushalmi, "Berakhot"), TextSpan.Daf(1)).first(),
        )
        assertEquals(
            CommentaryRef(CommentaryCorpus.Mishnah, "Bava_Kamma", "2:3"),
            refs(TextBook(TextCollection.Mishnah, "Bava Kamma"), TextSpan.Segments(SegmentRef("2", 3), SegmentRef("2", 3))).single(),
        )
        assertEquals(
            CommentaryRef(CommentaryCorpus.Rambam, "Sabbath", "1:1"),
            refs(TextBook(TextCollection.Rambam, "Sabbath"), TextSpan.Segments(SegmentRef("1", 1), SegmentRef("1", 1))).single(),
        )
        assertEquals(
            CommentaryRef(CommentaryCorpus.Rambam, "Positive_Mitzvot", "84"),
            refs(TextBook(TextCollection.Rambam, "Positive Mitzvot"), TextSpan.Segments(SegmentRef("", 84), SegmentRef("", 84))).single(),
        )
        assertEquals(
            CommentaryRef(CommentaryCorpus.Tanakh, "I_Samuel", "3:20"),
            refs(TextBook(TextCollection.Tanakh, "I Samuel"), TextSpan.Segments(SegmentRef("3", 20), SegmentRef("3", 20))).single(),
        )
        assertNull(refs(KitzurBook, TextSpan.Segments(SegmentRef("1", 1), SegmentRef("1", 1))).single())
    }

    @Test
    fun bavliShekalimTakesTheYerushalmisCommentary() {
        val shekalim = refs(TextBook(TextCollection.Bavli, "Shekalim"), TextSpan.Daf(2))
        assertEquals(CommentaryRef(CommentaryCorpus.Yerushalmi, "Shekalim", "1:1:1"), shekalim.first())
        // A segment the Vilna page cuts in two keeps one address on both sides of the cut.
        val yerushalmi = refs(TextBook(TextCollection.Bavli, "Shekalim"), TextSpan.Daf(3)).first()!!
        val lastOf2 = shekalim.last()!!
        assertEquals(lastOf2.address.split(':').take(2), yerushalmi.address.split(':').take(2))
        assertTrue(shekalim.all { it?.corpus == CommentaryCorpus.Yerushalmi })
    }

    @Test
    fun aPackIsReadByAddress() {
        val files = mapOf(
            "bavli-rashi/Berakhot.txt" to "<b>מאימתי</b> קורין.\nמשעה שהכהנים.\n<b>עד סוף</b> האשמורה.\n",
            "bavli-rashi/Berakhot.idx" to "2a:1\t0\t2\n2a:3\t2\t1\n",
        )
        val packs = CommentaryLibrary { path -> files[path] }
        assertEquals(listOf("<b>מאימתי</b> קורין.", "משעה שהכהנים."), packs.comments("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:1")))
        assertEquals(listOf("<b>עד סוף</b> האשמורה."), packs.comments("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:3")))
        assertTrue(packs.comments("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:2")).isEmpty())
        assertTrue(packs.comments("bavli-tosafot", CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:1")).isEmpty())
        assertEquals(setOf("2a:1", "2a:3"), packs.book("bavli-rashi", "Berakhot")!!.index.addresses)
    }

    @Test
    fun aCommentWhoseLineIsNotKnownIsShownOnEveryLineOfItsAmudOrChapter() {
        val files = mapOf(
            "bavli-maharsha/Berakhot.txt" to "<b>מאימתי</b> על השורה.\nעל העמוד כולו.\n",
            "bavli-maharsha/Berakhot.idx" to "2a\t1\t1\n2a:1\t0\t1\n",
        )
        val packs = CommentaryLibrary { path -> files[path] }
        val first = CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:1")
        val other = CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:7")
        assertEquals(listOf("<b>מאימתי</b> על השורה."), packs.comments("bavli-maharsha", first))
        assertEquals(listOf("על העמוד כולו."), packs.sectionComments("bavli-maharsha", first))
        assertEquals(listOf("על העמוד כולו."), packs.sectionComments("bavli-maharsha", other))
        assertTrue(packs.comments("bavli-maharsha", other).isEmpty())
        // Not on the next amud, and no other corpus has these.
        assertTrue(packs.sectionComments("bavli-maharsha", CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2b:1")).isEmpty())
        // A chapter, the same way; the Yerushalmi has none.
        assertEquals("3", CommentaryRef(CommentaryCorpus.Tanakh, "I_Samuel", "3:20").section)
        assertNull(CommentaryRef(CommentaryCorpus.Yerushalmi, "Berakhot", "1:1:1").section)
        assertNull(CommentaryRef(CommentaryCorpus.Rambam, "Positive_Mitzvot", "84").section)
    }

    @Test
    fun theManifestListsEveryCommentaryWithItsTier() {
        val manifest = CommentaryManifest.parse(
            "# comment\n#base\thttps://example.org/texts-3/\n# id\tcorpus\n" +
                "bavli-rashi\tbavli\tRashi\tרש״י\tPublic domain\tנחלת הכלל\t\tfalse\tbasic\t\t4000000\t\t36\tVilna edition.\tדפוס וילנא.\tcommentary\n" +
                "bavli-ritva\tbavli\tRitva\tריטב״א\tPublic domain\tנחלת הכלל\t\tfalse\tsimple\tbavli-ritva.zip\t3000000\tabc\t17\tMunkatch.\tמונקאטש.\tcommentary\n" +
                "bavli-meiri\tbavli\tMeiri\tמאירי\tCC BY-NC 4.0\tCC BY-NC 4.0\thttps://creativecommons.org/licenses/by-nc/4.0/\ttrue\textended\tbavli-meiri.zip\t7000000\tdef\t30\tWarsaw.\tורשא.\tcommentary\n" +
                "rambam-steinsaltz-introductions\trambam\tSteinsaltz introductions\tהקדמות שטיינזלץ\tCC BY-NC 4.0\tCC BY-NC 4.0\t\ttrue\tsimple\tx.zip\t1\tghi\t84\tKoren.\tקורן.\tintroduction\n",
        )
        assertEquals("https://example.org/texts-3/", manifest.baseUrl)
        assertEquals(listOf("bavli-rashi", "bavli-ritva", "bavli-meiri"), manifest.packsFor(CommentaryCorpus.Bavli).map { it.id })
        assertTrue(manifest.pack("bavli-rashi")!!.builtIn)
        assertEquals(listOf("bavli-ritva"), manifest.tier(CommentaryCorpus.Bavli, PackTier.Simple).map { it.id })
        assertEquals(listOf("bavli-meiri"), manifest.tier(CommentaryCorpus.Bavli, PackTier.Extended).map { it.id })
        assertTrue(manifest.pack("bavli-meiri")!!.nonCommercial)
        assertEquals(7_000_000L, manifest.pack("bavli-meiri")!!.bytes)
        assertEquals("נחלת הכלל", manifest.pack("bavli-ritva")!!.licenceHe)
        // Introductions are offered where a book begins, never among a line's commentaries.
        assertTrue(manifest.packsFor(CommentaryCorpus.Rambam).isEmpty())
        assertEquals(listOf("rambam-steinsaltz-introductions"), manifest.introductionsFor(CommentaryCorpus.Rambam).map { it.id })
        // The credit and name in the app's language.
        val credit = CalendarText.CommentaryCredit(manifest.pack("bavli-rashi")!!)
        assertEquals("דפוס וילנא.", HebrewLanguageFormatter().format(credit))
        assertEquals("Vilna edition.", EnglishLanguageFormatter().format(credit))
        val name = CalendarText.CommentaryName(manifest.pack("bavli-rashi")!!)
        assertEquals("רש״י", HebrewLanguageFormatter().format(name))
        assertEquals("Rashi", EnglishLanguageFormatter().format(name))
    }

    @Test
    fun aNoteSaysWhenThePrintedNameIsNotSure() {
        val files = mapOf(
            "bavli-rashi/notes.tsv" to "Nedarim\t\tPrinted as Rashi's.\tנדפס בשם רש״י.\nPesachim\t99b\tOn this chapter.\tבפרק זה.\n",
        )
        val packs = CommentaryLibrary { path -> files[path] }
        assertEquals("נדפס בשם רש״י.", packs.note("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Nedarim", "40a:2"))!!.hebrew)
        assertNull(packs.note("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Pesachim", "99a:3")))
        assertEquals("On this chapter.", packs.note("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Pesachim", "110a:1"))!!.english)
        assertNull(packs.note("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Shabbat", "2a:1")))
    }

    @Test
    fun theBuiltInCommentariesReadFromTheirBlocks() {
        val store = DirectoryTextStore(File(System.getProperty("learningTexts")).resolve("commentary"))
        val packs = CommentaryLibrary(store)
        assertTrue(packs.comments("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Berakhot", "2a:1")).first().contains("<b>"))
        // Where the Vilna Shas prints another commentary in Rashi's place, it is there under its own name.
        assertTrue(packs.comments("bavli-rashbam", CommentaryRef(CommentaryCorpus.Bavli, "Bava_Batra", "30a:1")).isNotEmpty())
        assertTrue(packs.comments("bavli-riban", CommentaryRef(CommentaryCorpus.Bavli, "Makkot", "20a:1")).isNotEmpty())
        assertTrue(packs.comments("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Makkot", "20a:1")).isEmpty())
        assertTrue(packs.comments("bavli-mefaresh-tamid", CommentaryRef(CommentaryCorpus.Bavli, "Tamid", "26a:1")).isNotEmpty())
        assertTrue(packs.note("bavli-rashi", CommentaryRef(CommentaryCorpus.Bavli, "Nedarim", "2a:1")) != null)
    }

    @Test
    fun aHilchotOffersItsIntroductionWhereItBegins() {
        val sabbath = library.portion(
            ReadingPlan(OfflineLearningTrack.RambamYomi, date, listOf(ReadingPart(TextBook(TextCollection.Rambam, "Sabbath"), TextSpan.Segments(SegmentRef("1", 1), SegmentRef("1", 3))))),
        )!!
        assertEquals(
            listOf(CommentaryRef(CommentaryCorpus.Rambam, "Sabbath", CommentaryRef.IntroductionAddress)),
            sabbath.blocks.filterIsInstance<ReaderBlock.Introduction>().map { it.ref },
        )
        // Not mid-way, and not in the lists that open the work.
        val later = library.portion(
            ReadingPlan(OfflineLearningTrack.RambamYomi, date, listOf(ReadingPart(TextBook(TextCollection.Rambam, "Sabbath"), TextSpan.Segments(SegmentRef("2", 1), SegmentRef("2", 3))))),
        )!!
        assertTrue(later.blocks.none { it is ReaderBlock.Introduction })
        val mitzvot = library.portion(
            ReadingPlan(OfflineLearningTrack.RambamYomi, date, listOf(ReadingPart(TextBook(TextCollection.Rambam, "Positive Mitzvot"), TextSpan.Segments(SegmentRef("", 1), SegmentRef("", 3))))),
        )!!
        assertTrue(mitzvot.blocks.none { it is ReaderBlock.Introduction })
        val overview = library.portion(
            ReadingPlan(OfflineLearningTrack.RambamYomi, date, listOf(ReadingPart(TextBook(TextCollection.Rambam, "Overview of Mishneh Torah Contents"), TextSpan.Segments(SegmentRef("1", 1), SegmentRef("1", 1))))),
        )!!
        assertTrue(overview.blocks.none { it is ReaderBlock.Introduction })
    }

    @Test
    fun theCommittedManifestReadsAndCoversEveryCorpus() {
        val assets = File(System.getProperty("learningTexts"))
        val manifest = CommentaryManifest.parse(assets.resolve("commentary-packs.tsv").readText())
        assertTrue(manifest.baseUrl.startsWith("https://github.com/noamtu123/JewishDay/releases/download/texts-3/"))
        assertEquals(CommentaryCorpus.entries.toSet(), manifest.packs.map { it.corpus }.toSet())
        assertTrue(manifest.packs.all { it.books > 0 && it.creditHe.isNotBlank() && it.nameHe.isNotBlank() })
        assertEquals(manifest.packs.size, manifest.packs.map { it.id }.toSet().size)
        // A download is its own file, with its size and checksum; a built-in commentary is in the app.
        assertTrue(manifest.packs.filterNot { it.builtIn }.all { it.file == "${it.id}.zip" && it.sha256.length == 64 && it.bytes > 0 })
        assertTrue(manifest.packs.filter { it.builtIn }.all { assets.resolve("commentary").resolve(it.id).resolve("NOTICE.txt").isFile })
        // Every corpus has its basic commentaries and a simple pack; a work split by licence is one commentary.
        assertTrue(CommentaryCorpus.entries.all { corpus -> listOf(PackTier.Basic, PackTier.Simple).all { manifest.tier(corpus, it).isNotEmpty() } })
        // The works the Bavli page prints in its margins are in the app, so the page is whole without a download.
        assertEquals(
            setOf("bavli-rabbeinu-chananel", "bavli-rav-nissim-gaon", "bavli-rabbeinu-gershom", "bavli-tosafot-yeshanim", "bavli-gilyon-hashas"),
            manifest.packs.filter { it.tier == PackTier.Margin }.map { it.id }.toSet(),
        )
        assertTrue(manifest.packs.none { it.id.endsWith("-more") })
        // Every licence line in Hebrew too, with nothing left in English but the licences' own names.
        val english = Regex("""[A-Za-z]+""")
        manifest.packs.forEach { pack ->
            val words = english.findAll(pack.licenceHe).map { it.value }.toSet() - setOf("CC", "BY", "NC", "SA")
            assertTrue("${pack.id}: ${pack.licenceHe}", pack.licenceHe.isNotBlank() && words.isEmpty())
        }
        assertEquals(listOf("rambam-steinsaltz-introductions"), manifest.packs.filter { it.kind == PackKind.Introduction }.map { it.id })
    }
}
