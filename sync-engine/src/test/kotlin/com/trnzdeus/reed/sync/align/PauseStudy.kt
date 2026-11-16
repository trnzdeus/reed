package com.trnzdeus.reed.sync.align

import com.trnzdeus.reed.sync.align.RealChapters.Companion.median
import java.io.File
import kotlin.test.Test

/**
 * Step 41c's judge, not a normal test: does nothing unless REED_PAUSES is set (`stats`, `judge`, or `exam` = engine v9 only,
 * once, as in Step 41d). Engine v8's pause rules
 * vs the noise-aware ones (each fix alone and together), with narrator learning as the app runs it.
 */
class PauseStudy {
    private val testdata = File(System.getProperty("user.dir")).parentFile.resolve("testdata")

    private val sets = listOf(
        listOf("Dawnshard tuning", "dawnshard-aligner", "truth.tsv", "words.tsv"),
        listOf("Dawnshard held-out", "dawnshard-aligner", "truth-heldout.tsv", "words-heldout.tsv"),
        listOf("Jekyll", "jekyll-aligner", "truth.tsv", "words.tsv"),
        listOf("Call of the Wild", "cotw-aligner", "truth.tsv", "words.tsv"),
        listOf("Christmas Carol", "carol-aligner", "truth.tsv", "words.tsv"), // Step 41d's exam
        listOf("Pride and Prejudice", "pp-aligner", "truth.tsv", "words.tsv"), // Step 41g: the third exam
        listOf("P&P new text 41h", "pp-aligner-41h", "truth.tsv", "words.tsv"), // Step 41h: drop-cap letters put back
    )

    private fun variants(): List<Pair<String, PauseRules>> {
        if (System.getenv("REED_PAUSES") == "exam") return listOf("default" to PauseRules())
        if (System.getenv("REED_PAUSES") == "41f") return listOf(
            "v9 (a+b+c)" to PauseRules.V9,
            "b+c (41f default)" to PauseRules(),
            "b+c + pause level" to PauseRules(pauseLevel = true),
        )
        val only = System.getenv("REED_PAUSES_CAPS")?.split(",")?.map { it.trim().toInt() }
        if (only != null) return only.map { "a+b+c, cap ${it * 10} ms" to PauseRules(maxMinimumFrames = it) }
        return listOf(
            "v8" to PauseRules.V8,
            "a: noise-relative quiet" to PauseRules(adaptiveMinimum = false),
            "b+c: minimum from the recording" to PauseRules(noiseMarginDb = null),
            "a+b+c" to PauseRules.V9,
        )
    }

    @Test
    fun study() {
        val mode = System.getenv("REED_PAUSES") ?: return
        val cmu = CmuDict.pronunciations ?: return println("no CMUdict")
        val length = SpokenLength(cmu)
        try {
            for ((name, dir, truth, words) in sets) {
                val folder = testdata.resolve(dir)
                if (!folder.resolve(truth).exists()) continue
                val book = RealChapters.load(folder, truth, words, length, clauses = true)
                for ((label, rules) in variants()) {
                    Pauses.rules = rules
                    if (mode == "stats") {
                        if (name.endsWith("held-out")) continue
                        val maps = book.chapters.sortedBy { it.index }.map { Pauses.detect(it.loudness) }
                        val minutes = book.chapters.sumOf { it.loudness.size } / 6000.0
                        println("PAUSES %-18s %-32s noise %s | quiet below %s | minimum %s ms | %.1f pauses/min".format(
                            name, label,
                            maps.map { it.noiseFloorDb?.let { n -> "%.0f".format(n) } ?: "muted" }.distinct().joinToString(","),
                            maps.map { it.thresholdDb.toInt() }.let { "${it.min()}…${it.max()}" },
                            maps.map { it.minPauseFrames * 10 }.let { "${it.min()}…${it.max()}" },
                            maps.sumOf { it.pauses.size } / minutes))
                        continue
                    }
                    val full = book.alignFull(learning = true)
                    val aligned = book.starts(full)
                    val s = book.score(aligned = aligned)
                    val wErr = book.wordErrors(aligned, length, full)
                    println("JUDGE %-18s %-32s starts %4d/%d (%.1f%%) median gap %3d ms | words following %4d ms, shape %3d ms | %s"
                        .format(name, label, s.within, s.total, s.percent, s.medianGapMs, median(wErr.following), median(wErr.shape), s.perChapter))
                }
            }
        } finally {
            Pauses.rules = PauseRules()
        }
    }
}
