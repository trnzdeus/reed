package com.trnzdeus.reed.audio

import android.media.MediaMetadataRetriever
import android.util.Log
import com.trnzdeus.reed.BuildConfig
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.ChapterStore
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.sync.chapters.AudioChapter
import com.trnzdeus.reed.sync.chapters.AudioFileInfo
import com.trnzdeus.reed.sync.chapters.ChapterFinder
import com.trnzdeus.reed.sync.chapters.FileSource
import com.trnzdeus.reed.sync.chapters.Mp4Chapters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Finds a book's audio chapters and which EPUB chapter each one reads, the first time the book is played,
 * and saves them. After that they come straight from the database.
 */
class ChapterLoader(
    private val repository: LibraryRepository,
    private val store: ChapterStore,
) {
    /** The book's chapters (empty if the easy methods can't find any, e.g. one MP3 without markers). */
    suspend fun chapters(bookId: String): List<BookChapter> = withContext(Dispatchers.IO) {
        store.chapters(bookId, FINDER_VERSION)?.let { return@withContext it }
        val found = try {
            find(bookId)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't find the chapters", e)
            return@withContext emptyList() // not saved: it'll try again next time
        }
        if (found != null) store.save(bookId, FINDER_VERSION, found)
        found.orEmpty()
    }

    /** null = couldn't look (a file is missing); an empty list = looked and found none. */
    private suspend fun find(bookId: String): List<BookChapter>? {
        val book = repository.bookForListening(bookId) ?: return null
        if (book.audioFiles.isEmpty() || !book.audioFiles.all(File::exists)) return null
        val files = book.audioFiles.map { file ->
            AudioFileInfo(
                name = file.name,
                durationMs = AudioFiles.durationOf(file) ?: return null,
                title = if (book.audioFiles.size > 1) AudioFiles.titleOf(file) else null,
                markers = FileSource(file).use(Mp4Chapters::read),
            )
        }
        val audio = ChapterFinder.find(files) ?: return emptyList() // one file without markers: a later step

        val epub = repository.bookForReading(bookId)?.epubFile?.takeIf(File::exists)
        val toc = epub?.let(::textSections).orEmpty()
        val chapters = BookSections.chapters(audio, toc)
        if (BuildConfig.DEBUG) logMatches(audio, chapters, toc)
        return chapters
    }

    private fun textSections(epubFile: File): List<BookSections.Section> = EpubFile.open(epubFile).use { epub ->
        val chapters = epub.chapters().toList()
        val toc = epub.tableOfContents()
        if (BuildConfig.DEBUG) {
            val listedPages = toc.map { it.chapterIndex }.toSet()
            chapters.filter { it.index !in listedPages }.forEach {
                Log.d(TAG, "  page ${it.index} not in the contents: name=${it.label}, ${BookSections.wordCount(it)} words")
            }
        }
        BookSections.of(chapters, toc)
    }

    private fun logMatches(audio: List<AudioChapter>, chapters: List<BookChapter>, toc: List<BookSections.Section>) {
        Log.d(TAG, "Found ${audio.size} audio chapters, ${toc.size} table-of-contents entries")
        chapters.forEach { c ->
            Log.d(TAG, "  ${formatTime(c.startMs)}  ${c.audioTitle}  →  ${c.epubTitle ?: "(audio only)"}")
        }
        val read = chapters.mapNotNull { it.epubChapter }.toSet()
        toc.filter { it.entry.chapterIndex !in read }.forEach {
            Log.d(TAG, "  not narrated: ${it.entry.title} (page ${it.entry.chapterIndex}, ${it.section.words} words)")
        }
        val end = ChapterSync.audioEndsAt(chapters)
        Log.d(TAG, if (end == null) "  the audio covers the whole book" else "  the audio stops covering the book at page $end")
    }

    companion object {
        /** Raise this when the finder or matcher improves: books are then looked at again. */
        const val FINDER_VERSION = 4 // 4: text after the audio (omnibus), where each chapter's text ends
        private const val TAG = "ChapterLoader"
    }
}

/** Reading facts about audio files with Android's MediaMetadataRetriever. */
object AudioFiles {
    fun durationOf(file: File): Long? = extract(file, MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()

    fun titleOf(file: File): String? = extract(file, MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }

    private fun extract(file: File, key: Int): String? = try {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(file.path)
            retriever.extractMetadata(key)
        }
    } catch (e: Exception) {
        Log.w("AudioFiles", "Couldn't read ${file.name}", e)
        null
    }
}
