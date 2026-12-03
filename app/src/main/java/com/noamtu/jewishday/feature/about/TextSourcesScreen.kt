// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.noamtu.jewishday.R
import com.noamtu.jewishday.feature.commentary.CommentaryCredits
import com.noamtu.jewishday.feature.commentary.LearningTextsViewModel
import com.noamtu.jewishday.ui.components.ScreenPaddingValues
import com.noamtu.jewishday.ui.components.ScreenSurface
import com.noamtu.jewishday.ui.components.readableWidth

/**
 * Text sources, opened from About: a line for each text the reader shows and the commentaries built into the app, who
 * it is by and its licence, and the licences' links. The commentaries in the downloads are credited where they are
 * listed (Settings, Learning texts) and in each one's NOTICE.txt.
 */
@Composable
fun TextSourcesScreen(
    modifier: Modifier = Modifier,
    viewModel: LearningTextsViewModel = hiltViewModel(),
) {
    val uriHandler = LocalUriHandler.current
    ScreenSurface(modifier = modifier) {
        LazyColumn(
            modifier = Modifier
                .readableWidth()
                .fillMaxSize(),
            contentPadding = ScreenPaddingValues,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.about_text_sources),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
            }
            item { PoweredBySefaria() }
            listOf(
                R.string.about_texts_independent,
                R.string.about_texts_bavli,
                R.string.about_texts_yerushalmi,
                R.string.about_texts_tanakh,
                R.string.about_texts_mishnah,
                R.string.about_texts_kitzur,
                R.string.about_texts_shemirat_halashon,
                R.string.about_texts_font,
                R.string.about_texts_page_fonts,
                R.string.about_texts_page_margins,
                R.string.about_texts_portal,
                R.string.about_texts_note,
                R.string.about_texts_links,
            ).forEach { line ->
                item { SourceLine(stringResource(line)) }
            }
            item { CommentaryCredits(viewModel.builtIn) }
            Licences.forEach { (label, url) ->
                item {
                    Text(
                        text = "${stringResource(label)}: ${url.removePrefix("https://").removePrefix("www.").trimEnd('/')}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(role = Role.Button) { uriHandler.openUri(url) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceLine(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * Sefaria's "Powered by Sefaria" badge, as Sefaria offers it for open use (developers.sefaria.org, "Copyright and
 * Data Use"): the image unchanged, its light or dark version as the screen is, small.
 */
@Composable
private fun PoweredBySefaria() {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Image(
        painter = painterResource(if (dark) R.drawable.powered_by_sefaria_dark else R.drawable.powered_by_sefaria_light),
        contentDescription = stringResource(R.string.about_powered_by_sefaria),
        modifier = Modifier
            .width(96.dp)
            .aspectRatio(BadgeAspect),
    )
}

// The badge images are 462 × 240.
private const val BadgeAspect = 462f / 240f

private val Licences = listOf(
    R.string.about_texts_license_by_sa to "https://creativecommons.org/licenses/by-sa/4.0/",
    R.string.about_texts_license_by to "https://creativecommons.org/licenses/by/4.0/",
    R.string.about_texts_license_by_nc to "https://creativecommons.org/licenses/by-nc/4.0/",
    R.string.about_texts_license_by_nc_sa to "https://creativecommons.org/licenses/by-nc-sa/2.5/",
    R.string.about_texts_torat_emet_terms to "https://www.toratemetfreeware.com/online/a_rights.html",
)
