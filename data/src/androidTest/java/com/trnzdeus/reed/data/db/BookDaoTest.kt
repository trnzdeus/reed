package com.trnzdeus.reed.data.db

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on the emulator (Room needs Android's real SQLite).
 * Every test gets a fresh in-memory database, so the app's real data is never touched.
 */
@RunWith(AndroidJUnit4::class)
class BookDaoTest {

    private var db: ReedDatabase? = null

    private fun openDatabase(): ReedDatabase =
        ReedDatabase.createInMemory(ApplicationProvider.getApplicationContext()).also { db = it }

    @After
    fun closeDatabase() {
        db?.close()
    }

    @Test
    fun savesBookAndReadsItBack() = runTest {
        val dao = openDatabase().bookDao()
        val book = BookEntity(
            id = "test-1",
            title = "A Test of Ink",
            author = "Test Author",
            coverPath = "books/test-1/cover.jpg",
            epubPath = "books/test-1/book.epub",
            audioPaths = listOf("books/test-1/part1.mp3", "books/test-1/part2.mp3"),
            progress = 0.25f,
            addedAt = 1_793_534_400_000L,
            epubIdentifier = "urn:uuid:test-1",
            epubSha256 = "0123abcd",
        )

        dao.insert(book)
        val readBack = dao.getById("test-1")

        // Every field (including both audio paths, in order) must come back exactly as saved
        assertEquals(book, readBack)
        assertEquals(1, dao.count())
    }

    @Test
    fun freshDatabaseIsEmpty() = runTest {
        // No more made-up sample books: a new library starts empty
        val books = openDatabase().bookDao().observeAll().first()
        assertEquals(emptyList<BookEntity>(), books)
    }

    @Test
    fun findsDuplicatesByIdentifierOrFingerprint() = runTest {
        val dao = openDatabase().bookDao()
        dao.insert(sample("a", identifier = "urn:uuid:123", sha256 = "abc"))

        assertEquals("a", dao.findDuplicate("urn:uuid:123", "zzz")?.id) // same book ID inside the EPUB
        assertEquals("a", dao.findDuplicate(null, "abc")?.id)           // exactly the same file
        assertNull(dao.findDuplicate("urn:uuid:999", "zzz"))            // a different book
        assertNull(dao.findDuplicate("", null))                         // nothing to compare: never a match
    }

    @Test
    fun savesAndMovesTheBookmark() = runTest {
        val dao = openDatabase().bookDao()
        dao.insert(sample("a", identifier = null, sha256 = null))

        dao.saveBookmark("a", chapter = 11, sentence = 42, progress = 0.37f, updatedAt = 5_000L)
        dao.getById("a")!!.let { b ->
            assertEquals(11, b.bookmarkChapter)
            assertEquals(42, b.bookmarkSentence)
            assertEquals(0.37f, b.progress)
            assertEquals(5_000L, b.bookmarkUpdatedAt)
        }

        // Progress unknown (book still loading): the bookmark moves, the old progress stays
        dao.saveBookmark("a", chapter = 12, sentence = 0, progress = null, updatedAt = 6_000L)
        dao.getById("a")!!.let { b ->
            assertEquals(12, b.bookmarkChapter)
            assertEquals(0, b.bookmarkSentence)
            assertEquals(0.37f, b.progress)
            assertEquals(6_000L, b.bookmarkUpdatedAt)
        }
    }

    private fun sample(id: String, identifier: String?, sha256: String?) = BookEntity(
        id = id, title = "T", author = "A", coverPath = null, epubPath = "books/$id/book.epub",
        audioPaths = listOf("books/$id/audio-001.mp3"), progress = 0f, addedAt = 1L,
        epubIdentifier = identifier, epubSha256 = sha256,
    )
}
