package com.trnzdeus.reed.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Timing offset: which profile an output uses, how it moves the highlight, how it's shown. */
class TimingTest {
    private fun bt(name: String?, address: String?) = AudioOutput(AudioOutput.Kind.BLUETOOTH, name, null, address)

    @Test
    fun theSpeakerAndWiredHaveOneProfileEach() {
        assertEquals(ProfileRef("speaker", "Phone speaker"), Profiles.refFor(AudioOutput(AudioOutput.Kind.SPEAKER, null, null), emptyMap()))
        assertEquals("wired", Profiles.refFor(AudioOutput(AudioOutput.Kind.WIRED, null, null), emptyMap()).key)
        assertEquals("wired", Profiles.refFor(AudioOutput(AudioOutput.Kind.USB, "DAC", null), emptyMap()).key)
    }

    @Test
    fun eachBluetoothDeviceHasItsOwnProfileByAddress() {
        assertEquals(ProfileRef("bt:AA:BB:CC:DD:EE:FF", "Galaxy Buds3"), Profiles.refFor(bt("Galaxy Buds3", "aa:bb:cc:dd:ee:ff"), emptyMap()))
        assertEquals("bt:11:22:33:44:55:66", Profiles.refFor(bt("Other", "11:22:33:44:55:66"), emptyMap()).key)
    }

    @Test
    fun aHiddenAddressMeansTheSharedBluetoothProfile() {
        assertEquals(ProfileRef("bluetooth", "Bluetooth"), Profiles.refFor(bt("Galaxy Buds3", "XX:XX:XX:XX:EE:FF"), emptyMap()))
        assertEquals("bluetooth", Profiles.refFor(bt("Galaxy Buds3", null), emptyMap()).key)
        assertTrue(Profiles.hidden(""))
    }

    @Test
    fun leAudioBudsWithTheOtherBudsAddressKeepTheirProfile() {
        val saved = mapOf("speaker" to "Phone speaker", "bt:AA:BB:CC:DD:EE:01" to "Galaxy Buds3")
        assertEquals("bt:AA:BB:CC:DD:EE:01", Profiles.refFor(bt("Galaxy Buds3", "AA:BB:CC:DD:EE:02"), saved).key)
        // Two saved earphones with that name: can't tell, so this address gets its own
        val two = saved + ("bt:AA:BB:CC:DD:EE:03" to "Galaxy Buds3")
        assertEquals("bt:AA:BB:CC:DD:EE:02", Profiles.refFor(bt("Galaxy Buds3", "AA:BB:CC:DD:EE:02"), two).key)
    }

    @Test
    fun laterShowsTheHighlightLaterAndCorrectsALateSound() {
        assertEquals(10_120L, Timing.displayAt(10_000, 120, 0f))
        assertEquals("+40 = 40 ms later", 10_080L, Timing.displayAt(10_000, 120, 40f))
        assertEquals("−40 = earlier", 10_160L, Timing.displayAt(10_000, 120, -40f))
        // Sound reaching the ears 200 ms late (correction −200) makes the highlight early; Timing +200 brings it back
        assertEquals(10_320L, Timing.displayAt(10_000, 120, 0f - 200))
        assertEquals(10_120L, Timing.displayAt(10_000, 120, 200f - 200))
    }

    @Test
    fun theValueReadsLikeTheDesign() {
        assertEquals("+40 MS", Timing.label(40))
        assertEquals("0 MS", Timing.label(0))
        assertEquals("−120 MS", Timing.label(-120))
    }
}
