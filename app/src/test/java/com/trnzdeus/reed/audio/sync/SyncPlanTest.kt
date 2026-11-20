package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.audio.sync.SyncPlan.BookState
import com.trnzdeus.reed.audio.sync.SyncPlan.Kind
import com.trnzdeus.reed.audio.sync.SyncPlan.Pick
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.PrepareMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlanTest {

    /** Like Dawnshard: 0 opening credits (audio only), 1…6 chapters on pages 2…7, 7 end credits (audio only). */
    private val book = List(8) { i ->
        val text = i in 1..6
        BookChapter("Part $i", i * 60_000L, (i + 1) * 60_000L, if (text) i + 1 else null, if (text) "Chapter $i" else null)
    }

    private fun order(state: BookState) = SyncPlan.order(state).map { it.audioChapter to it.kind }

    @Test
    fun aNewBookIsPreparedFromTheStartSkippingCredits() {
        assertEquals((1..6).map { it to Kind.AHEAD }, order(BookState("b", book, upToDate = emptySet())))
    }

    @Test
    fun theChapterPlayingThenTheNextComeFirstThenTheRestWrappingRound() {
        assertEquals(
            listOf(4 to Kind.NOW, 5 to Kind.NOW, 6 to Kind.AHEAD, 1 to Kind.AHEAD, 2 to Kind.AHEAD, 3 to Kind.AHEAD),
            order(BookState("b", book, upToDate = emptySet(), playing = 4)),
        )
    }

    @Test
    fun aChapterOpenedWhileReadingGoesRightAfterThePlayingOne() {
        assertEquals(
            listOf(2 to Kind.NOW, 6 to Kind.NOW, 3 to Kind.NOW, 4 to Kind.AHEAD, 5 to Kind.AHEAD, 1 to Kind.AHEAD),
            order(BookState("b", book, upToDate = emptySet(), playing = 2, reading = 6)),
        )
    }

    @Test
    fun finishedChaptersAreNeverRedone() {
        assertEquals(listOf(5 to Kind.NOW, 1 to Kind.AHEAD, 3 to Kind.AHEAD), order(BookState("b", book, setOf(2, 4, 6), playing = 4)))
    }

    @Test
    fun anOlderEnginesSyncIsRedoneLastInTheBackgroundAndAtOnceForTheChapterYouAreIn() {
        // Step 40: 3 and 4 were synced by an older engine: redone ahead after the chapters with no sync at all (1 has
        // none), as re-syncs (the old sync stays in use until then); at once when you play 3
        val state = BookState("b", book, upToDate = setOf(2, 5, 6), saved = setOf(2, 3, 4, 5, 6))
        assertEquals(listOf(1 to Kind.AHEAD, 3 to Kind.AHEAD, 4 to Kind.AHEAD), order(state))
        assertEquals(listOf(false, true, true), SyncPlan.order(state).map { it.resync })
        assertEquals(listOf(3 to Kind.NOW, 1 to Kind.AHEAD, 4 to Kind.AHEAD), order(state.copy(playing = 3)))
        assertEquals(Pick("b", 3, Kind.NOW, resync = true), SyncPlan.order(state.copy(playing = 3)).first())
    }

    @Test
    fun illPickModeNeverRedoesOlderSyncsByItself() {
        val state = BookState("b", book, upToDate = setOf(2, 5, 6), saved = setOf(2, 3, 4, 5, 6), mode = PrepareMode.PICK)
        assertEquals(emptyList<Pair<Int, Kind>>(), order(state))
        assertEquals(listOf(3 to Kind.NOW), order(state.copy(playing = 3))) // the chapter you're in still is
    }

    @Test
    fun theBookmarkSetsWhereAnotherBookStarts() {
        assertEquals(listOf(5, 6, 1, 2, 3, 4), order(BookState("b", book, emptySet(), bookmark = 5)).map { it.first })
    }

    @Test
    fun textWithoutAudioIsSkipped() {
        // An omnibus: the audio stops covering the book after page 4 (chapters 4…6 are other books)
        val omnibus = book.mapIndexed { i, c -> if (i == 3) c.copy(epubEnd = 5) else c }.take(4) +
            book.drop(4).map { it.copy(epubChapter = null, epubTitle = null) }
        assertEquals(listOf(1, 2, 3), order(BookState("b", omnibus, emptySet())).map { it.first })
        assertEquals(false, SyncPlan.hasText(omnibus, 0))
    }

    @Test
    fun nextPrefersWhatYouAreWaitingForAndOnlyPreparesAheadWhenAllowed() {
        val inIt = BookState("a", book, upToDate = (1..6).toSet() - 3, playing = 3)
        val other = BookState("b", book, upToDate = emptySet())
        assertEquals(Pick("a", 3, Kind.NOW), SyncPlan.next(listOf(inIt, other), ahead = false))
        val done = inIt.copy(upToDate = (1..6).toSet())
        assertNull(SyncPlan.next(listOf(done, other), ahead = false))
        assertEquals(Pick("b", 1, Kind.AHEAD), SyncPlan.next(listOf(done, other), ahead = true))
        assertEquals(Pick("b", 2, Kind.AHEAD), SyncPlan.next(listOf(done, other), ahead = true, skip = setOf("b" to 1)))
    }

    // ---- Step 31: the two modes, picked chapters, re-sync ----

    @Test
    fun inIllPickModeOnlyWhatYouAreInAndWhatYouPickedIsPrepared() {
        val pick = BookState("b", book, upToDate = emptySet(), playing = 2, mode = PrepareMode.PICK)
        assertEquals(listOf(2 to Kind.NOW, 3 to Kind.NOW), order(pick))
        assertEquals(
            "picked ones from where you are, wrapping round",
            listOf(2 to Kind.NOW, 3 to Kind.NOW, 5 to Kind.AHEAD, 1 to Kind.AHEAD),
            order(pick.copy(requests = mapOf(1 to false, 5 to false))),
        )
        assertEquals(emptyList<Pair<Int, Kind>>(), order(BookState("b", book, emptySet(), mode = PrepareMode.PICK)))
    }

    @Test
    fun inAutomaticModePickedChaptersComeBeforeTheRest() {
        val state = BookState("b", book, upToDate = emptySet(), bookmark = 1, requests = mapOf(5 to false))
        assertEquals(listOf(5, 1, 2, 3, 4, 6), order(state).map { it.first })
    }

    @Test
    fun aResyncIsWantedEvenThoughTheChapterIsSynced() {
        val state = BookState("b", book, upToDate = (1..6).toSet(), mode = PrepareMode.PICK, requests = mapOf(4 to true))
        assertEquals(listOf(Pick("b", 4, Kind.AHEAD, resync = true)), SyncPlan.order(state))
        // a picked chapter that is already ready needs nothing
        assertEquals(emptyList<Pick>(), SyncPlan.order(state.copy(requests = mapOf(4 to false))))
    }

    // ---- Step 45: landmark passes

    private fun steps(state: BookState) = SyncPlan.order(state).map { (if (it.landmarks) "L" else "S") + it.audioChapter + if (it.kind == Kind.NOW) "!" else "" }

    @Test
    fun landmarksComeRightAfterTheSyncsOfTheChaptersYoureInNeverBefore() {
        // chapters 4 and 5 synced and wanting landmarks; 4 playing; the rest not synced
        val state = BookState("b", book, upToDate = setOf(4, 5), playing = 4, needsLandmarks = setOf(4, 5))
        assertEquals(listOf("L4", "L5", "S6", "S1", "S2", "S3"), steps(state))
    }

    @Test
    fun theRestGetLandmarksAfterEveryChaptersOwnSyncAndBeforeOlderEnginesRedos() {
        val state = BookState("b", book, upToDate = setOf(1, 2, 3), saved = setOf(1, 2, 3, 6), playing = 1, needsLandmarks = setOf(2, 3))
        // 1 playing (synced, landmarks done), 2 next (landmarks), then unsynced 4, 5, then landmarks of 3, then 6's redo
        assertEquals(listOf("L2", "S4", "S5", "L3", "S6"), steps(state))
    }

    @Test
    fun landmarksAreNeverWorkThatSkipsTheBatterySwitches() {
        val state = BookState("b", book, upToDate = (1..6).toSet(), playing = 3, needsLandmarks = (1..6).toSet())
        assertTrue(SyncPlan.order(state).all { it.kind == Kind.AHEAD && it.landmarks })
        assertEquals(null, SyncPlan.next(listOf(state), ahead = false))
    }

    @Test
    fun inIllPickModeOnlyTheChaptersYoureInAndAskedForGetLandmarks() {
        val state = BookState("b", book, upToDate = (1..6).toSet(), playing = 3, mode = PrepareMode.PICK, needsLandmarks = (1..6).toSet(), requests = mapOf(6 to false))
        assertEquals(listOf("L3", "L4", "L6"), steps(state))
    }

    @Test
    fun withLandmarksOffNothingChanges() {
        val state = BookState("b", book, upToDate = setOf(2, 5, 6), saved = setOf(2, 3, 4, 5, 6), playing = 4)
        assertEquals(SyncPlan.order(state).map { it.copy() }, SyncPlan.order(state.copy(needsLandmarks = emptySet())))
        assertTrue(SyncPlan.order(state).none { it.landmarks })
    }

    @Test
    fun aFailedLandmarkPassIsSkippedWithoutSkippingTheChaptersSync() {
        val state = BookState("b", book, upToDate = setOf(4), playing = 4, needsLandmarks = setOf(4))
        val next = SyncPlan.next(listOf(state), ahead = true, skipLandmarks = setOf("b" to 4))
        assertEquals(SyncPlan.Pick("b", 5, Kind.NOW), next)
    }
}
