package com.trnzdeus.reed.data

import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * What the Reader needs to open a book: its title (for the top bar), its EPUB file on the phone,
 * and the shared bookmark (null = not started: open at the beginning).
 */
data class ReadableBook(val id: String, val title: String, val epubFile: File, val bookmark: SentenceId?)

/** A place in the audio: which file (0 = the first) and how far into it, in milliseconds of audio time. */
data class AudioPosition(val fileIndex: Int, val positionMs: Long)

/**
 * What the Player needs: the book's details for the screen, its audio files in playing order,
 * and where listening stopped last time (null = start at the beginning).
 */
data class ListenableBook(
    val id: String,
    val title: String,
    val author: String,
    val coverImagePath: String?,
    val audioFiles: List<File>,
    val position: AudioPosition?,
    /** Listening speed remembered for this book (1.0 = normal). */
    val speed: Float = 1f,
    /** The audio files' names as picked, in the same order (Step 43); empty for books imported before. */
    val audioNames: List<String> = emptyList(),
)

/**
 * The one "door" the app uses to ask for the user's books.
 *
 * Screens only know about this interface, never about where the books really come from
 * ([RoomLibraryRepository] in the app, [FakeLibraryRepository] in screen previews).
 */
interface LibraryRepository {
    /** All books, as a stream that sends a fresh list whenever the library changes. */
    fun books(): Flow<List<Book>>

    /** The book to open in the Reader, or null if it no longer exists. */
    suspend fun bookForReading(bookId: String): ReadableBook?

    /**
     * Moves the book's ONE shared bookmark to [position]. [progress] (0–1) is how far through the book that is;
     * pass null if it isn't known yet (the old progress is kept).
     */
    suspend fun saveReadingPosition(bookId: String, position: SentenceId, progress: Float?)

    /** The book to play, or null if it no longer exists. */
    suspend fun bookForListening(bookId: String): ListenableBook?

    /** Saves where listening stopped (kept apart from the reading bookmark until sync links them). */
    suspend fun saveListeningPosition(bookId: String, position: AudioPosition)

    /** Remembers this book's listening speed. */
    suspend fun saveSpeed(bookId: String, speed: Float)

    /** Sets how this book's chapters are prepared (Automatic / I'll pick). */
    suspend fun setPrepareMode(bookId: String, mode: PrepareMode)
}
