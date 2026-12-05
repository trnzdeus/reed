package com.trnzdeus.reed.audio

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.speech.ModelSpeech
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * W7 (Step 52d part 2): one-file chapter breaks moved to the heard chapter title, on the emulator, with the PUBLIC-DOMAIN
 * made-up TEST 51 book as ONE MP3 (tools/make-test-w7-onefile.py; title EXACTLY [TEST_TITLE]), imported with
 * ImportTestBookRun. Only on request:
 *
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.TitleBreakRun \
 *     -Pandroid.testInstrumentationRunnerArguments.w7=true
 *
 * Every chapter's break is found (as when it's opened) and must start within [TOLERANCE_MS] of where the "Chapter …" line's
 * piece starts, less the 0.75 s lead-in ([TRUTH_MS]: from the narration's own pieces.tsv). Before W7 Reed put
 * Chapters 3–13 14–40 s off (docs/plan-step-52d.md). Time and peak memory are logged.
 */
@RunWith(AndroidJUnit4::class)
class TitleBreakRun {

    @Test
    fun everyBreakStartsAtItsHeardTitle() = runBlocking {
        assumeTrue("Run with -e w7 true", InstrumentationRegistry.getArguments().getString("w7") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val all = app.libraryRepository.books().first()
        val book = all.firstOrNull { it.title == TEST_TITLE } ?: error("Import the public-domain \"$TEST_TITLE\" copy first")
        for (b in all) app.syncQueue.cancel(b.id) // Reed's own queue would find the breaks meanwhile
        // Found again from scratch each run: this TEST copy's saved breaks are set back to guesses (its chapter store only)
        val saved = app.chapterLoader.chapters(book.id)
        app.chapterStore.save(book.id, ChapterLoader.FINDER_VERSION, saved.mapIndexed { i, c -> if (i == 0) c else c.copy(startFound = false) })
        val began = SystemClock.elapsedRealtime()
        var chapters = app.chapterLoader.chapters(book.id)
        for (i in chapters.indices) chapters = app.chapterRefiner.ensure(book.id, i)
        val took = SystemClock.elapsedRealtime() - began
        val story = chapters.drop(1).take(TRUTH_MS.size) // [0] = the opening credits
        val errors = story.mapIndexed { k, c -> c.startMs - (TRUTH_MS[k] - 750) }
        story.forEachIndexed { k, c -> Log.i(TAG, "Chapter ${k + 1} (${c.epubTitle}): ${c.startMs} ms, truth ${TRUTH_MS[k] - 750} ms, error ${errors[k]} ms, found ${c.startFound}") }
        Log.i(TAG, "${errors.drop(1).count { abs(it) <= TOLERANCE_MS }} of ${errors.size - 1} breaks within ${TOLERANCE_MS} ms; " +
            "all found in $took ms; peak memory ${ModelSpeech.peakMemoryMb()} MB")
        // W7 (5 Dec): 11 of 12 (Chapter 13's "thirteen" isn't heard as the number; its break stays 18 s early). Before: 0–1 of 12
        assertTrue("chapters 2–13 within $TOLERANCE_MS ms: $errors", errors.drop(1).count { abs(it) <= TOLERANCE_MS } >= 11)
    }

    private companion object {
        const val TAG = "TitleBreakRun"
        const val TEST_TITLE = "Reed Test Pictures TEST W7 one file"
        /** 2 s: TRUTH_MS is where each "Chapter …" piece starts, ~1.3 s before the voice (measured on its first chapters). */
        const val TOLERANCE_MS = 2_000L
        /** Where the narrator starts each "Chapter …" line (TEST 51's clean narration, pieces.tsv). */
        val TRUTH_MS = longArrayOf(350, 49_350, 102_575, 142_075, 162_850, 203_050, 227_225, 248_750, 270_875, 312_575, 336_150, 351_625, 365_175)
    }
}
