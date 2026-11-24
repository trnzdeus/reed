package com.trnzdeus.reed.sync.words

import com.trnzdeus.reed.sync.align.FRAME_MS
import com.trnzdeus.reed.sync.align.LoudnessFrames
import com.trnzdeus.reed.sync.align.PauseMap
import com.trnzdeus.reed.sync.align.Pauses
import com.trnzdeus.reed.sync.landmarks.Landmarks
import com.trnzdeus.reed.sync.landmarks.SpokenWords

/**
 * When one word is spoken (Step 46): word [char] of sentence [sentenceIndex] (its place in the chapter) starts at
 * [startMs] (chapter ms), and its voice ends at [endMs] when a real pause follows it (null: the speech runs straight on).
 * Step 47 (word rules v2): [confidence], how sure the model is (mean log-probability of the word's pieces, 0 = certain);
 * [onsetMs], for a word that follows a pause, the voice onset there (chapter ms; the landmark snap), else null.
 */
data class WordTime(
    val sentenceIndex: Int,
    val char: Int,
    val startMs: Long,
    val endMs: Long?,
    val confidence: Float? = null,
    val onsetMs: Long? = null,
)

/** The 15 s pieces a chapter is aligned in (docs/results-words.md). */
object WordPlan {
    /**
     * Piece [startMs]..[endMs] of chapter time; only words starting in [keepFromMs]..[keepToMs) are kept from it (the
     * pieces overlap, and a word cut by a piece's edge is kept from its neighbour). The text window: sentences
     * [firstSentence]..[lastSentence], those the sync map puts in the piece plus a margin.
     */
    data class Piece(val startMs: Long, val endMs: Long, val keepFromMs: Long, val keepToMs: Long, val firstSentence: Int, val lastSentence: Int)

    data class Settings(val pieceMs: Long = 15_000, val overlapMs: Long = 2_000, val marginSentences: Int = 1)

    /**
     * Pieces covering [fromMs]..[toMs] of a chapter [chapterMs] long, whose sentences start at [starts] (chapter ms, in
     * order). The whole chapter by default; a catch-up burst asks for a stretch.
     */
    fun pieces(chapterMs: Long, starts: List<Long>, settings: Settings = Settings(), fromMs: Long = 0, toMs: Long = chapterMs): List<Piece> {
        if (starts.isEmpty() || chapterMs <= 0) return emptyList()
        val step = settings.pieceMs - settings.overlapMs
        val out = ArrayList<Piece>()
        var a = fromMs.coerceIn(0, chapterMs)
        val end = toMs.coerceIn(a, chapterMs)
        while (a < end) {
            val b = minOf(a + settings.pieceMs, chapterMs)
            val keepFrom = if (a == fromMs.coerceIn(0, chapterMs)) a else a + settings.overlapMs / 2
            val last = b >= end
            val keepTo = if (last) b else b - settings.overlapMs / 2
            // sentences whose span [start_i, start_i+1) touches the piece, plus the margin
            var first = starts.indexOfLast { it <= a }.coerceAtLeast(0)
            var lastS = starts.indexOfLast { it < b }.coerceAtLeast(first)
            first = (first - settings.marginSentences).coerceAtLeast(0)
            lastS = (lastS + settings.marginSentences).coerceAtMost(starts.size - 1)
            out += Piece(a, b, keepFrom, keepTo, first, lastS)
            if (last) break
            a += step
        }
        return out
    }
}

/** Aligns the known words of one piece to its sound (Step 46). */
object WordAligner {
    /** Raise when the word rules change in a way that changes results: chapters done with an older one are redone. */
    const val VERSION = 2 // 2 (Step 47): each word's confidence and voice onset, for sentence starts

    data class Settings(
        /** Snap a word that follows a pause to the voice onset (CTC hears starts ~68 ms early after a pause; Step 44). */
        val snapAfterPause: Boolean = false, // chosen on Dawnshard's tuning set: 40 ms off vs 47 ms snapped (docs/results-words.md)
        val snap: Landmarks.Settings = Landmarks.Settings(),
    )

    /** One piece's outcome: its word times, and how many of the window's words couldn't be spelled with the model's pieces. */
    data class Result(val words: List<WordTime>, val unspellable: Int)

    /**
     * @param texts the chapter's sentences (the window [WordPlan.Piece.firstSentence]..[WordPlan.Piece.lastSentence] is used)
     * @param samples the piece's sound, 16 kHz mono
     * @param scores the model's scores for it
     */
    fun align(piece: WordPlan.Piece, texts: List<String>, samples: FloatArray, scores: Scores, tokens: Tokens, settings: Settings = Settings()): Result {
        // the window's words, each spelled with the model's pieces
        val sentenceOf = ArrayList<Int>()
        val charOf = ArrayList<Int>()
        val pieceTokens = ArrayList<Int>()
        val wordOf = ArrayList<Int>()
        val first = ArrayList<Boolean>()
        var unspellable = 0
        for (s in piece.firstSentence..piece.lastSentence) {
            var lastChar = -1
            for (w in SpokenWords.of(texts[s])) {
                val spelled = tokens.spell(w.word)
                if (spelled == null) { unspellable++; continue }
                val wi = sentenceOf.size
                // a number's spoken words share its character: the first of them carries the time
                sentenceOf += s
                charOf += if (w.char == lastChar) -1 else w.char
                lastChar = w.char
                spelled.forEachIndexed { k, t -> pieceTokens += t; wordOf += wi; first += k == 0 }
            }
        }
        if (pieceTokens.isEmpty() || scores.frames == 0) return Result(emptyList(), unspellable)
        val aligned = CtcAligner.align(scores, pieceTokens.toIntArray(), wordOf.toIntArray(), first.toBooleanArray(), tokens.blank)
        // the piece's own loudness: pauses for snapping and for where a word's voice ends
        val pauses = pausesOf(samples)
        val timed = aligned.entries.sortedBy { it.key }.filter { charOf[it.key] >= 0 }.map { (wi, a) ->
            val heard = a.frame.toLong() * Scores.FRAME_MS
            val at = if (settings.snapAfterPause) Landmarks.onsetNear(heard, pauses, settings.snap, pauses.minPauseFrames) ?: heard else heard
            Triple(wi, at, heard)
        }
        val out = ArrayList<WordTime>()
        for ((k, t) in timed.withIndex()) {
            val (wi, at, heard) = t
            val ms = piece.startMs + at
            if (ms < piece.keepFromMs || ms >= piece.keepToMs) continue
            // the voice ends where a real pause starts before the next timed word
            val nextAt = timed.getOrNull(k + 1)?.second
            val end = nextAt?.let { n -> pauses.pauses.firstOrNull { it.start * FRAME_MS >= at && it.end * FRAME_MS <= n }?.let { it.start * FRAME_MS } }
            val onset = Landmarks.onsetNear(heard, pauses, settings.snap, pauses.minPauseFrames)
            out += WordTime(sentenceOf[wi], charOf[wi], ms, end?.let { piece.startMs + it }, aligned.getValue(wi).confidence, onset?.let { piece.startMs + it })
        }
        return Result(out, unspellable)
    }

    fun pausesOf(samples16k: FloatArray): PauseMap {
        val us = samples16k.size * 1_000_000L / Fbank.RATE
        val frames = LoudnessFrames(0, us)
        frames.addFloat(samples16k, samples16k.size, 1, Fbank.RATE, 0)
        return Pauses.detect(frames.result())
    }

    /**
     * Words kept from several pieces, put in order and made consistent: one time per word (the first piece that kept it),
     * times never going backwards in reading order.
     */
    fun merge(words: List<WordTime>): List<WordTime> {
        val byWord = LinkedHashMap<Pair<Int, Int>, WordTime>()
        for (w in words) byWord.putIfAbsent(w.sentenceIndex to w.char, w)
        val sorted = byWord.values.sortedWith(compareBy({ it.sentenceIndex }, { it.char }))
        val out = ArrayList<WordTime>()
        for (w in sorted) {
            if (out.isNotEmpty() && w.startMs <= out.last().startMs) continue // out of order: left to the estimate
            if (out.isNotEmpty()) {
                val prev = out.last()
                if (prev.endMs != null && prev.endMs > w.startMs) out[out.size - 1] = prev.copy(endMs = null)
            }
            out += w
        }
        return out
    }
}
