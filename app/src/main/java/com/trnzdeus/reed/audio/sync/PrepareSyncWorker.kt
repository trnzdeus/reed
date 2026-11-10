package com.trnzdeus.reed.audio.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import androidx.work.WorkerParameters
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.data.PrepareSettings
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * The background work that prepares chapters ahead (Step 30), with WorkManager: Android runs it when its constraints
 * hold (Step 31: the battery switches), keeps it going after Reed is closed, and starts it again later if it had to stop.
 * It only lends [SyncQueue] its time: the queue decides the order and saves every chapter as soon as it's done.
 */
class PrepareSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val queue = (applicationContext as ReedApplication).syncQueue
        Log.i(TAG, "Background sync started")
        val done = try {
            queue.prepareAhead()
        } finally {
            if (isStopped) Log.i(TAG, "Background sync paused by Android (it will carry on later)")
        }
        return if (done) {
            Log.i(TAG, "Background sync: nothing left")
            Result.success()
        } else {
            // Below 20% (WorkManager's own "battery not low" is lower): look again later
            Log.i(TAG, "Background sync waits for the battery switches; trying again later")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "PrepareSyncWorker"
        const val NAME = "prepare-sync"
        /** When the battery rule holds it back: look again after this long. */
        private const val RETRY_MINUTES = 15L

        /**
         * Asks Android to run the background preparing (after an import, when Reed starts, when a book opens, after
         * "Prepare…" or "Re-sync"). If it's running already, it's left alone (it picks up new chapters by itself). If it's
         * only waiting (for its constraints, or to "try again later" after the 20% rule held it back), it's replaced by a
         * fresh one: WorkManager never runs a waiting job before its time, so otherwise what you just asked for could wait
         * up to 15 minutes. [replace] = the battery switches changed: start it again even if running (new constraints).
         */
        fun schedule(context: Context, replace: Boolean = false) {
            val app = context.applicationContext as ReedApplication
            app.appScope.launch {
                val settings = runCatching { app.settingsRepository.preparingNow() }.getOrDefault(PrepareSettings())
                val work = WorkManager.getInstance(app)
                val running = runCatching {
                    work.getWorkInfosForUniqueWorkFlow(NAME).first().any { it.state == WorkInfo.State.RUNNING }
                }.getOrDefault(false)
                work.enqueueUniqueWork(
                    NAME,
                    if (running && !replace) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
                    request(settings),
                )
            }
        }

        /**
         * A WorkManager "constraint" is a condition Android checks before (and while) running the work. "Only while
         * charging" → requires charging; "Pause below 20%" → requires battery not low (Android's own level, ~15%; Reed
         * checks 20% itself before every chapter).
         */
        private fun request(settings: PrepareSettings) = OneTimeWorkRequestBuilder<PrepareSyncWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiresCharging(settings.onlyWhileCharging)
                    .setRequiresBatteryNotLow(settings.pauseBelow20)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_MINUTES, TimeUnit.MINUTES)
            .build()
    }
}
