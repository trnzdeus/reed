package com.trnzdeus.reed.sync.align

import java.io.File
import kotlin.test.Test

/**
 * Tunes the aligner on real chapters (not a normal test: does nothing unless REED_TUNING_DIR is set).
 * The folder holds numbers only, exported by the app's EarCheckClips#exportAlignerInput (loudness per 10 ms, each
 * sentence's syllable units and paragraph flag) plus `truth.tsv`, the true sentence starts the ear check measured
 * (tools/earcheck). Prints how many measured starts each setting gets within 0.5 s and 0.1 s, overall and per chapter.
 */
class RealChapterTuning {

    @Test
    fun tune() {
        val dir = System.getenv("REED_TUNING_DIR")?.let(::File) ?: return
        val book = RealChapters.load(dir)

        fun score(label: String, settings: AlignerSettings): Int {
            val s = book.score(settings)
            println("%-62s %3d/%d (%.1f%%) within 0.5 s, %3d within 0.1 s %s".format(label, s.within, s.total, s.percent, s.tenth, s.perChapter))
            return s.within
        }

        score("v3", AlignerSettings(4.0, 0.6, 0.6, 1.5, 35.0, 90.0))
        score("defaults", AlignerSettings())
        if (System.getenv("REED_TUNING_GRID") == null) return
        val results = mutableListOf<Pair<Int, String>>()
        for (short in listOf(1.5, 2.0, 2.5, 3.0)) for (length in listOf(2.5, 3.0, 3.5)) for (long in listOf(0.3, 0.6, 1.0))
            for (merge in listOf(1.5, 2.5)) for (sentencePause in listOf(25.0, 35.0, 50.0)) {
                val label = "short $short length $length long $long merge $merge sentence pause $sentencePause"
                results += score(label, AlignerSettings(length, long, short, merge, sentencePause, 90.0)) to label
            }
        println("BEST:"); results.sortedByDescending { it.first }.take(12).forEach { println("  ${it.first}  ${it.second}") }
    }
}
