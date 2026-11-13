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

    /** Which saved offset an output uses: one per kind for now (Step 36 makes it per earphone). */
    fun keyOf(kind: AudioOutput.Kind): String = when (kind) {
        AudioOutput.Kind.SPEAKER -> "speaker"
        AudioOutput.Kind.WIRED, AudioOutput.Kind.USB -> "wired"
        AudioOutput.Kind.BLUETOOTH -> "bluetooth"
    }

    /**
     * Where the highlight and the following are drawn (ms of audio): the predicted position, a little ahead (the eye
     * flow's lead), moved by the offset. [simulatedDelayMs] (developer switch) pretends the sound reaches the ears that
     * much later than Android thinks, which is what an offset "Later" corrects.
     */
    fun displayAt(predictedMs: Long, leadMs: Long, offsetMs: Float, simulatedDelayMs: Int = 0): Long =
        predictedMs + leadMs + simulatedDelayMs - offsetMs.toLong()

    /** "+40 MS", "0 MS", "−120 MS" (the value shown in the Aa panel, in mono capitals). */
    fun label(offsetMs: Int): String = when {
        offsetMs > 0 -> "+$offsetMs MS"
        offsetMs < 0 -> "−${-offsetMs} MS"
        else -> "0 MS"
    }
}

/** Developer switches (debug builds; in memory only, off after a restart). */
object DevSettings {
    private val _simulateBluetooth = MutableStateFlow(false)

    /** Pretend the output is Bluetooth earphones whose sound reaches the ears [SIMULATED_DELAY_MS] late (Step 35). */
    val simulateBluetooth: StateFlow<Boolean> = _simulateBluetooth.asStateFlow()

    fun setSimulateBluetooth(on: Boolean) {
        _simulateBluetooth.value = on
        android.util.Log.i("Timing", "Simulated Bluetooth (sound ${SIMULATED_DELAY_MS} ms late): ${if (on) "on" else "off"}")
    }

    const val SIMULATED_DELAY_MS = 200
}
