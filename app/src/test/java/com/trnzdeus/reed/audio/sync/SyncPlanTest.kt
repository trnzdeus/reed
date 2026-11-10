package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.audio.sync.SyncPlan.BookState
import com.trnzdeus.reed.audio.sync.SyncPlan.Kind
import com.trnzdeus.reed.audio.sync.SyncPlan.Pick
import com.trnzdeus.reed.data.BookChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun anOlderEnginesSyncIsRedoneOnlyForTheChapterYouAreIn() {
        // 3 and 4 were synced by an older engine: kept when preparing ahead, redone when you play 3
        val state = BookState("b", book, upToDate = setOf(1, 2, 5, 6), saved = setOf(1, 2, 3, 4, 5, 6))
        assertEquals(emptyList<Pair<Int, Kind>>(), order(state))
        assertEquals(listOf(3 to Kind.NOW), order(state.copy(playing = 3)))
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
}
