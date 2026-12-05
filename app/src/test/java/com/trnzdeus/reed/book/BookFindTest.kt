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

    /**
     * W9a: how long a search takes in a whole real book (Pride and Prejudice, ~122,000 words; testdata/, Mac only). The
     * phone check wants results within about a second on the Redmi (~4× slower than the emulator, slower again than the
     * Mac), so the Mac must answer in well under 100 ms once the book's text is folded.
     */
    @Test
    fun aWholeBookIsSearchedQuickly() {
        val file = java.io.File(System.getProperty("user.dir")).parentFile.resolve("testdata/pp-one-test.epub")
        org.junit.Assume.assumeTrue("needs testdata/pp-one-test.epub", file.exists())
        val chapters = com.trnzdeus.reed.epub.EpubFile.open(file).use { it.chapters().toList() }
        val started = System.nanoTime()
        val index = BookFind.Index.of(chapters)
        val folded = (System.nanoTime() - started) / 1_000_000
        repeat(3) { index.search("elizabeth") } // warm up
        var slowest = 0L
        for (q in listOf("the", "elizabeth", "pemberley", "mr. darcy", "qqzz")) {
            val t = System.nanoTime()
            val r = index.search(q)!!
            val ms = (System.nanoTime() - t) / 1_000_000
            slowest = maxOf(slowest, ms)
            println("Find '$q': ${r.total} sentences in $ms ms")
        }
        println("Find: ${index.size} sentences folded in $folded ms; slowest search $slowest ms")
        assertEquals(index.size, BookFind.sentencesOf(chapters).count())
        org.junit.Assert.assertTrue("slowest search $slowest ms", slowest < 100)
        // The index finds exactly what the plain search finds
        for (q in listOf("the", "elizabeth", "mr. darcy")) {
            assertEquals(BookFind.search(q, BookFind.sentencesOf(chapters)), index.search(q))
        }
    }

    @Test
    fun theIndexFindsWhatThePlainSearchFinds() {
        val chapters = sentences.asSequence()
        val index = BookFind.Index(sentences)
        for (q in listOf("Cafe", "didn't", "\"let us", "  hyde   was ", "a", "dragon")) assertEquals(q, BookFind.search(q, chapters), index.search(q))
    }

    @Test
    fun aSearchThatIsNoLongerWantedStops() {
        val many = (0 until 5000).map { SentenceId(1, it) to "the same line" }
        var asked = 0
        val result = BookFind.Index(many).search("same") { ++asked < 3 }
        assertEquals(null, result)
    }

    @Test
    fun onlyTheFirstOnesAreKeptButAllAreCounted() {
        val many = (0 until 250).map { SentenceId(1, it) to "the same line" }.asSequence()
        val result = BookFind.search("same", many)
        assertEquals(BookFind.LIMIT, result.hits.size)
        assertEquals(250, result.total)
    }
}
