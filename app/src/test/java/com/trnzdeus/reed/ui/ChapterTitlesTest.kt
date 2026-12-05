package com.trnzdeus.reed.ui

import com.trnzdeus.reed.audio.AudioOnlyChapters
import com.trnzdeus.reed.audio.BookSections
import com.trnzdeus.reed.epub.EpubFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** W9a: chapter names are shown tidy (ChapterTitles.tidy), the same on every screen. */
class ChapterTitlesTest {
    private val numbered = { n: String -> "Chapter $n" }

    @Test
    fun capitalsWithSmallWordsInLowerCaseAreCapitalsToo() {
        assertEquals("Pride and Prejudice", ChapterTitles.tidy("PRIDE. and PREJUDICE"))
        assertEquals("The Fall of the House", ChapterTitles.tidy("THE FALL of THE HOUSE"))
        // a full stop that isn't before a small lower-case word stays
        assertEquals("Search for Mr. Hyde", ChapterTitles.tidy("SEARCH FOR MR. HYDE"))
        // mixed case is the book's own: kept
        assertEquals("The Strange Case Of Dr. Jekyll And Mr. Hyde", ChapterTitles.tidy("The Strange Case Of Dr. Jekyll And Mr. Hyde"))
        assertEquals("Dr. Jekyll Was Quite at Ease", ChapterTitles.tidy("Dr. Jekyll Was Quite at Ease"))
    }

    @Test
    fun aLabelAndItsNumberBeforeATitleGetAColon() {
        assertEquals("Chapter I: Into the Primitive", ChapterTitles.tidy("Chapter I. Into the Primitive"))
        assertEquals("Chapter VII: The Sounding of the Call", ChapterTitles.tidy("CHAPTER VII. THE SOUNDING OF THE CALL"))
        assertEquals("Part 2: The Return", ChapterTitles.tidy("Part 2. The Return"))
        assertEquals("Stave One: Marley’s Ghost", ChapterTitles.tidy("Stave One: Marley’s Ghost"))
        // just a label and number: only the full stop at the end goes
        assertEquals("Chapter XLVI", ChapterTitles.tidy("Chapter XLVI."))
        // a name that only starts with a label word isn't touched
        assertEquals("Book of Days. Again", ChapterTitles.tidy("Book of Days. Again"))
    }

    @Test
    fun aParagraphIsCutToItsFirstSentenceAndAtMostEightyCharacters() {
        val notice = "There are several editions of this ebook in the Project Gutenberg collection. Various characteristics " +
            "of each ebook are listed to aid in selecting the preferred file."
        assertEquals("There are several editions of this ebook in the Project Gutenberg collection", ChapterTitles.tidy(notice))
        val long = "A very long name with no sentence end at all that goes on and on well past the eighty characters allowed"
        val cut = ChapterTitles.tidy(long)
        assertTrue(cut, cut.length <= 80 && cut.endsWith("…") && cut.startsWith("A very long name"))
        // Mr. isn't a sentence's end
        val mr = "Mr. Utterson the lawyer was a man of a rugged countenance. He was cold, scanty and embarrassed in talk."
        assertEquals("Mr. Utterson the lawyer was a man of a rugged countenance", ChapterTitles.tidy(mr))
        // short names are never cut
        assertEquals("Prologue", ChapterTitles.tidy("Prologue"))
    }

    @Test
    fun displayStillNumbersABareNumber() {
        assertEquals("Chapter 10", ChapterTitles.display(" 10 ", numbered))
        assertEquals("Opening Credits", ChapterTitles.display("Opening Credits", numbered))
        assertEquals("", ChapterTitles.display("  ", numbered))
    }

    @Test
    fun anAudioTitleThatIsAMachineFileNameBecomesItsChapterNumber() {
        assertEquals("Chapter 5", AudioOnlyChapters.nameOf("just_so_stories_05_kipling_reynard_64kb", 5))
        assertEquals("Chapter 9", AudioOnlyChapters.nameOf("just_so_stories_09_kipling_reynard_64kb.mp3", 3))
        assertEquals("Chapter 4", AudioOnlyChapters.nameOf("intro_kipling_reynard_64kb", 4)) // no number in it: its place
        // real titles stay titles
        assertEquals("The Toil", AudioOnlyChapters.nameOf("03_The_Toil", 3))
        assertEquals("How the Whale Got His Throat", AudioOnlyChapters.nameOf("01 - How the Whale Got His Throat", 1))
        assertFalse(AudioOnlyChapters.isMachineName("Opening Credits"))
    }

    /**
     * Every test book's chapter names as shown (testdata/, Mac only): none in capitals, none over 80 characters, none
     * ending in a full stop; the known ones as expected. Prints them all.
     */
    @Test
    fun theTestBooksNamesAreShownTidy() {
        val dir = File(System.getProperty("user.dir")).parentFile.resolve("testdata")
        val books = listOf("jekyll-one-test.epub", "cotw-one-test.epub", "dawnshard-mp3-test.epub", "pp-one-test.epub", "carol-one-test.epub")
        val shownAll = mutableListOf<String>()
        for (epub in books) {
            val file = dir.resolve(epub)
            assumeTrue("needs testdata/$epub", file.exists())
            val sections = EpubFile.open(file).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) }
            println("== $epub")
            for (s in sections) {
                val shown = ChapterTitles.display(s.name, numbered)
                if (epub.startsWith("dawnshard")) println("  $shown") // titles only (no book text)
                else println("  %-50s → %s".format(s.name.take(50), shown))
                shownAll += shown
                assertTrue("$epub: '$shown'", shown.length <= 80)
                assertFalse("$epub: '$shown'", shown.endsWith("."))
                val letters = shown.filter(Char::isLetter)
                assertFalse("$epub: '$shown' in capitals", letters.length >= 4 && letters.all(Char::isUpperCase))
            }
        }
        assertTrue("Pride and Prejudice" in shownAll)
        assertTrue("Chapter I: Into the Primitive" in shownAll)
        assertTrue("Stave One: Marley’s Ghost" in shownAll)
        assertTrue("Story of the Door" in shownAll)
    }
}
