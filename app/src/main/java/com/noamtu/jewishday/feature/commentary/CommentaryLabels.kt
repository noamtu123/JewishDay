// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.commentary

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.core.reader.CommentaryPack
import com.noamtu.jewishday.i18n.UiText
import com.noamtu.jewishday.i18n.uiText
import com.noamtu.jewishday.i18n.verbatim

/** A pack's name in the app's language; a pack this build does not know yet goes by the manifest's English name. */
val CommentaryPack.nameText: UiText
    get() = PackNames[id]?.let { uiText(it) } ?: verbatim(nameEn)

private val PackNames: Map<String, Int> = mapOf(
    "bavli-rashi" to R.string.commentary_pack_bavli_rashi,
    "bavli-tosafot" to R.string.commentary_pack_bavli_tosafot,
    "bavli-mefaresh-tamid" to R.string.commentary_pack_bavli_mefaresh_tamid,
    "bavli-steinsaltz" to R.string.commentary_pack_bavli_steinsaltz,
    "yerushalmi-penei-moshe" to R.string.commentary_pack_yerushalmi_penei_moshe,
    "yerushalmi-korban-haedah" to R.string.commentary_pack_yerushalmi_korban_haedah,
    "yerushalmi-sheyarei-korban" to R.string.commentary_pack_yerushalmi_sheyarei_korban,
    "yerushalmi-mareh-hapanim" to R.string.commentary_pack_yerushalmi_mareh_hapanim,
    "yerushalmi-ohr-layesharim" to R.string.commentary_pack_yerushalmi_ohr_layesharim,
    "mishnah-bartenura" to R.string.commentary_pack_mishnah_bartenura,
    "mishnah-tosafot-yom-tov" to R.string.commentary_pack_mishnah_tosafot_yom_tov,
    "mishnah-mishnat-eretz-yisrael" to R.string.commentary_pack_mishnah_mishnat_eretz_yisrael,
    "mishnah-mishnat-eretz-yisrael-avot" to R.string.commentary_pack_mishnah_mishnat_eretz_yisrael_avot,
    "mishnah-shinan-avot" to R.string.commentary_pack_mishnah_shinan_avot,
    "mishnah-wikisource-biur" to R.string.commentary_pack_mishnah_wikisource_biur,
    "rambam-kessef-mishneh" to R.string.commentary_pack_rambam_kessef_mishneh,
    "rambam-maggid-mishneh" to R.string.commentary_pack_rambam_maggid_mishneh,
    "rambam-lechem-mishneh" to R.string.commentary_pack_rambam_lechem_mishneh,
    "rambam-raavad" to R.string.commentary_pack_rambam_raavad,
    "rambam-migdal-oz" to R.string.commentary_pack_rambam_migdal_oz,
    "rambam-mishneh-lamelech" to R.string.commentary_pack_rambam_mishneh_lamelech,
    "rambam-maaseh-rokeach" to R.string.commentary_pack_rambam_maaseh_rokeach,
    "rambam-kiryat-sefer" to R.string.commentary_pack_rambam_kiryat_sefer,
    "rambam-steinsaltz-introductions" to R.string.commentary_pack_rambam_steinsaltz_introductions,
    "tanakh-rashi" to R.string.commentary_pack_tanakh_rashi,
    "tanakh-metzudat-david" to R.string.commentary_pack_tanakh_metzudat_david,
    "tanakh-metzudat-zion" to R.string.commentary_pack_tanakh_metzudat_zion,
    "tanakh-miqra-mevoar" to R.string.commentary_pack_tanakh_miqra_mevoar,
    "tanakh-wikisource-biur" to R.string.commentary_pack_tanakh_wikisource_biur,
    "tanakh-gordon" to R.string.commentary_pack_tanakh_gordon,
)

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
