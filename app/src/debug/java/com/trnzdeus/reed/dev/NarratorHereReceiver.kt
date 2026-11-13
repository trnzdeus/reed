package com.trnzdeus.reed.dev

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.launch

/**
 * Debug builds only (Step 38): runs "Narrator is here" from the computer, exactly as the long-press menu does, so its
 * effect can be measured with the ear check. Results go to logcat, tag NarratorHere.
 *
 *   adb shell am broadcast -n com.trnzdeus.reed/.dev.NarratorHereReceiver --es book <bookId> --ei audio <audio chapter> \
 *       --ei chapter <spine page> --ei sentence <n> --el ms <whole-book audio ms the narrator was inside it>
 *   adb shell am broadcast -n com.trnzdeus.reed/.dev.NarratorHereReceiver --es book <bookId> --ez clear true
 */
class NarratorHereReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val bookId = intent.getStringExtra("book") ?: return
        val app = context.applicationContext as ReedApplication
        app.appScope.launch {
            try {
                if (intent.getBooleanExtra("clear", false)) {
                    app.narratorHere.clearAll(bookId)
                    return@launch
                }
                val result = app.narratorHere.apply(
                    bookId,
                    intent.getIntExtra("audio", -1),
                    SentenceId(intent.getIntExtra("chapter", -1), intent.getIntExtra("sentence", -1)),
                    intent.getLongExtra("ms", -1),
                )
                Log.i("NarratorHere", "From the computer: $result")
            } catch (e: Exception) {
                Log.w("NarratorHere", "Couldn't apply the correction", e)
            }
        }
    }
}
