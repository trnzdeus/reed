package com.trnzdeus.reed.book

import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.player.PillText

/** The listening view's sizes and words (Step 42b, design "Audiobook only"); pure, so they're tested on the Mac. */
object ListeningLayout {
    const val MIN_COVER_DP = 96f
    const val MAX_COVER_DP = 264f
    /** Around the group: a little room under the top bar and above the player. */
    const val MARGIN_DP = 24f
    /** Between the cover and the title. */
    const val COVER_GAP_DP = 20f

    /**
     * The cover's height (dp) in [spaceDp], the height between the top bar and the player, when the title and author
     * take [textDp]: whatever is left, kept between 96 and 264 dp (2:3, so 64–176 dp wide).
     */
    fun coverHeightDp(spaceDp: Float, textDp: Float): Float =
        (spaceDp - textDp - COVER_GAP_DP - 2 * MARGIN_DP).coerceIn(MIN_COVER_DP, MAX_COVER_DP)

    /** Where the group (cover + gap + text, [groupDp] tall) starts: centred in the space, never above its top. */
    fun groupTopDp(spaceTopDp: Float, spaceDp: Float, groupDp: Float): Float = spaceTopDp + ((spaceDp - groupDp) / 2f).coerceAtLeast(0f)

    /** An audio bookmark's chapter number and clock: "Ch 03 · 41:26" (shown in mono caps); "41:26" without chapters. */
    fun bookmarkLabel(chapters: List<BookChapter>, positionMs: Long): String {
        val number = BookChapters.indexAt(chapters, positionMs)?.let { PillText.number(chapters, it) }
        return BookmarkText.join(number?.let { "Ch %02d".format(it) }, BookmarkText.clock(positionMs))
    }

    /** The toast: "Bookmarked · Ch 3 · 41:26". */
    fun bookmarkToast(word: String, chapters: List<BookChapter>, positionMs: Long): String {
        val number = BookChapters.indexAt(chapters, positionMs)?.let { PillText.number(chapters, it) }
        return BookmarkText.join(word, number?.let { "Ch $it" }, BookmarkText.clock(positionMs))
    }

    /** The top bar's label: "Chapter 3 · The Dominant Primordial Beast" (just the name when it already says "Chapter"). */
    fun chapterLabel(chapters: List<BookChapter>, positionMs: Long?, numbered: (String) -> String): String {
        val index = (positionMs?.let { BookChapters.indexAt(chapters, it) } ?: 0).takeIf { it in chapters.indices } ?: return ""
        val name = BookChapters.name(chapters[index], index, numbered)
        if (chapters.size == 1) return name
        val number = numbered(PillText.number(chapters, index)?.toString() ?: return name)
        return if (name.startsWith(number, ignoreCase = true) || name.startsWith("chapter", ignoreCase = true)) name else "$number · $name"
    }
}
