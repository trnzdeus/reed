package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.OutputProfileDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/** One earphone profile: its key, the name shown, its Timing offset (ms) and when it was last used (0 = never). */
data class OutputProfile(val key: String, val name: String?, val offsetMs: Int, val lastUsedAt: Long)

/**
 * The earphone profiles (Step 36; Step 35: per kind of output): one Timing offset per audio output. An output with no
 * profile is 0 (the phone speaker and wired earphones start there, and so does every new Bluetooth device). Only the
 * highlight and the following use them: never the sync map or any saved place.
 */
class TimingStore internal constructor(private val dao: OutputProfileDao, private val now: () -> Long = System::currentTimeMillis) {

    /** Every saved profile. */
    fun profiles(): Flow<List<OutputProfile>> =
        dao.observe().map { rows -> rows.map { OutputProfile(it.key, it.name, it.offsetMs, it.lastUsedAt) } }

    /** Saves the offset for output [key] (named [name]), kept within ±[MAX_MS] and to whole [STEP_MS] steps. */
    suspend fun save(key: String, name: String?, offsetMs: Int) = dao.saveOffset(key, name, clamp(offsetMs))

    /** Notes that output [key] is in use now ("LAST USED" in Settings; which output was used last). */
    suspend fun markUsed(key: String, name: String?) = dao.markUsed(key, name, now())

    /** Forgets a profile: that output starts from 0 again next time. [FIXED] ones (speaker, wired) can't be removed. */
    suspend fun remove(key: String) {
        if (key !in FIXED) dao.delete(key)
    }

    companion object {
        const val MAX_MS = 400
        const val STEP_MS = 10

        /** The phone speaker's and wired earphones' profiles: always listed, never removed. */
        val FIXED = setOf("speaker", "wired")

        fun clamp(ms: Int): Int = ((ms.coerceIn(-MAX_MS, MAX_MS) / STEP_MS.toFloat()).roundToInt() * STEP_MS)
    }
}
