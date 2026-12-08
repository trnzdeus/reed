package com.trnzdeus.reed.sync.align

import kotlin.math.abs
import kotlin.math.ln

/**
 * One sentence to place in the audio.
 * @param id whatever identifies it for the caller (the app uses the EPUB's SentenceId)
 * @param endsParagraph narrators pause longer at the end of a paragraph
 * @param units how long it takes to say, if already known (the app passes [SpokenLength.units]; else syllables counted from
 *   [text])
 */
data class SentenceToAlign<K>(
    val id: K,
    val text: String,
    val endsParagraph: Boolean,
    val units: Double? = null,
    /**
     * Step 40c: the sentence's clauses (split at ; and :, see [Clauses]), each placed in the audio like a sentence of its
     * own, so a narrator's pause at a semicolon has somewhere to go instead of being taken for the next sentence's start.
     * Null or one piece = the sentence is one piece (as before). The sentence still starts where its first piece starts.
     */
    val pieces: List<Piece>? = null,
    /** A chapter title (Step 40c): at the start of a file it's often read inside the intro (or not at all) */
    val isHeading: Boolean = false,
)

/** One clause of a sentence: where it starts in the sentence's text, and how long it takes to say. */
data class Piece(val charStart: Int, val units: Double)

/** Where a clause after the first starts: [char] in the sentence's text, [startMs] in the audio (like the sentence's start). */
data class ClauseStart(val char: Int, val startMs: Long)

/** The aligner's weights. The defaults are the tuned ones (see [PauseRhythmAligner.ENGINE_VERSION]); tuning runs try others. */
data class AlignerSettings(
    // Tuned 2026-11-06 on 352 measured starts in 6 Dawnshard chapters (v3's were 4.0 / 0.6 / 0.6 / 1.5): 85.5% → 92%
    // within 0.5 s. Chosen from the middle of a broad group of equally good settings, not the single best, so it isn't
    // fitted to those exact sentences.
    /** How much a sentence's length may differ from its expected length */
    val lengthWeight: Double = 3.5,
    /** A pause LONGER than expected at a sentence's end (narrators often pause long: cheap) */
    val pauseWeight: Double = 0.3,
    /** A pause SHORTER than expected: a short gap is usually between two words or at a comma, a poor sentence end */
    val shortPauseWeight: Double = 2.0,
    /** Per extra sentence said in one breath */
    val mergeCost: Double = 2.5,
    /** The pause expected after a sentence / a paragraph (frames of 10 ms) */
    val sentencePauseFrames: Double = 35.0,
    val paragraphPauseFrames: Double = 90.0,
    /** Step 41 (narrator learning): the pause expected at a clause end (; :); null = like a sentence end */
    val clausePauseFrames: Double? = null,
    /** Step 41: this narrator's pace (frames per unit) when learned; null = measured from the chapter as before */
    val framesPerUnit: Double? = null,
    /** Step 41: units added per , ; : — – (a narrator who pauses longer or shorter at commas than the units assume) */
    val extraBreathUnits: Double = 0.0,
)

/**
 * A gentle preference (Step 38): sentence [sentenceIndex] would rather start near [startMs]; moving it more than
 * [freeMs] away costs [costPerSecond] per second. Used to keep the rest of a re-aligned stretch where it was, so a
 * correction only changes what it has to ("least change").
 */
data class StartPreference(val sentenceIndex: Int, val startMs: Long, val costPerSecond: Double = 2.0, val freeMs: Long = 150)

/** Where a sentence starts, in ms from the start of the chapter's audio (audio time, not clock time). */
data class AlignedSentence<K>(val id: K, val startMs: Long, val clauses: List<ClauseStart> = emptyList())

/**
 * A fixed point (Step 38, "Narrator is here"; later also Milestone 8's landmarks): the narrator was inside sentence
 * [sentenceIndex] (its place in the list given to the aligner) at [atMs] (ms in the same audio), give or take [slackMs].
 * The aligner then only considers placements where that sentence starts no later than atMs + slack and the next one
 * starts no earlier than atMs − slack; inside that slack, the further a boundary strays past the moment the more it
 * costs, so "the sentence contains the moment" wins unless the pauses clearly say otherwise.
 */
data class Anchor(
    val sentenceIndex: Int,
    val atMs: Long,
    val slackMs: Long = 1_000,
    /**
     * How much straying past the moment costs, per second. The default makes the edge of a 1 s slack cost about a clearly
     * wrong pause. A small value with a wide slack is a gentle preference instead ("stay about here unless the pauses
     * clearly say otherwise"), e.g. for keeping a stretch's other sentences where they were.
     */
    val costPerSecond: Double = PauseRhythmAligner.ANCHOR_COST_PER_SECOND,
)

/**
 * Places every sentence of one chapter in its audio by the rhythm of the pauses (CLAUDE.md, "Step 3", proven in
 * Experiment 1). No speech recognition: it only uses where the narrator is quiet and how long each sentence should take.
 *
 * The idea: sentences usually start right after a pause, and a sentence with more syllables takes longer to say.
 * So we look for the way of handing out the pauses to the sentences that fits best, using dynamic programming:
 * for each sentence in turn, and for each pause it could start after, remember only the cheapest way to get there.
 * Every later decision builds on those remembered answers instead of trying all combinations again.
 */
object PauseRhythmAligner {

    /**
     * Raise this whenever the aligner changes in a way that changes its results. Saved with every synced chapter, so the app
     * knows which chapters were synced by an older version and redoes them automatically.
     */
    // 2: start window per chapter; bare-number headings read as "Chapter N"
    // 3: no "text-less audio" before the first sentence (that's the start window's job; skipping got around it)
    // 4: a pause shorter than expected weighs more than a longer one, tuned on Dawnshard's measured sentence starts
    //    (ear check: the wrong starts sat on 40–60 ms gaps inside sentences, next to a real pause)
    // 5: never released (an experiment on 6 Nov 2026 whose saved chapters are still on the emulator: skipped, so they're
    //    redone)
    // 6: sentence lengths from phonemes (Step 40, [SpokenLength]; the app passes them as units): Jekyll & Hyde 64% → 73%
    //    within 0.5 s, Dawnshard's held-out set 95% → 94% (4 of 462, within noise)
    // 7: clauses split at ; and : are placed as pieces of their own (Step 40c, [SentenceToAlign.pieces]); where a file
    //    may start with an intro, a title at its start no longer decides where the text starts
    // 8: narrator learning (Step 41, [alignLearning]): a third pass with this chapter's narrator habits (pauses, pace),
    //    blended half-and-half with the book's other chapters
    // 9: pauses that work with room noise (Step 41c, [Pauses.detect]): quiet = also within 6 dB of a measured noise floor,
    //    and the shortest pause is the split between short gaps and real pauses in the chapter itself (50–120 ms);
    //    narrator learning learns from real pauses only. The Call of the Wild 68.6% → 91.9%, Jekyll 93.4% → 94.5%,
    //    Dawnshard unchanged
    // 10: Step 41c's fix (a) dropped (Step 41f): quiet is the 25% rule again; the noise floor is only measured. Fix (a)
    //     chopped real pauses where a narrator's pauses aren't flat: A Christmas Carol 48.0% → 96.3%, The Call of the
    //     Wild 91.9% → 93.1%, Dawnshard and Jekyll unchanged. The "level inside real pauses" alternative hurt every book.
    const val ENGINE_VERSION = 10

    // ---- fixed settings (the tuned weights are in [AlignerSettings]) ----
    private const val PARAGRAPH_PAUSE_FRAMES = 90.0 // 0.9 s: what the first sentence's pause is judged against
    private const val MAX_MERGED = 3
    private const val START_PAUSE_WEIGHT = 3.0 // after an intro there's a clear pause
    /** A start window longer than this allows an intro (the book's first chapter, a chapter that starts its own file). */
    private const val INTRO_WINDOW_MS = 10_000L
    /** A title read just before the text's first pause starts at most this long before that pause. */
    private const val TITLE_MAX_FRAMES = 600
    /** By default the first sentence may start anywhere in the first 60 s (a narrator's intro at the start of a book). */
    const val DEFAULT_FIRST_START_WINDOW_MS = 60_000L
    /**
     * How much dearer than the cheapest answer an answer may be and still be kept, tried in turn (RW5, 8 Dec 2026). The
     * search compares answers that have placed the same number of sentences, wherever they are in the audio: one that
     * skipped a long stretch of audio as "no text" (cheap) and placed its sentences on the best-fitting pauses can be
     * cheaper so far than the right one, though it runs out of audio later. In long chapters (Rhythm of War: 7 chapters
     * of 27–55 min, 410–806 sentences) the right answer fell more than 25 behind them and was dropped, every kept answer
     * reached the last pause with sentences left, and the chapter was spread evenly (a guess). 50 fits all 7; the first
     * beam is unchanged, so every chapter that fitted before is placed exactly as before. With anchors only the first.
     */
    internal val BEAMS = doubleArrayOf(25.0, 50.0, 100.0)
    private const val LOOK_AHEAD = 12
    private const val MERGE_LOOK_AHEAD = 20
    /**
     * Audio with no text (music, an aside). Tuned on 20 made-up chapters: 1.0 beat 2, 3 and 5 (a dearer skip made the
     * aligner stretch sentences over a music break instead).
     */
    private const val GAP_COST = 1.0
    /** An anchor's default: a boundary 1 s past its moment costs this much (about a clearly wrong pause): it rarely wins. */
    const val ANCHOR_COST_PER_SECOND = 8.0

    private const val START = 0
    private const val NORMAL = 1
    private const val MERGE = 2
    private const val SKIP = 3

    /** One remembered answer: the cheapest way found so far to have a sentence start at a candidate. */
    private class Node(val cost: Double, val kind: Int, val fromSentence: Int, val fromCandidate: Int)

    /**
     * @param firstStartWindowMs how far after the first sound the first sentence may start. 60 s allows for an intro; for a
     *   chapter found from exact markers the text starts at once, so the app passes a few seconds.
     */
    fun <K> align(
        loudnessDb: FloatArray,
        sentences: List<SentenceToAlign<K>>,
        firstStartWindowMs: Long = DEFAULT_FIRST_START_WINDOW_MS,
        settings: AlignerSettings = AlignerSettings(),
        anchors: List<Anchor> = emptyList(),
        preferences: List<StartPreference> = emptyList(),
    ): List<AlignedSentence<K>> = alignDetailed(loudnessDb, sentences, firstStartWindowMs, settings, anchors, preferences).aligned

    /**
     * Step 41, narrator learning: aligns the chapter as [align] does, measures this narrator's habits from the sentences it
     * placed with confidence ([NarratorLearning]), blends them with [prior] (the book's other chapters; [priorWeight] =
     * how much the prior counts) and aligns the chapter once more with those expectations. Without enough confident
     * sentences (and no prior) the first result stands.
     */
    fun <K> alignLearning(
        loudnessDb: FloatArray,
        sentences: List<SentenceToAlign<K>>,
        firstStartWindowMs: Long = DEFAULT_FIRST_START_WINDOW_MS,
        settings: AlignerSettings = AlignerSettings(),
        anchors: List<Anchor> = emptyList(),
        preferences: List<StartPreference> = emptyList(),
        prior: NarratorHabits? = null,
        priorWeight: Double = NarratorLearning.PRIOR_WEIGHT,
    ): Learned<K> {
        val first = alignDetailed(loudnessDb, sentences, firstStartWindowMs, settings, anchors, preferences)
        val own = first.details?.let { NarratorLearning.learn(it, settings, anchors.map { a -> a.sentenceIndex - first.offset }) }
        val map = first.details?.map
        val habits = NarratorLearning.blend(own, prior, priorWeight) ?: return Learned(first.aligned, own, null, map, first.fellBack)
        val again = alignDetailed(loudnessDb, sentences, firstStartWindowMs, NarratorLearning.settingsFor(habits, settings), anchors, preferences)
        return Learned(again.aligned, own, habits, map, again.fellBack)
    }

    /**
     * What [alignLearning] gives: the sentences, this chapter's own habits (null: too few confident sentences), those used,
     * and the pauses found (Step 41c: its noise floor, quiet level and shortest pause, for the log).
     */
    class Learned<K>(
        val aligned: List<AlignedSentence<K>>,
        val own: NarratorHabits?,
        val used: NarratorHabits?,
        val pauses: PauseMap? = null,
        /**
         * Step 45: no placement fitted (e.g. landmarks' limits ruled out every path the beam kept), so the sentences were
         * spread evenly instead. Reported only: the result is the same as before this flag existed.
         */
        val fellBack: Boolean = false,
    )

    /** The pieces as the search placed them, for learning a narrator's habits (Step 41). */
    internal class Details(
        val map: PauseMap,
        /** Per piece: start frame, units, the pause wanted at its end, its text, its sentence, whether it ends its sentence / paragraph */
        val starts: IntArray,
        val units: DoubleArray,
        val wanted: DoubleArray,
        val texts: List<String>,
        val sentenceOf: IntArray,
        val endsSentence: BooleanArray,
        val endsParagraph: BooleanArray,
        val sentenceCount: Int,
        val framesPerUnit: Double,
    )

    internal class Detailed<K>(val aligned: List<AlignedSentence<K>>, val details: Details?, val offset: Int = 0, val fellBack: Boolean = false)

    private fun <K> alignDetailed(
        loudnessDb: FloatArray,
        sentences: List<SentenceToAlign<K>>,
        firstStartWindowMs: Long,
        settings: AlignerSettings,
        anchors: List<Anchor>,
        preferences: List<StartPreference>,
    ): Detailed<K> {
        val window = (firstStartWindowMs / FRAME_MS).toInt()
        if (sentences.isEmpty()) return Detailed(emptyList(), null)
        // Step 40c: where a file may start with an intro, a title at the very start doesn't decide where the text starts.
        // Narrators often read it as part of the announcement ("…by Robert Louis Stevenson. Chapter 10, Henry Jekyll's
        // Full Statement of the Case.") with no pause before it, so it would make the intro look like text. The text
        // after it is placed first; the title then goes just before that text's first pause-free stretch.
        val anchoredTitle = anchors.any { it.sentenceIndex == 0 } || preferences.any { it.sentenceIndex == 0 }
        if (firstStartWindowMs > INTRO_WINDOW_MS && sentences.size > 2 && sentences[0].isHeading && !anchoredTitle) {
            val rest = alignDetailed(
                loudnessDb, sentences.drop(1), firstStartWindowMs, settings,
                anchors.map { it.copy(sentenceIndex = it.sentenceIndex - 1) },
                preferences.map { it.copy(sentenceIndex = it.sentenceIndex - 1) },
            )
            val title = AlignedSentence(sentences[0].id, titleStart(rest.details?.map ?: Pauses.detect(loudnessDb), rest.aligned[0].startMs))
            return Detailed(listOf(title) + rest.aligned, rest.details, offset = rest.offset + 1, fellBack = rest.fellBack)
        }
        // Every sentence becomes one or more pieces (its clauses); the search places pieces, exactly as it placed sentences
        val firstPiece = IntArray(sentences.size + 1)
        val pieceUnits = ArrayList<Double>()
        val pieceWanted = ArrayList<Double>()
        val pieceChar = ArrayList<Int>()
        val pieceText = ArrayList<String>()
        val pieceSentence = ArrayList<Int>()
        val pieceEndsSentence = ArrayList<Boolean>()
        val pieceEndsParagraph = ArrayList<Boolean>()
        for ((k, sentence) in sentences.withIndex()) {
            firstPiece[k] = pieceUnits.size
            val parts = sentence.pieces?.takeIf { it.size > 1 }
                ?: listOf(Piece(0, sentence.units ?: Syllables.units(sentence.text)))
            for ((p, part) in parts.withIndex()) {
                val last = p == parts.lastIndex
                val text = sentence.text.substring(part.charStart.coerceAtMost(sentence.text.length), if (last) sentence.text.length else parts[p + 1].charStart)
                pieceUnits += part.units + settings.extraBreathUnits * NarratorLearning.breaths(text)
                pieceChar += part.charStart
                pieceText += text
                pieceSentence += k
                pieceEndsSentence += last
                pieceEndsParagraph += last && sentence.endsParagraph
                // A clause ends like a sentence (or as this narrator ends clauses, Step 41); only a sentence's last clause
                // can end a paragraph
                pieceWanted += when {
                    last && sentence.endsParagraph -> settings.paragraphPauseFrames
                    last -> settings.sentencePauseFrames
                    else -> settings.clausePauseFrames ?: settings.sentencePauseFrames
                }
            }
        }
        firstPiece[sentences.size] = pieceUnits.size
        val n = pieceUnits.size
        // Anchors and preferences are about sentences: sentence k runs from its first piece to the next sentence's first
        val limits = Limits.of(
            anchors.filter { it.sentenceIndex in sentences.indices }.map { it to firstPiece[it.sentenceIndex] },
            firstPiece,
            preferences.filter { it.sentenceIndex in sentences.indices }.map { it.copy(sentenceIndex = firstPiece[it.sentenceIndex]) },
            n,
        )
        val map = Pauses.detect(loudnessDb)
        val units = pieceUnits.toDoubleArray()
        val wanted = pieceWanted.toDoubleArray()
        fun expectedAt(framesPerUnit: Double) = DoubleArray(units.size) { units[it] * framesPerUnit }

        // Pass 1 with the pace of the whole chapter; pass 2 with the pace measured from where the text really starts
        // (a narrator's intro or a music break would otherwise make every sentence seem a bit longer than it is).
        // With a learned pace (Step 41) one pass is enough.
        var pace = settings.framesPerUnit ?: framesPerUnit(map, units, map.firstSpeech)
        // RW5: a search that runs out of placements is tried again with a wider beam (see [BEAMS]); a chapter that fits
        // with the first beam is placed exactly as before. Only without anchors or preferences: with them a failed search
        // means a landmark that doesn't fit, which LandmarkAlign finds and leaves out by aligning again many times (each
        // of those would also try the wider beams, and landmarks would be kept that the first beam can't fit)
        var beam = BEAMS.first()
        var first: IntArray? = null
        for (b in if (limits.any) BEAMS.take(1) else BEAMS.asList()) {
            beam = b
            first = search(settings, map, expectedAt(pace), wanted, window, limits, b)
            if (first != null) break
        }
        val starts = if (first != null && settings.framesPerUnit == null) {
            val second = framesPerUnit(map, units, first.first())
            search(settings, map, expectedAt(second), wanted, window, limits, beam)?.also { pace = second } ?: first
        } else first ?: spreadEvenly(map, expectedAt(pace), limits)
        val aligned = sentences.mapIndexed { k, s ->
            val clauses = (firstPiece[k] + 1 until firstPiece[k + 1]).map { ClauseStart(pieceChar[it], starts[it] * FRAME_MS) }
            AlignedSentence(s.id, starts[firstPiece[k]] * FRAME_MS, clauses)
        }
        val details = Details(
            map, starts, units, wanted, pieceText, pieceSentence.toIntArray(), pieceEndsSentence.toBooleanArray(),
            pieceEndsParagraph.toBooleanArray(), sentences.size, pace,
        )
        return Detailed(aligned, details, fellBack = first == null)
    }

    /**
     * Where a title read just before the text starts (ms): the start of the stretch of speech before the pause in front of
     * the text's first sentence ([textStartMs]), but no more than [TITLE_MAX_FRAMES] before that pause.
     */
    private fun titleStart(map: PauseMap, textStartMs: Long): Long {
        val textFrame = (textStartMs / FRAME_MS).toInt()
        val pause = map.pauses.lastOrNull { it.end <= textFrame } ?: return textStartMs
        val speechBefore = map.candidates.lastOrNull { it.frame < pause.start }?.frame ?: map.firstSpeech
        return maxOf(speechBefore, pause.start - TITLE_MAX_FRAMES, 0) * FRAME_MS
    }

    /**
     * The narrator's pace: speaking time ÷ units. Speaking time = from [fromFrame] (the first sentence) to the last sound,
     * minus the (n − 1) longest pauses there (the gaps between sentences; shorter ones, at commas, count as speaking).
     */
    private fun framesPerUnit(map: PauseMap, units: DoubleArray, fromFrame: Int): Double {
        val span = (map.lastSpeechEnd - fromFrame).coerceAtLeast(1)
        val gaps = map.pauses.filter { it.start >= fromFrame }.map { it.frames }.sortedDescending().take(units.size - 1).sum()
        val speaking = (span - gaps).coerceAtLeast(span / 4)
        return speaking / units.sum()
    }

    // ---- costs ----

    private fun lengthCost(settings: AlignerSettings, actual: Double, expected: Double): Double {
        val r = ln(actual.coerceAtLeast(1.0) / expected.coerceAtLeast(1.0))
        return settings.lengthWeight * r * r
    }

    /** How well a pause fits a sentence's end. Shorter than expected and longer than expected weigh differently. */
    private fun pauseCost(settings: AlignerSettings, pauseFrames: Int, wantedFrames: Double): Double {
        val r = ln(pauseFrames.coerceAtLeast(1) / wantedFrames)
        return if (r < 0) settings.shortPauseWeight * -r else settings.pauseWeight * r
    }

    /** Audio with no text costs the same whatever its length (a long music break is no less likely than a short one). */
    private fun gapCost(@Suppress("UNUSED_PARAMETER") frames: Int): Double = GAP_COST

    // ---- the search ----

    /**
     * What the anchors allow, per sentence (frames): [latestStart] = it must start by then; [earliestStart] = not before
     * then. Index n is the end of the last sentence. Without anchors both are open and nothing is checked.
     */
    private class Limits(
        val latestStart: IntArray,
        val earliestStart: IntArray,
        val moment: IntArray,
        /** For sentence i: the moment of an anchor on sentence i − 1 (it must not start before it), or −1. */
        val previousMoment: IntArray,
        /** Per sentence: what straying past its anchor's moment costs per frame. */
        val costPerFrame: DoubleArray,
        /** Per sentence: the preferred start (frame, or −1), its free zone (frames) and its cost per frame beyond that. */
        val preferred: IntArray,
        val preferredFree: IntArray,
        val preferredCost: DoubleArray,
        val any: Boolean,
    ) {
        fun allows(i: Int, frame: Int) = !any || (frame <= latestStart[i] && frame >= earliestStart[i])

        /** What starting sentence [i] at [frame] costs for straying into an anchor's slack (0 when it holds exactly). */
        fun strayCost(i: Int, frame: Int): Double {
            if (!any) return 0.0
            var cost = 0.0
            if (i < moment.size && moment[i] >= 0 && frame > moment[i]) cost += costPerFrame[i] * (frame - moment[i])
            if (previousMoment[i] >= 0 && frame < previousMoment[i]) cost += costPerFrame[i - 1] * (previousMoment[i] - frame)
            if (i < preferred.size && preferred[i] >= 0) cost += preferredCost[i] * maxOf(0, abs(frame - preferred[i]) - preferredFree[i])
            return cost
        }
        /** True if sentence [i]'s start is fixed by an anchor (so it can't be hidden inside a merged block). */
        fun constrained(i: Int) = any && (latestStart[i] != Int.MAX_VALUE || earliestStart[i] != Int.MIN_VALUE)

        companion object {
            /**
             * [anchors]: each with the piece where its sentence starts; [firstPiece]: per sentence, its first piece (the
             * sentence after an anchored one must not start before the moment). [n]: the number of pieces.
             */
            fun of(anchors: List<Pair<Anchor, Int>>, firstPiece: IntArray, preferences: List<StartPreference>, n: Int): Limits {
                val latest = IntArray(n + 1) { Int.MAX_VALUE }
                val earliest = IntArray(n + 1) { Int.MIN_VALUE }
                val moment = IntArray(n) { -1 }
                val previous = IntArray(n + 1) { -1 }
                val perFrame = DoubleArray(n + 1)
                // One anchor per sentence: the strongest (a listener's correction beats a gentle preference). Step 45: several
                // equally strong ones on one sentence (landmarks heard where it starts AND later inside it) all hold: it starts
                // by the earliest moment and lasts until at least the latest. (With one anchor per sentence, as before Step 45,
                // nothing changes.)
                for (group in anchors.groupBy { it.first.sentenceIndex }.values) {
                    val strongest = group.maxOf { it.first.costPerSecond }
                    val same = group.filter { it.first.costPerSecond == strongest }
                    val k = same.first().second
                    val a = same.minBy { it.first.atMs }.first // the earliest: its start side
                    val z = same.maxBy { it.first.atMs }.first // the latest: its end side
                    val next = firstPiece[a.sentenceIndex + 1]
                    latest[k] = minOf(latest[k], ((a.atMs + a.slackMs) / FRAME_MS).toInt())
                    earliest[next] = maxOf(earliest[next], ((z.atMs - z.slackMs) / FRAME_MS).toInt())
                    moment[k] = (a.atMs / FRAME_MS).toInt()
                    previous[next] = (z.atMs / FRAME_MS).toInt()
                    perFrame[k] = a.costPerSecond * FRAME_MS / 1000.0
                    // The anchor's cost applies where its sentence ends too (previousMoment reads perFrame[next − 1])
                    if (next - 1 != k) perFrame[next - 1] = perFrame[k]
                }
                val preferred = IntArray(n) { -1 }
                val free = IntArray(n)
                val prefCost = DoubleArray(n)
                for (p in preferences) {
                    preferred[p.sentenceIndex] = (p.startMs / FRAME_MS).toInt()
                    free[p.sentenceIndex] = (p.freeMs / FRAME_MS).toInt()
                    prefCost[p.sentenceIndex] = p.costPerSecond * FRAME_MS / 1000.0
                }
                return Limits(latest, earliest, moment, previous, perFrame, preferred, free, prefCost, anchors.isNotEmpty() || preferences.isNotEmpty())
            }
        }
    }

    /** The best start frame for every sentence, or null if no path fits at all. */
    private fun search(
        settings: AlignerSettings,
        map: PauseMap,
        expected: DoubleArray,
        wanted: DoubleArray,
        firstStartWindow: Int,
        limits: Limits,
        beam: Double,
    ): IntArray? {
        val c = map.candidates
        val n = expected.size
        val m = c.size
        if (m == 0) return null
        val t = IntArray(m) { c[it].frame }
        val p = IntArray(m) { c[it].pauseFrames }
        /** Where the speaking before candidate j stops (= where its pause begins). */
        fun speechEnd(j: Int) = t[j] - p[j]

        val layers = arrayOfNulls<HashMap<Int, Node>>(n)
        fun offer(i: Int, j: Int, node: Node) {
            val layer = layers[i] ?: HashMap<Int, Node>().also { layers[i] = it }
            val old = layer[j]
            if (old == null || node.cost < old.cost) layer[j] = node
        }

        // The first sentence: any candidate in the start window (before it: a narrator's intro, credits…). Like every sentence,
        // it's judged by the pause in front of it, which after an intro is a long, paragraph-like one.
        for (j in 0 until m) {
            if (t[j] - t[0] > firstStartWindow) break
            // After an intro there's normally a clear pause: starting after a short one costs more
            val cost = if (j == 0) 0.0 else START_PAUSE_WEIGHT * maxOf(0.0, ln(PARAGRAPH_PAUSE_FRAMES / p[j].coerceAtLeast(1)))
            offer(0, j, Node(cost, START, -1, -1))
        }

        for (i in 0 until n) {
            val layer = layers[i] ?: return null
            // Audio with no text before sentence i: move its start later (cheapest first, so chains add up correctly).
            // Not before the first sentence: how much audio may come before it is the start window's decision.
            if (i > 0) for (k in layer.keys.sorted()) {
                val from = layer[k] ?: continue
                for (j in k + 1..minOf(m - 1, k + LOOK_AHEAD)) {
                    offer(i, j, Node(from.cost + gapCost(speechEnd(j) - t[k]), SKIP, i, k))
                }
            }
            // Anchors: only starts they allow ("Narrator is here": the narrator was inside this sentence then)
            if (limits.any) {
                layer.entries.removeAll { !limits.allows(i, t[it.key]) }
                for (e in layer.entries) {
                    val extra = limits.strayCost(i, t[e.key])
                    if (extra > 0) e.setValue(Node(e.value.cost + extra, e.value.kind, e.value.fromSentence, e.value.fromCandidate))
                }
            }
            if (layer.isEmpty()) return null
            // Keep only the promising answers (the "beam")
            val best = layer.values.minOf { it.cost }
            layer.entries.removeAll { it.value.cost > best + beam }
            if (i == n - 1) break

            for ((k, from) in layer) {
                // Normal: sentence i runs from candidate k until the pause before candidate j, where sentence i+1 starts
                for (j in k + 1..minOf(m - 1, k + LOOK_AHEAD)) {
                    val cost = lengthCost(settings, (speechEnd(j) - t[k]).toDouble(), expected[i]) + pauseCost(settings, p[j], wanted[i])
                    offer(i + 1, j, Node(from.cost + cost, NORMAL, i, k))
                }
                // Merge: sentences i … i+g−1 said in one breath (g = 2 or 3), then sentence i+g starts at j
                for (g in 2..MAX_MERGED) {
                    if (i + g >= n) break
                    // An anchored sentence's start can't be hidden inside a block said in one breath
                    if (limits.any && (i + 1 until i + g).any(limits::constrained)) break
                    val together = (i until i + g).sumOf { expected[it] }
                    for (j in k + 1..minOf(m - 1, k + MERGE_LOOK_AHEAD)) {
                        val cost = lengthCost(settings, (speechEnd(j) - t[k]).toDouble(), together) +
                            pauseCost(settings, p[j], wanted[i + g - 1]) + settings.mergeCost * (g - 1)
                        offer(i + g, j, Node(from.cost + cost, MERGE, i, k))
                    }
                }
            }
        }

        // The end: the last sentence (or the last 2–3, in one breath) runs until the final sound, or until an earlier pause
        // with text-less audio after it (an outro, music)
        var bestEnd: Triple<Double, Int, Int>? = null // cost, sentence, candidate
        var bestEndFrame = 0
        fun tryEnd(i: Int, k: Int, from: Node) {
            if (limits.any && (i + 1 until n).any(limits::constrained)) return
            val exp = (i until n).sumOf { expected[it] }
            val merged = n - i > 1
            val ends = buildList {
                add(map.lastSpeechEnd)
                for (j in k + 1..minOf(m - 1, k + LOOK_AHEAD)) add(speechEnd(j))
            }
            for (end in ends) {
                if (end <= t[k]) continue
                if (limits.any && end < limits.earliestStart[n]) continue // an anchor in the last sentence: it lasts until then
                val strayEnd = if (limits.any && limits.previousMoment[n] >= 0 && end < limits.previousMoment[n]) {
                    limits.costPerFrame[n - 1] * (limits.previousMoment[n] - end)
                } else 0.0
                var cost = from.cost + lengthCost(settings, (end - t[k]).toDouble(), exp) + settings.mergeCost * (n - i - 1)
                if (end != map.lastSpeechEnd) cost += gapCost(map.lastSpeechEnd - end)
                cost += strayEnd
                if (bestEnd == null || cost < bestEnd!!.first) {
                    bestEnd = Triple(cost, i, k); bestEndFrame = end
                }
            }
        }
        for (i in maxOf(0, n - MAX_MERGED) until n) layers[i]?.forEach { (k, node) -> tryEnd(i, k, node) }
        val (_, endSentence, endCandidate) = bestEnd ?: return null

        // Walk back along the remembered answers to read off every sentence's start
        val starts = IntArray(n) { -1 }
        spreadInside(starts, endSentence, n, t[endCandidate], bestEndFrame, expected)
        var i = endSentence
        var j = endCandidate
        while (i >= 0) {
            if (starts[i] < 0) starts[i] = t[j]
            val node = layers[i]?.get(j) ?: break
            when (node.kind) {
                START -> break
                SKIP -> j = node.fromCandidate // same sentence; its start stays the later one
                NORMAL -> { i = node.fromSentence; j = node.fromCandidate }
                MERGE -> {
                    val from = node.fromSentence
                    spreadInside(starts, from, i, t[node.fromCandidate], speechEnd(j), expected)
                    i = from
                    j = node.fromCandidate
                }
            }
        }
        return if (starts.all { it >= 0 }) starts else null
    }

    /**
     * Sentences [from] … [until]−1 said in one breath from [blockStart] to [blockEnd]: the block is divided by their
     * expected lengths to estimate where each one after the first starts.
     */
    private fun spreadInside(starts: IntArray, from: Int, until: Int, blockStart: Int, blockEnd: Int, expected: DoubleArray) {
        val total = (from until until).sumOf { expected[it] }
        var acc = 0.0
        for (s in from until until) {
            if (s > from) starts[s] = blockStart + ((blockEnd - blockStart) * acc / total).toInt()
            acc += expected[s]
        }
    }

    /**
     * Fallback when no path fits (very unusual audio): spread the sentences by their expected lengths. With anchors, each
     * anchored sentence is centred on its moment and the others are spread between those fixed points, so the anchors
     * still hold.
     */
    private fun spreadEvenly(map: PauseMap, expected: DoubleArray, limits: Limits): IntArray {
        val n = expected.size
        val fixed = sortedMapOf(0 to map.firstSpeech, n to map.lastSpeechEnd)
        if (limits.any) for (k in 0 until n) {
            if (limits.moment[k] < 0) continue
            fixed[k] = (limits.moment[k] - (expected[k] / 2).toInt()).coerceAtLeast(fixed[0]!!)
        }
        val starts = IntArray(n)
        val points = fixed.entries.toList()
        for ((a, b) in points.zipWithNext()) {
            val span = (b.value - a.value).coerceAtLeast(1)
            val total = (a.key until b.key).sumOf { expected[it] }.coerceAtLeast(1.0)
            var acc = 0.0
            for (i in a.key until b.key) {
                starts[i] = (a.value + span * acc / total).toInt()
                acc += expected[i]
            }
        }
        return starts
    }
}
