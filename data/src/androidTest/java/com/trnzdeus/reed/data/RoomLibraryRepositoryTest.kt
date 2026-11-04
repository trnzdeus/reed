package com.trnzdeus.reed.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.data.db.ReedDatabase
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Saving and restoring the reading position through the repository the app uses. */
@RunWith(AndroidJUnit4::class)
class RoomLibraryRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var repository: RoomLibraryRepository

    @Before
    fun setUp() = runTest {
        db = ReedDatabase.createInMemory(context)
        repository = RoomLibraryRepository(db.bookDao(), context.filesDir, now = { 9_000L })
        db.bookDao().insert(
            BookEntity(
                id = "b1", title = "A Tiny Tale", author = "Ada", coverPath = null, epubPath = "books/b1/book.epub",
                audioPaths = listOf("books/b1/audio-001.mp3"), progress = 0f, addedAt = 1L,
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun aNewBookHasNoBookmarkAndIsNotStarted() = runTest {
        assertNull(repository.bookForReading("b1")!!.bookmark)
        assertFalse(repository.books().first().single().started)
    }

    @Test
    fun savedPositionComesBackWhenTheBookIsOpenedAgain() = runTest {
        repository.saveReadingPosition("b1", SentenceId(11, 42), progress = 0.37f)

        // "Reopening": ask for the book again, as the Reader does
        assertEquals(SentenceId(11, 42), repository.bookForReading("b1")!!.bookmark)
        val inLibrary = repository.books().first().single()
        assertTrue(inLibrary.started)
        assertEquals(0.37f, inLibrary.progress)
        assertEquals(9_000L, db.bookDao().getById("b1")!!.bookmarkUpdatedAt)
    }

    @Test
    fun startingAtTheVeryBeginningCountsAsStarted() = runTest {
        repository.saveReadingPosition("b1", SentenceId(0, 0), progress = 0f)
        val inLibrary = repository.books().first().single()
        assertTrue(inLibrary.started) // shown as "0%", not "New"
        assertEquals(0f, inLibrary.progress)
    }
}
