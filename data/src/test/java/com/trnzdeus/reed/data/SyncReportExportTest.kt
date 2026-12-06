package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.SyncLogEntity
import com.trnzdeus.reed.data.db.SyncReportEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class SyncReportExportTest {

    private fun report(id: Long, book: String) = SyncReportEntity(
        id = id, bookId = book, bookTitle = "A \"Test\" Book TEST W10", section = 7, audioChapter = 6, audioMs = 5_045_000,
        sentenceChapter = 4, sentence = 112, createdAt = 10, updatedAt = 11, choice = "ahead", note = "line 1\nline 2",
        tried = "listen,resync", repairedFrom = null, repairedTo = null, startsMoved = 0, outcome = "nothing", status = "still_wrong",
    )

    private fun unzip(bytes: ByteArray): Map<String, String> = ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
        buildMap { while (true) { val e = z.nextEntry ?: break; put(e.name, z.readBytes().toString(Charsets.UTF_8)) } }
    }

    @Test
    fun oneJsonPerReportAndOneLogPerBook() {
        val out = ByteArrayOutputStream()
        val log = listOf(SyncLogEntity(1, "b1", 100, "jump", SyncLogEvent.of(SyncLogKind.JUMP, "to_ms" to 61000).encode(), 60))
        SyncReportExport.write(
            out, SyncReportExport.About("Pixel 8", "16", 36, "0.52.2", 5202, 99),
            listOf(report(2, "b1"), report(3, "b2")), mapOf("b1" to log),
        )
        val files = unzip(out.toByteArray())
        assertEquals(setOf("about.json", "report-2.json", "report-3.json", "log-1.tsv", "log-2.tsv"), files.keys)
        assertTrue(files.getValue("about.json").contains("\"device_model\": \"Pixel 8\""))
        val r = files.getValue("report-2.json")
        assertTrue(r, r.contains("\"book_title\": \"A \\\"Test\\\" Book TEST W10\""))
        assertTrue(r, r.contains("\"note\": \"line 1\\nline 2\""))
        assertTrue(r, r.contains("\"repaired_from\": null"))
        assertTrue(r, r.contains("\"log_file\": \"log-1.tsv\""))
        assertTrue(files.getValue("log-1.tsv").contains("1\t100\tjump\tto_ms=61000\n"))
        assertTrue(files.getValue("log-2.tsv").lines().size == 3) // header lines only
    }
}
