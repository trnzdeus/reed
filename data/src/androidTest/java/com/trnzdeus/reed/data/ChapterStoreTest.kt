package com.trnzdeus.reed.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.data.db.ReedDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Saving the chapters the chapter finder found. */
@RunWith(AndroidJUnit4::class)
class ChapterStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var store: ChapterStore

    @Before
    fun setUp() = runTest {
        db = ReedDatabase.createInMemory(context)
        store = ChapterStore(db.audioChapterDao())
        db.bookDao().insert(
            BookEntity(
                id = "b1", title = "A Tiny Tale", author = "Ada", coverPath = null, epubPath = "books/b1/book.epub",
                audioPaths = listOf("books/b1/audio-001.m4b"), progress = 0f, addedAt = 1L,
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    private val chapters = listOf(
        BookChapter("Opening Credits", 0, 16_000),
        BookChapter("1", 16_000, 600_000, epubChapter = 5, epubTitle = "Chapter One", epubEnd = 9),
    )

    @Test
    fun notLookedForYetGivesNull() = runTest {
        assertNull(store.chapters("b1", finderVersion = 1))
    }

    @Test
    fun savedChaptersComeBackInOrder() = runTest {
        store.save("b1", 1, chapters)
        assertEquals(chapters, store.chapters("b1", 1))
        assertEquals(true, store.chapters("b1", 1)!!.first().isAudioOnly)
    }

    @Test
    fun aNewerFinderLooksAgainAndSavingReplaces() = runTest {
        store.save("b1", 1, chapters)
        assertNull(store.chapters("b1", finderVersion = 2))
        store.save("b1", 2, chapters.take(1))
        assertEquals(chapters.take(1), store.chapters("b1", 2))
    }

    @Test
    fun lookedButFoundNoneIsAnEmptyList() = runTest {
        store.save("b1", 1, emptyList())
        assertEquals(emptyList<BookChapter>(), store.chapters("b1", 1))
    }
}
