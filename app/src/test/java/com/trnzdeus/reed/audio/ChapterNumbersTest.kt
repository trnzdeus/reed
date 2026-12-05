package com.trnzdeus.reed.audio

import com.trnzdeus.reed.audio.ChapterNumbers.Part
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.library.TextFactsLoader
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Step 48: only real chapters are numbered; the title page, contents, copyright and the like show their name. */
class ChapterNumbersTest {

    private fun numbers(vararg parts: Part) = ChapterNumbers.of(parts.toList())
    private fun p(name: String, words: Int? = null, content: Boolean = true) = Part(listOf(name), content, words)

    @Test
    fun jekyllsFirstStoryChapterIsChapterOne() {
        assertEquals(
            listOf(null, null, 1, 2, 3, null),
            numbers(p("The Strange Case of Dr. Jekyll and Mr. Hyde", 13), p("Contents", 44), p("Story of the Door", 2398),
                p("Search for Mr. Hyde", 2936), p("Dr. Jekyll Was Quite at Ease", 799), p("The Full Project Gutenberg™ License", 0)),
        )
    }

    @Test
    fun namedPartsShowTheirNameAndChaptersKeepTheNumberInTheirName() {
        assertEquals(
            listOf(null, null, null, null, 1, 2, null, null, null),
            numbers(p("Title Page", 7), p("Dedication", 24), p("Acknowledgments", 419), p("Prologue", 1376), p("1", 2683),
                p("2", 3406), p("Epilogue", 900), p("Also by Brandon Sanderson", 80), p("Copyright Notice", 106)),
        )
        // Audio chapter lists: no word counts; credits and "Prologue: …" aren't chapters; "Chapter 3" keeps 3
        assertEquals(listOf(null, null, 3, 4, null), numbers(p("Opening Credits"), p("Prologue: The Storm"), p("Chapter 3"), p("Chapter 4"), p("End Credits")))
    }

    @Test
    fun ordinaryChapterNamesThatContainThoseWordsAreStillChapters() {
        // Only the whole name (or a clear start like "Also by") counts: "The Map" and "Notes from the Cellar" are chapters
        assertEquals(listOf(1, 2, 3, 4), numbers(p("The Map", 3000), p("Notes from the Cellar", 3000), p("The Contents of the Box", 3000), p("Index Finger", 3000)))
        // "Chapter 1: The Introduction" is chapter 1, a year in "Copyright 2020" isn't a chapter number
        assertEquals(listOf(1, null), numbers(p("Chapter 1: The Introduction", 3000), p("Copyright 2020", 100)))
    }

    @Test
    fun beforeTheFirstNumberedChapterIsFrontMatter() {
        // Pride and Prejudice: the preface section is named after the book (4,893 words) and comes before "Chapter I"
        assertEquals(listOf(null, 1, 2, 3), numbers(p("PRIDE. and PREJUDICE", 4893), p("Chapter I", 870), p("Chapter II", 809), p("Chapter III", 1722)))
    }

    @Test
    fun emptyPartsAreNotCounted() {
        assertEquals(listOf(null, 1, 2), numbers(p("Opening Credits", content = false), p("Story of the Door"), p("Search for Mr. Hyde")))
    }

    @Test
    fun shortPiecesInTheMiddleAreStillChapters() {
        // Short only counts at either end: a 150-word chapter between long ones keeps its number
        assertEquals(listOf(1, 2, 3), numbers(p("The Road", 3000), p("A Letter", 150), p("The House", 3000)))
    }

    /** The real test books, where they're on this Mac (testdata/ is git-ignored; skipped on CI). */
    @Test
    fun theRealBooks() {
        val dir = File(System.getProperty("user.dir")).parentFile.resolve("testdata")
        fun labels(name: String): List<String>? = dir.resolve(name).takeIf(File::exists)?.let { f ->
            EpubFile.open(f).use { e ->
                TextFactsLoader.of(BookSections.of(e.chapters().toList(), e.tableOfContents())).chapters
                    .map { c -> c.number?.let { "CH %02d".format(it) } ?: c.name }
            }
        }
        labels("jekyll-multi-test.epub")?.let {
            assertEquals(listOf("The Strange Case Of Dr. Jekyll And Mr. Hyde", "Contents", "CH 01", "CH 02"), it.take(4))
            assertEquals("CH 10", it[it.size - 2])
        }
        labels("carol-multi-test.epub")?.let { assertEquals(listOf("Illustrations", "CH 01", "CH 02", "CH 03", "CH 04", "CH 05"), it.subList(6, 12)) }
        labels("cotw-multi-test.epub")?.let { assertEquals(listOf("The Call of the Wild", "Contents", "CH 01"), it.take(3)) }
        labels("pp-multi-41g.epub")?.let { assertEquals(listOf("Pride and Prejudice", "CH 01") /* W9a: shown tidy */, it.take(2)); assertEquals("CH 61", it[it.size - 2]) }
        labels("dawnshard-mp3-test.epub")?.let {
            assertEquals(listOf("Title Page", "Dedication", "Acknowledgments", "Contents", "Dawnshard", "Prologue", "CH 01"), it.take(7))
            assertEquals(listOf("CH 19", "Epilogue", "About the Author", "Also by Brandon Sanderson", "Worlds of the Cosmere", "Copyright Notice"), it.takeLast(6))
        }
    }
}
