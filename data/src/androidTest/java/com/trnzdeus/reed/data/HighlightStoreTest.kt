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

/** Highlights and notes: saved as text places, replaced in one go (merging, removing, Undo), gone with their book. */
@RunWith(AndroidJUnit4::class)
class HighlightStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var store: HighlightStore
    private var clock = 100L

    @Before
    fun setUp() = runTest {
        db = ReedDatabase.createInMemory(context)
        store = HighlightStore(db.highlightDao()) { clock }
        db.bookDao().insert(
            BookEntity(
                id = "b1", title = "A Tiny Tale", author = "Ada", coverPath = null, epubPath = "books/b1/book.epub",
                audioPaths = listOf("books/b1/audio-001.m4b"), progress = 0f, addedAt = 1L,
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    private fun h(fromSentence: Int, fromOffset: Int, toSentence: Int, toOffset: Int, chapter: Int = 9, note: String? = null) =
        Highlight(0, TextAnchor(SentenceId(chapter, fromSentence), fromOffset), TextAnchor(SentenceId(chapter, toSentence), toOffset), note, 50, 50)

    @Test
    fun highlightsComeBackInReadingOrderWithTheirTextPlaces() = runTest {
        store.replace("b1", emptyList(), listOf(h(7, 3, 8, 10), h(2, 0, 2, 5, note = "first")))
        val saved = store.observe("b1").first()
        assertEquals(listOf(SentenceId(9, 2), SentenceId(9, 7)), saved.map { it.start.sentence })
        assertEquals(TextAnchor(SentenceId(9, 8), 10), saved[1].end)
        assertEquals("first", saved[0].note)
    }

    @Test
    fun replacingIsAllOrNothingAndUndoPutsTheExactRowsBack() = runTest {
        val (a, b) = store.replace("b1", emptyList(), listOf(h(1, 0, 1, 4, note = "kept"), h(1, 6, 1, 9)))
        // A merge: both replaced by one
        val (merged) = store.replace("b1", listOf(a.id, b.id), listOf(h(1, 0, 1, 9, note = "kept")))
        assertEquals(listOf(merged), store.observe("b1").first())
        // Undo: the merged one goes, the two old ones come back with their ids, notes and times
        store.replace("b1", listOf(merged.id), listOf(a, b))
        assertEquals(listOf(a, b), store.observe("b1").first())
    }

    @Test
    fun aNoteCanBeSetAndClearedAndTheChangeTimeMoves() = runTest {
        val (a) = store.replace("b1", emptyList(), listOf(h(3, 0, 3, 8)))
        clock = 200
        store.setNote("b1", a.id, "  Look this up later ")
        val noted = store.observe("b1").first().single()
        assertEquals("Look this up later", noted.note)
        assertEquals(200L, noted.updatedAt)
        assertEquals(50L, noted.createdAt)
        store.setNote("b1", a.id, "   ") // an empty note keeps just the highlight
        val plain = store.observe("b1").first().single()
        assertNull(plain.note)
        assertEquals(a.start, plain.start)
    }

    @Test
    fun removingTheBookRemovesItsHighlights() = runTest {
        store.replace("b1", emptyList(), listOf(h(1, 0, 1, 4, note = "gone too")))
        db.bookDao().removeEverything("b1")
        assertEquals(emptyList<Highlight>(), store.observe("b1").first())
    }
}
