package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.ClauseStart
import com.trnzdeus.reed.data.SentenceStart
import com.trnzdeus.reed.data.WordTiming
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.sync.timing.SweepTiming

/**
 * The sync map of one audio chapter, ready for fast look-ups: which sentence is being spoken at a moment of the audio.
 * The Listen view asks this every screen frame (60 times a second), so it's a binary search: halving the list each step,
 * ~10 steps for 640 sentences, instead of checking every sentence. Pure, so it's tested on the Mac.
 */
class SyncTimeline(starts: List<SentenceStart>, clauses: List<ClauseStart> = emptyList(), words: List<WordTiming> = emptyList()) {
    /** Sorted by start time (the aligner keeps reading order, so normally it already is). */
    private val sorted = starts.sortedBy { it.startMs }
    private val times = LongArray(sorted.size) { sorted[it].startMs }
    private val byId = sorted.withIndex().associate { (i, s) -> s.id to i }

    val size: Int get() = sorted.size
    val isEmpty: Boolean get() = sorted.isEmpty()

    /** The index of the sentence being spoken at [positionMs] (the last one starting at or before it); −1 before the first. */
    fun indexAt(positionMs: Long): Int {
        var lo = 0
        var hi = times.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (times[mid] <= positionMs) {
                found = mid; lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    /** The sentence being spoken at [positionMs], or null before the first one. */
    fun sentenceAt(positionMs: Long): SentenceId? = indexAt(positionMs).takeIf { it >= 0 }?.let { sorted[it].id }

    /** Where [id] starts (whole-book audio ms), or null if it isn't in this chapter's map. */
    fun startOf(id: SentenceId): Long? = byId[id]?.let { times[it] }

    fun idAt(index: Int): SentenceId = sorted[index].id

    /** Where [id] is in this timeline, or null. */
    fun indexOf(id: SentenceId): Int? = byId[id]

    /** Where the sentence at [index] starts (whole-book audio ms), or null past either end. */
    fun startAt(index: Int): Long? = times.getOrNull(index)

    private val clausesById = clauses.groupBy { it.id }

    /**
     * Step 40c: where clauses start inside the sentence at [index], as (character, ms after the sentence's start): anchors
     * for the eye-flow sweep. Empty when the sentence has none (or its chapter was synced before engine v7).
     */
    fun clausesAt(index: Int): List<Pair<Int, Long>> {
        val start = times.getOrNull(index) ?: return emptyList()
        return clausesById[sorted[index].id].orEmpty().map { it.charStart to it.startMs - start }
    }

    private val wordsById = words.groupBy { it.id }

    /** Step 46: how many words of this chapter have times (the developer screen). */
    val timedWords: Int = words.size

    /**
     * Step 46: the word times of the sentence at [index] (ms after the sentence's start), for the eye-flow sweep; empty
     * when it has none (not done yet, a failed piece, or a "sync unsure" chapter).
     */
    fun wordsAt(index: Int): List<SweepTiming.Word> {
        val start = times.getOrNull(index) ?: return emptyList()
        return wordsById[sorted[index].id].orEmpty().map { SweepTiming.Word(it.char, it.startMs - start, it.endMs?.let { e -> e - start }) }
    }
}

/**
 * Step 47: when a new timeline replaces the old one while a sentence is being spoken (starts corrected from the word
 * times, a catch-up burst), the highlight never goes back: the sentence being spoken ([id], which started at [fromMs] in
 * the old timeline) stays until the new timeline reaches a later one. A jump back in the audio (to before [fromMs]) ends
 * the hold at once. Pure, so it's tested on the Mac.
 */
class SentenceHold(private var id: SentenceId?, private val fromMs: Long) {
    /** The index to show at [atMs], given the new timeline's own answer [index]. */
    fun index(timeline: SyncTimeline, index: Int, atMs: Long): Int {
        val held = id?.let { timeline.indexOf(it) } ?: return index
        if (atMs < fromMs || index >= held) {
            id = null
            return index
        }
        return held
    }
}
