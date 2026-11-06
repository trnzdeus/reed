package com.trnzdeus.reed.audio.sync

/**
 * Where the audio is NOW, between the player's position reports (it reports a few times a second; the screen draws 60).
 *
 * While playing, audio moves at [speed] × real time, so: position = last report + time since that report × speed.
 * New reports correct the guess. A report a little behind the guess (normal timing jitter) is eased in over at
 * least [EASE_NANOS] instead of jumping back (still moving forward, just slower for a moment), so the highlight never
 * flickers back to the previous sentence; a big difference (a seek, a chapter change) is taken at once. Pure, so it's tested on the Mac.
 *
 * All times are System.nanoTime(), the same clock the screen's frame times use.
 */
class PositionPredictor {
    private var reportedMs = 0L
    private var reportedAt = 0L
    private var speed = 1f
    private var playing = false
    private var hasReport = false

    /** Correction being eased out: added to the plain prediction, shrinking to 0 over [easeNanos] from [easeFrom]. */
    private var easeMs = 0.0
    private var easeFrom = 0L
    private var easeNanos = EASE_NANOS

    /** A position report from the player: [positionMs] was the position at [atNanos]. */
    fun report(positionMs: Long, atNanos: Long, speed: Float, playing: Boolean) {
        if (hasReport && positionMs == reportedMs && atNanos == reportedAt && speed == this.speed && playing == this.playing) return
        val guessed = if (hasReport) predict(atNanos) else positionMs
        val plain = positionMs.toDouble()
        val diff = guessed - plain
        // A report a little BEHIND what we were showing: ease from what we showed down to the truth (never jump back)
        easeMs = if (hasReport && playing && diff > 0 && diff < SMALL_BACK_MS) diff else 0.0
        easeFrom = atNanos
        // Long enough that the shown position still moves forward (at least at half speed) while the correction shrinks
        easeNanos = maxOf(EASE_NANOS, (easeMs / (0.5 * speed.coerceAtLeast(0.1f)) * 1_000_000).toLong())
        reportedMs = positionMs
        reportedAt = atNanos
        this.speed = speed
        this.playing = playing
        hasReport = true
    }

    /** The predicted position at [nowNanos] (whole-book audio ms). */
    fun predict(nowNanos: Long): Long {
        if (!hasReport) return 0
        val elapsed = (nowNanos - reportedAt).coerceAtLeast(0)
        val moved = if (playing) elapsed / 1_000_000.0 * speed else 0.0
        val sinceEase = (nowNanos - easeFrom).coerceAtLeast(0)
        val ease = if (sinceEase >= easeNanos) 0.0 else easeMs * (1 - sinceEase.toDouble() / easeNanos)
        return (reportedMs + moved + ease).toLong()
    }

    companion object {
        /** Reports up to this far behind the prediction are jitter, eased in; further = a real jump. */
        const val SMALL_BACK_MS = 250
        const val EASE_NANOS = 200_000_000L
    }
}
