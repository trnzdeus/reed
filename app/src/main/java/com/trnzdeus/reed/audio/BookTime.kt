package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.AudioPosition

/**
 * Converts between "position in one audio file" and "position in the whole book".
 * A book can be one file (Dawnshard) or many (one per chapter); the progress bar always shows the whole book.
 *
 * @param fileDurationsMs how long each file is, in playing order (null = not known)
 */
class BookTime(private val fileDurationsMs: List<Long?>) {

    /** The whole book's length, or null if any file's length is unknown. */
    val totalMs: Long? = if (fileDurationsMs.all { it != null }) fileDurationsMs.sumOf { it!! } else null

    /** Position in the whole book = lengths of the earlier files + position in this file. */
    fun bookPosition(position: AudioPosition): Long =
        fileDurationsMs.take(position.fileIndex).sumOf { it ?: 0L } + position.positionMs

    /** The file and position inside it for a whole-book position (clamped to the book). */
    fun filePosition(bookPositionMs: Long): AudioPosition {
        var remaining = bookPositionMs.coerceAtLeast(0L)
        fileDurationsMs.forEachIndexed { index, duration ->
            val isLast = index == fileDurationsMs.lastIndex
            if (duration == null || remaining < duration || isLast) {
                return AudioPosition(index, if (isLast && duration != null) remaining.coerceAtMost(duration) else remaining)
            }
            remaining -= duration
        }
        return AudioPosition(0, 0L)
    }
}

/** "0:05", "12:34", "1:02:14": hours only when needed. */
fun formatTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}
