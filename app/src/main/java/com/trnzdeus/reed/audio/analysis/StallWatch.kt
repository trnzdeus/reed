package com.trnzdeus.reed.audio.analysis

import android.os.SystemClock
import java.io.IOException

/** The decoder gave nothing back for [idleMs]: it's stuck. The chapter's normal retry (or the next landmark pass) takes over. */
class DecoderStalled(idleMs: Long) : IOException("The audio decoder gave nothing back for ${idleMs / 1000} s")

/**
 * A time limit for a decode loop (Step 45): Step 45's emulator run found an MP3 decoder that stopped giving back any
 * sound, and the loop waited for it for 4 hours. Call [progressed] whenever the decoder hands anything out, and [check]
 * on every turn of the loop; [check] throws [DecoderStalled] once [limitMs] have passed with nothing. While the decoder
 * works it only records the time, so it can't change any result.
 */
class StallWatch(private val limitMs: Long = LIMIT_MS, private val now: () -> Long = SystemClock::elapsedRealtime) {
    private var last = now()

    fun progressed() {
        last = now()
    }

    fun check() {
        val idle = now() - last
        if (idle > limitMs) throw DecoderStalled(idle)
    }

    companion object {
        const val LIMIT_MS = 10_000L
    }
}
