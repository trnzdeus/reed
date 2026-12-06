package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.SyncLogEntity
import com.trnzdeus.reed.data.db.SyncLoggingEntity
import com.trnzdeus.reed.data.db.SyncReportDao
import com.trnzdeus.reed.data.db.SyncReportEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * W10: sync problem reports and the per-book detailed sync log (docs/plan-sync-reports.md). Reports stay until the reader
 * deletes them. The log records only for books whose switch is on (14 days at most, off when its report is marked
 * fixed), numbers only ([SyncLogEvent]), at most [capBytes] per book (the oldest entries dropped first).
 */
class SyncReports(
    private val dao: SyncReportDao,
    private val scope: CoroutineScope,
    private val capBytes: Long = SyncLogRules.CAP_BYTES,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    /** bookId → logging switch end (null = not loaded yet). */
    private var switches: MutableMap<String, Long>? = null

    /** bookId → the log's size, as far as we know (loaded from the database on the first write). */
    private val sizes = HashMap<String, Long>()

    val reports: Flow<List<SyncReportEntity>> get() = dao.observeReports()

    val logging: Flow<List<SyncLoggingEntity>> get() = dao.observeLogging()

    suspend fun allReports(): List<SyncReportEntity> = dao.reports()

    suspend fun report(id: Long): SyncReportEntity? = dao.report(id)

    /** Saves a new report and turns detailed logging on for its book (14 days). Returns the report's id. */
    suspend fun create(report: SyncReportEntity): Long {
        val id = dao.insertReport(report.copy(id = 0))
        setLogging(report.bookId, on = true, reportId = id)
        return id
    }

    suspend fun update(report: SyncReportEntity) = dao.upsertReport(report.copy(updatedAt = now()))

    /** Changes a report's status; FIXED turns its book's logging off when this report turned it on. */
    suspend fun setStatus(id: Long, status: SyncReportStatus) {
        val r = dao.report(id) ?: return
        dao.upsertReport(r.copy(status = status.code, updatedAt = now()))
        if (status == SyncReportStatus.FIXED && dao.logging(r.bookId)?.reportId == id) setLogging(r.bookId, on = false)
    }

    /** Deletes a report (the caller keeps the row for Undo: [restore]). Its book's log stays while logging is on. */
    suspend fun delete(id: Long): SyncReportEntity? {
        val r = dao.report(id) ?: return null
        dao.deleteReport(id)
        return r
    }

    suspend fun restore(report: SyncReportEntity) = dao.upsertReport(report)

    /** Is detailed logging on for [bookId] now? (An ended switch is removed here.) */
    suspend fun isLogging(bookId: String): Boolean = mutex.withLock { untilLocked(bookId) != null }

    /** The switch's end time, or null when off. */
    suspend fun loggingUntil(bookId: String): Long? = mutex.withLock { untilLocked(bookId) }

    /** Turns a book's detailed logging on (for 14 days from now) or off. Turning it on keeps the log so far. */
    suspend fun setLogging(bookId: String, on: Boolean, reportId: Long? = null) {
        mutex.withLock {
            val map = loadedLocked()
            if (on) {
                val t = now()
                val row = SyncLoggingEntity(bookId, startedAt = t, untilMs = t + SyncLogRules.LOGGING_MS, reportId = reportId)
                try {
                    dao.setLogging(row)
                    map[bookId] = row.untilMs
                } catch (e: android.database.sqlite.SQLiteConstraintException) {
                    // the book is gone (a report of a removed book): nothing to log
                }
            } else {
                dao.stopLogging(bookId)
                map.remove(bookId)
            }
        }
        if (on) write(bookId, SyncLogEvent.of(SyncLogKind.LOGGING, "on" to 1, "report" to reportId))
    }

    /** Records [event] for [bookId] if its detailed logging is on; in the background, never blocking the caller. */
    fun record(bookId: String, event: SyncLogEvent) {
        scope.launch { runCatching { write(bookId, event) } }
    }

    /** As [record], but waits until written (tests). Returns false when logging is off for the book. */
    suspend fun write(bookId: String, event: SyncLogEvent): Boolean = mutex.withLock {
        if (untilLocked(bookId) == null) return@withLock false
        val data = event.encode()
        val bytes = SyncLogRules.entryBytes(event.kind.code, data)
        dao.insertLog(SyncLogEntity(bookId = bookId, atMs = now(), kind = event.kind.code, data = data, bytes = bytes))
        val known = sizes[bookId]
        val size = if (known != null) known + bytes else dao.logSize(bookId).bytes // the first write: count what's there
        sizes[bookId] = size
        if (size > capBytes) trimLocked(bookId, size)
        true
    }

    private suspend fun trimLocked(bookId: String, size: Long) {
        var total = size
        while (total > (capBytes * SyncLogRules.TRIM_TO).toLong()) {
            val oldest = dao.oldestLog(bookId, 2000)
            if (oldest.isEmpty()) break
            val upTo = SyncLogRules.trimUpTo(oldest.map { it.id to it.bytes }, total, capBytes) ?: break
            dao.deleteLogUpTo(bookId, upTo)
            total = dao.logSize(bookId).bytes
        }
        sizes[bookId] = total
    }

    suspend fun log(bookId: String): List<SyncLogEntity> = dao.log(bookId)

    suspend fun logSizeBytes(bookId: String): Long = dao.logSize(bookId).bytes

    suspend fun deleteLog(bookId: String) = mutex.withLock { dao.deleteLog(bookId); sizes.remove(bookId) }

    private suspend fun loadedLocked(): MutableMap<String, Long> =
        switches ?: dao.loggingAll().associate { it.bookId to it.untilMs }.toMutableMap().also { switches = it }

    private suspend fun untilLocked(bookId: String): Long? {
        val map = loadedLocked()
        val until = map[bookId] ?: return null
        if (SyncLogRules.isOn(until, now())) return until
        dao.stopLogging(bookId) // 14 days are over: off by itself
        map.remove(bookId)
        return null
    }
}
