package com.trnzdeus.reed.audio

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Timing offset: which saved value an output uses, how it moves the highlight, how it's shown. */
class TimingTest {

    @Test
    fun eachKindOfOutputHasItsOwnKey() {
        assertEquals("speaker", Timing.keyOf(AudioOutput.Kind.SPEAKER))
        assertEquals("wired", Timing.keyOf(AudioOutput.Kind.WIRED))
        assertEquals("wired", Timing.keyOf(AudioOutput.Kind.USB))
        assertEquals("bluetooth", Timing.keyOf(AudioOutput.Kind.BLUETOOTH))
    }

    @Test
    fun laterShowsTheHighlightLaterAndCorrectsALateSound() {
        assertEquals(10_120L, Timing.displayAt(10_000, 120, 0f))
        assertEquals("+40 = 40 ms later", 10_080L, Timing.displayAt(10_000, 120, 40f))
        assertEquals("−40 = earlier", 10_160L, Timing.displayAt(10_000, 120, -40f))
        // Sound reaching the ears 200 ms late makes the highlight 200 ms early; Timing +200 brings it back
        assertEquals(10_320L, Timing.displayAt(10_000, 120, 0f, simulatedDelayMs = 200))
        assertEquals(10_120L, Timing.displayAt(10_000, 120, 200f, simulatedDelayMs = 200))
    }

    @Test
    fun theValueReadsLikeTheDesign() {
        assertEquals("+40 MS", Timing.label(40))
        assertEquals("0 MS", Timing.label(0))
        assertEquals("−120 MS", Timing.label(-120))
    }
}
