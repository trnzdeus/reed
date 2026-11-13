package com.trnzdeus.reed.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The Timing offset (Step 35), pure so it's tested on the Mac.
 *
 * The player's position (Media3) already allows for the output delay Android reports: it comes from AudioTrack
 * timestamps, i.e. the sample coming out of the output now. So Reed never adds the reported latency again. The offset
 * is only for what Android doesn't know (often Bluetooth earphones), set by ear: "Later" (+) shows the highlight later.
 */
object Timing {

    /**
     * Where the highlight and the following are drawn (ms of audio): the predicted position, a little ahead (the eye
     * flow's lead), moved by the correction: the offset, minus any pretend extra delay (developer earphones), which is
     * what an offset "Later" corrects.
     */
    fun displayAt(predictedMs: Long, leadMs: Long, correctionMs: Float): Long = predictedMs + leadMs - correctionMs.toLong()

    /** "+40 MS", "0 MS", "−120 MS" (the value shown in the Aa panel, in mono capitals). */
    fun label(offsetMs: Int): String = when {
        offsetMs > 0 -> "+$offsetMs MS"
        offsetMs < 0 -> "−${-offsetMs} MS"
        else -> "0 MS"
    }
}

/** Which earphone profile an output uses (Step 36): its key in the database and the name shown. */
data class ProfileRef(val key: String, val name: String)

/**
 * Earphone profiles (Step 36): one Timing value per audio output. The speaker and wired earphones (USB counts as wired)
 * have one each; every Bluetooth device has its own, found again by its address when it reconnects. When Android
 * hides the address (no "Nearby devices" permission) all Bluetooth devices share one "Bluetooth" profile.
 */
object Profiles {
    const val SPEAKER = "speaker"
    const val WIRED = "wired"
    const val BLUETOOTH = "bluetooth"
    private const val BT_PREFIX = "bt:"

    /** The speaker and wired profiles are always there and can't be removed. */
    val FIXED = setOf(SPEAKER, WIRED)

    /** True when Android hides (or doesn't give) a Bluetooth address, so earphones can't be told apart. */
    fun hidden(address: String?): Boolean = address.isNullOrBlank() || address.startsWith("XX:")

    /**
     * The profile [output] uses, given the [saved] profiles (key → name). LE Audio earbuds may show either bud's
     * address: with no profile for this address, a single Bluetooth profile with the same name is the same earphones.
     */
    fun refFor(output: AudioOutput, saved: Map<String, String?>): ProfileRef = when (output.kind) {
        AudioOutput.Kind.SPEAKER -> ProfileRef(SPEAKER, "Phone speaker")
        AudioOutput.Kind.WIRED, AudioOutput.Kind.USB -> ProfileRef(WIRED, "Wired")
        AudioOutput.Kind.BLUETOOTH -> {
            val address = output.address
            if (hidden(address)) ProfileRef(BLUETOOTH, "Bluetooth")
            else {
                val name = output.name?.takeIf { it.isNotBlank() } ?: "Bluetooth device"
                val key = BT_PREFIX + address!!.uppercase()
                if (key in saved) ProfileRef(key, name)
                else saved.entries.filter { it.key.startsWith(BT_PREFIX) && it.value.equals(name, ignoreCase = true) }
                    .singleOrNull()?.let { ProfileRef(it.key, name) } ?: ProfileRef(key, name)
            }
        }
    }
}

/** Developer switches (debug builds; in memory only, off after a restart). */
object DevSettings {
    /** Pretend Bluetooth earphones (Step 36): their name, a made-up address, and how late their sound "arrives". */
    enum class SimBuds(val label: String, val address: String, val extraDelayMs: Int) {
        A("Sim Buds A", "5E:ED:00:00:00:0A", 200),
        B("Sim Buds B", "5E:ED:00:00:00:0B", 120),
    }

    private val _simBuds = MutableStateFlow<SimBuds?>(null)

    /** The pretend earphones connected now (null: none). The audio output monitor treats them as the real output. */
    val simBuds: StateFlow<SimBuds?> = _simBuds.asStateFlow()

    fun connect(buds: SimBuds?) {
        _simBuds.value = buds
        android.util.Log.i("Timing", buds?.let { "Pretend earphones connected: ${it.label} (sound ${it.extraDelayMs} ms late)" } ?: "Pretend earphones disconnected")
    }
}
