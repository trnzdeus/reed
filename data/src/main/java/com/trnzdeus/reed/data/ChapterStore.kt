package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.AudioChapterDao
import com.trnzdeus.reed.data.db.AudioChapterEntity
import com.trnzdeus.reed.epub.SentenceId

/**
 * One chapter of a book's audio, as saved. Times are whole-book audio time (ms).
 * @param audioTitle the audio's own name ("1", "Opening Credits")
 * @param epubChapter the EPUB chapter (spine index) it reads; null = audio only (credits, intro)
 * @param epubTitle that chapter's name in the book's table of contents ("Chapter One")
 * @param epubEnd the page (spine index) where the next table-of-contents entry starts, i.e. the first page this chapter
 *   no longer reads; null = not known (matched before finder version 4) or audio only
 * @param startFound false while [startMs] is only a guess (one audio file without markers, Step 39)
 * @param startSentence Step 41e: where in [epubChapter] its text starts (a chapter can start inside a file)
 * @param endSentence Step 41e: where in [epubEnd] the next text starts; null = at that file's start
 */
data class BookChapter(
    val audioTitle: String?,
    val startMs: Long,
    val endMs: Long,
    val epubChapter: Int? = null,
    val epubTitle: String? = null,
    val epubEnd: Int? = null,
    val startFound: Boolean = true,
    val startSentence: Int = 0,
    val endSentence: Int? = null,
) {
    val isAudioOnly: Boolean get() = epubChapter == null

    /** The text it reads (Step 41e); null = audio only. */
    val text: TextRange?
        get() = epubChapter?.let { TextRange(SentenceId(it, startSentence), epubEnd?.let { e -> SentenceId(e, endSentence ?: 0) }) }
}

/** Saves and loads the chapters the chapter finder found for each book. */
class ChapterStore internal constructor(private val dao: AudioChapterDao) {

    /**
     * The saved chapters, or null if they were never looked for with this [finderVersion] (then look again).
     * An empty list = looked, and the easy methods found none.
     */
    suspend fun chapters(bookId: String, finderVersion: Int): List<BookChapter>? {
        if (dao.version(bookId) != finderVersion) return null
        return dao.forBook(bookId).map { BookChapter(it.title, it.startMs, it.endMs, it.epubChapter, it.epubTitle, it.epubEnd, it.startFound, it.startSentence, it.endSentence) }
    }

    /** Saves new times for the book's chapters ([chapters] in order, as before): as chapter breaks are found (Step 39). */
    suspend fun updateTimes(bookId: String, chapters: List<BookChapter>) =
        dao.updateAllTimes(bookId, chapters.map { Triple(it.startMs, it.endMs, it.startFound) })

    suspend fun save(bookId: String, finderVersion: Int, chapters: List<BookChapter>) = dao.replace(
        bookId,
        finderVersion,
        chapters.mapIndexed { i, c -> AudioChapterEntity(bookId, i, c.audioTitle, c.startMs, c.endMs, c.epubChapter, c.epubTitle, c.epubEnd, c.startFound, c.startSentence, c.endSentence) },
    )
}
