package com.trnzdeus.reed.data.db

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on the emulator (Room needs Android's real SQLite).
 * Every test gets a fresh in-memory database, so the app's real data is never touched.
 */
@RunWith(AndroidJUnit4::class)
class BookDaoTest {

    private var db: ReedDatabase? = null

    private fun openDatabase(seed: Boolean): ReedDatabase =
        ReedDatabase.createInMemory(ApplicationProvider.getApplicationContext(), seed).also { db = it }

    @After
    fun closeDatabase() {
        db?.close()
    }

    @Test
    fun savesBookAndReadsItBack() = runTest {
        val dao = openDatabase(seed = false).bookDao()
        val book = BookEntity(
            id = "test-1",
            title = "A Test of Ink",
            author = "Test Author",
            coverPath = "books/test-1/cover.jpg",
            epubPath = "books/test-1/book.epub",
            audioPaths = listOf("books/test-1/part1.mp3", "books/test-1/part2.mp3"),
            progress = 0.25f,
            addedAt = 1_793_534_400_000L,
        )

        dao.insert(book)
        val readBack = dao.getById("test-1")

        // Every field (including both audio paths, in order) must come back exactly as saved
        assertEquals(book, readBack)
        assertEquals(1, dao.count())
    }

    @Test
    fun firstCreationSeedsSampleBooks() = runTest {
        val dao = openDatabase(seed = true).bookDao()

        val books = dao.observeAll().first()

        // Newest first = the same order the Library has always shown
        assertEquals(listOf("fake-1", "fake-2", "fake-3", "fake-4", "fake-5", "fake-6"), books.map { it.id })
    }
}
