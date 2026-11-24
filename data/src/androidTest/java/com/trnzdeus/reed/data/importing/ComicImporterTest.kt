package com.trnzdeus.reed.data.importing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.BookKind
import com.trnzdeus.reed.data.BookStorage
import com.trnzdeus.reed.data.RoomLibraryRepository
import com.trnzdeus.reed.data.comics.ComicFormat
import com.trnzdeus.reed.data.db.ReedDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Step 48, on the emulator: a real (tiny, made-up) CBZ and a set of pictures imported into a throw-away database. */
@RunWith(AndroidJUnit4::class)
class ComicImporterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var importer: ComicImporter
    private lateinit var repository: RoomLibraryRepository
    private lateinit var sourceDir: File
    private val booksDir get() = File(context.filesDir, BookImporter.BOOKS_FOLDER)

    @Before
    fun setUp() {
        db = ReedDatabase.createInMemory(context)
        importer = ComicImporter(context, db.bookDao(), db.comicPageDao(), now = { 1_000L })
        repository = RoomLibraryRepository(db.bookDao(), context.filesDir, now = { 2_000L }, comicPageDao = db.comicPageDao())
        sourceDir = File(context.cacheDir, "comic-test").apply { deleteRecursively(); mkdirs() }
        booksDir.deleteRecursively()
    }

    @After
    fun tearDown() {
        db.close()
        sourceDir.deleteRecursively()
        booksDir.deleteRecursively()
    }

    private fun picture(w: Int, h: Int, format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG): ByteArray {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 180, 140)) }
        return ByteArrayOutputStream().also { bitmap.compress(format, 80, it) }.toByteArray().also { bitmap.recycle() }
    }

    private fun cbz(name: String, entries: List<Pair<String, ByteArray>>) = File(sourceDir, name).also { f ->
        ZipOutputStream(f.outputStream()).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }

    @Test
    fun aCbzBecomesAComicWithItsPagesInOrderACoverAndAPlace() = runTest {
        val file = cbz(
            "Harbour_Lights.cbz",
            listOf(
                "page10.jpg" to picture(300, 450, Bitmap.CompressFormat.JPEG),
                "page2.png" to picture(300, 450),
                "page1.png" to picture(1200, 1800),
                "__MACOSX/._page1.png" to ByteArray(20),
                ".DS_Store" to ByteArray(20),
                "info.txt" to "hi".toByteArray(),
            ),
        )
        val ready = importer.prepare(ComicPick.Files(listOf(Uri.fromFile(file)))) as ComicPrepareResult.Ready
        assertEquals("Harbour Lights", ready.comic.title)
        assertEquals(3, ready.comic.pageCount)
        val result = importer.import(ready.comic) as ImportResult.Success

        val book = repository.books().first().single()
        assertEquals(BookKind.COMIC, book.kind)
        assertEquals(3, book.pageCount)
        assertFalse(book.started)
        val comic = repository.comicForReading(result.bookId)!!
        assertEquals(listOf(1200 to 1800, 300 to 450, 300 to 450), comic.pages.map { it.width to it.height })
        assertEquals(listOf("0001.png", "0002.png", "0003.jpg"), comic.pages.map { it.file.name })
        assertTrue(comic.pages.all { it.file.exists() })
        assertNull(comic.page)
        // the cover: page 1, made small
        val cover = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(book.coverImagePath, it) }
        assertEquals(600, cover.outWidth)
        assertEquals(900, cover.outHeight)

        // the place is saved and comes back; progress follows
        repository.saveComicPage(result.bookId, 1, comic.pages.size)
        assertEquals(1, repository.comicForReading(result.bookId)!!.page)
        val after = repository.books().first().single()
        assertTrue(after.started)
        assertEquals(2f / 3, after.progress, 1e-4f)
        assertEquals(2_000L, after.comicAt)

        // the same CBZ again is refused
        assertTrue(importer.prepare(ComicPick.Files(listOf(Uri.fromFile(file)))) is ComicPrepareResult.AlreadyInLibrary)

        // removing it removes its pages, rows and folder
        BookStorage(db.bookDao(), context.filesDir, context.cacheDir).remove(result.bookId)
        assertEquals(0, db.comicPageDao().count(result.bookId))
        assertFalse(File(booksDir, result.bookId).exists())
    }

    @Test
    fun severalPicturesBecomeOneComicInNaturalOrder() = runTest {
        val files = listOf("harbour-10.png", "harbour-2.png", "harbour-1.png").map { n -> File(sourceDir, n).apply { writeBytes(picture(200, 300)) } }
        val ready = importer.prepare(ComicPick.Files(files.map(Uri::fromFile))) as ComicPrepareResult.Ready
        assertEquals("Harbour", ready.comic.title)
        assertEquals("3 pictures", ready.comic.label)
        val result = importer.import(ready.comic) as ImportResult.Success
        assertEquals(3, repository.comicForReading(result.bookId)!!.pages.size)
        // the same pictures again: refused at the last check
        val again = importer.prepare(ComicPick.Files(files.map(Uri::fromFile))) as ComicPrepareResult.Ready
        assertTrue(importer.import(again.comic) is ImportResult.AlreadyInLibrary)
        assertEquals(1, repository.books().first().size)
    }

    @Test
    fun formatsNotSupportedYetSayComingSoon() = runTest {
        val rar = File(sourceDir, "x.cbr").apply { writeBytes("Rar!\u001a\u0007\u0000 rest".toByteArray()) }
        assertEquals(ComicPrepareResult.ComingSoon(ComicFormat.CBR), importer.prepare(ComicPick.Files(listOf(Uri.fromFile(rar)))))
        val pdf = File(sourceDir, "x.pdf").apply { writeBytes("%PDF-1.7 rest".toByteArray()) }
        assertEquals(ComicPrepareResult.ComingSoon(ComicFormat.PDF), importer.prepare(ComicPick.Files(listOf(Uri.fromFile(pdf)))))
        val empty = cbz("empty.cbz", listOf("readme.txt" to "x".toByteArray()))
        assertTrue(importer.prepare(ComicPick.Files(listOf(Uri.fromFile(empty)))) is ComicPrepareResult.NoPictures)
    }
}
