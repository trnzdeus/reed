package com.trnzdeus.reed.ui

/** A book's title as shown: the main part, and an optional subtitle in smaller type. */
data class SplitTitle(val title: String, val subtitle: String?)

/** Long EPUB titles often hold a subtitle after a colon ("Dawnshard: From the Stormlight Archive"). */
object BookTitles {
    /** Splits at the first ":" into title + subtitle; leaves the title alone if either part would be empty. */
    fun split(full: String): SplitTitle {
        val i = full.indexOf(':')
        if (i <= 0) return SplitTitle(full.trim(), null)
        val title = full.substring(0, i).trim()
        val subtitle = full.substring(i + 1).trim()
        return if (title.isEmpty() || subtitle.isEmpty()) SplitTitle(full.trim(), null) else SplitTitle(title, subtitle)
    }
}
