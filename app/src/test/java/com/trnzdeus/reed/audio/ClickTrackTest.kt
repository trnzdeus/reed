package com.trnzdeus.reed.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Match the pulse: the click track (made in the app) and the dot's pulse. */
class ClickTrackTest {
    private val samples = ClickTrack.samples()
    private val perPeriod = (ClickTrack.SAMPLE_RATE * ClickTrack.PERIOD_MS / 1000).toInt()

    @Test
    fun aWholeNumberOfBeatsSoLoopingKeepsTheBeat() {
        assertEquals(ClickTrack.SAMPLE_RATE * 60, samples.size)
        assertEquals(0L, ClickTrack.LENGTH_MS % ClickTrack.PERIOD_MS)
    }

    @Test
    fun oneSoftClickAtTheStartOfEveryBeatAndSilenceBetween() {
        val limit = (ClickTrack.PEAK * Short.MAX_VALUE).toInt() + 1
        for (beat in 0 until 75) {
            val from = beat * perPeriod
            val loud = (from until from + perPeriod).maxOf { abs(samples[it].toInt()) }
            assertTrue("beat $beat has a click", loud > limit / 2)
            assertTrue("beat $beat isn't harsh", loud <= limit)
            // after 25 ms: silence until the next beat
            assertTrue((from + ClickTrack.SAMPLE_RATE / 40 until from + perPeriod).all { samples[it].toInt() == 0 })
        }
        // it starts softly (no hard edge)
        assertTrue(abs(samples[0].toInt()) < 50)
    }

    @Test
    fun theWavHeaderSaysMono16Bit44k() {
        val wav = ClickTrack.wav(ShortArray(10))
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        assertEquals(1, b.getShort(22).toInt()) // mono
        assertEquals(44_100, b.getInt(24))
        assertEquals(16, b.getShort(34).toInt())
        assertEquals(20, b.getInt(40)) // data bytes
        assertEquals(64, wav.size)
    }

    @Test
    fun theDotIsShiftedExactlyLikeTheHighlight() {
        assertEquals(0L, ClickTrack.phase(8_000, 0f)) // on a click
        // Sound 200 ms late, no Timing yet (correction −200): the dot peaks 200 ms BEFORE the click
        assertEquals(0L, ClickTrack.phase(7_800, -200f))
        // Timing +200 makes up for it: back on the click
        assertEquals(0L, ClickTrack.phase(8_000, 200f - 200))
        assertEquals(700L, ClickTrack.phase(100, 200f)) // wraps round within the beat
    }

    @Test
    fun brightestExactlyOnTheClickWithAQuickSwellAndASoftFade() {
        assertEquals(1f, ClickTrack.pulse(0), 0.001f) // the click is heard at phase 0
        assertEquals(0f, ClickTrack.pulse(740), 0.001f) // the swell starts 60 ms before
        assertTrue(ClickTrack.pulse(770) > 0.5f)
        assertTrue(ClickTrack.pulse(150) in 0.3f..0.8f)
        assertEquals(0f, ClickTrack.pulse(500), 0.001f)
        assertEquals(0f, ClickTrack.pulse(600), 0.001f)
        // rising only up, fading only down (no bounce)
        assertTrue((740L until 800L).zipWithNext().all { (a, b) -> ClickTrack.pulse(b) >= ClickTrack.pulse(a) })
        assertTrue((0L until 500L).zipWithNext().all { (a, b) -> ClickTrack.pulse(b) <= ClickTrack.pulse(a) })
    }

    @Test
    fun removeAnimationsMeansSimplyOnAndOff() {
        assertEquals(1f, ClickTrack.pulse(0, reduceMotion = true))
        assertEquals(1f, ClickTrack.pulse(149, reduceMotion = true))
        assertEquals(0f, ClickTrack.pulse(150, reduceMotion = true))
    }
}
