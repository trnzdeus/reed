package com.trnzdeus.reed.archive

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.util.Log
import java.io.File

/**
 * The comic-archive helper (Step 49, Terry's change to the plan): runs in its own process, ":archive" (manifest), so
 * libarchive's C code never runs inside Reed. A crash or a hang in it ends only this process; the main process
 * ([ArchiveClient]) kills it on Cancel, after 10 s without progress or after 10 min, and then cleans up.
 *
 * It does its jobs one at a time, on its own thread (Step 50 adds PDFs: [PdfJob]), and talks through [Messenger] messages ([ArchiveProtocol]):
 * the headers pass (pictures, ComicInfo.xml) and the extraction into the folder the main process gives.
 * Reed's Application skips all its start-up in this process (ArchiveProcess.isHelper).
 */
class ArchiveService : Service() {

    private val worker = HandlerThread("archive-helper").apply { start() }
    private val messenger = Messenger(Handler(worker.looper) { msg -> handle(msg); true })

    /** Who to tell [ArchiveProtocol.BYE] (the last client that wrote). */
    @Volatile private var client: Messenger? = null

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        // W9c: tell Reed it may end the process once Android has let go of this service. Android 8.0 only lets go after
        // onDestroy has RETURNED and the main thread has reported it, so the BYE is posted to run after that; killed
        // any earlier, it counts as a crash and the helper's next start waits 1 s, 4 s, 16 s… ("looks damaged")
        val to = client
        if (to != null) Handler(Looper.getMainLooper()).post { runCatching { send(to, ArchiveProtocol.BYE, 0) } }
        worker.quitSafely()
        super.onDestroy()
    }

    private fun handle(msg: Message) {
        val reply = msg.replyTo ?: return
        client = reply
        val data = msg.data
        try {
            when (msg.what) {
                ArchiveProtocol.HELLO -> send(reply, ArchiveProtocol.HELLO, Process.myPid())
                ArchiveProtocol.LIST -> list(reply, data)
                ArchiveProtocol.EXTRACT -> extract(reply, data)
                ArchiveProtocol.PDF_COUNT -> pdfCount(reply, data)
                ArchiveProtocol.PDF_RENDER -> pdfRender(reply, data)
            }
        } catch (e: ArchiveException) {
            Log.i(TAG, "Can't read the archive (${e.problem}): ${e.message}")
            send(reply, ArchiveProtocol.FAILED, e.problem.ordinal)
        } catch (e: RemoteException) {
            Log.w(TAG, "Reed went away", e) // nobody to tell
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read the archive", e)
            send(reply, ArchiveProtocol.FAILED, ArchiveProblem.DAMAGED.ordinal)
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Out of memory reading the archive", e)
            send(reply, ArchiveProtocol.FAILED, ArchiveProblem.DAMAGED.ordinal)
        }
    }

    private fun list(reply: Messenger, data: Bundle) {
        val started = System.nanoTime()
        val path = data.getString(ArchiveProtocol.PATH) ?: throw ArchiveException(ArchiveProblem.DAMAGED, "no path")
        val extensions = data.getStringArray(ArchiveProtocol.EXTENSIONS).orEmpty().toSet()
        val listing = NativeCursor(path).use { cursor ->
            ArchiveWalk.list(cursor, extensions, onEntry = { n -> if (n % 50 == 0) send(reply, ArchiveProtocol.PROGRESS, n) })
        }
        Log.i(TAG, "Listed ${listing.pictures.size} pictures in ${(System.nanoTime() - started) / 1_000_000} ms (${NativeCursor.version()})")
        val out = Bundle().apply {
            putIntArray(ArchiveProtocol.INDICES, listing.pictures.map { it.index }.toIntArray())
            putStringArray(ArchiveProtocol.NAMES, listing.pictures.map { it.name }.toTypedArray())
            putLongArray(ArchiveProtocol.SIZES, listing.pictures.map { it.size }.toLongArray())
            putByteArray(ArchiveProtocol.COMIC_INFO, listing.comicInfo)
            putLong(ArchiveProtocol.BYTES, listing.unpackedBytes)
        }
        send(reply, ArchiveProtocol.LISTED, 0, out)
    }

    private fun extract(reply: Messenger, data: Bundle) {
        val started = System.nanoTime()
        val path = data.getString(ArchiveProtocol.PATH) ?: throw ArchiveException(ArchiveProblem.DAMAGED, "no path")
        val outDir = File(data.getString(ArchiveProtocol.OUT_DIR) ?: throw ArchiveException(ArchiveProblem.DAMAGED, "no folder"))
        val wanted = (data.getIntArray(ArchiveProtocol.INDICES) ?: IntArray(0)).toSet()
        val result = NativeCursor(path).use { cursor ->
            ArchiveWalk.extract(cursor, wanted, outDir, File(path).length(), onProgress = { done, bytes ->
                send(reply, ArchiveProtocol.PROGRESS, done, Bundle().apply { putLong(ArchiveProtocol.BYTES, bytes) })
            })
        }
        Log.i(TAG, "Unpacked ${result.written.size} pictures (${result.skipped.size} too big) in ${(System.nanoTime() - started) / 1_000_000} ms")
        send(reply, ArchiveProtocol.DONE, 0, Bundle().apply {
            putIntArray(ArchiveProtocol.INDICES, result.written.toIntArray())
            putIntArray(ArchiveProtocol.SKIPPED, result.skipped.toIntArray())
        })
    }

    /** Step 50: a PDF's page count (a password or a broken file shows here). */
    private fun pdfCount(reply: Messenger, data: Bundle) {
        val path = data.getString(ArchiveProtocol.PATH) ?: throw ArchiveException(ArchiveProblem.DAMAGED, "no path")
        val started = System.nanoTime()
        val n = PdfJob.count(path, data.getInt(ArchiveProtocol.MAX_PAGES, 2_000))
        Log.i(TAG, "PDF has $n pages (${(System.nanoTime() - started) / 1_000_000} ms)")
        send(reply, ArchiveProtocol.PDF_COUNTED, n)
    }

    /** Step 50: every page of a PDF drawn once at thumbnail size (and the cover), each page's size in points back. */
    private fun pdfRender(reply: Messenger, data: Bundle) {
        val path = data.getString(ArchiveProtocol.PATH) ?: throw ArchiveException(ArchiveProblem.DAMAGED, "no path")
        val outDir = File(data.getString(ArchiveProtocol.OUT_DIR) ?: throw ArchiveException(ArchiveProblem.DAMAGED, "no folder"))
        val started = System.nanoTime()
        val listing = PdfJob.render(path, outDir, data.getInt(ArchiveProtocol.MAX_PAGES, 2_000)) { done ->
            send(reply, ArchiveProtocol.PROGRESS, done, Bundle().apply { putLong(ArchiveProtocol.BYTES, 0L) })
        }
        val ms = (System.nanoTime() - started) / 1_000_000
        Log.i(TAG, "Drew ${listing.widths.size} PDF pages at thumbnail size in $ms ms (${ms / listing.widths.size.coerceAtLeast(1)} ms a page)")
        send(reply, ArchiveProtocol.PDF_DONE, listing.widths.size, Bundle().apply {
            putFloatArray(ArchiveProtocol.WIDTHS, listing.widths)
            putFloatArray(ArchiveProtocol.HEIGHTS, listing.heights)
        })
    }

    private fun send(to: Messenger, what: Int, arg: Int, data: Bundle? = null) {
        to.send(Message.obtain(null, what, arg, Process.myPid()).apply { if (data != null) this.data = data })
    }

    private companion object {
        const val TAG = "ComicArchive"
    }
}

/** The messages between Reed and the helper (Step 49). Every reply carries the helper's pid in arg2. */
internal object ArchiveProtocol {
    const val HELLO = 1
    const val LIST = 2
    const val EXTRACT = 3
    const val PDF_COUNT = 4
    const val PDF_RENDER = 5
    const val PROGRESS = 10
    const val LISTED = 11
    const val DONE = 12
    const val FAILED = 13
    const val PDF_COUNTED = 14
    const val PDF_DONE = 15
    const val BYE = 16 // from onDestroy: Android has unbound the helper (W9c)

    const val PATH = "path"
    const val OUT_DIR = "outDir"
    const val EXTENSIONS = "extensions"
    const val INDICES = "indices"
    const val NAMES = "names"
    const val SIZES = "sizes"
    const val SKIPPED = "skipped"
    const val COMIC_INFO = "comicInfo"
    const val BYTES = "bytes"
    const val MAX_PAGES = "maxPages"
    const val WIDTHS = "widths"
    const val HEIGHTS = "heights"
}
