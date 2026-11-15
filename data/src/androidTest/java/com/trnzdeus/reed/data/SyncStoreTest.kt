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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Saving the sync map: a start time for every sentence of a synced chapter. */
@RunWith(AndroidJUnit4::class)
class SyncStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var store: SyncStore

    private val book = BookEntity(
        id = "b1", title = "A Tiny Tale", author = "Ada", coverPath = null, epubPath = "books/b1/book.epub",
        audioPaths = listOf("books/b1/audio-001.m4b"), progress = 0f, addedAt = 1L,
    )

    @Before
    fun setUp() = runTest {
        db = ReedDatabase.createInMemory(context)
        store = SyncStore(db.syncDao())
        db.bookDao().insert(book)
    }

    @After
    fun tearDown() = db.close()

    private fun chapter(version: Int = 1, count: Int = 3) = SyncedChapter(
        audioChapter = 3, startMs = 251_000, endMs = 844_000, engineVersion = version, syncedAt = 99, sentenceCount = count,
        loudnessMs = 7_300, alignMs = 120,
    )

    private val starts = listOf(
        SentenceStart(SentenceId(7, 0), 251_200),
        SentenceStart(SentenceId(7, 1), 254_900),
        SentenceStart(SentenceId(8, 0), 600_000), // the chapter's second file (page 8)
    )

    @Test
    fun notSyncedYetGivesNothing() = runTest {
        assertNull(store.syncedChapter("b1", 3))
        assertEquals(emptyList<SentenceStart>(), store.sentenceStarts("b1", 7..8))
    }

    @Test
    fun aSavedChapterComesBackInReadingOrder() = runTest {
        store.save("b1", chapter(), 7..8, starts.reversed())
        assertEquals(chapter(), store.syncedChapter("b1", 3))
        assertEquals(starts, store.sentenceStarts("b1", 7..8))
        assertEquals(starts.take(2), store.sentenceStarts("b1", 7..7))
    }

    /** Step 41: a chapter's learned narrator habits are saved with its sync and replaced (or dropped) by a re-sync. */
    @Test
    fun narratorHabitsGoWithTheChaptersSync() = runTest {
        val habits = ChapterHabits(3, 62.0, 106.0, 48.0, 38.0, 23.0, 120)
        store.save("b1", chapter(), 7..8, starts, habits = habits)
        assertEquals(listOf(habits), store.habits("b1"))
        store.save("b1", chapter(version = 2), 7..8, starts) // re-synced, nothing learned this time
        assertEquals(emptyList<ChapterHabits>(), store.habits("b1"))
    }

    @Test
    fun allSyncedChaptersOfABookComeBackInOrder() = runTest {
        assertEquals(emptyList<SyncedChapter>(), store.syncedChapters("b1"))
        val later = chapter().copy(audioChapter = 5, startMs = 900_000, endMs = 1_200_000)
        store.save("b1", later, 10..10, listOf(SentenceStart(SentenceId(10, 0), 900_100)))
        store.save("b1", chapter(), 7..8, starts)
        assertEquals(listOf(chapter(), later), store.syncedChapters("b1"))
    }

    @Test
    fun requestsAreKeptPerChapterAndClearedOneByOne() = runTest {
        store.request("b1", listOf(3, 4, 5), resync = false)
        store.request("b1", listOf(4), resync = true) // asking again for a re-sync replaces the plain request
        assertEquals(mapOf(3 to false, 4 to true, 5 to false), store.requests("b1"))
        store.clearRequest("b1", 4)
        assertEquals(mapOf(3 to false, 5 to false), store.observeRequests("b1").first())
        db.openHelper.writableDatabase.execSQL("DELETE FROM books WHERE id = 'b1'")
        assertEquals(emptyMap<Int, Boolean>(), store.requests("b1"))
    }

    @Test
    fun syncingAgainReplacesTheOldTimes() = runTest {
        store.save("b1", chapter(), 7..8, starts)
        val better = listOf(SentenceStart(SentenceId(7, 0), 251_150), SentenceStart(SentenceId(7, 1), 254_870))
        store.save("b1", chapter(version = 2, count = 2), 7..8, better)
        assertEquals(better, store.sentenceStarts("b1", 7..8)) // page 8's old time is gone too
        assertEquals(2, store.syncedChapter("b1", 3)!!.engineVersion)
    }

    @Test
    fun removingTheBookRemovesItsSync() = runTest {
        store.save("b1", chapter(), 7..8, starts)
        db.openHelper.writableDatabase.execSQL("DELETE FROM books WHERE id = 'b1'")
        assertNull(store.syncedChapter("b1", 3))
        assertEquals(emptyList<SentenceStart>(), store.sentenceStarts("b1", 7..8))
    }
}
