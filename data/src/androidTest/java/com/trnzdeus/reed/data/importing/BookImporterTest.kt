package com.trnzdeus.reed.data.importing

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.db.ReedDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** Runs on the emulator: imports real (small) files from a temporary folder into a throw-away database. */
@RunWith(AndroidJUnit4::class)
class BookImporterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var importer: BookImporter
    private lateinit var sourceDir: File
    private val booksDir get() = File(context.filesDir, BookImporter.BOOKS_FOLDER)

    @Before
    fun setUp() {
        db = ReedDatabase.createInMemory(context, seed = false)
        importer = BookImporter(context, db.bookDao(), now = { 1_000L })
        sourceDir = File(context.cacheDir, "import-test").apply { deleteRecursively(); mkdirs() }
        booksDir.deleteRecursively()
    }

    @After
    fun tearDown() {
        db.close()
        sourceDir.deleteRecursively()
        booksDir.deleteRecursively()
    }

    @Test
    fun importsEpubAndAudioIntoPrivateStorage() = runTest {
        val epub = makeZip("My_ Test Book -.epub")
        // Chosen in the "wrong" order on purpose: the importer must sort chapter 2 before chapter 10
        val chapter10 = makeFile("Chapter 10.mp3", 3 * 1024 * 1024)
        val chapter2 = makeFile("Chapter 2.mp3", 3 * 1024 * 1024)
        val progress = mutableListOf<ImportProgress>()

        val result = importer.import(Uri.fromFile(epub), listOf(Uri.fromFile(chapter10), Uri.fromFile(chapter2))) {
            progress += it
        }

        assertTrue("expected Success but was $result", result is ImportResult.Success)
        val book = db.bookDao().getById((result as ImportResult.Success).bookId)
        assertNotNull(book)
        assertEquals("My Test Book", book!!.title)
        assertEquals("books/${book.id}/book.epub", book.epubPath)
        assertEquals(listOf("books/${book.id}/audio-001.mp3", "books/${book.id}/audio-002.mp3"), book.audioPaths)
        assertEquals(0f, book.progress)

        // The copies are byte-for-byte identical, and in chapter order
        assertArrayEquals(epub.readBytes(), File(context.filesDir, book.epubPath).readBytes())
        assertArrayEquals(chapter2.readBytes(), File(context.filesDir, book.audioPaths[0]).readBytes())
        assertArrayEquals(chapter10.readBytes(), File(context.filesDir, book.audioPaths[1]).readBytes())

        // Progress was reported, ending with the last file complete; no temporary folder left behind
        assertEquals(3, progress.last().fileNumber)
        assertEquals(progress.last().totalBytes, progress.last().copiedBytes)
        assertTrue(booksDir.listFiles()!!.none { it.name.endsWith(".partial") })
    }

    @Test
    fun rejectsFakeEpubAndLeavesNothingBehind() = runTest {
        val notAZip = File(sourceDir, "not-a-book.epub").apply { writeText("I am just text") }
        val audio = makeFile("audio.mp3", 1024)

        val result = importer.import(Uri.fromFile(notAZip), listOf(Uri.fromFile(audio)))

        assertEquals(ImportResult.NotAnEpub("not-a-book.epub"), result)
        assertEquals(0, db.bookDao().count())
        assertTrue(booksDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun rejectsUnsupportedAudio() = runTest {
        val epub = makeZip("book.epub")
        val ogg = makeFile("song.ogg", 1024)

        val result = importer.import(Uri.fromFile(epub), listOf(Uri.fromFile(ogg)))

        assertEquals(ImportResult.UnsupportedAudio("song.ogg"), result)
        assertEquals(0, db.bookDao().count())
    }

    private fun makeFile(name: String, sizeBytes: Int) =
        File(sourceDir, name).apply { writeBytes(Random(name.hashCode()).nextBytes(sizeBytes)) }

    /** A tiny real ZIP file (EPUBs are ZIPs), so it passes the "starts with PK" check. */
    private fun makeZip(name: String) = File(sourceDir, name).apply {
        ZipOutputStream(outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("mimetype"))
            zip.write("application/epub+zip".toByteArray())
            zip.closeEntry()
        }
    }
}
