package com.trnzdeus.reed.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.db.BookEntity
import com.trnzdeus.reed.data.db.ReedDatabase
import com.trnzdeus.reed.data.db.SyncReportEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** W10: reports saved and kept, detailed logging on / off by itself, the per-book cap. */
@RunWith(AndroidJUnit4::class)
class SyncReportsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ReedDatabase
    private var clock = 1_000_000L

    private fun store(cap: Long = SyncLogRules.CAP_BYTES) = SyncReports(db.syncReportDao(), kotlinx.coroutines.GlobalScope, cap) { clock }

    private fun report(book: String = "b1") = SyncReportEntity(
        bookId = book, bookTitle = "A Tiny Tale", section = 2, audioChapter = 2, audioMs = 61_000, sentenceChapter = 3,
        sentence = 5, createdAt = clock, updatedAt = clock, choice = SyncReportChoice.AHEAD.code, note = "",
        tried = "", repairedFrom = null, repairedTo = null, startsMoved = null, outcome = null, status = SyncReportStatus.TRYING.code,
    )

    @Before
    fun setUp() = runTest {
        db = ReedDatabase.createInMemory(context)
        db.bookDao().insert(
            BookEntity(
                id = "b1", title = "A Tiny Tale", author = "Ada", coverPath = null, epubPath = "books/b1/book.epub",
                audioPaths = listOf("books/b1/audio-001.m4b"), progress = 0f, addedAt = 1L,
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun aReportTurnsLoggingOnForItsBookOnly() = runTest {
        val s = store()
        assertFalse(s.write("b1", SyncLogEvent.of(SyncLogKind.JUMP, "to_ms" to 1)))
        val id = s.create(report())
        assertTrue(s.isLogging("b1"))
        assertEquals(clock + SyncLogRules.LOGGING_MS, s.loggingUntil("b1"))
        assertTrue(s.write("b1", SyncLogEvent.of(SyncLogKind.JUMP, "to_ms" to 1)))
        assertFalse("another book logs nothing", s.write("b2", SyncLogEvent.of(SyncLogKind.JUMP, "to_ms" to 1)))
        assertNotNull(s.report(id))
    }

    @Test
    fun loggingTurnsItselfOffAfter14Days() = runTest {
        val s = store()
        s.create(report())
        clock += SyncLogRules.LOGGING_MS - 1
        assertTrue(s.write("b1", SyncLogEvent.of(SyncLogKind.STATUS, "state" to 1)))
        clock += 1
        assertFalse(s.write("b1", SyncLogEvent.of(SyncLogKind.STATUS, "state" to 2)))
        assertFalse(s.isLogging("b1"))
        assertNull("the switch row is gone", db.syncReportDao().logging("b1"))
        // a fresh store (the app restarted) agrees
        assertFalse(store().isLogging("b1"))
    }

    @Test
    fun markingTheReportFixedTurnsLoggingOff() = runTest {
        val s = store()
        val id = s.create(report())
        s.setStatus(id, SyncReportStatus.STILL_WRONG)
        assertTrue(s.isLogging("b1"))
        s.setStatus(id, SyncReportStatus.FIXED)
        assertFalse(s.isLogging("b1"))
        assertEquals(SyncReportStatus.FIXED.code, s.report(id)!!.status)
    }

    @Test
    fun theLogStaysUnderItsCapDroppingTheOldest() = runTest {
        val cap = 20_000L
        val s = store(cap)
        s.setLogging("b1", on = true)
        repeat(1000) { i -> s.write("b1", SyncLogEvent.of(SyncLogKind.TIMING, "i" to i, "ms" to 123456)) }
        val size = s.logSizeBytes("b1")
        assertTrue("log $size bytes, cap $cap", size <= cap)
        val log = s.log("b1")
        assertEquals("the newest entry is kept", "i=999;ms=123456", log.last().data)
        assertTrue("the oldest went first", log.first().kind == SyncLogKind.TIMING.code && log.first().data != "i=0;ms=123456")
        // a fresh store counts what's there and keeps the cap too
        val s2 = store(cap)
        repeat(300) { i -> s2.write("b1", SyncLogEvent.of(SyncLogKind.TIMING, "i" to 2000 + i)) }
        assertTrue(s2.logSizeBytes("b1") <= cap)
    }

    @Test
    fun reportsStayAfterTheBookIsRemoved() = runTest {
        val s = store()
        val id = s.create(report())
        s.write("b1", SyncLogEvent.of(SyncLogKind.JUMP, "to_ms" to 5))
        db.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = ON")
        db.openHelper.writableDatabase.execSQL("DELETE FROM books WHERE id = 'b1'")
        assertNotNull(s.report(id))
        assertTrue("the log stays with its report", s.log("b1").isNotEmpty())
        assertNull("the switch went with the book", db.syncReportDao().logging("b1"))
        // deleting and Undo
        val removed = s.delete(id)!!
        assertNull(s.report(id))
        s.restore(removed)
        assertEquals(removed, s.report(id))
    }
}
