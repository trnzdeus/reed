package com.trnzdeus.reed.data

import com.trnzdeus.reed.data.db.HighlightDao
import com.trnzdeus.reed.data.db.HighlightEntity
import com.trnzdeus.reed.epub.SentenceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A place in the text: a sentence and a character offset inside it (it doesn't depend on the text size). */
data class TextAnchor(val sentence: SentenceId, val offset: Int) : Comparable<TextAnchor> {
    override fun compareTo(other: TextAnchor): Int = compareValuesBy(this, other, { it.sentence }, { it.offset })
}

/** A highlight from [start] (included) to [end] (not included), with its note. [id] = 0 until it's saved. */
data class Highlight(
    val id: Long,
    val start: TextAnchor,
    val end: TextAnchor,
    val note: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Saves, lists, changes and removes highlights and their notes. */
class HighlightStore internal constructor(private val dao: HighlightDao, private val now: () -> Long = System::currentTimeMillis) {

    /** [bookId]'s highlights in reading order, kept up to date. */
    fun observe(bookId: String): Flow<List<Highlight>> = dao.observe(bookId).map { rows -> rows.map(::toHighlight) }

    /** The time now, for a new highlight's created/updated times. */
    fun time(): Long = now()

    /**
     * Removes the highlights [removeIds] and saves [add] in one go: adding (with the ones it merges with removed), removing,
     * and Undo (putting back exact old rows: their ids, times and notes). Returns [add] as saved, with their ids.
     */
    suspend fun replace(bookId: String, removeIds: List<Long>, add: List<Highlight>): List<Highlight> {
        val ids = dao.replace(bookId, removeIds, add.map { toEntity(bookId, it) })
        return add.zip(ids) { h, id -> h.copy(id = id) }
    }

    /** Sets (or, with null or blank, clears) highlight [id]'s note. */
    suspend fun setNote(bookId: String, id: Long, note: String?) =
        dao.setNote(bookId, id, note?.trim()?.ifEmpty { null }, now())

    private fun toHighlight(e: HighlightEntity) = Highlight(
        e.id, TextAnchor(SentenceId(e.startChapter, e.startSentence), e.startOffset),
        TextAnchor(SentenceId(e.endChapter, e.endSentence), e.endOffset), e.note, e.createdAt, e.updatedAt,
    )

    private fun toEntity(bookId: String, h: Highlight) = HighlightEntity(
        id = h.id, bookId = bookId,
        startChapter = h.start.sentence.chapter, startSentence = h.start.sentence.sentence, startOffset = h.start.offset,
        endChapter = h.end.sentence.chapter, endSentence = h.end.sentence.sentence, endOffset = h.end.offset,
        note = h.note, createdAt = h.createdAt, updatedAt = h.updatedAt,
    )
}
