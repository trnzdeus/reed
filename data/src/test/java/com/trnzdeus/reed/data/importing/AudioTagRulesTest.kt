package com.trnzdeus.reed.data.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioTagRulesTest {

    private fun file(name: String, album: String? = null, albumArtist: String? = null, artist: String? = null, title: String? = null, track: String? = null) =
        AudioTags(name, album, albumArtist, artist, title, track)

    @Test
    fun theTitleIsTheAlbumMostFilesSay() {
        val files = listOf(
            file("1.mp3", album = "The Call of the Wild"),
            file("2.mp3", album = "Call of the Wild (LibriVox)"),
            file("3.mp3", album = "The Call of the Wild"),
        )
        assertEquals("The Call of the Wild", AudioTagRules.title(files))
    }

    @Test
    fun aTieGoesToTheEarliestFile() {
        assertEquals("B", AudioTagRules.mostCommon(listOf(null, "B", " ", "A", "A", "B")))
        assertNull(AudioTagRules.mostCommon(listOf(null, "", "  ")))
    }

    @Test
    fun withoutAnAlbumASingleFileUsesItsTitleThenFilesTheirNames() {
        assertEquals("A Whole Book", AudioTagRules.title(listOf(file("book.mp3", title = "A Whole Book"))))
        // several files: their own titles are chapter names, not the book's
        assertEquals("Wild Test", AudioTagRules.title(listOf(file("Wild Test - 01.mp3", title = "One"), file("Wild Test - 02.mp3", title = "Two"))))
        assertEquals("Call of the Wild Joined Test", AudioTagRules.title(listOf(file("Call_of_the_Wild_Joined_Test.mp3"))))
        assertEquals("Untitled audiobook", AudioTagRules.title(listOf(file(".mp3"))))
    }

    @Test
    fun aVeryLongTitleIsCut() {
        val long = "Long ".repeat(200)
        assertEquals(AudioTagRules.MAX_TITLE, AudioTagRules.title(listOf(file("a.mp3", album = long + "x"))).length + 1)
    }

    @Test
    fun theAuthorIsTheAlbumArtistElseTheArtist() {
        assertEquals("Jack London", AudioTagRules.author(listOf(file("1.mp3", albumArtist = "Jack London", artist = "Tom Crawford"))))
        assertEquals("Jack London", AudioTagRules.author(listOf(file("1.mp3", artist = "Jack London"), file("2.mp3", artist = "Jack London"), file("3.mp3", artist = "LibriVox"))))
        assertEquals("", AudioTagRules.author(listOf(file("1.mp3"))))
    }

    @Test
    fun trackNumbersComeFirstWhenEveryFileHasADifferentOne() {
        val files = listOf(file("b.mp3", track = "2/3"), file("c.mp3", track = "3/3"), file("a.mp3", track = "1/3"))
        assertEquals(listOf("a.mp3", "b.mp3", "c.mp3"), AudioTagRules.inOrder(files, { it.fileName }, { it.track }).map { it.fileName })
        // the names would say otherwise: the tracks still win
        val swapped = listOf(file("01.mp3", track = "2"), file("02.mp3", track = "1"))
        assertEquals(listOf("02.mp3", "01.mp3"), AudioTagRules.inOrder(swapped, { it.fileName }, { it.track }).map { it.fileName })
    }

    @Test
    fun missingOrRepeatedTrackNumbersFallBackToNaturalNameOrder() {
        val missing = listOf(file("Part 10.mp3", track = "1"), file("Part 2.mp3"))
        assertEquals(listOf("Part 2.mp3", "Part 10.mp3"), AudioTagRules.inOrder(missing, { it.fileName }, { it.track }).map { it.fileName })
        val repeated = listOf(file("Part 10.mp3", track = "1"), file("Part 2.mp3", track = "1"))
        assertEquals(listOf("Part 2.mp3", "Part 10.mp3"), AudioTagRules.inOrder(repeated, { it.fileName }, { it.track }).map { it.fileName })
        assertEquals(3, AudioTagRules.trackNumber(" 03/12 "))
        assertNull(AudioTagRules.trackNumber("three"))
    }

    @Test
    fun chapterNamesLoseNumbersUnderscoresAndTheExtension() {
        assertEquals("Into the Primitive", AudioTagRules.chapterName("1 - Into the Primitive"))
        assertEquals("The Toil of Trace and Trail", AudioTagRules.chapterName("05_The_Toil_of_Trace_and_Trail.mp3"))
        assertEquals("The Law", AudioTagRules.chapterName("Chapter 2: The Law"))
        assertEquals("callofthewild 1 london 64kb", AudioTagRules.chapterName("callofthewild_1_london_64kb.mp3"))
        assertEquals("1984", AudioTagRules.chapterName("1984")) // nothing would be left: kept
        assertEquals("Stave One", AudioTagRules.chapterName("Stave One"))
    }

    @Test
    fun thePictureTypeIsToldByItsFirstBytes() {
        assertEquals("png", AudioTagRules.pictureExtension(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
        assertEquals("webp", AudioTagRules.pictureExtension("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.US_ASCII)))
        assertEquals("jpg", AudioTagRules.pictureExtension(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
    }
}
