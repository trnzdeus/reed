package com.trnzdeus.reed.audio.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncTimingsTest {
    @Test
    fun timesRealTimeIsAudioLengthOverTotal() {
        val t = SyncTimings(audioMs = 600_000, textMs = 1_000, decodeMs = 25_000, alignMs = 4_000)
        assertEquals(30_000, t.totalMs)
        assertEquals(20.0, t.timesRealTime, 0.001)
        assertEquals("decode", t.slowest)
    }

    @Test
    fun theLogLineHasEveryPart() {
        val line = SyncTimings(593_000, 120, 35_954, 1_962).logLine("Synced audio chapter 3")
        assertEquals(
            "Synced audio chapter 3: audio 593.0 s | text 120 ms | decode 35954 ms | align 1962 ms | total 38036 ms | " +
                "15.6× real time | slowest: decode",
            line,
        )
    }

    @Test
    fun twelveTimesIsTheEmulatorTarget() {
        assertTrue(SyncTimings(120_000, 0, 9_000, 1_000).timesRealTime >= SyncTimings.EMULATOR_TARGET_TIMES_REAL_TIME)
    }
}
