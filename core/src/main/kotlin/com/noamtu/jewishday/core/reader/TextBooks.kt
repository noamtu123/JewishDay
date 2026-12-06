// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.reader

import androidx.compose.runtime.Immutable

// The bundled base texts, one book per tractate or sefer, as tools/learning-texts writes them into the
// app's assets: texts/<collection>/<name>.txt (a segment a line) and .idx (where each section starts).

/** Which edition a book comes from, and so how its sections are named. */
public enum class TextCollection(internal val directory: String) {
    /** Wikisource Talmud Bavli; sections are amudim ("2a"). */
    Bavli("bavli"),

    /** Guggenheimer's Yerushalmi; sections are chapter:halacha ("1:2"), with the Vilna pages marked. */
    Yerushalmi("yerushalmi"),

    /** The Kaufmann manuscript, ed. Be'eri; sections are chapters. */
    Mishnah("mishnah"),

    /** Wikisource Mishneh Torah; sections are chapters (the first introductory books have one). */
    Rambam("rambam"),

    /** Miqra al pi ha-Masorah; sections are chapters. */
    Tanakh("tanakh"),

    /** Torat Emet's Kitzur Shulchan Aruch (by way of Sefaria); sections are simanim. */
    Kitzur("kitzur"),

    /**
     * Torat Emet's Shemirat HaLashon (by way of Sefaria; CC BY-NC-SA 2.5); sections are the introduction
     * ("1.H") and the chapters of each gate or part ("1.Z.3", "2.C.19"), with footnotes on lines of their own.
     */
    ShemiratHaLashon("shemirat-halashon"),
}

/** One book of a [collection]: [name] is the app's own name for it (a tractate, a sefer, a book of Nach). */
@Immutable
public data class TextBook(val collection: TextCollection, val name: String) {
    /** The name its files go by, here and in commentary packs. */
    public val assetName: String get() = name.replace(" ", "_").replace("'", "")

    /** The book's text, relative to the assets root. */
    public val textPath: String get() = "texts/${collection.directory}/$assetName.txt"

    /** The book's section index, relative to the assets root. */
    public val indexPath: String get() = "texts/${collection.directory}/$assetName.idx"
}

// The Bavli by KosherJava's masechta number. Shekalim is the Yerushalmi's text, cut into the Vilna Shas's
// pages (tools/learning-texts/shekalim-bavli-pages.tsv); Kinnim and Middot (Mishnah alone) are null, read
// from the Mishnah (ReadingPlans.kt).
internal val BavliBooks: List<String?> = listOf(
    "Berakhot", "Shabbat", "Eruvin", "Pesachim", "Shekalim", "Yoma", "Sukkah", "Beitzah", "Rosh Hashanah", "Taanit",
    "Megillah", "Moed Katan", "Chagigah", "Yevamot", "Ketubot", "Nedarim", "Nazir", "Sotah", "Gittin", "Kiddushin",
    "Bava Kamma", "Bava Metzia", "Bava Batra", "Sanhedrin", "Makkot", "Shevuot", "Avodah Zarah", "Horayot",
    "Zevachim", "Menachot", "Chullin", "Bekhorot", "Arakhin", "Temurah", "Keritot", "Meilah", null, "Tamid", null,
    "Niddah",
)

/** The Yerushalmi by KosherJava's masechta number. */
internal val YerushalmiBooks: List<String> = listOf(
    "Berakhot", "Peah", "Demai", "Kilayim", "Sheviit", "Terumot", "Maasrot", "Maaser Sheni", "Challah", "Orlah",
    "Bikkurim", "Shabbat", "Eruvin", "Pesachim", "Beitzah", "Rosh Hashanah", "Yoma", "Sukkah", "Taanit", "Shekalim",
    "Megillah", "Chagigah", "Moed Katan", "Yevamot", "Ketubot", "Sotah", "Nedarim", "Nazir", "Gittin", "Kiddushin",
    "Bava Kamma", "Bava Metzia", "Bava Batra", "Shevuot", "Makkot", "Sanhedrin", "Avodah Zarah", "Horayot", "Niddah",
)

/** The one Kitzur book. */
internal val KitzurBook: TextBook = TextBook(TextCollection.Kitzur, "Kitzur Shulchan Arukh")

/** The one Shemirat HaLashon book. */
internal val ShemiratHaLashonBook: TextBook = TextBook(TextCollection.ShemiratHaLashon, "Shemirat HaLashon")
