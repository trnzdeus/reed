package com.trnzdeus.reed.library

import com.trnzdeus.reed.audio.BookSections
import com.trnzdeus.reed.epub.EpubFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Looks up a book's [TextFacts] (its chapters' starts, words and numbers) for an ebook-only book's Continue card (Step 42).
 * Reading an EPUB takes a moment, and its text never changes, so each book's facts are remembered.
 *
 * @param epubOf the book's EPUB file, or null if it has none
 */
class TextFactsLoader(private val epubOf: suspend (bookId: String) -> File?) {
    private val cache = HashMap<String, TextFacts>()
    private val lock = Mutex()

    /** Forgets [bookId] (Step 43: it gained its other half). */
    fun forget(bookId: String) = synchronized(cache) { cache.remove(bookId) }

    /** What's already read for [bookId] (never waits; null = not read yet). */
    fun cached(bookId: String): TextFacts? = synchronized(cache) { cache[bookId] }

    suspend fun factsFor(bookId: String): TextFacts? = lock.withLock {
        cached(bookId) ?: try {
            withContext(Dispatchers.IO) {
                val file = epubOf(bookId)?.takeIf(File::exists) ?: return@withContext null
                EpubFile.open(file).use { epub -> of(BookSections.of(epub.chapters().toList(), epub.tableOfContents())) }
            }?.also { synchronized(cache) { cache[bookId] = it } }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /**
         * The facts of these sections: where each starts, its words, its name and its chapter number (Step 48: only real
         * chapters are numbered, [com.trnzdeus.reed.audio.ChapterNumbers]; null = title page, contents… shown by name).
         */
        fun of(sections: List<BookSections.Section>): TextFacts {
            val numbers = com.trnzdeus.reed.audio.ChapterNumbers.of(sections.map(::part))
            // W9a: the name as shown (it's only ever shown: bookmark rows, the Continue card)
            return TextFacts(sections.mapIndexed { i, s ->
                TextChapter(s.range.start, s.section.words, numbers[i], com.trnzdeus.reed.ui.ChapterTitles.tidy(s.name))
            })
        }

        /** A section as [com.trnzdeus.reed.audio.ChapterNumbers] sees it: its heading, its contents entry and its words. */
        fun part(s: BookSections.Section) = com.trnzdeus.reed.audio.ChapterNumbers.Part(
            listOf(s.name, s.entry.title).filter(String::isNotBlank), hasContent = s.range.start != s.range.end, words = s.section.words,
        )

        /** "Chapter 14", "14", "Chapter XIV", "Stave Three" → 14 / 14 / 14 / 3; null if the name has no number. */
        fun numberIn(name: String): Int? = com.trnzdeus.reed.audio.ChapterNumbers.numberIn(name)
    }
}
