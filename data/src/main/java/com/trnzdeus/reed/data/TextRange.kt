package com.trnzdeus.reed.data

import com.trnzdeus.reed.epub.SentenceId

/**
 * A stretch of the book's text: from sentence [start] (included) to sentence [end] (not included; null = the book's
 * end). Step 41e: an audio chapter reads one of these. It can be part of an EPUB file, a whole file, or run across
 * several files. Sentence IDs never change; a range just sits on top of them.
 */
data class TextRange(val start: SentenceId, val end: SentenceId?) {

    operator fun contains(id: SentenceId): Boolean = id >= start && (end == null || id < end)

    /** The last EPUB file (spine index) with sentences in the range (Int.MAX_VALUE = up to the book's end). */
    val lastPage: Int
        get() = end?.let { if (it.sentence == 0) it.chapter - 1 else it.chapter }?.coerceAtLeast(start.chapter) ?: Int.MAX_VALUE

    /** The EPUB files (spine indexes) the range touches. */
    val pages: IntRange get() = start.chapter..lastPage

    /** Starts and ends at file boundaries: what every chapter was before Step 41e. */
    val wholeFiles: Boolean get() = start.sentence == 0 && (end == null || end.sentence == 0)

    override fun toString() = "$start–${end ?: "end"}"

    companion object {
        /** Whole files [first] up to (not including) [endPage] (null = the book's end): the meaning of a range before Step 41e. */
        fun ofPages(first: Int, endPage: Int?) = TextRange(SentenceId(first, 0), endPage?.let { SentenceId(it, 0) })
    }
}
