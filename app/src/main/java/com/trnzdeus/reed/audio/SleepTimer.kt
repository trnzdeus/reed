package com.trnzdeus.reed.audio

/** A running sleep timer. */
sealed interface SleepTimer {
    /** Stops after a number of minutes on the clock (real time, whatever the speed). [endsAtMs] = phone uptime clock. */
    data class Minutes(val endsAtMs: Long) : SleepTimer

    /** Stops at the end of the current audio file. */
    data object EndOfTrack : SleepTimer

    /** Stops at a place in the audio: the end of the current chapter, as file [fileIndex] + [positionMs] in that file. */
    data class AtPosition(val fileIndex: Int, val positionMs: Long) : SleepTimer
}

/** Pure sleep-timer maths, tested on the Mac. */
object SleepMath {
    /** The sound fades out over the last 5 seconds before pausing. */
    const val FADE_MS = 5_000L

    /** Options offered, in minutes. */
    val MINUTE_OPTIONS = listOf(15, 30, 45, 60)

    /**
     * Real (clock) time until the timer stops playback, or null if unknown.
     * For "end of track" and "end of chapter", that's the audio left until there, divided by the speed.
     * "End of chapter" gives null if you've jumped clearly past that chapter (more than [MOVED_ON_MS]): the timer is then
     * no longer meant for where you are.
     */
    fun remainingMs(
        timer: SleepTimer,
        nowMs: Long,
        fileDurationMs: Long?,
        filePositionMs: Long,
        speed: Float,
        fileIndex: Int = 0,
    ): Long? = when (timer) {
        is SleepTimer.Minutes -> (timer.endsAtMs - nowMs).coerceAtLeast(0L)
        SleepTimer.EndOfTrack -> fileDurationMs?.let { Speed.realTimeMs(it - filePositionMs, speed) }
        is SleepTimer.AtPosition -> when {
            fileIndex != timer.fileIndex -> null // in another file: moved on
            filePositionMs > timer.positionMs + MOVED_ON_MS -> null
            else -> Speed.realTimeMs(timer.positionMs - filePositionMs, speed)
        }
    }

    /** Jumping this far past the chapter's end means you moved on: an "end of chapter" timer switches itself off. */
    const val MOVED_ON_MS = 2_000L

    /** Volume during the fade: 1 until the last 5 s, then smoothly down to 0. */
    fun fadeVolume(remainingMs: Long): Float {
        if (remainingMs >= FADE_MS) return 1f
        val fraction = (remainingMs.coerceAtLeast(0L).toFloat() / FADE_MS)
        return fraction * fraction * (3 - 2 * fraction) // "smoothstep": gentle at both ends, no sudden drop
    }
}
