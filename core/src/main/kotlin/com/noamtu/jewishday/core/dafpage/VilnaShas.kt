// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.dafpage

import androidx.compose.runtime.Immutable
import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.hebrewcalendar.YomiCalculator
import com.noamtu.jewishday.core.i18n.gematriaLetters
import java.time.LocalDate

// The Vilna Shas, amud by amud: each tractate's first and last amud as the printed Shas numbers them, in the Daf
// Yomi's order. The experimental page view steps through it, and Portal HaDaf HaYomi numbers its pages by it.

/** The side of a daf: amud aleph (the front of the leaf) or amud bet. */
public enum class AmudSide { A, B }

/** One amud: daf [daf], side [side]; "2a" is Berakhot's first. */
@Immutable
public data class Amud(val daf: Int, val side: AmudSide) : Comparable<Amud> {
    /** As the texts key it: "2a", "64b". */
    val key: String get() = "$daf${if (side == AmudSide.A) "a" else "b"}"

    /** Its place in a count of amudim: 2a is 4, 2b is 5. */
    internal val ordinal: Int get() = daf * 2 + side.ordinal

    public fun next(): Amud = if (side == AmudSide.A) Amud(daf, AmudSide.B) else Amud(daf + 1, AmudSide.A)

    public fun previous(): Amud = if (side == AmudSide.B) Amud(daf, AmudSide.A) else Amud(daf - 1, AmudSide.B)

    override fun compareTo(other: Amud): Int = ordinal.compareTo(other.ordinal)

    public companion object {
        /** "2a" → 2a; null for anything else. */
        public fun parse(key: String): Amud? {
            val daf = key.dropLast(1).toIntOrNull() ?: return null
            val side = when (key.lastOrNull()) {
                'a' -> AmudSide.A
                'b' -> AmudSide.B
                else -> return null
            }
            return Amud(daf, side).takeIf { daf >= 1 }
        }

        internal fun fromOrdinal(ordinal: Int): Amud = Amud(ordinal / 2, AmudSide.entries[ordinal % 2])
    }
}

/**
 * One tractate of the Vilna Shas: [book] is the bundled Bavli book its Gemara is read from (null for Kinnim and Middot,
 * which have none: the reader takes them from the Mishnah), [hebrew] its name, [first]..[last] its amudim as the Vilna
 * Shas prints them, and [portalFirstId] Portal HaDaf HaYomi's page number for [first] (see [portalHaDafYomiId]).
 */
@Immutable
public data class VilnaTractate(
    val book: String?,
    val english: String,
    val hebrew: String,
    val first: Amud,
    val last: Amud,
    internal val portalFirstId: Int,
) {
    /** Every amud of the tractate, in order. */
    public val amudim: List<Amud> get() = (first.ordinal..last.ordinal).map(Amud::fromOrdinal)

    public operator fun contains(amud: Amud): Boolean = amud in first..last
}

private fun a(daf: Int) = Amud(daf, AmudSide.A)

private fun b(daf: Int) = Amud(daf, AmudSide.B)

/**
 * The Shas in the Daf Yomi's order. The amudim are the Vilna edition's; the Portal ids were read from the site's own
 * page titles, at every tractate's first and last amud (tools/learning-texts/README.md has the table).
 */
public val VilnaShas: List<VilnaTractate> = listOf(
    VilnaTractate("Berakhot", "Berakhot", "ברכות", a(2), a(64), 1),
    VilnaTractate("Shabbat", "Shabbat", "שבת", a(2), b(157), 126),
    VilnaTractate("Eruvin", "Eruvin", "עירובין", a(2), a(105), 438),
    VilnaTractate("Pesachim", "Pesachim", "פסחים", a(2), b(121), 645),
    VilnaTractate("Shekalim", "Shekalim", "שקלים", a(2), b(22), 885),
    VilnaTractate("Yoma", "Yoma", "יומא", a(2), a(88), 927),
    VilnaTractate("Sukkah", "Sukkah", "סוכה", a(2), b(56), 1100),
    VilnaTractate("Beitzah", "Beitzah", "ביצה", a(2), b(40), 1210),
    VilnaTractate("Rosh Hashanah", "Rosh Hashanah", "ראש השנה", a(2), a(35), 1288),
    VilnaTractate("Taanit", "Taanit", "תענית", a(2), a(31), 1355),
    VilnaTractate("Megillah", "Megillah", "מגילה", a(2), a(32), 1414),
    VilnaTractate("Moed Katan", "Moed Katan", "מועד קטן", a(2), a(29), 1475),
    VilnaTractate("Chagigah", "Chagigah", "חגיגה", a(2), a(27), 1530),
    VilnaTractate("Yevamot", "Yevamot", "יבמות", a(2), b(122), 1581),
    VilnaTractate("Ketubot", "Ketubot", "כתובות", a(2), b(112), 1823),
    VilnaTractate("Nedarim", "Nedarim", "נדרים", a(2), b(91), 2045),
    VilnaTractate("Nazir", "Nazir", "נזיר", a(2), b(66), 2225),
    VilnaTractate("Sotah", "Sotah", "סוטה", a(2), b(49), 2355),
    VilnaTractate("Gittin", "Gittin", "גיטין", a(2), b(90), 2451),
    VilnaTractate("Kiddushin", "Kiddushin", "קידושין", a(2), b(82), 2629),
    VilnaTractate("Bava Kamma", "Bava Kamma", "בבא קמא", a(2), b(119), 2791),
    VilnaTractate("Bava Metzia", "Bava Metzia", "בבא מציעא", a(2), a(119), 3027),
    VilnaTractate("Bava Batra", "Bava Batra", "בבא בתרא", a(2), b(176), 3262),
    VilnaTractate("Sanhedrin", "Sanhedrin", "סנהדרין", a(2), b(113), 3612),
    VilnaTractate("Makkot", "Makkot", "מכות", a(2), b(24), 3836),
    VilnaTractate("Shevuot", "Shevuot", "שבועות", a(2), b(49), 3882),
    VilnaTractate("Avodah Zarah", "Avodah Zarah", "עבודה זרה", a(2), b(76), 3978),
    VilnaTractate("Horayot", "Horayot", "הוריות", a(2), a(14), 4128),
    VilnaTractate("Zevachim", "Zevachim", "זבחים", a(2), b(120), 4153),
    VilnaTractate("Menachot", "Menachot", "מנחות", a(2), a(110), 4391),
    VilnaTractate("Chullin", "Chullin", "חולין", a(2), a(142), 4608),
    VilnaTractate("Bekhorot", "Bekhorot", "בכורות", a(2), a(61), 4889),
    VilnaTractate("Arakhin", "Arakhin", "ערכין", a(2), a(34), 5008),
    VilnaTractate("Temurah", "Temurah", "תמורה", a(2), a(34), 5073),
    VilnaTractate("Keritot", "Keritot", "כריתות", a(2), b(28), 5138),
    VilnaTractate("Meilah", "Meilah", "מעילה", a(2), a(22), 5192),
    // Kinnim begins on Meilah's last amud; the Portal gives that amud one page, named for both, and Kinnim's own
    // pages begin at 22b.
    VilnaTractate(null, "Kinnim", "קנים", a(22), a(25), 5232),
    VilnaTractate("Tamid", "Tamid", "תמיד", b(25), b(33), 5239),
    VilnaTractate(null, "Middot", "מדות", a(34), b(37), 5256),
    VilnaTractate("Niddah", "Niddah", "נדה", a(2), a(73), 5264),
)

/** The tractate whose Gemara is the bundled book [book] ("Berakhot", "Bava Kamma"), if any. */
public fun vilnaTractate(book: String): VilnaTractate? = VilnaShas.firstOrNull { it.book == book }

/** Where a page of the Shas is: a tractate and one of its amudim. */
@Immutable
public data class ShasPage(val tractate: VilnaTractate, val amud: Amud)

/** The page after [page] that has a Gemara to show, across tractates; null after Niddah's last. */
public fun nextPage(page: ShasPage): ShasPage? {
    if (page.amud < page.tractate.last) return ShasPage(page.tractate, page.amud.next())
    return VilnaShas.drop(VilnaShas.indexOf(page.tractate) + 1).firstOrNull { it.book != null }?.let { ShasPage(it, it.first) }
}

/** The page before [page] that has a Gemara to show, across tractates; null before Berakhot 2a. */
public fun previousPage(page: ShasPage): ShasPage? {
    if (page.amud > page.tractate.first) return ShasPage(page.tractate, page.amud.previous())
    return VilnaShas.take(VilnaShas.indexOf(page.tractate)).lastOrNull { it.book != null }?.let { ShasPage(it, it.last) }
}

// Portal HaDaf HaYomi (daf-yomi.com) numbers its pages one per amud through the whole Shas in this order, from 1 for
// Berakhot 2a; Kinnim 22a is Meilah 22a's page.
private const val PortalPage = "https://www.daf-yomi.com/DafYomi_Page.aspx?vt=1&id="

/** Portal HaDaf HaYomi's page id for [amud] of [tractate], or null when the tractate has no such amud. */
public fun portalHaDafYomiId(tractate: VilnaTractate, amud: Amud): Int? {
    if (amud !in tractate) return null
    if (tractate.english == "Kinnim") {
        // 22a is Meilah's page (5232); Kinnim's own run from 22b (5233).
        return if (amud == tractate.first) tractate.portalFirstId else tractate.portalFirstId + 1 + (amud.ordinal - tractate.first.next().ordinal)
    }
    return tractate.portalFirstId + (amud.ordinal - tractate.first.ordinal)
}

/** The address of [amud]'s "צורת הדף" page on Portal HaDaf HaYomi, or null when the tractate has no such amud. */
public fun portalHaDafYomiUrl(tractate: VilnaTractate, amud: Amud): String? = portalHaDafYomiId(tractate, amud)?.let { "$PortalPage$it" }

/**
 * The Daf Yomi's page on [date] (outside Israel and in it alike): its daf's first amud, or the tractate's own first
 * where the daf begins in the tractate before (Tamid 25, Kinnim 22). Null before the cycles began.
 */
public fun dafYomiPage(date: LocalDate): ShasPage? {
    val daf = runCatching { YomiCalculator.getDafYomiBavli(JewishCalendar(date)) }.getOrNull() ?: return null
    // KosherJava numbers the masechtot in the same order, Kinnim, Tamid and Middot included.
    val tractate = VilnaShas.getOrNull(daf.masechtaNumber) ?: return null
    return ShasPage(tractate, Amud(daf.daf, AmudSide.A).coerceIn(tractate.first, tractate.last))
}

/**
 * The day in the Daf Yomi cycle running on [today] whose daf holds [page]: the reader shows the Daf Yomi by day, so
 * this is the day to open it on. Null when no day of that cycle has it (Kinnim and Middot, studied with their
 * neighbours).
 */
public fun dafYomiDate(page: ShasPage, today: LocalDate): LocalDate? {
    val now = dafYomiPage(today) ?: return null
    // A first guess from counting dafim through the Shas, then the days around it, as the tractates' shared dafim
    // (Meilah and Kinnim, Kinnim and Tamid) put it off by a day or two.
    fun count(at: ShasPage): Int = VilnaShas.takeWhile { it != at.tractate }.sumOf { it.last.daf - it.first.daf + 1 } + at.amud.daf - at.tractate.first.daf
    val guess = today.plusDays((count(page) - count(now)).toLong())
    fun holds(day: LocalDate): Boolean = dafYomiPage(day)?.let { it.tractate == page.tractate && it.amud.daf == page.amud.daf } == true
    return (0L..10L).asSequence().flatMap { sequenceOf(guess.plusDays(it), guess.minusDays(it)) }.firstOrNull(::holds)
        // A tractate's first daf when the Daf Yomi starts it on the next (Tamid 25b is read on Tamid 26's day).
        ?: if (page.amud.daf == page.tractate.first.daf) dafYomiDate(ShasPage(page.tractate, Amud(page.amud.daf + 1, AmudSide.A)), today) else null
}

/** The page as a Vilna Shas cites it: "ברכות ב." for 2a, "ברכות ב:" for 2b. */
public val ShasPage.hebrewName: String
    get() = "${tractate.hebrew} ${gematriaLetters(amud.daf)}${if (amud.side == AmudSide.A) "." else ":"}"
