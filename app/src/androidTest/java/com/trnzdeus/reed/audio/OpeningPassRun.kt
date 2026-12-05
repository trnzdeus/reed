package com.trnzdeus.reed.audio

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.sync.OpeningDoubts
import com.trnzdeus.reed.data.importing.BookImporter
import com.trnzdeus.reed.speech.ModelSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * R3 (docs/plan-razorblade.md): the chapter-opening listening check on the emulator, with a PUBLIC-DOMAIN test copy built
 * like Razorblade Tears (never Razorblade, never Dawnshard): Jekyll and Hyde's ten LibriVox files as ONE M4B whose first
 * track is a 22 s announcement, markers named "Chapter 1" … "Chapter 11" (track numbers). Title EXACTLY [TEST_TITLE];
 * made on the Mac in local/r3/test-r3/ and imported with ImportTestBookRun. Only on request:
 *
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.OpeningPassRun \
 *     -Pandroid.testInstrumentationRunnerArguments.r3=true
 *
 * 1. The chapters as found (the matcher ignores the track-number titles): every story chapter paired, in order.
 * 2. Razorblade's bug made on purpose: the saved pairing shifted one chapter late (through the chapter store, this TEST
 *    copy only), the saved verdicts deleted.
 * 3. The listening check hears every opening (time, peak memory logged) and pairs the chapters back as in 1; its verdicts
 *    are saved; no story chapter is doubted. A second run hears nothing (the verdicts are kept).
 */
@RunWith(AndroidJUnit4::class)
class OpeningPassRun {

    @Test
    fun theCheckRepairsAPairingOneChapterLate() = runBlocking {
        assumeTrue("Run with -e r3 true", InstrumentationRegistry.getArguments().getString("r3") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val all = app.libraryRepository.books().first()
        val book = all.firstOrNull { it.title == TEST_TITLE } ?: error("Import the public-domain \"TEST R3\" copy first")
        for (b in all) app.syncQueue.cancel(b.id) // Reed's own queue would run the check meanwhile (in memory only)
        val pass = app.openingPass ?: error("The listening check is off")
        val log = StringBuilder()

        // 1. as found
        val found = app.chapterLoader.chapters(book.id)
        log.append("1. found: ${found.size} audio chapters; " + found.mapIndexed { i, c -> "${i + 1}→${c.epubTitle ?: "-"}" }.joinToString(" ") + "\n")
        assertEquals(11, found.size)
        val story = found.drop(1).map { it.text }
        assertTrue("tracks 2…11 each read text", story.all { it != null })
        assertEquals("ten different story chapters", 10, story.toSet().size)
        assertTrue("in reading order", story.zipWithNext().all { (a, b) -> a!!.start < b!!.start })

        // 2. one chapter late, as Razorblade was (track n paired with the text of track n + 1; the last with none)
        val late = found.mapIndexed { i, c ->
            val next = found.getOrNull(i + 1)
            c.copy(epubChapter = next?.epubChapter, epubTitle = next?.epubTitle, epubEnd = next?.epubEnd, startSentence = next?.startSentence ?: 0, endSentence = next?.endSentence)
        }
        app.chapterStore.save(book.id, ChapterLoader.FINDER_VERSION, late)
        app.chapterLoader.changed()
        val folder = app.filesDir.resolve(BookImporter.BOOKS_FOLDER).resolve(book.id)
        folder.resolve("opening-check.tsv").delete()
        assertNotEquals(found.map { it.text }, app.chapterLoader.chapters(book.id).map { it.text })
        assertTrue(pass.needed(book.id))
        log.append("2. saved one chapter late; verdicts deleted\n")

        // 3. the check, with this process's PSS sampled every 0.5 s (Android's own measure; Step 45's method)
        val samples = ArrayList<Pair<Long, Int>>()
        val sampler = launch(Dispatchers.IO) {
            while (isActive) { pssMb()?.let { samples += SystemClock.elapsedRealtime() to it }; delay(500) }
        }
        val t0 = SystemClock.elapsedRealtime()
        val status = pass.run(book.id)
        val took = SystemClock.elapsedRealtime() - t0
        sampler.cancelAndJoin()
        val after = app.chapterLoader.chapters(book.id)
        log.append("3. listening check: $status in $took ms; PSS before ${samples.firstOrNull()?.second} MB, most ${samples.maxOfOrNull { it.second }} MB, " +
            "longest above 300 MB ${longestAbove(samples, 300)} ms, above 250 MB ${longestAbove(samples, 250)} ms; VmHWM ${ModelSpeech.peakMemoryMb()} MB\n")
        log.append("   after: " + after.mapIndexed { i, c -> "${i + 1}→${c.epubTitle ?: "-"}" }.joinToString(" ") + "\n")
        log.append("   verdicts: " + folder.resolve("opening-check.tsv").readLines().drop(1).joinToString(" | ") { it.split("\t").take(4).joinToString(",") } + "\n")
        assertEquals("paired back as found", found.map { it.text }, after.map { it.text })
        assertTrue(folder.resolve("opening-check.tsv").exists())
        for (c in after.drop(1)) assertNull("story chapter ${c.epubTitle} not doubted", OpeningDoubts.reason(book.id, c))
        assertTrue("nothing left to hear", !pass.needed(book.id))
        val t1 = SystemClock.elapsedRealtime()
        pass.run(book.id)
        log.append("   a second run (nothing to hear): ${SystemClock.elapsedRealtime() - t1} ms\n")
        Log.i(TAG, "\n$log")
        Unit // (a test method returns nothing)
    }

    /** Afterwards: removes the test copy through Reed's own Remove, only a book whose title is EXACTLY [TEST_TITLE]. `-e r3remove true`. */
    @Test
    fun removeTheTestCopy() = runBlocking {
        assumeTrue("Run with -e r3remove true", InstrumentationRegistry.getArguments().getString("r3remove") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val copies = app.libraryRepository.books().first().filter { it.title == TEST_TITLE }
        for (b in copies) {
            Log.i(TAG, "Removing \"${b.title}\" (${b.id})")
            app.audioPlayer.unload(b.id)
            app.bookRemoval.request(b.id, b.title)
            app.bookRemoval.commitNow()
        }
        val until = System.currentTimeMillis() + 30_000
        while (app.libraryRepository.books().first().any { it.title == TEST_TITLE }) {
            check(System.currentTimeMillis() < until) { "Timed out removing the test copy" }
            delay(100)
        }
        Log.i(TAG, "Removed ${copies.size} test cop${if (copies.size == 1) "y" else "ies"}")
        Unit
    }

    /** This process's PSS (MB) from the kernel, without making the app tidy its memory first. */
    private fun pssMb(): Int? = java.io.File("/proc/self/smaps_rollup").readLines()
        .firstOrNull { it.startsWith("Pss:") }?.filter(Char::isDigit)?.toIntOrNull()?.div(1024)

    /** The longest stretch (ms) the samples stayed above [mb]. */
    private fun longestAbove(samples: List<Pair<Long, Int>>, mb: Int): Long {
        var longest = 0L
        var since: Long? = null
        for ((t, v) in samples) {
            if (v > mb) { if (since == null) since = t; longest = maxOf(longest, t - since) } else since = null
        }
        return longest
    }

    private companion object {
        const val TAG = "OpeningPassRun"
        const val TEST_TITLE = "The Strange Case of Dr Jekyll and Mr Hyde TEST R3"
    }
}
