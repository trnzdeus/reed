package com.trnzdeus.reed.audio

import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Chapter
import org.junit.Assert.assertEquals
import org.junit.Test

/** Step 39c: Project Gutenberg's own notice (outside its START/END lines) isn't counted as words to be read aloud. */
class GutenbergWordsTest {
    private fun p(text: String) = Block.Paragraph(text, emptyList(), emptyList())

    @Test
    fun theHeaderCountsOnlyWhatComesAfterTheStartLine() {
        val header = Chapter(0, "The strange case", listOf(
            p("The Project Gutenberg eBook of The strange case of Dr. Jekyll and Mr. Hyde"),
            p("This eBook is for the use of anyone anywhere in the United States"),
            p("*** START OF THE PROJECT GUTENBERG EBOOK THE STRANGE CASE OF DR. JEKYLL AND MR. HYDE ***"),
            p("The Strange Case Of Dr. Jekyll And Mr. Hyde"), // 9 words
        ))
        assertEquals(9, BookSections.wordCount(header))
    }

    @Test
    fun theLicenceCountsNothingAndOrdinaryChaptersEverything() {
        val footer = Chapter(11, "THE FULL PROJECT GUTENBERG™ LICENSE", listOf(
            p("*** END OF THE PROJECT GUTENBERG EBOOK THE STRANGE CASE ***"),
            p("Updated editions will replace the previous one"),
        ))
        assertEquals(0, BookSections.wordCount(footer))
        val older = Chapter(12, "x", listOf(p("The last line of the story."), p("*** END OF THIS PROJECT GUTENBERG EBOOK ***"), p("licence")))
        assertEquals(6, BookSections.wordCount(older))
        assertEquals(5, BookSections.wordCount(Chapter(1, "STORY OF THE DOOR", listOf(p("Mr. Utterson the lawyer was")))))
    }
}
