package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.SyncedChapter
import kotlin.math.ceil
import kotlin.math.roundToLong

/**
 * "Prepare 6 chapters · ~2 min" (Step 31): how long preparing will take on THIS phone, worked out from how fast it synced
 * chapters before (every synced chapter saves its audio length and how long measuring + aligning took). Pure.
 */
object PrepareEstimate {
    /** How many recent chapters to look at. */
    const val RECENT = 12
    /** Before any chapter was synced on this phone: a cautious guess (the emulator does ~45×, a slow phone ~10×). */
    const val UNKNOWN_TIMES_REAL_TIME = 10.0
    /** Reading a chapter's text from the EPUB (not in the saved timings). */
    const val TEXT_MS_PER_CHAPTER = 500L

    /** This phone's syncing speed (× real time): the median over the [RECENT] most recent chapters. */
    fun timesRealTime(recent: List<SyncedChapter>): Double {
        val speeds = recent.take(RECENT)
            .filter { it.loudnessMs + it.alignMs > 0 && it.endMs > it.startMs }
            .map { (it.endMs - it.startMs).toDouble() / (it.loudnessMs + it.alignMs) }
            .sorted()
        if (speeds.isEmpty()) return UNKNOWN_TIMES_REAL_TIME
        val mid = speeds.size / 2
        return if (speeds.size % 2 == 1) speeds[mid] else (speeds[mid - 1] + speeds[mid]) / 2
    }

    /** How long preparing chapters of these audio lengths (ms) takes, in ms. */
    fun millis(audioLengthsMs: List<Long>, timesRealTime: Double): Long =
        audioLengthsMs.sumOf { (it / timesRealTime).roundToLong() + TEXT_MS_PER_CHAPTER }

    /** "under 1 min", "~2 min", "~1 h 5 min" (rounded up to whole minutes, so it's rarely too optimistic). */
    fun label(ms: Long): String {
        val minutes = ceil(ms / 60_000.0).toLong()
        return when {
            ms < 60_000 -> "under 1 min"
            minutes < 60 -> "~$minutes min"
            minutes % 60 == 0L -> "~${minutes / 60} h"
            else -> "~${minutes / 60} h ${minutes % 60} min"
        }
    }
}
