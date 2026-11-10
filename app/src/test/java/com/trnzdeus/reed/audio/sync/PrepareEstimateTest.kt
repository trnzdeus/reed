package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.SyncedChapter
import org.junit.Assert.assertEquals
import org.junit.Test

class PrepareEstimateTest {
    /** A chapter of [audioMin] minutes that took [tookS] seconds (measuring + aligning). */
    private fun synced(audioMin: Double, tookS: Double) =
        SyncedChapter(0, 0, (audioMin * 60_000).toLong(), 4, 0, 1, (tookS * 900).toLong(), (tookS * 100).toLong())

    @Test
    fun theSpeedIsTheMedianOfRecentChapters() {
        // 20 min in 30 s = 40×, 10 min in 12 s = 50×, 5 min in 30 s = 10× (a slow one): median 40×
        assertEquals(40.0, PrepareEstimate.timesRealTime(listOf(synced(20.0, 30.0), synced(10.0, 12.0), synced(5.0, 30.0))), 0.01)
    }

    @Test
    fun withoutAnyMeasurementsItGuessesCautiously() {
        assertEquals(PrepareEstimate.UNKNOWN_TIMES_REAL_TIME, PrepareEstimate.timesRealTime(emptyList()), 0.0)
    }

    @Test
    fun sixTwentyMinuteChaptersAtFortyTimesTakeAboutThreeMinutes() {
        val ms = PrepareEstimate.millis(List(6) { 20 * 60_000L }, timesRealTime = 40.0)
        assertEquals(6 * 30_000L + 6 * PrepareEstimate.TEXT_MS_PER_CHAPTER, ms)
        assertEquals("~4 min", PrepareEstimate.label(ms)) // 3 min 3 s rounds up
    }

    @Test
    fun labels() {
        assertEquals("under 1 min", PrepareEstimate.label(59_000))
        assertEquals("~1 min", PrepareEstimate.label(60_000))
        assertEquals("~2 min", PrepareEstimate.label(61_000))
        assertEquals("~1 h", PrepareEstimate.label(3_600_000))
        assertEquals("~1 h 5 min", PrepareEstimate.label(3_900_000))
    }
}
