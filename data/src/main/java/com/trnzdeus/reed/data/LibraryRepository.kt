package com.trnzdeus.reed.data

import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * What the Reader needs to open a book: its title (for the top bar), its EPUB file on the phone,
 * and the shared bookmark (null = not started: open at the beginning).
 */
data class ReadableBook(val id: String, val title: String, val epubFile: File, val bookmark: SentenceId?)

/** A place in the audio: which file (0 = the first) and how far into it, in milliseconds of audio time. */
data class AudioPosition(val fileIndex: Int, val positionMs: Long)

/**
 * What the Player needs: the book's details for the screen, its audio files in playing order,
 * and where listening stopped last time (null = start at the beginning).
 */
data class ListenableBook(
    val id: String,
    val title: String,
    val author: String,
    val coverImagePath: String?,
    val audioFiles: List<File>,
    val position: AudioPosition?,
    /** Listening speed remembered for this book (1.0 = normal). */
    val speed: Float = 1f,
    /** The audio files' names as picked, in the same order (Step 43); empty for books imported before. */
    val audioNames: List<String> = emptyList(),
)

/**
 * What the page reader needs to open a comic (Step 48): its pages in reading order and its place (null = never opened:
 * open at page 1).
 */
data class ReadableComic(
    val id: String,
    val title: String,
    val pages: List<ComicPage>,
    val page: Int?,
    /** How the pages fit the screen and which way they're read, remembered per comic (Step 48b). */
    val fit: ComicFit = ComicFit.SCREEN,
    val direction: ComicDirection = ComicDirection.LTR,
    /** Which page the cover is (0 = the first; a ComicInfo.xml FrontCover can name another): the cover flies only to it. */
    val coverPage: Int = 0,
    /**
     * A PDF comic's own file (Step 50), or null for a comic made of pictures. Its pages are drawn from it while reading;
     * each [ComicPage.file] is then the page's thumbnail and its size is in PdfUnits.
     */
    val pdf: File? = null,
)

/**
 * One page of a comic: Reed's own copy of the picture and its size in pixels (read from the picture's header), and its
 * name from the comic's ComicInfo.xml, if any (Step 48b: the note in the Bookmarks tab).
 */
data class ComicPage(val file: File, val width: Int, val height: Int, val label: String? = null)

/** How a comic's page fits the screen (Step 48b, the Page view panel): whole, the full width, or the full height. */
enum class ComicFit {
    SCREEN, WIDTH, HEIGHT;

    companion object {
        fun of(saved: String?): ComicFit = entries.firstOrNull { it.name == saved } ?: SCREEN
    }
}

/** Which way a comic is read (Step 48b): left to right, or right to left (manga). */
enum class ComicDirection {
    LTR, RTL;

    companion object {
        fun of(saved: String?): ComicDirection = entries.firstOrNull { it.name == saved } ?: LTR
    }
}

/**
 * The one "door" the app uses to ask for the user's books.
 *
 * Screens only know about this interface, never about where the books really come from
 * ([RoomLibraryRepository] in the app, [FakeLibraryRepository] in screen previews).
 */
interface LibraryRepository {
    /** All books, as a stream that sends a fresh list whenever the library changes. */
    fun books(): Flow<List<Book>>

    /** The book to open in the Reader, or null if it no longer exists. */
    suspend fun bookForReading(bookId: String): ReadableBook?

    /**
     * Moves the book's ONE shared bookmark to [position]. [progress] (0–1) is how far through the book that is;
     * pass null if it isn't known yet (the old progress is kept).
     */
    suspend fun saveReadingPosition(bookId: String, position: SentenceId, progress: Float?)

    /** The book to play, or null if it no longer exists. */
    suspend fun bookForListening(bookId: String): ListenableBook?

    /** Saves where listening stopped (kept apart from the reading bookmark until sync links them). */
    suspend fun saveListeningPosition(bookId: String, position: AudioPosition)

    /** Remembers this book's listening speed. */
    suspend fun saveSpeed(bookId: String, speed: Float)

    /** Sets how this book's chapters are prepared (Automatic / I'll pick). */
    suspend fun setPrepareMode(bookId: String, mode: PrepareMode)

    /** The comic to open in the page reader, or null if it no longer exists or isn't a comic (Step 48). */
    suspend fun comicForReading(bookId: String): ReadableComic? = null

    /** Saves a comic's place: the page it's at (0 = the first) out of [pageCount]; its progress follows (Step 48). */
    suspend fun saveComicPage(bookId: String, page: Int, pageCount: Int) {}

    /** Remembers how a comic is shown: its fit and reading direction (Step 48b). */
    suspend fun saveComicView(bookId: String, fit: ComicFit, direction: ComicDirection) {}
}
