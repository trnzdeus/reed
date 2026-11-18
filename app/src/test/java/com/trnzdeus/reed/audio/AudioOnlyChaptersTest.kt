package com.trnzdeus.reed.audio

import com.trnzdeus.reed.sync.chapters.AudioChapter
import org.junit.Assert.assertEquals
import org.junit.Test

/** Step 42b: an audiobook with no text gets its chapters from markers, its files, or the whole file. */
class AudioOnlyChaptersTest {

    @Test
    fun oneFileWithoutMarkersIsOneChapterForTheWholeBook() {
        assertEquals(listOf(AudioChapter("Call of the Wild Joined Test", 0, 12_846_130)),
            AudioOnlyChapters.of(null, 12_846_130, "Call of the Wild Joined Test"))
        assertEquals(emptyList<AudioChapter>(), AudioOnlyChapters.of(null, 0, "Nothing")) // length unknown: none
    }

    @Test
    fun foundChaptersKeepTheirTimesWithTidyNames() {
        val found = listOf(
            AudioChapter("1 - Into the Primitive", 0, 1_506_980),
            AudioChapter("audio-002.mp3", 1_506_980, 2_868_000), // no title tag: only Reed's own copy name
            AudioChapter(null, 2_868_000, 4_000_000),
            AudioChapter("The Dominant Primordial Beast", 4_000_000, 5_000_000),
        )
        val chapters = AudioOnlyChapters.of(found, 5_000_000, "Book")
        assertEquals(listOf("Into the Primitive", "Chapter 2", "Chapter 3", "The Dominant Primordial Beast"), chapters.map { it.title })
        assertEquals(found.map { it.startMs to it.endMs }, chapters.map { it.startMs to it.endMs })
    }

    @Test
    fun aFileWithNoTitleTagIsNamedAfterTheFileAsPicked() {
        // Step 43: the picked names are kept at import, so a missing title tag no longer gives "Chapter 2"
        val found = listOf(
            AudioChapter("1 - Into the Primitive", 0, 1_000),
            AudioChapter("audio-002.mp3", 1_000, 2_000),
            AudioChapter(null, 2_000, 3_000),
        )
        val picked = listOf("01_into.mp3", "02_The_Law_of_Club_and_Fang.mp3", "03 - The Dominant Primordial Beast.mp3")
        assertEquals(listOf("Into the Primitive", "The Law of Club and Fang", "The Dominant Primordial Beast"),
            AudioOnlyChapters.of(found, 3_000, "Book", picked).map { it.title })
        // Names that don't line up with the chapters (e.g. markers) aren't used
        assertEquals(listOf("Into the Primitive", "Chapter 2", "Chapter 3"), AudioOnlyChapters.of(found, 3_000, "Book", picked.take(2)).map { it.title })
    }
}
