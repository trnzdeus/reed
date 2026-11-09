package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.SentenceStart
import com.trnzdeus.reed.epub.SentenceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Listen view's timing: which sentence is spoken now, the position between reports, bookmark ↔ audio. */
class ListenTimingTest {

    private fun s(n: Int) = SentenceId(7, n)
    private val timeline = SyncTimeline(listOf(SentenceStart(s(0), 30_000), SentenceStart(s(1), 31_500), SentenceStart(s(2), 36_000)))

    @Test
    fun theSentenceBeingSpoken() {
        assertEquals(-1, timeline.indexAt(29_999)) // before the first
        assertEquals(0, timeline.indexAt(30_000)) // exactly at its start
        assertEquals(0, timeline.indexAt(31_499))
        assertEquals(1, timeline.indexAt(31_500))
        assertEquals(2, timeline.indexAt(99_000_000)) // after the last: still the last
        assertEquals(s(1), timeline.sentenceAt(33_000))
        assertNull(timeline.sentenceAt(0))
        assertEquals(36_000L, timeline.startOf(s(2)))
        assertNull(timeline.startOf(s(9)))
        assertEquals(31_500L, timeline.startAt(1)) // this sentence's start and the next one's, for the sweep
        assertNull(timeline.startAt(3))
        assertEquals(-1, SyncTimeline(emptyList()).indexAt(1_000))
    }

    @Test
    fun aLongChapterIsFoundExactly() {
        val many = SyncTimeline(List(640) { SentenceStart(s(it), 1_000L * it + 5) })
        for (i in 0 until 640) assertEquals(i, many.indexAt(1_000L * i + 5 + 500))
    }

    private val ms = 1_000_000L // nanoseconds in a millisecond

    @Test
    fun betweenReportsThePositionMovesAtThePlaybackSpeed() {
        val p = PositionPredictor()
        p.report(10_000, atNanos = 0, speed = 1f, playing = true)
        assertEquals(10_100L, p.predict(100 * ms))
        p.report(10_000, atNanos = 0, speed = 3f, playing = true)
        assertEquals(10_300L, p.predict(100 * ms)) // 3×: three times as far
        p.report(10_000, atNanos = 0, speed = 3f, playing = false)
        assertEquals(10_000L, p.predict(900 * ms)) // paused: stays
    }

    @Test
    fun aReportSlightlyBehindIsEasedInNeverJumpingBack() {
        val p = PositionPredictor()
        p.report(10_000, atNanos = 0, speed = 1f, playing = true)
        val shown = p.predict(250 * ms) // 10 250
        p.report(10_150, atNanos = 250 * ms, speed = 1f, playing = true) // the player says 10 150: 100 ms behind
        var last = shown
        var t = 250 * ms
        while (t < 1_000 * ms) { // never backwards, frame by frame
            val now = p.predict(t)
            assertTrue("went back from $last to $now", now >= last)
            last = now; t += 16 * ms
        }
        assertEquals(10_150L + 750, p.predict(1_000 * ms)) // and then exactly the truth again
    }

    @Test
    fun aSeekIsFollowedAtOnce() {
        val p = PositionPredictor()
        p.report(10_000, atNanos = 0, speed = 1f, playing = true)
        p.report(2_000, atNanos = 100 * ms, speed = 1f, playing = true) // seek back 8 s
        assertEquals(2_000L, p.predict(100 * ms))
        p.report(60_000, atNanos = 200 * ms, speed = 1f, playing = true) // seek forward
        assertEquals(60_000L, p.predict(200 * ms))
    }

    // Like Dawnshard: credits (audio only), Prologue = page 7, Chapter 1 = page 9
    private val chapters = listOf(
        BookChapter("Opening Credits", 0, 15_000),
        BookChapter("Prologue", 15_000, 600_000, epubChapter = 7),
        BookChapter("1", 600_000, 1_800_000, epubChapter = 9),
    )

    @Test
    fun theSharedBookmarkInTheAudioAndBack() {
        // Synced: exactly the sentence
        assertEquals(31_500L, SentencePlace.audioFor(s(1), chapters, timeline))
        assertEquals(s(1), SentencePlace.sentenceFor(33_000, chapters, timeline))
        // Not synced (no map, or a sentence not in it): the chapter's start / its first page
        assertEquals(600_000L, SentencePlace.audioFor(SentenceId(9, 40), chapters, null))
        assertEquals(15_000L, SentencePlace.audioFor(SentenceId(8, 3), chapters, timeline)) // page 8 belongs to the Prologue
        assertEquals(SentenceId(9, 0), SentencePlace.sentenceFor(700_000, chapters, null))
        assertEquals(SentenceId(7, 0), SentencePlace.sentenceFor(20_000, chapters, timeline)) // before its first sentence
        assertEquals(SentenceId(7, 0), SentencePlace.sentenceFor(5_000, chapters, null)) // credits → the first narrated chapter
    }
}
