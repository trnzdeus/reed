package com.trnzdeus.reed.audio.sync

import java.util.Locale

/**
 * How long syncing one audio chapter took, part by part (Step 30: measure before speeding anything up).
 * [textMs] reading the chapter's sentences from the EPUB, [decodeMs] measuring the audio's loudness (decoding),
 * [alignMs] matching sentences to pauses, [audioMs] how long the chapter is when played at 1×.
 */
data class SyncTimings(val audioMs: Long, val textMs: Long, val decodeMs: Long, val alignMs: Long) {
    val totalMs: Long get() = textMs + decodeMs + alignMs

    /** How many times faster than listening (at 1×) the sync ran: 600 s of audio synced in 30 s = 20×. */
    val timesRealTime: Double get() = if (totalMs <= 0) Double.POSITIVE_INFINITY else audioMs.toDouble() / totalMs

    /** The slowest part's name. */
    val slowest: String get() = listOf("text" to textMs, "decode" to decodeMs, "align" to alignMs).maxBy { it.second }.first

    /** One log line, the same for every chapter, easy to compare between emulator and phone. */
    fun logLine(label: String): String = String.format(
        Locale.US,
        "%s: audio %.1f s | text %d ms | decode %d ms | align %d ms | total %d ms | %.1f× real time | slowest: %s",
        label, audioMs / 1000.0, textMs, decodeMs, alignMs, totalMs, timesRealTime, slowest,
    )

    companion object {
        /**
         * The 4× rule (CLAUDE.md "Testing on devices") for preparing chapters ahead: the phone (about 4× slower) must
         * finish a chapter before it's reached even at 3× playback, so the emulator needs at least 4 × 3 = 12× real time.
         */
        const val EMULATOR_TARGET_TIMES_REAL_TIME = 12.0
    }
}
