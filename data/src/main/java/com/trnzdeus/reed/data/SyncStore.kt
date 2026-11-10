package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.SyncDao
import com.trnzdeus.reed.data.db.SyncMapEntity
import com.trnzdeus.reed.data.db.SyncedChapterEntity
import com.trnzdeus.reed.epub.SentenceId

/** A synced audio chapter: which stretch of audio, which engine version, when, and how long it took. */
data class SyncedChapter(
    val audioChapter: Int,
    val startMs: Long,
    val endMs: Long,
    val engineVersion: Int,
    val syncedAt: Long,
    val sentenceCount: Int,
    val loudnessMs: Long,
    val alignMs: Long,
)

/** One entry of the sync map: a sentence and where it starts (ms of whole-book audio time). */
data class SentenceStart(val id: SentenceId, val startMs: Long)

/** Saves and loads the sync map (and which chapters are synced). */
class SyncStore internal constructor(private val dao: SyncDao) {

    suspend fun syncedChapter(bookId: String, audioChapter: Int): SyncedChapter? =
        dao.syncedChapter(bookId, audioChapter)?.let(::toSynced)

    /** Every synced chapter of [bookId], in order (one query: what the background sync needs to plan). */
    suspend fun syncedChapters(bookId: String): List<SyncedChapter> = dao.syncedChapters(bookId).map(::toSynced)

    private fun toSynced(it: SyncedChapterEntity) =
        SyncedChapter(it.audioChapter, it.startMs, it.endMs, it.engineVersion, it.syncedAt, it.sentenceCount, it.loudnessMs, it.alignMs)

    /** The sentences of [pages] (spine indexes) that have a start, in reading order. */
    suspend fun sentenceStarts(bookId: String, pages: IntRange): List<SentenceStart> =
        dao.sentenceStarts(bookId, pages.first, pages.last).map { SentenceStart(SentenceId(it.chapter, it.sentence), it.startMs) }

    /** Saves the sync of one audio chapter covering [pages], replacing any older sync of those pages. */
    suspend fun save(bookId: String, chapter: SyncedChapter, pages: IntRange, starts: List<SentenceStart>) = dao.saveChapter(
        SyncedChapterEntity(
            bookId, chapter.audioChapter, chapter.startMs, chapter.endMs, chapter.engineVersion, chapter.syncedAt,
            chapter.sentenceCount, chapter.loudnessMs, chapter.alignMs,
        ),
        pages.first,
        pages.last,
        starts.map { SyncMapEntity(bookId, it.id.chapter, it.id.sentence, it.startMs) },
    )
}
