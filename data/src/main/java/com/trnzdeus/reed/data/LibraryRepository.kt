package com.trnzdeus.reed.data

import kotlinx.coroutines.flow.Flow

/**
 * The one "door" the app uses to ask for the user's books.
 *
 * Screens only know about this interface, never about where the books really come from.
 * Today [FakeLibraryRepository] answers; in Milestone 2 a Room-database version will.
 */
interface LibraryRepository {
    /** All books, as a stream that sends a fresh list whenever the library changes. */
    fun books(): Flow<List<Book>>
}
