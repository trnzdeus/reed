package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.BookDao
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.data.db.ComicPageDao
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

/**
 * The real library: books come from the Room database.
 * @param filesDir the app's private folder; the database stores paths relative to it.
 */
class RoomLibraryRepository(
    private val bookDao: BookDao,
    private val filesDir: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val comicPageDao: ComicPageDao? = null,
) : LibraryRepository {

    override fun books(): Flow<List<Book>> =
        bookDao.observeAll().map { rows -> rows.map { it.toBook(filesDir) } }

    override suspend fun bookForReading(bookId: String): ReadableBook? =
        bookDao.getById(bookId)?.let { row -> row.epubPath?.let { ReadableBook(row.id, row.title, File(filesDir, it), row.bookmark()) } }

    override suspend fun saveReadingPosition(bookId: String, position: SentenceId, progress: Float?) =
        bookDao.saveBookmark(bookId, position.chapter, position.sentence, progress?.coerceIn(0f, 1f), now())

    override suspend fun bookForListening(bookId: String): ListenableBook? = bookDao.getById(bookId)?.let { row ->
        ListenableBook(
            id = row.id,
            title = row.title,
            author = row.author,
            coverImagePath = row.coverPath?.let { File(filesDir, it).path },
            audioFiles = row.audioPaths.map { File(filesDir, it) },
            position = row.audioFileIndex?.let { index -> AudioPosition(index, row.audioPositionMs ?: 0L) },
            speed = row.playbackSpeed.takeIf { it in 0.25f..4f } ?: 1f,
            audioNames = row.audioNames.takeIf { it.size == row.audioPaths.size }.orEmpty(),
        )
    }

    override suspend fun saveListeningPosition(bookId: String, position: AudioPosition) =
        bookDao.saveListening(bookId, position.fileIndex, position.positionMs.coerceAtLeast(0L), now())

    override suspend fun saveSpeed(bookId: String, speed: Float) = bookDao.saveSpeed(bookId, speed)

    override suspend fun setPrepareMode(bookId: String, mode: PrepareMode) = bookDao.savePrepareMode(bookId, mode.name)

    override suspend fun comicForReading(bookId: String): ReadableComic? {
        val row = bookDao.getById(bookId)?.takeIf { it.pageCount > 0 } ?: return null
        val pages = comicPageDao?.pages(bookId).orEmpty().map { ComicPage(File(filesDir, it.path), it.width, it.height, it.label) }
        if (pages.isEmpty()) return null
        return ReadableComic(
            row.id, row.title, pages, row.comicPage?.coerceIn(0, pages.size - 1),
            fit = ComicFit.of(row.comicFit),
            direction = ComicDirection.of(row.comicDirection),
            coverPage = row.comicCoverPage.coerceIn(0, pages.size - 1),
            pdf = File(filesDir, "${com.trnzdeus.reed.data.importing.BookImporter.BOOKS_FOLDER}/${row.id}/${com.trnzdeus.reed.data.importing.ComicImporter.PDF_NAME}").takeIf { it.isFile },
        )
    }

    override suspend fun saveComicView(bookId: String, fit: ComicFit, direction: ComicDirection) =
        bookDao.saveComicView(bookId, fit.name, direction.name)

    override suspend fun saveComicPage(bookId: String, page: Int, pageCount: Int) {
        if (pageCount <= 0) return
        val at = page.coerceIn(0, pageCount - 1)
        bookDao.saveComicPage(bookId, at, ComicProgress.of(at, pageCount), now())
    }
}

/**
 * A comic's progress (Step 48): the share of its pages reached, counting the page you're on (page 4 of 12 = 33%), so the
 * last page is 100% (Finished).
 */
object ComicProgress {
    fun of(page: Int, pageCount: Int): Float = if (pageCount <= 0) 0f else ((page + 1).toFloat() / pageCount).coerceIn(0f, 1f)
}

private fun BookEntity.bookmark(): SentenceId? {
    val chapter = bookmarkChapter ?: return null
    val sentence = bookmarkSentence ?: return null
    return SentenceId(chapter, sentence)
}

/** Database row → the smaller book the screens use. */
internal fun BookEntity.toBook(filesDir: File): Book = Book(
    id = id,
    title = title,
    author = author,
    progress = progress.coerceIn(0f, 1f), // never let a bad value in the database crash the screen
    coverImagePath = coverPath?.let { File(filesDir, it).path },
    started = bookmark() != null || comicPage != null,
    bookmark = bookmark(),
    bookmarkAt = bookmarkUpdatedAt,
    listening = audioFileIndex?.let { AudioPosition(it, audioPositionMs ?: 0L) },
    listenedAt = audioUpdatedAt,
    speed = playbackSpeed.takeIf { it in 0.25f..4f } ?: 1f,
    audioFileCount = audioPaths.size,
    prepareMode = PrepareMode.entries.firstOrNull { it.name == prepareMode } ?: PrepareMode.AUTOMATIC,
    hasEbook = epubPath != null,
    pageCount = pageCount,
    comicPage = comicPage,
    comicAt = comicUpdatedAt,
    comicCoverPage = comicCoverPage,
)
