package com.trnzdeus.reed.data

import kotlinx.coroutines.flow.Flow
import java.io.File

/** What the Reader needs to open a book: its title (for the top bar) and its EPUB file on the phone. */
data class ReadableBook(val id: String, val title: String, val epubFile: File)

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
}
