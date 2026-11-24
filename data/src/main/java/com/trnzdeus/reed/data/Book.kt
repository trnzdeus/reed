package com.trnzdeus.reed.data

import com.trnzdeus.reed.epub.SentenceId

/**
 * How Reed prepares (syncs) a book's chapters (Step 31). In both, the chapter you're reading and the next one while
 * listening are always prepared straight away.
 * [AUTOMATIC]: the whole book, in the background, from where you are. [PICK]: only the chapters you open or pick.
 */
enum class PrepareMode { AUTOMATIC, PICK }

/**
 * One book in the library. Plain information only: no colours, sizes or layout
 * (those belong to the screen).
 *
 * @param author author(s) as one line; empty if unknown (the screen shows "Unknown author").
 * @param progress how far through the book the shared bookmark is, from 0f (not started) to 1f (finished).
 * @param coverImagePath full path of the book's cover picture on the phone, or null to use a generated cover.
 * @param started true once the book has been opened (it has a bookmark). Not started = "New".
 * @param bookmark the shared bookmark (a sentence), or null if never opened
 * @param bookmarkAt when the reading bookmark (and [progress]) was last saved, or null if never
 * @param listening where listening stopped last time, or null if never played
 * @param listenedAt when [listening] was saved, or null if never played
 * @param speed the book's listening speed (1.0 = normal)
 * @param audioFileCount how many audio files the book has
 * @param prepareMode how its chapters are prepared (Step 31)
 * @param hasEbook whether it has its EPUB (Step 42: an audiobook-only book has none); see [kind]
 * @param pageCount a comic's number of pages (Step 48); 0 = not a comic
 * @param comicPage a comic's place: the page it's at (0 = the first), or null if never opened
 * @param comicAt when [comicPage] was saved, or null if never
 */
data class Book(
    val id: String,
    val title: String,
    val author: String,
    val progress: Float,
    val coverImagePath: String? = null,
    val started: Boolean = false,
    val bookmark: SentenceId? = null,
    val bookmarkAt: Long? = null,
    val listening: AudioPosition? = null,
    val listenedAt: Long? = null,
    val speed: Float = 1f,
    val audioFileCount: Int = 0,
    val prepareMode: PrepareMode = PrepareMode.AUTOMATIC,
    val hasEbook: Boolean = true,
    val pageCount: Int = 0,
    val comicPage: Int? = null,
    val comicAt: Long? = null,
    /** Which page a comic's cover is (0 = the first; Step 48b): the cover only flies into page 1 when it is page 1. */
    val comicCoverPage: Int = 0,
) {
    /**
     * Ebook, audiobook, both, or a comic: from its files, never saved (Steps 42, 48). A book always has at least one half;
     * a comic is never anything else.
     */
    val kind: BookKind
        get() = if (pageCount > 0) BookKind.COMIC else BookKind.of(hasEbook, audioFileCount > 0) ?: BookKind.EBOOK

    init {
        require(progress in 0f..1f) { "progress must be between 0 and 1, was $progress" }
    }
}
