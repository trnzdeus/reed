package com.trnzdeus.reed.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.db.AudioChapterEntity
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.data.db.BookmarkEntity
import com.trnzdeus.reed.data.db.HighlightEntity
import com.trnzdeus.reed.data.db.WordIndexDoneEntity
import com.trnzdeus.reed.data.db.WordIndexEntity
import com.trnzdeus.reed.data.db.ReaderSettingsEntity
import com.trnzdeus.reed.data.db.ReedDatabase
import com.trnzdeus.reed.data.db.NarratorHabitsEntity
import com.trnzdeus.reed.data.db.SyncClauseEntity
import com.trnzdeus.reed.data.db.SyncMapEntity
import com.trnzdeus.reed.data.db.SyncedChapterEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * Removing a book leaves nothing behind, and touches nothing else. Made-up books in a throw-away database and a
 * throw-away folder (this test app's own, never Reed's).
 */
@RunWith(AndroidJUnit4::class)
class BookStorageTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var root: File
    private lateinit var filesDir: File
    private lateinit var cacheDir: File
    private lateinit var storage: BookStorage

    private val tables = listOf("books" to "id", "audio_chapters" to "book_id", "sync_map" to "book_id", "sync_clauses" to "book_id", "narrator_habits" to "book_id", "synced_chapters" to "book_id", "bookmarks" to "book_id", "highlights" to "book_id", "word_index" to "book_id", "word_index_done" to "book_id")

    @Before
    fun setUp() = runTest {
        db = ReedDatabase.createInMemory(context)
        root = File(context.cacheDir, "book-storage-test-" + UUID.randomUUID())
        filesDir = File(root, "files")
        cacheDir = File(root, "cache")
        storage = BookStorage(db.bookDao(), filesDir, cacheDir)
        addBook("gone", "A Book to Remove")
        addBook("kept", "A Book to Keep")
        db.readerSettingsDao().save(ReaderSettingsEntity(textSizeSp = 21, theme = "NIGHT"))
    }

    @After
    fun tearDown() {
        db.close()
        root.deleteRecursively()
    }

    /** A book with everything a real one has: its row (bookmark, listening place, speed), chapters, sync map, files. */
    private suspend fun addBook(id: String, title: String) {
        db.bookDao().insert(
            BookEntity(
                id = id, title = title, author = "Test Author", coverPath = "books/$id/cover.jpg", epubPath = "books/$id/book.epub",
                audioPaths = listOf("books/$id/audio-001.m4b"), progress = 0.3f, addedAt = 1L,
                bookmarkChapter = 2, bookmarkSentence = 5, bookmarkUpdatedAt = 9L,
                audioFileIndex = 0, audioPositionMs = 60_000, audioUpdatedAt = 9L, playbackSpeed = 1.5f, chaptersVersion = 3,
            ),
        )
        db.audioChapterDao().replace(id, 3, listOf(AudioChapterEntity(id, 0, "1", 0, 1_000, 2, "One"), AudioChapterEntity(id, 1, "2", 1_000, 2_000, 3, "Two")))
        db.syncDao().saveChapter(
            SyncedChapterEntity(id, 0, 0, 1_000, 4, 9, 2, 10, 5), 2, 0, 3, 0,
            listOf(SyncMapEntity(id, 2, 0, 100), SyncMapEntity(id, 2, 1, 600)),
            listOf(SyncClauseEntity(id, 2, 1, 14, 800)),
            NarratorHabitsEntity(id, 0, 62.0, 106.0, null, 38.0, 23.0, 40),
        )
        db.bookmarkDao().insert(BookmarkEntity(bookId = id, chapter = 2, sentence = 1, createdAt = 9L))
        db.highlightDao().insert(HighlightEntity(bookId = id, startChapter = 2, startSentence = 0, startOffset = 3, endChapter = 2,
            endSentence = 1, endOffset = 4, note = "Remember this", createdAt = 9L, updatedAt = 9L))
        db.wordIndexDao().replace(id, listOf(WordIndexEntity(id, "lamp", 2, 0, 4, 4), WordIndexEntity(id, "sea", 2, 1, 10, 3)),
            WordIndexDoneEntity(id, 1, 2, 5))
        File(filesDir, "books/$id").mkdirs()
        File(filesDir, "books/$id/book.epub").writeBytes(ByteArray(1_000))
        File(filesDir, "books/$id/audio-001.m4b").writeBytes(ByteArray(5_000))
        File(filesDir, "books/$id/cover.jpg").writeBytes(ByteArray(200))
        File(cacheDir, "epub-images/$id/images").mkdirs()
        File(cacheDir, "epub-images/$id/images/map.png").writeBytes(ByteArray(50))
    }

    private fun rows(id: String): Map<String, Int> = tables.associate { (table, column) ->
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table WHERE $column = ?", arrayOf(id)).use { c ->
            c.moveToFirst()
            table to c.getInt(0)
        }
    }

    private fun noRows() = tables.associate { it.first to 0 }

    @Test
    fun removingABookDeletesAllItsRowsAndFiles() = runTest {
        assertEquals(mapOf("books" to 1, "audio_chapters" to 2, "sync_map" to 2, "sync_clauses" to 1, "narrator_habits" to 1, "synced_chapters" to 1, "bookmarks" to 1, "highlights" to 1, "word_index" to 2, "word_index_done" to 1), rows("gone"))
        storage.remove("gone")
        assertEquals("nothing of it left in the database", noRows(), rows("gone"))
        assertFalse("its folder is gone", File(filesDir, "books/gone").exists())
        assertFalse("its pictures cache is gone", File(cacheDir, "epub-images/gone").exists())
    }

    @Test
    fun theOtherBookAndTheSettingsAreUntouched() = runTest {
        storage.remove("gone")
        assertEquals(mapOf("books" to 1, "audio_chapters" to 2, "sync_map" to 2, "sync_clauses" to 1, "narrator_habits" to 1, "synced_chapters" to 1, "bookmarks" to 1, "highlights" to 1, "word_index" to 2, "word_index_done" to 1), rows("kept"))
        val kept = db.bookDao().getById("kept")!!
        assertEquals(2, kept.bookmarkChapter)
        assertEquals(1.5f, kept.playbackSpeed)
        assertEquals(6_200L, storage.sizeOf("kept"))
        assertTrue(File(cacheDir, "epub-images/kept/images/map.png").exists())
        val settings = db.readerSettingsDao().get()
        assertNotNull("the app-wide settings stay", settings)
        assertEquals(21, settings!!.textSizeSp)
    }

    @Test
    fun theSizeIsReedsCopiesOfTheBook() = runTest {
        assertEquals(1_000L + 5_000L + 200L, storage.sizeOf("gone"))
        assertEquals(0L, storage.sizeOf("no-such-book"))
    }

    @Test
    fun aRemovalCutShortIsFinishedNextTime() = runTest {
        // The phone went off after the marker was written, before anything was deleted
        File(filesDir, "books/gone/${BookStorage.MARKER}").writeText("")
        storage.finishInterruptedRemovals()
        assertEquals(noRows(), rows("gone"))
        assertFalse(File(filesDir, "books/gone").exists())
        assertEquals("only the marked book", 1, rows("kept")["books"])
        assertTrue(File(filesDir, "books/kept/book.epub").exists())
    }

    @Test
    fun aFolderWithoutTheMarkerIsNeverDeleted() = runTest {
        // Even with no database row at all for it (e.g. a damaged database)
        File(filesDir, "books/stray").mkdirs()
        File(filesDir, "books/stray/book.epub").writeBytes(ByteArray(10))
        db.bookDao().removeEverything("kept")
        storage.finishInterruptedRemovals()
        assertTrue(File(filesDir, "books/stray/book.epub").exists())
        assertTrue(File(filesDir, "books/kept/book.epub").exists())
    }

    @Test
    fun oddIdsDeleteNothing() = runTest {
        for (id in listOf("", " ", ".", "..", "../files", "books/gone", "gone/../kept", ".hidden")) storage.remove(id)
        assertEquals(1, rows("gone")["books"])
        assertEquals(1, rows("kept")["books"])
        assertTrue(File(filesDir, "books/gone/book.epub").exists())
        assertTrue(File(filesDir, "books/kept/book.epub").exists())
    }
}
