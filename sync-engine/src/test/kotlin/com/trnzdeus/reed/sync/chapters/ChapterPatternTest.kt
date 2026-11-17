package com.trnzdeus.reed.sync.chapters

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Step 41i: the pattern of chapter lengths finds a one-file book's chapters without knowing where the reading starts,
 * with made-up books: a silence map of chapter breaks (3–5 s) among ordinary long pauses (1.2–1.9 s), a narrator whose
 * pace varies ±12% from chapter to chapter, and front matter read or skipped.
 */
class ChapterPatternTest {

    private class Book(val sections: List<ChapterPattern.Section>, val quiet: List<LongRange>, val totalMs: Long, val starts: List<Long?>)

    /**
     * Sections in order (words, optional); [readOptional] = whether the optional ones are read in this recording.
     * Returns the silence map and each section's true start (null = not read).
     */
    private fun record(
        sections: List<Pair<Int, Boolean>>, readOptional: Boolean, msPerWord: Double, introMs: Long, creditsMs: Long, seed: Int,
        missingBreaks: Set<Int> = emptySet(),
    ): Book {
        val rnd = Random(seed)
        val quiet = ArrayList<LongRange>()
        val starts = ArrayList<Long?>()
        var t = introMs
        var first = true
        sections.forEachIndexed { k, (words, optional) ->
            if (optional && !readOptional) { starts += null; return@forEachIndexed }
            if (!first) {
                val pause = 3_000L + rnd.nextLong(2_000)
                if (k !in missingBreaks) quiet += t until t + pause
                t += pause
            }
            first = false
            starts += t
            val length = (words * msPerWord * (0.88 + 0.24 * rnd.nextDouble())).toLong()
            // Ordinary long pauses inside the chapter: about one a minute
            var p = t + 20_000
            while (p < t + length - 20_000) {
                quiet += p until p + 1_200 + rnd.nextLong(700)
                p += 30_000 + rnd.nextLong(60_000)
            }
            t += length
        }
        quiet += t until t + 3_000
        return Book(sections.map { (w, o) -> ChapterPattern.Section(w, o) }, quiet.sortedBy { it.first }, t + creditsMs, starts)
    }

    private val novel = listOf(3_000 to true) + List(20) { (2_000 + (it * 733) % 2_500) to false } + listOf(400 to true)

    private fun check(book: Book, label: String) {
        val fit = assertNotNull(ChapterPattern.match(book.sections, book.quiet, book.totalMs), label)
        if (System.getenv("REED_DEBUG_PATTERN") != null) {
            val n = book.sections.size
            println("$label: total ${book.totalMs}; last starts fit ${(n - 3..n).map { fit.starts[it] }} truth ${book.starts.takeLast(3)}; quiet tail ${book.quiet.takeLast(4)}")
        }
        book.starts.forEachIndexed { k, truth ->
            assertEquals(truth != null, fit.read[k], "$label: section $k read?")
            if (truth != null && fit.onPause[k]) assertTrue(abs(fit.starts[k] - truth) <= SingleFileChapters.LEAD_IN_MS + 10,
                "$label: section $k found at ${fit.starts[k]} ms, truly ${truth} ms")
        }
        println("$label: ${"%.0f".format(fit.msPerWord)} ms per word, ${fit.tookMs} ms")
    }

    @Test
    fun aPrefaceThatIsReadIsFoundAndEveryChapterAfterIt() =
        check(record(novel, readOptional = true, msPerWord = 380.0, introMs = 20_000, creditsMs = 40_000, seed = 1), "preface read")

    @Test
    fun aPrefaceThatIsSkippedTakesNoTimeAndTheChaptersAreStillFound() =
        check(record(novel, readOptional = false, msPerWord = 380.0, introMs = 20_000, creditsMs = 40_000, seed = 1), "preface skipped")

    @Test
    fun aLongSpokenIntroBeforeTheTextIsAllowed() =
        check(record(novel, readOptional = false, msPerWord = 380.0, introMs = 5 * 60_000, creditsMs = 40_000, seed = 2), "5 min intro")

    @Test
    fun theNarratorsPaceComesFromTheAudio() {
        check(record(novel, readOptional = false, msPerWord = 260.0, introMs = 15_000, creditsMs = 20_000, seed = 3), "fast narrator")
        check(record(novel, readOptional = true, msPerWord = 560.0, introMs = 15_000, creditsMs = 20_000, seed = 4), "slow narrator")
    }

    @Test
    fun chapterBreaksMissingFromTheSilenceMapAreBridged() {
        val book = record(novel, readOptional = false, msPerWord = 380.0, introMs = 20_000, creditsMs = 40_000, seed = 5, missingBreaks = setOf(5, 6, 12))
        check(book, "three breaks not in the map")
        val fit = ChapterPattern.match(book.sections, book.quiet, book.totalMs)!!
        assertTrue(listOf(5, 6, 12).all { !fit.onPause[it] }, "the unseen ones are only rough guesses")
    }
}
