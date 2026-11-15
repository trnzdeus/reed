package com.trnzdeus.reed.sync.align

import kotlin.math.abs

/**
 * One narrator's habits in one chapter (Step 41), measured from the sentences the aligner placed with confidence. All
 * pauses in frames of 10 ms.
 * @param sentencePause typical pause at the end of a sentence (median)
 * @param paragraphPause … of a paragraph (null: too few seen)
 * @param clausePause … of a clause, at ; or : (null: too few seen)
 * @param breathPause average pause per , ; : — – inside a sentence (null: too few seen)
 * @param framesPerUnit speaking pace without those pauses (frames per unit)
 * @param learnedFrom how many confident sentences (or clauses) it was measured on
 */
data class NarratorHabits(
    val sentencePause: Double,
    val paragraphPause: Double?,
    val clausePause: Double?,
    val breathPause: Double?,
    val framesPerUnit: Double,
    val learnedFrom: Int,
)

/**
 * Narrator learning (Step 41, CLAUDE.md Step 5 item 4): after a chapter is aligned, measure how THIS narrator pauses and how
 * fast they speak, from the sentences placed with confidence only, and align the chapter again with those expectations.
 *
 * Confident = it starts on a clear pause and so does the next one, its length is close to what was expected, it isn't in
 * a stretch said in one breath or next to skipped audio, it isn't the chapter's first or last, and no correction is near
 * it. A wrongly placed sentence would teach wrong habits; these rules keep those out.
 *
 * The expectations keep their tuned meaning: the tuned pauses (35 / 90 frames) are scaled by how this narrator's typical
 * pauses compare with Dawnshard's (on which they were tuned), measured once ([REFERENCE_SENTENCE_PAUSE],
 * [REFERENCE_PARAGRAPH_PAUSE]).
 */
object NarratorLearning {
    /** Fewer confident sentence ends than this: nothing is learned from the chapter */
    const val MIN_SENTENCES = 20
    private const val MIN_OTHER = 5

    /**
     * Dawnshard's typical sentence-end and paragraph-end pauses (frames): the median over its chapters of what learning
     * measured with engine v7, once, in Step 41 (docs/results-narrator-learning.md).
     */
    const val REFERENCE_SENTENCE_PAUSE = 62.0
    const val REFERENCE_PARAGRAPH_PAUSE = 106.0

    /**
     * How much the book's other chapters count against this chapter's own measurements. Chosen on Dawnshard's tuning set
     * only (Step 41): 0 → 94.6%, 0.25 → 95.0%, 0.5 → 95.2%, 0.75 → 95.2%; a tie, so the middle value (the rule set before
     * looking).
     */
    const val PRIOR_WEIGHT = 0.5

    /** What the caller's units already count per , ; : — – ([SpokenLength.PUNCTUATION_UNITS]) */
    private const val BREATH_UNITS_IN_INPUT = SpokenLength.PUNCTUATION_UNITS

    private const val BREATHS = ",;:—–"

    /** The breath marks inside a piece's text (a ; or : that ends it is its end, not a breath inside). */
    fun breaths(text: String): Int {
        val t = text.trimEnd()
        val inner = if (t.isNotEmpty() && t.last() in ";:") t.dropLast(1) else t
        return inner.count { it in BREATHS }
    }

    internal fun learn(d: PauseRhythmAligner.Details, settings: AlignerSettings, anchoredSentences: List<Int>): NarratorHabits? {
        val pauseAt = d.map.candidates.associate { it.frame to it.pauseFrames }
        val real = d.map.minPauseFrames
        val sentenceEnds = mutableListOf<Double>()
        val paragraphEnds = mutableListOf<Double>()
        val clauseEnds = mutableListOf<Double>()
        val paces = mutableListOf<Double>()
        val breathPauses = mutableListOf<Double>()
        val n = d.starts.size
        for (i in 1 until n - 1) {
            val k = d.sentenceOf[i]
            if (k == 0 || k == d.sentenceCount - 1) continue
            if (anchoredSentences.any { abs(it - k) <= 2 }) continue
            val pStart = pauseAt[d.starts[i]] ?: continue // merged into a block (spread, not on a pause)
            val pEnd = pauseAt[d.starts[i + 1]] ?: continue
            // Step 41c: only real pauses teach (never a short dip inside speech; the very first sound's "pause" is fine)
            if (pStart < real || pEnd < real) continue
            if (pStart < 0.5 * d.wanted[i - 1] || pEnd < 0.5 * d.wanted[i]) continue
            val speechEnd = d.starts[i + 1] - pEnd
            val length = speechEnd - d.starts[i]
            val expected = d.units[i] * d.framesPerUnit
            if (length <= 0 || length / expected !in 0.7..1.4) continue
            when {
                d.endsParagraph[i] -> paragraphEnds += pEnd.toDouble()
                d.endsSentence[i] -> sentenceEnds += pEnd.toDouble()
                else -> clauseEnds += pEnd.toDouble()
            }
            // Pauses inside the piece (at commas, dashes) and the speaking pace without them
            val inner = d.map.pauses.filter { it.frames >= real && it.start > d.starts[i] && it.end < speechEnd }.sumOf { it.frames }
            val marks = breaths(d.texts[i])
            val units = d.units[i] - marks * (BREATH_UNITS_IN_INPUT + settings.extraBreathUnits)
            if (units > 1.0) paces += (length - inner) / units
            if (marks > 0) breathPauses += inner.toDouble() / marks
        }
        if (sentenceEnds.size < MIN_SENTENCES || paces.size < MIN_SENTENCES) return null
        return NarratorHabits(
            sentencePause = median(sentenceEnds),
            paragraphPause = paragraphEnds.takeIf { it.size >= MIN_OTHER }?.let(::median),
            clausePause = clauseEnds.takeIf { it.size >= MIN_OTHER }?.let(::median),
            breathPause = breathPauses.takeIf { it.size >= MIN_OTHER }?.let(::median),
            framesPerUnit = median(paces),
            learnedFrom = sentenceEnds.size + paragraphEnds.size + clauseEnds.size,
        )
    }

    /** This chapter's habits blended with the book's other chapters' ([prior]): w × prior + (1 − w) × own. */
    fun blend(own: NarratorHabits?, prior: NarratorHabits?, w: Double): NarratorHabits? {
        if (own == null || w <= 0.0 || prior == null) return own ?: prior
        fun mix(a: Double?, b: Double?): Double? = when {
            a == null -> b
            b == null -> a
            else -> w * b + (1 - w) * a
        }
        return NarratorHabits(
            mix(own.sentencePause, prior.sentencePause)!!, mix(own.paragraphPause, prior.paragraphPause),
            mix(own.clausePause, prior.clausePause), mix(own.breathPause, prior.breathPause),
            mix(own.framesPerUnit, prior.framesPerUnit)!!, own.learnedFrom,
        )
    }

    /** The typical habits of several chapters (each field's median), e.g. the book's chapters prepared so far. */
    fun typical(chapters: List<NarratorHabits>): NarratorHabits? {
        if (chapters.isEmpty()) return null
        fun med(f: (NarratorHabits) -> Double?) = chapters.mapNotNull(f).takeIf { it.isNotEmpty() }?.let(::median)
        return NarratorHabits(med { it.sentencePause }!!, med { it.paragraphPause }, med { it.clausePause }, med { it.breathPause },
            med { it.framesPerUnit }!!, chapters.sumOf { it.learnedFrom })
    }

    /** The aligner's expectations for a narrator with [h]'s habits (the tuned ones scaled; ratios kept within reason). */
    fun settingsFor(h: NarratorHabits, base: AlignerSettings = AlignerSettings()): AlignerSettings {
        val sentenceRatio = (h.sentencePause / REFERENCE_SENTENCE_PAUSE).coerceIn(0.5, 2.0)
        val sentence = base.sentencePauseFrames * sentenceRatio
        val paragraph = base.paragraphPauseFrames * ((h.paragraphPause ?: (h.sentencePause * REFERENCE_PARAGRAPH_PAUSE / REFERENCE_SENTENCE_PAUSE)) / REFERENCE_PARAGRAPH_PAUSE).coerceIn(0.5, 2.0)
        val clause = h.clausePause?.let { sentence * (it / h.sentencePause).coerceIn(0.3, 1.5) }
        val breathUnits = h.breathPause?.let { it / h.framesPerUnit }
        val extra = breathUnits?.let { (it - BREATH_UNITS_IN_INPUT).coerceIn(-BREATH_UNITS_IN_INPUT, 2.0) } ?: 0.0
        return base.copy(
            sentencePauseFrames = sentence, paragraphPauseFrames = paragraph, clausePauseFrames = clause,
            framesPerUnit = h.framesPerUnit, extraBreathUnits = extra,
        )
    }

    private fun median(values: List<Double>): Double = values.sorted()[values.size / 2]
}
