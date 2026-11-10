package com.trnzdeus.reed.dev

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.sync.AppSyncSource
import kotlinx.coroutines.launch

/**
 * Debug builds only (Step 30): times syncing one audio chapter WITHOUT saving anything, so chapters can be measured
 * before and after a speed-up without touching a book's sync map or bookmark. Results go to logcat, tag ChapterSyncer.
 *
 *   adb shell am broadcast -n com.trnzdeus.reed/.dev.TimeSyncReceiver --es book <bookId> --ei chapter <audio chapter>
 *
 * Add `--ez ahead true` to time it the way chapters prepared ahead are synced (low-priority threads, two decoders):
 * also a way to put the same load on the phone as background syncing, e.g. to check playback stays smooth meanwhile.
 */
class TimeSyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val bookId = intent.getStringExtra("book") ?: return
        val chapter = intent.getIntExtra("chapter", -1).takeIf { it >= 0 } ?: return
        val app = context.applicationContext as ReedApplication
        // Not goAsync(): a long chapter takes longer than a broadcast may last; the app's own scope carries it
        app.appScope.launch {
            try {
                val ahead = intent.getBooleanExtra("ahead", false)
                val timings = if (ahead) {
                    app.chapterSyncer.timeDryRun(
                        bookId, chapter, AppSyncSource.background, AppSyncSource.background, AppSyncSource.AHEAD_DECODERS,
                        label = "Dry run (as prepared ahead)",
                    )
                } else {
                    app.chapterSyncer.timeDryRun(bookId, chapter)
                }
                if (timings == null) Log.w("ChapterSyncer", "Dry run: chapter $chapter has no text to time")
            } catch (e: Exception) {
                Log.w("ChapterSyncer", "Dry run of chapter $chapter failed", e)
            }
        }
    }
}
