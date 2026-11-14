package com.trnzdeus.reed.sync.chapters

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Where every second of an MP3 is in the file (Step 39), so a few minutes in the middle of a long, variable-bitrate MP3
 * can be decoded without reading everything before them.
 *
 * An MP3 is a row of frames, each a header (with its bitrate, so its length) and 1,152 samples (576 for MPEG 2/2.5).
 * Counting frames gives exact times; jumping by bitrate guesses (what a seek does in a VBR file) does not. One pass over
 * the file reads only the headers and hops from frame to frame; every [STEP]th frame's byte position is kept (about one
 * per second). A Xing/Info frame at the start (VBR information, no sound) isn't counted, as Android's MP3 reader doesn't.
 *
 * Time of audio frame k = k × samplesPerFrame ÷ sampleRate: the same counted time Android's MP3 reader gives, so the
 * loudness and the player stay on one time base.
 *
 * The same pass also makes a silence map (Step 39b), without decoding: [quietRuns], the stretches where the frames say
 * "nothing much here". In a variable-bitrate file the encoder stores silence in its smallest frames, so a run of
 * smallest frames is a pause ([QuietBy.FRAME_SIZE]). In a constant-bitrate file every frame is the same size; there the
 * frame's side information is the only hint, a weaker one ([QuietBy.GAIN]): a frame with no sound data at all is
 * digital silence (Step 39c), otherwise a quantizer gain far below the file's usual one is a quiet frame. These are
 * only candidates: the app decodes a few seconds round one to confirm it.
 */
class Mp3Index(
    val sampleRate: Int,
    val samplesPerFrame: Int,
    /** 1 (mono) or 2 (stereo, joint stereo, dual channel). */
    val channels: Int,
    /** Audio frames in the file. */
    val frameCount: Int,
    /** Byte offset of audio frame k × [STEP], for k = 0, 1, 2 … */
    val offsets: LongArray,
    /** How [quietRuns] were found. */
    val quietBy: QuietBy = QuietBy.NONE,
    /** Quiet stretches ≥ [MIN_QUIET_MS], as (first frame, frame after the last) pairs one after the other. */
    val quietRuns: IntArray = IntArray(0),
) {
    /** What told the quiet frames apart. */
    enum class QuietBy { NONE, FRAME_SIZE, GAIN }

    /** The quiet stretches in ms (start until end), in time order. */
    fun quietRunsMs(): List<LongRange> = (0 until quietRuns.size / 2).map { k ->
        timeUsOf(quietRuns[2 * k]) / 1000 until timeUsOf(quietRuns[2 * k + 1]) / 1000
    }

    val durationMs: Long get() = frameCount.toLong() * samplesPerFrame * 1000 / sampleRate

    /** The audio frame playing at [ms]. */
    fun frameAt(ms: Long): Int = (ms * sampleRate / 1000 / samplesPerFrame).toInt().coerceIn(0, maxOf(0, frameCount - 1))

    /** Where audio frame [frame] starts in microseconds. */
    fun timeUsOf(frame: Int): Long = frame.toLong() * samplesPerFrame * 1_000_000 / sampleRate

    /** The nearest indexed frame at or before [frame], and its byte offset (reading on from there, frame by frame). */
    fun seekPoint(frame: Int): Pair<Int, Long> {
        val k = (frame / STEP).coerceIn(0, offsets.size - 1)
        return k * STEP to offsets[k]
    }

    fun write(out: OutputStream) = DataOutputStream(out).run {
        writeInt(MAGIC); writeInt(VERSION); writeInt(sampleRate); writeInt(samplesPerFrame); writeInt(channels); writeInt(frameCount)
        writeInt(offsets.size); offsets.forEach { writeLong(it) }
        writeInt(quietBy.ordinal); writeInt(quietRuns.size); quietRuns.forEach { writeInt(it) }
        flush()
    }

    companion object {
        /** Every this many frames is indexed (~1 s at 44.1 kHz). */
        const val STEP = 38
        private const val MAGIC = 0x52454d33 // "REM3"
        private const val VERSION = 4 // 2: + channels; 3: + the silence map; 4: MPEG 2 gains

        /** Quiet stretches shorter than this aren't kept (sentence pauses; chapter breaks are seconds long). */
        const val MIN_QUIET_MS = 1_200L
        /** CBR: a frame is quiet when its main channel's global gain is this many steps (1.5 dB each) below the file's median. */
        private const val GAIN_DROP = 33

        fun read(input: InputStream): Mp3Index? = runCatching {
            DataInputStream(input).run {
                if (readInt() != MAGIC || readInt() != VERSION) return null
                val rate = readInt(); val spf = readInt(); val ch = readInt(); val count = readInt()
                val offsets = LongArray(readInt()) { readLong() }
                val by = QuietBy.entries[readInt()]
                Mp3Index(rate, spf, ch, count, offsets, by, IntArray(readInt()) { readInt() })
            }
        }.getOrNull()

        /** The length in bytes of the MP3 frame whose header is [b0]…[b3], or −1 if that isn't a frame header. */
        fun frameLength(b0: Int, b1: Int, b2: Int, b3: Int): Int = Header.parse(b0, b1, b2, b3)?.length ?: -1

        /** Builds the index of [source] (an MP3 file), or null if it isn't a readable MPEG layer III file. */
        fun build(source: ByteSource): Mp3Index? {
            var pos = skipId3(source)
            val size = source.size
            val offsets = ArrayList<Long>()
            var rate = 0
            var spf = 0
            var channels = 2
            var count = 0
            var first = true
            val chunk = 1 shl 20
            var bufStart = -1L
            var buf = ByteArray(0)
            fun byteAt(at: Long): Int {
                if (at < bufStart || at + 48 > bufStart + buf.size) {
                    bufStart = at
                    buf = source.read(at, chunk)
                }
                val i = (at - bufStart).toInt()
                return if (i < buf.size) buf[i].toInt() and 0xFF else -1
            }
            var lost = 0
            // Per frame, for the silence map: its bitrate (its size) and its main channel's global gain
            var rates = ByteArray(1 shl 16)
            var gains = ByteArray(1 shl 16)
            while (pos + 4 <= size) {
                val h = Header.parse(byteAt(pos), byteAt(pos + 1), byteAt(pos + 2), byteAt(pos + 3))
                if (h == null || (rate != 0 && (h.sampleRate != rate || h.samplesPerFrame != spf))) {
                    // Not a frame here (a tag at the end, a damaged spot): step on and look for the next one
                    pos++
                    if (++lost > 64 * 1024) break
                    continue
                }
                lost = 0
                if (first) {
                    first = false
                    rate = h.sampleRate
                    spf = h.samplesPerFrame
                    channels = if (h.mono) 1 else 2
                    if (isXing(source, pos, h)) { // VBR information, no sound
                        pos += h.length
                        continue
                    }
                }
                if (count % STEP == 0) offsets += pos
                if (count >= rates.size) {
                    rates = rates.copyOf(rates.size * 2)
                    gains = gains.copyOf(gains.size * 2)
                }
                rates[count] = h.bitrateIndex.toByte()
                gains[count] = mainGain(pos, h, ::byteAt).toByte()
                count++
                pos += h.length
            }
            if (count == 0) return null
            val (by, runs) = silenceMap(rates, gains, count, rate, spf)
            return Mp3Index(rate, spf, channels, count, offsets.toLongArray(), by, runs)
        }

        /**
         * The main channel's global gain in layer III side information: how coarse the quantizer is, which follows how
         * loud the sound is. MPEG 1 has two granules (the larger counts); MPEG 2/2.5 (e.g. LibriVox's 22,050 Hz mono
         * files, Step 39c) has one, with a shorter start.
         */
        private fun mainGain(pos: Long, h: Header, byteAt: (Long) -> Int): Int {
            val start = pos + 4 + (if (h.crc) 2 else 0)
            fun bits(from: Int, n: Int): Int {
                var v = 0
                for (k in 0 until n) {
                    val b = from + k
                    v = (v shl 1) or ((byteAt(start + (b shr 3)) shr (7 - (b and 7))) and 1)
                }
                return v
            }
            val nch = if (h.mono) 1 else 2
            // A frame with no sound data at all (part2_3_length 0) is digital silence: counted as gain 0, as quiet as can
            // be (Step 39c). Its own gain means nothing there: LAME writes the maximum (210), which looked loud.
            if (!h.mpeg1) {
                // main_data_begin 8, private bits 1/2; then per channel: part2_3_length 12, big_values 9, global_gain 8, …
                return if (bits(8 + nch, 12) == 0) 0 else bits(8 + nch + 21, 8)
            }
            val first = 9 + (if (h.mono) 5 else 3) + 4 * nch // main_data_begin, private bits, scfsi
            // Each granule/channel block is 59 bits: part2_3_length 12, big_values 9, global_gain 8, …
            if (bits(first, 12) == 0 && bits(first + nch * 59, 12) == 0) return 0
            val g0 = bits(first + 21, 8)
            val g1 = bits(first + nch * 59 + 21, 8)
            return maxOf(g0, g1)
        }

        /** The quiet runs of the file, and how they were told apart. */
        internal fun silenceMap(rates: ByteArray, gains: ByteArray, count: Int, rate: Int, spf: Int): Pair<QuietBy, IntArray> {
            val minRun = (MIN_QUIET_MS * rate / 1000 / spf).toInt()
            val distinct = BooleanArray(16).also { seen -> for (i in 0 until count) seen[rates[i].toInt()] = true }.count { it }
            val quiet: (Int) -> Boolean
            val by: QuietBy
            if (distinct > 1) {
                // Variable bitrate: silence is stored in the smallest frames
                val smallest = (1..14).first { r -> (0 until count).any { rates[it].toInt() == r } }
                quiet = { rates[it].toInt() == smallest }
                by = QuietBy.FRAME_SIZE
            } else {
                val g = IntArray(count) { gains[it].toInt() and 0xFF }
                if (g.all { it == 0 }) return QuietBy.NONE to IntArray(0)
                val median = g.sortedArray()[count / 2]
                quiet = { g[it] <= median - GAIN_DROP }
                by = QuietBy.GAIN
            }
            val runs = ArrayList<Int>()
            var start = -1
            var gap = 0
            for (i in 0..count) {
                val q = i < count && quiet(i)
                if (q) {
                    if (start < 0) start = i
                    gap = 0
                } else if (start >= 0) {
                    // a frame or two of noise inside a pause (a breath, a click) doesn't end it
                    if (i < count && ++gap <= 2) continue
                    val end = i - gap + (if (i < count) 1 else 0)
                    if (end - start >= minRun) { runs += start; runs += end }
                    start = -1
                    gap = 0
                }
            }
            return by to runs.toIntArray()
        }

        private fun skipId3(source: ByteSource): Long {
            val head = source.read(0, 10)
            if (head.size < 10 || head[0] != 'I'.code.toByte() || head[1] != 'D'.code.toByte() || head[2] != '3'.code.toByte()) return 0
            val len = (head[6].toInt() and 0x7F shl 21) or (head[7].toInt() and 0x7F shl 14) or (head[8].toInt() and 0x7F shl 7) or (head[9].toInt() and 0x7F)
            val footer = if (head[5].toInt() and 0x10 != 0) 10 else 0
            return 10L + len + footer
        }

        private fun isXing(source: ByteSource, pos: Long, h: Header): Boolean {
            val sideInfo = if (h.mpeg1) (if (h.mono) 17 else 32) else (if (h.mono) 9 else 17)
            val tag = String(source.read(pos + 4 + sideInfo, 4), Charsets.ISO_8859_1)
            return tag == "Xing" || tag == "Info"
        }
    }

    /** One MPEG audio layer III frame header. */
    internal class Header(
        val mpeg1: Boolean,
        val sampleRate: Int,
        val samplesPerFrame: Int,
        val length: Int,
        val mono: Boolean,
        val bitrateIndex: Int = 0,
        /** A 16-bit check (CRC) follows the header. */
        val crc: Boolean = false,
    ) {
        companion object {
            private val BITRATES_V1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
            private val BITRATES_V2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
            private val RATES = intArrayOf(44_100, 48_000, 32_000, 0)

            fun parse(b0: Int, b1: Int, b2: Int, b3: Int): Header? {
                if (b0 != 0xFF || b1 and 0xE0 != 0xE0 || b3 < 0) return null
                val version = (b1 shr 3) and 3 // 3 = MPEG 1, 2 = MPEG 2, 0 = MPEG 2.5
                val layer = (b1 shr 1) and 3 // 1 = layer III
                if (version == 1 || layer != 1) return null
                val bitrateIndex = (b2 shr 4) and 15
                val rateIndex = (b2 shr 2) and 3
                if (bitrateIndex == 0 || bitrateIndex == 15 || rateIndex == 3) return null
                val mpeg1 = version == 3
                val rate = RATES[rateIndex] / (if (mpeg1) 1 else if (version == 2) 2 else 4)
                val kbps = (if (mpeg1) BITRATES_V1 else BITRATES_V2)[bitrateIndex]
                val padding = (b2 shr 1) and 1
                val spf = if (mpeg1) 1152 else 576
                val length = spf / 8 * kbps * 1000 / rate + padding
                return Header(mpeg1, rate, spf, length, mono = (b3 shr 6) == 3, bitrateIndex = bitrateIndex, crc = b1 and 1 == 0)
            }
        }
    }
}
