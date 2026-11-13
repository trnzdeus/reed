package com.trnzdeus.reed.audio.analysis

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.AudioFiles
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * Step 39: an MP3 decoded from the middle with its frame index gives the same loudness as the old way (reading the
 * whole file from its start), with one constant small offset (the Xing frame, see below) and no drift deep into the file. Runs only while the test book "Dawnshard MP3 Test" is imported
 * (skips otherwise); also logs how fast each way is (tag ChapterFinder).
 */
@RunWith(AndroidJUnit4::class)
class Mp3WindowTest {

    @Test
    fun jumpingInWithTheIndexGivesTheSameLoudnessAtTheSameTimes() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val book = app.libraryRepository.books().first().firstOrNull { it.title == "Dawnshard MP3 Test" }
        assumeTrue("only with the test book imported", book != null)
        val file = app.libraryRepository.bookForListening(book!!.id)!!.audioFiles.single()
        val length = AudioFiles.durationOf(file)!!
        val shifts = mutableListOf<Int>()
        for (fromMs in listOf(61_230L, 1_800_000L)) {
            val toMs = fromMs + 30_000
            val t0 = System.nanoTime()
            val indexed = LoudnessMeter().measure(listOf(file), listOf(length), fromMs, toMs).frames
            val t1 = System.nanoTime()
            val whole = LoudnessMeter().measure(listOf(file), listOf(length), fromMs, toMs, useMp3Index = false).frames
            val t2 = System.nanoTime()
            android.util.Log.i("ChapterFinder", "Window at ${fromMs / 1000} s: with the index ${(t1 - t0) / 1_000_000} ms, from the start ${(t2 - t1) / 1_000_000} ms")
            // How the two line up: the shift (frames) that fits best, and the loudness difference there
            fun medianDiffAt(s: Int) = indexed.indices.filter { it + s in whole.indices }.map { abs(indexed[it] - whole[it + s]) }.sorted().let { it[it.size / 2] }
            val best = (-100..100).minBy { medianDiffAt(it) }
            val levels = indexed.indices.filter { it + best in whole.indices && indexed[it] > -60 }.map { indexed[it] - whole[it + best] }.sorted()
            android.util.Log.i("ChapterFinder", "Window at ${fromMs / 1000} s: best shift $best frames, median difference there ${medianDiffAt(best)} dB, " +
                "level offset ${levels.getOrNull(levels.size / 2)} dB; at shift 0: ${medianDiffAt(0)} dB")
            // The same sound, frame by frame, once lined up (tiny decoder differences allowed)
            assertTrue("median difference ${medianDiffAt(best)} dB", medianDiffAt(best) < 1f)
            shifts += best
        }
        // The same small, constant difference at 1 min and at 30 min: no drift (counting frames is exact all the way in).
        // It's Android's own MP3 reader counting the silent Xing information frame at the start (and the decoder's lag),
        // which Media3 (the player) and the frame index don't: a few frames, ≤ 50 ms
        assertTrue("shifts $shifts", shifts.distinct().size == 1 && abs(shifts[0]) <= 5)
    }
}
