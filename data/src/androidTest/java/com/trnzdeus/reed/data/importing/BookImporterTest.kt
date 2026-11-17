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

/** Runs on the emulator: imports real (tiny, made-up) files from a temporary folder into a throw-away database. */
@RunWith(AndroidJUnit4::class)
class BookImporterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var importer: BookImporter
    private lateinit var sourceDir: File
    private val booksDir get() = File(context.filesDir, BookImporter.BOOKS_FOLDER)

    @Before
    fun setUp() {
        db = ReedDatabase.createInMemory(context)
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
    fun importsRealTitleAuthorCoverAndAudio() = runTest {
        val epub = makeEpub("my_file -.epub", title = "A Tiny Tale", author = "Ada Example", id = "urn:uuid:tiny-1")
        // Chosen in the "wrong" order on purpose: the importer must sort chapter 2 before chapter 10
        val chapter10 = makeFile("Chapter 10.mp3", 3 * 1024 * 1024)
        val chapter2 = makeFile("Chapter 2.mp3", 3 * 1024 * 1024)
        val progress = mutableListOf<ImportProgress>()

        val prepared = (importer.prepareEpub(Uri.fromFile(epub)) as PrepareResult.Ready).epub
        assertEquals("A Tiny Tale", prepared.title)
        assertEquals("Ada Example", prepared.author)

        val result = importer.import(prepared, listOf(Uri.fromFile(chapter10), Uri.fromFile(chapter2))) { progress += it }

        assertTrue("expected Success but was $result", result is ImportResult.Success)
        val book = db.bookDao().getById((result as ImportResult.Success).bookId)
        assertNotNull(book)
        assertEquals("A Tiny Tale", book!!.title)     // from inside the EPUB, not the file name
        assertEquals("Ada Example", book.author)
        assertEquals("urn:uuid:tiny-1", book.epubIdentifier)
        assertEquals("books/${book.id}/cover.png", book.coverPath)
        assertEquals(listOf("books/${book.id}/audio-001.mp3", "books/${book.id}/audio-002.mp3"), book.audioPaths)

        // The copies are byte-for-byte identical, and in chapter order; the cover came out of the EPUB intact
        assertArrayEquals(epub.readBytes(), File(context.filesDir, book.epubPath!!).readBytes())
        assertArrayEquals(chapter2.readBytes(), File(context.filesDir, book.audioPaths[0]).readBytes())
        assertArrayEquals(chapter10.readBytes(), File(context.filesDir, book.audioPaths[1]).readBytes())
        assertArrayEquals(TINY_PNG, File(context.filesDir, book.coverPath!!).readBytes())

        // Progress was reported; no temporary files left behind
        assertEquals(2, progress.last().fileNumber)
        assertEquals(progress.last().totalBytes, progress.last().copiedBytes)
        assertTrue(booksDir.listFiles()!!.none { it.name.endsWith(".partial") })
    }

    @Test
    fun anEbookAloneIsImportedWithNoAudio() = runTest {
        val epub = makeEpub("tale.epub", title = "A Tiny Tale", author = "Ada Example", id = "urn:uuid:tiny-ebook")
        val prepared = (importer.prepareEpub(Uri.fromFile(epub)) as PrepareResult.Ready).epub

        val result = importer.import(prepared, emptyList())

        assertTrue("expected Success but was $result", result is ImportResult.Success)
        val book = db.bookDao().getById((result as ImportResult.Success).bookId)!!
        assertEquals(emptyList<String>(), book.audioPaths) // an ebook-only book (Step 42)
        assertArrayEquals(epub.readBytes(), File(context.filesDir, book.epubPath!!).readBytes())
        assertEquals(listOf("book.epub", "cover.png"), File(booksDir, book.id).list()!!.sorted())
    }

    @Test
    fun anAudiobookAloneIsImportedWithItsTitleFromTheFiles() = runTest {
        // Files with no tags at all (these test files aren't real audio): the title comes from what their names share
        val two = makeFile("Wild Test - 2.mp3", 1024)
        val ten = makeFile("Wild Test - 10.mp3", 2048)

        val result = importer.import(null, listOf(Uri.fromFile(ten), Uri.fromFile(two)))

        assertTrue("expected Success but was $result", result is ImportResult.Success)
        val book = db.bookDao().getById((result as ImportResult.Success).bookId)!!
        assertEquals("Wild Test", book.title)
        assertEquals("", book.author)
        assertEquals(null, book.epubPath) // an audiobook-only book (Step 42b)
        assertEquals(null, book.coverPath) // no picture in the files: the generated cover is drawn
        assertArrayEquals(two.readBytes(), File(context.filesDir, book.audioPaths[0]).readBytes()) // "2" before "10"
        assertEquals(listOf("audio-001.mp3", "audio-002.mp3"), File(booksDir, book.id).list()!!.sorted())
    }

    @Test
    fun sameBookTwiceIsRefusedBeforeAskingForAudio() = runTest {
        val epub = makeEpub("book.epub", title = "Only Once", author = "A", id = "urn:uuid:once")
        val audio = makeFile("audio.mp3", 1024)
        val first = (importer.prepareEpub(Uri.fromFile(epub)) as PrepareResult.Ready).epub
        assertTrue(importer.import(first, listOf(Uri.fromFile(audio))) is ImportResult.Success)

        // Same EPUB again (even under another file name): refused at step 1
        val again = epub.copyTo(File(sourceDir, "renamed copy.epub"))
        assertEquals(PrepareResult.AlreadyInLibrary("Only Once"), importer.prepareEpub(Uri.fromFile(again)))
        assertEquals(1, db.bookDao().count())
    }

    @Test
    fun rejectsFakeEpubAndLeavesNothingBehind() = runTest {
        val notAZip = File(sourceDir, "not-a-book.epub").apply { writeText("I am just text") }

        assertEquals(PrepareResult.NotAnEpub("not-a-book.epub"), importer.prepareEpub(Uri.fromFile(notAZip)))
        assertEquals(0, db.bookDao().count())
        assertTrue(booksDir.listFiles().isNullOrEmpty())
        assertTrue(File(context.cacheDir, "import").listFiles().isNullOrEmpty())
    }

    @Test
    fun rejectsUnsupportedAudio() = runTest {
        val prepared = (importer.prepareEpub(Uri.fromFile(makeEpub("b.epub"))) as PrepareResult.Ready).epub

        val result = importer.import(prepared, listOf(Uri.fromFile(makeFile("song.ogg", 1024))))

        assertEquals(ImportResult.UnsupportedAudio("song.ogg"), result)
        assertEquals(0, db.bookDao().count())
    }

    private fun makeFile(name: String, sizeBytes: Int) =
        File(sourceDir, name).apply { writeBytes(Random(name.hashCode()).nextBytes(sizeBytes)) }

    /** A tiny but valid EPUB: container.xml → OPF with title, author, identifier and a PNG cover. */
    private fun makeEpub(
        name: String,
        title: String = "Test Book",
        author: String = "Test Author",
        id: String = "urn:uuid:$name",
    ) = File(sourceDir, name).apply {
        val opf = """<?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bid">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="bid">$id</dc:identifier><dc:title>$title</dc:title><dc:creator>$author</dc:creator>
              </metadata>
              <manifest><item id="c" href="cover.png" media-type="image/png" properties="cover-image"/></manifest>
            </package>"""
        val container = """<?xml version="1.0"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
            </container>"""
        ZipOutputStream(outputStream()).use { zip ->
            mapOf(
                "mimetype" to "application/epub+zip".toByteArray(),
                "META-INF/container.xml" to container.toByteArray(),
                "OEBPS/content.opf" to opf.toByteArray(),
                "OEBPS/cover.png" to TINY_PNG,
            ).forEach { (path, bytes) -> zip.putNextEntry(ZipEntry(path)); zip.write(bytes); zip.closeEntry() }
        }
    }

    private companion object {
        /** A real 1×1 pixel PNG image. */
        val TINY_PNG: ByteArray = intArrayOf(
            0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4,
            0x89, 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54, 0x78, 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4, 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE,
            0x42, 0x60, 0x82,
        ).map { it.toByte() }.toByteArray()
    }
}
