package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.PrepareSettings

/**
 * The battery switches (Step 31), for background preparing only: never for the chapter you're in or the next one.
 * Pure, so it's tested on the Mac.
 */
object PrepareRules {
    const val LOW_BATTERY_PERCENT = 20

    /**
     * May chapters be prepared ahead now? [levelPercent] 0–100 (null = unknown: allowed), [charging] plugged in.
     * "Pause below 20%" doesn't apply while charging (then the battery isn't being drained).
     */
    fun aheadAllowed(settings: PrepareSettings, levelPercent: Int?, charging: Boolean): Boolean = when {
        settings.onlyWhileCharging && !charging -> false
        settings.pauseBelow20 && !charging && levelPercent != null && levelPercent < LOW_BATTERY_PERCENT -> false
        else -> true
    }

    /**
     * Step 46: may a catch-up burst run (the word times just ahead of the playhead)? Playback is waiting for it, so
     * "Only while charging" doesn't stop it; "Pause below 20%" does (off the charger).
     */
    fun burstAllowed(settings: PrepareSettings, levelPercent: Int?, charging: Boolean): Boolean =
        !(settings.pauseBelow20 && !charging && levelPercent != null && levelPercent < LOW_BATTERY_PERCENT)

    /** Why preparing ahead is waiting, for the log (null = it isn't). */
    fun waitingFor(settings: PrepareSettings, levelPercent: Int?, charging: Boolean): String? = when {
        settings.onlyWhileCharging && !charging -> "the charger"
        !aheadAllowed(settings, levelPercent, charging) -> "the battery to be above $LOW_BATTERY_PERCENT%"
        else -> null
    }
}
