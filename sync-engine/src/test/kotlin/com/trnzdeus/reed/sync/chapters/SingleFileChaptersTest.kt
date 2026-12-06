package com.trnzdeus.reed.sync.chapters

import kotlin.math.abs
import kotlin.coroutines.startCoroutine
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The chapter finder for one file without markers, on a made-up book (runs everywhere, CI included): an intro, chapters
 * read at a pace that changes from chapter to chapter, ~4 s between chapters, a shorter "scene break" inside some
 * chapters, closing credits. Every chapter must be found, listening to only parts of the file, in the app's lazy order.
 */
class SingleFileChaptersTest {

    private class Book(val loudness: FloatArray, val words: List<Int>, val trueStartsMs: List<Long>)

    private fun book(seed: Int): Book {
        val r = Random(seed)
        val frames = ArrayList<Float>()
        fun quiet(ms: Int) = repeat(ms / 10) { frames += (-62 + 2 * r.nextDouble()).toFloat() }
        fun loud(ms: Int) = repeat(ms / 10) { frames += (-22 + 3 * r.nextDouble()).toFloat() }
        val words = List(14) { 400 + r.nextInt(3_000) }
        val starts = ArrayList<Long>()
        quiet(500); loud(1_500); quiet(2_500); loud(9_000) // opening credits
        for ((c, w) in words.withIndex()) {
            quiet(4_200 - 750) // the chapter break; the chapter starts 0.75 s before the voice
            starts += frames.size * 10L
            quiet(750)
            val msPerWord = 380 * (0.85 + 0.3 * r.nextDouble()) // this chapter's pace
            var said = 0
            var sentence = 0
            while (said < w) {
                val n = 8 + r.nextInt(18)
                loud((n * msPerWord).toInt())
                said += n
                sentence++
                quiet(if (c % 3 == 1 && sentence == 40) 2_600 else 250 + r.nextInt(700)) // sometimes a scene break
            }
        }
        quiet(4_200 - 750)
        starts += frames.size * 10L // the closing credits
        quiet(750); loud(20_000); quiet(1_000)
        return Book(frames.toFloatArray(), words, starts)
    }

    @Test
    fun everyChapterIsFoundInTheLazyOrderListeningToOnlyPartOfTheFile() {
        for (seed in 1..3) {
            val b = book(seed)
            val total = b.loudness.size * 10L
            val search = SingleFileChapters.Search(b.words, total)
            var listened = 0L
            val order = (listOf(7, 8) + (0..b.words.size + 1)).distinct()
            for (chapter in order) for (i in search.boundariesFor(chapter)) {
                if (i in search.found) continue
                listened += runSuspend { search.find(i) { w -> b.loudness.copyOfRange((w.first / 10).toInt(), (w.last / 10).toInt().coerceAtMost(b.loudness.size)) } }.listenedMs
            }
            val found = search.all()
            assertEquals(b.trueStartsMs.size, found.size)
            found.indices.forEach { i -> assertTrue(abs(found[i] - b.trueStartsMs[i]) <= 300, "seed $seed, boundary $i: ${found[i]} vs ${b.trueStartsMs[i]}") }
            assertTrue(listened < total * 3 / 4, "listened to $listened of $total ms")
        }
    }

    /**
     * W8c: the next boundary was already placed 5 s before this one's real break (moved to a heard title, TEST 51 as one
     * MP3). The real break is now past a found neighbour: taking it would make a chapter that ends before it starts.
     */
    @Test
    fun aBreakIsNeverPickedPastANeighbourAlreadyFound() {
        val b = book(1)
        val total = b.loudness.size * 10L
        val search = SingleFileChapters.Search(b.words, total)
        search.record(3, b.trueStartsMs[3])
        val early = b.trueStartsMs[4] - 5_000
        search.record(5, early)
        val f = runSuspend { search.find(4) { w -> b.loudness.copyOfRange((w.first / 10).toInt(), (w.last / 10).toInt().coerceAtMost(b.loudness.size)) } }
        assertTrue(f.ms > b.trueStartsMs[3] && f.ms < early, "boundary 4 at ${f.ms}, must lie between ${b.trueStartsMs[3]} and $early")
        val all = search.all()
        (1 until all.size).forEach { i -> assertTrue(all[i] >= all[i - 1], "boundary $i at ${all[i]} before boundary ${i - 1} at ${all[i - 1]}") }
        // the rule itself
        assertTrue(search.inOrder(4, early - 1))
        assertTrue(!search.inOrder(4, early) && !search.inOrder(4, b.trueStartsMs[3]) && !search.inOrder(4, b.trueStartsMs[4]))
        assertTrue(search.inOrder(6, early + 1) && !search.inOrder(6, early - 1)) // nothing found after 5: no upper limit
    }

    @Test
    fun guessesShareTheWordsAndFollowWhatIsFound() {
        val words = listOf(100, 300, 600)
        val g = SingleFileChapters.estimate(words, totalMs = 1_060_000)
        assertEquals(SingleFileChapters.INTRO_GUESS_MS, g[0])
        assertEquals(1_060_000 - SingleFileChapters.CREDITS_GUESS_MS, g[3])
        assertEquals(20_000 + 1_000_000 / 10, g[1]) // a tenth of the words
        // Boundary 2 found later than its share: boundary 1 is placed by the words between the start and it
        val h = SingleFileChapters.estimate(words, 1_060_000, known = mapOf(2 to 620_000L))
        assertEquals(620_000L, h[2])
        assertEquals(20_000 + 600_000 / 4, h[1])
    }

    @Test
    fun theNarratedSectionsLeaveOutTheExtrasAndTheBackMatter() {
        val sections = listOf(
            TextSection("Title Page", 7), TextSection("Dedication", 24, listed = false), TextSection("Contents", 4),
            TextSection("DAWNSHARD", 31), TextSection("Prologue", 1_376), TextSection("1", 2_683), TextSection("Epilogue", 2_351),
            TextSection("About the Author", 106), TextSection("Also by Brandon Sanderson", 80), TextSection("Worlds of the Cosmere", 114),
            TextSection("Copyright Notice", 106),
        )
        assertEquals(listOf(1, 4, 5, 6, 7), SingleFileChapters.narrated(sections, "Dawnshard MP3 Test"))
    }

    @Test
    fun aSceneBreakIsNotTakenForAChapterBreakOnceTheBookSBreaksAreKnown() {
        fun quiet(n: Int) = List(n) { -62f }
        fun loud(n: Int) = List(n) { -22f }
        // Ordinary 0.4 s pauses, a 3.0 s scene break round 79 s, the 4.6 s chapter break at 143.8 s
        val frames = (loud(500) + (0 until 30).flatMap { loud(200) + quiet(40) } + quiet(260) +
            (0 until 25).flatMap { loud(200) + quiet(40) } + quiet(420) + loud(2_000)).toFloatArray()
        // Listening narrowly round a guess at the scene break: the breaks found so far were ~4.2 s, so 3.0 s isn't one
        assertEquals(null, SingleFileChapters.pickBreak(frames.copyOfRange(6_500, 9_500), 65_000, 79_600, 20_000, minClearMs = 3_360))
        // With the whole stretch, the chapter break wins
        assertEquals(4_600, SingleFileChapters.pickBreak(frames, 0, guessMs = 100_000, sigmaMs = 60_000, minClearMs = 3_360)!!.pauseMs)
    }
}

/** Runs a suspending block that never really waits (the tests' "listen" answers at once), without a coroutines library. */
internal fun <T> runSuspend(block: suspend () -> T): T {
    var result: Result<T>? = null
    block.startCoroutine(kotlin.coroutines.Continuation(kotlin.coroutines.EmptyCoroutineContext) { result = it })
    return result!!.getOrThrow()
}

/**
 * Step 39c: an intro read straight into the first chapter (LibriVox: "Chapter 1 of … This is a LibriVox recording …"),
 * so there's no clear break at the start; the nearest merely long pause is a sentence pause minutes into the story.
 * It must not be taken: the first chapter starts at the file's start (the aligner skips the spoken intro).
 */
class SingleFileEdgeTest {
    @Test
    fun noClearBreakAtTheStartMeansNoSeparateCredits() {
        val frames = ArrayList<Float>()
        fun quiet(ms: Int) = repeat(ms / 10) { frames += -62f }
        fun loud(ms: Int) = repeat(ms / 10) { frames += -22f }
        quiet(1_500); loud(18_000) // the intro, spoken right into the text
        repeat(40) { loud(4_000); quiet(400) } // chapter 1 …
        quiet(1_000) // … with a 1.4 s sentence pause at ~3 min (merely long)
        repeat(40) { loud(4_000); quiet(400) }
        val chapter2 = frames.size * 10L
        quiet(5_000); loud(4_000)
        repeat(80) { loud(4_000); quiet(400) }
        loud(2_000)
        val search = SingleFileChapters.Search(listOf(1_000, 1_000), frames.size * 10L)
        val all = frames.toFloatArray()
        val found = runSuspend { search.find(0) { w -> all.copyOfRange((w.first / 10).toInt(), (w.last / 10).toInt().coerceAtMost(all.size)) } }
        assertEquals(0L, found.ms, "the start of chapter 1 (no sentence pause taken), chapter 2 at $chapter2")
    }
}
