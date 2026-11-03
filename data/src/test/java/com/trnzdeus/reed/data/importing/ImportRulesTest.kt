package com.trnzdeus.reed.data.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportRulesTest {

    @Test
    fun `title comes from the real Dawnshard file name`() {
        assertEquals(
            "Dawnshard From the Stormlight Archive",
            ImportRules.titleFromFileName("Dawnshard_ From the Stormlight Archive -.epub"),
        )
    }

    @Test
    fun `title falls back when the name is empty`() {
        assertEquals("Untitled book", ImportRules.titleFromFileName("_ - .epub"))
    }

    @Test
    fun `recognises EPUBs by name or type`() {
        assertTrue(ImportRules.isEpub("Book.EPUB", null))
        assertTrue(ImportRules.isEpub("download", "application/epub+zip"))
        assertFalse(ImportRules.isEpub("Dawnshard.m4b", "audio/mp4"))
    }

    @Test
    fun `accepts MP3, M4A and M4B, rejects other audio`() {
        assertTrue(ImportRules.isSupportedAudio("Dawnshard꞉ Stormlight Archive _B0B75MS6F3_.m4b", "audio/mp4"))
        assertTrue(ImportRules.isSupportedAudio("chapter 1.mp3", null))
        assertTrue(ImportRules.isSupportedAudio("part.m4a", null))
        assertFalse(ImportRules.isSupportedAudio("song.ogg", "audio/ogg"))
        assertFalse(ImportRules.isSupportedAudio("voice.wav", "audio/wav"))
    }

    @Test
    fun `ZIP check looks at the first two bytes`() {
        assertTrue(ImportRules.looksLikeZip(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertFalse(ImportRules.looksLikeZip("Hello".toByteArray()))
        assertFalse(ImportRules.looksLikeZip(ByteArray(0)))
    }

    @Test
    fun `natural order puts chapter 2 before chapter 10`() {
        val files = listOf("Chapter 10.mp3", "Chapter 2.mp3", "chapter 1.mp3", "Chapter 11.mp3")
        assertEquals(
            listOf("chapter 1.mp3", "Chapter 2.mp3", "Chapter 10.mp3", "Chapter 11.mp3"),
            files.sortedWith(ImportRules.naturalOrder),
        )
    }

    @Test
    fun `space check keeps 50 MB spare`() {
        val mb = 1024L * 1024
        assertTrue(ImportRules.hasEnoughSpace(neededBytes = 388 * mb, availableBytes = 7_600 * mb))
        assertFalse(ImportRules.hasEnoughSpace(neededBytes = 388 * mb, availableBytes = 420 * mb))
    }
}
