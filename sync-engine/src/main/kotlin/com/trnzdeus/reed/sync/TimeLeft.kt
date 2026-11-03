package com.trnzdeus.reed.sync

/**
 * How many real-world seconds are left, given how much AUDIO is left and the playback speed.
 *
 * Example: 60 seconds of audio at 2.0x speed takes 30 real seconds.
 * (CLAUDE.md rule: "Time left" numbers must be divided by the current speed.)
 */
fun timeLeftSeconds(audioSecondsLeft: Double, speed: Double): Double {
    require(speed > 0) { "Speed must be greater than 0, was $speed" }
    return audioSecondsLeft / speed
}
