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
        /** The facts of these sections: where each starts, its words, and the number in its name. */
        fun of(sections: List<BookSections.Section>): TextFacts =
            TextFacts(sections.map { TextChapter(it.range.start, it.section.words, numberIn(it.name)) })

        /** "Chapter 14", "14", "Chapter XIV", "Stave Three" → 14 / 14 / 14 / 3; null if the name has no number. */
        fun numberIn(name: String): Int? {
            DIGITS.find(name)?.value?.toIntOrNull()?.let { return it }
            val words = name.split(Regex("[\\s.:,]+")).filter(String::isNotBlank)
            for ((i, w) in words.withIndex()) {
                val after = words.getOrNull(i + 1) ?: continue
                if (w.lowercase() !in LABELS) continue
                roman(after)?.let { return it }
                SPELLED.indexOf(after.lowercase()).takeIf { it >= 0 }?.let { return it + 1 }
            }
            return null
        }

        private fun roman(word: String): Int? {
            if (word.isEmpty() || word.any { it.uppercaseChar() !in ROMAN }) return null
            var total = 0
            var previous = 0
            for (c in word.uppercase().reversed()) {
                val v = ROMAN.getValue(c)
                if (v < previous) total -= v else { total += v; previous = v }
            }
            return total.takeIf { it > 0 }
        }

        private val DIGITS = Regex("\\d+")
        private val LABELS = setOf("chapter", "stave", "part", "book", "letter")
        private val ROMAN = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
        private val SPELLED = listOf(
            "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
            "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty",
        )
    }
}
