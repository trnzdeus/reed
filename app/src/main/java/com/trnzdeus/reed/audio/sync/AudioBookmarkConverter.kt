package com.trnzdeus.reed.audio.sync

import android.util.Log
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.audio.ChapterSync
import com.trnzdeus.reed.data.AudioBookmarkStore
import com.trnzdeus.reed.data.BookmarkConversion
import com.trnzdeus.reed.data.BookmarkStore
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.SyncStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Step 43: an audiobook that gained its text still has its audio-time bookmarks. Each one becomes a sentence bookmark
 * once its chapter is synced (and not "sync unsure"): the sentence whose start is at or before its time. It's checked
 * every time a chapter finishes preparing ([finished]) and when a book is opened ([check]). Until then the bookmark
 * stays an audio bookmark, which still works. The sentence bookmark is always saved before the audio one is deleted.
 */
class AudioBookmarkConverter(
    private val repository: LibraryRepository,
    private val chapterLoader: ChapterLoader,
    private val syncStore: SyncStore,
    private val audioBookmarks: AudioBookmarkStore,
    private val bookmarks: BookmarkStore,
    private val scope: CoroutineScope,
) {
    private val lock = Mutex()

    /** Converts after every chapter that finishes preparing, for as long as the app runs. */
    fun watch(finished: StateFlow<Int>) {
        scope.launch { finished.collect { convertAll() } }
    }

    /** Looks at [bookId] now (e.g. it was just opened). */
    fun check(bookId: String) {
        scope.launch { runCatching { convert(bookId) }.onFailure { Log.w(TAG, "Couldn't convert audio bookmarks of $bookId", it) } }
    }

    private suspend fun convertAll() {
        val books = repository.books().first().filter { it.hasEbook && it.audioFileCount > 0 }
        for (book in books) runCatching { convert(book.id) }.onFailure { Log.w(TAG, "Couldn't convert audio bookmarks of ${book.id}", it) }
    }

    /** Converts what can be converted now; returns how many. */
    suspend fun convert(bookId: String): Int = lock.withLock {
        val marks = audioBookmarks.observe(bookId).first()
        if (marks.isEmpty()) return 0
        if (repository.bookForReading(bookId) == null) return 0 // no text yet
        val chapters = chapterLoader.chapters(bookId)
        if (chapters.isEmpty() || chapters.all { it.epubChapter == null }) return 0 // not matched to the text yet
        val synced = syncStore.syncedChapters(bookId).associateBy { it.audioChapter }
        val spans = chapters.mapIndexed { i, c ->
            val s = synced[i]?.takeIf { it.startMs == c.startMs && it.endMs == c.endMs } // made for these chapter times
            // (R3: and the listening check didn't hear other text at its opening)
            BookmarkConversion.Span(c.startMs, c.endMs, synced = s != null && OpeningDoubts.apply(bookId, c, ChapterText.statusOf(s, c)) == SyncStatus.Synced)
        }
        // The sync maps of the synced chapters that hold a bookmark (read once each)
        val timelines = marks.mapNotNull { BookChapters.indexAt(chapters, it.positionMs) }.distinct().filter { spans[it].synced }.associateWith { i ->
            ChapterSync.textFor(chapters, i)?.let { SyncTimeline(syncStore.sentenceStarts(bookId, it)) }?.takeUnless { it.isEmpty }
        }
        val plan = BookmarkConversion.plan(marks, spans) { ms ->
            val timeline = BookChapters.indexAt(chapters, ms)?.let { timelines[it] } ?: return@plan null
            SentencePlace.sentenceFor(ms, chapters, timeline)
        }
        for (c in plan) {
            bookmarks.convertAudioBookmark(bookId, c.bookmark.positionMs, c.bookmark.createdAt, c.sentence)
            Log.i(TAG, "Audio bookmark at ${c.bookmark.positionMs} ms of $bookId → sentence ${c.sentence.chapter}:${c.sentence.sentence}")
        }
        if (plan.isNotEmpty() || marks.isNotEmpty()) Log.i(TAG, "$bookId: ${plan.size} of ${marks.size} audio bookmarks converted, ${marks.size - plan.size} wait for their chapter")
        plan.size
    }

    private companion object {
        const val TAG = "AudioBookmarks"
    }
}
