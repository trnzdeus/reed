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
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import com.trnzdeus.reed.sync.align.Syllables
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import com.trnzdeus.reed.epub.SentenceId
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
        // 0.5 = the sentences halfway between the usual ones (a fresh sample, for checking settings tuned on the usual ones)
        val offset = args.getString("offset")?.toDouble() ?: 0.0
        // false = check the saved times as they are, even if an older engine made them
        val resync = args.getString("resync") != "false"
        // Step 38: only these sentences ("10:220-10:240,12:5-12:30", spine page:sentence ranges), e.g. corrected stretches
        val only = args.getString("sentences")?.split(',')?.filter { it.isNotBlank() }?.map { range ->
            val ends = range.split('-') // "10:220-10:240", or just "10:220"
            fun id(t: String) = t.split(':').let { SentenceId(it[0].toInt(), it[1].toInt()) }
            id(ends.first()) to id(ends.last())
        }

        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        // Step 39: `-e book "Dawnshard MP3 Test"` picks a book by title (else the first in the library)
        val wantedTitle = args.getString("book")
        val book = app.libraryRepository.books().first().let { all -> wantedTitle?.let { t -> all.first { it.title == t } } ?: all.first() }
        val listenable = app.libraryRepository.bookForListening(book.id)!!
        val chapters = app.chapterLoader.chapters(book.id)
        val durations = listenable.audioFiles.map { AudioFiles.durationOf(it)!! }

        val out = File(app.getExternalFilesDir(null), "earcheck").apply { deleteRecursively(); mkdirs() }
        val table = StringBuilder("clip\taudio_chapter\tsentence\tstart_ms\ttext\tprevious\n")
        val allText = mutableListOf<String>()

        for ((index, chapter) in chapters.withIndex()) {
            val synced = app.syncStore.syncedChapter(book.id, index) ?: continue // only chapters played so far
            if (chapter.epubChapter == null) continue
            if (resync && !ChapterText.isUpToDate(synced, chapter)) {
                // Synced by an older engine: redo it first, so the check is of today's engine
                app.chapterSyncer.ensureSynced(book.id, index)
                withTimeout(15 * 60_000L) {
                    app.chapterSyncer.state.first {
                        it?.audioChapter == index && (it.status is SyncStatus.Synced || it.status is SyncStatus.Unsure || it.status is SyncStatus.Failed)
                    }
                }
            }
            val text = app.chapterSyncer.chapterSentences(book.id, chapter)!!
            val starts = app.syncStore.sentenceStarts(book.id, text.range).associate { it.id to it.startMs }
            val sentences = text.sentences.filter { it.id in starts }
            allText += text.sentences.map { it.text }
            val previous = text.sentences.zipWithNext().associate { (a, b) -> b.id to a.text }
            // Evenly spread across the chapter (all of them if it's short)
            val step = maxOf(1.0, sentences.size.toDouble() / perChapter)
            val chosen = if (only != null) {
                fun key(s: SentenceId) = s.chapter * 100_000L + s.sentence
                sentences.filter { s -> only.any { (a, b) -> key(s.id) in key(a)..key(b) } }
            } else generateSequence(step * offset) { it + step }.map { it.toInt() }.takeWhile { it < sentences.size }
                .map { sentences[it] }.toList()
            for (sentence in chosen) {
                val start = starts.getValue(sentence.id)
                val name = "c${index}_${sentence.id.chapter}_${sentence.id.sentence}.wav"
                cutClip(listenable.audioFiles, durations, start - BEFORE_MS, start + AFTER_MS, File(out, name))
                table.append("$name\t$index\t${sentence.id}\t$start\t${clean(sentence.text)}\t${clean(previous[sentence.id].orEmpty())}\n")
            }
        }
        File(out, "sentences.tsv").writeText(table.toString())
        File(out, "names.txt").writeText(names(allText).joinToString(", "))
    }

    /**
     * The word card's Narrator chip, checked by ear (`-e wordclips "from-to,from-to"`, whole-book ms): cuts exactly the
     * stretches the chip played (see the service's "Word clip … played" log), so Whisper can say which word is in each.
     */
    @Test
    fun cutWordClips() = runBlocking {
        val ranges = InstrumentationRegistry.getArguments().getString("wordclips")
        assumeTrue("Run with -e wordclips from-to,…", !ranges.isNullOrBlank())
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val wantedTitle = InstrumentationRegistry.getArguments().getString("book") // Step 39c: any book by title
        val book = app.libraryRepository.books().first().let { all -> wantedTitle?.let { t -> all.first { it.title == t } } ?: all.first() }
        val listenable = app.libraryRepository.bookForListening(book.id)!!
        val durations = listenable.audioFiles.map { AudioFiles.durationOf(it)!! }
        val out = File(app.getExternalFilesDir(null), "earcheck").apply { deleteRecursively(); mkdirs() }
        ranges!!.split(',').forEach { range ->
            val (from, to) = range.split('-').map { it.trim().toLong() }
            cutClip(listenable.audioFiles, durations, from, to, File(out, "word_${from}_$to.wav"))
        }
    }

    /**
     * For tuning the aligner on the Mac (`-e aligndata true`): no sound. For each synced chapter: its loudness per 10 ms
     * (`c<N>.f32`) and, per sentence, what the aligner is given (`c<N>.tsv`: ID, syllable units, paragraph end, and since
     * Step 40 the spoken text, so the Mac can try other length estimates) plus the chapter's start and start window
     * (`chapters.tsv`). Pulled into git-ignored testdata/ only.
     */
    @Test
    fun exportAlignerInput() = runBlocking {
        assumeTrue("Run with -e aligndata true", InstrumentationRegistry.getArguments().getString("aligndata") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val wantedTitle = InstrumentationRegistry.getArguments().getString("book") // Step 39c: any book by title
        val book = app.libraryRepository.books().first().let { all -> wantedTitle?.let { t -> all.first { it.title == t } } ?: all.first() }
        val listenable = app.libraryRepository.bookForListening(book.id)!!
        val chapters = app.chapterLoader.chapters(book.id)
        val durations = listenable.audioFiles.map { AudioFiles.durationOf(it)!! }
        val out = File(app.getExternalFilesDir(null), "aligndata").apply { deleteRecursively(); mkdirs() }
        val index = StringBuilder("audio_chapter\tstart_ms\tend_ms\twindow_ms\n")
        for ((i, chapter) in chapters.withIndex()) {
            app.syncStore.syncedChapter(book.id, i) ?: continue
            if (chapter.text == null) continue
            val text = app.chapterSyncer.chapterSentences(book.id, chapter)!!
            val loudness = LoudnessMeter().measure(listenable.audioFiles, durations, chapter.startMs, chapter.endMs)
            val bytes = ByteBuffer.allocate(loudness.frames.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            loudness.frames.forEach { bytes.putFloat(it) }
            File(out, "c$i.f32").writeBytes(bytes.array())
            val rows = StringBuilder("sentence\tunits\tends_paragraph\ttext\tis_heading\n")
            for (s in ChapterText.forAligner(text.sentences)) {
                rows.append("${s.id}\t${Syllables.units(s.text)}\t${s.endsParagraph}\t${clean(s.text)}\t${s.isHeading}\n")
            }
            File(out, "c$i.tsv").writeText(rows.toString())
            index.append("$i\t${chapter.startMs}\t${chapter.endMs}\t${ChapterText.firstStartWindowMs(chapters, i, durations.runningFold(0L) { a, d -> a + d }.dropLast(1))}\n")
        }
        File(out, "chapters.tsv").writeText(index.toString())
    }

    private fun clean(text: String) = text.replace('\t', ' ').replace('\n', ' ')

    /**
     * The book's names, for Whisper's prompt: words written with a capital in the middle of a sentence at least 5 times,
     * and (almost) never in lower case. Sentence-first words are left out (every word is capitalised there).
     */
    private fun names(sentences: List<String>): List<String> {
        val capital = HashMap<String, Int>()
        val lower = HashMap<String, Int>()
        for (s in sentences) {
            val words = Regex("[\\p{L}][\\p{L}'’-]*").findAll(s).map { it.value.removeSuffix("'s").removeSuffix("’s").trimEnd('\'', '’') }.toList()
            for (w in words.drop(1)) {
                if (w[0].isUpperCase()) capital.merge(w, 1, Int::plus) else lower.merge(w, 1, Int::plus)
            }
        }
        return capital.filter { (w, n) -> n >= 5 && w != "I" && (lower[w.lowercase()] ?: 0) * 5 < n }
            .entries.sortedByDescending { it.value }.map { it.key }.take(60)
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
        // An MP3's seek is only an estimate (VBR): read its frames from the frame index instead, exactly as Reed does
        val mp3 = com.trnzdeus.reed.audio.analysis.Mp3Indexes.of(files[fileIndex])
        val reader = mp3?.let { com.trnzdeus.reed.audio.analysis.Mp3FrameReader(files[fileIndex], it, (fromUs - 500_000).coerceAtLeast(0)) }
        if (reader == null) extractor.seekTo((fromUs - 500_000).coerceAtLeast(0), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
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
                        val size = reader?.read(codec.getInputBuffer(i)!!) ?: extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        val time = reader?.timeUs ?: extractor.sampleTime
                        if (size < 0 || time > toUs + 100_000) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, size, time, 0)
                            if (reader != null) reader.advance() else extractor.advance()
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
            codec.stop(); codec.release(); extractor.release(); reader?.close()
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
