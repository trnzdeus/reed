package com.trnzdeus.reed.sync.words

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * The speech model's input (Step 46): 80 log-mel energies for every 10 ms of 16 kHz mono sound, made exactly the way
 * sherpa-onnx 2.0.1 makes them for NVIDIA's NeMo CTC models (read from its source, checked against kaldi-native-fbank
 * to ~6e-5 on Experiment 2's clips; tools/words/reference.py):
 * - 25 ms frames every 10 ms, centred (the first frame's middle at 5 ms; samples past either edge are mirrored);
 * - pre-emphasis 0.97, a periodic Hann window, a 512-point FFT, power spectrum;
 * - 80 librosa (Slaney) mel filters from 0 to 8 kHz;
 * - log(energy + 2^-24);
 * then [normalise]: each of the 80 features to mean 0, standard deviation 1 over the piece (NeMo's "per_feature").
 */
object Fbank {
    const val BINS = 80
    const val RATE = 16_000
    const val SHIFT = 160 // 10 ms
    private const val LENGTH = 400 // 25 ms
    private const val NFFT = 512
    private const val PREEMPH = 0.97
    private const val LOG_GUARD = 5.9604645e-8 // 2^-24 (float epsilon / 2)

    /** Features: [frames] rows of [BINS] values, row by row. */
    class Features(val frames: Int, val data: FloatArray)

    private val window = DoubleArray(LENGTH) { 0.5 - 0.5 * cos(2 * PI * it / LENGTH) }
    private val banks = MelBanks.slaney(BINS, NFFT, RATE, 0.0, RATE / 2.0)
    private val fft = Fft(NFFT)

    fun of(samples: FloatArray): Features {
        val n = samples.size
        val frames = if (n == 0) 0 else (n + SHIFT / 2) / SHIFT
        val out = FloatArray(frames * BINS)
        val re = DoubleArray(NFFT)
        val im = DoubleArray(NFFT)
        val power = DoubleArray(NFFT / 2 + 1)
        for (f in 0 until frames) {
            val start = f * SHIFT + SHIFT / 2 - LENGTH / 2
            for (i in 0 until LENGTH) re[i] = samples[mirror(start + i, n)].toDouble()
            for (i in LENGTH - 1 downTo 1) re[i] -= PREEMPH * re[i - 1]
            re[0] -= PREEMPH * re[0]
            for (i in 0 until LENGTH) re[i] *= window[i]
            for (i in LENGTH until NFFT) re[i] = 0.0
            im.fill(0.0)
            fft.transform(re, im)
            for (k in power.indices) power[k] = re[k] * re[k] + im[k] * im[k]
            for (b in 0 until BINS) {
                val w = banks.weights[b]
                var e = 0.0
                for (k in banks.first[b]..banks.last[b]) e += w[k] * power[k]
                out[f * BINS + b] = ln(e + LOG_GUARD).toFloat()
            }
        }
        return Features(frames, out)
    }

    /** Each feature to mean 0 and standard deviation 1 (n − 1, + 1e-5) over all frames, as NeMo does. */
    fun normalise(f: Features): Features {
        val out = f.data.copyOf()
        if (f.frames < 2) return Features(f.frames, out)
        for (b in 0 until BINS) {
            var sum = 0.0
            for (t in 0 until f.frames) sum += out[t * BINS + b]
            val mean = sum / f.frames
            var sq = 0.0
            for (t in 0 until f.frames) { val d = out[t * BINS + b] - mean; sq += d * d }
            val std = kotlin.math.sqrt(sq / (f.frames - 1)) + 1e-5
            for (t in 0 until f.frames) out[t * BINS + b] = ((out[t * BINS + b] - mean) / std).toFloat()
        }
        return Features(f.frames, out)
    }

    /** A sample index past either edge, mirrored back in (the edge sample itself repeated, as Kaldi does). */
    private fun mirror(i: Int, n: Int): Int {
        var s = i
        while (s < 0 || s >= n) s = if (s < 0) -s - 1 else 2 * n - 1 - s
        return s
    }
}

/** librosa's mel filters (Slaney scale and area normalisation), the ones NeMo uses. */
internal class MelBanks(val weights: Array<DoubleArray>, val first: IntArray, val last: IntArray) {
    companion object {
        private const val F_SP = 200.0 / 3
        private const val MIN_LOG_HZ = 1000.0
        private const val MIN_LOG_MEL = MIN_LOG_HZ / F_SP
        private val LOG_STEP = ln(6.4) / 27.0

        private fun mel(hz: Double) = if (hz >= MIN_LOG_HZ) MIN_LOG_MEL + ln(hz / MIN_LOG_HZ) / LOG_STEP else hz / F_SP
        private fun hz(mel: Double) = if (mel >= MIN_LOG_MEL) MIN_LOG_HZ * exp(LOG_STEP * (mel - MIN_LOG_MEL)) else mel * F_SP

        fun slaney(bins: Int, nfft: Int, rate: Int, fmin: Double, fmax: Double): MelBanks {
            val k = nfft / 2 + 1
            val fftHz = DoubleArray(k) { it * (rate / 2.0) / (k - 1) }
            val lo = mel(fmin)
            val hi = mel(fmax)
            val melHz = DoubleArray(bins + 2) { hz(lo + (hi - lo) * it / (bins + 1)) }
            val weights = Array(bins) { b ->
                val left = melHz[b]
                val centre = melHz[b + 1]
                val right = melHz[b + 2]
                val norm = 2.0 / (right - left)
                DoubleArray(k) { i ->
                    val f = fftHz[i]
                    val up = (f - left) / (centre - left)
                    val down = (right - f) / (right - centre)
                    max(0.0, min(up, down)) * norm
                }
            }
            val first = IntArray(bins) { b -> weights[b].indexOfFirst { it > 0.0 }.coerceAtLeast(0) }
            val last = IntArray(bins) { b -> weights[b].indexOfLast { it > 0.0 }.coerceAtLeast(first[b]) }
            return MelBanks(weights, first, last)
        }
    }
}

/** An in-place radix-2 FFT of a fixed power-of-two size. */
internal class Fft(private val n: Int) {
    private val levels = Integer.numberOfTrailingZeros(n)
    private val cosT = DoubleArray(n / 2) { cos(2 * PI * it / n) }
    private val sinT = DoubleArray(n / 2) { kotlin.math.sin(2 * PI * it / n) }
    private val rev = IntArray(n) { Integer.reverse(it) ushr (32 - levels) }

    init {
        require(n > 0 && n and (n - 1) == 0) { "FFT size must be a power of two" }
    }

    fun transform(re: DoubleArray, im: DoubleArray) {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var i = 0
            while (i < n) {
                var k = 0
                for (j in i until i + half) {
                    val l = j + half
                    val tre = re[l] * cosT[k] + im[l] * sinT[k]
                    val tim = -re[l] * sinT[k] + im[l] * cosT[k]
                    re[l] = re[j] - tre
                    im[l] = im[j] - tim
                    re[j] += tre
                    im[j] += tim
                    k += step
                }
                i += size
            }
            size *= 2
        }
    }
}
