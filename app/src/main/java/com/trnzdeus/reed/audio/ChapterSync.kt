package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.epub.SentenceId

/**
 * Chapter-level sync: the link between a page of the book (its spine index) and an audio chapter.
 * Pure, so it's tested on the Mac.
 */
object ChapterSync {

    /**
     * The audio chapter for the page you're reading: the matched chapter that starts at or before that page (so the later
     * files of a chapter split over several files still count as that chapter). Before the first narrated page
     * (cover, title page) → the start of the audio. Null without chapters, and for pages after the audio stops
     * covering the book ([hasAudio]): those have no audio chapter, so nothing plays "pretending" to read them.
     */
    fun audioChapterFor(chapters: List<BookChapter>, spineIndex: Int): Int? {
        if (chapters.isEmpty() || !hasAudio(chapters, spineIndex)) return null
        val atOrBefore = chapters.withIndex().filter { (_, c) -> c.epubChapter != null && c.epubChapter!! <= spineIndex }
        return atOrBefore.maxByOrNull { it.value.epubChapter!! }?.index ?: 0
    }

    /**
     * The pages an audio chapter reads: from its page up to the page before the next matched chapter.
     * Audio-only chapters borrow a neighbour: opening credits → the first narrated chapter, end credits → the last one.
     * Null if nothing is matched.
     */
    fun spineRangeFor(chapters: List<BookChapter>, audioIndex: Int): IntRange? {
        if (audioIndex !in chapters.indices) return null
        val matched = chapters.withIndex().filter { it.value.epubChapter != null }
        val anchor = if (chapters[audioIndex].epubChapter != null) audioIndex
            else matched.firstOrNull { it.index > audioIndex }?.index ?: matched.lastOrNull()?.index ?: return null
        val first = chapters[anchor].epubChapter!!
        val next = matched.mapNotNull { it.value.epubChapter }.filter { it > first }.minOrNull()
            ?: chapters[anchor].epubEnd // the last narrated chapter ends where its text ends (null = unknown: the book's end)
        return first..((next ?: Int.MAX_VALUE) - 1)
    }

    /**
     * The first page the audio no longer covers: where the text after the last narrated chapter starts (the other books
     * of an omnibus, "Also by"). Null = the audio reads on to the end, or it isn't known (chapters found by an older
     * finder, or no chapters at all).
     */
    fun audioEndsAt(chapters: List<BookChapter>): Int? =
        chapters.filter { it.epubChapter != null }.maxByOrNull { it.epubChapter!! }?.epubEnd

    /** Does the audio read [spineIndex]? False only for pages after the audio stops covering the book. */
    fun hasAudio(chapters: List<BookChapter>, spineIndex: Int): Boolean {
        val end = audioEndsAt(chapters) ?: return true
        return spineIndex < end
    }

    /** Is [positionMs] (whole-book audio time) inside [chapter]? */
    fun contains(chapter: BookChapter, positionMs: Long): Boolean = positionMs >= chapter.startMs && positionMs < chapter.endMs

    /** Is the reading position already on one of [pages]? Then the Reader keeps it (it's more precise than a chapter start). */
    fun keepsReadingPosition(position: SentenceId?, pages: IntRange): Boolean = position != null && position.chapter in pages
}
