package com.trnzdeus.reed.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the sound goes now, and how late Android says it arrives there (ms; null = Android won't say). */
data class AudioOutput(val kind: Kind, val name: String?, val reportedLatencyMs: Int?) {
    enum class Kind { BLUETOOTH, WIRED, USB, SPEAKER }

    /** "Bluetooth: Galaxy Buds", "Phone speaker". */
    val label: String get() = when (kind) {
        Kind.BLUETOOTH -> "Bluetooth" + (name?.let { ": $it" } ?: "")
        Kind.WIRED -> "Wired headphones"
        Kind.USB -> "USB audio" + (name?.let { ": $it" } ?: "")
        Kind.SPEAKER -> "Phone speaker"
    }

    companion object {
        /**
         * Which output media plays on: Android sends it to Bluetooth earphones if connected, else wired or USB ones,
         * else the speaker. [devices]: (type, product name) of every output Android lists.
         */
        fun pick(devices: List<Pair<Int, String?>>, reportedLatencyMs: Int?): AudioOutput {
            fun first(vararg types: Int) = devices.firstOrNull { it.first in types }
            first(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)
                ?.let { return AudioOutput(Kind.BLUETOOTH, it.second, reportedLatencyMs) }
            first(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG)
                ?.let { return AudioOutput(Kind.WIRED, null, reportedLatencyMs) }
            first(AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE)
                ?.let { return AudioOutput(Kind.USB, it.second, reportedLatencyMs) }
            return AudioOutput(Kind.SPEAKER, null, reportedLatencyMs)
        }
    }
}

/**
 * Watches the audio output (Step 30, for Milestone 7's lag work and the phone round): the current output and the delay
 * Android reports for it, logged (tag AudioOutput) every time it changes, e.g. when Bluetooth earphones connect.
 * No permission is needed: device types and product names are readable by any app.
 */
class AudioOutputMonitor(context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val _output = MutableStateFlow(read())
    val output: StateFlow<AudioOutput> = _output.asStateFlow()

    init {
        audioManager.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
        }, Handler(Looper.getMainLooper()))
        log(_output.value)
    }

    /** Reads the output again (the latency can change without a device change, e.g. a Bluetooth codec switch). */
    fun refresh() {
        val now = read()
        if (now != _output.value) {
            _output.value = now
            log(now)
        }
    }

    private fun read(): AudioOutput = AudioOutput.pick(
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type to it.productName?.toString() },
        reportedLatencyMs(),
    )

    /**
     * The output delay Android reports. Android has no public call for it; this is the same hidden call media players
     * use (AudioManager.getOutputLatency). Null if the phone doesn't allow it.
     */
    private fun reportedLatencyMs(): Int? = try {
        AudioManager::class.java.getMethod("getOutputLatency", Int::class.javaPrimitiveType)
            .invoke(audioManager, AudioManager.STREAM_MUSIC) as? Int
    } catch (e: Exception) {
        null
    }

    private fun log(o: AudioOutput) =
        Log.i(TAG, "Output: ${o.label}, reported latency ${o.reportedLatencyMs?.let { "$it ms" } ?: "unknown"}")

    private companion object {
        const val TAG = "AudioOutput"
    }
}
