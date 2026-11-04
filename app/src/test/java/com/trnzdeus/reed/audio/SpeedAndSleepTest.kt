package com.trnzdeus.reed.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedAndSleepTest {

    private val dawnshardMs = (7 * 3600 + 5 * 60 + 46) * 1000L // 7:05:46 of audio

    @Test
    fun `the offered speeds go from half to triple`() {
        assertEquals(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f), Speed.STEPS)
        assertEquals("1×", Speed.label(1f))
        assertEquals("1.5×", Speed.label(1.5f))
        assertEquals("0.75×", Speed.label(0.75f))
        assertEquals(1.25f, Speed.nearestStep(1.3f))
    }

    @Test
    fun `real time is audio time divided by the speed`() {
        assertEquals("7:05:46", formatTime(Speed.realTimeMs(dawnshardMs, 1f)))
        assertEquals("4:43:50", formatTime(Speed.realTimeMs(dawnshardMs, 1.5f)))
        assertEquals("3:32:53", formatTime(Speed.realTimeMs(dawnshardMs, 2f)))
        assertEquals("14:11:32", formatTime(Speed.realTimeMs(dawnshardMs, 0.5f)))
    }

    @Test
    fun `sleep timer in minutes counts real time`() {
        val timer = SleepTimer.Minutes(endsAtMs = 100_000)
        assertEquals(40_000L, SleepMath.remainingMs(timer, nowMs = 60_000, fileDurationMs = null, filePositionMs = 0, speed = 2f))
        assertEquals(0L, SleepMath.remainingMs(timer, nowMs = 200_000, fileDurationMs = null, filePositionMs = 0, speed = 1f))
    }

    @Test
    fun `end of track depends on the audio left and the speed`() {
        // 60 s of audio left in the file at 2× = 30 s on the clock
        assertEquals(30_000L, SleepMath.remainingMs(SleepTimer.EndOfTrack, 0, fileDurationMs = 100_000, filePositionMs = 40_000, speed = 2f))
        assertNull(SleepMath.remainingMs(SleepTimer.EndOfTrack, 0, fileDurationMs = null, filePositionMs = 0, speed = 1f))
    }

    @Test
    fun `the fade goes smoothly from full to silent over the last five seconds`() {
        assertEquals(1f, SleepMath.fadeVolume(60_000), 0f)
        assertEquals(1f, SleepMath.fadeVolume(5_000), 0f)
        assertEquals(0.5f, SleepMath.fadeVolume(2_500), 0.001f)
        assertEquals(0f, SleepMath.fadeVolume(0), 0f)
        assert(SleepMath.fadeVolume(4_000) > SleepMath.fadeVolume(1_000)) // always going down
    }
}
