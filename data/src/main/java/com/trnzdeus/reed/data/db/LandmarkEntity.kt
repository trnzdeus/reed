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
 * A landmark (Step 38; version 18): "the narrator was inside sentence ([chapter], [sentence]) at [audioMs]" (whole-book
 * audio time). [source] "user" = "Narrator is here" (trusted); Milestone 8's automatic landmarks will be "auto".
 * For an exact Undo: [replaced] = the sync rows its re-alignment changed, as they were before ("chapter:sentence=ms,…");
 * [removed] = older user landmarks it replaced because they contradicted it (same format as [LandmarkText]);
 * [chapterSyncedAt] = when that chapter had been synced (if it's re-synced later, the old rows no longer apply).
 */
@Entity(
    tableName = "landmarks",
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["book_id"])],
)
data class LandmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: String,
    val chapter: Int,
    val sentence: Int,
    @ColumnInfo(name = "audio_ms") val audioMs: Long,
    val source: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val replaced: String? = null,
    val removed: String? = null,
    @ColumnInfo(name = "chapter_synced_at") val chapterSyncedAt: Long? = null,
)

@Dao
abstract class LandmarkDao {
    @Query("SELECT * FROM landmarks WHERE book_id = :bookId ORDER BY chapter, sentence")
    abstract suspend fun forBook(bookId: String): List<LandmarkEntity>

    @Query("SELECT * FROM landmarks WHERE book_id = :bookId ORDER BY chapter, sentence")
    abstract fun observe(bookId: String): kotlinx.coroutines.flow.Flow<List<LandmarkEntity>>

    @Query("SELECT * FROM landmarks WHERE id = :id")
    abstract suspend fun get(id: Long): LandmarkEntity?

    @Insert
    protected abstract suspend fun insert(landmark: LandmarkEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertAll(landmarks: List<LandmarkEntity>)

    @Query("DELETE FROM landmarks WHERE id IN (:ids)")
    protected abstract suspend fun delete(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun putStarts(starts: List<SyncMapEntity>)

    @Query("DELETE FROM sync_clauses WHERE book_id = :bookId AND chapter = :chapter AND sentence = :sentence")
    protected abstract suspend fun deleteClausesOf(bookId: String, chapter: Int, sentence: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun putClauses(clauses: List<SyncClauseEntity>)

    @Query(
        "UPDATE synced_chapters SET word_version = NULL WHERE book_id = :bookId AND audio_chapter IN " +
            "(SELECT DISTINCT audio_chapter FROM word_timings WHERE book_id = :bookId AND chapter = :chapter AND sentence = :sentence)",
    )
    protected abstract suspend fun wordsNotDone(bookId: String, chapter: Int, sentence: Int)

    @Query("DELETE FROM word_timings WHERE book_id = :bookId AND chapter = :chapter AND sentence = :sentence")
    protected abstract suspend fun deleteWordsOf(bookId: String, chapter: Int, sentence: Int)

    /**
     * Step 47 (a Step 46 gap): the chapter's word pieces go too, or the pass would count them as done and never time
     * those sentences' words again. Its other words stay until the pass replaces them.
     */
    @Query(
        "DELETE FROM word_pieces WHERE book_id = :bookId AND audio_chapter IN " +
            "(SELECT DISTINCT audio_chapter FROM word_timings WHERE book_id = :bookId AND chapter = :chapter AND sentence = :sentence)",
    )
    protected abstract suspend fun deletePiecesOf(bookId: String, chapter: Int, sentence: Int)

    /**
     * Step 46: sentences whose starts a correction (or its Undo) moved lose their word times, and their chapter's word pass
     * is done again (the times were found in a window placed by the old starts).
     */
    private suspend fun forgetWords(sentences: List<SyncMapEntity>) {
        for (s in sentences) {
            wordsNotDone(s.bookId, s.chapter, s.sentence)
            deletePiecesOf(s.bookId, s.chapter, s.sentence)
            deleteWordsOf(s.bookId, s.chapter, s.sentence)
        }
    }

    /** The clause rows of [sentences] ([SyncMapEntity] used as a key; its start is ignored) replaced by [clauses]. */
    private suspend fun replaceClauses(sentences: List<SyncMapEntity>, clauses: List<SyncClauseEntity>) {
        for (s in sentences) deleteClausesOf(s.bookId, s.chapter, s.sentence)
        if (clauses.isNotEmpty()) putClauses(clauses)
    }

    /**
     * Saves a landmark with its re-aligned rows, and removes the older ones it replaces: all or nothing. Step 40c: the
     * clause rows of [clauseSentences] are replaced by [newClauses].
     */
    @Transaction
    open suspend fun add(
        landmark: LandmarkEntity,
        newStarts: List<SyncMapEntity>,
        removeIds: List<Long>,
        clauseSentences: List<SyncMapEntity> = emptyList(),
        newClauses: List<SyncClauseEntity> = emptyList(),
    ): Long {
        if (removeIds.isNotEmpty()) delete(removeIds)
        forgetWords(newStarts)
        putStarts(newStarts)
        replaceClauses(clauseSentences, newClauses)
        return insert(landmark)
    }

    /** Undoes a landmark: its old rows back (if [oldStarts] isn't empty; clauses too), it removed, the ones it replaced back. */
    @Transaction
    open suspend fun undo(
        id: Long,
        oldStarts: List<SyncMapEntity>,
        restore: List<LandmarkEntity>,
        clauseSentences: List<SyncMapEntity> = emptyList(),
        oldClauses: List<SyncClauseEntity> = emptyList(),
    ) {
        forgetWords(oldStarts)
        putStarts(oldStarts)
        replaceClauses(clauseSentences, oldClauses)
        delete(listOf(id))
        if (restore.isNotEmpty()) insertAll(restore)
    }
}
