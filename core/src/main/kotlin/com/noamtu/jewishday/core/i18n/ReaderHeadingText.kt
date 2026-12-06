// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.i18n

import com.kosherjava.zmanim.hebrewcalendar.Daf
import com.noamtu.jewishday.core.model.MishnahTractates
import com.noamtu.jewishday.core.model.MishnehTorahBooks
import com.noamtu.jewishday.core.reader.BavliBooks
import com.noamtu.jewishday.core.reader.TextBook
import com.noamtu.jewishday.core.reader.TextCollection
import com.noamtu.jewishday.core.reader.TextHeading
import com.noamtu.jewishday.core.reader.YerushalmiBooks

// The learning reader's headings: "דף ב׳ ע״א" / "Daf 2a", "פרק ג׳ הלכה ב׳" / "Chapter 3, Halacha 2",
// "סימן י״ב — דיני …" / "Siman 12 — דיני …" (a siman's title is the edition's own Hebrew).

private val Amud = Regex("^(\\d+)([ab])$")

internal fun hebrewReaderHeading(heading: TextHeading): String = when (heading) {
    is TextHeading.Book -> hebrewBookName(heading.book)
    is TextHeading.Page -> hebrewAmud(heading.page)
    is TextHeading.Perek -> "פרק ${heading.name}"
    is TextHeading.Section -> when (heading.collection) {
        TextCollection.Bavli -> hebrewAmud(heading.key)
        TextCollection.Yerushalmi -> heading.key.split(':').let { (chapter, halacha) ->
            "פרק ${hebrewNumber(chapter.toInt())} הלכה ${hebrewNumber(halacha.toInt())}"
        }
        TextCollection.Kitzur -> "סימן ${hebrewNumber(heading.key.toInt())}" + heading.title?.let { " — $it" }.orEmpty()
        TextCollection.Mishnah, TextCollection.Rambam, TextCollection.Tanakh -> "פרק ${hebrewNumber(heading.key.toInt())}"
        TextCollection.ShemiratHaLashon -> shemiratHeading(heading.key, HebrewShemiratParts) { "פרק ${hebrewNumber(it)}" }
    }
}

internal fun englishReaderHeading(heading: TextHeading): String = when (heading) {
    is TextHeading.Book -> heading.book.name
    is TextHeading.Page -> "Daf ${heading.page}"
    is TextHeading.Perek -> "Perek ${heading.name}"
    is TextHeading.Section -> when (heading.collection) {
        TextCollection.Bavli -> "Daf ${heading.key}"
        TextCollection.Yerushalmi -> heading.key.split(':').let { (chapter, halacha) -> "Chapter $chapter, Halacha $halacha" }
        TextCollection.Kitzur -> "Siman ${heading.key}" + heading.title?.let { " — $it" }.orEmpty()
        TextCollection.Mishnah, TextCollection.Rambam, TextCollection.Tanakh -> "Chapter ${heading.key}"
        TextCollection.ShemiratHaLashon -> shemiratHeading(heading.key, EnglishShemiratParts) { "Chapter $it" }
    }
}

// Shemirat HaLashon's sections, "1.H", "1.Z.3", "2.C.19": its gate or part, then the chapter.
private val HebrewShemiratParts = mapOf("H" to "הקדמה", "Z" to "שער הזכירה", "V" to "שער התבונה", "T" to "שער התורה", "E" to "חתימת הספר")
private val EnglishShemiratParts = mapOf(
    "H" to "Introduction", "Z" to "The Gate of Remembering", "V" to "The Gate of Discerning", "T" to "The Gate of Torah", "E" to "Epilogue",
)

private fun shemiratHeading(key: String, parts: Map<String, String>, chapter: (Int) -> String): String {
    val pieces = key.split('.')
    val part = parts[pieces.getOrNull(1)]
    val number = pieces.getOrNull(2)?.toIntOrNull()?.let(chapter)
    return listOfNotNull(part, number).joinToString(", ")
}

/** "2a" → "דף ב׳ ע״א". */
private fun hebrewAmud(amud: String): String {
    val match = Amud.find(amud) ?: return amud
    val (daf, side) = match.destructured
    return "דף ${hebrewNumber(daf.toInt())} ${if (side == "a") "ע״א" else "ע״ב"}"
}

private fun hebrewBookName(book: TextBook): String = when (book.collection) {
    TextCollection.Bavli -> BavliBooks.indexOf(book.name).takeIf { it >= 0 }?.let { Daf(it, 2).masechta }
    TextCollection.Yerushalmi -> YerushalmiBooks.indexOf(book.name).takeIf { it >= 0 }?.let { Daf(it, 1).yerushalmiMasechta }
    TextCollection.Mishnah -> MishnahTractates.firstOrNull { it.english == book.name }?.hebrew
    TextCollection.Rambam -> MishnehTorahBooks.firstOrNull { it.english == book.name }?.hebrew
    TextCollection.Tanakh -> TanakhBookNames[book.name]
    TextCollection.Kitzur -> "קיצור שולחן ערוך"
    TextCollection.ShemiratHaLashon -> "שמירת הלשון"
} ?: book.name
