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

    /** Replaces the book's whole index in one go (a half-built index is never seen). */
    @Transaction
    suspend fun replace(bookId: String, words: List<WordIndexEntity>, done: WordIndexDoneEntity) {
        clear(bookId)
        words.chunked(2_000).forEach { insertAll(it) }
        markDone(done)
    }
}
