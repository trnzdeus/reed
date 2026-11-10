package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sync queue with a made-up library: what it prepares, in which order, and what it never redoes. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncQueueTest {

    /** 0 opening credits (audio only), 1…5 chapters, each a minute of audio. */
    private val chapters = List(6) { i -> BookChapter("Part $i", i * 60_000L, (i + 1) * 60_000L, if (i == 0) null else i + 1, null) }

    private inner class FakeLibrary(val books: List<Book>) : SyncQueue.Source {
        val saved = mutableMapOf<String, MutableList<SyncedChapter>>()
        /** Every chapter synced, in order, with whether it was waited for. */
        val synced = mutableListOf<Triple<String, Int, Boolean>>()
        /** Set to make syncing a chapter hang until cancelled (to test stopping it). */
        var hangOn: Pair<String, Int>? = null
        val started = mutableListOf<Pair<String, Int>>()

        override suspend fun books() = books
        override suspend fun chapters(bookId: String) = chapters
        override suspend fun synced(bookId: String) = saved[bookId].orEmpty()
        override suspend fun sync(bookId: String, audioChapter: Int, waitedFor: Boolean, post: (SyncStatus) -> Unit): SyncStatus {
            started += bookId to audioChapter
            if (hangOn == bookId to audioChapter) awaitCancellation()
            delay(1_000) // a second per chapter
            val c = chapters[audioChapter]
            saved.getOrPut(bookId) { mutableListOf() } += SyncedChapter(audioChapter, c.startMs, c.endMs, PauseRhythmAligner.ENGINE_VERSION, 0, 1, 0, 0)
            synced += Triple(bookId, audioChapter, waitedFor)
            return SyncStatus.Synced
        }
    }

    private fun book(id: String, lastUsed: Long = 0) = Book(id, id, "", 0f, audioFileCount = 1, bookmarkAt = lastUsed)

    // The queue runs in the test itself (work in backgroundScope would be skipped by advanceUntilIdle)
    private fun TestScope.queue(library: FakeLibrary) = SyncQueue(library, this)

    @Test
    fun theBackgroundWorkPreparesEveryChapterOnceThenFinishes() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        val queue = queue(library)
        queue.prepareAhead() // returns when nothing is left
        assertEquals((1..5).toList(), library.synced.map { it.second })
        assertTrue("prepared ahead = low priority", library.synced.none { it.third })

        library.synced.clear()
        queue.prepareAhead()
        assertEquals("nothing is ever redone", emptyList<Triple<String, Int, Boolean>>(), library.synced)
    }

    @Test
    fun withoutTheBackgroundWorkOnlyWhatYouWaitForIsPrepared() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        val queue = queue(library)
        queue.playing("a", 3)
        advanceUntilIdle()
        // The chapter playing (waited for, full speed), then the next one; the rest waits for the background work
        assertEquals(listOf(Triple("a", 3, true), Triple("a", 4, false)), library.synced)
        assertEquals(ChapterSyncState("a", 3, SyncStatus.Synced), queue.state.value)
    }

    @Test
    fun stoppingHalfwayKeepsEveryFinishedChapter() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        library.hangOn = "a" to 3
        val queue = queue(library)
        val work = launch { queue.prepareAhead() }
        advanceUntilIdle()
        assertEquals(listOf(1, 2), library.synced.map { it.second })
        work.cancel() // Android stops the background work (low battery)
        advanceUntilIdle()
        assertEquals(listOf(1, 2), library.saved["a"]!!.map { it.audioChapter })

        library.hangOn = null
        queue.prepareAhead() // later: carries on from the first unfinished chapter
        assertEquals(listOf(1, 2, 3, 4, 5), library.synced.map { it.second })
    }

    @Test
    fun aChapterYouJumpToGoesToTheFrontAndStopsTheOneBeingPreparedAhead() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        library.hangOn = "a" to 1
        val queue = queue(library)
        val work = launch { queue.prepareAhead() }
        advanceUntilIdle()
        assertEquals(listOf("a" to 1), library.started) // stuck preparing chapter 1 ahead
        library.hangOn = null
        queue.reading("a", 4) // you jump to chapter 4 while reading
        advanceUntilIdle()
        assertEquals(Triple("a", 4, true), library.synced.first())
        work.join()
        assertEquals((1..5).toSet(), library.saved["a"]!!.map { it.audioChapter }.toSet())
    }

    @Test
    fun theBookYouAreInComesBeforeOtherBooks() = runTest {
        val library = FakeLibrary(listOf(book("old", lastUsed = 1), book("recent", lastUsed = 2), book("open", lastUsed = 0)))
        val queue = queue(library)
        queue.reading("open", 2)
        queue.prepareAhead()
        val order = library.synced.map { it.first }.distinct()
        assertEquals(listOf("open", "recent", "old"), order)
        assertEquals(listOf(2, 3, 4, 5, 1), library.synced.filter { it.first == "open" }.map { it.second })
    }

    @Test
    fun aRemovedBookStopsAndIsNeverPrepared() = runTest {
        val library = FakeLibrary(listOf(book("a"), book("gone")))
        library.hangOn = "gone" to 1
        val queue = queue(library)
        queue.reading("gone", 1)
        advanceUntilIdle()
        queue.cancel("gone")
        val done = CompletableDeferred<Unit>()
        launch { queue.prepareAhead(); done.complete(Unit) }
        advanceUntilIdle()
        assertTrue(done.isCompleted)
        assertTrue(library.synced.none { it.first == "gone" })
        assertEquals(5, library.synced.count { it.first == "a" })
    }
}
