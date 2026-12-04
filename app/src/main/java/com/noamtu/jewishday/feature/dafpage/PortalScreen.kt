// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import com.noamtu.jewishday.R
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.hebrewName
import com.noamtu.jewishday.core.dafpage.portalHaDafYomiUrl

// Portal HaDaf HaYomi's "צורת הדף" page of one amud, in a window of the app's own: a slim bar (back, the amud, "open in
// the browser") over the site, live. The window is locked down: no file or content access, no JavaScript bridge to
// the app, no pop-up windows, no mixed content, no third-party cookies; only the site's own pages open in it, every
// other link and every download goes to the browser. The site draws its page with pdf.js and passes visitors through
// a Cloudflare check, both of which need JavaScript and the page's own storage: those, and nothing more.

/** Why the page is not showing: no connection, or another failure to load it. */
private enum class PortalFailure { Offline, Error }

@Composable
fun PortalScreen(page: ShasPage, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val start = remember(page) { portalHaDafYomiUrl(page.tractate, page.amud) }
    // The address shown, kept across a rotation so the window comes back where the reader was.
    var address by rememberSaveable(page) { mutableStateOf(start) }
    var progress by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<PortalFailure?>(null) }
    var siteTitle by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<WebView?>(null) }
    var noBrowser by remember { mutableStateOf(false) }
    // A new WebView after the system stopped the old one's renderer.
    var generation by remember { mutableIntStateOf(0) }

    // Back steps back through the site first, then leaves the window.
    BackHandler(enabled = canGoBack) { view?.goBack() }

    Column(modifier = modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(ImageVector.vectorResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.reader_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                SelectionContainer {
                    Text(
                        // The amud while the window shows it; the site's own title once the reader has moved on in it.
                        text = siteTitle?.takeIf { address != start } ?: page.hebrewName,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                Text(
                    text = stringResource(R.string.dafpage_portal_name),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { noBrowser = (address ?: start)?.let { context.openOutside(it.toUri()) } != true }) {
                Icon(ImageVector.vectorResource(R.drawable.ic_open_in_new), contentDescription = stringResource(R.string.dafpage_open_in_browser))
            }
        }
        if (noBrowser) {
            Text(
                text = stringResource(R.string.dafpage_no_browser),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding()) {
            val url = address
            if (url == null) {
                Message(stringResource(R.string.dafpage_portal_missing))
                return@Box
            }
            key(generation) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { viewContext ->
                        lockedWebView(
                            viewContext,
                            onStarted = { started ->
                                address = started
                                failure = null
                            },
                            onFinished = { canGoBack = it.canGoBack() },
                            onProgress = { progress = it },
                            onTitle = { siteTitle = it },
                            onFailure = { failure = it },
                            onOutside = { uri -> noBrowser = !context.openOutside(uri) },
                            onGone = {
                                view = null
                                failure = PortalFailure.Error
                                generation++
                            },
                        ).also {
                            view = it
                            it.loadUrl(url)
                        }
                    },
                    onRelease = { webView ->
                        (webView.parent as? ViewGroup)?.removeView(webView)
                        webView.destroy()
                    },
                )
            }
            if (progress in 1..99 && failure == null) {
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp))
            }
            failure?.let { reason ->
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Message(
                            stringResource(
                                if (reason == PortalFailure.Offline) R.string.dafpage_portal_offline else R.string.dafpage_portal_error,
                            ),
                        )
                        TextButton(
                            onClick = {
                                failure = null
                                view?.loadUrl(url) ?: generation++
                            },
                        ) {
                            Text(stringResource(R.string.dafpage_portal_retry))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    SelectionContainer {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

// Loading errors that mean the phone has no way to the site.
private val OfflineErrors = setOf(
    WebViewClient.ERROR_HOST_LOOKUP,
    WebViewClient.ERROR_CONNECT,
    WebViewClient.ERROR_TIMEOUT,
    WebViewClient.ERROR_PROXY_AUTHENTICATION,
)

// JavaScript is on because the site cannot show its page without it (pdf.js, Cloudflare's check); nothing of the app
// is exposed to it.
@SuppressLint("SetJavaScriptEnabled")
private fun lockedWebView(
    context: Context,
    onStarted: (String) -> Unit,
    onFinished: (WebView) -> Unit,
    onProgress: (Int) -> Unit,
    onTitle: (String?) -> Unit,
    onFailure: (PortalFailure) -> Unit,
    onOutside: (Uri) -> Unit,
    onGone: () -> Unit,
): WebView = WebView(context).apply {
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(false)
        setGeolocationEnabled(false)
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        mediaPlaybackRequiresUserGesture = true
        safeBrowsingEnabled = true
        builtInZoomControls = true
        displayZoomControls = false
    }
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
    // A file the site offers (a PDF, an audio lesson) is the browser's to download, not the app's.
    setDownloadListener { url, _, _, _, _ -> onOutside(url.toUri()) }
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            // The site's frames (its PDF viewer, Cloudflare's check) load inside its page as they would anywhere.
            if (!request.isForMainFrame) return false
            val uri = request.url
            if (isPortalHaDafYomi(uri) && uri.path?.endsWith(".pdf", ignoreCase = true) != true) return false
            onOutside(uri)
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            onStarted(url)
        }

        override fun onPageFinished(view: WebView, url: String) {
            onFinished(view)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) onFailure(if (error.errorCode in OfflineErrors) PortalFailure.Offline else PortalFailure.Error)
        }

        // The system may stop a WebView's renderer to free memory: the window starts a new one rather than the app
        // going down with it.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onGone()
            return true
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            onProgress(newProgress)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            onTitle(title)
        }
    }
}
