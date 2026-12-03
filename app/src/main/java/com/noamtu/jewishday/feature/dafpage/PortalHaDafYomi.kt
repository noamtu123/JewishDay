// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.dafpage

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.portalHaDafYomiUrl

// Portal HaDaf HaYomi (daf-yomi.com) did not allow its page images to be shown here, so the app only links to its own
// "צורת הדף" page of an amud, opened as the site itself: nothing of it is downloaded, kept or shown by the app.

// The Custom Tabs protocol's own extras (androidx.browser's CustomTabsIntent sets these): a VIEW intent carrying a
// session extra, even an empty one, asks a browser that supports it to open the page in a tab over the app, which
// Back closes. A browser without Custom Tabs opens it as any link. No library needed for this much.
private const val ExtraSession = "android.support.customtabs.extra.SESSION"
private const val ExtraShareState = "androidx.browser.customtabs.extra.SHARE_STATE"
private const val ShareStateOn = 1

/** Opens [page]'s "צורת הדף" page on Portal HaDaf HaYomi in a browser tab over the app. False when nothing could. */
fun Context.openPortalHaDafYomi(page: ShasPage): Boolean {
    val url = portalHaDafYomiUrl(page.tractate, page.amud) ?: return false
    val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
        putExtras(Bundle().apply { putBinder(ExtraSession, null) })
        putExtra(ExtraShareState, ShareStateOn)
    }
    return try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
