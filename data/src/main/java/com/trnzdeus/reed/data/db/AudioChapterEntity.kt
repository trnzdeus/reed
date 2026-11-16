package com.trnzdeus.reed.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction

/**
 * One chapter of a book's audio (table "audio_chapters", added in version 8), found by the chapter finder.
 * Times are whole-book audio time (ms). Deleted automatically with its book ("foreign key ... CASCADE").
 */
@Entity(
    tableName = "audio_chapters",
    primaryKeys = ["book_id", "position"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class AudioChapterEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    /** 0 = the first chapter. */
    val position: Int,
    /** The audio's own name for it ("1", "Opening Credits"), if any. */
    val title: String?,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    /** The EPUB chapter (spine index) it reads, or null if it's audio only (e.g. credits). */
    @ColumnInfo(name = "epub_chapter") val epubChapter: Int?,
    /** That EPUB chapter's name in the table of contents ("Chapter One"). */
    @ColumnInfo(name = "epub_title") val epubTitle: String?,
    /** The first page (spine index) after the text it reads: where the next contents entry starts. Version 11. */
    @ColumnInfo(name = "epub_end") val epubEnd: Int? = null,
    /**
     * Whether [startMs] was found (markers, one file per chapter, or a chapter break heard in the audio) or is still a
     * guess (one file without markers, before its break has been listened for: Step 39). Version 19.
     */
    @ColumnInfo(name = "start_found", defaultValue = "1") val startFound: Boolean = true,
    /** Where in [epubChapter] its text starts (sentence number; a chapter can start inside a file). Version 22. */
    @ColumnInfo(name = "start_sentence", defaultValue = "0") val startSentence: Int = 0,
    /** Where in [epubEnd] the next text starts (sentence number); null = that file's start. Version 22. */
    @ColumnInfo(name = "end_sentence") val endSentence: Int? = null,
)

@Dao
interface AudioChapterDao {

    @Query("SELECT * FROM audio_chapters WHERE book_id = :bookId ORDER BY position")
    suspend fun forBook(bookId: String): List<AudioChapterEntity>

    @Query("SELECT chapters_version FROM books WHERE id = :bookId")
    suspend fun version(bookId: String): Int?

    @Query("DELETE FROM audio_chapters WHERE book_id = :bookId")
    suspend fun deleteForBook(bookId: String)

    @Insert
    suspend fun insertAll(chapters: List<AudioChapterEntity>)

    @Query("UPDATE books SET chapters_version = :version WHERE id = :bookId")
    suspend fun setVersion(bookId: String, version: Int)

    @Query("UPDATE audio_chapters SET start_ms = :startMs, end_ms = :endMs, start_found = :found WHERE book_id = :bookId AND position = :position")
    suspend fun updateTimes(bookId: String, position: Int, startMs: Long, endMs: Long, found: Boolean)

    /** New times for a book's chapters (as chapter breaks are found), in one go; nothing else changes. */
    @Transaction
    suspend fun updateAllTimes(bookId: String, times: List<Triple<Long, Long, Boolean>>) {
        times.forEachIndexed { i, (start, end, found) -> updateTimes(bookId, i, start, end, found) }
    }

    /** Replaces a book's chapters in one go (all or nothing). */
    @Transaction
    suspend fun replace(bookId: String, version: Int, chapters: List<AudioChapterEntity>) {
        deleteForBook(bookId)
        insertAll(chapters)
        setVersion(bookId, version)
    }
}
