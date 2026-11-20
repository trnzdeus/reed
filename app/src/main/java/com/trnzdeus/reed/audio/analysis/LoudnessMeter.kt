package com.trnzdeus.reed.audio.analysis

import com.trnzdeus.reed.sync.chapters.Mp3Index
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Debug
import android.os.SystemClock
import com.trnzdeus.reed.sync.align.FRAME_MS
import com.trnzdeus.reed.sync.align.LoudnessFrames
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * One chapter's loudness, one number (dB) per 10 ms, starting at [startMs] (whole-book audio time).
 * Plus how the measuring went, for the developer screen.
 */
class LoudnessResult(
    val frames: FloatArray,
    val startMs: Long,
    val decodeMs: Long,
    val audioMs: Long,
    val peakJavaHeapBytes: Long,
    val peakNativeHeapBytes: Long,
    /** The same, just before measuring started (so peak − start = what measuring needed). */
    val startJavaHeapBytes: Long,
    val startNativeHeapBytes: Long,
)

/**
 * Measures how loud a chapter is, every 10 ms, by decoding its audio a little at a time (CLAUDE.md "Step 2"):
 * the file's compressed sound is unpacked into plain sound samples by Android's decoder (MediaCodec), a small piece
 * at a time; each piece is measured and thrown away at once. Only the loudness numbers are kept (about 1 MB for
 * 45 minutes), never the sound itself (that would be ~450 MB for 45 minutes).
 */
class LoudnessMeter {

    /**
     * @param files the book's audio files in order, with their lengths ([fileDurationsMs])
     * @param startMs / [endMs] the chapter, in whole-book audio time (the same time the progress bar shows)
     * @param dispatcher / [decodeDispatcher] the threads that measure and decode (a low-priority pool for chapters
     *   prepared ahead; decoders mostly wait on Android's decoder, hence IO by default)
     * @param onProgress how far it got, 0…1 (called often, from a background thread)
     */
    suspend fun measure(
        files: List<File>,
        fileDurationsMs: List<Long>,
        startMs: Long,
        endMs: Long,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        decodeDispatcher: CoroutineDispatcher = Dispatchers.IO,
        maxDecoders: Int = MAX_PARTS,
        /** false: read MP3s from the file's start as before Step 39 (only to check the two give the same result). */
        useMp3Index: Boolean = true,
        onProgress: (Float) -> Unit = {},
    ): LoudnessResult = withContext(dispatcher) {
        val began = SystemClock.elapsedRealtime()
        val frames = FloatArray(((endMs - startMs + FRAME_MS - 1) / FRAME_MS).toInt().coerceAtLeast(0)) { LoudnessFrames.SILENCE_DB }
        val runtime = Runtime.getRuntime()
        val startJava = runtime.totalMemory() - runtime.freeMemory()
        val startNative = Debug.getNativeHeapAllocatedSize()
        var peakJava = startJava
        var peakNative = startNative
        coroutineScope {
            // Memory, sampled while it works
            val sampler = launch {
                while (isActive) {
                    peakJava = maxOf(peakJava, runtime.totalMemory() - runtime.freeMemory())
                    peakNative = maxOf(peakNative, Debug.getNativeHeapAllocatedSize())
                    delay(50)
                }
            }
            // A chapter may cover parts of several files (one file per chapter, or a book split in parts)
            var fileStart = 0L
            var done = 0L // ms of the chapter finished (in earlier files)
            files.forEachIndexed { i, file ->
                val fileEnd = fileStart + fileDurationsMs[i]
                val from = maxOf(startMs, fileStart)
                val to = minOf(endMs, fileEnd)
                if (from < to) {
                    // Several decoders at once, each on its own part (Android's decoder is slow mainly because it's handed
                    // one 23 ms piece at a time; parts in parallel hide that). Frames are placed by time, so parts fit exactly.
                    // (an MP3 can be started anywhere only with its frame index, Step 39)
                    val mp3 = if (useMp3Index && isMp3(file)) Mp3Indexes.of(file) else null
                    // (an indexed MP3 starts exactly anywhere, so even short stretches split into parts: 20 s each at least)
                    val parts = splitIntoParts(from, to, canSeek = !isMp3(file) || mp3 != null, maxParts = maxDecoders,
                        minPartMs = if (mp3 != null) MIN_MP3_PART_MS else MIN_PART_MS)
                    val reached = LongArray(parts.size)
                    parts.mapIndexed { p, (partFrom, partTo) ->
                        async(decodeDispatcher) {
                            val piece = LoudnessFrames((partFrom - fileStart) * 1000, (partTo - fileStart) * 1000)
                            decode(file, piece, mp3) { reachedUs ->
                                reached[p] = reachedUs / 1000 - (partFrom - fileStart)
                                onProgress(((done + reached.sum()).toFloat() / (endMs - startMs)).coerceIn(0f, 1f))
                            }
                            piece.result().copyInto(frames, destinationOffset = ((partFrom - startMs) / FRAME_MS).toInt().coerceAtMost(frames.size))
                        }
                    }.awaitAll()
                    done += to - from
                }
                fileStart = fileEnd
            }
            sampler.cancel()
        }
        onProgress(1f)
        LoudnessResult(frames, startMs, SystemClock.elapsedRealtime() - began, endMs - startMs, peakJava, peakNative, startJava, startNative)
    }

    /** [from]…[to] (ms) cut into up to [MAX_PARTS] parts of at least a minute, on whole 10 ms frames. */
    private fun splitIntoParts(from: Long, to: Long, canSeek: Boolean, maxParts: Int, minPartMs: Long = MIN_PART_MS): List<Pair<Long, Long>> {
        val count = if (!canSeek) 1 else ((to - from) / minPartMs).toInt().coerceIn(1, maxParts.coerceAtLeast(1))
        val step = ((to - from) / count / FRAME_MS) * FRAME_MS
        return List(count) { i -> (from + i * step) to (if (i == count - 1) to else from + (i + 1) * step) }
    }

    private fun isMp3(file: File): Boolean = Mp3Indexes.isMp3(file)

    /**
     * Decodes [file] from [frames]' start to its end, feeding every piece of sound into [frames]. For an MP3 with its
     * frame [index], the frames are read straight from the file, starting just before [frames]' start (Step 39).
     */
    private suspend fun decode(file: File, frames: LoudnessFrames, index: Mp3Index? = null, onProgress: (reachedUs: Long) -> Unit) {
        val startUs = frames.startUs
        val endUs = frames.endUs
        val extractor = MediaExtractor()
        try {
            // An indexed MP3 read from the middle needs no extractor (setting one up reads into the file): its format is
            // in the index
            val direct = index != null && startUs > 0
            val format = if (direct) {
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_MPEG, index!!.sampleRate, index.channels)
            } else {
                extractor.setDataSource(file.path)
                val track = (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: throw IllegalArgumentException("No audio in ${file.name}")
                extractor.selectTrack(track)
                extractor.getTrackFormat(track)
            }
            val mime = format.getString(MediaFormat.KEY_MIME)!!

            // The same time base as the player: times come from the file's own sample tables (M4B/M4A), which the player
            // uses too. An MP3's seek is only an estimate (variable bit rate), so MP3s are read from the start and the
            // chapter is found by counted time: slower, but exact.
            // Start a little early: right after a jump the decoder needs a moment to settle (its first output is off);
            // that extra bit is before [frames]' start, so it's dropped.
            if (!direct && mime != MediaFormat.MIMETYPE_AUDIO_MPEG && startUs > 0) {
                extractor.seekTo((startUs - WARM_UP_US).coerceAtLeast(0), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            // An MP3 with its frame index: read its frames ourselves from just before the start, timed by counting
            // (the same times Android's MP3 reader gives), instead of reading the whole file up to there
            val frameReader = if (direct) Mp3FrameReader(file, index!!, (startUs - WARM_UP_US).coerceAtLeast(0)) else null

            val codec = MediaCodec.createDecoderByType(mime)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var isFloat = false
                var shorts = ShortArray(0)
                var floats = FloatArray(0)
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var lastProgress = 0L
                val watch = StallWatch()

                while (true) {
                    coroutineContext.ensureActive() // cancelled? stop here (the finally blocks tidy up)
                    watch.check() // nothing out of the decoder for 10 s? it's stuck: stop (the finally blocks release it)
                    // 1. Give the decoder compressed pieces while it has room (until past the chapter's end)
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
                    // 2. Take out all decoded sound that's ready, measure it, and hand each buffer straight back
                    //    (the sound is gone). Only wait, briefly, when nothing moved at all.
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
                                position(info.offset)
                                limit(info.offset + info.size)
                                order(ByteOrder.nativeOrder())
                            }
                            if (isFloat) {
                                val view = buffer.asFloatBuffer()
                                val count = view.remaining()
                                if (floats.size < count) floats = FloatArray(count)
                                view.get(floats, 0, count)
                                frames.addFloat(floats, count, channels, sampleRate, info.presentationTimeUs)
                            } else {
                                val view = buffer.asShortBuffer()
                                val count = view.remaining()
                                if (shorts.size < count) shorts = ShortArray(count)
                                view.get(shorts, 0, count)
                                frames.add16Bit(shorts, count, channels, sampleRate, info.presentationTimeUs)
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.presentationTimeUs - lastProgress > 1_000_000) {
                            lastProgress = info.presentationTimeUs
                            onProgress(info.presentationTimeUs.coerceIn(startUs, endUs))
                        }
                        finished = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    }
                    if (finished) break
                }
            } finally {
                try { codec.stop() } catch (_: IllegalStateException) { }
                codec.release()
                frameReader?.close()
            }
        } finally {
            extractor.release()
        }
    }

    companion object {
        /** The most decoders at once on one chapter (each on its own part). */
        const val MAX_PARTS = 4
        private const val TIMEOUT_US = 10_000L
        private const val WARM_UP_US = 200_000L
        private const val MIN_PART_MS = 60_000L
        private const val MIN_MP3_PART_MS = 20_000L
        /** Read a little past the end, so the last frames get all their sound. */
        private const val PAST_END_US = 100_000L
    }
}

/**
 * Reads an MP3's frames one by one from the frame just before [fromUs] (found with the frame [index]), each with its
 * counted time ([timeUs]). It starts a few frames earlier still: an MP3 frame may lean on the bytes of the frames before
 * it (the "bit reservoir"), so the decoder needs those to settle; that sound is before the window and is dropped.
 */
internal class Mp3FrameReader(file: java.io.File, private val index: Mp3Index, fromUs: Long) : java.io.Closeable {
    private val raf = java.io.RandomAccessFile(file, "r")
    private val header = ByteArray(4)
    private var frame: Int
    private var offset: Long
    private var length = 0
    val timeUs: Long get() = index.timeUsOf(frame)

    init {
        val wanted = (index.frameAt(fromUs / 1000) - RESERVOIR_FRAMES).coerceAtLeast(0)
        val (k, at) = index.seekPoint(wanted)
        frame = k
        offset = at
        while (frame < wanted && readHeader()) {
            offset += length
            frame++
        }
        readHeader()
    }

    private fun readHeader(): Boolean {
        if (offset + 4 > raf.length()) return false.also { length = -1 }
        raf.seek(offset)
        raf.readFully(header)
        length = Mp3Index.frameLength(header[0].toInt() and 0xFF, header[1].toInt() and 0xFF, header[2].toInt() and 0xFF, header[3].toInt() and 0xFF)
        return length > 0
    }

    /** The current frame into [buffer]; −1 at the end. */
    fun read(buffer: java.nio.ByteBuffer): Int {
        if (length <= 0 || frame >= index.frameCount) return -1
        val bytes = ByteArray(length)
        raf.seek(offset)
        val got = raf.read(bytes)
        if (got <= 0) return -1
        buffer.clear()
        buffer.put(bytes, 0, got)
        return got
    }

    fun advance() {
        offset += length
        frame++
        readHeader()
    }

    override fun close() = raf.close()

    private companion object {
        const val RESERVOIR_FRAMES = 10
    }
}
