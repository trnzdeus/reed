package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.TextRange
import com.trnzdeus.reed.epub.SentenceId

/**
 * Chapter-level sync: the link between a place in the book (a sentence) and an audio chapter. Pure, so it's tested on
 * the Mac. Step 41e: by sentence, not by EPUB file, because a file can hold several chapters (and a chapter several files).
 */
object ChapterSync {

    /**
     * The audio chapter for the sentence you're at: the matched chapter whose text starts at or before it (so the later
     * files of a chapter split over several files still count as that chapter). Before the first narrated text (cover,
     * title page) → the start of the audio. Null without chapters, and for text after the audio stops covering the book
     * ([hasAudio]): it has no audio chapter, so nothing plays "pretending" to read it.
     */
    fun audioChapterFor(chapters: List<BookChapter>, at: SentenceId): Int? {
        if (chapters.isEmpty() || !hasAudio(chapters, at)) return null
        val atOrBefore = chapters.withIndex().mapNotNull { (i, c) -> c.text?.start?.takeIf { it <= at }?.let { i to it } }
        return atOrBefore.maxByOrNull { it.second }?.first ?: 0
    }

    /**
     * The text an audio chapter reads: from its start up to where the next matched chapter starts (or its own end).
     * Audio-only chapters borrow a neighbour: opening credits → the first narrated chapter, end credits → the last one.
     * Null if nothing is matched.
     */
    fun textFor(chapters: List<BookChapter>, audioIndex: Int): TextRange? {
        if (audioIndex !in chapters.indices) return null
        val matched = chapters.withIndex().filter { it.value.text != null }
        val anchor = if (chapters[audioIndex].text != null) audioIndex
            else matched.firstOrNull { it.index > audioIndex }?.index ?: matched.lastOrNull()?.index ?: return null
        val own = chapters[anchor].text!!
        val next = matched.mapNotNull { it.value.text?.start }.filter { it > own.start }.minOrNull()
        // Up to the next matched chapter (as before Step 41e); the last narrated chapter ends where its text ends (null =
        // the book's end)
        return TextRange(own.start, next ?: own.end)
    }

    /**
     * Where the text the audio no longer covers starts: after the last narrated chapter (the other books of an omnibus,
     * "Also by"). Null = the audio reads on to the end, or it isn't known (no chapters).
     */
    fun audioEndsAt(chapters: List<BookChapter>): SentenceId? =
        chapters.mapNotNull { it.text }.maxByOrNull { it.start }?.end

    /** Does the audio read [at]? False only for text after the audio stops covering the book. */
    fun hasAudio(chapters: List<BookChapter>, at: SentenceId): Boolean {
        val end = audioEndsAt(chapters) ?: return true
        return at < end
    }

    /**
     * R2: where the audio goes when you jump to a place (a Chapters panel row, a bookmark, a highlight, a mention): its
     * own audio time [startMs] when it has one, else the start of the audio chapter paired with [at]. Null only when
     * neither is known (no chapters found yet, or text the audio doesn't cover); the player then finds the chapters
     * itself. Text and audio always move together: this is the same pairing the page uses.
     */
    fun jumpTarget(chapters: List<BookChapter>, startMs: Long?, at: SentenceId?): Long? =
        startMs ?: at?.let { audioChapterFor(chapters, it) }?.let { chapters[it].startMs }

    /** Is [positionMs] (whole-book audio time) inside [chapter]? */
    fun contains(chapter: BookChapter, positionMs: Long): Boolean = positionMs >= chapter.startMs && positionMs < chapter.endMs

    /** Is the reading position already inside [range]? Then the Reader keeps it (it's more precise than a chapter start). */
    fun keepsReadingPosition(position: SentenceId?, range: TextRange): Boolean = position != null && position in range
}
