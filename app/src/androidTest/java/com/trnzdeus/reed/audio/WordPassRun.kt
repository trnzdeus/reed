package com.trnzdeus.reed.audio

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.sync.SyncStatus
import com.trnzdeus.reed.speech.ModelSpeech
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Step 46 (docs/results-words.md): runs the word pass on chosen audio chapters of one book, in Reed's own process,
 * without changing any setting. With `burst=<seconds into the chapter>` it runs a catch-up burst there instead (the 3 min a
 * burst covers); with `prepare=true` it first syncs the chapters and runs their landmark pass (a new test copy); with
 * `ahead=true` it runs as the background queue does (low-priority threads, 2 decoders); Step 47: `priority=normal` with it
 * runs the same 2 decoders on normal-priority threads (is the background priority why it's slow off screen?). Only on
 * request:
 *
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.WordPassRun \
 *     -Pandroid.testInstrumentationRunnerArguments.words=true \
 *     "-Pandroid.testInstrumentationRunnerArguments.book=Dawnshard: From the Stormlight Archive" \
 *     -Pandroid.testInstrumentationRunnerArguments.chapters=1,2,3
 *
 * Each chapter's timings and peak memory are logged by ChapterSyncer ("Words for audio chapter …"); a summary goes to
 * logcat (tag WordPassRun) and to the app's files folder (word-run.txt).
 */
@RunWith(AndroidJUnit4::class)
class WordPassRun {

    @Test
    fun chapters() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -e words true", args.getString("words") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val wanted = args.getString("book")
        val book = app.libraryRepository.books().first().let { all -> wanted?.let { t -> all.first { it.title == t } } ?: all.first() }
        // Reed's own queue would prepare in this same process meanwhile and skew the timings: stop it for this session
        // (in memory only; nothing saved changes, and the app prepares as usual after the run)
        for (b in app.libraryRepository.books().first()) app.syncQueue.cancel(b.id)
        val chapters = app.chapterLoader.chapters(book.id)
        val only = args.getString("chapters")?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.toSet()
        val burstAtS = args.getString("burst")?.toLongOrNull()
        val out = StringBuilder("audio_chapter\tstatus\tms\taudio_ms\tpeak_mb\n")
        var audio = 0L
        var total = 0L
        val prepare = args.getString("prepare") == "true"
        for ((index, chapter) in chapters.withIndex()) {
            if (chapter.epubChapter == null || (only != null && index !in only)) continue
            if (prepare) {
                // a freshly imported test copy: its normal sync and landmark pass first (not timed here)
                app.chapterSyncer.syncOne(book.id, index) {}
                app.chapterSyncer.landmarkPass(book.id, index)
            }
            if (app.syncStore.syncedChapter(book.id, index) == null) continue
            val from = burstAtS?.let { chapter.startMs + it * 1000 }
            val to = from?.let { minOf(it + 180_000, chapter.endMs) }
            val t0 = System.currentTimeMillis()
            // `ahead=true`: as the background queue runs it (low-priority threads, 2 decoders)
            val status = if (args.getString("ahead") == "true") {
                val pool = if (args.getString("priority") == "normal") normalPriority else com.trnzdeus.reed.audio.sync.AppSyncSource.background
                app.chapterSyncer.wordPass(book.id, index, from, to, dispatcher = pool,
                    decodeDispatcher = pool, maxDecoders = com.trnzdeus.reed.audio.sync.AppSyncSource.AHEAD_DECODERS)
            } else app.chapterSyncer.wordPass(book.id, index, from, to)
            val ms = System.currentTimeMillis() - t0
            val heard = if (from != null) to!! - from else chapter.endMs - chapter.startMs
            audio += heard
            total += ms
            val line = "$index\t${status.javaClass.simpleName}${(status as? SyncStatus.Failed)?.reason?.let { " ($it)" } ?: ""}\t$ms\t$heard\t${ModelSpeech.peakMemoryMb()}"
            Log.i(TAG, line)
            out.append(line).append('\n')
        }
        val summary = "${book.title}${burstAtS?.let { " (burst at $it s)" } ?: ""}: ${audio / 1000} s of audio in ${total / 1000} s (%.1f× real time), peak memory %d MB"
            .format(audio.toDouble() / total.coerceAtLeast(1), ModelSpeech.peakMemoryMb())
        Log.i(TAG, summary)
        out.append(summary).append('\n')
        File(app.getExternalFilesDir(null), "word-run.txt").writeText(out.toString())
    }

    private companion object {
        /** Step 47: the background pool's size, on normal-priority threads. */
        val normalPriority = java.util.concurrent.Executors.newFixedThreadPool(com.trnzdeus.reed.audio.sync.AppSyncSource.AHEAD_DECODERS + 1) { r ->
            Thread {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT)
                r.run()
            }
        }.asCoroutineDispatcher()
        const val TAG = "WordPassRun"
    }
}
