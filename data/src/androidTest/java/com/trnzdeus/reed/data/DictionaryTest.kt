package com.trnzdeus.reed.data

import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.data.db.ReedDatabase
import com.trnzdeus.reed.data.db.WordIndexDoneEntity
import com.trnzdeus.reed.data.db.WordIndexEntity
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The built-in dictionary on the phone (the real database shipped in the app, read-only) and the word index (a
 * throw-away database with made-up words).
 */
@RunWith(AndroidJUnit4::class)
class DictionaryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun aPastTenseFindsItsHeadwordSensesAndSounds() = runTest {
        val dictionary = Dictionary(context)
        dictionary.database() // copied once; not part of a lookup's time
        val began = SystemClock.elapsedRealtime()
        val warped = dictionary.lookup("warped")
        val took = SystemClock.elapsedRealtime() - began
        assertEquals("warp", warped.headword)
        assertEquals("warped", warped.from)
        assertTrue(warped.known)
        assertTrue(warped.senses.size in 1..3)
        assertEquals("W AO1 R P", warped.phonemes)
        assertTrue("a lookup takes $took ms", took < 150)
        assertEquals("mouse", dictionary.lookup("Mice").headword)
        assertNull("a headword as it is has no FROM", dictionary.lookup("ship").from)
    }

    @Test
    fun anInventedWordIsNotInTheDictionary() = runTest {
        val spren = Dictionary(context).lookup("spren")
        assertFalse(spren.known)
        assertEquals("spren", spren.headword)
        assertEquals(emptyList<WordSense>(), spren.senses)
        assertNull(spren.phonemes)
    }

    /** Step 40: a chapter's words in one go, each by its own form (sentence lengths need "walked", not "walk"). */
    @Test
    fun manyWordsPhonemesAtOnce() = runTest {
        val dictionary = Dictionary(context)
        dictionary.database()
        val words = List(1_500) { "word$it" } + listOf("walked", "reading", "didn't", "spren")
        val began = SystemClock.elapsedRealtime()
        val found = dictionary.phonemesFor(words)
        val took = SystemClock.elapsedRealtime() - began
        assertEquals("W AO1 K T", found["walked"])
        assertEquals("R IY1 D IH0 NG", found["reading"])
        assertEquals("D IH1 D AH0 N T", found["didn't"])
        assertEquals(setOf("walked", "reading", "didn't"), found.keys)
        assertTrue("1,504 words took $took ms", took < 1_000)
    }

    @Test
    fun theWordIndexListsEveryPlaceInReadingOrderAndGoesWithTheBook() = runTest {
        val db = ReedDatabase.createInMemory(context)
        db.bookDao().insert(BookEntity(id = "b1", title = "T", author = "A", coverPath = null, epubPath = "e", audioPaths = emptyList(), progress = 0f, addedAt = 1))
        val index = WordIndex(db.wordIndexDao(), Dictionary(context)) { null }
        db.wordIndexDao().replace(
            "b1",
            listOf(WordIndexEntity("b1", "ship", 9, 4, 0, 5), WordIndexEntity("b1", "ship", 2, 1, 7, 4), WordIndexEntity("b1", "sea", 2, 1, 0, 3)),
            WordIndexDoneEntity("b1", WordIndex.VERSION, 3, 1),
        )
        assertTrue(index.isBuilt("b1"))
        assertEquals(listOf(Mention(SentenceId(2, 1), 7, 4), Mention(SentenceId(9, 4), 0, 5)), index.mentions("b1", "ship"))
        db.bookDao().removeEverything("b1")
        assertEquals(emptyList<Mention>(), index.mentions("b1", "ship"))
        assertFalse(index.isBuilt("b1"))
        db.close()
    }
}
