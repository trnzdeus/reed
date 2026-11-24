package com.trnzdeus.reed.dev

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Debug
import android.util.Log
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.speech.ModelSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * Debug builds only (Step 48): opens the speech model, runs it on four 15 s pieces of quiet noise (like a word pass),
 * closes it, and logs the memory before, while open and after closing. Touches no book (nothing is read or saved), so
 * memory can be measured before → after a change without moving anyone's place. Results in logcat, tag SpeechMemory.
 *
 *   adb shell am broadcast -n com.trnzdeus.reed/.dev.SpeechMemoryReceiver
 */
class SpeechMemoryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as ReedApplication
        app.appScope.launch(Dispatchers.Default) {
            try {
                Log.i(TAG, "before: ${mem()}")
                val noise = FloatArray(15 * ModelSpeech.RATE) { (Random.nextFloat() - 0.5f) * 0.01f }
                ModelSpeech(context.assets).open().use { s ->
                    s.scores(noise) // the first run warms up
                    val t0 = android.os.SystemClock.elapsedRealtime()
                    repeat(3) { s.scores(noise) }
                    Log.i(TAG, "open, after 4 pieces: ${mem()}; 3 pieces in ${android.os.SystemClock.elapsedRealtime() - t0} ms")
                }
                Log.i(TAG, "closed: ${mem()}")
            } catch (e: Exception) {
                Log.w(TAG, "failed", e)
            }
        }
    }

    private fun mem(): String {
        val info = Debug.MemoryInfo().also(Debug::getMemoryInfo)
        return "PSS ${info.totalPss / 1024} MB, native heap ${Debug.getNativeHeapAllocatedSize() / (1 shl 20)} MB allocated " +
            "(${Debug.getNativeHeapSize() / (1 shl 20)} MB held)"
    }

    private companion object { const val TAG = "SpeechMemory" }
}
