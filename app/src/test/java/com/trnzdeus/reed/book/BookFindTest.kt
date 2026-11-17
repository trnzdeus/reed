package com.trnzdeus.reed.book

import com.trnzdeus.reed.epub.SentenceId
import org.junit.Assert.assertEquals
import org.junit.Test

/** Step 42: "Find in this book". */
class BookFindTest {
    private val sentences = listOf(
        SentenceId(3, 0) to "“Let us go to the café,” said Mr. Utterson.",
        SentenceId(3, 1) to "The CAFE was closed.",
        SentenceId(4, 0) to "He didn’t answer; Hyde was gone.",
        SentenceId(4, 1) to "Nothing here.",
    )

    private fun find(q: String) = BookFind.search(q, sentences.asSequence())

    @Test
    fun capitalsAccentsAndQuotesDontMatter() {
        assertEquals(listOf(SentenceId(3, 0), SentenceId(3, 1)), find("Cafe").hits.map { it.id })
        assertEquals(listOf(SentenceId(4, 0)), find("didn't").hits.map { it.id }) // a straight ' finds the curly one
        assertEquals(listOf(SentenceId(3, 0)), find("\"let us").hits.map { it.id })
    }

    @Test
    fun theMatchIsWhereItIsInTheOriginalText() {
        val hit = find("café").hits.first()
        assertEquals("café", hit.text.substring(hit.start, hit.start + hit.length))
        val hit2 = find("  hyde   was ").hits.single() // spaces round and inside are tidied
        assertEquals("Hyde was", hit2.text.substring(hit2.start, hit2.start + hit2.length))
    }

    @Test
    fun tooShortOrNothingFound() {
        assertEquals(0, find("a").total)
        assertEquals(0, find("dragon").total)
    }

    @Test
    fun onlyTheFirstOnesAreKeptButAllAreCounted() {
        val many = (0 until 250).map { SentenceId(1, it) to "the same line" }.asSequence()
        val result = BookFind.search("same", many)
        assertEquals(BookFind.LIMIT, result.hits.size)
        assertEquals(250, result.total)
    }
}
