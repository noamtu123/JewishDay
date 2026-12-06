// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.verbatim
import java.text.Collator
import java.util.Locale

/** A pack's name in the app's language, as the manifest gives it. */
val CommentaryPack.nameText: UiText
    get() = CalendarText.CommentaryName(this).asUiText()

// The commentaries most learned with each text, in this order, at the head of its list; the rest follow by name.
private val Featured: List<String> = listOf(
    "bavli-rashi", "bavli-tosafot", "bavli-steinsaltz", "bavli-chidushei-halachot", "bavli-chidushei-agadot", "bavli-rashba",
    "bavli-ritva", "bavli-chiddushei-ramban", "bavli-ran", "bavli-rashbam", "bavli-rabbeinu-chananel", "bavli-rabbeinu-gershom",
    "bavli-rif", "bavli-rosh", "bavli-penei-yehoshua", "bavli-rashash",
    "yerushalmi-penei-moshe", "yerushalmi-korban-haedah", "yerushalmi-ohr-layesharim", "yerushalmi-sheyarei-korban",
    "yerushalmi-mareh-hapanim",
    "mishnah-bartenura", "mishnah-tosafot-yom-tov", "mishnah-rambam", "mishnah-yachin", "mishnah-boaz", "mishnah-melekhet-shelomoh",
    "mishnah-mishnat-eretz-yisrael", "mishnah-wikisource-biur",
    "rambam-kessef-mishneh", "rambam-maggid-mishneh", "rambam-raavad", "rambam-lechem-mishneh", "rambam-mishneh-lamelech",
    "rambam-migdal-oz", "rambam-ohr-sameach", "rambam-steinsaltz-introductions",
    "tanakh-rashi", "tanakh-metzudat-david", "tanakh-metzudat-zion", "tanakh-radak", "tanakh-malbim", "tanakh-ibn-ezra",
    "tanakh-ralbag", "tanakh-miqra-mevoar", "tanakh-wikisource-biur",
)
private val FeaturedRank: Map<String, Int> = Featured.withIndex().associate { (index, id) -> id to index }

/**
 * [packs] as a list shows them: the most-learned ones first, in their usual order, then the rest by [name] (each
 * pack's name as shown, in the app's language), as [locale] sorts.
 */
fun <T> orderedPacks(packs: List<T>, pack: (T) -> CommentaryPack, name: (T) -> String, locale: Locale): List<T> {
    val collator = Collator.getInstance(locale)
    return packs.sortedWith(
        compareBy<T> { FeaturedRank[pack(it).id] ?: Int.MAX_VALUE }.thenComparator { a, b -> collator.compare(name(a), name(b)) },
    )
}

@get:StringRes
val CommentaryCorpus.title: Int
    get() = when (this) {
        CommentaryCorpus.Bavli -> R.string.commentary_corpus_bavli
        CommentaryCorpus.Yerushalmi -> R.string.commentary_corpus_yerushalmi
        CommentaryCorpus.Mishnah -> R.string.commentary_corpus_mishnah
        CommentaryCorpus.Rambam -> R.string.commentary_corpus_rambam
        CommentaryCorpus.Tanakh -> R.string.commentary_corpus_tanakh
    }

@get:StringRes
val PackFailure.message: Int
    get() = when (this) {
        PackFailure.Network -> R.string.learning_texts_failed_network
        PackFailure.Checksum -> R.string.learning_texts_failed_checksum
        PackFailure.Storage -> R.string.learning_texts_failed_storage
    }

/** A size the way the phone writes sizes ("5.3 MB"). */
@Composable
fun sizeText(bytes: Long): UiText = verbatim(Formatter.formatShortFileSize(LocalContext.current, bytes))
