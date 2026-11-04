package com.trnzdeus.reed.sync.align

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LoudnessFramesTest {

    private val rate = 44_100

    /** [seconds] of a full-scale 440 Hz tone (or silence), mono 16-bit. */
    private fun tone(seconds: Double, loud: Boolean = true): ShortArray =
        ShortArray((seconds * rate).toInt()) { n -> if (loud) (32767 * sin(2 * PI * 440 * n / rate)).toInt().toShort() else 0 }

    @Test
    fun aFullScaleToneIsAboutMinus3dBAndSilenceIsMinus100() {
        val frames = LoudnessFrames(0, 1_000_000)
        val pcm = tone(0.5) + tone(0.5, loud = false)
        frames.add16Bit(pcm, pcm.size, channels = 1, sampleRate = rate, chunkStartUs = 0)
        val db = frames.result()
        assertEquals(100, db.size)
        assertTrue(db.take(50).all { it in -3.2f..-2.8f }, "tone: ${db.take(3)}")
        assertTrue(db.drop(50).all { it == -100f })
    }

    @Test
    fun stereoIsMixedToMono() {
        // left = tone, right = silent → the mono mix has half the amplitude: 6 dB quieter than the tone (−3 → −9 dB)
        val mono = tone(0.1)
        val stereo = ShortArray(mono.size * 2) { if (it % 2 == 0) mono[it / 2] else 0 }
        val frames = LoudnessFrames(0, 100_000)
        frames.add16Bit(stereo, stereo.size, channels = 2, sampleRate = rate, chunkStartUs = 0)
        assertTrue(frames.result().all { it in -9.3f..-8.8f }, "${frames.result().take(3)}")
    }

    @Test
    fun chunksOfAnySizeGiveTheSameFrames() {
        val pcm = tone(0.3) + tone(0.2, loud = false) + tone(0.4)
        val whole = LoudnessFrames(0, 900_000).apply { add16Bit(pcm, pcm.size, 1, rate, 0) }.result()
        val pieces = LoudnessFrames(0, 900_000)
        var n = 0
        while (n < pcm.size) { // odd-sized chunks (1,000 samples ≈ 22.7 ms, never on a frame edge)
            val size = minOf(1_000, pcm.size - n)
            pieces.add16Bit(pcm.copyOfRange(n, n + size), size, 1, rate, n * 1_000_000L / rate)
            n += size
        }
        val a = pieces.result()
        assertEquals(whole.size, a.size)
        // rounding the chunk times to whole µs may move a sample across a frame edge: allow a hair
        whole.indices.forEach { assertEquals(whole[it], a[it], 0.05f) }
    }

    @Test
    fun onlyTheWantedRangeIsKeptAndPlacedByTime() {
        // the range is 1.0 s … 1.5 s; the chunk starts at 0.9 s: its first 0.1 s is before the range and dropped
        val pcm = tone(0.2, loud = false) + tone(0.6)
        val frames = LoudnessFrames(1_000_000, 1_500_000)
        frames.add16Bit(pcm, pcm.size, 1, rate, chunkStartUs = 900_000)
        val db = frames.result()
        assertEquals(50, db.size)
        assertTrue(db.take(10).all { it == -100f }) // 1.0–1.1 s: still the silent part
        assertTrue(db.drop(10).all { it > -4f }) // 1.1–1.5 s: the tone (the rest of it, after 1.5 s, is dropped)
    }

    @Test
    fun aChunkThatJumpsInTimeLandsInTheRightFrames() {
        val frames = LoudnessFrames(0, 2_000_000)
        val loud = tone(0.1)
        frames.add16Bit(loud, loud.size, 1, rate, chunkStartUs = 0) // 0–0.1 s
        frames.add16Bit(loud, loud.size, 1, rate, chunkStartUs = 1_500_000) // 1.5–1.6 s
        val db = frames.result()
        assertTrue(db[5] > -4f && db[155] > -4f)
        assertTrue(db.slice(10 until 150).all { it == -100f }) // nothing in between (frames with no sound = silence)
    }

    @Test
    fun floatAndSixteenBitAgree() {
        val pcm = tone(0.2)
        val asFloat = FloatArray(pcm.size) { pcm[it] / 32768f }
        val a = LoudnessFrames(0, 200_000).apply { add16Bit(pcm, pcm.size, 1, rate, 0) }.result()
        val b = LoudnessFrames(0, 200_000).apply { addFloat(asFloat, asFloat.size, 1, rate, 0) }.result()
        a.indices.forEach { assertEquals(a[it], b[it], 0.001f) }
    }
}
