package com.trnzdeus.reed.sync.chapters

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChapterFinderTest {

    @Test
    fun oneFileWithMarkersUsesTheMarkers() {
        val markers = listOf(AudioChapter("A", 0, 10_000), AudioChapter("B", 10_000, 30_000))
        assertEquals(markers, ChapterFinder.find(listOf(AudioFileInfo("book.m4b", 30_000, markers = markers))))
    }

    @Test
    fun oneFileWithoutMarkersIsLeftForTheEstimateMethod() {
        assertNull(ChapterFinder.find(listOf(AudioFileInfo("book.mp3", 3_600_000))))
        assertNull(ChapterFinder.find(emptyList()))
    }

    @Test
    fun severalFilesAreOneChapterEachInFileOrder() {
        val chapters = ChapterFinder.find(
            listOf(
                AudioFileInfo("01 Opening Credits.mp3", 20_000),
                AudioFileInfo("02.mp3", 600_000, title = "Chapter 1"),
                AudioFileInfo("03.mp3", 500_000, title = " "),
            ),
        )
        assertEquals(
            listOf(
                AudioChapter("01 Opening Credits", 0, 20_000),
                AudioChapter("Chapter 1", 20_000, 620_000),
                AudioChapter("03", 620_000, 1_120_000),
            ),
            chapters,
        )
    }

    @Test
    fun aSplitBookKeepsEachPartsMarkersMovedAlong() {
        val part1 = AudioFileInfo("part1.m4b", 100_000, markers = listOf(AudioChapter("1", 0, 60_000), AudioChapter("2", 60_000, 100_000)))
        val part2 = AudioFileInfo("part2.m4b", 80_000, markers = listOf(AudioChapter("3", 0, 50_000), AudioChapter("4", 50_000, 80_000)))
        assertEquals(
            listOf(AudioChapter("1", 0, 60_000), AudioChapter("2", 60_000, 100_000), AudioChapter("3", 100_000, 150_000), AudioChapter("4", 150_000, 180_000)),
            ChapterFinder.find(listOf(part1, part2)),
        )
    }
}

class ChapterMatcherTest {

    /** About 155 words a minute. */
    private fun wordsFor(ms: Long) = (ms / 60_000.0 * 155).toInt()

    private fun audio(vararg chapters: Pair<String, Long>): List<AudioChapter> {
        var start = 0L
        return chapters.map { (title, ms) -> AudioChapter(title, start, start + ms).also { start += ms } }
    }

    /** For each text section, the audio chapter that reads it (null = not narrated). */
    private fun textToAudio(matches: List<ChapterMatch>, textCount: Int): List<Int?> =
        List(textCount) { t -> matches.firstOrNull { it.textIndex == t }?.audioIndex }

    @Test
    fun titlesAreComparedByTheirMeaning() {
        assertTrue(ChapterMatcher.titleCost("1", "Chapter One") < 0)
        assertTrue(ChapterMatcher.titleCost("Chapter 21", "Twenty-One") < 0)
        assertTrue(ChapterMatcher.titleCost("Chapter IV", "4") < 0)
        assertTrue(ChapterMatcher.titleCost("Prologue", "PROLOGUE") < 0)
        assertTrue(ChapterMatcher.titleCost("Chapter 3", "Chapter 4") > 0)
    }

    /** RW4: a one-word audio-only name ("Music") counts only as the whole name, never inside a chapter's name. */
    @Test
    fun audioOnlyWordsMatchAWholeNameOnly() {
        assertTrue(ChapterMatcher.isExtra("Music"))
        assertTrue(ChapterMatcher.isExtra("03 - Credits"))
        assertTrue(ChapterMatcher.isExtra("Opening Credits"))
        assertTrue(ChapterMatcher.isExtra("A Book - Opening Credits")) // the longer phrases still count anywhere
        assertTrue(ChapterMatcher.isExtra("Copyright Page")) // the not-narrated list is unchanged
        assertTrue(!ChapterMatcher.isExtra("15. The Light and the Music"))
        assertTrue(!ChapterMatcher.isExtra("Intro to the Sea"))
    }

    @Test
    fun aPerfectOneToOneBook() {
        val a = audio("Chapter 1" to 600_000L, "Chapter 2" to 900_000L, "Chapter 3" to 700_000L)
        val t = a.map { TextSection(it.title!!, wordsFor(it.durationMs)) }
        assertEquals(listOf(0, 1, 2), ChapterMatcher.match(a, t).map { it.textIndex })
    }

    @Test
    fun creditsAreAudioOnlyAndFrontMatterIsNotNarrated() {
        val a = audio("Opening Credits" to 20_000L, "Chapter 1" to 600_000L, "Chapter 2" to 900_000L, "End Credits" to 40_000L)
        val t = listOf(
            TextSection("Cover", 0), TextSection("Title Page", 8), TextSection("Copyright", 220), TextSection("Contents", 40),
            TextSection("Chapter One", wordsFor(600_000)), TextSection("Chapter Two", wordsFor(900_000)),
            TextSection("Also by Brandon Sanderson", 120),
        )
        val matches = ChapterMatcher.match(a, t)
        assertEquals(listOf(null, 4, 5, null), matches.map { it.textIndex })
    }

    @Test
    fun aChapterMissingFromTheAudioIsSkipped() {
        val a = audio("1" to 600_000L, "3" to 700_000L)
        val t = listOf(TextSection("Chapter 1", wordsFor(600_000)), TextSection("Chapter 2", wordsFor(500_000)), TextSection("Chapter 3", wordsFor(700_000)))
        assertEquals(listOf(0, 2), ChapterMatcher.match(a, t).map { it.textIndex })
    }

    @Test
    fun untitledAudioFilesMatchByLength() {
        val lengths = listOf(300_000L, 1_200_000L, 450_000L, 900_000L)
        val a = audio(*lengths.mapIndexed { i, ms -> "Track %02d".format(i + 1) to ms }.toTypedArray())
        val t = listOf(TextSection("Copyright", 200)) +
            listOf("The Storm", "Into the Deep", "Return", "Afterwards").zip(lengths) { title, ms -> TextSection(title, wordsFor(ms)) }
        assertEquals(listOf(1, 2, 3, 4), ChapterMatcher.match(a, t).map { it.textIndex })
    }

    @Test
    fun aDawnshardLikeBook() {
        // 26 audio chapters like the real file: credits, front matter, prologue, 1–19, epilogue, about the author, credits
        val lengthsS = listOf(
            16, 13, 222, 593, 1203, 1614, 1162, 1321, 1259, 1655, 1148, 921, 2617, 1322, 989, 739, 769, 521, 1516, 1019,
            402, 1506, 1821, 1105, 57, 34,
        )
        val titles = listOf("Opening Credits", "Dedication", "Acknowledgments", "Prologue") + (1..19).map { "$it" } +
            listOf("Epilogue", "About the Author", "End Credits")
        val a = audio(*titles.zip(lengthsS) { title, s -> title to s * 1000L }.toTypedArray())

        // The EPUB: extras around the same text, with chapter words a little off (the narrator isn't a metronome)
        val numberWords = listOf(
            "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve", "Thirteen",
            "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen",
        )
        val wobble = listOf(1.1, 0.9, 1.05, 0.95, 1.2, 0.85)
        val t = mutableListOf(TextSection("Cover", 0), TextSection("Title Page", 12), TextSection("Copyright", 250))
        t += TextSection("Dedication", 30)
        t += TextSection("Contents", 60)
        t += TextSection("Acknowledgments", wordsFor(222_000))
        t += TextSection("Prologue", wordsFor(593_000))
        numberWords.forEachIndexed { i, w -> t += TextSection("Chapter $w", (wordsFor(lengthsS[i + 4] * 1000L) * wobble[i % wobble.size]).toInt()) }
        t += TextSection("Epilogue", wordsFor(1_105_000))
        t += TextSection("Postscript", 900)
        t += TextSection("About the Author", wordsFor(57_000))
        t += TextSection("Also by Brandon Sanderson", 150)

        val matches = ChapterMatcher.match(a, t)
        val audioToText = matches.map { it.textIndex?.let { i -> t[i].title } }
        assertEquals(null, audioToText.first()) // Opening Credits: audio only
        assertEquals(null, audioToText.last()) // End Credits: audio only
        assertEquals("Dedication", audioToText[1])
        assertEquals("Prologue", audioToText[3])
        assertEquals((1..19).map { "Chapter ${numberWords[it - 1]}" }, audioToText.subList(4, 23))
        assertEquals("Epilogue", audioToText[23])
        assertEquals("About the Author", audioToText[24])
        val notNarrated = textToAudio(matches, t.size).withIndex().filter { it.value == null }.map { t[it.index].title }
        assertEquals(listOf("Cover", "Title Page", "Copyright", "Contents", "Postscript", "Also by Brandon Sanderson"), notNarrated)
    }

    @Test
    fun aPageMissingFromTheContentsMatchesOnlyByName() {
        val a = audio("Opening Credits" to 16_000L, "Dedication" to 13_000L, "Prologue" to 590_000L, "1" to 1_200_000L)
        val t = listOf(
            TextSection("Copyright", 200),
            TextSection("Dedication", 25, listed = false), // named from the page itself
            TextSection("Map", 30, listed = false),
            TextSection("Prologue", wordsFor(590_000)),
            TextSection("Interlude", wordsFor(1_200_000), listed = false), // fits "1" by length, but the names disagree
            TextSection("Chapter One", wordsFor(1_200_000)),
        )
        assertEquals(listOf(null, 1, 3, 5), ChapterMatcher.match(a, t).map { it.textIndex })
    }

    // ---- An omnibus EPUB (three books in one) with the audiobook of the first book only ----

    private val bookNames = listOf("One", "Two", "Three")

    /** Three books, each a title page "Book …" and Chapters 1–5, then "Also by" at the very end. */
    private fun omnibus(chapterMs: (book: Int, chapter: Int) -> Long): List<TextSection> {
        val t = mutableListOf(TextSection("Cover", 0), TextSection("Contents", 80))
        for (b in 0..2) {
            t += TextSection("Book ${bookNames[b]}", 15)
            for (c in 1..5) t += TextSection("Chapter $c", wordsFor(chapterMs(b, c)))
        }
        t += TextSection("Also by the Author", 120)
        return t
    }

    private fun bookOneAudio(chapterMs: (chapter: Int) -> Long, title: (Int) -> String = { "Chapter $it" }) =
        audio("Opening Credits" to 25_000L, *(1..5).map { title(it) to chapterMs(it) }.toTypedArray(), "End Credits" to 30_000L)

    private fun assertBookOneOnly(t: List<TextSection>, matches: List<ChapterMatch>) {
        val audioToText = matches.map { it.textIndex }
        val bookOne = t.indexOfFirst { it.title == "Book One" }
        assertEquals(listOf(null) + (1..5).map { bookOne + it } + listOf(null), audioToText, "book 1's chapters, in order")
        val narrated = audioToText.filterNotNull()
        val bookTwo = t.indexOfFirst { it.title == "Book Two" }
        assertTrue(narrated.all { it < bookTwo }, "nothing in books 2 and 3 is matched")
        assertEquals(bookTwo, ChapterMatcher.audioEndsBefore(matches, t.size), "the audio stops covering the book at Book Two")
    }

    @Test
    fun anOmnibusWithAudioForBookOneOnly() {
        // Each book's chapters have their own lengths; the audio reads book 1's
        val ms = { b: Int, c: Int -> (8 + 3 * c + 5 * b) * 60_000L }
        val t = omnibus(ms)
        assertBookOneOnly(t, ChapterMatcher.match(bookOneAudio({ ms(0, it) }), t))
    }

    @Test
    fun anOmnibusWhoseBooksLookAlikeStillStartsAtBookOne() {
        // The hard case: all three books have Chapters 1–5 of the same lengths, so titles and lengths fit every book
        // equally well. Only "the audio covers the start; the text runs on after it" decides.
        val ms = { _: Int, c: Int -> (10 + 2 * c) * 60_000L }
        val t = omnibus(ms)
        assertBookOneOnly(t, ChapterMatcher.match(bookOneAudio({ ms(0, it) }), t))
        // Untitled tracks too (matched by length alone)
        assertBookOneOnly(t, ChapterMatcher.match(bookOneAudio({ ms(0, it) }, { "Track %02d".format(it) }), t))
    }

    @Test
    fun audioThatReadsTheWholeBookHasNoEnd() {
        val a = audio("Chapter 1" to 600_000L, "Chapter 2" to 900_000L)
        val t = listOf(TextSection("Chapter 1", wordsFor(600_000)), TextSection("Chapter 2", wordsFor(900_000)))
        assertNull(ChapterMatcher.audioEndsBefore(ChapterMatcher.match(a, t), t.size))
    }
}
