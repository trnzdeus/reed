package com.trnzdeus.reed.data.importing

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** The join is all or nothing: whichever step fails, no new file is left and nothing is "saved". */
class JoinStepsTest {

    private lateinit var folder: File
    private lateinit var stageDir: File
    private var saved = false
    private var tidied = false

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("join").toFile()
        File(folder, "audio-001.mp3").writeText("old audio")
        File(folder, "cover.jpg").writeText("old cover")
        stageDir = File(folder, ".join-partial")
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun join(failAt: String?): String = runBlocking {
        JoinSteps.run(
            stage = {
                stageDir.mkdirs()
                val epub = File(stageDir, "book.epub").apply { writeText("epub") }
                if (failAt == "stage") throw IOException("copy failed")
                listOf(epub, File(stageDir, "cover.jpg").apply { writeText("new cover") })
            },
            moveIn = { from ->
                if (failAt == "move" && from.name == "cover.jpg") throw IOException("move failed") // the second file
                File(folder, JoinSteps.freeName(folder, from.name)).also { from.renameTo(it) }
            },
            save = { moved ->
                if (failAt == "save") throw IllegalStateException("transaction failed")
                saved = true
                moved.joinToString { it.name }
            },
            afterSaved = { tidied = true; stageDir.deleteRecursively() },
            discard = { files -> files.forEach(File::delete); stageDir.deleteRecursively() },
        )
    }

    private fun assertNothingLeft() {
        assertFalse(saved)
        assertFalse(tidied)
        assertEquals(setOf("audio-001.mp3", "cover.jpg"), folder.list()!!.toSet())
        assertEquals("old cover", File(folder, "cover.jpg").readText())
    }

    @Test
    fun aJoinThatWorksMovesTheFilesInUnderFreeNames() {
        assertEquals("book.epub, cover-2.jpg", join(null))
        assertTrue(saved)
        assertTrue(tidied)
        assertEquals(setOf("audio-001.mp3", "cover.jpg", "book.epub", "cover-2.jpg"), folder.list()!!.toSet())
    }

    @Test
    fun aFailedCopyLeavesNothing() {
        try { join("stage"); fail() } catch (e: IOException) { }
        assertNothingLeft()
    }

    @Test
    fun aFailedMoveHalfwayLeavesNothing() {
        try { join("move"); fail() } catch (e: IOException) { }
        assertNothingLeft()
    }

    @Test
    fun aFailedTransactionLeavesNothing() {
        try { join("save"); fail() } catch (e: IllegalStateException) { }
        assertNothingLeft()
    }

    @Test
    fun freeNamesNeverClash() {
        assertEquals("book.epub", JoinSteps.freeName(folder, "book.epub"))
        assertEquals("cover-2.jpg", JoinSteps.freeName(folder, "cover.jpg"))
        File(folder, "cover-2.jpg").writeText("x")
        assertEquals("cover-3.jpg", JoinSteps.freeName(folder, "cover.jpg"))
    }
}
