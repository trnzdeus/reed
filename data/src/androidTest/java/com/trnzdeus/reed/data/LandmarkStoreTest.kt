package com.trnzdeus.reed.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.data.db.ReedDatabase
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** "Narrator is here" corrections: saved with the rows they changed, undone exactly, gone with their book. */
@RunWith(AndroidJUnit4::class)
class LandmarkStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var sync: SyncStore
    private lateinit var store: LandmarkStore
    private val chapter = SyncedChapter(3, 0, 60_000, 4, syncedAt = 777, sentenceCount = 4, loudnessMs = 1, alignMs = 1)
    private val original = (0 until 4).map { SentenceStart(SentenceId(10, it), it * 10_000L) }

    @Before
    fun setUp() = runTest {
        db = ReedDatabase.createInMemory(context)
        sync = SyncStore(db.syncDao())
        store = LandmarkStore(db.landmarkDao(), sync)
        db.bookDao().insert(
            BookEntity(
                id = "b1", title = "A Tiny Tale", author = "Ada", coverPath = null, epubPath = "books/b1/book.epub",
                audioPaths = listOf("books/b1/audio-001.m4b"), progress = 0f, addedAt = 1L,
            ),
        )
        sync.save("b1", chapter, 10..10, original)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun rows() = sync.sentenceStarts("b1", 10..10)

    private suspend fun correct(sentence: Int, atMs: Long, createdAt: Long, moved: Map<Int, Long>, replaces: List<Landmark> = emptyList()): Long {
        val now = rows().associateBy { it.id.sentence }
        val old = moved.keys.map { now.getValue(it) }
        val new = moved.map { (s, ms) -> SentenceStart(SentenceId(10, s), ms) }
        return store.addUser("b1", SentenceId(10, sentence), atMs, createdAt, old, new, replaces, chapter.syncedAt)
    }

    @Test
    fun aCorrectionChangesOnlyItsRowsAndUndoPutsThemBackExactly() = runTest {
        val before = sync.version.value
        val id = correct(2, 21_500, 5, mapOf(2 to 21_000L, 3 to 32_000L))
        assertEquals(listOf(0L, 10_000, 21_000, 32_000), rows().map { it.startMs })
        assertTrue("screens hear that the map changed", sync.version.value > before)
        assertEquals(listOf(SentenceId(10, 2)), store.forBook("b1").map { it.sentence })
        val undone = store.undo(id, chapterSyncedNow = 777)!!
        assertTrue(undone.restoredTimings)
        assertEquals(original, rows())
        assertEquals(emptyList<Landmark>(), store.forBook("b1"))
    }

    /** Step 40c: clause starts inside the moved sentences change with a correction and come back exactly with Undo. */
    @Test
    fun clauseStartsChangeWithACorrectionAndComeBackWithUndo() = runTest {
        val oldClauses = listOf(ClauseStart(SentenceId(10, 2), 14, 24_000), ClauseStart(SentenceId(10, 2), 40, 27_000))
        sync.save("b1", chapter, 10..10, original, oldClauses)
        val moved = setOf(SentenceId(10, 2), SentenceId(10, 3))
        val now = rows().associateBy { it.id.sentence }
        val newClauses = listOf(ClauseStart(SentenceId(10, 2), 14, 25_000), ClauseStart(SentenceId(10, 3), 9, 35_000))
        val id = store.addUser(
            "b1", SentenceId(10, 2), 21_500, 5, listOf(now.getValue(2), now.getValue(3)),
            listOf(SentenceStart(SentenceId(10, 2), 21_000), SentenceStart(SentenceId(10, 3), 32_000)), emptyList(), chapter.syncedAt,
            moved, oldClauses, newClauses,
        )
        assertEquals(newClauses, sync.clauseStarts("b1", 10..10))
        store.undo(id, chapterSyncedNow = 777)
        assertEquals(original, rows())
        assertEquals(oldClauses, sync.clauseStarts("b1", 10..10))
    }

    @Test
    fun theUndoTextReadsOldAndNewForms() {
        val clauses = listOf(ClauseStart(SentenceId(10, 2), 14, 24_000))
        val text = LandmarkText.starts(listOf(SentenceStart(SentenceId(10, 2), 20_000))) + "," +
            LandmarkText.clauses(setOf(SentenceId(10, 2), SentenceId(10, 3)), clauses)
        assertEquals(listOf(SentenceStart(SentenceId(10, 2), 20_000)), LandmarkText.parseStarts(text))
        assertEquals(setOf(SentenceId(10, 2), SentenceId(10, 3)) to clauses, LandmarkText.parseClauses(text))
        // A correction saved before Step 40c has no clause entries
        assertEquals(emptySet<SentenceId>() to emptyList<ClauseStart>(), LandmarkText.parseClauses("10:225=4528817,10:226=4535007"))
    }

    @Test
    fun undoingOneThatReplacedAnOlderCorrectionBringsTheOlderOneBack() = runTest {
        correct(1, 12_000, 5, mapOf(1 to 11_000L))
        val older = store.forBook("b1").single()
        val id = correct(2, 15_000, 6, mapOf(2 to 14_000L), replaces = listOf(older))
        assertEquals(listOf(SentenceId(10, 2)), store.forBook("b1").map { it.sentence })
        store.undo(id, 777)
        assertEquals(listOf(older), store.forBook("b1"))
        assertEquals(listOf(0L, 11_000, 20_000, 30_000), rows().map { it.startMs })
    }

    @Test
    fun afterARecyncUndoOnlyRemovesTheCorrection() = runTest {
        val id = correct(2, 21_500, 5, mapOf(2 to 21_000L))
        val result = store.undo(id, chapterSyncedNow = 999)!! // the chapter was synced again since
        assertEquals(false, result.restoredTimings)
        assertEquals(21_000L, rows()[2].startMs)
        assertEquals(emptyList<Landmark>(), store.forBook("b1"))
    }

    @Test
    fun clearingUndoesNewestFirstAndEverythingIsAsBefore() = runTest {
        correct(1, 12_000, 5, mapOf(1 to 11_000L))
        correct(1, 12_500, 6, mapOf(1 to 12_000L, 2 to 23_000L)) // the same sentence again, then its neighbour moved
        store.userNewestFirst("b1").forEach { store.undo(it.id, 777) }
        assertEquals(original, rows())
        assertEquals(emptyList<Landmark>(), store.forBook("b1"))
    }

    @Test
    fun removingTheBookRemovesItsCorrections() = runTest {
        correct(2, 21_500, 5, mapOf(2 to 21_000L))
        db.bookDao().removeEverything("b1")
        assertEquals(emptyList<Landmark>(), store.forBook("b1"))
    }
}
