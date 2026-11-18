package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.BookmarkDao
import com.trnzdeus.reed.data.db.BookmarkEntity
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map

/** A bookmarked sentence and when it was bookmarked; [fromAudioMs] = the audio time it was made at, if it began as an audio bookmark (Step 43). */
data class Bookmark(val id: SentenceId, val createdAt: Long, val fromAudioMs: Long? = null)

/** Something just happened to a bookmark, from anywhere (the menu, the player, the notification), so a screen can say so. */
sealed interface BookmarkEvent {
    val bookId: String
    val bookmark: Bookmark

    data class Added(override val bookId: String, override val bookmark: Bookmark) : BookmarkEvent
    data class Removed(override val bookId: String, override val bookmark: Bookmark) : BookmarkEvent
}

/** Saves, lists and removes bookmarks. */
class BookmarkStore internal constructor(private val dao: BookmarkDao, private val now: () -> Long = System::currentTimeMillis) {

    private val _events = MutableSharedFlow<BookmarkEvent>(extraBufferCapacity = 8)

    /** Every add and remove, as it happens (nothing is replayed to a screen that starts listening later). */
    val events: SharedFlow<BookmarkEvent> = _events.asSharedFlow()

    /** [bookId]'s bookmarks in reading order, kept up to date. */
    fun observe(bookId: String): Flow<List<Bookmark>> = dao.observe(bookId).map { rows -> rows.map { Bookmark(SentenceId(it.chapter, it.sentence), it.createdAt, it.fromAudioMs) } }

    /**
     * Bookmarks sentence [id] (nothing happens if it already is). [createdAt] is given when Undo puts one back;
     * [announce] = false for an Undo (it isn't news).
     */
    suspend fun add(bookId: String, id: SentenceId, createdAt: Long = now(), announce: Boolean = true, fromAudioMs: Long? = null): Bookmark {
        dao.find(bookId, id.chapter, id.sentence)?.let { return Bookmark(id, it.createdAt, it.fromAudioMs) }
        dao.insert(BookmarkEntity(bookId = bookId, chapter = id.chapter, sentence = id.sentence, createdAt = createdAt, fromAudioMs = fromAudioMs))
        return Bookmark(id, createdAt, fromAudioMs).also { if (announce) _events.tryEmit(BookmarkEvent.Added(bookId, it)) }
    }

    /** Removes the bookmark on sentence [id], if there is one ([announce] = false for an Undo). */
    suspend fun remove(bookId: String, id: SentenceId, announce: Boolean = true) {
        val row = dao.find(bookId, id.chapter, id.sentence) ?: return
        dao.delete(bookId, id.chapter, id.sentence)
        if (announce) _events.tryEmit(BookmarkEvent.Removed(bookId, Bookmark(id, row.createdAt, row.fromAudioMs)))
    }

    /**
     * Step 43: the audio bookmark at [positionMs] becomes a bookmark on sentence [id] (one transaction: the sentence
     * bookmark is saved before the audio one is deleted). Not announced: nothing the reader did.
     */
    suspend fun convertAudioBookmark(bookId: String, positionMs: Long, createdAt: Long, id: SentenceId) =
        dao.convertAudioBookmark(bookId, positionMs, createdAt, id.chapter, id.sentence)
}
