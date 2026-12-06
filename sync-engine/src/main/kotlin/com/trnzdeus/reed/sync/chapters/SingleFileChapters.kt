package com.trnzdeus.reed.sync.chapters

import com.trnzdeus.reed.sync.align.FRAME_MS
import com.trnzdeus.reed.sync.align.Pauses
import kotlin.math.abs
import kotlin.math.ln

/**
 * The chapter finder for ONE audio file with no chapter markers (CLAUDE.md, Step 1, third adapter; Step 39).
 *
 * The book's narrated sections are known from the EPUB (in order, with their word counts). Their boundaries in the audio
 * are found one at a time, lazily: first [estimate] guesses every boundary from its share of the words (and, once some
 * are found, from the narrator's real pace between them); then a few minutes of audio around one guess are measured and
 * [pickBreak] finds the chapter break there: a pause much longer than the narrator's ordinary pauses.
 *
 * Boundary i (0 … n) is where narrated section i starts; boundary n is where the last one ends. Before boundary 0 is the
 * narrator's intro (opening credits), after boundary n the closing credits.
 */
object SingleFileChapters {

    /** Typical opening and closing credits, for guessing before anything is found. */
    const val INTRO_GUESS_MS = 20_000L
    const val CREDITS_GUESS_MS = 40_000L

    /**
     * The guessed time (ms) of every boundary 0 … words.size. [known]: boundaries already found (index → ms); they're
     * returned as they are, and every other one is placed between its nearest found neighbours by word share, so the
     * narrator's real pace in that stretch is used. Where one side has nothing found yet, the file's own edges stand in
     * (the first section starts after a short intro, the last ends before short closing credits): far more reliable
     * than carrying a pace measured in one chapter across hours of a book (Dawnshard's pace varies ~20% per chapter).
     */
    fun estimate(words: List<Int>, totalMs: Long, known: Map<Int, Long> = emptyMap()): LongArray {
        val n = words.size
        val before = LongArray(n + 2) // before[i] = words of sections 0 until i
        for (i in 0 until n) before[i + 1] = before[i] + words[i].coerceAtLeast(1)
        fun wordsBetween(a: Int, b: Int) = (before[b] - before[a]).toDouble()
        val startGuess = INTRO_GUESS_MS.coerceAtMost(totalMs / 10)
        val endGuess = (totalMs - CREDITS_GUESS_MS).coerceAtLeast(startGuess + 1)
        // The anchors: what's found, and the edges where nothing's found there
        val anchors = sortedMapOf<Int, Long>().apply {
            putAll(known.filterKeys { it in 0..n })
            putIfAbsent(0, startGuess)
            putIfAbsent(n, endGuess)
        }
        return LongArray(n + 1) { i ->
            anchors[i] ?: run {
                val left = anchors.headMap(i).lastKey()
                val right = anchors.tailMap(i).firstKey()
                val tl = anchors.getValue(left)
                val tr = anchors.getValue(right)
                tl + ((tr - tl) * wordsBetween(left, i) / wordsBetween(left, right)).toLong()
            }
        }
    }

    /**
     * A chapter break found: chapter [startMs] (whole-file ms) begins a short lead-in before the narration resumes,
     * after a pause of [pauseMs] that began at [pauseStartMs]. [confidence]: how clearly it beat the next-best pause.
     */
    data class Break(val startMs: Long, val pauseStartMs: Long, val pauseMs: Long, val confidence: Double)

    /**
     * Finds the chapter break in [frames] (loudness every 10 ms, starting at [windowStartMs] of the file) near
     * [guessMs], which is uncertain by about [sigmaMs]. A chapter break is a pause much longer than this narrator's
     * usual ones (chapters are usually 2–5 s apart, sentences well under a second): each pause scores by how long it is
     * against the window's typical pause (log scale), minus how unlikely its distance from the guess is. So a long pause
     * wins, and between long pauses the one where the guess says it should be. Null if no pause is long enough.
     */
    fun pickBreak(
        frames: FloatArray,
        windowStartMs: Long,
        guessMs: Long,
        sigmaMs: Long,
        /** Chapter starts already found: their pauses can't be another chapter's break. */
        taken: Collection<Long> = emptyList(),
        /** Accept a merely long pause (≥ [MIN_BREAK_MS]) when no clear chapter break is in the window. */
        acceptWeak: Boolean = false,
        /** At least this long to count as clear (e.g. like the chapter breaks already found); 0 = the general rule. */
        minClearMs: Long = 0,
    ): Break? {
        val map = Pauses.detect(frames)
        if (map.pauses.isEmpty()) return null
        val typical = map.pauses.map { it.frames }.sorted().let { it[it.size / 2] }.coerceAtLeast(1)
        val guess = (guessMs - windowStartMs) / FRAME_MS.toDouble()
        val sigma = (sigmaMs / FRAME_MS.toDouble()).coerceAtLeast(1.0)
        fun score(p: com.trnzdeus.reed.sync.align.Pause): Double {
            val z = (p.end - guess) / sigma
            return ln(p.frames.toDouble() / typical) - 0.5 * z * z
        }
        fun startOf(p: com.trnzdeus.reed.sync.align.Pause) = windowStartMs + maxOf(p.start, p.end - (LEAD_IN_MS / FRAME_MS).toInt()) * FRAME_MS
        val free = map.pauses.filter { p -> taken.none { abs(it - startOf(p)) < TAKEN_MS } }
        // A clear chapter break: long in itself and long against this narrator's ordinary pauses
        val clear = free.filter {
            it.frames * FRAME_MS >= maxOf(CLEAR_BREAK_MS, minClearMs) && it.frames >= CLEAR_RATIO * typical
        }
        val ranked = (clear.ifEmpty { if (acceptWeak) free.filter { it.frames * FRAME_MS >= MIN_BREAK_MS } else emptyList() })
            .sortedByDescending(::score)
        val best = ranked.firstOrNull() ?: return null
        val confidence = ranked.getOrNull(1)?.let { score(best) - score(it) } ?: 10.0
        // The chapter starts a moment before the voice (a short lead-in, as publishers place their markers), never
        // before the pause itself
        return Break(startOf(best), windowStartMs + best.start * FRAME_MS, best.frames * FRAME_MS, confidence)
    }

    /**
     * How sure a guess is (ms): about 12% of the stretch it was worked out over (from the nearest found boundary, or the
     * file's start or end), at least 3 s: a narrator's pace varies by up to ~20% from chapter to chapter (Dawnshard). A short section right after a found one is guessed within seconds; a chapter
     * in the middle of a book with nothing found yet, within minutes.
     */
    fun sigmaMs(guesses: LongArray, i: Int, known: Map<Int, Long>, totalMs: Long): Long {
        val g = guesses[i]
        val nearestFound = known.filterKeys { it != i }.values.minOfOrNull { abs(it - g) } ?: Long.MAX_VALUE
        val nearestEdge = minOf(g, totalMs - g).coerceAtLeast(0)
        // Leaning on a file edge: the credits' length is itself unknown (ten seconds to a few minutes)
        return if (nearestFound <= nearestEdge) maxOf(MIN_SIGMA_MS, (nearestFound * UNCERTAINTY).toLong())
            else maxOf(MIN_SIGMA_MS, (nearestEdge * UNCERTAINTY).toLong()) + EDGE_SIGMA_MS
    }

    /**
     * Where to listen for boundary [i]: about 2.5 σ each way of the guess, at least 90 s, at most 4 min; [wider] = the
     * second try when the first window had no clear chapter break (twice as wide, up to 8 min each way).
     */
    fun window(guessMs: Long, sigmaMs: Long, totalMs: Long, wider: Boolean = false): LongRange {
        val half = if (wider) (sigmaMs * 5).coerceIn(2 * MIN_HALF_WINDOW_MS, 2 * MAX_HALF_WINDOW_MS)
            else (sigmaMs * 5 / 2).coerceIn(MIN_HALF_WINDOW_MS, MAX_HALF_WINDOW_MS)
        return (guessMs - half).coerceAtLeast(0)..(guessMs + half).coerceAtMost(totalMs)
    }

    /** Step 41i: how sure a pattern guess is (its pause in the silence map can be a second or two off; σ). */
    const val PRIOR_SIGMA_MS = 5_000L

    /** The lead-in kept before the voice at a chapter's start. */
    const val LEAD_IN_MS = 750L
    private const val MIN_SIGMA_MS = 3_000L
    private const val UNCERTAINTY = 0.12
    /** How unsure the intro's and credits' lengths are. */
    private const val EDGE_SIGMA_MS = 30_000L
    /** With no breaks found yet, a narrow first listen is trusted only for a pause this long (scene breaks are shorter). */
    const val UNMISTAKABLE_BREAK_MS = 3_500L
    /** A clear chapter break: at least this long, and this many times the narrator's typical pause. */
    const val CLEAR_BREAK_MS = 2_000L
    private const val CLEAR_RATIO = 3
    /** A pause whose chapter start is this close to one already found is that one's. */
    private const val TAKEN_MS = 1_500L
    const val MIN_HALF_WINDOW_MS = 90_000L
    /** A guess this sure (σ) lets where a pause is outweigh how long it is. */
    private const val SURE_GUESS_MS = 15_000L
    /** Step 39b: how many silence-map candidates are tried before listening to whole windows. */
    private const val MAX_CANDIDATES = 3
    /** A candidate is confirmed by decoding from this long before it until this long after its end… */
    private const val CONFIRM_BEFORE_MS = 2_000L
    private const val CONFIRM_AFTER_MS = 3_000L

    /** The first, quickest listen: ±45 s round the guess. */
    const val NARROWEST_HALF_MS = 45_000L
    const val MAX_HALF_WINDOW_MS = 240_000L

    /**
     * Confirms a silence-map candidate [run] with its decoded loudness ([frames], starting at [windowStartMs]): there must
     * be a pause at least [minMs] long that overlaps the run (the frames' idea of where it is can be a second or two off
     * in a constant-bitrate file). The exact times come from the decoded sound.
     */
    fun confirm(frames: FloatArray, windowStartMs: Long, run: LongRange, minMs: Long = CLEAR_BREAK_MS): Break? {
        val map = Pauses.detect(frames)
        val best = map.pauses
            .filter { it.frames * FRAME_MS >= minMs }
            .filter { p -> windowStartMs + p.start * FRAME_MS < run.last && windowStartMs + p.end * FRAME_MS > run.first }
            .maxByOrNull { it.frames } ?: return null
        val start = maxOf(best.start, best.end - (LEAD_IN_MS / FRAME_MS).toInt())
        return Break(windowStartMs + start * FRAME_MS, windowStartMs + best.start * FRAME_MS, best.frames * FRAME_MS, 10.0)
    }

    /** A chapter break is at least this long (shorter pauses are between sentences or paragraphs). */
    const val MIN_BREAK_MS = 1_200L

    /**
     * Which of the book's [sections] are read aloud (their indexes), for a book whose audio has no chapter markers:
     * not the known extras (title page, contents, copyright, "Also by"…), not a short page named like the book itself
     * (its title page), not empty pages, not a short piece inside a file shared with other sections (Step 41e), and
     * nothing of the back matter: after the story, from the first extra on.
     */
    fun narrated(sections: List<TextSection>, bookTitle: String?): List<Int> {
        fun words(t: String?) = t.orEmpty().lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val book = words(bookTitle)
        fun titlePage(t: String?) = words(t).let { it.isNotEmpty() && book.take(it.size) == it }
        val storyEnd = sections.indexOfLast { it.words >= STORY_WORDS }
        val result = ArrayList<Int>()
        for ((i, s) in sections.withIndex()) {
            val extra = ChapterMatcher.isExtra(s.title) || (s.words < TITLE_PAGE_WORDS && titlePage(s.title))
            if (extra && i > storyEnd) break // the back matter has begun
            if (extra || s.words == 0) continue
            // Step 41e: a short section inside a file shared with others is front matter there (Gutenberg's title page
            // split into "IN PROSE", "A Ghost Story of Christmas"…, a note, a list of pictures), never a chapter break
            // you could hear. A short section with a file of its own (Dawnshard's Dedication) is read aloud, as before.
            if (!s.wholeFiles && s.words < TITLE_PAGE_WORDS) continue
            result += i
        }
        return result
    }

    /** A section this long is part of the story (anything after the last one is back matter). */
    private const val STORY_WORDS = 500
    private const val TITLE_PAGE_WORDS = 100

    /**
     * The lazy search for one book (Step 39): which boundaries are found, and how to find the next. [words]: the
     * narrated sections' word counts in order; [totalMs]: the file's length. Boundary i (0 … n) is where narrated
     * section i starts, n where the closing credits start.
     */
    class Search(
        private val words: List<Int>,
        private val totalMs: Long,
        found: Map<Int, Long> = emptyMap(),
        /** The file's silence map (Step 39b, from its MP3 frame index): quiet stretches that may be chapter breaks. */
        private val quiet: List<LongRange> = emptyList(),
        /**
         * Step 41i: first guesses for boundaries (index → ms) from the pattern of chapter lengths ([ChapterPattern]), not
         * yet confirmed. Guessed within [PRIOR_SIGMA_MS]; until a boundary is found, the others lean on these, not on
         * the file's edges (the reading may not start where the text does).
         */
        private val priors: Map<Int, Long> = emptyMap(),
    ) {
        private val known = sortedMapOf<Int, Long>().apply { putAll(found) }
        private val breakLengths = ArrayList<Long>()
        val found: Map<Int, Long> @Synchronized get() = known.toMap()

        /** Boundaries chapter [audioChapter] needs (its start and its end): audio chapter 0 is the opening credits. */
        fun boundariesFor(audioChapter: Int): List<Int> = listOf(audioChapter - 1, audioChapter).filter { it in 0..words.size }

        /** Where to listen for boundary [i] at [stage], and what's expected there. */
        @Synchronized
        fun plan(i: Int, stage: Stage = Stage.FULL): Plan {
            val guesses = estimate(words, totalMs, anchors())
            val sigma = if (i in priors && i !in known) PRIOR_SIGMA_MS else sigmaMs(guesses, i, known, totalMs)
            val w = when (stage) {
                Stage.CANDIDATE, Stage.FULL -> window(guesses[i], sigma, totalMs)
                Stage.NARROWEST -> (guesses[i] - NARROWEST_HALF_MS).coerceAtLeast(0)..(guesses[i] + NARROWEST_HALF_MS).coerceAtMost(totalMs)
                Stage.NARROW -> (guesses[i] - MIN_HALF_WINDOW_MS).coerceAtLeast(0)..(guesses[i] + MIN_HALF_WINDOW_MS).coerceAtMost(totalMs)
                Stage.WIDE -> window(guesses[i], sigma, totalMs, wider = true)
            }
            return Plan(i, guesses[i], sigma, w)
        }

        /**
         * Finds boundary [i], listening to as little as possible: [listen] measures a stretch of the file (loudness
         * every 10 ms). First ±90 s round the guess, trusted only if its pause is as long as the chapter breaks already
         * found (a scene break is shorter); then the full window (2.5 σ); then a wide one, where a merely long pause
         * will do. If even that has none, the guess stands. Records and returns the result.
         */
        suspend fun find(i: Int, listen: suspend (LongRange) -> FloatArray): Found {
            var listened = 0L
            // Step 39b: the silence map's candidates first, each confirmed by decoding a few seconds round it. When the guess
            // is unsure, the pause must be as long as this book's chapter breaks (once some are known): a pause after a
            // spoken heading or a scene break is shorter. When the guess is sure (a short section after a found break),
            // where it is decides, and a short real break (Dawnshard's Acknowledgments, 2.6 s) still counts.
            val needs = minLengthFor(i)
            // The guess as it stood before listening (for the log: once found, the boundary leans on itself no more)
            val asked = plan(i, Stage.CANDIDATE)
            for (c in candidates(i).take(MAX_CANDIDATES)) {
                val window = (c.first - CONFIRM_BEFORE_MS).coerceAtLeast(0)..(c.last + CONFIRM_AFTER_MS).coerceAtMost(totalMs)
                val frames = listen(window)
                listened += window.last - window.first
                val br = confirm(frames, window.first, c, needs)?.takeIf { inOrder(i, it.startMs) }
                if (br != null) {
                    record(i, br.startMs, br.pauseMs)
                    return Found(i, br.startMs, br, Stage.CANDIDATE, asked, listened)
                }
            }
            // At an edge with a silence map that shows no clear break at all, there isn't one (Step 39c: a LibriVox intro
            // read straight into chapter 1): no credits, nothing decoded. Wrong at worst by an intro, which the first
            // chapter's aligner skips anyway (it may start up to 60 s in).
            val fallbackNow = isEdge(i) && quiet.isNotEmpty() && candidates(i, needs).isEmpty()
            val stages = if (fallbackNow) emptyList() else buildList {
                add(Stage.NARROWEST)
                if (plan(i, Stage.FULL).window.let { it.last - it.first } > 2 * MIN_HALF_WINDOW_MS) add(Stage.NARROW)
                add(Stage.FULL)
                add(Stage.WIDE)
            }
            // Listening narrowly first: trusted only for a break like this book's (once some are known), else only for
            // an unmistakable one (a scene break is shorter)
            val typicalBreak = synchronized(this) { breakLengths.sorted().getOrNull(breakLengths.size / 2) }
            val narrowNeeds = typicalBreak?.let { it * 8 / 10 } ?: UNMISTAKABLE_BREAK_MS
            var last = plan(i)
            // What's been listened to so far for this boundary: a wider try only listens to the two new sides
            var heard: LongRange? = null
            var heardFrames = FloatArray(0)
            for (stage in stages) {
                val p = plan(i, stage)
                last = p
                val before = heard
                val frames = if (before == null || p.window.first > before.first || p.window.last < before.last) {
                    listen(p.window).also { listened += p.window.last - p.window.first }
                } else {
                    val left = if (p.window.first < before.first) listen(p.window.first..before.first) else FloatArray(0)
                    val right = if (p.window.last > before.last) listen(before.last..p.window.last) else FloatArray(0)
                    listened += (before.first - p.window.first) + (p.window.last - before.last)
                    left + heardFrames + right
                }
                heard = p.window.first..(p.window.first + frames.size * FRAME_MS)
                heardFrames = frames
                val taken = taken(i)
                val narrow = stage == Stage.NARROW || stage == Stage.NARROWEST
                // At the book's edges a merely long pause is never taken (Step 39c): an intro read straight into the text
                // (LibriVox: "Chapter 1 of … This is a LibriVox recording …") has no clear break, and a sentence pause
                // minutes in would cut the start of the story off as "credits". See the fallback below.
                val br = pickBreak(frames, p.window.first, p.guessMs, p.sigmaMs, taken, acceptWeak = stage == Stage.WIDE && !isEdge(i),
                    minClearMs = if (narrow) narrowNeeds else 0)
                    // A narrow listen is trusted only when the usual rule picks the same pause too (a real, shorter break
                    // near the guess would otherwise lose to a long pause after a spoken heading)
                    ?.takeIf { !narrow || pickBreak(frames, p.window.first, p.guessMs, p.sigmaMs, taken)?.startMs == it.startMs }
                    // W8c: never past a neighbour already found (a chapter would end before it starts)
                    ?.takeIf { inOrder(i, it.startMs) }
                if (br != null) {
                    record(i, br.startMs, br.pauseMs)
                    return Found(i, br.startMs, br, stage, p, listened)
                }
            }
            // No clear break: at an edge, no separate credits (the first chapter starts at the file's start, the last
            // runs to its end; the aligner skips a spoken intro or outro as audio without text); inside, the guess
            val fallback = when (i) { 0 -> 0L; words.size -> totalMs; else -> last.guessMs }
            record(i, fallback)
            return Found(i, fallback, null, Stage.WIDE, last, listened)
        }

        /** Boundary [i] is where the opening credits end or the closing credits begin. */
        private fun isEdge(i: Int) = i == 0 || i == words.size

        /**
         * The silence map's quiet stretches that could be boundary [i]'s break, best first: long enough to be a clear
         * break, inside where it's looked for, not already another boundary's, ranked as [pickBreak] ranks pauses (long,
         * and where the guess says). Nothing decoded.
         */
        @Synchronized
        fun candidates(i: Int, minMs: Long = CLEAR_BREAK_MS): List<LongRange> {
            if (quiet.isEmpty()) return emptyList()
            val p = plan(i)
            val taken = taken(i)
            val sigma = p.sigmaMs.coerceAtLeast(1).toDouble()
            return quiet.asSequence()
                .filter { it.last - it.first >= minMs && it.last in p.window }
                .filter { r -> taken.none { abs(it - (r.last - LEAD_IN_MS)) < TAKEN_MS } }
                .filter { r -> inOrder(i, maxOf(r.first, r.last - LEAD_IN_MS)) }
                .sortedByDescending { r ->
                    val z = (r.last - p.guessMs) / sigma
                    ln((r.last - r.first).toDouble()) - 0.5 * z * z
                }
                .toList()
        }

        /**
         * The best candidate for boundary [i] (not confirmed), or null: a better first guess. With an unsure guess it must
         * be as long as the breaks taken so far (a scene break is shorter); it's recorded, so later guesses lean on it.
         */
        fun likelyStart(i: Int): Long? {
            val needs = minLengthFor(i)
            val run = (candidates(i, needs).firstOrNull() ?: return null)
            val start = maxOf(run.first, run.last - LEAD_IN_MS)
            record(i, start, run.last - run.first)
            return start
        }

        /** How long a pause must be to count for boundary [i]: as long as this book's breaks when the guess is unsure. */
        @Synchronized
        private fun minLengthFor(i: Int): Long {
            val typical = breakLengths.sorted().getOrNull(breakLengths.size / 2)
            return if (typical != null && plan(i).sigmaMs > SURE_GUESS_MS) maxOf(CLEAR_BREAK_MS, typical * 8 / 10) else CLEAR_BREAK_MS
        }

        @Synchronized
        private fun taken(i: Int): List<Long> = known.filterKeys { it != i }.values.toList()

        /**
         * W8c (6 Dec 2026): may boundary [i] be at [ms]? Only strictly between the boundaries already found before and after
         * it. A break picked past a found neighbour (its window reaches beyond it; or the neighbour was moved to its heard
         * title, Step 52d) made a chapter that ends before it starts (TEST 51 as one MP3: −5.7 s), whose word pass failed.
         */
        @Synchronized
        fun inOrder(i: Int, ms: Long): Boolean {
            val after = known.headMap(i).values.maxOrNull()
            val before = known.tailMap(i + 1).values.minOrNull()
            return (after == null || ms > after) && (before == null || ms < before)
        }

        /** Boundary [i] isn't found after all (to look for it again). */
        @Synchronized
        fun forget(i: Int) {
            known.remove(i)
        }

        @Synchronized
        fun record(i: Int, ms: Long, pauseMs: Long = 0) {
            known[i] = ms
            if (pauseMs >= CLEAR_BREAK_MS) breakLengths += pauseMs
        }

        /** Every boundary as it stands (found, or guessed from what's found and the pattern's first guesses). */
        @Synchronized
        fun all(): LongArray = estimate(words, totalMs, anchors())

        /** What's found, plus the pattern's guesses where nothing's found yet (kept in order with what's found). */
        private fun anchors(): Map<Int, Long> {
            if (priors.isEmpty()) return known
            val all = sortedMapOf<Int, Long>().apply { putAll(known) }
            for ((i, ms) in priors) {
                if (i in all) continue
                // A guess that contradicts the order of what's been found since is dropped
                val before = all.headMap(i).values.maxOrNull() ?: Long.MIN_VALUE
                val after = all.tailMap(i).values.minOrNull() ?: Long.MAX_VALUE
                if (ms in before..after) all[i] = ms
            }
            return all
        }
    }

    /** How widely a boundary was listened for. */
    enum class Stage { CANDIDATE, NARROWEST, NARROW, FULL, WIDE }

    /** Boundary [boundary] at [ms]: from [pause] (null: none found, the guess stands), at [stage] of [plan]; [listenedMs] in all. */
    data class Found(val boundary: Int, val ms: Long, val pause: Break?, val stage: Stage, val plan: Plan, val listenedMs: Long)

    /** The search for one boundary: [guessMs] ± [sigmaMs], listening in [window]. */
    data class Plan(val boundary: Int, val guessMs: Long, val sigmaMs: Long, val window: LongRange)
}
