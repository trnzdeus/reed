package com.trnzdeus.reed.sync.align

import kotlin.math.log10

/**
 * Turns decoded sound into loudness: one number (dB) per 10 ms frame, from [startUs] to [endUs] (microseconds of
 * audio time). Feed it the decoder's chunks one by one; it only keeps a running total per frame, never the sound itself.
 *
 * Each sample is placed by its TIME (the chunk's time + its position ÷ the sample rate), not by counting samples, so
 * frame 6,000 is always exactly 1:00 after [startUs], the same moment the player calls 1:00.
 */
class LoudnessFrames(val startUs: Long, val endUs: Long) {

    /** How many 10 ms frames the range has. */
    val frameCount: Int = (((endUs - startUs).coerceAtLeast(0) + FRAME_US - 1) / FRAME_US).toInt()

    private val sumOfSquares = DoubleArray(frameCount)
    private val samples = IntArray(frameCount)

    /** The latest time fed in (for progress). */
    var reachedUs: Long = startUs
        private set

    /** A chunk of 16-bit sound: [count] values, interleaved by channel (left, right, left, right…). */
    fun add16Bit(pcm: ShortArray, count: Int, channels: Int, sampleRate: Int, chunkStartUs: Long) =
        add(count / channels, channels, sampleRate, chunkStartUs) { i -> pcm[i] / 32768f }

    /** A chunk of float sound (−1…1), interleaved by channel. */
    fun addFloat(pcm: FloatArray, count: Int, channels: Int, sampleRate: Int, chunkStartUs: Long) =
        add(count / channels, channels, sampleRate, chunkStartUs) { i -> pcm[i] }

    private inline fun add(sampleFrames: Int, channels: Int, sampleRate: Int, chunkStartUs: Long, value: (Int) -> Float) {
        if (sampleFrames <= 0 || sampleRate <= 0 || channels <= 0) return
        // Sample n is at chunkStartUs + n × 1,000,000 / sampleRate. Work in "µs × sampleRate" so it stays whole numbers.
        val base = (chunkStartUs - startUs) * sampleRate // where sample 0 is, scaled
        val perFrame = FRAME_US * sampleRate // one 10 ms frame, scaled
        var n = 0
        while (n < sampleFrames) {
            val scaled = base + n * 1_000_000L
            val frame = Math.floorDiv(scaled, perFrame)
            // The first sample of the next frame (so we can add a whole run without dividing each time)
            val nextFrameN = (((frame + 1) * perFrame - base) + 999_999L) / 1_000_000L
            val runEnd = minOf(sampleFrames.toLong(), nextFrameN.coerceAtLeast(n + 1L)).toInt()
            if (frame in 0 until frameCount) {
                var sum = 0.0
                for (k in n until runEnd) {
                    // Mono: the average of the channels
                    var mono = 0f
                    for (c in 0 until channels) mono += value(k * channels + c)
                    mono /= channels
                    sum += mono * mono
                }
                sumOfSquares[frame.toInt()] += sum
                samples[frame.toInt()] += runEnd - n
            }
            n = runEnd
        }
        reachedUs = maxOf(reachedUs, chunkStartUs + sampleFrames * 1_000_000L / sampleRate)
    }

    /** The loudness of every frame in dB (0 = the loudest possible; silence = −100). A frame with no sound: −100. */
    fun result(): FloatArray = FloatArray(frameCount) { f ->
        if (samples[f] == 0) SILENCE_DB else {
            val meanSquare = sumOfSquares[f] / samples[f]
            if (meanSquare <= 1e-10) SILENCE_DB else (10 * log10(meanSquare)).toFloat()
        }
    }

    companion object {
        const val FRAME_US = FRAME_MS * 1000
        const val SILENCE_DB = -100f
    }
}
