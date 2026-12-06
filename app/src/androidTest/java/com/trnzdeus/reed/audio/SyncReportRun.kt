package com.trnzdeus.reed.audio

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.audio.sync.NarratorHere
import com.trnzdeus.reed.data.SyncFixStep
import com.trnzdeus.reed.data.SyncLogKind
import com.trnzdeus.reed.data.SyncReportChoice
import com.trnzdeus.reed.data.SyncReportStatus
import com.trnzdeus.reed.data.db.SyncReportEntity
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.library.SyncReportExporter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * W10 (docs/plan-sync-reports.md): the report flow on the real app with a PUBLIC-DOMAIN test copy (a book whose title
 * contains "TEST", text + audio, at least one synced chapter; never Dawnshard). Only on request:
 *
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.SyncReportRun \
 *     -Pandroid.testInstrumentationRunnerArguments.w10=true
 *   (optional: -Pandroid.testInstrumentationRunnerArguments.title=<the test copy's exact title>)
 *
 * 1. A report turns detailed logging on for that book only; 2. "Try a fix" re-listens (when the listening check is on),
 * re-syncs the chapter and saves what it tried and how it ended; 3. jumps and a tap-to-lock "Narrator is here" are
 * logged (the correction is undone again); 4. the export zip holds the report and the log and NO book text (every
 * sentence of the chapter checked); 5. logging off = nothing more is logged. The report and its log are removed at the
 * end; the test copy keeps its (re-synced) chapter.
 */
@RunWith(AndroidJUnit4::class)
class SyncReportRun {

    @Test
    fun reportFixLogAndExport() = runBlocking<Unit> {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -e w10 true", args.getString("w10") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val reports = app.syncReports
        val books = app.libraryRepository.books().first()
        val wanted = args.getString("title")
        // a public-domain test copy with a synced chapter that reads text
        var pick: Triple<com.trnzdeus.reed.data.Book, Int, com.trnzdeus.reed.data.BookChapter>? = null
        for (b in books.filter { it.title.contains("TEST") && it.hasEbook && it.audioFileCount > 0 && (wanted == null || it.title == wanted) }) {
            val chapters = app.chapterLoader.chapters(b.id)
            val synced = app.syncStore.syncedChapters(b.id).map { it.audioChapter }.toSet()
            val i = chapters.indices.firstOrNull { it in synced && chapters[it].text != null && it > 0 } ?: continue
            pick = Triple(b, i, chapters[i]); break
        }
        val (book, audioChapter, chapter) = pick ?: error("Needs a public-domain TEST copy (text + audio) with a synced chapter")
        check(!book.title.contains("Dawnshard", ignoreCase = true))
        Log.i(TAG, "Test copy: ${book.title}, audio chapter $audioChapter")
        val log = StringBuilder()
        var reportId = 0L
        try {
            // 1. the report turns logging on for this book only
            val now = System.currentTimeMillis()
            reportId = reports.create(
                SyncReportEntity(
                    bookId = book.id, bookTitle = book.title, section = -1, audioChapter = audioChapter, audioMs = chapter.startMs + 30_000,
                    sentenceChapter = chapter.text!!.start.chapter, sentence = chapter.text!!.start.sentence, createdAt = now, updatedAt = now,
                    choice = SyncReportChoice.AHEAD.code, note = "", tried = "", repairedFrom = null, repairedTo = null, startsMoved = null,
                    outcome = null, status = SyncReportStatus.TRYING.code,
                ),
            )
            assertTrue(reports.isLogging(book.id))
            books.filter { it.id != book.id }.forEach { assertFalse("logging only for the reported book", reports.isLogging(it.id)) }
            log.append("1. report $reportId saved, logging on until ${reports.loggingUntil(book.id)}\n")

            // 2. Try a fix (playback isn't needed)
            app.syncFixer.consumeDone()
            app.syncFixer.start(reportId, book.id, audioChapter, SyncReportChoice.AHEAD)
            val done = withTimeout(15 * 60_000L) { app.syncFixer.done.first { it?.reportId == reportId } }!!
            app.syncFixer.consumeDone()
            val r = reports.report(reportId)!!
            assertTrue("re-synced: ${r.tried}", SyncFixStep.RESYNC.code in r.tried.split(','))
            if (app.openingPass != null) assertTrue("re-listened: ${r.tried}", SyncFixStep.LISTEN.code in r.tried.split(','))
            assertNotNull("the outcome is saved", r.outcome)
            assertTrue(r.status == SyncReportStatus.FIXED.code || r.status == SyncReportStatus.STILL_WRONG.code)
            log.append("2. fix: tried ${r.tried}, outcome ${done.outcome}, starts moved ${r.startsMoved}, re-paired ${r.repairedFrom}→${r.repairedTo}, toast ${done.toast}, status ${r.status}\n")
            assertTrue("the fix's steps are logged", waitForLog(app, book.id) { it.kind == SyncLogKind.FIX.code })

            // 3. a jump and a tap-to-lock "Narrator is here" are logged (the correction undone again)
            app.audioPlayer.jumpWithPage(book.id, chapter.startMs + 60_000, null)
            assertTrue("the jump is logged", waitForLog(app, book.id) { it.kind == SyncLogKind.JUMP.code && it.data.contains("to_ms=${chapter.startMs + 60_000}") })
            val starts = app.syncStore.sentenceStarts(book.id, chapter.text!!)
            val target = starts.getOrNull(starts.size / 2) ?: error("no sentence starts")
            when (val n = app.narratorHere.apply(book.id, audioChapter, target.id, target.startMs + 400)) {
                is NarratorHere.Result.Applied -> {
                    app.narratorHere.undo(book.id, audioChapter, n.landmarkId)
                    log.append("3. tap-to-lock: Narrator is here applied (${n.changed} sentences) and undone\n")
                }
                else -> log.append("3. tap-to-lock: Narrator is here answered $n\n")
            }
            assertTrue("the correction is logged", waitForLog(app, book.id) { it.kind == SyncLogKind.CORRECTION.code && it.data.contains("s=${target.id.sentence}") })

            // 4. the export: the report, its log, no book text
            val bytes = ByteArrayOutputStream().also { SyncReportExporter(app, reports).write(it) }.toByteArray()
            val files = ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                buildMap { while (true) { val e = z.nextEntry ?: break; put(e.name, z.readBytes().toString(Charsets.UTF_8)) } }
            }
            assertTrue(files.keys.toString(), "about.json" in files && "report-$reportId.json" in files)
            val logFile = Regex("\"log_file\": \"(log-\\d+\\.tsv)\"").find(files.getValue("report-$reportId.json"))!!.groupValues[1]
            assertTrue("the log is in the export", files.getValue(logFile).lines().size > 3)
            val epub = app.libraryRepository.bookForReading(book.id)!!.epubFile
            // the whole book's text (a test copy's chapter can be short)
            val sentences = EpubFile.open(epub).use { e -> ChapterText.sentences(e.chapters().toList(), com.trnzdeus.reed.data.TextRange.ofPages(0, null)) }
            val everything = files.values.joinToString("\n")
            var checked = 0
            for (s in sentences) {
                val words = s.text.split(' ').filter { it.isNotBlank() }
                // every run of 4 words of the chapter's text (a title is allowed: the book's own title is in the report)
                for (k in 0..words.size - 4) {
                    val run = words.subList(k, k + 4).joinToString(" ")
                    if (book.title.contains(run)) continue
                    assertFalse("book text in the export: \"$run\"", everything.contains(run))
                    checked++
                }
            }
            assertTrue("the book's text was checked ($checked runs)", checked > 50)
            log.append("4. export: ${files.size} files, ${bytes.size} bytes, $checked runs of the book's text checked: none inside\n")

            // 5. logging off: nothing more is logged
            reports.setLogging(book.id, on = false)
            val before = reports.log(book.id).size
            assertFalse(reports.write(book.id, com.trnzdeus.reed.data.SyncLogEvent.of(SyncLogKind.JUMP, "to_ms" to 1)))
            app.audioPlayer.jumpWithPage(book.id, chapter.startMs, null)
            delay(1_000)
            assertEquals("logging off: nothing new", before, reports.log(book.id).size)
            log.append("5. logging off: nothing new logged ($before entries)\n")
        } finally {
            if (reportId != 0L) reports.delete(reportId)
            reports.setLogging(book.id, on = false)
            reports.deleteLog(book.id)
            app.audioPlayer.unload(book.id)
            Log.i(TAG, "W10 report run:\n$log")
        }
    }

    private suspend fun waitForLog(app: ReedApplication, bookId: String, ok: (com.trnzdeus.reed.data.db.SyncLogEntity) -> Boolean): Boolean {
        repeat(50) {
            if (app.syncReports.log(bookId).any(ok)) return true
            delay(200)
        }
        return false
    }

    private companion object {
        const val TAG = "SyncReportRun"
    }
}
