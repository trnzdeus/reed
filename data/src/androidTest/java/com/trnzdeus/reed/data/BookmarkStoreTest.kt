package com.trnzdeus.reed.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.data.db.ReedDatabase
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Bookmarks: saved once per sentence, listed in reading order, removed one by one, gone with their book. */
@RunWith(AndroidJUnit4::class)
class BookmarkStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var store: BookmarkStore
    private var clock = 100L

    @Before
    fun setUp() = runTest {
        db = ReedDatabase.createInMemory(context)
        store = BookmarkStore(db.bookmarkDao()) { clock++ }
        db.bookDao().insert(
            BookEntity(
                id = "b1", title = "A Tiny Tale", author = "Ada", coverPath = null, epubPath = "books/b1/book.epub",
                audioPaths = listOf("books/b1/audio-001.m4b"), progress = 0f, addedAt = 1L,
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun bookmarksComeBackInReadingOrderAndASentenceIsOnlyBookmarkedOnce() = runTest {
        store.add("b1", SentenceId(9, 4))
        store.add("b1", SentenceId(2, 7))
        val again = store.add("b1", SentenceId(9, 4))
        assertEquals("the first time is kept", 100L, again.createdAt)
        assertEquals(listOf(Bookmark(SentenceId(2, 7), 101), Bookmark(SentenceId(9, 4), 100)), store.observe("b1").first())
    }

    @Test
    fun removingOneKeepsTheOthersAndUndoPutsItBackWithItsTime() = runTest {
        store.add("b1", SentenceId(1, 0))
        store.add("b1", SentenceId(3, 2))
        store.remove("b1", SentenceId(1, 0))
        assertEquals(listOf(SentenceId(3, 2)), store.observe("b1").first().map { it.id })
        store.add("b1", SentenceId(1, 0), createdAt = 100)
        assertEquals(Bookmark(SentenceId(1, 0), 100), store.observe("b1").first().first())
    }

    @Test
    fun everyAddAndRemoveIsAnnounced() = runTest {
        val events = mutableListOf<BookmarkEvent>()
        // Listening all the time, in the background (the usual way to test a stream of events)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.events.toList(events) }
        store.add("b1", SentenceId(5, 1))
        store.add("b1", SentenceId(5, 1)) // already there: nothing new to say
        store.add("b1", SentenceId(6, 0), announce = false) // an Undo: not news
        store.remove("b1", SentenceId(5, 1))
        advanceUntilIdle()
        assertEquals(
            listOf(BookmarkEvent.Added("b1", Bookmark(SentenceId(5, 1), 100)), BookmarkEvent.Removed("b1", Bookmark(SentenceId(5, 1), 100))),
            events,
        )
    }

    @Test
    fun removingTheBookRemovesItsBookmarks() = runTest {
        store.add("b1", SentenceId(1, 0))
        db.bookDao().removeEverything("b1")
        assertEquals(emptyList<Bookmark>(), store.observe("b1").first())
    }
}
