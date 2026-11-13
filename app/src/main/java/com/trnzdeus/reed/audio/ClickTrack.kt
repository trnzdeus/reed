package com.trnzdeus.reed.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * "Match the pulse" (Step 37): the click track the timing check plays, made inside the app (no sound file shipped), and
 * the dot's pulse. Pure maths, tested on the Mac.
 *
 * The track: one soft click at the start of every [PERIOD_MS], [LENGTH_MS] long (a whole number of periods, so when the
 * player loops it the beat carries on). Each click: a short [TONE_HZ] tone with a raised-cosine envelope (quick rise,
 * smooth fall), quiet, never a hard edge.
 */
object ClickTrack {
    const val PERIOD_MS = 800L
    const val LENGTH_MS = 60_000L // 75 periods
    const val SAMPLE_RATE = 44_100
    private const val TONE_HZ = 1_400.0
    private const val CLICK_MS = 20.0
    private const val RISE_MS = 2.0
    /** About −16 dBFS: clearly audible, soft. */
    const val PEAK = 0.16

    /** The track's samples (mono, 16-bit). */
    fun samples(): ShortArray {
        val total = (SAMPLE_RATE * LENGTH_MS / 1000).toInt()
        val period = (SAMPLE_RATE * PERIOD_MS / 1000).toInt()
        val clickLen = (SAMPLE_RATE * CLICK_MS / 1000).roundToInt()
        val rise = SAMPLE_RATE * RISE_MS / 1000
        val click = ShortArray(clickLen) { i ->
            val envelope = if (i < rise) 0.5 - 0.5 * cos(PI * i / rise) else 0.5 + 0.5 * cos(PI * (i - rise) / (clickLen - rise))
            (sin(2 * PI * TONE_HZ * i / SAMPLE_RATE) * envelope * PEAK * Short.MAX_VALUE).roundToInt().toShort()
        }
        return ShortArray(total).also { out ->
            var start = 0
            while (start < total) {
                click.copyInto(out, start, 0, minOf(clickLen, total - start))
                start += period
            }
        }
    }

    /** The track as a WAV file (PCM, mono, 16-bit, little-endian). */
    fun wav(samples: ShortArray = samples()): ByteArray {
        val data = samples.size * 2
        return ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(SAMPLE_RATE); putInt(SAMPLE_RATE * 2)
            putShort(2); putShort(16)
            put("data".toByteArray()); putInt(data)
            samples.forEach { putShort(it) }
        }.array()
    }

    /** The click track in [dir] (made the first time, a 5 MB file in the cache). */
    fun file(dir: File): File {
        val f = File(dir, "click-track-v1.wav")
        if (f.length() != 44L + SAMPLE_RATE * LENGTH_MS / 1000 * 2) {
            val tmp = File(dir, f.name + ".tmp")
            tmp.writeBytes(wav())
            tmp.renameTo(f)
        }
        return f
    }

    /**
     * Where the dot is in its beat (0 until [PERIOD_MS]) when the player is at [predictedMs] of the click track: shifted
     * by [correctionMs] exactly the way Timing shifts the highlight ([Timing.displayAt]), without the eye-flow lead.
     * A correction of −200 (sound 200 ms late, no Timing yet) makes the dot peak 200 ms before the click.
     */
    fun phase(predictedMs: Long, correctionMs: Float): Long = Math.floorMod(Timing.displayAt(predictedMs, 0, correctionMs), PERIOD_MS)

    /**
     * How bright (and big) the dot is at [phaseMs] of its beat, 0…1. It is brightest exactly on the beat (phase 0, when
     * the click is heard): a quick swell over the 60 ms before it, then a soft fade (to ~500 ms), no bounce.
     * [reduceMotion] ("Remove animations"): simply on for the first 150 ms of the beat, then off.
     */
    fun pulse(phaseMs: Long, reduceMotion: Boolean = false): Float = when {
        reduceMotion -> if (phaseMs < 150) 1f else 0f
        phaseMs >= PERIOD_MS - SWELL_MS -> ((phaseMs - (PERIOD_MS - SWELL_MS)) / SWELL_MS.toFloat()).let { 1f - (1f - it) * (1f - it) }
        phaseMs < FADE_END_MS -> (1f - phaseMs / FADE_END_MS.toFloat()).pow(2)
        else -> 0f
    }

    private const val SWELL_MS = 60L
    private const val FADE_END_MS = 500L
}
