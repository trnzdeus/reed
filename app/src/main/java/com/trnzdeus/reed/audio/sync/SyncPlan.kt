package com.trnzdeus.reed.audio.sync

import com.trnzdeus.reed.audio.ChapterSync
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.PrepareMode

/**
 * Decides which audio chapter to prepare (sync) next (Step 30). Pure, so it's tested on the Mac.
 *
 * For the book you're in, the order is:
 *  1. the chapter playing (you're waiting for it),
 *  2. the chapter you opened or jumped to while reading (it may be about to play),
 *  3. the chapter after the one playing (so a chapter start never waits),
 *  4. chapters you picked ("Prepare…") or asked to re-sync, in reading order from where you are,
 *  5. Automatic mode only: the rest in reading order from where you are, then the chapters before it (wrapping round).
 *     In "I'll pick" mode nothing else is prepared ahead (Step 31).
 *  6. Automatic mode only (Step 40): chapters synced by an older engine, redone in the same order, after every chapter
 *     that has no sync at all. Their old timings stay in use until the new ones are saved.
 * Step 45: a landmark pass ([Pick.landmarks]) improves a synced chapter with the speech model, never before its normal
 * sync: for the chapter playing, the one you're reading and the one after playing right after their syncs (and chapters
 * you asked for); in Automatic mode the rest after every chapter's normal sync, before the older engines' redos. Always
 * [Kind.AHEAD] (the battery switches apply).
 * Step 46: a word pass ([Pick.words]) times each word of a chapter whose landmark pass is done, in the same order as the
 * landmark passes, right after them (and AHEAD too). A catch-up burst ([Pick.fromMs]) is the word pass of the next few
 * minutes ahead of the playhead when that stretch isn't timed yet: [Kind.NOW] (playback is waiting), right after the syncs.
 * Other books follow, each from its own bookmark onwards. 1–3 are [Kind.NOW]: done straight away, even on low battery.
 * 4–5 are [Kind.AHEAD]: only while the background work runs (the battery switches can pause it), on low-priority threads.
 */
object SyncPlan {

    enum class Kind { NOW, AHEAD }

    /**
     * [resync]: sync it again although it's synced (asked for in the Chapters panel; the old sync is used until then).
     * [landmarks]: not a sync but its landmark pass (Step 45).
     */
    data class Pick(
        val bookId: String,
        val audioChapter: Int,
        val kind: Kind,
        val resync: Boolean = false,
        val landmarks: Boolean = false,
        /** Step 46: not a sync but its word pass; with [fromMs]..[toMs] (whole-book ms) a catch-up burst of that stretch. */
        val words: Boolean = false,
        val fromMs: Long? = null,
        val toMs: Long? = null,
        /** Step 52: not a sync but its picture pass (the words in its pictures). */
        val pictures: Boolean = false,
        /** R3: not a sync but the book's listening check (every chapter's opening; [audioChapter] is 0). */
        val opening: Boolean = false,
    ) {
        val burst: Boolean get() = words && fromMs != null
    }

    /** Step 46: the stretch ahead of the playhead (whole-book ms) that playback will reach before it has word times. */
    data class Burst(val audioChapter: Int, val fromMs: Long, val toMs: Long)

    /**
     * One book as the plan sees it.
     * [upToDate]: chapters synced by the current engine. [saved]: chapters with ANY saved sync (also an older engine's):
     * a chapter you play or open is redone at once when its sync is out of date; the rest are redone last, in Automatic
     * mode only (Step 40). Redoing one is a re-sync: its old sync is used until the new one is saved.
     * [playing] / [reading]: only for the book you're in. [bookmark]: the audio chapter of where you last were.
     * [mode]: Automatic or I'll pick. [requests]: chapters picked to prepare (false) or re-sync (true).
     */
    data class BookState(
        val bookId: String,
        val chapters: List<BookChapter>,
        val upToDate: Set<Int>,
        val saved: Set<Int> = upToDate,
        val playing: Int? = null,
        val reading: Int? = null,
        val bookmark: Int? = null,
        val mode: PrepareMode = PrepareMode.AUTOMATIC,
        val requests: Map<Int, Boolean> = emptyMap(),
        /** Step 45: chapters synced by the current engine that still want a landmark pass (empty = landmarks off). */
        val needsLandmarks: Set<Int> = emptySet(),
        /** Step 46: chapters whose landmark pass is done (or landmarks are off) that still want their word pass. */
        val needsWords: Set<Int> = emptySet(),
        /** Step 46: only for the book you're in, while playing. */
        val burst: Burst? = null,
        /** Step 52: chapters whose word pass is done (or words are off) that still want their picture pass. */
        val needsPictures: Set<Int> = emptySet(),
        /** R3: the book has chapter openings the listening check hasn't heard yet. */
        val needsOpening: Boolean = false,
    )

    /**
     * Step 52, Terry's question 1 (docs/plan-step-52-ocr.md §9): true = every synced chapter's pictures are read in the
     * background, last, in Automatic mode (books already in the Library too); false = only the chapter you play or open,
     * the next one, and chapters you ask for.
     */
    const val PICTURES_IN_BACKGROUND = true

    /** Can this chapter be synced at all? Not audio-only chapters (credits), not text the audio doesn't cover. */
    fun hasText(chapters: List<BookChapter>, index: Int): Boolean {
        val start = chapters.getOrNull(index)?.text?.start ?: return false
        return ChapterSync.hasAudio(chapters, start)
    }

    /** The chapters of one book in the order to prepare them, each with its kind. */
    fun order(book: BookState): List<Pick> {
        val n = book.chapters.size
        // A chapter you're in is redone if its sync is out of date; one prepared ahead only if it has none at all, until
        // the last pass ([outdatedToo]: older engines' syncs, Step 40)
        fun wanted(i: Int?, youAreIn: Boolean) = i != null && i in 0 until n && hasText(book.chapters, i) &&
            i !in book.upToDate && (youAreIn || i !in book.saved)
        val picks = LinkedHashMap<Int, Pick>()
        fun add(i: Int?, kind: Kind, youAreIn: Boolean = false, outdatedToo: Boolean = false) {
            // A chapter with an older sync is a re-sync: the old one keeps being used (and shown as ready) until then
            if (wanted(i, youAreIn || outdatedToo) && i!! !in picks) picks[i] = Pick(book.bookId, i, kind, resync = i in book.saved)
        }

        // RW2: a re-sync asked for the chapter playing (a "Narrator is here" anchor, or Re-sync in the Chapters panel) first
        book.playing?.takeIf { book.requests[it] == true && it in 0 until n && hasText(book.chapters, it) }
            ?.let { picks[it] = Pick(book.bookId, it, Kind.NOW, resync = it in book.saved) }
        add(book.playing, Kind.NOW, youAreIn = true)
        add(book.reading, Kind.NOW, youAreIn = true)
        book.playing?.let { add(it + 1, Kind.NOW) }
        // Step 45: the landmark passes, after the syncs they improve
        val landmarkPicks = LinkedHashMap<Int, Pick>()
        fun addLandmarks(i: Int?) {
            if (i != null && i in book.needsLandmarks && i !in landmarkPicks && hasText(book.chapters, i)) {
                landmarkPicks[i] = Pick(book.bookId, i, Kind.AHEAD, landmarks = true)
            }
        }
        addLandmarks(book.playing)
        addLandmarks(book.reading)
        book.playing?.let { addLandmarks(it + 1) }
        // Step 46: the word passes, after the landmark passes they follow
        val wordPicks = LinkedHashMap<Int, Pick>()
        fun addWords(i: Int?) {
            if (i != null && i in book.needsWords && i !in wordPicks && hasText(book.chapters, i)) {
                wordPicks[i] = Pick(book.bookId, i, Kind.AHEAD, words = true)
            }
        }
        addWords(book.playing)
        addWords(book.reading)
        book.playing?.let { addWords(it + 1) }
        // Step 52: the picture passes, after the word passes they follow
        val picturePicks = LinkedHashMap<Int, Pick>()
        fun addPictures(i: Int?) {
            if (i != null && i in book.needsPictures && i !in picturePicks && hasText(book.chapters, i)) {
                picturePicks[i] = Pick(book.bookId, i, Kind.AHEAD, pictures = true)
            }
        }
        addPictures(book.playing)
        addPictures(book.reading)
        book.playing?.let { addPictures(it + 1) }
        val burst = book.burst?.takeIf { it.audioChapter == book.playing && it.audioChapter in book.needsWords }
            ?.let { Pick(book.bookId, it.audioChapter, Kind.NOW, words = true, fromMs = it.fromMs, toMs = it.toMs) }
        val from = (book.playing ?: book.reading ?: book.bookmark ?: 0).coerceIn(0, maxOf(n - 1, 0))
        val fromHere = (0 until n).map { (from + it) % n }
        // What you asked for: picked chapters (if not ready yet), and re-syncs (even though they're synced)
        for (i in fromHere) {
            val resync = book.requests[i] ?: continue
            if (i in picks || !hasText(book.chapters, i)) continue
            if (resync) picks[i] = Pick(book.bookId, i, Kind.AHEAD, resync = true) else add(i, Kind.AHEAD)
        }
        for (i in fromHere) if (i in book.requests) addLandmarks(i)
        for (i in fromHere) if (i in book.requests) addWords(i)
        for (i in fromHere) if (i in book.requests) addPictures(i)
        val now = picks.values.filter { it.kind == Kind.NOW }
        val asked = picks.values.filter { it.kind != Kind.NOW }
        val yours = landmarkPicks.values.toList()
        val yourWords = wordPicks.values.toList()
        val yourPictures = picturePicks.values.toList()
        val restPictures = ArrayList<Pick>()
        val restWords = ArrayList<Pick>()
        val rest = LinkedHashMap<Int, Pick>()
        val restLandmarks = ArrayList<Pick>()
        val outdated = ArrayList<Pick>()
        if (book.mode == PrepareMode.AUTOMATIC) {
            val before = picks.keys.toSet()
            for (i in fromHere) add(i, Kind.AHEAD)
            picks.filterKeys { it !in before }.forEach { (k, v) -> rest[k] = v }
            for (i in fromHere) addLandmarks(i)
            restLandmarks += landmarkPicks.values.filter { it !in yours }
            for (i in fromHere) addWords(i)
            restWords += wordPicks.values.filter { it !in yourWords }
            if (PICTURES_IN_BACKGROUND) {
                for (i in fromHere) addPictures(i)
                restPictures += picturePicks.values.filter { it !in yourPictures }
            }
            val beforeOutdated = picks.keys.toSet()
            for (i in fromHere) add(i, Kind.AHEAD, outdatedToo = true)
            outdated += picks.filterKeys { it !in beforeOutdated }.values
        }
        // R3: the listening check, once per book, right after what you're waiting for: it can pair chapters again (then
        // they're synced again), so it comes before the passes that improve a chapter's sync
        val opening = if (book.needsOpening) listOf(Pick(book.bookId, 0, Kind.AHEAD, opening = true)) else emptyList()
        return now + listOfNotNull(burst) + opening + yours + yourWords + yourPictures + asked + rest.values + restLandmarks + restWords +
            restPictures + outdated
    }

    /**
     * The next chapter to prepare across [books] (the book you're in first), or null when nothing is left.
     * [ahead] = whether the background work is running (else only [Kind.NOW] chapters are picked).
     * [skip]: chapters that failed or were found empty this session (not tried again until the app restarts).
     */
    fun next(
        books: List<BookState>,
        ahead: Boolean,
        skip: Set<Pair<String, Int>> = emptySet(),
        skipLandmarks: Set<Pair<String, Int>> = emptySet(),
        skipWords: Set<Pair<String, Int>> = emptySet(),
        skipPictures: Set<Pair<String, Int>> = emptySet(),
        /** R3: books whose listening check failed this session. */
        skipOpenings: Set<String> = emptySet(),
    ): Pick? {
        val all = books.flatMap(::order).filter {
            if (it.opening) return@filter it.bookId !in skipOpenings
            (it.bookId to it.audioChapter) !in when { it.landmarks -> skipLandmarks; it.words -> skipWords; it.pictures -> skipPictures; else -> skip }
        }
        return all.firstOrNull { it.kind == Kind.NOW } ?: if (ahead) all.firstOrNull() else null
    }
}
