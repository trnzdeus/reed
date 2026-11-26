package com.trnzdeus.reed.data.importing

import android.app.ActivityManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.archive.ArchiveClient
import com.trnzdeus.reed.data.BookStorage
import com.trnzdeus.reed.data.RoomLibraryRepository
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Step 49, on the emulator: CBR (RAR4 and RAR5), CB7 (solid and not) and CBT imported through the real ":archive"
 * helper process and libarchive, from the tiny test files in assets/archives (their README). Every failure must leave
 * no book, no partial folder and nothing in cache/import.
 */
@RunWith(AndroidJUnit4::class)
class ArchiveImportTest {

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
        sourceDir = File(context.cacheDir, "archive-test").apply { deleteRecursively(); mkdirs() }
        booksDir.deleteRecursively()
        tempDir.deleteRecursively()
    }

    @After
    fun tearDown() {
        db.close()
        sourceDir.deleteRecursively()
        booksDir.deleteRecursively()
    }

    /** A test archive copied out of the test APK (as [as], so its name can differ from the asset's). */
    private fun asset(name: String, `as`: String = name): Uri {
        val out = File(sourceDir, `as`)
        InstrumentationRegistry.getInstrumentation().context.assets.open("archives/$name").use { i -> out.outputStream().use { i.copyTo(it) } }
        return Uri.fromFile(out)
    }

    private fun nothingLeftBehind() {
        assertTrue("temporary copies left: ${tempDir.list()?.toList()}", tempDir.list().isNullOrEmpty())
        assertTrue("partial folders left: ${booksDir.list()?.toList()}", booksDir.list().orEmpty().none { it.endsWith(".partial") })
    }

    private suspend fun theHelperIsGone() {
        repeat(40) { if (helperPid() == 0) return; delay(100) }
        fail("the :archive helper is still running")
    }

    private fun helperPid(): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.runningAppProcesses?.firstOrNull { it.processName == context.packageName + ":archive" }?.pid ?: 0
    }

    /**
     * A plain tar of [pages] small pictures, written here (a ustar header per file, data padded to 512 bytes, two empty
     * blocks at the end): big enough that the helper is still working when a test stops or freezes it.
     */
    private fun bigTar(pages: Int = 1500): Uri {
        val bitmap = android.graphics.Bitmap.createBitmap(16, 24, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.GRAY) }
        val png = java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val out = File(sourceDir, "Many Pages.cbt")
        out.outputStream().buffered().use { o ->
            for (i in 1..pages) {
                val h = ByteArray(512)
                fun put(at: Int, s: String) = s.toByteArray(Charsets.US_ASCII).copyInto(h, at)
                put(0, "pages/p$i.png"); put(100, "0000644"); put(108, "0000000"); put(116, "0000000")
                put(124, "%011o".format(png.size)); put(136, "00000000000"); h[156] = '0'.code.toByte(); put(257, "ustar"); put(263, "00")
                for (k in 148 until 156) h[k] = ' '.code.toByte()
                put(148, "%06o".format(h.sumOf { it.toInt() and 0xFF }) + "\u0000 ")
                o.write(h); o.write(png); o.write(ByteArray((512 - png.size % 512) % 512))
            }
            o.write(ByteArray(1024))
        }
        return Uri.fromFile(out)
    }

    /** Pages in order: a/p1, a/p2, a/p10, b/p1, whose colour's red channel is 10, 60, 110, 160 (tools/make-test-archives.py). */
    private fun assertTheFourPagesInOrder(importer: ComicImporter, bookId: String) = runBlocking {
        val comic = repository.comicForReading(bookId)!!
        assertEquals(4, comic.pages.size)
        val reds = comic.pages.map { p -> BitmapFactory.decodeFile(p.file.path).let { b -> android.graphics.Color.red(b.getPixel(0, 0)).also { b.recycle() } } }
        assertEquals(listOf(10, 60, 110, 160), reds)
        assertEquals("Middle", comic.pages[1].label) // ComicInfo's Bookmark on Image="1"
        // fix step: every page's grid thumbnail, beside the pages (made in the background once the comic is added)
        importer.awaitThumbnails(bookId)
        for (p in comic.pages) {
            val thumb = com.trnzdeus.reed.data.comics.ComicThumbs.fileFor(p.file)
            assertTrue("no thumbnail for ${p.file}", thumb.isFile)
            assertEquals(android.graphics.Color.red(BitmapFactory.decodeFile(p.file.path).getPixel(0, 0)).toFloat(),
                android.graphics.Color.red(BitmapFactory.decodeFile(thumb.path).getPixel(4, 4)).toFloat(), 6f) // the same page (JPEG)
        }
    }

    /**
     * Fix step (comics timing session, 25 Nov): names written the odd ways archivers do ("./a/p1.png" from
     * `tar -cf x.cbt .`, ".\\b\\p1.png", "a//p10.png"), the same layout in every format: the same four pages in order
     * and the ComicInfo.xml, exactly like the tidy files.
     */
    @Test
    fun oddlyWrittenNamesGiveTheSamePages() = runBlocking {
        val importer = importer()
        for (name in listOf("tiny-dotslash.cbt", "tiny-dotslash.cbz", "tiny-dotslash.cb7", "tiny-dotslash.cbr")) {
            val ready = importer.prepare(ComicPick.Files(listOf(asset(name)))) as? ComicPrepareResult.Ready ?: fail("$name wasn't ready").let { return@runBlocking }
            assertEquals(name, "Reed Test Archive #2: Tiny Archive", ready.comic.title)
            assertEquals(name, 4, ready.comic.pageCount)
            val result = importer.import(ready.comic) as ImportResult.Success
            assertTheFourPagesInOrder(importer, result.bookId)
            nothingLeftBehind()
            theHelperIsGone()
            BookStorage(db.bookDao(), context.filesDir, context.cacheDir).remove(result.bookId)
        }
    }

    /** Fix step: a comic with no usable page always says "No pages found in this comic." and never adds an empty book. */
    @Test
    fun noUsablePagesIsNoPagesAndNoBook() = runBlocking {
        val importer = importer()
        assertEquals(ComicPrepareResult.CantOpen(ComicProblem.NO_PAGES), importer.prepare(ComicPick.Files(listOf(asset("tiny-only-junk.cbt")))))
        nothingLeftBehind()
        // pictures by name that aren't pictures: counted at first, refused once their headers are read
        val ready = importer.prepare(ComicPick.Files(listOf(asset("tiny-fake-pictures.cbz")))) as ComicPrepareResult.Ready
        assertEquals(ImportResult.ComicCantOpen(ComicProblem.NO_PAGES), importer.import(ready.comic))
        nothingLeftBehind()
        assertEquals(0, repository.books().first().size)
        assertTrue(booksDir.list().isNullOrEmpty())
    }

    @Test
    fun everyFormatImportsInNaturalOrderWithItsComicInfo() = runBlocking {
        val importer = importer()
        for (name in listOf("tiny-solid.cb7", "tiny-not-solid.cb7", "tiny.cbt", "tiny-rar5.cbr", "tiny-rar5-solid.cbr", "tiny-really-rar.cbz", "tiny-really-zip.cbr")) {
            val ready = importer.prepare(ComicPick.Files(listOf(asset(name)))) as? ComicPrepareResult.Ready ?: fail("$name wasn't ready").let { return@runBlocking }
            assertEquals(name, "Reed Test Archive #2: Tiny Archive", ready.comic.title)
            assertEquals(name, 4, ready.comic.pageCount)
            val result = importer.import(ready.comic) as ImportResult.Success
            assertTheFourPagesInOrder(importer, result.bookId)
            val book = repository.books().first().single()
            assertEquals("R. Tester", book.author)
            assertTrue(File(book.coverImagePath!!).exists())
            nothingLeftBehind()
            theHelperIsGone()
            BookStorage(db.bookDao(), context.filesDir, context.cacheDir).remove(result.bookId)
        }
    }

    @Test
    fun aRar4ComicIsReadByLibarchive() = runBlocking {
        // libarchive's own RAR4 test file holds only text files: read fine, no pages
        assertEquals(ComicPrepareResult.CantOpen(ComicProblem.NO_PAGES), importer().prepare(ComicPick.Files(listOf(asset("rar4-rar.rar", "old.cbr")))))
        nothingLeftBehind()
    }

    @Test
    fun badFilesGetTheirOwnMessageAndLeaveNothingBehind() = runBlocking {
        val importer = importer()
        val cases = listOf(
            Triple("tiny-locked.cb7", "x.cb7", ComicProblem.PROTECTED),
            Triple("tiny-rar5-locked.cbr", "x.cbr", ComicProblem.PROTECTED),
            Triple("tiny-rar5-locked-headers.cbr", "x.cbr", ComicProblem.PROTECTED),
            Triple("rar4-rar_encryption_data.rar", "x.cbr", ComicProblem.PROTECTED),
            Triple("rar4-rar_encryption_header.rar", "x.cbr", ComicProblem.PROTECTED),
            Triple("tiny-split.part1.rar", "tiny-split.part1.rar", ComicProblem.SPLIT),
            Triple("tiny-split.part1.rar", "renamed.cbr", ComicProblem.SPLIT), // its header says so
            Triple("rar4-rar_multivolume_single_file.part1.rar", "renamed.cbr", ComicProblem.SPLIT),
            Triple("tiny-empty.cb7", "x.cb7", ComicProblem.NO_PAGES),
            Triple("README.md", "fake.cbr", ComicProblem.NOT_A_COMIC), // called .cbr, but libarchive knows it isn't
        )
        for ((asset, name, problem) in cases) {
            assertEquals("$asset as $name", ComicPrepareResult.CantOpen(problem), importer.prepare(ComicPick.Files(listOf(asset(asset, name)))))
            nothingLeftBehind()
        }
        assertEquals(0, repository.books().first().size)
    }

    @Test
    fun aFileCutShortLooksDamaged() = runBlocking {
        val importer = importer()
        for (name in listOf("tiny-damaged.cb7", "tiny-rar5-damaged.cbr")) {
            // the damage shows in the headers pass or, at the latest, while unpacking
            val problem = when (val r = importer.prepare(ComicPick.Files(listOf(asset(name))))) {
                is ComicPrepareResult.CantOpen -> r.problem
                is ComicPrepareResult.Ready -> (importer.import(r.comic) as ImportResult.ComicCantOpen).problem
                else -> fail("$name: $r").let { return@runBlocking }
            }
            assertEquals(name, ComicProblem.DAMAGED, problem)
            nothingLeftBehind()
        }
        assertEquals(0, repository.books().first().size)
    }

    @Test
    fun aBombStopsAsTooBig() = runBlocking {
        val importer = importer()
        val ready = importer.prepare(ComicPick.Files(listOf(asset("tiny-bomb.cb7")))) as ComicPrepareResult.Ready
        assertEquals(ImportResult.ComicCantOpen(ComicProblem.TOO_BIG), importer.import(ready.comic))
        nothingLeftBehind()
        assertEquals(0, repository.books().first().size)
    }

    @Test
    fun namesThatTryToEscapeAndLinksAreLeftOut() = runBlocking {
        val importer = importer()
        val ready = importer.prepare(ComicPick.Files(listOf(asset("tiny-escape.cbt")))) as ComicPrepareResult.Ready
        assertEquals(1, ready.comic.pageCount) // only p1.png: not ../escape.png, /abs/escape.png, the symlink or the hard link
        val result = importer.import(ready.comic) as ImportResult.Success
        assertEquals(1, repository.comicForReading(result.bookId)!!.pages.size)
        assertFalse(File(context.filesDir, "escape.png").exists())
        assertFalse(File(booksDir, "escape.png").exists())
        assertFalse(File("/abs/escape.png").exists())
        nothingLeftBehind()
    }

    @Test
    fun cancelHalfwayLeavesNothingAndEndsTheHelper() = runBlocking {
        val importer = importer()
        val ready = importer.prepare(ComicPick.Files(listOf(bigTar()))) as ComicPrepareResult.Ready
        var cancelled = false
        try {
            coroutineScope {
                val job = async(Dispatchers.IO) {
                    importer.import(ready.comic) { done, _ -> if (done >= 1) this@coroutineScope.cancel() }
                }
                job.await()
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
    fun theHelperDyingHalfwayIsADamagedFileAndReedCarriesOn() = runBlocking {
        val importer = importer()
        val ready = importer.prepare(ComicPick.Files(listOf(bigTar()))) as ComicPrepareResult.Ready
        assertEquals(1500, ready.comic.pageCount)
        // frozen first (so it can't finish in the meantime), then killed: as if libarchive crashed
        val result = importer.import(ready.comic) { done, _ ->
            if (done == 1) helperPid().takeIf { it > 0 }?.let { Process.sendSignal(it, 19); Process.killProcess(it) }
        }
        assertEquals(ImportResult.ComicCantOpen(ComicProblem.DAMAGED), result)
        nothingLeftBehind()
        assertEquals(0, repository.books().first().size)
        // and the next import works again (a new helper)
        val again = importer.prepare(ComicPick.Files(listOf(asset("tiny-not-solid.cb7")))) as ComicPrepareResult.Ready
        assertTrue(importer.import(again.comic) is ImportResult.Success)
    }

    @Test
    fun aHelperThatStopsAnsweringIsEndedByTheStallWatch() = runBlocking {
        val importer = importer(stallMs = 2_000)
        val ready = importer.prepare(ComicPick.Files(listOf(bigTar()))) as ComicPrepareResult.Ready
        val started = System.nanoTime()
        // freeze the helper (SIGSTOP) as soon as it reports: as if libarchive hung inside a call
        val result = importer.import(ready.comic) { done, _ -> if (done == 1) helperPid().takeIf { it > 0 }?.let { Process.sendSignal(it, 19) } }
        val seconds = (System.nanoTime() - started) / 1e9
        assertEquals(ImportResult.ComicCantOpen(ComicProblem.DAMAGED), result)
        assertTrue("took $seconds s", seconds in 1.5..8.0)
        withContext(Dispatchers.IO) { theHelperIsGone() }
        nothingLeftBehind()
    }
}
