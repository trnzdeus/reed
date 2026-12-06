package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.SyncLogEntity
import com.trnzdeus.reed.data.db.SyncReportEntity
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * W10: the "Export reports" file (design.md "Export"): one zip with `about.json` (device model, Android and Reed
 * versions, when), one `report-<id>.json` per report and one `log-<n>.tsv` per book with its detailed log (id, time,
 * kind, numbers). Sentence IDs, audio times and numbers only, plus the book's own title and the reader's own note: no
 * text from inside the book.
 */
object SyncReportExport {

    data class About(val deviceModel: String, val android: String, val sdk: Int, val reedVersion: String, val reedCode: Long, val createdAt: Long)

    fun write(out: OutputStream, about: About, reports: List<SyncReportEntity>, logs: Map<String, List<SyncLogEntity>>) {
        val books = (reports.map { it.bookId } + logs.keys).distinct()
        val logName = books.withIndex().associate { (i, b) -> b to "log-${i + 1}.tsv" }
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("about.json", json(linkedMapOf(
                "format" to 1, "device_model" to about.deviceModel, "android" to about.android, "sdk" to about.sdk,
                "reed_version" to about.reedVersion, "reed_code" to about.reedCode, "created_at" to about.createdAt,
                "reports" to reports.size, "books" to books.size,
            )))
            for (r in reports) put("report-${r.id}.json", json(reportFields(r) + ("log_file" to logName[r.bookId])))
            for (b in books) {
                val entries = logs[b].orEmpty()
                val text = buildString {
                    append("# book_id\t").append(b).append('\n')
                    append("id\tat_ms\tkind\tdata\n")
                    for (e in entries) append(e.id).append('\t').append(e.atMs).append('\t').append(e.kind).append('\t').append(e.data).append('\n')
                }
                put(logName.getValue(b), text)
            }
        }
    }

    fun reportFields(r: SyncReportEntity): Map<String, Any?> = linkedMapOf(
        "id" to r.id, "book_id" to r.bookId, "book_title" to r.bookTitle, "section" to r.section,
        "audio_chapter" to r.audioChapter, "audio_ms" to r.audioMs, "sentence_chapter" to r.sentenceChapter,
        "sentence" to r.sentence, "created_at" to r.createdAt, "updated_at" to r.updatedAt, "choice" to r.choice,
        "note" to r.note, "tried" to r.tried, "repaired_from" to r.repairedFrom, "repaired_to" to r.repairedTo,
        "starts_moved" to r.startsMoved, "outcome" to r.outcome, "status" to r.status,
    )

    /** A small JSON writer (one object, values: strings, numbers, booleans, null). */
    fun json(fields: Map<String, Any?>): String = fields.entries.joinToString(",\n  ", "{\n  ", "\n}\n") { (k, v) ->
        "${quote(k)}: " + when (v) {
            null -> "null"
            is Number, is Boolean -> v.toString()
            else -> quote(v.toString())
        }
    }

    fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append(String.format(java.util.Locale.ROOT, "\\u%04x", c.code))
            else -> append(c)
        }
        append('"')
    }
}
