package com.trnzdeus.reed.sync.landmarks

import com.trnzdeus.reed.sync.align.Anchor
import com.trnzdeus.reed.sync.align.FRAME_MS
import com.trnzdeus.reed.sync.align.PauseMap
import com.trnzdeus.reed.sync.align.StartPreference
import kotlin.math.abs

/**
 * Landmarks (Step 45, CLAUDE.md "Step 4"): sentence starts heard by the speech model, turned into anchors for the
 * pause-rhythm aligner. Everything here is plain Kotlin on plain data (words + ms); the model itself lives in :speech.
 *
 * All times are ms of the chapter's own audio (as the aligner uses them).
 */
object Landmarks {
    /** Raise when the landmark rules change in a way that changes results: chapters prepared with an older one are redone. */
    const val VERSION = 1

    data class Settings(
        /** Snap a heard sentence start to the nearest voice onset (a pause's end) within this much (CTC starts ~68 ms early). */
        val snapBeforeMs: Long = 150,
        val snapAfterMs: Long = 250,
        /** With no onset that near: the recogniser's constant delay at sentence starts (Experiment 2: 68 ms early). */
        val noOnsetShiftMs: Long = 68,
        /**
         * How firmly a landmark holds its sentence's start: hard limit [slackMs] past it, then [costPerSecond]. Chosen on
         * Dawnshard's tuning set only (docs/results-landmarks.md).
         */
        val slackMs: Long = 1_000,
        val costPerSecond: Double = 8.0,
        /** …and a soft pull towards it from both sides (0 = none: with anchors it made the aligner fall back, see LandmarkAlign). */
        val preferenceCostPerSecond: Double = 0.0,
        val preferenceFreeMs: Long = 100,
        /** Speaking-speed bounds between neighbouring landmarks (CLAUDE.md's "sync unsure" range). */
        val minWpm: Double = 75.0,
        val maxWpm: Double = 320.0,
        /** Extra time allowed between landmarks (breaths, long pauses) and at a file's start or a chapter's end (notices, credits). */
        val looseMs: Long = 5_000,
        val edgeLooseMs: Long = 60_000,
        /** An automatic landmark this close to one of the user's corrections is dropped: the user's own always win. */
        val nearUserMs: Long = 20_000,
        /** Where today's timing expects a clip, give or take this much audio. */
        val expectedWithinMs: Long = 180_000,
        /**
         * Step 46, filter 4 (0 = off): the least share of a clip's word checks that must agree with the sound (a heard word
         * doesn't start inside a pause; a long gap between heard words holds a pause). See [wordAgreement].
         */
        val minWordAgreement: Double = 0.0,
        /**
         * W9b, filter 5 (null = off): a clip is dropped when its share of word checks agreeing with the sound where it was
         * heard is lower than at its best other place within ±30 s by more than this (see [shiftFit]).
         */
        val minShiftLead: Double? = null,
        /**
         * W9b, filter 5 version 2 (null = off): a clip is dropped when its best other place within ±30 s beats where it was
         * heard by more than this many spreads of its fits elsewhere ([ShiftFit.standOut]).
         */
        val maxShiftStandOut: Double? = null,
    )

    /** A clip the recogniser heard: [startMs, endMs) and its words (times in chapter ms). */
    data class Clip(val startMs: Long, val endMs: Long, val words: List<LandmarkMatcher.Heard>)

    /**
     * One landmark: sentence [sentenceIndex] starts at [atMs], or (when [inside]) is still being read at [atMs].
     * [reason] is null when it was kept.
     */
    data class Landmark(
        val sentenceIndex: Int,
        val wordIndex: Int,
        val atMs: Long,
        val heardMs: Long,
        val score: Int,
        val clipStartMs: Long,
        val reason: String? = null,
        val inside: Boolean = false,
    )

    /** A clip that gave no landmark, and why (for the developer screen). */
    data class Refusal(val clipStartMs: Long, val reason: String, val score: Int, val second: Int)

    class Result(
        val kept: List<Landmark>,
        val rejected: List<Landmark>,
        val refused: List<Refusal>,
        val anchors: List<Anchor>,
        val preferences: List<StartPreference>,
    )

    /** A user correction ("Narrator is here"): sentence [sentenceIndex] was being said at [atMs]. */
    data class UserPoint(val sentenceIndex: Int, val atMs: Long)

    /**
     * @param texts the chapter's sentences, in order
     * @param starts today's sentence starts (from the pause-rhythm pass), same order
     * @param pauses the chapter's pause map (voice onsets = pause ends)
     * @param chapterMs the chapter's audio length
     * @param fileStart the chapter starts its own audio file (a notice may come first)
     * @param filters false = every matched landmark is used (only for measuring what the filters do)
     */
    fun find(
        texts: List<String>,
        starts: List<Long>,
        pauses: PauseMap,
        chapterMs: Long,
        clips: List<Clip>,
        user: List<UserPoint> = emptyList(),
        fileStart: Boolean = false,
        settings: Settings = Settings(),
        filters: Boolean = true,
    ): Result {
        val words = LandmarkMatcher.chapterWords(texts)
        val firstWordOf = IntArray(texts.size) { -1 }
        for ((i, w) in words.withIndex()) if (w.startsSentence && firstWordOf[w.sentenceIndex] < 0) firstWordOf[w.sentenceIndex] = i
        val candidates = ArrayList<Landmark>()
        val offPauses = ArrayList<Landmark>()
        val refused = ArrayList<Refusal>()
        var frames: PauseFrames? = null // filter 5's lookups, made once per chapter when first needed
        for (clip in clips) {
            val expected = expectedWords(starts, firstWordOf, words.size, clip, settings.expectedWithinMs)
            when (val r = LandmarkMatcher.match(clip.words, words, expected)) {
                is LandmarkMatcher.Refused -> refused += Refusal(clip.startMs, r.reason, r.score, r.second)
                is LandmarkMatcher.Found -> {
                    // a start snaps to the voice onset; a moment inside a sentence stays where the word was heard
                    val found = r.starts.map { s ->
                        val onset = if (s.inside) null else onsetNear(s.heardMs, pauses, settings)
                        val at = if (s.inside) s.heardMs else onset ?: (s.heardMs + settings.noOnsetShiftMs)
                        val afterBreath = !s.inside && onsetNear(s.heardMs, pauses, settings, BREATH_FRAMES) != null
                        Landmark(s.sentenceIndex, s.wordIndex, at, s.heardMs, r.score, clip.startMs, inside = s.inside) to afterBreath
                    }
                    // Filter 3 (Step 45, the sound itself): a real clip's sentence starts come right after pauses; a clip whose
                    // time is wrong (a seek gone astray: tested with clips shifted by 20 s) puts them anywhere. A clip whose
                    // sentence starts mostly (more than half) don't come right after a breath (a pause of 150 ms+) is not used at all.
                    val heardStarts = found.filter { !it.first.inside }
                    val onPauses = heardStarts.count { it.second }
                    val linesUp = heardStarts.size < MIN_STARTS_TO_JUDGE || onPauses * 2 >= heardStarts.size
                    // Filter 4 (Step 46): every heard word checked against the sound, not only the sentence starts
                    val (agree, checks) = wordAgreement(clip, pauses)
                    val wordsAgree = settings.minWordAgreement <= 0.0 || checks < MIN_WORD_CHECKS || agree >= settings.minWordAgreement * checks
                    // Filter 5 (W9b): the clip as a whole fits the sound better somewhere else within ±30 s
                    val shiftOn = settings.minShiftLead != null || settings.maxShiftStandOut != null
                    val fit = if (shiftOn && filters && linesUp && wordsAgree) shiftFit(clip, frames ?: PauseFrames(pauses).also { f -> frames = f }, chapterMs) else null
                    val fitsHere = fit == null || fit.checks < MIN_WORD_CHECKS ||
                        ((settings.minShiftLead == null || fit.atZero - fit.bestElsewhere >= settings.minShiftLead) &&
                            (settings.maxShiftStandOut == null || fit.standOut <= settings.maxShiftStandOut))
                    when {
                        !filters -> candidates += found.map { it.first }
                        !linesUp -> for ((l, _) in found) offPauses += l.copy(reason = "doesn't line up with the pauses ($onPauses of ${heardStarts.size} starts)")
                        !wordsAgree -> for ((l, _) in found) offPauses += l.copy(reason = "words don't line up with the sound ($agree of $checks)")
                        !fitsHere -> for ((l, _) in found) offPauses += l.copy(reason = "fits the sound better %+.1f s away".format(fit!!.bestShiftMs / 1000.0))
                        else -> candidates += found.map { it.first }
                    }
                }
            }
        }
        // one per sentence and kind (start / inside): the strongest
        val bySentence = candidates.groupBy { it.sentenceIndex to it.inside }.values.map { list -> list.maxBy { it.score } }
        val duplicates = candidates.filter { c -> bySentence.none { it === c } }.map { it.copy(reason = "same sentence heard twice") }
        val (kept, rejected) = if (filters) filter(bySentence, words.size, chapterMs, user, fileStart, settings) else bySentence to emptyList()
        val userSentences = user.map { it.sentenceIndex }.toSet()
        val anchors = ArrayList<Anchor>()
        val prefs = ArrayList<StartPreference>()
        for (l in kept.sortedBy { it.sentenceIndex }) {
            if (l.sentenceIndex in userSentences || l.sentenceIndex - 1 in userSentences) continue
            // The aligner can start a sentence only where a pause ends (a candidate). When the narrator ran straight on and
            // none is within the slack, reach to the nearest one (found on A Christmas Carol: a right landmark 80 ms short
            // of any possible start ruled out every placement)
            val slack = if (l.inside) settings.slackMs else maxOf(settings.slackMs, nearestCandidateMs(pauses, l.atMs) + CANDIDATE_MARGIN_MS)
            anchors += Anchor(l.sentenceIndex, l.atMs, slack, settings.costPerSecond)
            if (settings.preferenceCostPerSecond > 0) prefs += StartPreference(l.sentenceIndex, l.atMs, settings.preferenceCostPerSecond, settings.preferenceFreeMs)
        }
        return Result(kept.sortedBy { it.sentenceIndex }, (rejected + duplicates + offPauses).sortedBy { it.sentenceIndex }, refused, anchors, prefs)
    }

    private const val CANDIDATE_MARGIN_MS = 100L

    /** Filter 4 judges a clip only with at least this many word checks. */
    const val MIN_WORD_CHECKS = 8

    /** A gap this long between two heard word starts holds a pause in real speech (a word rarely lasts this long). */
    const val LONG_GAP_MS = 600L

    /**
     * Step 46, filter 4: how many of a clip's word checks agree with the sound, of how many. For each heard word: its start
     * (just after where CTC hears it) is not inside a pause; for each gap of [LONG_GAP_MS]+ between heard words: a pause
     * lies in it. A clip at the right time agrees almost everywhere; one whose time is wrong agrees by chance only.
     */
    fun wordAgreement(clip: Clip, pauses: PauseMap): Pair<Int, Int> {
        val real = pauses.pauses.filter { it.frames >= pauses.minPauseFrames }
        fun inPause(ms: Long): Boolean { val f = (ms / FRAME_MS).toInt(); return real.any { f >= it.start && f < it.end } }
        fun pauseBetween(a: Long, b: Long): Boolean { val fa = (a / FRAME_MS).toInt(); val fb = (b / FRAME_MS).toInt(); return real.any { it.start >= fa && it.end <= fb } }
        var agree = 0
        var checks = 0
        val heard = clip.words.sortedBy { it.startMs }
        for ((i, w) in heard.withIndex()) {
            checks++
            if (!inPause(w.startMs + WORD_INTO_MS)) agree++
            val next = heard.getOrNull(i + 1) ?: continue
            if (next.startMs - w.startMs >= LONG_GAP_MS) {
                checks++
                if (pauseBetween(w.startMs + WORD_INTO_MS, next.startMs + WORD_INTO_MS)) agree++
            }
        }
        return agree to checks
    }

    /** CTC hears a word ~68 ms before its voice (Step 44): the check looks a little after the heard time. */
    private const val WORD_INTO_MS = 80L

    /**
     * W9b, filter 5 (the clip judged as a whole): the clip's word checks ([wordAgreement]'s two kinds) are scored with
     * the whole clip slid along the chapter's sound, every [stepMs] up to [rangeMs] either way. [atZero] is the share that
     * agrees where the clip was heard; [bestElsewhere] the best share at least [awayMs] from there. A clip at its true
     * time fits the sound best where it is; one whose time is wrong (a seek gone astray) fits better at its true place.
     * Judged relative to the clip itself, so a noisy recording (where every share is lower) isn't held to a fixed bar.
     */
    class ShiftFit(
        val atZero: Double,
        val bestElsewhere: Double,
        val bestShiftMs: Long,
        val checks: Int,
        /** the fits at every other place tried (≥ [SHIFT_AWAY_MS] away): their mean and spread (standard deviation) */
        val meanElsewhere: Double = 0.0,
        val spreadElsewhere: Double = 0.0,
    ) {
        /**
         * Version 2: by how many spreads the best other place beats where the clip was heard. A rough pause map (a noisy
         * recording) widens the spread for every place alike; a clip whose time is wrong has one place that stands out.
         */
        val standOut: Double get() = if (spreadElsewhere <= 0.0) 0.0 else (bestElsewhere - atZero) / spreadElsewhere
    }

    /** Pauses as fast lookups: in a pause at frame f; the earliest end of a pause that starts at frame f or later. */
    class PauseFrames(pauses: PauseMap) {
        val frames: Int
        private val inPause: BooleanArray
        private val firstEndFrom: IntArray
        init {
            val real = pauses.pauses.filter { it.frames >= pauses.minPauseFrames }
            frames = maxOf(pauses.pauses.maxOfOrNull { it.end } ?: 0, 1) + 1
            inPause = BooleanArray(frames)
            firstEndFrom = IntArray(frames + 1) { Int.MAX_VALUE }
            for (p in real) {
                for (f in p.start until minOf(p.end, frames)) inPause[f] = true
                if (p.start in 0 until frames) firstEndFrom[p.start] = minOf(firstEndFrom[p.start], p.end)
            }
            for (f in frames - 1 downTo 0) firstEndFrom[f] = minOf(firstEndFrom[f], firstEndFrom[f + 1])
        }
        fun paused(ms: Long): Boolean { val f = (ms / FRAME_MS).toInt(); return f in 0 until frames && inPause[f] }
        fun pauseBetween(a: Long, b: Long): Boolean {
            val fa = (a / FRAME_MS).toInt().coerceAtLeast(0); val fb = (b / FRAME_MS).toInt()
            return fa < frames && firstEndFrom[fa] <= fb
        }
    }

    fun shiftFit(
        clip: Clip,
        pauses: PauseFrames,
        chapterMs: Long,
        rangeMs: Long = SHIFT_RANGE_MS,
        stepMs: Long = SHIFT_STEP_MS,
        awayMs: Long = SHIFT_AWAY_MS,
    ): ShiftFit {
        val heard = clip.words.sortedBy { it.startMs }
        val gaps = heard.zipWithNext().filter { (a, b) -> b.startMs - a.startMs >= LONG_GAP_MS }
        val checks = heard.size + gaps.size
        if (checks == 0) return ShiftFit(1.0, 0.0, 0, 0)
        val first = heard.first().startMs
        val last = heard.last().startMs
        fun share(d: Long): Double {
            var agree = 0
            for (w in heard) if (!pauses.paused(w.startMs + d + WORD_INTO_MS)) agree++
            for ((a, b) in gaps) if (pauses.pauseBetween(a.startMs + d + WORD_INTO_MS, b.startMs + d + WORD_INTO_MS)) agree++
            return agree.toDouble() / checks
        }
        val atZero = share(0)
        var best = 0.0
        var bestD = 0L
        var n = 0
        var sum = 0.0
        var sumSq = 0.0
        var d = -rangeMs
        while (d <= rangeMs) {
            // only where the whole clip stays inside the chapter's sound
            if (abs(d) >= awayMs && first + d >= 0 && last + d < chapterMs) {
                val s = share(d)
                n++; sum += s; sumSq += s * s
                if (s > best) { best = s; bestD = d }
            }
            d += stepMs
        }
        val mean = if (n > 0) sum / n else 0.0
        val spread = if (n > 1) kotlin.math.sqrt(maxOf(0.0, sumSq / n - mean * mean)) else 0.0
        return ShiftFit(atZero, best, bestD, checks, mean, spread)
    }

    /** Filter 5's search: ±30 s (seek errors of seconds to tens of seconds), every 20 ms, ignoring the nearest second. */
    const val SHIFT_RANGE_MS = 30_000L
    const val SHIFT_STEP_MS = 20L
    const val SHIFT_AWAY_MS = 1_000L

    /** How far the nearest possible sentence start (a pause's end, as the aligner sees them) is from [atMs]. */
    fun nearestCandidateMs(pauses: PauseMap, atMs: Long): Long =
        pauses.candidates.minOfOrNull { abs(it.timeMs - atMs) } ?: 0L

    /** The chapter words today's timing puts within [withinMs] of the clip. */
    private fun expectedWords(starts: List<Long>, firstWordOf: IntArray, nWords: Int, clip: Clip, withinMs: Long): IntRange {
        if (starts.isEmpty()) return 0 until nWords
        val from = clip.startMs - withinMs
        val to = clip.endMs + withinMs
        var lo = 0
        var hi = nWords - 1
        val firstK = starts.indexOfLast { it <= from }.coerceAtLeast(0)
        val lastK = starts.indexOfFirst { it >= to }.let { if (it < 0) starts.size - 1 else it }
        (firstK downTo 0).firstOrNull { firstWordOf[it] >= 0 }?.let { lo = firstWordOf[it] }
        (lastK until starts.size).firstOrNull { firstWordOf[it] >= 0 }?.let { hi = firstWordOf[it] }
        return lo..hi
    }

    /** A clip's starts are judged against the pauses when it heard at least this many. */
    const val MIN_STARTS_TO_JUDGE = 1

    /** A breath before a sentence: a pause of at least this many 10 ms frames (for filter 3, not for snapping). */
    const val BREATH_FRAMES = 15

    /** The heard start moved to the nearest voice onset (a pause's end) close by; CTC hears starts a little early. */
    fun snap(heardMs: Long, pauses: PauseMap, settings: Settings = Settings()): Long =
        onsetNear(heardMs, pauses, settings) ?: (heardMs + settings.noOnsetShiftMs)

    /** The voice onset (a pause's end) nearest to where CTC starts usually sit, or null if none is that close. */
    fun onsetNear(heardMs: Long, pauses: PauseMap, settings: Settings = Settings(), minPauseFrames: Int = 0): Long? {
        var best: Long? = null
        for (p in pauses.pauses) {
            if (p.end - p.start < minPauseFrames) continue
            val onset = p.end * FRAME_MS
            if (onset < heardMs - settings.snapBeforeMs || onset > heardMs + settings.snapAfterMs) continue
            if (best == null || abs(onset - heardMs - settings.noOnsetShiftMs) < abs(best - heardMs - settings.noOnsetShiftMs)) best = onset
        }
        return best
    }

    /**
     * The two filters of CLAUDE.md ("MUST filter landmarks before use"; a third, that a clip's starts line up with the pauses,
     * is applied in [find]):
     * 1. order: the user's corrections win (a landmark near one, or out of order with one, is dropped); landmarks must go
     *    forward in both text and time (when two disagree, the weaker match goes);
     * 2. speaking speed: between neighbouring landmarks (and the chapter's ends) the words per minute must be plausible.
     */
    fun filter(
        candidates: List<Landmark>,
        nWords: Int,
        chapterMs: Long,
        user: List<UserPoint>,
        fileStart: Boolean,
        settings: Settings = Settings(),
    ): Pair<List<Landmark>, List<Landmark>> {
        val rejected = ArrayList<Landmark>()
        val pending = ArrayList<Landmark>()
        for (c in candidates) {
            val near = user.firstOrNull { abs(it.atMs - c.atMs) < settings.nearUserMs }
            val crossed = user.firstOrNull { (it.sentenceIndex < c.sentenceIndex) != (it.atMs < c.atMs) || it.sentenceIndex == c.sentenceIndex }
            when {
                near != null -> rejected += c.copy(reason = "near your own correction")
                crossed != null -> rejected += c.copy(reason = "out of order with your own correction")
                else -> pending += c
            }
        }
        // order: while any two disagree, drop the one that disagrees with the most others (then the weaker match)
        val ordered = pending.toMutableList()
        // compared by their place in the words (a start and a moment inside the same sentence are in order)
        fun clash(a: Landmark, b: Landmark) = !((a.wordIndex < b.wordIndex && a.atMs < b.atMs) || (a.wordIndex > b.wordIndex && a.atMs > b.atMs))
        while (true) {
            val counts = ordered.map { a -> a to ordered.count { b -> b !== a && clash(a, b) } }.filter { it.second > 0 }
            if (counts.isEmpty()) break
            val out = counts.sortedWith(compareByDescending<Pair<Landmark, Int>> { it.second }.thenBy { it.first.score }).first().first
            ordered.remove(out)
            rejected += out.copy(reason = "out of order")
        }
        // speaking speed between neighbours; the weaker of a pair that can't be true goes, until all fit
        val kept = ordered.sortedBy { it.wordIndex }.toMutableList()
        while (true) {
            var worst: Landmark? = null
            for (i in 0..kept.size) {
                val a = kept.getOrNull(i - 1)
                val b = kept.getOrNull(i)
                val w = (b?.wordIndex ?: nWords) - (a?.wordIndex ?: 0)
                val d = (b?.atMs ?: chapterMs) - (a?.atMs ?: 0)
                val loose = if ((a == null && fileStart) || b == null) settings.edgeLooseMs else settings.looseMs
                if (plausible(w, d, loose, settings)) continue
                val inPair = listOfNotNull(a, b)
                if (inPair.isEmpty()) continue // no landmarks: nothing to judge
                val weaker = inPair.minBy { it.score }
                if (worst == null || weaker.score < worst.score) worst = weaker
            }
            if (worst == null) break
            kept.remove(worst)
            rejected += worst.copy(reason = "speaking speed")
        }
        return kept to rejected
    }

    /** w words in d ms at 75–320 words a minute, with [looseMs] allowed either way. */
    fun plausible(w: Int, d: Long, looseMs: Long, settings: Settings = Settings()): Boolean {
        if (d < 0) return false
        val fastest = w / settings.maxWpm * 60_000
        val slowest = w / settings.minWpm * 60_000
        return d >= fastest - looseMs && d <= slowest + looseMs
    }
}
