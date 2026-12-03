// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.about

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.i18n.CalendarText
import com.noamtu.jewishday.core.reader.CommentaryCorpus
import com.noamtu.jewishday.feature.commentary.GroupHeader
import com.noamtu.jewishday.feature.commentary.LearningTextsViewModel
import com.noamtu.jewishday.feature.commentary.nameText
import com.noamtu.jewishday.feature.commentary.orderedPacks
import com.noamtu.jewishday.feature.commentary.title
import com.noamtu.jewishday.i18n.AppLocales
import com.noamtu.jewishday.i18n.ProvideLanguage
import com.noamtu.jewishday.i18n.asUiText
import com.noamtu.jewishday.i18n.resolve
import com.noamtu.jewishday.i18n.uiText
import com.noamtu.jewishday.i18n.verbatim
import com.noamtu.jewishday.ui.components.InfoCard
import com.noamtu.jewishday.ui.components.ScreenPaddingValues
import com.noamtu.jewishday.ui.components.ScreenSurface
import com.noamtu.jewishday.ui.components.readableWidth

private const val GithubUrl = "https://github.com/noamtu123/JewishDay"
private const val ContactEmail = "jewishdayapp@gmail.com"
private const val TapsToUnlockDeveloperMode = 7
private const val CcBySaUrl = "https://creativecommons.org/licenses/by-sa/4.0/"
private const val CcByUrl = "https://creativecommons.org/licenses/by/4.0/"
private const val CcByNcUrl = "https://creativecommons.org/licenses/by-nc/4.0/"
private const val CcByNcSaUrl = "https://creativecommons.org/licenses/by-nc-sa/2.5/"
private const val ToratEmetTermsUrl = "https://www.toratemetfreeware.com/online/a_rights.html"

@Composable
fun AboutScreen(
    modifier: Modifier = Modifier,
    onOpenDeveloperTools: () -> Unit = {},
    viewModel: AboutViewModel = hiltViewModel(),
) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val developerModeUnlocked by viewModel.developerModeUnlocked.collectAsStateWithLifecycle()
    val aboutInEnglish by viewModel.aboutInEnglish.collectAsStateWithLifecycle()
    val displayedVersion by viewModel.displayedVersion.collectAsStateWithLifecycle()

    // Hidden unlock: tap the version number 7x (like Android's Developer Options).
    val tapState = remember { VersionTapState() }

    // Developer override: force this page (and its layout direction) to English even when the rest
    // of the app is in another language. Off, it renders in the app's language as usual.
    InEnglishIf(aboutInEnglish) {
    ScreenSurface(modifier = modifier) {
        LazyColumn(
            modifier = Modifier
                .readableWidth()
                .fillMaxSize(),
            contentPadding = ScreenPaddingValues,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                AboutHeader(
                    version = displayedVersion,
                    onVersionTap = {
                        if (!developerModeUnlocked && tapState.registerTap()) {
                            viewModel.unlockDeveloperMode()
                            Toast.makeText(context, "Developer mode unlocked", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
            item {
                InfoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.about_body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                InfoCard(modifier = Modifier.fillMaxWidth()) {
                    AboutLinkRow(
                        label = stringResource(R.string.about_github),
                        value = "github.com/noamtu123/JewishDay",
                        onClick = { uriHandler.openUri(GithubUrl) },
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    AboutLinkRow(
                        label = stringResource(R.string.about_email),
                        value = ContactEmail,
                        onClick = { uriHandler.openUri("mailto:$ContactEmail") },
                    )
                }
            }
            item {
                TextCreditsCard(onOpen = uriHandler::openUri)
            }
            item {
                CommentaryCreditsCard()
            }
            if (developerModeUnlocked) {
                item {
                    InfoCard(modifier = Modifier.fillMaxWidth()) {
                        AboutLinkRow(
                            label = "Developer tools",
                            value = "Override date, time and location for testing",
                            onClick = onOpenDeveloperTools,
                        )
                    }
                }
            }
        }
    }
    }
}

/** Counts rapid taps on the version line; a slow tap resets the run. */
private class VersionTapState {
    private var count = 0
    private var lastTapMs = 0L

    /** Returns true when this tap completes the unlock sequence. */
    fun registerTap(): Boolean {
        val now = System.currentTimeMillis()
        count = if (now - lastTapMs <= TapWindowMs) count + 1 else 1
        lastTapMs = now
        return count >= TapsToUnlockDeveloperMode
    }

    private companion object {
        const val TapWindowMs = 2_000L
    }
}

@Composable
private fun AboutHeader(
    version: String,
    onVersionTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.about_tagline),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            modifier = Modifier.clickable(onClick = onVersionTap),
            text = stringResource(R.string.about_version, version),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AboutLinkRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * Who the learning reader's texts are by and under which licence: CC BY-SA asks for the authors, the
 * licence with a link, and a word that the text was changed; CC BY the same less the share-alike.
 */
@Composable
private fun TextCreditsCard(onOpen: (String) -> Unit) {
    InfoCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.about_texts_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(12.dp))
        PoweredBySefaria()
        listOf(
            R.string.about_texts_independent,
            R.string.about_texts_bavli,
            R.string.about_texts_yerushalmi,
            R.string.about_texts_tanakh,
            R.string.about_texts_mishnah,
            R.string.about_texts_kitzur,
            R.string.about_texts_shemirat_halashon,
            R.string.about_texts_note,
            R.string.about_texts_links,
            R.string.about_texts_font,
        ).forEach { line ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(line),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
        AboutLinkRow(
            label = stringResource(R.string.about_texts_license_by_sa),
            value = "creativecommons.org/licenses/by-sa/4.0",
            onClick = { onOpen(CcBySaUrl) },
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
        AboutLinkRow(
            label = stringResource(R.string.about_texts_license_by),
            value = "creativecommons.org/licenses/by/4.0",
            onClick = { onOpen(CcByUrl) },
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
        AboutLinkRow(
            label = stringResource(R.string.about_texts_license_by_nc),
            value = "creativecommons.org/licenses/by-nc/4.0",
            onClick = { onOpen(CcByNcUrl) },
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
        AboutLinkRow(
            label = stringResource(R.string.about_texts_license_by_nc_sa),
            value = "creativecommons.org/licenses/by-nc-sa/2.5",
            onClick = { onOpen(CcByNcSaUrl) },
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
        AboutLinkRow(
            label = stringResource(R.string.about_texts_torat_emet_terms),
            value = "toratemetfreeware.com",
            onClick = { onOpen(ToratEmetTermsUrl) },
        )
    }
}

/**
 * Sefaria's "Powered by Sefaria" badge, as Sefaria offers it for open use (developers.sefaria.org, "Copyright and
 * Data Use"): the image unchanged, its light or dark version as the screen is.
 */
@Composable
private fun PoweredBySefaria() {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Image(
        painter = painterResource(if (dark) R.drawable.powered_by_sefaria_dark else R.drawable.powered_by_sefaria_light),
        contentDescription = stringResource(R.string.about_powered_by_sefaria),
        modifier = Modifier
            .width(154.dp)
            .aspectRatio(BadgeAspect),
    )
}

// The badge images are 462 × 240.
private const val BadgeAspect = 462f / 240f

/** Who each downloadable commentary is by, the edition it comes in, and its licence, whether downloaded or not. */
@Composable
private fun CommentaryCreditsCard(viewModel: LearningTextsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    InfoCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.about_commentary_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        // One group per body of text, closed until opened: there are a great many.
        var open by rememberSaveable { mutableStateOf(emptySet<String>()) }
        val locale = AppLocales.displayLocale(LocalConfiguration.current)
        CommentaryCorpus.entries.forEach { corpus ->
            val rows = state.rows.filter { it.pack.corpus == corpus }
            if (rows.isEmpty()) return@forEach
            GroupHeader(
                title = stringResource(corpus.title),
                subtitle = pluralStringResource(R.plurals.learning_texts_count, rows.size, rows.size),
                expanded = corpus.id in open,
                onToggle = { open = if (corpus.id in open) open - corpus.id else open + corpus.id },
            )
            if (corpus.id in open) {
                val names = rows.associate { it.pack.id to it.pack.nameText.resolve() }
                orderedPacks(rows, { it.pack }, { names.getValue(it.pack.id) }, locale).forEach { row ->
                    Text(
                        text = uiText(R.string.about_commentary_credit, row.pack.nameText, CalendarText.CommentaryCredit(row.pack).asUiText(), verbatim(row.pack.licence)).resolve(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun InEnglishIf(english: Boolean, content: @Composable () -> Unit) {
    if (english) ProvideLanguage("en", content) else content()
}
