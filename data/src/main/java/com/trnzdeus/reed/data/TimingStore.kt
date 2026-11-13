package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.OutputOffsetDao
import com.trnzdeus.reed.data.db.OutputOffsetEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/**
 * The Timing offsets (Step 35), one per kind of audio output. A kind never set is 0 (the phone speaker and wired
 * headphones start there). Only the highlight and the following use them: never the sync map or any saved place.
 */
class TimingStore internal constructor(private val dao: OutputOffsetDao) {

    /** Every saved offset, by output key. */
    fun offsets(): Flow<Map<String, Int>> = dao.observe().map { rows -> rows.associate { it.key to it.offsetMs } }

    /** Saves the offset for output [key], kept within ±[MAX_MS] and to whole [STEP_MS] steps. */
    suspend fun save(key: String, offsetMs: Int) = dao.save(OutputOffsetEntity(key, clamp(offsetMs)))

    companion object {
        const val MAX_MS = 400
        const val STEP_MS = 10

        fun clamp(ms: Int): Int = ((ms.coerceIn(-MAX_MS, MAX_MS) / STEP_MS.toFloat()).roundToInt() * STEP_MS)
    }
}
