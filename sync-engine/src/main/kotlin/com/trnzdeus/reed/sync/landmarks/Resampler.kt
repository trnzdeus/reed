package com.trnzdeus.reed.sync.landmarks

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Sound to 16 kHz mono for the speech model (Step 45): channels averaged, then a windowed-sinc low-pass resample
 * (a Hann window, [HALF_TAPS] taps each side, cut-off just under the new Nyquist so nothing folds back).
 */
object Resampler {
    const val RATE = 16_000
    private const val HALF_TAPS = 16

    /** Interleaved [channels]-channel samples (−1..1) at [rate] → mono at [RATE]. */
    fun toSpeech(samples: FloatArray, channels: Int, rate: Int): FloatArray {
        val frames = samples.size / channels
        val mono = if (channels == 1) samples.copyOf(frames) else FloatArray(frames) { f ->
            var s = 0f
            for (c in 0 until channels) s += samples[f * channels + c]
            s / channels
        }
        return resample(mono, rate, RATE)
    }

    /** Steps of the filter table per input sample (the filter is looked up, not computed: Step 45 found sin/cos per tap took ~1.5 s a clip on the emulator). */
    private const val TABLE_STEPS = 512

    fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to) return x.copyOf()
        val ratio = to.toDouble() / from
        val n = floor(x.size * ratio).toInt()
        val cutoff = minOf(1.0, ratio) * 0.95 // of the input's Nyquist
        val reach = HALF_TAPS / minOf(1.0, ratio) // input samples each side
        // the windowed sinc at every 1/TABLE_STEPS of an input sample, from 0 to reach (it's symmetric)
        val size = (reach * TABLE_STEPS).toInt() + 2
        val table = FloatArray(size) { i ->
            val d = i.toDouble() / TABLE_STEPS
            if (d > reach) 0f else {
                val w = 0.5 * (1 + cos(PI * d / reach)) // Hann
                val sinc = if (d == 0.0) 1.0 else sin(PI * cutoff * d) / (PI * cutoff * d)
                (sinc * w).toFloat()
            }
        }
        val out = FloatArray(n)
        for (i in 0 until n) {
            val center = i / ratio
            val lo = maxOf(0, kotlin.math.ceil(center - reach).toInt())
            val hi = minOf(x.size - 1, floor(center + reach).toInt())
            var acc = 0f
            var norm = 0f
            for (j in lo..hi) {
                val pos = kotlin.math.abs(j - center) * TABLE_STEPS
                val k0 = pos.toInt()
                val f = (pos - k0).toFloat()
                val k = table[k0] + (table[k0 + 1] - table[k0]) * f
                acc += x[j] * k
                norm += k
            }
            out[i] = if (norm != 0f) acc / norm else 0f
        }
        return out
    }
}
