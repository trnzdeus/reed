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
import com.trnzdeus.reed.data.ComicBookmarkStore
import com.trnzdeus.reed.data.ComicDirection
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
        importer = ComicImporter(context, db.bookDao(), db.comicPageDao(), db.comicBookmarkDao(), now = { 1_000L })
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
        // fix step: each page's grid thumbnail, 160 px wide, kept with the comic (made in the background once it's added)
        importer.awaitThumbnails(result.bookId)
        assertEquals(listOf(160 to 240, 160 to 240, 160 to 240), comic.pages.map { p ->
            BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(com.trnzdeus.reed.data.comics.ComicThumbs.fileFor(p.file).path, it) }.let { it.outWidth to it.outHeight }
        })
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
        val pages = repository.comicForReading(result.bookId)!!.pages
        assertEquals(3, pages.size)
        importer.awaitThumbnails(result.bookId)
        assertTrue(pages.all { com.trnzdeus.reed.data.comics.ComicThumbs.fileFor(it.file).isFile }) // fix step: thumbnails
        // a comic added before thumbnails were kept gets the missing ones (the reader asks once it's open)
        com.trnzdeus.reed.data.comics.ComicThumbs.fileFor(pages[1].file).delete()
        assertEquals(1, com.trnzdeus.reed.data.comics.ComicThumbs.makeMissing(pages.map { it.file }))
        assertEquals(0, com.trnzdeus.reed.data.comics.ComicThumbs.makeMissing(pages.map { it.file }))
        // the same pictures again: refused at the last check
        val again = importer.prepare(ComicPick.Files(files.map(Uri::fromFile))) as ComicPrepareResult.Ready
        assertTrue(importer.import(again.comic) is ImportResult.AlreadyInLibrary)
        assertEquals(1, repository.books().first().size)
    }

    @Test
    fun aCbzWithNoPicturesOrOver2000PagesSaysWhy() = runTest {
        val empty = cbz("empty.cbz", listOf("readme.txt" to "x".toByteArray()))
        assertEquals(ComicPrepareResult.CantOpen(ComicProblem.NO_PAGES), importer.prepare(ComicPick.Files(listOf(Uri.fromFile(empty)))))
        // Step 50: over 2,000 pages is "too big", never quietly cut to the first 2,000
        val tiny = picture(4, 6)
        val big = cbz("TEST 50 big.cbz", (1..2001).map { "p$it.png" to tiny })
        assertEquals(ComicPrepareResult.CantOpen(ComicProblem.TOO_BIG), importer.prepare(ComicPick.Files(listOf(Uri.fromFile(big)))))
        assertTrue(File(context.cacheDir, "import").list().isNullOrEmpty())
    }

    private val mangaInfo = """<?xml version="1.0" encoding="utf-8"?>
        <ComicInfo><Title>The Paper Lantern</Title><Series>Reed Test Manga</Series><Number>3</Number><Writer>R. Tester</Writer>
        <Manga>YesAndRightToLeft</Manga><Pages><Page Image="2" Type="FrontCover"/><Page Image="1" Bookmark="Chapter 2"/>
        <Page Image="3" Bookmark="The duel"/></Pages></ComicInfo>"""

    @Test
    fun aComicInfoGivesTitleWriterDirectionCoverAndStartingBookmarks() = runTest {
        // page 2 is a broken picture: ComicInfo's Image numbers still point at the right pages
        val file = cbz(
            "manga.cbz",
            listOf(
                "01.png" to picture(300, 450),
                "02.png" to picture(310, 450),
                "02b.png" to "not a picture".toByteArray(),
                "03.png" to picture(320, 450),
                "04.png" to picture(330, 450),
                "ComicInfo.xml" to mangaInfo.toByteArray(),
            ),
        )
        val ready = importer.prepare(ComicPick.Files(listOf(Uri.fromFile(file)))) as ComicPrepareResult.Ready
        assertEquals("Reed Test Manga #3: The Paper Lantern", ready.comic.title)
        val result = importer.import(ready.comic) as ImportResult.Success
        val book = repository.books().first().single()
        assertEquals("R. Tester", book.author)
        val comic = repository.comicForReading(result.bookId)!!
        assertEquals(4, comic.pages.size)
        assertEquals(ComicDirection.RTL, comic.direction)
        // Images count the pictures in order (01 02 02b 03 04): Image 2 is 02b, broken and skipped, so the cover falls back
        // to page 1; Image 1 is 02.png (page 2) and Image 3 is 03.png (page 3), not shifted by the skip
        assertEquals(0, comic.coverPage)
        assertEquals(listOf(null, "Chapter 2", "The duel", null), comic.pages.map { it.label })
        assertEquals(listOf(1, 2), ComicBookmarkStore(db.comicBookmarkDao()).pages(result.bookId).first())
    }

    @Test
    fun aFrontCoverThatIsntTheFirstPictureBecomesTheCover() = runTest {
        val file = cbz(
            "manga2.cbz",
            listOf(
                "01.png" to picture(300, 450),
                "02.png" to picture(300, 450),
                "03.png" to picture(1200, 1200), // the cover: square, so the cover file shows which page it came from
                "ComicInfo.xml" to mangaInfo.toByteArray(),
            ),
        )
        val ready = importer.prepare(ComicPick.Files(listOf(Uri.fromFile(file)))) as ComicPrepareResult.Ready
        val result = importer.import(ready.comic) as ImportResult.Success
        assertEquals(2, repository.comicForReading(result.bookId)!!.coverPage)
        val book = repository.books().first().single()
        val cover = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(book.coverImagePath, it) }
        assertEquals(cover.outWidth, cover.outHeight)
    }

    @Test
    fun aBrokenComicInfoNeverStopsTheImport() = runTest {
        val file = cbz(
            "Reed_Test_Manga_(broken).cbz",
            listOf("01.png" to picture(300, 450), "02.png" to picture(300, 450), "ComicInfo.xml" to mangaInfo.take(120).toByteArray()),
        )
        val ready = importer.prepare(ComicPick.Files(listOf(Uri.fromFile(file)))) as ComicPrepareResult.Ready
        assertEquals("Reed Test Manga (broken)", ready.comic.title)
        val result = importer.import(ready.comic) as ImportResult.Success
        val comic = repository.comicForReading(result.bookId)!!
        assertEquals(2, comic.pages.size)
        assertEquals(ComicDirection.LTR, comic.direction)
        assertEquals("", repository.books().first().single().author)
    }

    @Test
    fun aFolderOrPicturesWithAComicInfoUseIt() = runTest {
        val files = listOf("a1.png", "a2.png").map { n -> File(sourceDir, n).apply { writeBytes(picture(200, 300)) } } +
            File(sourceDir, "ComicInfo.xml").apply { writeText(mangaInfo) }
        val ready = importer.prepare(ComicPick.Files(files.map(Uri::fromFile))) as ComicPrepareResult.Ready
        assertEquals("Reed Test Manga #3: The Paper Lantern", ready.comic.title)
        assertEquals(2, ready.comic.pageCount)
    }

    @Test
    fun pageBookmarksAreAddedRemovedAndGoWithTheComic() = runTest {
        val file = cbz("plain.cbz", listOf("1.png" to picture(100, 150), "2.png" to picture(100, 150), "3.png" to picture(100, 150)))
        val ready = importer.prepare(ComicPick.Files(listOf(Uri.fromFile(file)))) as ComicPrepareResult.Ready
        val id = (importer.import(ready.comic) as ImportResult.Success).bookId
        val store = ComicBookmarkStore(db.comicBookmarkDao(), now = { 7L })
        assertEquals(emptyList<Int>(), store.pages(id).first())
        store.add(id, 2)
        store.add(id, 0)
        store.add(id, 2) // twice: still one
        assertEquals(listOf(0, 2), store.pages(id).first())
        store.remove(id, 2)
        assertEquals(listOf(0), store.pages(id).first())
        // fit and direction are remembered
        repository.saveComicView(id, com.trnzdeus.reed.data.ComicFit.WIDTH, ComicDirection.RTL)
        repository.comicForReading(id)!!.let { assertEquals(com.trnzdeus.reed.data.ComicFit.WIDTH, it.fit); assertEquals(ComicDirection.RTL, it.direction) }
        // removing the comic removes its bookmarks
        BookStorage(db.bookDao(), context.filesDir, context.cacheDir).remove(id)
        assertEquals(0, db.comicBookmarkDao().count(id))
    }
}
