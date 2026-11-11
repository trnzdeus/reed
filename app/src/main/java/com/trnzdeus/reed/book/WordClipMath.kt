package com.trnzdeus.reed.book

import com.trnzdeus.reed.sync.timing.SweepTiming

/** The stretch of audio the Narrator chip plays for one word (whole-book audio ms). */
data class WordClip(val fromMs: Long, val toMs: Long)

/**
 * Where one word is in the audio (pure, so it's tested on the Mac). The sentence's start and the next sentence's start
 * come from the sync map; inside the sentence, the word's time is estimated with the eye-flow's own weights (letters by
 * syllables, pauses at commas). The clip starts [LEAD_MS] before the word and ends [TAIL_MS] after it, plus the delay
 * Android reports for the sound output (so Bluetooth earphones don't cut off the end), counted in audio time at the
 * current speed.
 */
object WordClipMath {
    const val LEAD_MS = 250L
    const val TAIL_MS = 250L

    fun clip(
        sentenceText: String,
        wordStart: Int,
        wordEnd: Int,
        sentenceStartMs: Long,
        nextSentenceStartMs: Long,
        outputLatencyMs: Int,
        speed: Float,
    ): WordClip {
        val span = (nextSentenceStartMs - sentenceStartMs).coerceAtLeast(1)
        val timing = SweepTiming.of(sentenceText)
        val start = sentenceStartMs + timing.startMsOf(wordStart, span)
        val end = sentenceStartMs + timing.endMsOf(wordEnd, span)
        // Real-time padding becomes more audio at a faster speed: 0.25 s of listening at 2× is 0.5 s of audio
        val tail = ((TAIL_MS + outputLatencyMs.coerceAtLeast(0)) * speed.coerceAtLeast(0.5f)).toLong()
        val lead = (LEAD_MS * speed.coerceAtLeast(0.5f)).toLong()
        return WordClip((start - lead).coerceAtLeast(0), end + tail)
    }
}
