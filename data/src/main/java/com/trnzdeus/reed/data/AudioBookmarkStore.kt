package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.AudioBookmarkDao
import com.trnzdeus.reed.data.db.AudioBookmarkEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map

/** A bookmark at an audio time ([positionMs] = whole-book audio time) and when it was made (Step 42b). */
data class AudioBookmark(val positionMs: Long, val createdAt: Long)

/** Something just happened to an audio bookmark, from the player sheet or the notification, so a screen can say so. */
sealed interface AudioBookmarkEvent {
    val bookId: String
    val bookmark: AudioBookmark

    data class Added(override val bookId: String, override val bookmark: AudioBookmark) : AudioBookmarkEvent
    data class Removed(override val bookId: String, override val bookmark: AudioBookmark) : AudioBookmarkEvent
}

/** Saves, lists and removes audio-time bookmarks (books with no text to bookmark a sentence in). */
class AudioBookmarkStore internal constructor(private val dao: AudioBookmarkDao, private val now: () -> Long = System::currentTimeMillis) {

    private val _events = MutableSharedFlow<AudioBookmarkEvent>(extraBufferCapacity = 8)

    /** Every add and remove, as it happens. */
    val events: SharedFlow<AudioBookmarkEvent> = _events.asSharedFlow()

    /** [bookId]'s audio bookmarks in listening order, kept up to date. */
    fun observe(bookId: String): Flow<List<AudioBookmark>> =
        dao.observe(bookId).map { rows -> rows.map { AudioBookmark(it.positionMs, it.createdAt) } }

    /** Bookmarks [positionMs] (nothing happens if that time already is). [announce] = false for an Undo. */
    suspend fun add(bookId: String, positionMs: Long, createdAt: Long = now(), announce: Boolean = true): AudioBookmark {
        val at = positionMs.coerceAtLeast(0L)
        dao.find(bookId, at)?.let { return AudioBookmark(at, it.createdAt) }
        dao.insert(AudioBookmarkEntity(bookId = bookId, positionMs = at, createdAt = createdAt))
        return AudioBookmark(at, createdAt).also { if (announce) _events.tryEmit(AudioBookmarkEvent.Added(bookId, it)) }
    }

    /** Removes the bookmark at [positionMs], if there is one ([announce] = false for an Undo). */
    suspend fun remove(bookId: String, positionMs: Long, announce: Boolean = true) {
        val row = dao.find(bookId, positionMs) ?: return
        dao.delete(bookId, positionMs)
        if (announce) _events.tryEmit(AudioBookmarkEvent.Removed(bookId, AudioBookmark(positionMs, row.createdAt)))
    }
}
