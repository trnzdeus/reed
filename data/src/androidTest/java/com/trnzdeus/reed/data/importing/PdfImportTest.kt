package com.trnzdeus.reed.data.importing

import android.app.ActivityManager
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.archive.ArchiveClient
import com.trnzdeus.reed.data.RoomLibraryRepository
import com.trnzdeus.reed.data.comics.PdfUnits
import com.trnzdeus.reed.data.db.ReedDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Step 50, on the emulator: PDF comics imported through the real ":archive" helper process (which draws every page once
 * with Android's PdfRenderer), from the tiny test PDFs in assets/archives and PDFs made here with Android's PdfDocument.
 * Every failure must leave no book, no partial folder and nothing in cache/import.
 */
@RunWith(AndroidJUnit4::class)
class PdfImportTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private lateinit var repository: RoomLibraryRepository
    private lateinit var sourceDir: File
    private val booksDir get() = File(context.filesDir, BookImporter.BOOKS_FOLDER)
    private val tempDir get() = File(context.cacheDir, "import")

    private fun importer(stallMs: Long = 10_000) =
        ComicImporter(context, db.bookDao(), db.comicPageDao(), db.comicBookmarkDao(), now = { 1_000L }, archives = ArchiveClient(context, stallMs = stallMs))

    @Before
    fun setUp() {
        db = ReedDatabase.createInMemory(context)
        repository = RoomLibraryRepository(db.bookDao(), context.filesDir, now = { 2_000L }, comicPageDao = db.comicPageDao())
        sourceDir = File(context.cacheDir, "pdf-test").apply { deleteRecursively(); mkdirs() }
        booksDir.deleteRecursively()
        tempDir.deleteRecursively()
    }

    @After
    fun tearDown() {
        db.close()
        sourceDir.deleteRecursively()
        booksDir.deleteRecursively()
    }

    private fun asset(name: String, `as`: String = name): Uri {
        val out = File(sourceDir, `as`)
        InstrumentationRegistry.getInstrumentation().context.assets.open("archives/$name").use { i -> out.outputStream().use { i.copyTo(it) } }
        return Uri.fromFile(out)
    }

    /** A PDF of [pages] pages made here (Android's own PdfDocument): each a numbered frame with some lines. */
    private fun madePdf(name: String, pages: Int, w: Int = 200, h: Int = 300): Uri {
        val doc = PdfDocument()
        val paint = Paint().apply { color = Color.BLACK; strokeWidth = 0.5f; textSize = 24f }
        for (i in 1..pages) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i).create())
            val c = page.canvas
            c.drawRect(5f, 5f, w - 5f, h - 5f, paint.apply { style = Paint.Style.STROKE })
            for (x in 10 until w - 10 step 6) c.drawLine(x.toFloat(), 40f, x.toFloat(), h - 40f, paint)
            c.drawText("$i", 12f, 32f, paint.apply { style = Paint.Style.FILL })
            doc.finishPage(page)
        }
        val out = File(sourceDir, name)
        out.outputStream().use { doc.writeTo(it) }
        doc.close()
        return Uri.fromFile(out)
    }

    private fun nothingLeftBehind() {
        assertTrue("temporary copies left: ${tempDir.list()?.toList()}", tempDir.list().isNullOrEmpty())
        assertTrue("partial folders left: ${booksDir.list()?.toList()}", booksDir.list().orEmpty().none { it.endsWith(".partial") })
    }

    private fun helperPid(): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.runningAppProcesses?.firstOrNull { it.processName == context.packageName + ":archive" }?.pid ?: 0
    }

    private suspend fun theHelperIsGone() {
        repeat(40) { if (helperPid() == 0) return; delay(100) }
        fail("the :archive helper is still running")
    }

    @Test
    fun aPdfBecomesAComicWithThumbnailsACoverAndItsPageSizes() = runBlocking {
        val importer = importer()
        val ready = importer.prepare(ComicPick.Files(listOf(asset("tiny-mixed.pdf", "Harbour_Lights-02 TEST 50.pdf")))) as ComicPrepareResult.Ready
        assertEquals("Harbour Lights 02 TEST 50", ready.comic.title) // the cleaned file name, never the PDF's own title
        assertEquals(4, ready.comic.pageCount)
        val seen = mutableListOf<Int>()
        val result = importer.import(ready.comic) { done, total -> seen += done; assertEquals(4, total) } as ImportResult.Success
        assertEquals(listOf(1, 2, 3, 4), seen) // "Adding… 1 of 4 pages"…
        val comic = repository.comicForReading(result.bookId)!!
        val pdf = assertNotNullFile(comic.pdf)
        assertTrue(pdf.length() > 0)
        // sizes in units (the spread, the biggest page, 16,384 wide): a comic page, the spread twice as wide, a small
        // square, a comic page
        val k = 16_384f / 954f
        assertEquals(listOf(PdfUnits.size(477f, 738f, k), PdfUnits.size(954f, 738f, k), PdfUnits.size(300f, 300f, k), PdfUnits.size(477f, 738f, k)),
            comic.pages.map { it.width to it.height })
        // every page's thumbnail, drawn on white (a PDF page is transparent), and the cover
        for (p in comic.pages) {
            val b = BitmapFactory.decodeFile(p.file.path)
            assertNotNull(p.file.path, b)
            assertEquals(320, b.width)
            val corner = b.getPixel(1, b.height - 2)
            assertTrue("thumbnail corner ${Integer.toHexString(corner)}", Color.red(corner) > 240 && Color.green(corner) > 240 && Color.blue(corner) > 240)
            b.recycle()
        }
        val book = repository.books().first().single()
        assertEquals("", book.author)
        assertEquals(600, BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(book.coverImagePath, it) }.outWidth)
        nothingLeftBehind()
        theHelperIsGone()
        // the same PDF again is refused
        assertTrue(importer.prepare(ComicPick.Files(listOf(asset("tiny-mixed.pdf", "again.pdf")))) is ComicPrepareResult.AlreadyInLibrary)
        nothingLeftBehind()
    }

    @Test
    fun badPdfsGetTheirOwnMessageAndLeaveNothingBehind() = runBlocking {
        val importer = importer()
        assertEquals(ComicPrepareResult.CantOpen(ComicProblem.PROTECTED), importer.prepare(ComicPick.Files(listOf(asset("tiny-locked.pdf")))))
        nothingLeftBehind()
        assertEquals(ComicPrepareResult.CantOpen(ComicProblem.DAMAGED), importer.prepare(ComicPick.Files(listOf(asset("README.md", "not really.pdf")))))
        nothingLeftBehind()
        // cut in half: the damage shows when it's opened or, at the latest, when its pages are drawn
        val problem = when (val r = importer.prepare(ComicPick.Files(listOf(asset("tiny-cut.pdf"))))) {
            is ComicPrepareResult.CantOpen -> r.problem
            is ComicPrepareResult.Ready -> (importer.import(r.comic) as? ImportResult.ComicCantOpen)?.problem
            else -> null
        }
        assertEquals(ComicProblem.DAMAGED, problem)
        nothingLeftBehind()
        assertEquals(0, repository.books().first().size)
    }

    @Test
    fun overTwoThousandPagesIsTooBig() = runBlocking {
        val uri = madePdf("Many Pages TEST 50.pdf", 2001, 20, 30)
        assertEquals(ComicPrepareResult.CantOpen(ComicProblem.TOO_BIG), importer().prepare(ComicPick.Files(listOf(uri))))
        nothingLeftBehind()
    }

    @Test
    fun cancelHalfwayLeavesNothingAndEndsTheHelper() = runBlocking {
        val importer = importer()
        val ready = importer.prepare(ComicPick.Files(listOf(madePdf("Big TEST 50.pdf", 400)))) as ComicPrepareResult.Ready
        var cancelled = false
        try {
            coroutineScope {
                async(Dispatchers.IO) { importer.import(ready.comic) { done, _ -> if (done >= 2) this@coroutineScope.cancel() } }.await()
            }
        } catch (e: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        withContext(Dispatchers.IO) { theHelperIsGone() }
        nothingLeftBehind()
        assertEquals(0, repository.books().first().size)
    }

    @Test
    fun theHelperDyingWhileDrawingIsADamagedFile() = runBlocking {
        val importer = importer()
        val ready = importer.prepare(ComicPick.Files(listOf(madePdf("Big TEST 50.pdf", 400)))) as ComicPrepareResult.Ready
        // frozen first (so it can't finish in the meantime), then killed: as if Android's PDF engine crashed on a page
        val result = importer.import(ready.comic) { done, _ ->
            if (done == 2) helperPid().takeIf { it > 0 }?.let { Process.sendSignal(it, 19); Process.killProcess(it) }
        }
        assertEquals(ImportResult.ComicCantOpen(ComicProblem.DAMAGED), result)
        nothingLeftBehind()
        assertEquals(0, repository.books().first().size)
    }

    @Test
    fun aPageThatHangsTheEngineIsEndedByTheStallWatch() = runBlocking {
        val importer = importer(stallMs = 2_000)
        val ready = importer.prepare(ComicPick.Files(listOf(madePdf("Big TEST 50.pdf", 400)))) as ComicPrepareResult.Ready
        val started = System.nanoTime()
        val result = importer.import(ready.comic) { done, _ -> if (done == 2) helperPid().takeIf { it > 0 }?.let { Process.sendSignal(it, 19) } }
        val seconds = (System.nanoTime() - started) / 1e9
        assertEquals(ImportResult.ComicCantOpen(ComicProblem.DAMAGED), result)
        assertTrue("took $seconds s", seconds in 1.5..8.0)
        withContext(Dispatchers.IO) { theHelperIsGone() }
        nothingLeftBehind()
    }

    private fun assertNotNullFile(f: File?): File { assertNotNull(f); return f!! }
}
