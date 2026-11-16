package com.trnzdeus.reed.sync.align

import com.trnzdeus.reed.sync.align.RealChapters.Companion.median
import java.io.File
import kotlin.test.Test

/**
 * Step 41's judge, not a normal test: does nothing unless REED_NARRATOR is set (`habits` or `judge`).
 * Engine v7 vs v7 + narrator learning (a third pass with this chapter's habits, blended with the book's earlier chapters'
 * by w). Dawnshard's tuning set is the only set w may be chosen on.
 */
class NarratorStudy {
    private val testdata = File(System.getProperty("user.dir")).parentFile.resolve("testdata")

    private fun alignBook(book: RealChapters, w: Double?): Pair<Map<Int, List<AlignedSentence<String>>>, Map<Int, NarratorHabits?>> {
        val out = LinkedHashMap<Int, List<AlignedSentence<String>>>()
        val habits = LinkedHashMap<Int, NarratorHabits?>()
        for (c in book.chapters.sortedBy { it.index }) {
            val list = if (w == null) {
                PauseRhythmAligner.align(c.loudness, c.sentences, c.windowMs)
            } else {
                val prior = NarratorLearning.typical(habits.values.filterNotNull())
                val r = PauseRhythmAligner.alignLearning(c.loudness, c.sentences, c.windowMs, prior = prior, priorWeight = w)
                habits[c.index] = r.own
                r.aligned
            }
            out[c.index] = list.map { a -> AlignedSentence(a.id, c.startMs + a.startMs, a.clauses.map { ClauseStart(it.char, c.startMs + it.startMs) }) }
        }
        return out to habits
    }

    @Test
    fun study() {
        val mode = System.getenv("REED_NARRATOR") ?: return
        val cmu = CmuDict.pronunciations ?: return println("no CMUdict")
        val length = SpokenLength(cmu)
        val sets = listOf(
            listOf("Dawnshard tuning", "dawnshard-aligner", "truth.tsv", "words.tsv"),
            listOf("Dawnshard held-out", "dawnshard-aligner", "truth-heldout.tsv", "words-heldout.tsv"),
            listOf("Jekyll", "jekyll-aligner", "truth.tsv", "words.tsv"),
            listOf("Call of the Wild", "cotw-aligner", "truth.tsv", "words.tsv"),
            listOf("Christmas Carol", "carol-aligner", "truth.tsv", "words.tsv"),
            listOf("Pride and Prejudice", "pp-aligner", "truth.tsv", "words.tsv"),
        )
        val weights: List<Double?> = when (mode) {
            "habits" -> listOf(0.0)
            "v8" -> listOf(NarratorLearning.PRIOR_WEIGHT) // engine v8 as the app runs it
            else -> listOf(null, 0.0, 0.25, 0.5, 0.75)
        }
        for ((name, dir, truth, words) in sets) {
            val folder = testdata.resolve(dir)
            if (!folder.resolve(truth).exists()) continue
            val book = RealChapters.load(folder, truth, words, length, clauses = true)
            for (w in weights) {
                val (full, habits) = alignBook(book, w)
                if (mode == "habits") {
                    if (name.endsWith("held-out")) continue
                    for ((ch, h) in habits) println("HABITS %-18s ch %2d: %s".format(name, ch, h?.let {
                        "sentence %.0f paragraph %s clause %s breath %s pace %.1f (from %d)".format(it.sentencePause, it.paragraphPause?.let { v -> "%.0f".format(v) }, it.clausePause?.let { v -> "%.0f".format(v) }, it.breathPause?.let { v -> "%.1f".format(v) }, it.framesPerUnit, it.learnedFrom)
                    } ?: "too few confident sentences"))
                    val all = habits.values.filterNotNull()
                    println("HABITS %-18s typical: %s".format(name, NarratorLearning.typical(all)))
                    continue
                }
                val aligned = book.starts(full)
                val s = book.score(aligned = aligned)
                val wErr = book.wordErrors(aligned, length, full)
                println("NARRATOR %-20s %-14s starts %4d/%d (%.1f%%) median gap %3d ms | words following %4d ms, shape %3d ms"
                    .format(name, w?.let { "learning w=$it" } ?: "v7", s.within, s.total, s.percent, s.medianGapMs, median(wErr.following), median(wErr.shape)))
            }
        }
    }
}
