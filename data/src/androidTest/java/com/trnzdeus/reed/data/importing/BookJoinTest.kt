package com.trnzdeus.reed.data.importing

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.data.AudioBookmarkStore
import com.trnzdeus.reed.data.BookmarkStore
import com.trnzdeus.reed.data.db.AudioChapterEntity
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.data.db.HighlightEntity
import com.trnzdeus.reed.data.db.ReedDatabase
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/**
 * Step 43 on the emulator: joining the missing half to a book, in a throw-away database. The join keeps the book's id,
 * Library place, progress, place, bookmarks, highlights and notes; and a join that fails halfway changes nothing at all.
 */
@RunWith(AndroidJUnit4::class)
class BookJoinTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var importer: BookImporter
    private lateinit var sourceDir: File
    private val booksDir get() = File(context.filesDir, BookImporter.BOOKS_FOLDER)

    @Before
    fun setUp() {
        db = ReedDatabase.createInMemory(context)
        importer = BookImporter(context, db.bookDao(), now = { 1_000L })
        sourceDir = File(context.cacheDir, "join-test").apply { deleteRecursively(); mkdirs() }
        booksDir.deleteRecursively()
    }

    @After
    fun tearDown() {
        db.close()
        sourceDir.deleteRecursively()
        booksDir.deleteRecursively()
    }

    // ---- an ebook gains its audio

    private suspend fun ebookWithNotes(): BookEntity {
        val prepared = (importer.prepareEpub(Uri.fromFile(makeEpub("tale.epub", "A Tiny Tale"))) as PrepareResult.Ready).epub
        val id = (importer.import(prepared, emptyList()) as ImportResult.Success).bookId
        db.bookDao().saveBookmark(id, chapter = 2, sentence = 14, progress = 0.3f, updatedAt = 5)
        BookmarkStore(db.bookmarkDao()).add(id, SentenceId(3, 8))
        db.highlightDao().insert(HighlightEntity(bookId = id, startChapter = 3, startSentence = 1, startOffset = 0, endChapter = 3, endSentence = 2, endOffset = 9, note = "Remember this", createdAt = 6, updatedAt = 6))
        return db.bookDao().getById(id)!!
    }

    @Test
    fun anEbookGainingAudioKeepsItsIdPlaceBookmarksAndNotes() = runTest {
        val before = ebookWithNotes()
        val two = makeFile("02 - The Second.mp3", 2048)
        val one = makeFile("01 - The First.mp3", 1024)

        val result = importer.joinAudio(before.id, listOf(Uri.fromFile(two), Uri.fromFile(one)))

        assertEquals(ImportResult.Success(before.id, "A Tiny Tale"), result)
        val after = db.bookDao().getById(before.id)!!
        assertEquals(before.copy(audioPaths = after.audioPaths, audioNames = after.audioNames), after) // nothing else changed
        assertEquals(listOf("books/${before.id}/audio-001.mp3", "books/${before.id}/audio-002.mp3"), after.audioPaths)
        assertEquals(listOf("01 - The First.mp3", "02 - The Second.mp3"), after.audioNames) // the picked names, in order
        assertEquals(listOf(SentenceId(3, 8)), BookmarkStore(db.bookmarkDao()).observe(before.id).first().map { it.id })
        assertEquals("Remember this", db.highlightDao().observe(before.id).first().single().note)
        assertEquals(listOf("audio-001.mp3", "audio-002.mp3", "book.epub", "cover.png"), File(booksDir, before.id).list()!!.sorted())
    }

    @Test
    fun anAudioJoinThatFailsHalfwayChangesNothing() = runTest {
        val before = ebookWithNotes()
        val filesBefore = File(booksDir, before.id).list()!!.sorted()

        val result = importer.joinAudio(before.id, listOf(Uri.fromFile(makeFile("01.mp3", 1024)))) {
            throw IllegalStateException("simulated failure in the middle of the transaction")
        }

        assertTrue("expected Failed but was $result", result is ImportResult.Failed)
        assertEquals(before, db.bookDao().getById(before.id)) // the row's UPDATE was rolled back
        assertEquals(filesBefore, File(booksDir, before.id).list()!!.sorted()) // the copied audio was deleted again
        assertEquals(1, BookmarkStore(db.bookmarkDao()).observe(before.id).first().size)
        assertEquals(1, db.highlightDao().observe(before.id).first().size)
    }

    // ---- an audiobook gains its text

    private suspend fun audiobookWithBookmark(): BookEntity {
        val id = (importer.import(null, listOf(Uri.fromFile(makeFile("Wild Test - 1.mp3", 1024)))) as ImportResult.Success).bookId
        db.bookDao().saveListening(id, fileIndex = 0, positionMs = 61_000, updatedAt = 7)
        AudioBookmarkStore(db.audioBookmarkDao()).add(id, 30_000)
        db.audioChapterDao().replace(id, 7, listOf(AudioChapterEntity(bookId = id, position = 0, title = "Wild Test", startMs = 0, endMs = 60_000, epubChapter = null, epubTitle = null)))
        return db.bookDao().getById(id)!!
    }

    @Test
    fun anAudiobookGainingTextTakesTheEbooksTitleAuthorAndCover() = runTest {
        val before = audiobookWithBookmark()
        val prepared = (importer.prepareEpub(Uri.fromFile(makeEpub("wild.epub", "Call of the Wild Pair Test", "Jack London"))) as PrepareResult.Ready).epub

        val result = importer.joinEbook(before.id, prepared)

        assertEquals(ImportResult.Success(before.id, "Call of the Wild Pair Test"), result)
        val after = db.bookDao().getById(before.id)!!
        assertEquals("Call of the Wild Pair Test", after.title)
        assertEquals("Jack London", after.author)
        assertEquals("books/${before.id}/book.epub", after.epubPath)
        assertEquals("books/${before.id}/cover.png", after.coverPath)
        assertEquals(before.addedAt, after.addedAt) // its Library place
        assertEquals(61_000L, after.audioPositionMs) // its listening place
        assertEquals(0, after.chaptersVersion) // chapters are found again with the text
        assertEquals(emptyList<AudioChapterEntity>(), db.audioChapterDao().forBook(before.id))
        assertEquals(listOf(30_000L), AudioBookmarkStore(db.audioBookmarkDao()).observe(before.id).first().map { it.positionMs }) // kept until converted
        assertTrue(File(context.filesDir, after.epubPath!!).exists())
        assertTrue(!File(booksDir, "${before.id}/.join-partial").exists())
    }

    @Test
    fun anEbookJoinThatFailsHalfwayChangesNothing() = runTest {
        val before = audiobookWithBookmark()
        val filesBefore = File(booksDir, before.id).list()!!.sorted()
        val prepared = (importer.prepareEpub(Uri.fromFile(makeEpub("wild.epub", "Call of the Wild Pair Test"))) as PrepareResult.Ready).epub

        val result = importer.joinEbook(before.id, prepared) { throw IllegalStateException("simulated failure halfway") }

        assertTrue("expected Failed but was $result", result is ImportResult.Failed)
        assertEquals(before, db.bookDao().getById(before.id))
        assertEquals(filesBefore, File(booksDir, before.id).list()!!.sorted())
        assertEquals(1, db.audioChapterDao().forBook(before.id).size) // the old chapters are only removed by a saved join
        assertEquals(1, AudioBookmarkStore(db.audioBookmarkDao()).observe(before.id).first().size)
    }

    // ---- converting audio bookmarks

    @Test
    fun anAudioBookmarkIsConvertedOnlyOnceItsSentenceBookmarkIsSaved() = runTest {
        val before = audiobookWithBookmark()
        val store = BookmarkStore(db.bookmarkDao())
        store.convertAudioBookmark(before.id, 30_000, createdAt = 9, id = SentenceId(4, 2))
        assertEquals(listOf(SentenceId(4, 2) to 30_000L), store.observe(before.id).first().map { it.id to it.fromAudioMs })
        assertEquals(emptyList<Long>(), AudioBookmarkStore(db.audioBookmarkDao()).observe(before.id).first().map { it.positionMs })

        // A second audio bookmark on a sentence that's already bookmarked: merged into it, the first time kept
        AudioBookmarkStore(db.audioBookmarkDao()).add(before.id, 31_000)
        store.convertAudioBookmark(before.id, 31_000, createdAt = 10, id = SentenceId(4, 2))
        assertEquals(listOf(SentenceId(4, 2) to 30_000L), store.observe(before.id).first().map { it.id to it.fromAudioMs })
        assertEquals(0, AudioBookmarkStore(db.audioBookmarkDao()).observe(before.id).first().size)
    }

    @Test
    fun removingAJoinedBookRemovesItsAudioBookmarksToo() = runTest {
        val before = audiobookWithBookmark()
        db.bookDao().removeEverything(before.id)
        assertEquals(0, AudioBookmarkStore(db.audioBookmarkDao()).observe(before.id).first().size)
        assertNull(db.bookDao().getById(before.id))
    }

    // ---- Step 43's fixes

    @Test
    fun theSameAudiobookTwiceIsRefused() = runTest {
        val tone = realMp3("Tiny Tone - 01.mp3")
        val first = importer.import(null, listOf(Uri.fromFile(tone)))
        assertTrue("expected Success but was $first", first is ImportResult.Success)
        assertEquals("Tiny Tone Test", (first as ImportResult.Success).title) // the album tag
        assertEquals(listOf("Tiny Tone - 01.mp3"), db.bookDao().getById(first.bookId)!!.audioNames) // the picked name is kept

        val again = importer.import(null, listOf(Uri.fromFile(realMp3("copy of the tone.mp3"))))
        assertEquals(ImportResult.AlreadyInLibrary("Tiny Tone Test"), again)
        assertEquals(1, db.bookDao().count())
        assertNotEquals(0, File(booksDir, first.bookId).list()!!.size)
    }

    private fun realMp3(name: String) = File(sourceDir, name).apply {
        InstrumentationRegistry.getInstrumentation().context.assets.open("tone-4s.mp3").use { input -> outputStream().use { input.copyTo(it) } }
    }

    private fun makeFile(name: String, sizeBytes: Int) =
        File(sourceDir, name).apply { writeBytes(Random(name.hashCode()).nextBytes(sizeBytes)) }

    /** A tiny but valid EPUB with a PNG cover (as in BookImporterTest). */
    private fun makeEpub(name: String, title: String, author: String = "Ada Example") = File(sourceDir, name).apply {
        val opf = """<?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bid">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="bid">urn:uuid:$name</dc:identifier><dc:title>$title</dc:title><dc:creator>$author</dc:creator>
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
        val TINY_PNG: ByteArray = intArrayOf(
            0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4,
            0x89, 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54, 0x78, 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4, 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE,
            0x42, 0x60, 0x82,
        ).map { it.toByte() }.toByteArray()
    }
}
