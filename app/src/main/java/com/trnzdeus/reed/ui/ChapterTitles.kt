package com.trnzdeus.reed.ui

/** How a chapter's name is shown, the same on every screen (Reader and Player). */
object ChapterTitles {

    /** "10" → [numbered]("10") ("Chapter 10"); anything else as it is, without stray spaces. */
    fun display(raw: String, numbered: (String) -> String): String {
        val title = raw.trim()
        return if (title.isNotEmpty() && title.all(Char::isDigit)) numbered(title) else title
    }
}
