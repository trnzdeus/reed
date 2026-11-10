package com.trnzdeus.reed.audio

import com.trnzdeus.reed.audio.sync.SentencePlace
import com.trnzdeus.reed.audio.sync.SyncTimeline
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.epub.SentenceId

/**
 * Sentence ↔ audio place, with the sync map read from the database: shared by the player (its pill, "open where the
 * narrator is"), the Library's numbers, and the service (the notification's Bookmark button).
 */
object NarratorSentence {

    /** The sentence spoken at [positionMs] (whole-book audio time): exact where synced, else its chapter's first sentence. */
    suspend fun at(syncStore: SyncStore, bookId: String, positionMs: Long, chapters: List<BookChapter>): SentenceId? {
        val audioChapter = BookChapters.indexAt(chapters, positionMs)
        val pages = audioChapter?.let { ChapterSync.spineRangeFor(chapters, it) }
        val timeline = pages?.let { SyncTimeline(syncStore.sentenceStarts(bookId, it)) }
        return SentencePlace.sentenceFor(positionMs, chapters, timeline)
    }

    /** Where [sentence] starts in the audio: exact where synced, else its audio chapter's start (null without chapters). */
    suspend fun audioFor(syncStore: SyncStore, bookId: String, sentence: SentenceId, chapters: List<BookChapter>): Long? {
        val audioChapter = ChapterSync.audioChapterFor(chapters, sentence.chapter)
        val pages = audioChapter?.let { ChapterSync.spineRangeFor(chapters, it) }
        val timeline = pages?.let { SyncTimeline(syncStore.sentenceStarts(bookId, it)) }
        return SentencePlace.audioFor(sentence, chapters, timeline)
    }
}
