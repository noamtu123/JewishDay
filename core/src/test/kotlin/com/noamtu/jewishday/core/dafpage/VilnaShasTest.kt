// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.dafpage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Portal HaDaf HaYomi's page ids, against the titles its own pages carry ("ערכין יב ע״א - צורת הדף"), read on
 * 3 December 2026 one page at a time: every tractate's first amud, the last ones, the Kinnim/Tamid/Middot seam, and a
 * random sample in between.
 */
class VilnaShasTest {
    private fun id(tractate: String, amud: String): Int? =
        portalHaDafYomiId(VilnaShas.single { it.english == tractate }, Amud.parse(amud)!!)

    @Test
    fun portalIdsMatchThePortalsOwnPageTitles() {
        val verified = listOf(
            // The site's own example, and its help page's id=1.
            Triple(5028, "Arakhin", "12a"), Triple(1, "Berakhot", "2a"), Triple(2, "Berakhot", "2b"),
            // Each tractate's first amud.
            Triple(126, "Shabbat", "2a"), Triple(438, "Eruvin", "2a"), Triple(645, "Pesachim", "2a"),
            Triple(885, "Shekalim", "2a"), Triple(927, "Yoma", "2a"), Triple(1100, "Sukkah", "2a"),
            Triple(1210, "Beitzah", "2a"), Triple(1288, "Rosh Hashanah", "2a"), Triple(1355, "Taanit", "2a"),
            Triple(1414, "Megillah", "2a"), Triple(1475, "Moed Katan", "2a"), Triple(1530, "Chagigah", "2a"),
            Triple(1581, "Yevamot", "2a"), Triple(1823, "Ketubot", "2a"), Triple(2045, "Nedarim", "2a"),
            Triple(2225, "Nazir", "2a"), Triple(2355, "Sotah", "2a"), Triple(2451, "Gittin", "2a"),
            Triple(2629, "Kiddushin", "2a"), Triple(2791, "Bava Kamma", "2a"), Triple(3027, "Bava Metzia", "2a"),
            Triple(3262, "Bava Batra", "2a"), Triple(3612, "Sanhedrin", "2a"), Triple(3836, "Makkot", "2a"),
            Triple(3882, "Shevuot", "2a"), Triple(3978, "Avodah Zarah", "2a"), Triple(4128, "Horayot", "2a"),
            Triple(4153, "Zevachim", "2a"), Triple(4391, "Menachot", "2a"), Triple(4608, "Chullin", "2a"),
            Triple(4889, "Bekhorot", "2a"), Triple(5008, "Arakhin", "2a"), Triple(5073, "Temurah", "2a"),
            Triple(5138, "Keritot", "2a"), Triple(5192, "Meilah", "2a"), Triple(5264, "Niddah", "2a"),
            // Last amudim, aleph and bet.
            Triple(125, "Berakhot", "64a"), Triple(437, "Shabbat", "157b"), Triple(884, "Pesachim", "121b"),
            Triple(926, "Shekalim", "22b"), Triple(3261, "Bava Metzia", "119a"), Triple(3611, "Bava Batra", "176b"),
            Triple(4127, "Avodah Zarah", "76b"), Triple(4152, "Horayot", "14a"), Triple(5406, "Niddah", "73a"),
            // Meilah, Kinnim, Tamid and Middot, where they meet.
            Triple(5231, "Meilah", "21b"), Triple(5232, "Meilah", "22a"), Triple(5232, "Kinnim", "22a"),
            Triple(5233, "Kinnim", "22b"), Triple(5238, "Kinnim", "25a"), Triple(5239, "Tamid", "25b"),
            Triple(5240, "Tamid", "26a"), Triple(5255, "Tamid", "33b"), Triple(5256, "Middot", "34a"),
            Triple(5257, "Middot", "34b"), Triple(5263, "Middot", "37b"), Triple(5265, "Niddah", "2b"),
            Triple(130, "Shabbat", "4a"),
            // A random sample in between.
            Triple(2852, "Bava Kamma", "32b"), Triple(1360, "Taanit", "4b"), Triple(3952, "Shevuot", "37a"),
            Triple(753, "Pesachim", "56a"), Triple(888, "Shekalim", "3b"), Triple(1205, "Sukkah", "54b"),
            Triple(1511, "Moed Katan", "20a"), Triple(2482, "Gittin", "17b"), Triple(240, "Shabbat", "59a"),
            Triple(2240, "Nazir", "9b"), Triple(4962, "Bekhorot", "38b"), Triple(4302, "Zevachim", "76b"),
            Triple(539, "Eruvin", "52b"), Triple(1593, "Yevamot", "8a"), Triple(3668, "Sanhedrin", "30a"),
            Triple(3838, "Makkot", "3a"),
        )
        verified.forEach { (expected, tractate, amud) -> assertEquals("$tractate $amud", expected, id(tractate, amud)) }
    }

    @Test
    fun theIdsRunOnWithoutAGapOrARepeatExceptAtKinnim() {
        // Every amud of the Shas, in order: each id one more than the last, but Kinnim 22a (Meilah 22a's page).
        val ids = VilnaShas.flatMap { tractate -> tractate.amudim.map { tractate to portalHaDafYomiId(tractate, it)!! } }
        ids.zipWithNext().forEach { (a, b) ->
            val step = b.second - a.second
            if (b.first.english == "Kinnim" && b.second == 5232) assertEquals(0, step) else assertEquals("${b.first.english}", 1, step)
        }
        assertEquals(5406, ids.last().second)
    }

    @Test
    fun theDafYomiOpensOnItsDafsFirstAmud() {
        // 3 December 2026: the Daf Yomi is Arakhin 16.
        assertEquals(ShasPage(vilnaTractate("Arakhin")!!, Amud.parse("16a")!!), dafYomiPage(java.time.LocalDate.of(2026, 12, 3)))
    }

    @Test
    fun aPageOpensOnItsDafYomiDayInTheRunningCycle() {
        val today = java.time.LocalDate.of(2026, 12, 3)
        fun day(tractate: String, amud: String) = dafYomiDate(ShasPage(vilnaTractate(tractate)!!, Amud.parse(amud)!!), today)
        assertEquals(today, day("Arakhin", "16b"))
        assertEquals(today.minusDays(1), day("Arakhin", "15a"))
        // The cycle began on 5 January 2020 with Berakhot 2 and ends on 7 June 2027 with Niddah 73.
        assertEquals(java.time.LocalDate.of(2020, 1, 5), day("Berakhot", "2a"))
        assertEquals(java.time.LocalDate.of(2027, 6, 7), day("Niddah", "73a"))
        // Every page with a Gemara has a day, and that day's daf is the page's.
        VilnaShas.filter { it.book != null }.forEach { tractate ->
            var amud = tractate.first
            while (amud <= tractate.last) {
                val page = ShasPage(tractate, amud)
                val date = dafYomiDate(page, today)
                assertNotNull("$tractate $amud", date)
                val read = dafYomiPage(date!!)!!
                assertEquals(tractate, read.tractate)
                assertTrue("$tractate $amud on ${read.amud}", read.amud.daf == amud.daf || amud == tractate.first)
                amud = amud.next()
            }
        }
    }

    @Test
    fun anAmudOutsideTheTractateHasNoPage() {
        assertNull(id("Berakhot", "64b"))
        assertNull(id("Tamid", "25a"))
        assertEquals("https://www.daf-yomi.com/DafYomi_Page.aspx?vt=1&id=5028", portalHaDafYomiUrl(VilnaShas.single { it.english == "Arakhin" }, Amud.parse("12a")!!))
    }

    @Test
    fun pagesStepAcrossTractatesSkippingThoseWithoutAGemara() {
        val berakhot = VilnaShas.first()
        assertEquals(ShasPage(berakhot, Amud.parse("2b")!!), nextPage(ShasPage(berakhot, Amud.parse("2a")!!)))
        assertEquals(ShasPage(VilnaShas[1], Amud.parse("2a")!!), nextPage(ShasPage(berakhot, Amud.parse("64a")!!)))
        assertEquals(ShasPage(berakhot, Amud.parse("64a")!!), previousPage(ShasPage(VilnaShas[1], Amud.parse("2a")!!)))
        val meilah = vilnaTractate("Meilah")!!
        val tamid = vilnaTractate("Tamid")!!
        assertEquals(ShasPage(tamid, Amud.parse("25b")!!), nextPage(ShasPage(meilah, Amud.parse("22a")!!)))
        assertEquals(ShasPage(vilnaTractate("Niddah")!!, Amud.parse("2a")!!), nextPage(ShasPage(tamid, Amud.parse("33b")!!)))
        assertNull(previousPage(ShasPage(berakhot, Amud.parse("2a")!!)))
        assertNull(nextPage(ShasPage(vilnaTractate("Niddah")!!, Amud.parse("73a")!!)))
    }
}
