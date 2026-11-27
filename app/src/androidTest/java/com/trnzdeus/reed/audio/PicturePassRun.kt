package com.trnzdeus.reed.audio

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.speech.ModelSpeech
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Step 52 (docs/plan-step-52-ocr.md): runs the picture pass on chosen audio chapters of one book, in Reed's own process,
 * without changing any setting. With `prepare=true` it first syncs the chapters and runs their landmark and word passes
 * (a freshly imported test copy). Only on request:
 *
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.PicturePassRun \
 *     -Pandroid.testInstrumentationRunnerArguments.pictures=true \
 *     "-Pandroid.testInstrumentationRunnerArguments.book=Reed Test Pictures TEST 51" \
 *     -Pandroid.testInstrumentationRunnerArguments.prepare=true
 *
 * Each chapter's result is logged by PicturePass ("Pictures for audio chapter …", "OcrTimings …"); the lines found and
 * the timings of the lines placed go to the app's files folder (picture-run.tsv), with each chapter's peak memory.
 */
@RunWith(AndroidJUnit4::class)
class PicturePassRun {

    @Test
    fun chapters() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -e pictures true", args.getString("pictures") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val pass = app.picturePass ?: error("Pictures are off")
        val wanted = args.getString("book")
        val book = app.libraryRepository.books().first().let { all -> wanted?.let { t -> all.first { it.title == t } } ?: all.first() }
        // Reed's own queue would prepare in this same process meanwhile: stop it for this session (in memory only)
        for (b in app.libraryRepository.books().first()) app.syncQueue.cancel(b.id)
        val chapters = app.chapterLoader.chapters(book.id)
        val only = args.getString("chapters")?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.toSet()
        val prepare = args.getString("prepare") == "true"
        val out = StringBuilder("kind\taudio_chapter\tfile\tpicture\tline\ttext\ttried\tstart_ms\twords\tpeak_mb\tms\n")
        for ((index, chapter) in chapters.withIndex()) {
            if (chapter.epubChapter == null || (only != null && index !in only)) continue
            if (prepare) {
                app.chapterSyncer.syncOne(book.id, index) {}
                app.chapterSyncer.landmarkPass(book.id, index)
                app.chapterSyncer.wordPass(book.id, index)
            }
            val t0 = android.os.SystemClock.elapsedRealtime()
            val status = pass.run(book.id, index)
            val ms = android.os.SystemClock.elapsedRealtime() - t0
            val peak = ModelSpeech.peakMemoryMb()
            Log.i(TAG, "audio chapter $index: $status in $ms ms, peak $peak MB")
            out.append("chapter\t$index\t\t\t\t$status\t\t\t\t$peak\t$ms\n")
            for (t in app.pictureDao.timings(book.id, index)) {
                out.append("placed\t$index\t${t.fileIndex}\t${t.pictureIndex}\t${t.lineIndex}\t\t\t${t.startMs}\t${t.words}\t\t\n")
            }
        }
        for (l in app.pictureDao.allLines(book.id)) {
            out.append("line\t\t${l.fileIndex}\t${l.pictureIndex}\t${l.lineIndex}\t${l.text.replace('\t', ' ')}\t${l.tried}\t\t\t\t\n")
        }
        File(app.filesDir, "picture-run.tsv").writeText(out.toString())
        Log.i(TAG, "Summary in files/picture-run.tsv:\n$out")
        Unit
    }

    private companion object {
        const val TAG = "PicturePassRun"
    }
}
