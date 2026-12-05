package com.trnzdeus.reed.sync.pictures

import com.trnzdeus.reed.sync.words.Scores
import com.trnzdeus.reed.sync.words.Tokens

/**
 * Step 52c (docs/plan-step-52c.md): the start of the first sentence after a picture the narrator reads. The pause aligner
 * doesn't know the picture's words are spoken there, so it puts that sentence too early (TEST 51: 5–20 s). The picture
 * pass already runs the path over the window with the text AND the picture's lines ([PictureLineRule.decide]); this rule
 * takes the frame of that sentence's first word as its new start, but only when ALL of these hold:
 *  1. not [fixed]: no "Narrator is here" correction on it or next to it, and not a kept automatic landmark;
 *  2. the path timed the sentence's first words ([LEAD_WORDS], or all of a shorter sentence), in order;
 *  3. EARS: the whole words the model hears on those frames match them ([PictureLineRule.similarity] ≥
 *     [PictureLineRule.MATCH], at least [PictureLineRule.MIN_LETTERS] letters), as for picture lines;
 *  4. order: after the last read line's last word started, after the old start (a move is always LATER, so the
 *     highlight never goes back), and before the next sentence's start (no reordering);
 *  5. the move is more than [MIN_SHIFT_MS] (smaller ones are Step 47's job).
 * Pure maths. Any change to these is a new [VERSION].
 */
object PictureStartRule {
    /** Saved with every move (`picture_starts.rule_version`). */
    const val VERSION = 1
    const val LEAD_WORDS = 3
    const val MIN_SHIFT_MS = 300L

    enum class Why { MOVED, FIXED, NO_WORDS, EARS, BEFORE_LINES, NOT_LATER, PAST_NEXT, TOO_CLOSE }

    /** [toMs]: the new start (whole-book ms) when [why] is MOVED; [sim] / [heard]: what the ears compared. */
    data class Result(val toMs: Long?, val why: Why, val sim: Double? = null, val heard: String? = null)

    /**
     * [s] / [tokens]: the window's scores; [sentenceWords]: the sentence's [SpokenWords]; [wordFrames]: the path's word
     * index → first frame for that sentence (`Decision.text`); [lastLineFrame]: the first frame of the last read line's
     * last word; [windowStartMs]: the window's start (whole-book ms); [oldStartMs]: the sentence's start before any
     * correction (the aligner's); [nextStartMs]: the next sentence's start in the sync map (or the chapter's end).
     */
    fun check(
        s: Scores,
        tokens: Tokens,
        sentenceWords: List<String>,
        wordFrames: Map<Int, Int>,
        lastLineFrame: Int,
        windowStartMs: Long,
        oldStartMs: Long,
        nextStartMs: Long?,
        fixed: Boolean,
    ): Result {
        if (fixed) return Result(null, Why.FIXED)
        val lead = sentenceWords.take(LEAD_WORDS)
        if (lead.isEmpty()) return Result(null, Why.NO_WORDS)
        val frames = lead.indices.map { wordFrames[it] ?: return Result(null, Why.NO_WORDS) }
        if (frames.zipWithNext().any { (a, b) -> b <= a }) return Result(null, Why.NO_WORDS)
        val heard = PictureLineRule.heardWords(s, tokens, frames.first(), frames.last())
        val sim = PictureLineRule.similarity(lead, heard)
        val letters = lead.sumOf { it.codePointCount(0, it.length) }
        if (letters < PictureLineRule.MIN_LETTERS || sim < PictureLineRule.MATCH) {
            return Result(null, Why.EARS, sim, heard.joinToString(" "))
        }
        val at = windowStartMs + frames.first().toLong() * Scores.FRAME_MS
        val why = when {
            frames.first() <= lastLineFrame -> Why.BEFORE_LINES
            at <= oldStartMs -> Why.NOT_LATER
            nextStartMs != null && at >= nextStartMs -> Why.PAST_NEXT
            at - oldStartMs <= MIN_SHIFT_MS -> Why.TOO_CLOSE
            else -> Why.MOVED
        }
        return Result(if (why == Why.MOVED) at else null, why, sim, heard.joinToString(" "))
    }
}
