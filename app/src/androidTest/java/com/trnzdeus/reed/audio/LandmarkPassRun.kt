package com.trnzdeus.reed.audio

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.sync.SyncStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Step 45 (docs/results-landmarks.md): runs the landmark pass on every synced chapter of one book, in Reed's own
 * process, without changing any setting (Dawnshard is in "I'll pick" mode, so the queue wouldn't). Only on request:
 *
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.LandmarkPassRun \
 *     -Pandroid.testInstrumentationRunnerArguments.landmarks=true \
 *     "-Pandroid.testInstrumentationRunnerArguments.book=Dawnshard: From the Stormlight Archive"
 *
 * Each chapter's timings and peak memory are logged by ChapterSyncer ("Landmarks for audio chapter …"); a summary goes
 * to logcat (tag LandmarkPassRun) and to the app's files folder (landmark-run.txt).
 */
@RunWith(AndroidJUnit4::class)
class LandmarkPassRun {

    @Test
    fun everySyncedChapter() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -e landmarks true", args.getString("landmarks") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val wanted = args.getString("book")
        val book = app.libraryRepository.books().first().let { all -> wanted?.let { t -> all.first { it.title == t } } ?: all.first() }
        val chapters = app.chapterLoader.chapters(book.id)
        // `-e chapters 12,5` = only those audio chapters (for timing and memory one at a time)
        val only = args.getString("chapters")?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.toSet()
        val out = StringBuilder("audio_chapter\tstatus\tms\taudio_ms\tpeak_mb\n")
        val began = System.currentTimeMillis()
        var audio = 0L
        for ((index, chapter) in chapters.withIndex()) {
            if (chapter.epubChapter == null || app.syncStore.syncedChapter(book.id, index) == null) continue
            if (only != null && index !in only) continue
            val t0 = System.currentTimeMillis()
            val status = app.chapterSyncer.landmarkPass(book.id, index)
            val ms = System.currentTimeMillis() - t0
            audio += chapter.endMs - chapter.startMs
            val peak = com.trnzdeus.reed.speech.SherpaSpeech.peakMemoryMb()
            val line = "$index\t${status.javaClass.simpleName}${(status as? SyncStatus.Failed)?.reason?.let { " ($it)" } ?: ""}\t$ms\t${chapter.endMs - chapter.startMs}\t$peak"
            Log.i(TAG, line)
            out.append(line).append('\n')
        }
        val total = System.currentTimeMillis() - began
        val summary = "${book.title}: ${audio / 60_000} min of audio in ${total / 1000} s (%.1f× real time), peak memory %d MB"
            .format(audio.toDouble() / total.coerceAtLeast(1), com.trnzdeus.reed.speech.SherpaSpeech.peakMemoryMb())
        Log.i(TAG, summary)
        out.append(summary).append('\n')
        File(app.getExternalFilesDir(null), "landmark-run.txt").writeText(out.toString())
    }

    private companion object {
        const val TAG = "LandmarkPassRun"
    }
}
