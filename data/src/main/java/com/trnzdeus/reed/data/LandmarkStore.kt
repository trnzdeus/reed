package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.LandmarkDao
import com.trnzdeus.reed.data.db.LandmarkEntity
import com.trnzdeus.reed.data.db.SyncClauseEntity
import com.trnzdeus.reed.data.db.SyncMapEntity
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A landmark: the narrator was inside [sentence] at [audioMs] (whole-book audio ms). See [LandmarkEntity]. */
data class Landmark(
    val id: Long,
    val sentence: SentenceId,
    val audioMs: Long,
    val source: String,
    val createdAt: Long,
    val chapterSyncedAt: Long? = null,
) {
    companion object {
        const val USER = "user"
        const val AUTO = "auto"
    }
}

/** What Undo brings back: whether the old timings could be put back (false: the chapter was re-synced since). */
data class UndoResult(val restoredTimings: Boolean, val sentences: Int)

/**
 * The landmarks (Step 38, "Narrator is here"): saved with the sync rows they changed, so Undo is exact; removing a
 * landmark puts its old rows back and brings back any older landmark it had replaced.
 */
class LandmarkStore internal constructor(private val dao: LandmarkDao, private val sync: SyncStore) {

    suspend fun forBook(bookId: String): List<Landmark> = dao.forBook(bookId).map(::toLandmark)

    fun observe(bookId: String): Flow<List<Landmark>> = dao.observe(bookId).map { rows -> rows.map(::toLandmark) }

    /** The landmarks on [pages] (spine indexes). */
    suspend fun forPages(bookId: String, pages: IntRange): List<Landmark> = forBook(bookId).filter { it.sentence.chapter in pages }

    /**
     * Saves a user landmark: the re-aligned [newStarts] (and [oldStarts] = those rows as they were, for Undo), removing
     * [replaces] (older ones it contradicts). Returns its id.
     */
    suspend fun addUser(
        bookId: String,
        sentence: SentenceId,
        audioMs: Long,
        createdAt: Long,
        oldStarts: List<SentenceStart>,
        newStarts: List<SentenceStart>,
        replaces: List<Landmark>,
        chapterSyncedAt: Long?,
        /** Step 40c: the sentences whose clause starts change, with their clause starts before and after */
        clauseSentences: Set<SentenceId> = emptySet(),
        oldClauses: List<ClauseStart> = emptyList(),
        newClauses: List<ClauseStart> = emptyList(),
    ): Long {
        val replaced = listOf(LandmarkText.starts(oldStarts), LandmarkText.clauses(clauseSentences, oldClauses)).filter { it.isNotEmpty() }.joinToString(",")
        val id = dao.add(
            LandmarkEntity(
                bookId = bookId, chapter = sentence.chapter, sentence = sentence.sentence, audioMs = audioMs, source = Landmark.USER,
                createdAt = createdAt, replaced = replaced,
                removed = LandmarkText.landmarks(replaces), chapterSyncedAt = chapterSyncedAt,
            ),
            newStarts.map { SyncMapEntity(bookId, it.id.chapter, it.id.sentence, it.startMs) },
            replaces.map { it.id },
            clauseSentences.map { SyncMapEntity(bookId, it.chapter, it.sentence, 0) },
            newClauses.map { SyncClauseEntity(bookId, it.id.chapter, it.id.sentence, it.charStart, it.startMs) },
        )
        sync.changed()
        return id
    }

    /**
     * Undoes landmark [id]: its old timings back exactly (unless [chapterSyncedNow] differs from when it was made: then the
     * chapter was re-synced since and only the landmark goes), and the landmarks it had replaced back.
     */
    suspend fun undo(id: Long, chapterSyncedNow: Long?): UndoResult? {
        val row = dao.get(id) ?: return null
        val sameSync = row.chapterSyncedAt == null || row.chapterSyncedAt == chapterSyncedNow
        val old = if (sameSync) LandmarkText.parseStarts(row.replaced) else emptyList()
        val (clauseSentences, oldClauses) = if (sameSync) LandmarkText.parseClauses(row.replaced) else emptySet<SentenceId>() to emptyList()
        dao.undo(
            id,
            old.map { SyncMapEntity(row.bookId, it.id.chapter, it.id.sentence, it.startMs) },
            LandmarkText.parseLandmarks(row.removed).map {
                LandmarkEntity(it.id, row.bookId, it.sentence.chapter, it.sentence.sentence, it.audioMs, it.source, it.createdAt,
                    chapterSyncedAt = it.chapterSyncedAt)
            },
            clauseSentences.map { SyncMapEntity(row.bookId, it.chapter, it.sentence, 0) },
            oldClauses.map { SyncClauseEntity(row.bookId, it.id.chapter, it.id.sentence, it.charStart, it.startMs) },
        )
        sync.changed()
        return UndoResult(sameSync, old.size)
    }

    /** The user landmarks of [bookId], newest first (the developer screen's "Clear my corrections" undoes them in that order). */
    suspend fun userNewestFirst(bookId: String): List<Landmark> =
        forBook(bookId).filter { it.source == Landmark.USER }.sortedByDescending { it.createdAt }

    private fun toLandmark(e: LandmarkEntity) =
        Landmark(e.id, SentenceId(e.chapter, e.sentence), e.audioMs, e.source, e.createdAt, e.chapterSyncedAt)
}

/**
 * The text forms kept in a landmark row for Undo (pure, tested): "chapter:sentence=ms,…" and landmarks as fields.
 * Step 40c adds clause starts to the same list: "chapter:sentence#=" marks a sentence whose clauses were replaced, and
 * "chapter:sentence#char=ms" is one of its clause starts as it was (older rows simply have none).
 */
object LandmarkText {
    fun starts(starts: List<SentenceStart>): String = starts.joinToString(",") { "${it.id.chapter}:${it.id.sentence}=${it.startMs}" }

    fun parseStarts(text: String?): List<SentenceStart> = text.orEmpty().split(',').filter { it.isNotBlank() && '#' !in it }.map {
        val (id, ms) = it.split('=')
        val (c, s) = id.split(':')
        SentenceStart(SentenceId(c.toInt(), s.toInt()), ms.toLong())
    }

    fun clauses(sentences: Set<SentenceId>, clauses: List<ClauseStart>): String = buildList {
        for (id in sentences.sorted()) {
            add("${id.chapter}:${id.sentence}#=")
            clauses.filter { it.id == id }.sortedBy { it.charStart }.forEach { add("${id.chapter}:${id.sentence}#${it.charStart}=${it.startMs}") }
        }
    }.joinToString(",")

    fun parseClauses(text: String?): Pair<Set<SentenceId>, List<ClauseStart>> {
        val sentences = LinkedHashSet<SentenceId>()
        val clauses = mutableListOf<ClauseStart>()
        for (item in text.orEmpty().split(',').filter { '#' in it }) {
            val (id, rest) = item.split('#')
            val (c, s) = id.split(':')
            val sentence = SentenceId(c.toInt(), s.toInt())
            sentences += sentence
            val (char, ms) = rest.split('=')
            if (char.isNotEmpty()) clauses += ClauseStart(sentence, char.toInt(), ms.toLong())
        }
        return sentences to clauses
    }

    fun landmarks(list: List<Landmark>): String? = list.takeIf { it.isNotEmpty() }?.joinToString(";") {
        "${it.id}|${it.sentence.chapter}|${it.sentence.sentence}|${it.audioMs}|${it.source}|${it.createdAt}|${it.chapterSyncedAt ?: ""}"
    }

    fun parseLandmarks(text: String?): List<Landmark> = text.orEmpty().split(';').filter { it.isNotBlank() }.map {
        val f = it.split('|')
        Landmark(f[0].toLong(), SentenceId(f[1].toInt(), f[2].toInt()), f[3].toLong(), f[4], f[5].toLong(), f[6].toLongOrNull())
    }
}
