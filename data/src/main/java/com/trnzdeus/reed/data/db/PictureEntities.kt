package com.trnzdeus.reed.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

/**
 * Step 52, version 31: one line of words read (OCR) in one of a book's pictures. Its own stable ID, never a sentence ID:
 * the EPUB file ([fileIndex], as in sentence IDs), the picture's place among that file's pictures ([pictureIndex]) and
 * the line's place in our reading order ([lineIndex]). Sentence IDs and the sync map are never touched by these rows.
 */
@Entity(
    tableName = "picture_lines",
    primaryKeys = ["book_id", "file_index", "picture_index", "line_index"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class PictureLineEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "file_index") val fileIndex: Int,
    @ColumnInfo(name = "picture_index") val pictureIndex: Int,
    @ColumnInfo(name = "line_index") val lineIndex: Int,
    /** The picture's path inside the EPUB. */
    @ColumnInfo(name = "picture_path") val picturePath: String,
    val text: String,
    /** The line's box in the picture's own pixels. */
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    /** The recogniser's confidence (0–1). */
    val conf: Float,
    /** The sentence (index in [fileIndex]) the picture follows; null = before the file's first sentence. */
    @ColumnInfo(name = "after_sentence") val afterSentence: Int?,
    /** false = kept as found but never tried (too short, or it repeats the text next to the picture). */
    val tried: Boolean,
    /** Which OCR engine + reading order read it (a better model later can redo old books). */
    @ColumnInfo(name = "ocr_version") val ocrVersion: Int,
)

/**
 * Step 52, version 31: a picture line the rule decided the narrator reads, and when (whole-book audio ms, like the sync
 * map). [words]: each spoken word's start, comma-separated ms, in the line's word order (the same audio time).
 */
@Entity(
    tableName = "picture_line_timings",
    primaryKeys = ["book_id", "file_index", "picture_index", "line_index"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class PictureLineTimingEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "file_index") val fileIndex: Int,
    @ColumnInfo(name = "picture_index") val pictureIndex: Int,
    @ColumnInfo(name = "line_index") val lineIndex: Int,
    @ColumnInfo(name = "audio_chapter") val audioChapter: Int,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long?,
    @ColumnInfo(name = "rule_version") val ruleVersion: Int,
    val words: String,
)

/**
 * Step 52, version 31: one audio chapter whose pictures have been read and decided, with what the developer screen shows
 * (pictures checked, lines found, lines placed, the time it took). Its row's presence = done for these versions.
 */
@Entity(
    tableName = "picture_chapters",
    primaryKeys = ["book_id", "audio_chapter"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class PictureChapterEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "audio_chapter") val audioChapter: Int,
    @ColumnInfo(name = "ocr_version") val ocrVersion: Int,
    @ColumnInfo(name = "rule_version") val ruleVersion: Int,
    val pictures: Int,
    @ColumnInfo(name = "lines_found") val linesFound: Int,
    @ColumnInfo(name = "lines_placed") val linesPlaced: Int,
    @ColumnInfo(name = "ocr_ms") val ocrMs: Long,
    @ColumnInfo(name = "slowest_picture_ms") val slowestPictureMs: Long,
    @ColumnInfo(name = "done_at") val doneAt: Long,
)

@Dao
interface PictureDao {
    @Query("SELECT * FROM picture_lines WHERE book_id = :bookId AND file_index = :fileIndex ORDER BY picture_index, line_index")
    suspend fun lines(bookId: String, fileIndex: Int): List<PictureLineEntity>

    @Query("SELECT * FROM picture_lines WHERE book_id = :bookId ORDER BY file_index, picture_index, line_index")
    suspend fun allLines(bookId: String): List<PictureLineEntity>

    @Query("SELECT * FROM picture_line_timings WHERE book_id = :bookId AND audio_chapter = :audioChapter ORDER BY start_ms")
    suspend fun timings(bookId: String, audioChapter: Int): List<PictureLineTimingEntity>

    @Query("SELECT * FROM picture_line_timings WHERE book_id = :bookId ORDER BY start_ms")
    suspend fun allTimings(bookId: String): List<PictureLineTimingEntity>

    @Query("SELECT * FROM picture_chapters WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun chapter(bookId: String, audioChapter: Int): PictureChapterEntity?

    @Query("SELECT * FROM picture_chapters WHERE book_id = :bookId ORDER BY audio_chapter")
    suspend fun chapters(bookId: String): List<PictureChapterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLines(lines: List<PictureLineEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTimings(timings: List<PictureLineTimingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChapter(chapter: PictureChapterEntity)

    @Query("DELETE FROM picture_lines WHERE book_id = :bookId AND file_index = :fileIndex AND picture_index = :pictureIndex")
    suspend fun deletePictureLines(bookId: String, fileIndex: Int, pictureIndex: Int)

    @Query("DELETE FROM picture_line_timings WHERE book_id = :bookId AND audio_chapter = :audioChapter")
    suspend fun deleteTimings(bookId: String, audioChapter: Int)

    @Query("UPDATE books SET pictures_read_version = :version WHERE id = :bookId")
    suspend fun setPicturesReadVersion(bookId: String, version: Int)

    /** One chapter's result, all or nothing: its pictures' lines (replacing what those pictures had), timings, marker. */
    @Transaction
    suspend fun saveChapter(
        pictures: List<Pair<Int, Int>>,
        lines: List<PictureLineEntity>,
        timings: List<PictureLineTimingEntity>,
        chapter: PictureChapterEntity,
    ) {
        for ((file, picture) in pictures) deletePictureLines(chapter.bookId, file, picture)
        insertLines(lines)
        deleteTimings(chapter.bookId, chapter.audioChapter)
        insertTimings(timings)
        insertChapter(chapter)
    }
}
