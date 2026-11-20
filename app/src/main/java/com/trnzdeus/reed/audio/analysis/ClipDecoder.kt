package com.trnzdeus.reed.audio.analysis

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.trnzdeus.reed.sync.landmarks.Resampler
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteOrder

/**
 * Decodes one short stretch of a book's audio (Step 45: a 15 s piece for the speech model) into 16 kHz mono samples.
 *
 * The same way into the file as [LoudnessMeter] (the player's time base): an M4B/M4A seeks by its sample tables, an MP3
 * with its frame index is read from the frame just before the stretch (counted time). Unlike the loudness meter it keeps
 * the sound, but only this stretch (15 s at 16 kHz = 960 KB), then turns it to 16 kHz mono. [LoudnessMeter] is untouched.
 *
 * One decoder serves one landmark pass: each file is opened once and only seeked for each stretch (opening a long M4B
 * reads its whole sample table: ~2.5 s for a 7-hour book on the emulator, measured in Step 45). Close it afterwards.
 */
class ClipDecoder : java.io.Closeable {
    private val opened = HashMap<String, Pair<MediaExtractor, MediaFormat>>()

    override fun close() {
        opened.values.forEach { it.first.release() }
        opened.clear()
    }

    private fun extractorFor(file: File): Pair<MediaExtractor, MediaFormat> = opened.getOrPut(file.path) {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.path)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: run { extractor.release(); throw IllegalArgumentException("No audio in ${file.name}") }
        extractor.selectTrack(track)
        extractor to extractor.getTrackFormat(track)
    }

    /** [fromMs, toMs) of whole-book audio time → 16 kHz mono samples (−1..1); a stretch across a file join is joined up. */
    suspend fun decode(files: List<File>, fileDurationsMs: List<Long>, fromMs: Long, toMs: Long): FloatArray {
        val parts = ArrayList<FloatArray>()
        var fileStart = 0L
        files.forEachIndexed { i, file ->
            val fileEnd = fileStart + fileDurationsMs[i]
            val a = maxOf(fromMs, fileStart)
            val b = minOf(toMs, fileEnd)
            if (a < b) parts += decodeFile(file, (a - fileStart) * 1000, (b - fileStart) * 1000)
            fileStart = fileEnd
        }
        val out = FloatArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) { p.copyInto(out, at); at += p.size }
        return out
    }

    private suspend fun decodeFile(file: File, startUs: Long, endUs: Long): FloatArray {
        val index = if (Mp3Indexes.isMp3(file)) Mp3Indexes.of(file) else null
        run {
            val direct = index != null && startUs > 0
            val opened = if (direct) null else extractorFor(file)
            val extractor = opened?.first ?: MediaExtractor()
            val format = if (direct) {
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_MPEG, index!!.sampleRate, index.channels)
            } else opened!!.second
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            if (!direct) {
                // M4B/M4A: by the sample tables; an MP3 without its index: from the start (exact by counted time)
                val to = if (mime != MediaFormat.MIMETYPE_AUDIO_MPEG) (startUs - WARM_UP_US).coerceAtLeast(0) else 0L
                extractor.seekTo(to, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            val frameReader = if (direct) Mp3FrameReader(file, index!!, (startUs - WARM_UP_US).coerceAtLeast(0)) else null
            val codec = MediaCodec.createDecoderByType(mime)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var mono = FloatArray(((endUs - startUs) * sampleRate / 1_000_000 + 1024).toInt())
            var count = 0
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                var isFloat = false
                var shorts = ShortArray(0)
                var floats = FloatArray(0)
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                val watch = StallWatch()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    watch.check()
                    var moved = false
                    while (!inputDone) {
                        val inIndex = codec.dequeueInputBuffer(0)
                        if (inIndex < 0) break
                        moved = true
                        val buffer = codec.getInputBuffer(inIndex)!!
                        val size = frameReader?.read(buffer) ?: extractor.readSampleData(buffer, 0)
                        val time = frameReader?.timeUs ?: extractor.sampleTime
                        if (size < 0 || time > endUs + PAST_END_US) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, time, 0)
                            if (frameReader != null) frameReader.advance() else extractor.advance()
                        }
                    }
                    var finished = false
                    while (!finished) {
                        val outIndex = codec.dequeueOutputBuffer(info, if (moved) 0 else TIMEOUT_US)
                        if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) break
                        moved = true
                        watch.progressed()
                        if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val out = codec.outputFormat
                            sampleRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            isFloat = out.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                out.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                            continue
                        }
                        if (outIndex < 0) continue
                        if (info.size > 0 && info.presentationTimeUs <= endUs) {
                            val buffer = codec.getOutputBuffer(outIndex)!!.apply {
                                position(info.offset); limit(info.offset + info.size); order(ByteOrder.nativeOrder())
                            }
                            val n: Int
                            if (isFloat) {
                                val view = buffer.asFloatBuffer(); n = view.remaining()
                                if (floats.size < n) floats = FloatArray(n)
                                view.get(floats, 0, n)
                            } else {
                                val view = buffer.asShortBuffer(); n = view.remaining()
                                if (shorts.size < n) shorts = ShortArray(n)
                                view.get(shorts, 0, n)
                            }
                            // keep only the samples inside [startUs, endUs), averaged to mono
                            val frames = n / channels
                            for (f in 0 until frames) {
                                val t = info.presentationTimeUs + f * 1_000_000L / sampleRate
                                if (t < startUs || t >= endUs) continue
                                var s = 0f
                                for (c in 0 until channels) s += if (isFloat) floats[f * channels + c] else shorts[f * channels + c] / 32768f
                                if (count == mono.size) mono = mono.copyOf(mono.size * 2)
                                mono[count++] = s / channels
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        finished = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    }
                    if (finished) break
                }
            } finally {
                try { codec.stop() } catch (_: IllegalStateException) { }
                codec.release()
                frameReader?.close()
            }
            if (direct) extractor.release()
            return Resampler.resample(mono.copyOf(count), sampleRate, Resampler.RATE)
        }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val WARM_UP_US = 200_000L
        const val PAST_END_US = 100_000L
    }
}
