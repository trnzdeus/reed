package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.audio.ChapterSync
import com.trnzdeus.reed.data.BookChapter

/**
 * Decides which audio chapter to prepare (sync) next (Step 30). Pure, so it's tested on the Mac.
 *
 * For the book you're in, the order is:
 *  1. the chapter playing (you're waiting for it),
 *  2. the chapter you opened or jumped to while reading (it may be about to play),
 *  3. the chapter after the one playing (so a chapter start never waits),
 *  4. the rest in reading order from where you are, then the chapters before it (wrapping round).
 * Other books follow, each from its own bookmark onwards. 1–3 are [Kind.NOW]: done straight away, even on low battery.
 * 4 is [Kind.AHEAD]: only while the background work runs (it pauses on low battery), on low-priority threads.
 */
object SyncPlan {

    enum class Kind { NOW, AHEAD }

    data class Pick(val bookId: String, val audioChapter: Int, val kind: Kind)

    /**
     * One book as the plan sees it.
     * [upToDate]: chapters synced by the current engine. [saved]: chapters with ANY saved sync (also an older engine's):
     * the background never redoes those; only a chapter you play or open is redone when its sync is out of date.
     * [playing] / [reading]: only for the book you're in. [bookmark]: the audio chapter of where you last were.
     */
    data class BookState(
        val bookId: String,
        val chapters: List<BookChapter>,
        val upToDate: Set<Int>,
        val saved: Set<Int> = upToDate,
        val playing: Int? = null,
        val reading: Int? = null,
        val bookmark: Int? = null,
    )

    /** Can this chapter be synced at all? Not audio-only chapters (credits), not text the audio doesn't cover. */
    fun hasText(chapters: List<BookChapter>, index: Int): Boolean {
        val page = chapters.getOrNull(index)?.epubChapter ?: return false
        return ChapterSync.hasAudio(chapters, page)
    }

    /** The chapters of one book in the order to prepare them, each with its kind. */
    fun order(book: BookState): List<Pick> {
        val n = book.chapters.size
        // A chapter you're in is redone if its sync is out of date; one prepared ahead only if it has none at all
        fun wanted(i: Int?, youAreIn: Boolean) = i != null && i in 0 until n && hasText(book.chapters, i) &&
            i !in book.upToDate && (youAreIn || i !in book.saved)
        val picks = LinkedHashMap<Int, Kind>()
        fun add(i: Int?, kind: Kind, youAreIn: Boolean = false) { if (wanted(i, youAreIn) && i!! !in picks) picks[i] = kind }

        add(book.playing, Kind.NOW, youAreIn = true)
        add(book.reading, Kind.NOW, youAreIn = true)
        book.playing?.let { add(it + 1, Kind.NOW) }
        val from = (book.playing ?: book.reading ?: book.bookmark ?: 0).coerceIn(0, maxOf(n - 1, 0))
        for (step in 0 until n) add((from + step) % n, Kind.AHEAD)
        return picks.map { (i, kind) -> Pick(book.bookId, i, kind) }
    }

    /**
     * The next chapter to prepare across [books] (the book you're in first), or null when nothing is left.
     * [ahead] = whether the background work is running (else only [Kind.NOW] chapters are picked).
     * [skip]: chapters that failed or were found empty this session (not tried again until the app restarts).
     */
    fun next(books: List<BookState>, ahead: Boolean, skip: Set<Pair<String, Int>> = emptySet()): Pick? {
        val all = books.flatMap(::order).filter { (it.bookId to it.audioChapter) !in skip }
        return all.firstOrNull { it.kind == Kind.NOW } ?: if (ahead) all.firstOrNull() else null
    }
}
