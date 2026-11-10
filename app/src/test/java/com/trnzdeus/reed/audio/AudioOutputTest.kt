package com.trnzdeus.reed.audio

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which output media plays on, from the list Android gives. */
class AudioOutputTest {
    private val speaker = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to "Pixel"
    private val earpiece = AudioDeviceInfo.TYPE_BUILTIN_EARPIECE to "Pixel"

    @Test
    fun bluetoothEarphonesWinWithTheirName() {
        val o = AudioOutput.pick(listOf(speaker, earpiece, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "Buds"), 180)
        assertEquals("Bluetooth: Buds", o.label)
        assertEquals(180, o.reportedLatencyMs)
    }

    @Test
    fun wiredBeforeTheSpeaker() {
        assertEquals(AudioOutput.Kind.WIRED, AudioOutput.pick(listOf(speaker, AudioDeviceInfo.TYPE_WIRED_HEADPHONES to null), null).kind)
    }

    @Test
    fun otherwiseThePhoneSpeaker() {
        assertEquals("Phone speaker", AudioOutput.pick(listOf(speaker, earpiece), null).label)
    }
}
