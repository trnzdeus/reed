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

    /** Every book that has audio (for the audiobook duplicate check, Step 43). */
    @Query("SELECT * FROM books WHERE audio_paths != ''")
    suspend fun withAudio(): List<BookEntity>

    // ---- Joining the missing half (Step 43): targeted UPDATEs only. Never insert() a changed row: REPLACE deletes the old
    // row first, and with foreign keys on that would delete its bookmarks, highlights and notes.

    @Query(
        """
        UPDATE books SET epub_path = :epubPath, title = :title, author = :author, cover_path = :coverPath,
            epub_identifier = :identifier, epub_sha256 = :sha256
        WHERE id = :id AND epub_path IS NULL
        """,
    )
    suspend fun addEbook(id: String, epubPath: String, title: String, author: String, coverPath: String?, identifier: String?, sha256: String): Int

    /** [audioPaths] / [audioNames]: one line per file (the converter's format). */
    @Query("UPDATE books SET audio_paths = :audioPaths, audio_names = :audioNames WHERE id = :id AND audio_paths = ''")
    suspend fun addAudio(id: String, audioPaths: String, audioNames: String): Int

    /** The chapters are found again with both halves (the audio-only ones are thrown away). */
    @Query("UPDATE books SET chapters_version = 0 WHERE id = :id")
    suspend fun forgetChapters(id: String)

    /**
     * Step 43: the whole join's database part, all or nothing. [change] makes the row's own UPDATE and must change
     * exactly one row (it doesn't if the book is gone or already has that half); then its old chapters and (empty)
     * sync rows go so everything is found again with both halves. Bookmarks, highlights, notes, audio bookmarks, the
     * place, speed and the Library position are never touched. [halfway] lets a test fail in the middle.
     */
    @Transaction
    suspend fun join(id: String, change: suspend () -> Int, halfway: () -> Unit) {
        check(change() == 1) { "Book $id couldn't take this half" }
        halfway()
        deleteAudioChapters(id)
        forgetChapters(id)
        deleteSyncMap(id)
        deleteSyncClauses(id)
        deleteNarratorHabits(id)
        deleteSyncedChapters(id)
        deletePrepareRequests(id)
        // what the speech model found belongs to the old chapters too (Step 45's landmarks were missed here until Step 46)
        deleteAutoLandmarks(id)
        deleteWordTimings(id)
        deleteWordPieces(id)
    }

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

    @Query("DELETE FROM audio_bookmarks WHERE book_id = :id")
    suspend fun deleteAudioBookmarks(id: String)

    @Query("DELETE FROM highlights WHERE book_id = :id")
    suspend fun deleteHighlights(id: String)

    @Query("DELETE FROM word_index WHERE book_id = :id")
    suspend fun deleteWordIndex(id: String)

    @Query("DELETE FROM word_index_done WHERE book_id = :id")
    suspend fun deleteWordIndexDone(id: String)

    @Query("DELETE FROM landmarks WHERE book_id = :id")
    suspend fun deleteLandmarks(id: String)

    @Query("DELETE FROM auto_landmarks WHERE book_id = :id")
    suspend fun deleteAutoLandmarks(id: String)

    @Query("DELETE FROM word_timings WHERE book_id = :id")
    suspend fun deleteWordTimings(id: String)

    @Query("DELETE FROM word_pieces WHERE book_id = :id")
    suspend fun deleteWordPieces(id: String)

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
        deleteAudioBookmarks(id)
        deleteHighlights(id)
        deleteWordIndex(id)
        deleteWordIndexDone(id)
        deleteLandmarks(id)
        deleteAutoLandmarks(id)
        deleteWordTimings(id)
        deleteWordPieces(id)
        deleteAudioChapters(id)
        deleteComicPages(id)
        deleteComicBookmarks(id)
        deleteBook(id)
    }

    @Query("DELETE FROM comic_pages WHERE book_id = :id")
    suspend fun deleteComicPages(id: String)

    @Query("DELETE FROM comic_bookmarks WHERE book_id = :id")
    suspend fun deleteComicBookmarks(id: String)

    /** Saves how a comic is shown: its fit ("SCREEN" / "WIDTH" / "HEIGHT") and direction ("LTR" / "RTL") (Step 48b). */
    @Query("UPDATE books SET comic_fit = :fit, comic_direction = :direction WHERE id = :id")
    suspend fun saveComicView(id: String, fit: String, direction: String)

    /** A comic already in the library with this fingerprint (Step 48); null if there is none. */
    @Query("SELECT * FROM books WHERE comic_sha256 = :sha256 LIMIT 1")
    suspend fun findComicDuplicate(sha256: String): BookEntity?

    /** Saves a comic's place (the page it's at, 0 = the first) and its progress (Step 48). */
    @Query("UPDATE books SET comic_page = :page, comic_updated_at = :updatedAt, progress = :progress WHERE id = :id")
    suspend fun saveComicPage(id: String, page: Int, progress: Float, updatedAt: Long)

    /** A new comic and its pages, all or nothing (Step 48). */
    @Transaction
    suspend fun insertComic(
        book: BookEntity,
        pages: List<ComicPageEntity>,
        pageDao: ComicPageDao,
        bookmarks: List<ComicBookmarkEntity> = emptyList(),
        bookmarkDao: ComicBookmarkDao? = null,
    ) {
        insert(book)
        pageDao.insertAll(pages)
        if (bookmarks.isNotEmpty()) bookmarkDao?.insertAll(bookmarks)
    }
}
