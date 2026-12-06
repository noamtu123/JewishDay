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

    /** Under chosen words: a light grey, so the page stays black on white. */
    public const val Chosen: Int = 0xFFE0E0E0.toInt()

    /** A chosen stretch's handles: a mid grey. */
    public const val Handle: Int = 0xFF707070.toInt()
}
