package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.ChapterSync
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.epub.SentenceId

/**
 * The shared bookmark (CLAUDE.md): one sentence ID, turned into a place in the audio and back. Sentence-exact where the
 * chapter is synced, chapter-level where it isn't yet. Pure, so it's tested on the Mac.
 */
object SentencePlace {

    /**
     * Where to start listening for [sentence]: its start in the sync map ([timeline], the map of its audio chapter) if
     * it's there; else the start of its audio chapter (null without chapters).
     */
    fun audioFor(sentence: SentenceId, chapters: List<BookChapter>, timeline: SyncTimeline?): Long? {
        timeline?.startOf(sentence)?.let { return it }
        val index = ChapterSync.audioChapterFor(chapters, sentence.chapter) ?: return null
        return chapters[index].startMs
    }

    /**
     * Where to read for [positionMs]: the sentence being spoken (from [timeline], the map of the audio chapter playing),
     * or, before its first sentence or when it isn't synced, the first sentence of that chapter's first page.
     */
    fun sentenceFor(positionMs: Long, chapters: List<BookChapter>, timeline: SyncTimeline?): SentenceId? {
        timeline?.sentenceAt(positionMs)?.let { return it }
        val audioIndex = BookChapters.indexAt(chapters, positionMs) ?: 0
        val pages = ChapterSync.spineRangeFor(chapters, audioIndex) ?: return null
        return SentenceId(pages.first, 0)
    }
}
