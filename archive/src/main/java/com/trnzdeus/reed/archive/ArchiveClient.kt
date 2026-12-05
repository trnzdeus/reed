package com.trnzdeus.reed.archive

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Reed's side of the comic-archive helper (Step 49): starts [ArchiveService] in its ":archive" process for one job,
 * waits for its answers and ends it afterwards. Its time limits are real because the helper can always be killed:
 * - no message for [stallMs] (10 s) → the helper is killed → [ArchiveProblem.DAMAGED];
 * - a whole job longer than [jobMs] (10 min) → the same;
 * - Cancel (the coroutine is cancelled) → the helper is killed at once;
 * - the helper dies by itself (a crash in libarchive, or Android ends it) → [ArchiveProblem.DAMAGED].
 * The caller (ComicImporter) then deletes the half-written files as before.
 */
class ArchiveClient(
    context: Context,
    private val stallMs: Long = 10_000,
    private val jobMs: Long = 10 * 60_000,
) {
    private val app = context.applicationContext

    /** The headers pass of [archive]: its pictures (by [extensions], lower case) and ComicInfo.xml. */
    suspend fun list(archive: File, extensions: Set<String>, onProgress: (Int) -> Unit = {}): ArchiveListing =
        session { send ->
            send(ArchiveProtocol.LIST, Bundle().apply {
                putString(ArchiveProtocol.PATH, archive.path)
                putStringArray(ArchiveProtocol.EXTENSIONS, extensions.toTypedArray())
            })
            while (true) {
                val reply = receive()
                when (reply.what) {
                    ArchiveProtocol.PROGRESS -> onProgress(reply.arg1)
                    ArchiveProtocol.LISTED -> {
                        val d = reply.data
                        val indices = d.getIntArray(ArchiveProtocol.INDICES) ?: IntArray(0)
                        val names = d.getStringArray(ArchiveProtocol.NAMES) ?: emptyArray()
                        val sizes = d.getLongArray(ArchiveProtocol.SIZES) ?: LongArray(0)
                        val pictures = indices.indices.map { ListedEntry(indices[it], names[it], sizes[it]) }
                        return@session ArchiveListing(pictures, d.getByteArray(ArchiveProtocol.COMIC_INFO), d.getLong(ArchiveProtocol.BYTES))
                    }
                    else -> failed(reply)
                }
            }
            @Suppress("UNREACHABLE_CODE") error("unreachable")
        }

    /**
     * Unpacks the entries numbered [wanted] of [archive] into [outDir] (as [ArchiveWalk.rawName]); [onProgress] gets
     * (pictures done, bytes written).
     */
    suspend fun extract(archive: File, outDir: File, wanted: IntArray, onProgress: (Int, Long) -> Unit = { _, _ -> }): ExtractResult =
        session { send ->
            send(ArchiveProtocol.EXTRACT, Bundle().apply {
                putString(ArchiveProtocol.PATH, archive.path)
                putString(ArchiveProtocol.OUT_DIR, outDir.path)
                putIntArray(ArchiveProtocol.INDICES, wanted)
            })
            while (true) {
                val reply = receive()
                when (reply.what) {
                    ArchiveProtocol.PROGRESS -> onProgress(reply.arg1, reply.data.getLong(ArchiveProtocol.BYTES))
                    ArchiveProtocol.DONE -> return@session ExtractResult(
                        reply.data.getIntArray(ArchiveProtocol.INDICES)?.toList().orEmpty(),
                        reply.data.getIntArray(ArchiveProtocol.SKIPPED)?.toList().orEmpty(),
                    )
                    else -> failed(reply)
                }
            }
            @Suppress("UNREACHABLE_CODE") error("unreachable")
        }

    /** Step 50: how many pages the PDF [pdf] has (a password → [ArchiveProblem.PROTECTED]). */
    suspend fun pdfPages(pdf: File, maxPages: Int): Int = session { send ->
        send(ArchiveProtocol.PDF_COUNT, Bundle().apply {
            putString(ArchiveProtocol.PATH, pdf.path)
            putInt(ArchiveProtocol.MAX_PAGES, maxPages)
        })
        val reply = receive()
        if (reply.what == ArchiveProtocol.PDF_COUNTED) reply.arg1 else failed(reply)
    }

    /**
     * Step 50: draws every page of [pdf] once at thumbnail size into [outDir] (PdfJob's "0001.jpg"… and "cover.jpg");
     * [onProgress] gets the pages done. Each page's size in points comes back.
     */
    suspend fun pdfRender(pdf: File, outDir: File, maxPages: Int, onProgress: (Int) -> Unit = {}): PdfListing = session { send ->
        send(ArchiveProtocol.PDF_RENDER, Bundle().apply {
            putString(ArchiveProtocol.PATH, pdf.path)
            putString(ArchiveProtocol.OUT_DIR, outDir.path)
            putInt(ArchiveProtocol.MAX_PAGES, maxPages)
        })
        while (true) {
            val reply = receive()
            when (reply.what) {
                ArchiveProtocol.PROGRESS -> onProgress(reply.arg1)
                ArchiveProtocol.PDF_DONE -> return@session PdfListing(
                    reply.data.getFloatArray(ArchiveProtocol.WIDTHS) ?: FloatArray(0),
                    reply.data.getFloatArray(ArchiveProtocol.HEIGHTS) ?: FloatArray(0),
                )
                else -> failed(reply)
            }
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    /** A reply copied out of its [Message] (Android reuses Message objects once they're handled). */
    private class Reply(val what: Int, val arg1: Int, val pid: Int, val data: Bundle)

    private class Session(private val replies: Channel<Reply>, private val stallMs: Long) {
        suspend fun receive(): Reply = try {
            withTimeout(stallMs) { replies.receive() }
        } catch (e: TimeoutCancellationException) {
            throw ArchiveException(ArchiveProblem.DAMAGED, "The helper stopped answering for ${stallMs / 1000} s")
        } catch (e: kotlinx.coroutines.channels.ClosedReceiveChannelException) {
            throw ArchiveException(ArchiveProblem.DAMAGED, "The helper ended")
        }

        fun failed(reply: Reply): Nothing {
            val problem = ArchiveProblem.entries.getOrElse(reply.arg1) { ArchiveProblem.DAMAGED }
            throw ArchiveException(if (reply.what == ArchiveProtocol.FAILED) problem else ArchiveProblem.DAMAGED, "The helper said $problem")
        }
    }

    /** Starts the helper, runs [job] with it and always ends it (killed, so it frees its memory and can't keep working). */
    private suspend fun <T> session(job: suspend Session.(send: (Int, Bundle) -> Unit) -> T): T {
        val thread = HandlerThread("archive-client").apply { start() }
        val replies = Channel<Reply>(Channel.UNLIMITED)
        val replyTo = Messenger(Handler(thread.looper) { msg ->
            replies.trySend(Reply(msg.what, msg.arg1, msg.arg2, msg.data ?: Bundle()))
            true
        })
        val connected = CompletableDeferred<Messenger>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder) {
                connected.complete(Messenger(service))
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                Log.w(TAG, "The comic helper ended by itself")
                replies.close()
                connected.completeExceptionally(ArchiveException(ArchiveProblem.DAMAGED, "The helper ended"))
            }

            override fun onBindingDied(name: ComponentName?) = onServiceDisconnected(name)
            override fun onNullBinding(name: ComponentName?) = onServiceDisconnected(name)
        }
        var pid = 0
        var bound = false
        try {
            bound = app.bindService(Intent(app, ArchiveService::class.java), connection, Context.BIND_AUTO_CREATE)
            if (!bound) throw ArchiveException(ArchiveProblem.DAMAGED, "Couldn't start the helper")
            val helper = try {
                withTimeout(stallMs) { connected.await() }
            } catch (e: TimeoutCancellationException) {
                throw ArchiveException(ArchiveProblem.DAMAGED, "The helper didn't start")
            }
            val send: (Int, Bundle) -> Unit = { what, data ->
                helper.send(Message.obtain(null, what).apply { this.data = data; this.replyTo = replyTo })
            }
            val session = Session(replies, stallMs)
            send(ArchiveProtocol.HELLO, Bundle())
            pid = session.receive().takeIf { it.what == ArchiveProtocol.HELLO }?.arg1
                ?: throw ArchiveException(ArchiveProblem.DAMAGED, "The helper didn't say hello")
            return try {
                withTimeout(jobMs) { session.job(send) }
            } catch (e: TimeoutCancellationException) {
                throw ArchiveException(ArchiveProblem.DAMAGED, "The helper took longer than ${jobMs / 60_000} min")
            }
        } catch (e: android.os.RemoteException) {
            throw ArchiveException(ArchiveProblem.DAMAGED, "The helper ended")
        } finally {
            // unbind first (so Android doesn't start it again), then end it: on success, error, timeout and Cancel
            if (bound) runCatching { app.unbindService(connection) }
            if (pid <= 0) pid = helperPid() // never said hello: find it by its process name
            if (pid > 0 && pid != Process.myPid()) {
                // W9c: wait (≤ 1 s) for the helper's BYE, i.e. until Android has really let go of it. Killed before that,
                // Android 8.0 counts a crash and delays the next start (1 s, 4 s, 16 s…), which then looks "damaged".
                // A frozen or dead helper never says it: killed after the second, as before.
                if (bound) withContext(NonCancellable) {
                    withTimeoutOrNull(BYE_WAIT_MS) {
                        try { while (replies.receive().what != ArchiveProtocol.BYE) Unit } catch (e: ClosedReceiveChannelException) { Unit }
                    }
                }
                Process.killProcess(pid)
                // ...and wait (≤ 2 s) until Android has seen it die: a next job bound sooner is put into the dying
                // process, which Android 8.0 also counts as a crash (DeadObjectException in scheduleCreateService)
                withContext(NonCancellable) {
                    withTimeoutOrNull(GONE_WAIT_MS) { while (helperPid() == pid) delay(10) }
                }
            }
            replies.close()
            thread.quitSafely()
        }
    }

    private fun helperPid(): Int = runCatching {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        am.runningAppProcesses?.firstOrNull { it.processName == app.packageName + ArchiveProcess.SUFFIX }?.pid ?: 0
    }.getOrDefault(0)

    private companion object {
        const val TAG = "ComicArchive"
        const val BYE_WAIT_MS = 1_000L
        const val GONE_WAIT_MS = 2_000L
    }
}
