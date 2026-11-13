package com.trnzdeus.reed.book

import com.trnzdeus.reed.audio.AudioOutput
import com.trnzdeus.reed.audio.Profiles
import com.trnzdeus.reed.data.OutputProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The earphone profile in use now (Steps 36–37): its [key] and [name], and its value (ms; + = later).
 * [extraDelayMs]: the developer's pretend earphones' extra delay (0 for real outputs). [lastUsedKey]: the profile used
 * last (before now), to tell when playback starts on a different output. [saved]: it has a saved profile already (a new
 * Bluetooth device doesn't, until it's first used). [bluetooth]: a Bluetooth output (one device, or the shared one).
 */
data class TimingView(
    val key: String,
    val name: String,
    val offsetMs: Int,
    val extraDelayMs: Int = 0,
    val lastUsedKey: String? = null,
    val saved: Boolean = true,
    val bluetooth: Boolean = false,
) {
    /** What moves the highlight (and the pulse): the offset, minus the pretend extra delay it has to make up for. */
    val correctionMs: Int get() = offsetMs - extraDelayMs

    companion object {
        val SPEAKER = TimingView(Profiles.SPEAKER, "Phone speaker", 0)
    }
}

/** The profile in use, from the audio output now and the saved profiles: the same for the Book screen, Library and pulse. */
fun timingViews(output: Flow<AudioOutput>, profiles: Flow<List<OutputProfile>>): Flow<TimingView> =
    combine(output, profiles) { out, saved ->
        val ref = Profiles.refFor(out, saved.associate { it.key to it.name })
        val profile = saved.firstOrNull { it.key == ref.key }
        TimingView(
            key = ref.key,
            name = ref.name,
            offsetMs = profile?.offsetMs ?: 0,
            extraDelayMs = out.extraDelayMs,
            lastUsedKey = saved.filter { it.lastUsedAt > 0 }.maxByOrNull { it.lastUsedAt }?.key,
            saved = profile != null,
            bluetooth = out.kind == AudioOutput.Kind.BLUETOOTH,
        )
    }.distinctUntilChanged()
