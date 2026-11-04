package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.ui.ChapterTitles

/** Small pure helpers for a book's audio chapters (tested on the Mac). */
object BookChapters {

    /** The chapter playing at [positionMs] (whole-book audio time), or null before the first one / without chapters. */
    fun indexAt(chapters: List<BookChapter>, positionMs: Long): Int? =
        chapters.indexOfLast { it.startMs <= positionMs }.takeIf { it >= 0 }

    /**
     * The name to show: the book's own name for it if matched ("Chapter One"), else the audio's ("Opening Credits");
     * a bare number like "7" (from either) becomes [numbered]("7") ("Chapter 7"); no name at all → its position.
     */
    fun name(chapter: BookChapter, index: Int, numbered: (String) -> String): String =
        (chapter.epubTitle?.takeIf { it.isNotBlank() } ?: chapter.audioTitle?.takeIf { it.isNotBlank() })
            ?.let { ChapterTitles.display(it, numbered) }
            ?: numbered("${index + 1}")

    /** Real time left in the chapter at [speed], or null without a current chapter. */
    fun timeLeftMs(chapters: List<BookChapter>, positionMs: Long, speed: Float): Long? =
        indexAt(chapters, positionMs)?.let { Speed.realTimeMs(chapters[it].endMs - positionMs, speed) }
}
