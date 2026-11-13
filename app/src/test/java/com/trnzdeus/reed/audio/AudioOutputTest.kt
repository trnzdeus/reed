package com.trnzdeus.reed.audio

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which output media plays on, from the list Android gives. */
class AudioOutputTest {
    private val speaker = AudioOutput.Device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Pixel")
    private val earpiece = AudioOutput.Device(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, "Pixel")

    @Test
    fun bluetoothEarphonesWinWithTheirNameAndAddress() {
        val o = AudioOutput.pick(listOf(speaker, earpiece, AudioOutput.Device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Buds", "AA:BB:CC:DD:EE:FF")), 180)
        assertEquals("Bluetooth: Buds", o.label)
        assertEquals("AA:BB:CC:DD:EE:FF", o.address)
        assertEquals(180, o.reportedLatencyMs)
    }

    @Test
    fun leAudioAndHearingAidsAreBluetoothToo() {
        listOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID).forEach {
            assertEquals(AudioOutput.Kind.BLUETOOTH, AudioOutput.pick(listOf(speaker, AudioOutput.Device(it, "Buds")), null).kind)
        }
    }

    @Test
    fun wiredBeforeTheSpeaker() {
        assertEquals(AudioOutput.Kind.WIRED, AudioOutput.pick(listOf(speaker, AudioOutput.Device(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, null)), null).kind)
    }

    @Test
    fun otherwiseThePhoneSpeaker() {
        assertEquals("Phone speaker", AudioOutput.pick(listOf(speaker, earpiece), null).label)
    }

    @Test
    fun anAddressIsHiddenLikeAndroidDoes() {
        assertEquals("XX:XX:XX:XX:EE:FF", AudioOutput.hide("AA:BB:CC:DD:EE:FF"))
    }
}
