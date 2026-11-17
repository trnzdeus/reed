package com.trnzdeus.reed.player

import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.formatTime
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.library.AudioFacts
import com.trnzdeus.reed.library.LibraryModel

/** The player pill's words and numbers (pure, tested on the Mac). */
object PillText {
    private val NUMBER = Regex("\\d+")

    /** "Ch 18": the number in the chapter's name, else its place in the list; null without chapters. */
    fun chapterShort(chapters: List<BookChapter>, positionMs: Long): String? {
        val index = BookChapters.indexAt(chapters, positionMs) ?: return null
        return "Ch ${number(chapters, index)}"
    }

    /** "CHAPTER 18 OF 26" (the eyebrow over the chapter's name in the open sheet). */
    fun eyebrow(chapters: List<BookChapter>, index: Int): String = "CHAPTER ${number(chapters, index)} OF ${chapters.count(::hasAudio)}"

    /**
     * A short label for a place in the book ("Ch 03"): the chapter's number when its name has one; else its name
     * ("Prologue", "Epilogue"), so a chapter without a number isn't labelled with its place in the list.
     */
    fun chapterLabel(chapters: List<BookChapter>, index: Int, numbered: (Int) -> String): String {
        val c = chapters[index]
        val number = listOfNotNull(c.epubTitle, c.audioTitle).firstNotNullOfOrNull { NUMBER.find(it)?.value?.toIntOrNull() }
        return if (number != null) numbered(number) else (c.epubTitle ?: c.audioTitle)?.trim()?.takeIf { it.isNotEmpty() } ?: numbered(place(chapters, index))
    }

    /** A chapter's number as the pill shows it: the number in its name ("Chapter 18" → 18), else its place in the list. */
    fun number(chapters: List<BookChapter>, index: Int): Int {
        val c = chapters[index]
        return listOfNotNull(c.epubTitle, c.audioTitle).firstNotNullOfOrNull { NUMBER.find(it)?.value?.toIntOrNull() } ?: place(chapters, index)
    }

    /**
     * A chapter's place in the list, not counting empty ones (Step 39c: a one-file book whose intro runs straight into
     * chapter 1 gets opening credits of no length; its first chapter is still "Chapter 1").
     */
    private fun place(chapters: List<BookChapter>, index: Int): Int = chapters.take(index + 1).count(::hasAudio).coerceAtLeast(1)

    private fun hasAudio(c: BookChapter) = c.endMs > c.startMs

    /** "0:41": real time left in the chapter at [speed] (CLAUDE.md: divided by the speed); null without a chapter. */
    fun chapterLeft(chapters: List<BookChapter>, positionMs: Long, speed: Float): String? =
        BookChapters.timeLeftMs(chapters, positionMs, speed)?.let(::formatTime)

    /** The whole book's progress as "80%" (rounded down, like the Library), from the position and length. */
    fun percent(positionMs: Long, durationMs: Long?): String =
        LibraryModel.percent(fraction(positionMs, durationMs))

    fun fraction(positionMs: Long, durationMs: Long?): Float =
        if (durationMs == null || durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

    /** Where [positionMs] is inside its chapter (0–1), for the scrubber; the whole book without chapters. */
    fun chapterFraction(chapters: List<BookChapter>, positionMs: Long, durationMs: Long?): Float {
        val index = BookChapters.indexAt(chapters, positionMs) ?: return fraction(positionMs, durationMs)
        val c = chapters[index]
        val length = (c.endMs - c.startMs).takeIf { it > 0 } ?: return 0f
        return ((positionMs - c.startMs).toFloat() / length).coerceIn(0f, 1f)
    }

    /** The audio position for [fraction] of the way through the chapter at [positionMs] (scrubbing). */
    fun positionInChapter(chapters: List<BookChapter>, positionMs: Long, durationMs: Long?, fraction: Float): Long? {
        val f = fraction.coerceIn(0f, 1f)
        val index = BookChapters.indexAt(chapters, positionMs)
        if (index == null) return durationMs?.let { (it * f).toLong() }
        val c = chapters[index]
        return c.startMs + ((c.endMs - c.startMs) * f).toLong()
    }

    /**
     * The pill's numbers for a book the player doesn't have loaded: where it is in its audio (the listening position or
     * the bookmark's place, as the Library works it out), its chapter, the time left in that chapter, and the book's %.
     */
    fun pillBook(book: Book, facts: AudioFacts?): PillBook {
        val progress = LibraryModel.realProgress(book, facts)
        val position = facts?.let { LibraryModel.audioPosition(book, it, progress) }
        val chapters = facts?.chapters.orEmpty()
        return PillBook(
            book = book,
            chapterShort = position?.let { chapterShort(chapters, it) },
            timeLeft = position?.let { chapterLeft(chapters, it, book.speed) },
            percent = LibraryModel.percent(progress),
            progress = progress,
            positionMs = position,
        )
    }
}
