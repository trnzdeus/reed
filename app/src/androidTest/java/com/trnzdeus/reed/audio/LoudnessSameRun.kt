package com.trnzdeus.reed.audio

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

/**
 * Step 45 (docs/results-landmarks.md): proves the loudness reader's time limit changes nothing. Measures a few real
 * chapters (reads only, saves nothing) and writes a checksum of every loudness frame; run it once with the reader before
 * the change and once after, and compare the two files. Only on request:
 *
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.LoudnessSameRun \
 *     -Pandroid.testInstrumentationRunnerArguments.loudnessSame=true \
 *     "-Pandroid.testInstrumentationRunnerArguments.book=Dawnshard: From the Stormlight Archive" \
 *     -Pandroid.testInstrumentationRunnerArguments.chapters=1,2,3
 */
@RunWith(AndroidJUnit4::class)
class LoudnessSameRun {

    @Test
    fun checksums() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -e loudnessSame true", args.getString("loudnessSame") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val wanted = args.getString("book")
        val book = app.libraryRepository.books().first().let { all -> wanted?.let { t -> all.first { it.title == t } } ?: all.first() }
        val listening = app.libraryRepository.bookForListening(book.id)!!
        val durations = listening.audioFiles.map { AudioFiles.durationOf(it)!! }
        val chapters = app.chapterLoader.chapters(book.id)
        val only = args.getString("chapters")!!.split(',').map { it.trim().toInt() }
        val out = StringBuilder()
        for (index in only) {
            val chapter = chapters[index]
            val frames = LoudnessMeter().measure(listening.audioFiles, durations, chapter.startMs, chapter.endMs).frames
            val bytes = java.nio.ByteBuffer.allocate(frames.size * 4).also { b -> frames.forEach { b.putFloat(it) } }.array()
            val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val line = "$index\t${frames.size}\t$sha"
            Log.i(TAG, line)
            out.append(line).append('\n')
        }
        File(app.getExternalFilesDir(null), "loudness-same.txt").writeText(out.toString())
    }

    private companion object {
        const val TAG = "LoudnessSameRun"
    }
}
