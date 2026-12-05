package com.noamtu.jewishday.core.dafpage

/**
 * The page's own paper and ink, as ARGB: black on pure white, in every theme, by day and by night, as a printed daf
 * is. Its frames, rules and ornaments are in the same black. Nothing of the app's theme is drawn on the page.
 */
public object DafPaper {
    /** Pure white paper. */
    public const val Paper: Int = 0xFFFFFFFF.toInt()

    /** Black ink. */
    public const val Ink: Int = 0xFF000000.toInt()
}
