package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.AudioChapterDao
import com.trnzdeus.reed.data.db.AudioChapterEntity

/**
 * One chapter of a book's audio, as saved. Times are whole-book audio time (ms).
 * @param audioTitle the audio's own name ("1", "Opening Credits")
 * @param epubChapter the EPUB chapter (spine index) it reads; null = audio only (credits, intro)
 * @param epubTitle that chapter's name in the book's table of contents ("Chapter One")
 */
data class BookChapter(
    val audioTitle: String?,
    val startMs: Long,
    val endMs: Long,
    val epubChapter: Int? = null,
    val epubTitle: String? = null,
) {
    val isAudioOnly: Boolean get() = epubChapter == null
}

/** Saves and loads the chapters the chapter finder found for each book. */
class ChapterStore internal constructor(private val dao: AudioChapterDao) {

    /**
     * The saved chapters, or null if they were never looked for with this [finderVersion] (then look again).
     * An empty list = looked, and the easy methods found none.
     */
    suspend fun chapters(bookId: String, finderVersion: Int): List<BookChapter>? {
        if (dao.version(bookId) != finderVersion) return null
        return dao.forBook(bookId).map { BookChapter(it.title, it.startMs, it.endMs, it.epubChapter, it.epubTitle) }
    }

    suspend fun save(bookId: String, finderVersion: Int, chapters: List<BookChapter>) = dao.replace(
        bookId,
        finderVersion,
        chapters.mapIndexed { i, c -> AudioChapterEntity(bookId, i, c.audioTitle, c.startMs, c.endMs, c.epubChapter, c.epubTitle) },
    )
}
