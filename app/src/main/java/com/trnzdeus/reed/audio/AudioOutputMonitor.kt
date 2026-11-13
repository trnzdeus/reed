package com.trnzdeus.reed.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Where the sound goes now, and how late Android says it arrives there (ms; null = Android won't say).
 * [address]: for Bluetooth, the earphones' address as Android shows it to Reed (hidden as "XX:XX:XX:XX:12:34" when
 * the "Nearby devices" permission is needed and not given; null when Android gives none).
 * [extraDelayMs]: only for the developer's pretend earphones: how much later their sound "reaches the ears".
 */
data class AudioOutput(
    val kind: Kind,
    val name: String?,
    val reportedLatencyMs: Int?,
    val address: String? = null,
    val extraDelayMs: Int = 0,
) {
    enum class Kind { BLUETOOTH, WIRED, USB, SPEAKER }

    /** "Bluetooth: Galaxy Buds", "Phone speaker". */
    val label: String get() = when (kind) {
        Kind.BLUETOOTH -> "Bluetooth" + (name?.let { ": $it" } ?: "")
        Kind.WIRED -> "Wired headphones"
        Kind.USB -> "USB audio" + (name?.let { ": $it" } ?: "")
        Kind.SPEAKER -> "Phone speaker"
    }

    /** One output Android lists: its type, product name and address. */
    data class Device(val type: Int, val name: String?, val address: String? = null)

    companion object {
        /** Bluetooth outputs: classic (A2DP), LE Audio (headset, speaker, broadcast), and hearing aids. */
        val BLUETOOTH_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )
        private val WIRED_TYPES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG,
        )
        private val USB_TYPES = setOf(AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE)

        /**
         * Which output media plays on. [devices]: the device(s) Android routes media to (Android 13+), or else every
         * output it lists; then it's Bluetooth earphones if connected, else wired or USB ones, else the speaker.
         */
        fun pick(devices: List<Device>, reportedLatencyMs: Int?): AudioOutput {
            devices.firstOrNull { it.type in BLUETOOTH_TYPES }
                ?.let { return AudioOutput(Kind.BLUETOOTH, it.name, reportedLatencyMs, it.address?.takeIf(String::isNotBlank)) }
            devices.firstOrNull { it.type in WIRED_TYPES }?.let { return AudioOutput(Kind.WIRED, null, reportedLatencyMs) }
            devices.firstOrNull { it.type in USB_TYPES }?.let { return AudioOutput(Kind.USB, it.name, reportedLatencyMs) }
            return AudioOutput(Kind.SPEAKER, null, reportedLatencyMs)
        }

        /** How Android hides a Bluetooth address from apps without "Nearby devices": only the last two bytes show. */
        fun hide(address: String): String = if (address.length == 17) "XX:XX:XX:XX" + address.substring(11) else address
    }
}

/**
 * Watches the audio output (Step 30; Step 36: which earphones exactly): the current output and the delay Android
 * reports for it, logged (tag AudioOutput) every time it changes, e.g. when Bluetooth earphones connect.
 * Device types and product names need no permission; on newer Android the full Bluetooth address needs "Nearby
 * devices" (BLUETOOTH_CONNECT), else it comes hidden. Debug builds can add pretend earphones ([DevSettings.simBuds]).
 */
class AudioOutputMonitor(private val context: Context, scope: CoroutineScope) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val _output = MutableStateFlow(read())
    val output: StateFlow<AudioOutput> = _output.asStateFlow()

    init {
        audioManager.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
        }, Handler(Looper.getMainLooper()))
        log(_output.value)
        scope.launch { DevSettings.simBuds.collect { refresh() } }
    }

    /**
     * Reads the output again: after a device change, when the pretend earphones change, after Reed is given "Nearby
     * devices" (the address is no longer hidden), and because the latency can change on its own (a codec switch).
     */
    fun refresh() {
        val now = read()
        if (now != _output.value) {
            _output.value = now
            log(now)
        }
    }

    /** True when Reed may see Bluetooth earphones' full address (always below Android 12). */
    fun nearbyDevicesAllowed(): Boolean = Build.VERSION.SDK_INT < 31 ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun read(): AudioOutput {
        val latency = reportedLatencyMs()
        DevSettings.simBuds.value?.let { sim ->
            val address = if (nearbyDevicesAllowed()) sim.address else AudioOutput.hide(sim.address)
            return AudioOutput(AudioOutput.Kind.BLUETOOTH, sim.label, latency, address, sim.extraDelayMs)
        }
        val routed = if (Build.VERSION.SDK_INT >= 33) {
            runCatching {
                audioManager.getAudioDevicesForAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
            }.getOrNull().orEmpty()
        } else emptyList()
        val devices = routed.ifEmpty { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }
        return AudioOutput.pick(devices.map { AudioOutput.Device(it.type, it.productName?.toString(), address(it)) }, latency)
    }

    private fun address(d: AudioDeviceInfo): String? = if (Build.VERSION.SDK_INT >= 28) d.address else null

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

    private fun log(o: AudioOutput) = Log.i(
        TAG,
        "Output: ${o.label}${o.address?.let { ", address $it" } ?: ""}" +
            "${if (o.extraDelayMs != 0) " (pretend, sound ${o.extraDelayMs} ms late)" else ""}, " +
            "reported latency ${o.reportedLatencyMs?.let { "$it ms" } ?: "unknown"}",
    )

    private companion object {
        const val TAG = "AudioOutput"
    }
}
