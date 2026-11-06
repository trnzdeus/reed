package com.trnzdeus.reed.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.audio.sync.SyncStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * "Ear check" helper (not a normal test: skipped unless run with `-e earcheck true`).
 *
 * For the synced chapters of the first book in the library, cuts a short clip around each chosen sentence's saved
 * start time (2 s before, 4 s after), as 16 kHz mono WAV, the format the Whisper speech recogniser on the Mac reads.
 * Also writes `sentences.tsv` (clip name, chapter, sentence ID, start, text) so the Mac can check that the words heard
 * 2 s into each clip are that sentence's first words.
 *
 * Output: the app's external files folder, `earcheck/` (pulled with adb, then deleted). Nothing is committed.
 */
@RunWith(AndroidJUnit4::class)
class EarCheckClips {

    @Test
    fun cutClips() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -e earcheck true", args.getString("earcheck") == "true")
        val perChapter = args.getString("perChapter")?.toInt() ?: 80

        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val book = app.libraryRepository.books().first().first()
        val listenable = app.libraryRepository.bookForListening(book.id)!!
        val chapters = app.chapterLoader.chapters(book.id)
        val durations = listenable.audioFiles.map { AudioFiles.durationOf(it)!! }

        val out = File(app.getExternalFilesDir(null), "earcheck").apply { deleteRecursively(); mkdirs() }
        val table = StringBuilder("clip\taudio_chapter\tsentence\tstart_ms\ttext\n")

        for ((index, chapter) in chapters.withIndex()) {
            val synced = app.syncStore.syncedChapter(book.id, index) ?: continue // only chapters played so far
            if (chapter.epubChapter == null) continue
            if (!ChapterText.isUpToDate(synced, chapter)) {
                // Synced by an older engine: redo it first, so the check is of today's engine
                app.chapterSyncer.ensureSynced(book.id, index)
                withTimeout(15 * 60_000L) {
                    app.chapterSyncer.state.first {
                        it?.audioChapter == index && (it.status is SyncStatus.Synced || it.status is SyncStatus.Failed)
                    }
                }
            }
            val text = app.chapterSyncer.chapterSentences(book.id, chapter.epubChapter!!)!!
            val starts = app.syncStore.sentenceStarts(book.id, text.pages).associate { it.id to it.startMs }
            val sentences = text.sentences.filter { it.id in starts }
            // Evenly spread across the chapter (all of them if it's short)
            val step = maxOf(1.0, sentences.size.toDouble() / perChapter)
            val chosen = generateSequence(0.0) { it + step }.map { it.toInt() }.takeWhile { it < sentences.size }
                .map { sentences[it] }.toList()
            for (sentence in chosen) {
                val start = starts.getValue(sentence.id)
                val name = "c${index}_${sentence.id.chapter}_${sentence.id.sentence}.wav"
                cutClip(listenable.audioFiles, durations, start - BEFORE_MS, start + AFTER_MS, File(out, name))
                table.append("$name\t$index\t${sentence.id}\t$start\t${sentence.text.replace('\t', ' ').replace('\n', ' ')}\n")
            }
        }
        File(out, "sentences.tsv").writeText(table.toString())
    }

    /** Writes [fromMs]…[toMs] (whole-book audio time) as 16 kHz mono 16-bit WAV. */
    private fun cutClip(files: List<File>, durations: List<Long>, fromMs: Long, toMs: Long, target: File) {
        var fileStart = 0L
        val fileIndex = durations.indices.first { i -> (fileStart + durations[i] > fromMs).also { if (!it) fileStart += durations[i] } }
        val fromUs = (fromMs - fileStart).coerceAtLeast(0) * 1000
        val toUs = (toMs - fileStart) * 1000

        val mono = FloatArray(((toUs - fromUs) * OUT_RATE / 1_000_000).toInt())
        val extractor = MediaExtractor().apply { setDataSource(files[fileIndex].path) }
        val track = (0 until extractor.trackCount).first {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
        }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        extractor.seekTo((fromUs - 500_000).coerceAtLeast(0), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var isFloat = false
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        try {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (size < 0 || extractor.sampleTime > toUs + 100_000) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    codec.outputFormat.let {
                        rate = it.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = it.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        isFloat = it.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            it.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                } else if (o >= 0) {
                    val buffer = codec.getOutputBuffer(o)!!.apply {
                        position(info.offset); limit(info.offset + info.size); order(ByteOrder.nativeOrder())
                    }
                    val samples = if (isFloat) FloatArray(info.size / 4).also { buffer.asFloatBuffer().get(it) }
                    else ShortArray(info.size / 2).also { buffer.asShortBuffer().get(it) }.let { s -> FloatArray(s.size) { s[it] / 32768f } }
                    // Each input sample → its place in the output (by time), mixed to mono
                    val frames = samples.size / channels
                    for (f in 0 until frames) {
                        val us = info.presentationTimeUs + f * 1_000_000L / rate
                        val at = ((us - fromUs) * OUT_RATE / 1_000_000).toInt()
                        if (at < 0 || at >= mono.size) continue
                        var sum = 0f
                        for (c in 0 until channels) sum += samples[f * channels + c]
                        mono[at] = sum / channels
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            codec.stop(); codec.release(); extractor.release()
        }
        writeWav(target, mono)
    }

    private fun writeWav(target: File, mono: FloatArray) {
        val data = ByteBuffer.allocate(mono.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        mono.forEach { data.putShort((it.coerceIn(-1f, 1f) * 32767).toInt().toShort()) }
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + mono.size * 2); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(OUT_RATE); putInt(OUT_RATE * 2)
            putShort(2); putShort(16)
            put("data".toByteArray()); putInt(mono.size * 2)
        }
        RandomAccessFile(target, "rw").use { it.setLength(0); it.write(header.array()); it.write(data.array()) }
    }

    private companion object {
        const val OUT_RATE = 16_000
        const val BEFORE_MS = 2_000L
        const val AFTER_MS = 4_000L
    }
}
