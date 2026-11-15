package com.trnzdeus.reed.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * DAO = "Data Access Object": the list of questions and changes we're allowed to send to the books table.
 * Room writes the real code for each function at build time, from the SQL in the @Query labels.
 */
@Dao
interface BookDao {

    /** All books, newest first. A Flow: it sends a fresh list automatically whenever the table changes. */
    @Query("SELECT * FROM books ORDER BY added_at DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getById(id: String): BookEntity?

    @Query("SELECT COUNT(*) FROM books")
    suspend fun count(): Int

    /**
     * A book already in the library that is the "same book": same ID from inside the EPUB,
     * or exactly the same EPUB file (same fingerprint). Null if there is none.
     */
    @Query(
        """
        SELECT * FROM books
        WHERE (:identifier IS NOT NULL AND :identifier != '' AND epub_identifier = :identifier)
           OR (:sha256 IS NOT NULL AND epub_sha256 = :sha256)
        LIMIT 1
        """,
    )
    suspend fun findDuplicate(identifier: String?, sha256: String?): BookEntity?

    /**
     * Moves the book's shared bookmark to sentence [chapter]:[sentence].
     * [progress] (0–1) is updated too, unless it's null (then the old progress is kept).
     */
    @Query(
        """
        UPDATE books
        SET bookmark_chapter = :chapter, bookmark_sentence = :sentence, bookmark_updated_at = :updatedAt,
            progress = COALESCE(:progress, progress)
        WHERE id = :id
        """,
    )
    suspend fun saveBookmark(id: String, chapter: Int, sentence: Int, progress: Float?, updatedAt: Long)

    /** Saves where listening stopped. Doesn't touch the reading bookmark. */
    @Query(
        """
        UPDATE books SET audio_file_index = :fileIndex, audio_position_ms = :positionMs, audio_updated_at = :updatedAt
        WHERE id = :id
        """,
    )
    suspend fun saveListening(id: String, fileIndex: Int, positionMs: Long, updatedAt: Long)

    @Query("UPDATE books SET playback_speed = :speed WHERE id = :id")
    suspend fun saveSpeed(id: String, speed: Float)

    @Query("UPDATE books SET prepare_mode = :mode WHERE id = :id")
    suspend fun savePrepareMode(id: String, mode: String)

    /** Adds a book; if one with the same id already exists, it is replaced. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(book: BookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(books: List<BookEntity>)

    // ---- Removing a book: every row that belongs to it (written out, so it doesn't depend on foreign keys being on)

    @Query("DELETE FROM sync_map WHERE book_id = :id")
    suspend fun deleteSyncMap(id: String)

    @Query("DELETE FROM sync_clauses WHERE book_id = :id")
    suspend fun deleteSyncClauses(id: String)

    @Query("DELETE FROM narrator_habits WHERE book_id = :id")
    suspend fun deleteNarratorHabits(id: String)

    @Query("DELETE FROM synced_chapters WHERE book_id = :id")
    suspend fun deleteSyncedChapters(id: String)

    @Query("DELETE FROM audio_chapters WHERE book_id = :id")
    suspend fun deleteAudioChapters(id: String)

    @Query("DELETE FROM prepare_requests WHERE book_id = :id")
    suspend fun deletePrepareRequests(id: String)

    @Query("DELETE FROM bookmarks WHERE book_id = :id")
    suspend fun deleteBookmarks(id: String)

    @Query("DELETE FROM highlights WHERE book_id = :id")
    suspend fun deleteHighlights(id: String)

    @Query("DELETE FROM word_index WHERE book_id = :id")
    suspend fun deleteWordIndex(id: String)

    @Query("DELETE FROM word_index_done WHERE book_id = :id")
    suspend fun deleteWordIndexDone(id: String)

    @Query("DELETE FROM landmarks WHERE book_id = :id")
    suspend fun deleteLandmarks(id: String)

    /** The book's own row: its title, files, bookmark, listening place and speed. */
    @Query("DELETE FROM books WHERE id = :id")
    suspend fun deleteBook(id: String)

    /** Deletes everything the database holds for book [id], in one go (all or nothing). */
    @Transaction
    suspend fun removeEverything(id: String) {
        deleteSyncMap(id)
        deleteSyncClauses(id)
        deleteNarratorHabits(id)
        deleteSyncedChapters(id)
        deletePrepareRequests(id)
        deleteBookmarks(id)
        deleteHighlights(id)
        deleteWordIndex(id)
        deleteWordIndexDone(id)
        deleteLandmarks(id)
        deleteAudioChapters(id)
        deleteBook(id)
    }
}
