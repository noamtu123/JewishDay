// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.about

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.feature.commentary.LearningTextsViewModel
import com.noamtu.jewishday.feature.commentary.licenceText
import com.noamtu.jewishday.feature.commentary.nameText
import com.noamtu.jewishday.feature.commentary.orderedPacks
import com.noamtu.jewishday.feature.commentary.title
import com.noamtu.jewishday.i18n.AppLocales
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.ui.components.ScreenPaddingValues
import com.noamtu.jewishday.ui.components.ScreenSurface
import com.noamtu.jewishday.ui.components.readableWidth

/**
 * Text sources, opened from About: Sefaria's badge and a line on where the texts come from, then a short entry for each
 * text the reader shows and each commentary built into the app — its name, then its edition and its licence, the
 * licence a link. All of it selectable. A downloaded commentary is credited where it is listed (Commentaries, a tap on
 * its row) and in its NOTICE.txt.
 */
@Composable
fun TextSourcesScreen(
    modifier: Modifier = Modifier,
    viewModel: LearningTextsViewModel = hiltViewModel(),
) {
    val names = viewModel.builtIn.associate { it.id to it.nameText.resolve() }
    val commentaries = orderedPacks(viewModel.builtIn, { it }, { names.getValue(it.id) }, AppLocales.displayLocale(LocalConfiguration.current))
    ScreenSurface(modifier = modifier) {
        SelectionContainer {
            LazyColumn(
                modifier = Modifier
                    .readableWidth()
                    .fillMaxSize(),
                contentPadding = ScreenPaddingValues,
            ) {
                item {
                    Text(
                        text = stringResource(R.string.about_text_sources),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    PoweredBySefaria(Modifier.padding(top = 16.dp, bottom = 8.dp))
                    Text(
                        text = stringResource(R.string.about_texts_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item { SectionHeading(R.string.about_texts_section_texts) }
                items(Sources) { source ->
                    Entry(
                        name = stringResource(source.name),
                        detail = stringResource(source.detail),
                        licence = source.licence ?: stringResource(R.string.about_licence_public_domain),
                        licenceUrl = source.url,
                        terms = source.terms,
                    )
                }
                item { SectionHeading(R.string.about_texts_section_commentaries) }
                items(commentaries, key = { it.id }) { pack ->
                    Entry(
                        name = names.getValue(pack.id),
                        detail = CalendarText.CommentaryCredit(pack).asUiText().resolve(),
                        licence = licenceText(pack),
                        licenceUrl = pack.licenceUrl.ifBlank { null },
                    )
                }
                // The experimental page view's own sources, and the site it opens.
                item { SectionHeading(R.string.about_texts_section_page_view) }
                items(PageViewSources) { source ->
                    Entry(
                        name = stringResource(source.name),
                        detail = stringResource(source.detail),
                        licence = source.licence ?: stringResource(R.string.about_licence_public_domain),
                        licenceUrl = source.url,
                    )
                }
                item {
                    Entry(
                        name = stringResource(R.string.dafpage_portal_name),
                        detail = stringResource(R.string.about_texts_portal_detail),
                        licence = stringResource(R.string.about_texts_portal_terms),
                        licenceUrl = PortalTerms,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(@StringRes text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(top = 28.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

/** A source: its name, and under it its edition and licence, the licence (and any terms) a link. */
@Composable
private fun Entry(name: String, detail: String, licence: String, licenceUrl: String?, terms: String? = null) {
    val links = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary))
    val termsLabel = stringResource(R.string.about_texts_terms)
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(
            text = buildAnnotatedString {
                append(detail)
                append(Separator)
                link(licence, licenceUrl, links)
                if (terms != null) {
                    append(Separator)
                    link(termsLabel, terms, links)
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun AnnotatedString.Builder.link(text: String, url: String?, styles: TextLinkStyles) {
    if (url == null) append(text) else withLink(LinkAnnotation.Url(url, styles)) { append(text) }
}

/**
 * Sefaria's "Powered by Sefaria" badge, as Sefaria offers it for open use (developers.sefaria.org, "Copyright and
 * Data Use"): the image unchanged, its light or dark version as the screen is, small, and a link to Sefaria.
 */
@Composable
private fun PoweredBySefaria(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Image(
        painter = painterResource(if (dark) R.drawable.powered_by_sefaria_dark else R.drawable.powered_by_sefaria_light),
        contentDescription = stringResource(R.string.about_powered_by_sefaria),
        modifier = modifier
            .width(88.dp)
            .aspectRatio(BadgeAspect)
            .clickable(role = Role.Button) { uriHandler.openUri(SefariaUrl) },
    )
}

/** A text the reader shows: its [name], its [detail] (edition, editor), its [licence] (null: public domain). */
private class Source(
    @StringRes val name: Int,
    @StringRes val detail: Int,
    val licence: String?,
    val url: String?,
    val terms: String? = null,
)

// The badge images are 462 × 240.
private const val BadgeAspect = 462f / 240f
private const val SefariaUrl = "https://www.sefaria.org"
private const val Separator = " · "

private const val ByNc = "https://creativecommons.org/licenses/by-nc/4.0/"
private const val By = "https://creativecommons.org/licenses/by/4.0/"
private const val BySa = "https://creativecommons.org/licenses/by-sa/4.0/"
private const val ByNcSa = "https://creativecommons.org/licenses/by-nc-sa/2.5/"
private const val ToratEmetTerms = "https://www.toratemetfreeware.com/online/a_rights.html"

private val Sources = listOf(
    Source(CommentaryCorpus.Bavli.title, R.string.about_texts_bavli, "CC BY-NC", ByNc),
    Source(CommentaryCorpus.Yerushalmi.title, R.string.about_texts_yerushalmi, "CC BY", By),
    Source(CommentaryCorpus.Mishnah.title, R.string.about_texts_mishnah, null, null),
    Source(CommentaryCorpus.Tanakh.title, R.string.about_texts_tanakh, "CC BY-SA", BySa),
    Source(CommentaryCorpus.Rambam.title, R.string.about_texts_torat_emet, "CC BY-NC-SA 2.5", ByNcSa, ToratEmetTerms),
    Source(R.string.learning_shemirat_halashon, R.string.about_texts_torat_emet, "CC BY-NC-SA 2.5", ByNcSa, ToratEmetTerms),
    Source(R.string.learning_kitzur, R.string.about_texts_kitzur, null, null),
    Source(R.string.about_texts_wikisource, R.string.about_texts_wikisource_detail, "CC BY-SA 4.0", BySa),
    Source(R.string.about_texts_links, R.string.about_texts_links_detail, "CC BY 4.0", By),
    Source(R.string.about_texts_font, R.string.about_texts_font_detail, "SIL OFL 1.1", "https://openfontlicense.org"),
)

private const val PortalTerms = "https://www.daf-yomi.com/content.aspx?pageid=18"

private val PageViewSources = listOf(
    Source(R.string.about_texts_page_gemara, R.string.about_texts_page_gemara_detail, "CC BY-SA 4.0", BySa),
    Source(R.string.about_texts_page_margins, R.string.about_texts_page_margins_detail, "CC BY-NC", ByNc),
    Source(R.string.about_texts_page_square_font, R.string.about_texts_page_square_font_detail, "GPL 2.0", "https://www.gnu.org/licenses/old-licenses/gpl-2.0.html"),
    Source(R.string.about_texts_page_fonts, R.string.about_texts_page_fonts_detail, "SIL OFL 1.1", "https://openfontlicense.org"),
)
