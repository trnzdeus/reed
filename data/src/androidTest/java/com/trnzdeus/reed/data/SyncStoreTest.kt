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
        // Step 41e: the chapter comes back with the text it was synced with
        assertEquals(chapter().copy(text = TextRange.ofPages(7, 9)), store.syncedChapter("b1", 3))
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
        assertEquals(listOf(chapter().copy(text = TextRange.ofPages(7, 9)), later.copy(text = TextRange.ofPages(10, 11))), store.syncedChapters("b1"))
    }

    /** Step 41e: two chapters in one file (A Christmas Carol's staves): saving one never wipes the other's sync. */
    @Test
    fun twoChaptersInOneFileKeepEachOthersSync() = runTest {
        val one = TextRange(SentenceId(1, 56), SentenceId(1, 459))
        val two = TextRange(SentenceId(1, 459), SentenceId(1, 838))
        val first = listOf(SentenceStart(SentenceId(1, 56), 10_000), SentenceStart(SentenceId(1, 458), 2_000_000))
        val second = listOf(SentenceStart(SentenceId(1, 459), 2_215_500), SentenceStart(SentenceId(1, 837), 4_200_000))
        store.save("b1", chapter().copy(audioChapter = 0, words = 6_418), one, first)
        store.save("b1", chapter().copy(audioChapter = 1, words = 6_160), two, second)
        assertEquals(first, store.sentenceStarts("b1", one))
        assertEquals(second, store.sentenceStarts("b1", two))
        assertEquals(first + second, store.sentenceStarts("b1", 1..1))
        // Re-syncing the first replaces only its own sentences
        val again = listOf(SentenceStart(SentenceId(1, 56), 11_000))
        store.save("b1", chapter().copy(audioChapter = 0, words = 6_418), one, again)
        assertEquals(again + second, store.sentenceStarts("b1", 1..1))
        assertEquals(one, store.syncedChapter("b1", 0)!!.text)
        assertEquals(6_160, store.syncedChapter("b1", 1)!!.words)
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

    // ---- Step 45: the landmark pass

    private fun heard(kept: Boolean, reason: String? = null) = AutoLandmark(SentenceId(7, 1), 254_850, 254_800, inside = false,
        kept = kept, reason = reason, score = 40, clipStartMs = 250_000, createdAt = 5)

    @Test
    fun aLandmarkPassSavesTheTimingsAndWhatItHeardTogether() = runTest {
        store.save("b1", chapter(), 7..8, starts)
        val better = starts.map { if (it.id == SentenceId(7, 1)) it.copy(startMs = 254_850) else it }
        val range = TextRange(SentenceId(7, 0), SentenceId(9, 0))
        store.saveLandmarkPass("b1", chapter().copy(landmarkVersion = 1), range, better, emptyList(), null,
            listOf(heard(true), heard(false, "speaking speed"), AutoLandmark(null, null, null, false, false, "weak match", 3, 400_000, 5)))
        assertEquals(1, store.syncedChapter("b1", 3)?.landmarkVersion)
        assertEquals(254_850, store.sentenceStarts("b1", 7..8).first { it.id == SentenceId(7, 1) }.startMs)
        val rows = store.autoLandmarks("b1", 3)
        assertEquals(3, rows.size)
        assertEquals(1, rows.count { it.kept })
        assertEquals(setOf("speaking speed", "weak match"), rows.mapNotNull { it.reason }.toSet())
    }

    @Test
    fun aChapterSyncedAgainForgetsItsLandmarksAndNeedsANewPass() = runTest {
        val range = TextRange(SentenceId(7, 0), SentenceId(9, 0))
        store.saveLandmarkPass("b1", chapter().copy(landmarkVersion = 1), range, starts, emptyList(), null, listOf(heard(true)))
        store.save("b1", chapter(), range, starts) // the normal pass again (e.g. a re-sync)
        assertNull(store.syncedChapter("b1", 3)?.landmarkVersion)
        assertEquals(emptyList<AutoLandmark>(), store.autoLandmarks("b1", 3))
    }

    @Test
    fun removingTheBookRemovesItsLandmarks() = runTest {
        val range = TextRange(SentenceId(7, 0), SentenceId(9, 0))
        store.saveLandmarkPass("b1", chapter().copy(landmarkVersion = 1), range, starts, emptyList(), null, listOf(heard(true)))
        db.bookDao().removeEverything("b1")
        assertEquals(emptyList<AutoLandmark>(), store.autoLandmarks("b1", 3))
    }

    // ---- Step 46: word timings ----

    private fun words() = listOf(
        WordTiming(SentenceId(7, 0), 0, 251_200, null),
        WordTiming(SentenceId(7, 0), 4, 251_500, 251_900),
        WordTiming(SentenceId(7, 1), 0, 254_900, null),
    )

    @Test
    fun aWordPieceSavesItsWordsAndItsProgressTogether() = runTest {
        store.save("b1", chapter(), 7..8, starts)
        store.saveWordPiece("b1", 3, WordPiece(251_000, 264_000, 3, null, 5), words())
        store.saveWordPiece("b1", 3, WordPiece(264_000, 277_000, 0, "decoder error", 6), emptyList())
        assertEquals(words(), store.wordTimings("b1", 3))
        assertEquals(listOf(3, 0), store.wordPieces("b1", 3).map { it.words })
        assertEquals("decoder error", store.wordPieces("b1", 3).last().failed)
        assertNull(store.syncedChapter("b1", 3)?.wordVersion)
        store.setWordVersion("b1", 3, 1)
        assertEquals(1, store.syncedChapter("b1", 3)?.wordVersion)
    }

    @Test
    fun aChapterSyncedAgainForgetsItsWordTimes() = runTest {
        store.save("b1", chapter(), 7..8, starts)
        store.saveWordPiece("b1", 3, WordPiece(251_000, 264_000, 3, null, 5), words())
        store.setWordVersion("b1", 3, 1)
        val range = TextRange(SentenceId(7, 0), SentenceId(9, 0))
        store.saveLandmarkPass("b1", chapter().copy(landmarkVersion = 1), range, starts, emptyList(), null, emptyList()) // timings changed
        assertEquals(emptyList<WordTiming>(), store.wordTimings("b1", 3))
        assertEquals(emptyList<WordPiece>(), store.wordPieces("b1", 3))
        assertNull(store.syncedChapter("b1", 3)?.wordVersion)
    }

    @Test
    fun aCorrectionForgetsTheWordTimesOfTheSentencesItMoves() = runTest {
        store.save("b1", chapter(), 7..8, starts)
        store.saveWordPiece("b1", 3, WordPiece(251_000, 264_000, 3, null, 5), words())
        store.setWordVersion("b1", 3, 1)
        val landmarks = LandmarkStore(db.landmarkDao(), store)
        val moved = SentenceStart(SentenceId(7, 1), 255_400)
        landmarks.addUser("b1", SentenceId(7, 1), 255_400, 7, listOf(starts[1]), listOf(moved), emptyList(), 99)
        assertEquals(words().filter { it.id != SentenceId(7, 1) }, store.wordTimings("b1", 3)) // only the moved sentence's
        assertNull(store.syncedChapter("b1", 3)?.wordVersion) // and the chapter's pass is done again
        // Step 47: …really again: its pieces no longer count as done, or the moved sentence's words would never come back
        assertEquals(emptyList<WordPiece>(), store.wordPieces("b1", 3))
    }

    @Test
    fun removingTheBookRemovesItsWordTimes() = runTest {
        store.save("b1", chapter(), 7..8, starts)
        store.saveWordPiece("b1", 3, WordPiece(251_000, 264_000, 3, null, 5), words())
        db.bookDao().removeEverything("b1")
        assertEquals(emptyList<WordTiming>(), store.wordTimings("b1", 3))
        assertEquals(emptyList<WordPiece>(), store.wordPieces("b1", 3))
    }

    // ---- Step 47: sentence starts from the word times ----

    @Test
    fun correctedStartsKeepTheWordTimesAndTheAlignersStart() = runTest {
        store.save("b1", chapter(), 7..8, starts)
        val w = words().map { it.copy(confidence = -0.2f) }
        store.saveWordPiece("b1", 3, WordPiece(251_000, 264_000, 3, null, 5), w)
        store.setWordVersion("b1", 3, 2)
        val range = TextRange(SentenceId(7, 0), SentenceId(9, 0))
        store.saveStartCorrections("b1", 3, listOf(StartRow(SentenceId(7, 1), 255_350, 254_900)), version = 1)
        assertEquals(listOf(251_200L, 255_350L, 600_000L), store.sentenceStarts("b1", range).map { it.startMs })
        assertEquals(listOf(null, 254_900L, null), store.startRows("b1", range).map { it.alignedMs })
        assertEquals(w, store.wordTimings("b1", 3)) // the word times stay
        assertEquals(1, store.syncedChapter("b1", 3)?.startVersion)
        assertEquals(2, store.syncedChapter("b1", 3)?.wordVersion)
    }

    @Test
    fun syncingAgainResetsTheCorrectedStarts() = runTest {
        store.save("b1", chapter(), 7..8, starts)
        store.saveStartCorrections("b1", 3, listOf(StartRow(SentenceId(7, 1), 255_350, 254_900)), version = 1)
        val range = TextRange(SentenceId(7, 0), SentenceId(9, 0))
        store.saveLandmarkPass("b1", store.syncedChapter("b1", 3)!!.copy(landmarkVersion = 1), range, starts, emptyList(), null, emptyList())
        assertEquals(listOf(null, null, null), store.startRows("b1", range).map { it.alignedMs })
        assertEquals(254_900L, store.sentenceStarts("b1", range)[1].startMs)
        assertNull(store.syncedChapter("b1", 3)?.startVersion)
    }

    @Test
    fun wordTimesFromOlderRulesAreForgottenTogether() = runTest {
        store.save("b1", chapter(), 7..8, starts)
        store.saveWordPiece("b1", 3, WordPiece(251_000, 264_000, 3, null, 5), words()) // no confidence: word rules v1
        store.setWordVersion("b1", 3, 1)
        assertEquals(true, store.hasOldWordTimings("b1", 3))
        store.forgetOldWords("b1", 3)
        assertEquals(emptyList<WordTiming>(), store.wordTimings("b1", 3))
        assertEquals(emptyList<WordPiece>(), store.wordPieces("b1", 3))
        assertNull(store.syncedChapter("b1", 3)?.wordVersion)
        assertEquals(false, store.hasOldWordTimings("b1", 3))
    }
}
