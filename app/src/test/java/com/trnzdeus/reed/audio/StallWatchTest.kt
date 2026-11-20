package com.trnzdeus.reed.audio

import com.trnzdeus.reed.audio.analysis.DecoderStalled
import com.trnzdeus.reed.audio.analysis.StallWatch
import org.junit.Assert.assertThrows
import org.junit.Test

/** Step 45: the decode loops' time limit (docs/results-landmarks.md). */
class StallWatchTest {
    private var clock = 0L
    private val watch = StallWatch(limitMs = 10_000, now = { clock })

    @Test
    fun aWorkingDecoderNeverStops() {
        repeat(1000) { clock += 9_000; watch.progressed(); watch.check() } // 2.5 hours, never 10 s without sound
    }

    @Test
    fun exactlyTheLimitIsStillFine() {
        clock = 10_000
        watch.check()
    }

    @Test
    fun tenSecondsOfNothingStops() {
        clock += 5_000; watch.progressed()
        clock += 10_001
        assertThrows(DecoderStalled::class.java) { watch.check() }
    }
}
