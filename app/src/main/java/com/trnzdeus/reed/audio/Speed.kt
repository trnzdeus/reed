package com.trnzdeus.reed.audio

import com.trnzdeus.reed.sync.timeLeftSeconds
import kotlin.math.roundToLong

/** Listening speed: the steps on offer, labels, and turning audio time into real (clock) time. */
object Speed {
    /** 0.5× to 3.0× (CLAUDE.md). Media3 keeps the voice's pitch at every speed. */
    val STEPS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

    /** "1×", "1.5×", "0.75×" */
    fun label(speed: Float): String {
        val text = "%.2f".format(speed).trimEnd('0').trimEnd('.')
        return "$text×"
    }

    /**
     * How long [audioMs] of audio takes to hear at [speed]: 60 s of audio at 2× = 30 s on the clock.
     * Uses the same rule as the sync engine (CLAUDE.md: "time left" numbers are divided by the speed).
     */
    fun realTimeMs(audioMs: Long, speed: Float): Long =
        (timeLeftSeconds(audioMs.coerceAtLeast(0L) / 1000.0, speed.toDouble()) * 1000).roundToLong()

    /** The closest offered step (e.g. a speed saved by an older version, or 1.0 by default). */
    fun nearestStep(speed: Float): Float = STEPS.minBy { kotlin.math.abs(it - speed) }
}
