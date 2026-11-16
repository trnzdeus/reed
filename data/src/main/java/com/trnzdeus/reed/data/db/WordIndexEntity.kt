package com.trnzdeus.reed.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction

/**
 * One word in a book (the word index, Step 34): its base form ("warped" is kept as "warp", so every form is found at
 * once), and where it is: a sentence (page = spine index, number on that page), its first character in that sentence
 * and its length. Built on the phone when a book is imported; removed with the book.
 */
@Entity(
    tableName = "word_index",
    primaryKeys = ["book_id", "chapter", "sentence", "start"],
    indices = [Index(value = ["book_id", "word"])],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class WordIndexEntity(
    @ColumnInfo(name = "book_id") val bookId: String,
    val word: String,
    val chapter: Int,
    val sentence: Int,
    val start: Int,
    val length: Int,
)

/** Which books have their word index, built by which version of the indexer, how many words, how long it took. */
@Entity(
    tableName = "word_index_done",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class WordIndexDoneEntity(
    @PrimaryKey @ColumnInfo(name = "book_id") val bookId: String,
    val version: Int,
    val words: Int,
    @ColumnInfo(name = "took_ms") val tookMs: Long,
)

/** Step 41h: sentence ([chapter], [sentence]) gained [by] letters at its start. */
data class TextShift(val chapter: Int, val sentence: Int, val by: Int)

/** One place a word appears. */
data class WordPlace(val chapter: Int, val sentence: Int, val start: Int, val length: Int)

@Dao
interface WordIndexDao {

    /** Every place [word] (a base form) appears in the book, in reading order. */
    @Query("SELECT chapter, sentence, start, length FROM word_index WHERE book_id = :bookId AND word = :word ORDER BY chapter, sentence, start")
    suspend fun places(bookId: String, word: String): List<WordPlace>

    @Query("SELECT * FROM word_index_done WHERE book_id = :bookId")
    suspend fun done(bookId: String): WordIndexDoneEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(words: List<WordIndexEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun markDone(done: WordIndexDoneEntity)

    @Query("DELETE FROM word_index WHERE book_id = :bookId")
    suspend fun clear(bookId: String)

    /**
     * Replaces the book's whole index in one go (a half-built index is never seen). Step 41h: [shifts] = sentences whose
     * text gained letters at its start (a decorated first letter put back); offsets saved inside them before move along,
     * in the same transaction, so highlights, notes and clause starts stay on the same words.
     */
    @Transaction
    suspend fun replace(bookId: String, words: List<WordIndexEntity>, done: WordIndexDoneEntity, shifts: List<TextShift> = emptyList()) {
        for (t in shifts) {
            shiftHighlightStarts(bookId, t.chapter, t.sentence, t.by)
            shiftHighlightEnds(bookId, t.chapter, t.sentence, t.by)
            shiftClauses(bookId, t.chapter, t.sentence, t.by)
        }
        clear(bookId)
        words.chunked(2_000).forEach { insertAll(it) }
        markDone(done)
    }

    @Query("UPDATE highlights SET start_offset = start_offset + :by WHERE book_id = :bookId AND start_chapter = :chapter AND start_sentence = :sentence")
    suspend fun shiftHighlightStarts(bookId: String, chapter: Int, sentence: Int, by: Int)

    @Query("UPDATE highlights SET end_offset = end_offset + :by WHERE book_id = :bookId AND end_chapter = :chapter AND end_sentence = :sentence")
    suspend fun shiftHighlightEnds(bookId: String, chapter: Int, sentence: Int, by: Int)

    // (Clause starts in one sentence are whole words apart, so moving them all by a letter never makes two the same)
    @Query("UPDATE sync_clauses SET char_start = char_start + :by WHERE book_id = :bookId AND chapter = :chapter AND sentence = :sentence")
    suspend fun shiftClauses(bookId: String, chapter: Int, sentence: Int, by: Int)
}
