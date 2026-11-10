package com.trnzdeus.reed.data

import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Made-up books kept in memory (no database). Handy for screen previews in Android Studio.
 * The running app uses [RoomLibraryRepository] instead.
 */
class FakeLibraryRepository : LibraryRepository {

    private val library = MutableStateFlow(sampleBooks)

    override fun books(): Flow<List<Book>> = library.asStateFlow()

    /** Sample books have no EPUB file, so there's nothing to open. */
    override suspend fun bookForReading(bookId: String): ReadableBook? = null

    override suspend fun saveReadingPosition(bookId: String, position: SentenceId, progress: Float?) = Unit

    /** Sample books have no audio files. */
    override suspend fun bookForListening(bookId: String): ListenableBook? = null

    override suspend fun saveListeningPosition(bookId: String, position: AudioPosition) = Unit

    override suspend fun saveSpeed(bookId: String, speed: Float) = Unit

    override suspend fun setPrepareMode(bookId: String, mode: PrepareMode) =
        library.update { books -> books.map { if (it.id == bookId) it.copy(prepareMode = mode) else it } }

    companion object {
        val sampleBooks: List<Book> = SampleBooks.books
    }
}
