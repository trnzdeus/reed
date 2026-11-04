package com.trnzdeus.reed.audio

import com.trnzdeus.reed.data.AudioPosition
import com.trnzdeus.reed.data.ListenableBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class PlaybackQueueTest {

    private fun book(files: Int, position: AudioPosition?) = ListenableBook(
        id = "b1", title = "T", author = "A", coverImagePath = null,
        audioFiles = (1..files).map { File("/books/b1/audio-00$it.mp3") }, position = position,
    )

    @Test
    fun `starts where listening stopped`() {
        val queue = PlaybackQueue.from(book(3, AudioPosition(2, 61_000)))!!
        assertEquals(AudioPosition(2, 61_000), queue.start)
        assertEquals(listOf("/books/b1/audio-001.mp3", "/books/b1/audio-002.mp3", "/books/b1/audio-003.mp3"), queue.filePaths)
    }

    @Test
    fun `never listened starts at the beginning`() {
        assertEquals(AudioPosition(0, 0), PlaybackQueue.from(book(1, null))!!.start)
    }

    @Test
    fun `a saved position that no longer fits is made safe`() {
        assertEquals(AudioPosition(0, 0), PlaybackQueue.from(book(1, AudioPosition(5, 10_000)))!!.start) // file gone
        assertEquals(AudioPosition(0, 0), PlaybackQueue.from(book(1, AudioPosition(0, -4)))!!.start)     // negative time
    }

    @Test
    fun `no audio files means nothing to play`() {
        assertNull(PlaybackQueue.from(book(0, null)))
    }

    @Test
    fun `item ids lead back to the book`() {
        val queue = PlaybackQueue.from(book(2, null))!!
        assertEquals("b1#1", queue.mediaId(1))
        assertEquals("b1", PlaybackQueue.bookIdOf(queue.mediaId(1)))
        assertEquals("a#b", PlaybackQueue.bookIdOf("a#b#0")) // only the last part is the file number
    }
}
