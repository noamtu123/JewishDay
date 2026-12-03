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
    private val library = TextLibrary { path -> File(System.getProperty("learningTexts"), path).takeIf(File::exists)?.readText() }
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
    fun theManifestListsEachDownloadAndEveryCommentary() {
        val manifest = CommentaryManifest.parse(
            "# comment\n#base\thttps://example.org/texts-2/\n# P\tid\n" +
                "P\tbavli\tbavli\tcommentary-bavli.zip\t85000000\t300000000\tabc\t1\n" +
                "P\trambam\trambam\tcommentary-rambam.zip\t1\t1\tdef\t1\n" +
                "W\tbavli-rashi\tbavli\tRashi\tרש״י\tPublic domain\t\tfalse\tbuiltin\t36\tVilna edition.\tדפוס וילנא.\tcommentary\n" +
                "W\tbavli-steinsaltz\tbavli\tSteinsaltz\tשטיינזלץ\tCC BY-NC 4.0\thttps://creativecommons.org/licenses/by-nc/4.0/\ttrue\tbavli\t37\tKoren.\tקורן.\tcommentary\n" +
                "W\trambam-steinsaltz-introductions\trambam\tSteinsaltz introductions\tהקדמות שטיינזלץ\tCC BY-NC 4.0\t\ttrue\trambam\t84\tKoren.\tקורן.\tintroduction\n",
        )
        assertEquals("https://example.org/texts-2/", manifest.baseUrl)
        assertEquals(listOf("bavli-rashi", "bavli-steinsaltz"), manifest.packsFor(CommentaryCorpus.Bavli).map { it.id })
        assertTrue(manifest.pack("bavli-rashi")!!.builtIn)
        assertTrue(manifest.pack("bavli-steinsaltz")!!.nonCommercial)
        // A corpus's download holds its commentaries that are not built in.
        val bavli = manifest.bundleFor(CommentaryCorpus.Bavli)!!
        assertEquals(85_000_000L, bavli.bytes)
        assertEquals(listOf("bavli-steinsaltz"), manifest.packsIn(bavli).map { it.id })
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
        val text = File(System.getProperty("learningTexts")).resolve("commentary-packs.tsv").readText()
        val manifest = CommentaryManifest.parse(text)
        assertTrue(manifest.baseUrl.startsWith("https://github.com/noamtu123/JewishDay/releases/download/texts-2/"))
        assertEquals(CommentaryCorpus.entries.toSet(), manifest.bundles.map { it.corpus }.toSet())
        assertTrue(manifest.bundles.all { it.sha256.length == 64 && it.bytes > 0 && it.works == manifest.packsIn(it).size })
        assertTrue(manifest.packs.all { it.books > 0 && it.creditHe.isNotBlank() && it.nameHe.isNotBlank() })
        assertEquals(manifest.packs.size, manifest.packs.map { it.id }.toSet().size)
        // Every commentary is built in or in its corpus's download, and each built-in one is in the app.
        assertTrue(manifest.packs.all { it.builtIn || manifest.bundle(it.location)?.corpus == it.corpus })
        val assets = File(System.getProperty("learningTexts")).resolve("commentary")
        assertTrue(manifest.packs.filter { it.builtIn }.all { assets.resolve(it.id).resolve("NOTICE.txt").isFile })
        assertEquals(listOf("rambam-steinsaltz-introductions"), manifest.packs.filter { it.kind == PackKind.Introduction }.map { it.id })
    }
}
