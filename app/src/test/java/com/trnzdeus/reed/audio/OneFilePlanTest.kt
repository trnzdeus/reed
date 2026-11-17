package com.trnzdeus.reed.audio

import com.trnzdeus.reed.epub.EpubFile
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Step 41i: which read-aloud sections are front or back matter (may be unread), in the real test books (Mac only). */
class OneFilePlanTest {
    private val dir = File(System.getProperty("user.dir")).parentFile.resolve("testdata")

    private fun optional(epub: String): List<String> {
        val file = dir.resolve(epub)
        assumeTrue("needs testdata/$epub", file.exists())
        return EpubFile.open(file).use { e ->
            val chapters = e.chapters().toList()
            OneFilePlan.of(chapters, BookSections.of(chapters, e.tableOfContents()), e.metadata().title, emptyList(), 0).optional.map { it.entry.title }
        }
    }

    @Test
    fun prideAndPrejudicesPrefaceSectionIsFrontMatter() = assertEquals(listOf("PRIDE. and PREJUDICE"), optional("pp-one-test.epub"))

    @Test
    fun dawnshardsDedicationAcknowledgmentsAndAboutTheAuthorAreFrontAndBackMatter() =
        assertEquals(listOf("Dedication", "Acknowledgments", "About the Author"), optional("dawnshard-mp3-test.epub"))

    @Test
    fun booksWhoseChaptersHaveNamesHaveNoneByPlace() {
        assertEquals(emptyList<String>(), optional("jekyll-one-test.epub"))
        assertEquals(emptyList<String>(), optional("cotw-one-test.epub"))
        assertEquals(emptyList<String>(), optional("carol-one-test.epub"))
    }
}
