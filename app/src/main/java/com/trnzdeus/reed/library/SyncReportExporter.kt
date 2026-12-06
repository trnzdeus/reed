package com.trnzdeus.reed.library

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.trnzdeus.reed.data.SyncLogRules
import com.trnzdeus.reed.data.SyncReportExport
import com.trnzdeus.reed.data.SyncReportStatus
import com.trnzdeus.reed.data.SyncReports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.time.LocalDate

/**
 * W10 "Export reports": one zip (SyncReportExport) to the phone's Downloads. Android 10+: straight into Downloads through
 * MediaStore (no permission). Android 8–9: the caller opens Android's own Save picker and passes its [Uri] (no storage
 * permission added). After a good export every report not fixed on the phone is EXPORTED.
 */
class SyncReportExporter(private val context: Context, private val reports: SyncReports) {

    fun fileName(): String = SyncLogRules.exportName(LocalDate.now().toString())

    /** Android 10+: writes to Downloads. Returns the file name, or null if it failed. */
    suspend fun exportToDownloads(): String? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext null
        val name = fileName()
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { write(it) } ?: error("no output stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            markExported()
            name
        } catch (e: Exception) {
            Log.w(TAG, "Export failed", e)
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    /** Android 8–9: writes to the file the Save picker made. Returns its name (or [fileName]) or null if it failed. */
    suspend fun exportTo(uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(uri)?.use { write(it) } ?: error("no output stream")
            markExported()
            uri.lastPathSegment?.substringAfterLast('/') ?: fileName()
        } catch (e: Exception) {
            Log.w(TAG, "Export failed", e)
            null
        }
    }

    /** The zip's bytes (for tests, too). */
    suspend fun write(out: OutputStream) {
        val all = reports.allReports()
        val logs = all.map { it.bookId }.distinct().associateWith { reports.log(it) }
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        @Suppress("DEPRECATION")
        val about = SyncReportExport.About(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}", android = Build.VERSION.RELEASE, sdk = Build.VERSION.SDK_INT,
            reedVersion = version?.versionName.orEmpty(),
            reedCode = if (Build.VERSION.SDK_INT >= 28) version?.longVersionCode ?: 0 else version?.versionCode?.toLong() ?: 0,
            createdAt = System.currentTimeMillis(),
        )
        SyncReportExport.write(out, about, all, logs)
        Log.i(TAG, "Exported ${all.size} reports, ${logs.values.sumOf { it.size }} log entries")
    }

    private suspend fun markExported() {
        for (r in reports.allReports()) {
            val next = SyncLogRules.statusAfterExport(SyncReportStatus.of(r.status))
            if (next.code != r.status) reports.setStatus(r.id, next)
        }
    }

    companion object {
        private const val TAG = "SyncReports"
    }
}
