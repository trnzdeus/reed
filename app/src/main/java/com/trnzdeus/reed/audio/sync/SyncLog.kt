package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.data.SyncLogEvent
import com.trnzdeus.reed.data.SyncLogKind

/**
 * W10: the detailed sync log, reachable from anywhere in the app (set up by ReedApplication). Writes only for books whose
 * detailed logging is on; numbers only ([SyncLogEvent] has no place for text). Never blocks the caller.
 */
object SyncLog {
    @Volatile var sink: ((String, SyncLogEvent) -> Unit)? = null

    fun record(bookId: String?, kind: SyncLogKind, vararg values: Pair<String, Number?>) {
        val s = sink ?: return
        if (bookId == null) return
        runCatching { s(bookId, SyncLogEvent.of(kind, *values)) }
    }

    /** Sync states as numbers (the log's "status" entries). */
    const val PREPARING = 1
    const val SYNCED = 2
    const val UNSURE = 3
    const val GUESS = 4
    const val FAILED = 5

    /** Jump sources as numbers. */
    const val FROM_CHAPTERS = 1
    const val FROM_BOOKMARK = 2
    const val FROM_HIGHLIGHT = 3
    const val FROM_MENTION = 4
    const val FROM_PLAY_HERE = 5
    const val FROM_REPORT = 6
}
