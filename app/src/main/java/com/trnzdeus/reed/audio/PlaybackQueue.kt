package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.AudioPosition
import com.trnzdeus.reed.data.ListenableBook

/**
 * What to play for a book: its audio files in order, and where to start (the saved listening position, made safe).
 * Pure logic, so it's tested on the Mac; the service turns it into Media3 MediaItems.
 */
data class PlaybackQueue(val bookId: String, val filePaths: List<String>, val start: AudioPosition) {

    /** The id given to each file's item: "bookId#2" = the third file of that book. */
    fun mediaId(fileIndex: Int) = "$bookId$SEPARATOR$fileIndex"

    companion object {
        private const val SEPARATOR = '#'

        /** Null if the book has no audio files. */
        fun from(book: ListenableBook): PlaybackQueue? {
            val files = book.audioFiles.map { it.path }
            if (files.isEmpty()) return null
            val saved = book.position
            val start = if (saved != null && saved.fileIndex in files.indices) {
                AudioPosition(saved.fileIndex, saved.positionMs.coerceAtLeast(0L))
            } else {
                AudioPosition(0, 0L) // never listened, or the saved file no longer exists: start at the beginning
            }
            return PlaybackQueue(book.id, files, start)
        }

        /** The book a playing item belongs to ("bookId#2" → "bookId"). */
        fun bookIdOf(mediaId: String): String = mediaId.substringBeforeLast(SEPARATOR)
    }
}
