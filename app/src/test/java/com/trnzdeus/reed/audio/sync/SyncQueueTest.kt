package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.PrepareMode
import com.trnzdeus.reed.data.SyncedChapter
import com.trnzdeus.reed.data.TextRange
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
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

    private inner class FakeLibrary(val books: List<Book>, val clock: () -> Long = { 0L }) : SyncQueue.Source {
        val saved = mutableMapOf<String, MutableList<SyncedChapter>>()
        /** Every chapter synced, in order, with whether it was waited for. */
        val synced = mutableListOf<Triple<String, Int, Boolean>>()
        /** Set to make syncing a chapter hang until cancelled (to test stopping it). */
        var hangOn: Pair<String, Int>? = null
        val started = mutableListOf<Pair<String, Int>>()
        /** Step 41h: how many more times syncing a chapter fails (a damaged file); when (virtual time) each try was. */
        val failing = mutableMapOf<Pair<String, Int>, Int>()
        val tries = mutableListOf<Pair<Int, Long>>()

        override suspend fun books() = books
        override suspend fun chapters(bookId: String) = chapters
        override suspend fun synced(bookId: String) = saved[bookId].orEmpty()
        val requested = mutableMapOf<String, MutableMap<Int, Boolean>>()
        var allowed = true
        val forced = mutableListOf<Int>()
        override suspend fun requests(bookId: String) = requested[bookId].orEmpty().toMap()
        override suspend fun clearRequest(bookId: String, audioChapter: Int) { requested[bookId]?.remove(audioChapter) }
        override suspend fun aheadAllowed() = allowed

        // ---- Step 46: landmark passes and word passes (off unless a test switches them on)
        var landmarksAreOn = false
        var wordsAreOn = false
        override val landmarksOn get() = landmarksAreOn
        override val wordsOn get() = wordsAreOn
        var startsAreOn = false
        override val startsOn get() = startsAreOn
        /** Every landmark pass started, and those that finished. */
        val landmarkStarts = mutableListOf<Int>()
        val landmarkDone = mutableListOf<Int>()
        /** Every word job: (chapter, fromMs or null for a whole pass). */
        val wordJobs = mutableListOf<Pair<Int, Long?>>()
        val covered = mutableMapOf<Int, MutableList<LongRange>>()

        override suspend fun landmarks(bookId: String, audioChapter: Int, waitedFor: Boolean): SyncStatus {
            landmarkStarts += audioChapter
            delay(20_000) // a landmark pass takes a while (longer than the queue's 15 s look at the playhead)
            saved[bookId]?.replaceAll { if (it.audioChapter == audioChapter) it.copy(landmarkVersion = com.trnzdeus.reed.sync.landmarks.Landmarks.VERSION) else it }
            landmarkDone += audioChapter
            return SyncStatus.Synced
        }

        override suspend fun words(bookId: String, audioChapter: Int, fromMs: Long?, toMs: Long?, waitedFor: Boolean): SyncStatus {
            wordJobs += audioChapter to fromMs
            delay(2_000)
            val c = chapters[audioChapter]
            covered.getOrPut(audioChapter) { mutableListOf() } += if (fromMs != null) fromMs until toMs!! else c.startMs until c.endMs
            if (fromMs == null) saved[bookId]?.replaceAll {
                if (it.audioChapter == audioChapter) it.copy(wordVersion = com.trnzdeus.reed.sync.words.WordAligner.VERSION,
                    startVersion = if (startsAreOn) com.trnzdeus.reed.sync.words.StartRule.VERSION else it.startVersion) else it
            }
            return SyncStatus.Synced
        }

        override suspend fun wordCoverage(bookId: String, audioChapter: Int): List<LongRange> = covered[audioChapter].orEmpty()

        // ---- R3: the listening check (off unless a test switches it on)
        var openingsAreOn = false
        var openingFails = false
        val heardBooks = mutableSetOf<String>()
        /** Everything done, in order: "sync N" and "opening <book>". */
        val events = mutableListOf<String>()
        override suspend fun openingNeeded(bookId: String) = openingsAreOn && bookId !in heardBooks
        override suspend fun opening(bookId: String, waitedFor: Boolean): SyncStatus {
            events += "opening $bookId"
            delay(5_000)
            if (openingFails) return SyncStatus.Failed("no model")
            heardBooks += bookId
            return SyncStatus.Synced
        }

        override suspend fun sync(bookId: String, audioChapter: Int, waitedFor: Boolean, force: Boolean, post: (SyncStatus) -> Unit): SyncStatus {
            events += "sync $audioChapter"
            started += bookId to audioChapter
            tries += audioChapter to clock()
            if (force) forced += audioChapter
            val left = failing[bookId to audioChapter] ?: 0
            if (left > 0) {
                failing[bookId to audioChapter] = left - 1
                return SyncStatus.Failed("damaged file")
            }
            post(SyncStatus.Syncing(0.5f))
            if (hangOn == bookId to audioChapter) awaitCancellation()
            delay(1_000) // a second per chapter
            val c = chapters[audioChapter]
            saved.getOrPut(bookId) { mutableListOf() }.removeAll { it.audioChapter == audioChapter }
            saved.getOrPut(bookId) { mutableListOf() } += SyncedChapter(audioChapter, c.startMs, c.endMs, PauseRhythmAligner.ENGINE_VERSION, 0, 1, 0, 0)
            synced += Triple(bookId, audioChapter, waitedFor)
            return SyncStatus.Synced
        }
    }

    private fun book(id: String, lastUsed: Long = 0, mode: PrepareMode = PrepareMode.AUTOMATIC) =
        Book(id, id, "", 0f, audioFileCount = 1, bookmarkAt = lastUsed, prepareMode = mode)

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

    /**
     * W8d: a chapter whose saved sync was made for other text (the sections were found again; the audio stretch is the
     * same) isn't done: the pill shows it as preparing, so the queue must prepare it (it used to say "nothing left").
     */
    @Test
    fun aChapterWhoseTextChangedIsSyncedAgainNotLeftPreparingForever() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        library.saved["a"] = (1..5).map { i ->
            val c = chapters[i]
            val old = SyncedChapter(i, c.startMs, c.endMs, PauseRhythmAligner.ENGINE_VERSION, 0, 1, 0, 0)
            if (i == 3) old.copy(text = TextRange(SentenceId(3, 12), SentenceId(4, 0))) else old
        }.toMutableList()
        assertTrue("the pill's rule: chapter 3 isn't up to date", !ChapterText.isUpToDate(library.saved["a"]!![2], chapters[3]))
        queue(library).prepareAhead()
        assertEquals(listOf(3), library.synced.map { it.second })
    }

    // ---- R3: the listening check ----

    @Test
    fun theListeningCheckRunsOnceRightAfterTheChaptersYouWaitFor() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        library.openingsAreOn = true
        val queue = queue(library)
        queue.playing("a", 2)
        queue.prepareAhead()
        assertEquals(listOf("sync 2", "sync 3", "opening a"), library.events.take(3))
        assertEquals(1, library.events.count { it.startsWith("opening") })
        assertEquals("every chapter still prepared", (1..5).toSet(), library.synced.map { it.second }.toSet())
    }

    @Test
    fun aFailedListeningCheckIsNotRepeatedThisSessionAndNothingElseWaits() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        library.openingsAreOn = true
        library.openingFails = true
        val queue = queue(library)
        queue.prepareAhead()
        assertEquals(1, library.events.count { it.startsWith("opening") })
        assertEquals((1..5).toSet(), library.synced.map { it.second }.toSet())
        assertTrue("chapter 0's sync isn't confused with the check (it's audio only, never synced)", library.synced.none { it.second == 0 })
    }

    // ---- Step 41h: a chapter that fails is tried again, a little later each time ----

    private fun FakeLibrary.triesOf(chapter: Int) = tries.filter { it.first == chapter }.map { it.second }

    @Test
    fun aFailedChapterIsTriedAgainAfter30s2minAnd10minThenWaitsForRetry() = runTest {
        val library = FakeLibrary(listOf(book("a"))) { currentTime }
        library.failing["a" to 2] = Int.MAX_VALUE
        val queue = queue(library)
        queue.playing("a", 2)
        advanceUntilIdle()
        val at = library.triesOf(2)
        assertEquals("four tries in all", 4, at.size)
        assertEquals(listOf(30_000L, 120_000L, 600_000L), at.zipWithNext { x, y -> y - x })
        assertEquals("gave up: the panel shows Couldn't prepare", setOf("a" to 2), queue.failed.value)
        assertTrue("playing it still says it couldn't be synced", queue.state.value?.status is SyncStatus.Failed)
        assertTrue("the next chapter was prepared meanwhile", library.synced.any { it.second == 3 })

        advanceTimeBy(3_600_000)
        assertEquals("no more tries on its own after giving up", 4, library.triesOf(2).size)
    }

    @Test
    fun aChapterThatWorksOnALaterTryIsSavedAndForgotten() = runTest {
        val library = FakeLibrary(listOf(book("a"))) { currentTime }
        library.failing["a" to 2] = 2 // fails twice, works on the 3rd try (2 min 30 s later)
        val queue = queue(library)
        queue.playing("a", 2)
        advanceUntilIdle()
        assertEquals(listOf(0L, 30_000L, 150_000L), library.triesOf(2))
        assertTrue(library.saved["a"]!!.any { it.audioChapter == 2 })
        assertEquals(emptySet<Pair<String, Int>>(), queue.failed.value)
        assertEquals(ChapterSyncState("a", 2, SyncStatus.Synced), queue.state.value)
    }

    @Test
    fun retryTriesAChapterThatGaveUpStraightAway() = runTest {
        val library = FakeLibrary(listOf(book("a"))) { currentTime }
        library.failing["a" to 2] = 4 // every automatic try fails
        val queue = queue(library)
        queue.playing("a", 2)
        advanceUntilIdle()
        assertEquals(setOf("a" to 2), queue.failed.value)
        val before = currentTime
        queue.retry("a", 2) // the file was fixed; "Retry" in the Chapters panel
        advanceUntilIdle()
        assertEquals(before, library.triesOf(2).last())
        assertTrue(library.saved["a"]!!.any { it.audioChapter == 2 })
        assertEquals(emptySet<Pair<String, Int>>(), queue.failed.value)
    }

    @Test
    fun theBackgroundWorkStaysForATryStillToCome() = runTest {
        val library = FakeLibrary(listOf(book("a"))) { currentTime }
        library.failing["a" to 2] = 2 // fails twice; the 3rd try (2 min 30 s later) works
        val queue = queue(library)
        assertEquals(true, queue.prepareAhead()) // returns only when nothing is left, retries included
        assertEquals("the other chapters went on meanwhile, then 2 on its 3rd try", listOf(1, 3, 4, 5, 2), library.synced.map { it.second })
        assertEquals(listOf(0L, 30_000L, 150_000L), library.triesOf(2).map { it - library.triesOf(2).first() })
    }

    @Test
    fun theBackgroundWorkFinishesWhenAChapterGaveUp() = runTest {
        val library = FakeLibrary(listOf(book("a"))) { currentTime }
        library.failing["a" to 2] = Int.MAX_VALUE
        val queue = queue(library)
        assertEquals(true, queue.prepareAhead())
        assertEquals(4, library.triesOf(2).size)
        assertEquals(setOf("a" to 2), queue.failed.value)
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

    // ---- Step 31 ----

    @Test
    fun inIllPickModeTheBackgroundOnlyPreparesPickedChaptersAndClearsTheRequests() = runTest {
        val library = FakeLibrary(listOf(book("a", mode = PrepareMode.PICK)))
        library.requested["a"] = mutableMapOf(2 to false, 5 to false)
        val queue = queue(library)
        assertTrue(queue.prepareAhead())
        assertEquals(listOf(2, 5), library.synced.map { it.second })
        assertEquals(emptyMap<Int, Boolean>(), library.requested["a"])
        assertEquals(2, queue.finished.value)
    }

    @Test
    fun aResyncRedoesASyncedChapterWithoutThePillSayingPreparing() = runTest {
        val library = FakeLibrary(listOf(book("a", mode = PrepareMode.PICK)))
        val queue = queue(library)
        queue.playing("a", 3)
        advanceUntilIdle() // 3 (playing) and 4 (next) are synced
        library.requested["a"] = mutableMapOf(3 to true)
        val states = mutableListOf<SyncStatus>()
        val watch = launch { queue.state.collect { it?.let { s -> states += s.status } } }
        queue.prepareAhead()
        watch.cancel()
        assertEquals(listOf(3), library.forced)
        assertTrue("never 'preparing' during the re-sync", states.none { it is SyncStatus.Syncing })
        assertEquals(emptyMap<Int, Boolean>(), library.requested["a"])
    }

    @Test
    fun whenTheBatterySwitchesSayWaitNothingAheadRunsButTheChapterPlayingDoes() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        library.allowed = false
        val queue = queue(library)
        queue.playing("a", 1)
        assertEquals("the worker is told to try again later", false, queue.prepareAhead())
        assertEquals(listOf(1, 2), library.synced.map { it.second }) // playing + next only
        library.allowed = true
        assertTrue(queue.prepareAhead())
        assertEquals((1..5).toList(), library.synced.map { it.second })
    }

    @Test
    fun theChapterBeingPreparedIsReportedForTheChaptersPanel() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        library.hangOn = "a" to 1
        val queue = queue(library)
        val work = launch { queue.prepareAhead() }
        advanceUntilIdle()
        assertEquals(SyncQueue.Working("a", 1, 0.5f), queue.working.value) // the fake reports half way
        work.cancel()
        advanceUntilIdle()
        assertEquals(null, queue.working.value)
    }

    // ---- Step 46: catch-up bursts never stop the landmark pass they wait for ----

    @Test
    fun theChapterPlayingGetsItsLandmarksThenABurstNotALoopOfStops() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        library.landmarksAreOn = true
        library.wordsAreOn = true
        val queue = queue(library)
        queue.playing("a", 1)
        // playback reports its place 4× a second for a minute and a half (the chapter's sync, then its landmark pass)
        val ticks = launch {
            var at = 60_000L
            repeat(360) { queue.playhead("a", 1, at, isPlaying = true); delay(250); at += 250 }
        }
        val ahead = launch { queue.prepareAhead() }
        advanceTimeBy(90_000)
        ticks.cancel(); ahead.cancel()
        assertEquals("the landmark pass ran once, to the end (not stopped every 15 s)", listOf(1), library.landmarkStarts.filter { it == 1 })
        assertTrue("…and finished", 1 in library.landmarkDone)
        assertTrue("then a catch-up burst ahead of the playhead", library.wordJobs.any { it.first == 1 && it.second != null })
    }

    // ---- Step 47: sentence starts from the word times ----

    @Test
    fun chaptersWordTimedBeforeStep47GetTheirStartsCorrectedOnceInTheBackground() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        library.wordsAreOn = true
        library.startsAreOn = true
        // every chapter synced and word-timed already, its starts not yet corrected (as on the phones after the update)
        library.saved["a"] = chapters.drop(1).mapIndexed { k, c ->
            SyncedChapter(k + 1, c.startMs, c.endMs, PauseRhythmAligner.ENGINE_VERSION, 0, 1, 0, 0,
                wordVersion = com.trnzdeus.reed.sync.words.WordAligner.VERSION)
        }.toMutableList()
        val queue = queue(library)
        queue.prepareAhead()
        assertEquals("one word job per chapter (it finds the words done and corrects the starts)", (1..5).toList(), library.wordJobs.map { it.first }.sorted())
        assertTrue(library.saved.getValue("a").all { it.startVersion == com.trnzdeus.reed.sync.words.StartRule.VERSION })
        library.wordJobs.clear()
        queue.prepareAhead()
        assertEquals("never redone", emptyList<Pair<Int, Long?>>(), library.wordJobs)
    }

    @Test
    fun startsOffMeansNoExtraWork() = runTest {
        val library = FakeLibrary(listOf(book("a")))
        library.wordsAreOn = true
        library.saved["a"] = chapters.drop(1).mapIndexed { k, c ->
            SyncedChapter(k + 1, c.startMs, c.endMs, PauseRhythmAligner.ENGINE_VERSION, 0, 1, 0, 0,
                wordVersion = com.trnzdeus.reed.sync.words.WordAligner.VERSION)
        }.toMutableList()
        queue(library).prepareAhead()
        assertEquals(emptyList<Pair<Int, Long?>>(), library.wordJobs)
    }
}
