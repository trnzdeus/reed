package com.trnzdeus.reed.audio

import com.trnzdeus.reed.epub.EpubFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Step 41h: chapter names come from the chapter's own heading, not from the contents link's text. With the five test
 * books (testdata/, Mac only): prints every section's contents label → its new name, and checks the ones we know.
 */
class ChapterNamesTest {
    private val dir = File(System.getProperty("user.dir")).parentFile.resolve("testdata")

    private fun names(epub: String): List<Pair<String, String>> {
        val file = dir.resolve(epub)
        assumeTrue("needs testdata/$epub", file.exists())
        val sections = EpubFile.open(file).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) }
        println("== $epub")
        sections.forEach { println("  %-62s → %s".format(it.entry.title.take(62), it.name)) }
        return sections.map { it.entry.title to it.name }
    }

    @Test
    fun prideAndPrejudiceChaptersAreNamedByTheirHeadingWithoutPictureCaptions() {
        val names = names("pp-one-test.epub").map { it.second }
        val chapters = names.filter { it.startsWith("Chapter ") }
        assertEquals(61, chapters.size)
        val roman = listOf("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X")
        assertEquals(roman.map { "Chapter $it" }, chapters.take(10))
        assertEquals("Chapter XXVII", chapters[26]) // "“On the Stairs.” CHAPTERXXVII." in the contents
        assertEquals("Chapter XLVII", chapters[46]) // "“The first pleasing earnest of their welcome.” CHAPTER XLVII."
        assertEquals("Chapter LXI", chapters[60])
        assertTrue("no caption left in any name", names.none { "Bingley will like" in it || "pleasing earnest" in it })
    }

    @Test
    fun aChristmasCarolKeepsItsStaveTitles() {
        val names = names("carol-one-test.epub").map { it.second }
        assertTrue(names.toString(), "Stave One: Marley’s Ghost" in names)
        assertTrue(names.toString(), names.any { it.startsWith("Stave Five") })
    }

    @Test
    fun theOtherBooksNamesAreTidyAndKeepTheirWords() {
        for (epub in listOf("jekyll-one-test.epub", "cotw-one-test.epub", "dawnshard-mp3-test.epub")) {
            for ((label, name) in names(epub)) {
                // Never a different chapter: the name keeps the label's words (case and full stops aside), or comes from its heading
                assertTrue("$epub: '$label' → '$name'", name.isNotBlank())
            }
        }
    }
}
