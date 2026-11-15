package com.trnzdeus.reed.sync.align

import com.trnzdeus.reed.sync.align.RealChapters.Companion.median
import java.io.File
import kotlin.test.Test

/**
 * Step 40's study, not a normal test: does nothing unless REED_PHONEMES is set (`tune`, `judge` or `scale`).
 *
 * - `scale`: the phoneme sum ÷ syllables over Dawnshard's text ([SpokenLength.SCALE]).
 * - `tune`: tries a few phoneme settings on **Dawnshard's tuning set only** (`truth.tsv` + `words.tsv`, the
 *   evenly spread ear check), for the aligner (sentence starts) and the sweep (word starts).
 * - `judge`: syllables vs phonemes on the sets never used for tuning: Dawnshard's held-out ear check
 *   (`truth-heldout.tsv` + `words-heldout.tsv`) and Jekyll & Hyde (`truth.tsv` + `words.tsv`).
 */
class PhonemeStudy {
    private val testdata = File(System.getProperty("user.dir")).parentFile.resolve("testdata")
    private val dawnshard = testdata.resolve("dawnshard-aligner")
    private val jekyll = testdata.resolve("jekyll-aligner")

    @Test
    fun study() {
        val mode = System.getenv("REED_PHONEMES") ?: return
        val cmu = CmuDict.pronunciations ?: return println("no ${CmuDict.file}: run tools/build-dictionary.py --fetch-only")
        when (mode) {
            "scale" -> scale(cmu)
            "tune" -> tune(cmu)
            "judge" -> judge(cmu)
        }
    }

    /** Phoneme sum ÷ syllables over Dawnshard's words (numbers left out) for [weights]. */
    private fun scaleFor(cmu: Pronunciations, weights: PhonemeWeights): Double {
        val raw = SpokenLength(cmu, weights, scale = 1.0)
        var phonemes = 0.0; var syllables = 0
        for (c in RealChapters.load(dawnshard).chapters) for (s in c.sentences) for (m in Regex("[\\p{L}\\p{N}'’]+").findAll(s.text)) {
            if (m.value.any(Char::isDigit)) continue
            phonemes += raw.wordUnits(m.value); syllables += Syllables.syllablesIn(m.value.lowercase())
        }
        return syllables / phonemes
    }

    private fun scale(cmu: Pronunciations) {
        val raw = SpokenLength(cmu, scale = 1.0)
        var phonemes = 0.0; var syllables = 0; var known = 0; var unknown = 0
        val unknownWords = HashMap<String, Int>()
        for (c in RealChapters.load(dawnshard).chapters) for (s in c.sentences) for (m in Regex("[\\p{L}\\p{N}'’]+").findAll(s.text)) {
            val w = m.value
            if (w.any(Char::isDigit)) continue
            phonemes += raw.wordUnits(w); syllables += Syllables.syllablesIn(w.lowercase())
            if (SpokenLength.lookupKeys(w).any { cmu.phonemes(it) != null }) known++ else { unknown++; unknownWords.merge(w.lowercase(), 1, Int::plus) }
        }
        println("SCALE (syllables / phoneme sum) = %.4f".format(scaleFor(cmu, PhonemeWeights())))
        println("phoneme sum / syllables = %.4f  (words known %d, unknown %d = %.1f%%)".format(phonemes / syllables, known, unknown, 100.0 * unknown / (known + unknown)))
        println("most common unknown: " + unknownWords.entries.sortedByDescending { it.value }.take(40).joinToString { "${it.key} ${it.value}" })
    }

    /** One way of estimating lengths, by name. */
    private class Variant(val label: String, val length: SpokenLength?)

    private fun line(label: String, book: RealChapters, aligner: SpokenLength?, sweep: SpokenLength?, alignedCache: MutableMap<String, Map<Int, List<Long>>>, alignerKey: String): String {
        val aligned = alignedCache.getOrPut(alignerKey) { book.align() }
        val s = book.score(aligned = aligned)
        val w = book.wordErrors(aligned, sweep)
        return "%-44s starts %4d/%d (%.1f%%) within 0.5 s, median gap %4d ms | words: following median %4d ms (n=%d), shape median %3d ms (n=%d)"
            .format(label, s.within, s.total, s.percent, s.medianGapMs, median(w.following), w.following.size, median(w.shape), w.shape.size)
    }

    private fun tune(cmu: Pronunciations) {
        val base = PhonemeWeights()
        val variants = mutableListOf(Variant("syllables (today)", null), Variant("phonemes, starting weights", SpokenLength(cmu)))
        variants += Variant("phonemes, unknown words by syllables", SpokenLength(cmu, guessUnknown = false))
        val scales = HashMap<Pair<Double, Double>, Double>()
        for (unstressed in listOf(0.4, 0.55, 0.7)) for (consonants in listOf(0.6, 0.8, 1.0, 1.25)) for (punct in listOf(0.4, 0.6, 0.9)) {
            val w = base.copy(
                unstressedVowel = unstressed, schwa = unstressed * 0.8, secondaryVowel = (1.0 + unstressed) / 2,
                stop = base.stop * consonants, fricative = base.fricative * consonants, affricate = base.affricate * consonants,
                nasal = base.nasal * consonants, approximant = base.approximant * consonants,
            )
            variants += Variant("unstressed $unstressed consonants ×$consonants punct $punct", SpokenLength(cmu, w, punctuationUnits = punct, scale = scales.getOrPut(unstressed to consonants) { scaleFor(cmu, w) }))
        }
        for (v in variants) {
            val book = RealChapters.load(dawnshard, "truth.tsv", "words.tsv", v.length)
            println("TUNE " + line(v.label, book, v.length, v.length, HashMap(), v.label))
        }
    }

    private fun judge(cmu: Pronunciations) {
        for ((name, dir, truth, words) in listOf(
            listOf("Dawnshard held-out", dawnshard, "truth-heldout.tsv", "words-heldout.tsv"),
            listOf("Jekyll & Hyde", jekyll, "truth.tsv", "words.tsv"),
        )) {
            dir as File
            if (!dir.resolve(truth as String).exists()) { println("$name: not there"); continue }
            val phonemes = SpokenLength(cmu)
            val syllableBook = RealChapters.load(dir, truth, words as String)
            val phonemeBook = RealChapters.load(dir, truth, words, phonemes)
            val cache = HashMap<String, Map<Int, List<Long>>>()
            println("JUDGE $name")
            println("  " + line("syllables (aligner + sweep)", syllableBook, null, null, cache, "s"))
            println("  " + line("syllable aligner + phoneme sweep", syllableBook, null, phonemes, cache, "s"))
            println("  " + line("phonemes (aligner + sweep)", phonemeBook, phonemes, phonemes, cache, "p"))
        }
    }
}
