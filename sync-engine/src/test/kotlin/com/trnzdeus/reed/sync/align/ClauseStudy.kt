package com.trnzdeus.reed.sync.align

import com.trnzdeus.reed.sync.align.RealChapters.Companion.median
import java.io.File
import kotlin.test.Test

/**
 * Step 40c's judge, not a normal test: does nothing unless REED_CLAUSES is set. For each set, engine v6 (whole
 * sentences) vs v7 (clauses split at ; and : placed as pieces of their own): sentence starts within 0.5 s, median gap, and
 * word starts inside sentences (following = the sweep over the aligner's spans and clause anchors; shape = the sweep's
 * shape between the first and last heard word). Dawnshard's tuning set is the only set anything may be chosen on.
 */
class ClauseStudy {
    private val testdata = File(System.getProperty("user.dir")).parentFile.resolve("testdata")

    @Test
    fun judge() {
        System.getenv("REED_CLAUSES") ?: return
        val cmu = CmuDict.pronunciations ?: return println("no CMUdict")
        val length = SpokenLength(cmu)
        for ((name, dir, truth, words) in listOf(
            listOf("Dawnshard tuning", "dawnshard-aligner", "truth.tsv", "words.tsv"),
            listOf("Dawnshard held-out", "dawnshard-aligner", "truth-heldout.tsv", "words-heldout.tsv"),
            listOf("Jekyll (new truth)", "jekyll-aligner", "truth.tsv", "words.tsv"),
        )) {
            val folder = testdata.resolve(dir)
            if (!folder.resolve(truth).exists()) { println("CLAUSES $name: not there"); continue }
            for ((label, clauses, headings) in listOf(
                Triple("v6", false, false), Triple("+A clause pieces", true, false),
                Triple("+C titles at file starts", false, true), Triple("+A+C (v7)", true, true),
            )) {
                val book = RealChapters.load(folder, truth, words, length, clauses, headings)
                val full = book.alignFull()
                val aligned = book.starts(full)
                val s = book.score(aligned = aligned)
                val w = book.wordErrors(aligned, length, full)
                println("CLAUSES %-20s %-20s starts %4d/%d (%.1f%%) median gap %3d ms | words following %4d ms, shape %3d ms (n=%d)"
                    .format(name, label, s.within, s.total, s.percent, s.medianGapMs, median(w.following), median(w.shape), w.following.size))
            }
        }
    }
}
