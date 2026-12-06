// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.developer

import org.junit.Assert.assertEquals
import org.junit.Test

class ShortAddressTest {
    @Test
    fun aGitHubReleaseIsShownByItsTag() {
        assertEquals("texts-3", shortAddress("https://github.com/noamtu123/JewishDay/releases/download/texts-3/"))
        assertEquals("texts-3", shortAddress("https://github.com/noamtu123/JewishDay/releases/download/texts-3"))
    }

    @Test
    fun anyOtherAddressLosesOnlyItsScheme() {
        assertEquals("example.org/packs", shortAddress("https://example.org/packs/"))
    }
}
