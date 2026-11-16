package com.trnzdeus.reed.sync.chapters

/**
 * Step 41e, "don't pretend": a sanity check of one synced chapter. Its text and its audio must fit together at a pace a
 * narrator could speak. If they disagree far more than any narrator's pace could explain (the wrong text was matched to
 * the audio, as A Christmas Carol's four staves in one 37-minute file were in Step 41d), the sentence highlight there
 * would be a confident lie: Reed follows at chapter level instead and says "Sync unsure".
 *
 * Chosen by principle, not tuned: audiobooks are read at about 130–180 words a minute, and hardly any narrator goes
 * below ~100 or above ~230. Unsure means outside 75–320: more than about twice off a usual pace either way.
 */
object SectionCheck {
    const val MIN_WPM = 75.0
    const val MAX_WPM = 320.0

    /** Too short to judge (credits, a title page, a dedication): never called unsure. */
    const val MIN_AUDIO_MS = 120_000L
    const val MIN_WORDS = 200

    /** @param wpm the chapter's words per minute of audio; [unsure] = outside [MIN_WPM]…[MAX_WPM] */
    data class Result(val words: Int, val audioMs: Long, val wpm: Double, val unsure: Boolean) {
        /** For the log: "28,412 words in 36.9 min = 770 wpm (narrators: 75–320)". */
        fun describe(): String = "%,d words in %.1f min = %.0f wpm (narrators: %.0f–%.0f)".format(words, audioMs / 60_000.0, wpm, MIN_WPM, MAX_WPM)
    }

    fun check(words: Int, audioMs: Long): Result {
        val wpm = if (audioMs > 0) words / (audioMs / 60_000.0) else 0.0
        val judged = audioMs >= MIN_AUDIO_MS && words >= MIN_WORDS
        return Result(words, audioMs, wpm, unsure = judged && (wpm < MIN_WPM || wpm > MAX_WPM))
    }
}
