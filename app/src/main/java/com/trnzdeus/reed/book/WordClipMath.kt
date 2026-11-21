package com.trnzdeus.reed.book

import com.trnzdeus.reed.sync.align.SpokenLength
import com.trnzdeus.reed.sync.timing.SweepTiming

/** The stretch of audio the Narrator chip plays for one word (whole-book audio ms). */
data class WordClip(val fromMs: Long, val toMs: Long)

/**
 * Where one word is in the audio (pure, so it's tested on the Mac). The sentence's start and the next sentence's start
 * come from the sync map; inside the sentence, the word's time is its measured time when the chapter has word times
 * (Step 46), else estimated with the eye-flow's own weights (letters by the word's length, from its phonemes since Step 40;
 * pauses at commas). The clip starts [LEAD_MS] before the word and ends [TAIL_MS] after it, counted in audio
 * time at the current speed. No output latency is added (Step 35): the service stops when the player's position (which
 * already means "what's being heard now", Media3 takes Android's reported latency off) passes the end, so adding it
 * would count it twice.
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
        speed: Float,
        /** How long each word takes to say (Step 40: phonemes); null = syllables */
        length: SpokenLength? = null,
        /** Step 40c: clause starts inside the sentence, (character, ms after the sentence's start) */
        clauses: List<Pair<Int, Long>> = emptyList(),
        /** Step 46: the sentence's word times (ms after its start): the word's own start and end instead of an estimate */
        words: List<SweepTiming.Word> = emptyList(),
    ): WordClip {
        val span = (nextSentenceStartMs - sentenceStartMs).coerceAtLeast(1)
        val timing = SweepTiming.of(sentenceText, length, clauses, words, span)
        val start = sentenceStartMs + timing.startMsOf(wordStart, span)
        val end = sentenceStartMs + timing.endMsOf(wordEnd, span)
        // Real-time padding becomes more audio at a faster speed: 0.25 s of listening at 2× is 0.5 s of audio
        val tail = (TAIL_MS * speed.coerceAtLeast(0.5f)).toLong()
        val lead = (LEAD_MS * speed.coerceAtLeast(0.5f)).toLong()
        return WordClip((start - lead).coerceAtLeast(0), end + tail)
    }
}
