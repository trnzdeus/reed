package com.trnzdeus.reed.audio

/** A running sleep timer. */
sealed interface SleepTimer {
    /** Stops after a number of minutes on the clock (real time, whatever the speed). [endsAtMs] = phone uptime clock. */
    data class Minutes(val endsAtMs: Long) : SleepTimer

    /** Stops at the end of the current audio file ("end of chapter" comes later, with the chapter finder). */
    data object EndOfTrack : SleepTimer
}

/** Pure sleep-timer maths, tested on the Mac. */
object SleepMath {
    /** The sound fades out over the last 5 seconds before pausing. */
    const val FADE_MS = 5_000L

    /** Options offered, in minutes. */
    val MINUTE_OPTIONS = listOf(15, 30, 45, 60)

    /**
     * Real (clock) time until the timer stops playback, or null if unknown.
     * For "end of track", that's the audio left in the current file divided by the speed.
     */
    fun remainingMs(timer: SleepTimer, nowMs: Long, fileDurationMs: Long?, filePositionMs: Long, speed: Float): Long? =
        when (timer) {
            is SleepTimer.Minutes -> (timer.endsAtMs - nowMs).coerceAtLeast(0L)
            SleepTimer.EndOfTrack -> fileDurationMs?.let { Speed.realTimeMs(it - filePositionMs, speed) }
        }

    /** Volume during the fade: 1 until the last 5 s, then smoothly down to 0. */
    fun fadeVolume(remainingMs: Long): Float {
        if (remainingMs >= FADE_MS) return 1f
        val fraction = (remainingMs.coerceAtLeast(0L).toFloat() / FADE_MS)
        return fraction * fraction * (3 - 2 * fraction) // "smoothstep": gentle at both ends, no sudden drop
    }
}
