// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

// Portal HaDaf HaYomi (daf-yomi.com) is shown as the site itself, live from its server, in the app's own window
// (PortalScreen): the app downloads, keeps and changes nothing of it. Its terms (§8) allow its pages for personal use
// and forbid republishing them; showing a reader the site's own page, unaltered and credited, is the former.

/** Whether [uri] is Portal HaDaf HaYomi's, which the app's window shows; any other address opens outside it. */
internal fun isPortalHaDafYomi(uri: Uri): Boolean {
    val host = uri.host?.lowercase() ?: return false
    return uri.scheme == "https" && (host == "daf-yomi.com" || host.endsWith(".daf-yomi.com"))
}

/** Opens [uri] outside the app, in the phone's browser (or the app that handles it). False when nothing could. */
internal fun Context.openOutside(uri: Uri): Boolean {
    // Only web and mail addresses: an intent: or file: link in a page must not reach other apps through this one.
    if (uri.scheme !in setOf("https", "http", "mailto")) return false
    val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
    return try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
