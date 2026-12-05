package com.trnzdeus.reed.library

import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.BookTime
import com.trnzdeus.reed.audio.Speed
import com.trnzdeus.reed.audio.formatTime
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.BookKind

/** Where a book stands, for the filter chips and the shelf's label. */
enum class BookStatus { NEW, READING, FINISHED }

/** The filter chips, in order: All · Reading · Finished · To start. */
enum class ShelfFilter { ALL, READING, FINISHED, TO_START }

/**
 * The Shelf's kind filter (Step 42): all books, or one [BookKind]; combines with [ShelfFilter]. Its choices are made from
 * [BookKind.entries] (All · book · headphones · both), so a kind added later gets its own choice by itself.
 */
sealed interface KindFilter {
    /** For tests and saved state: "ALL", or the kind's name. */
    val key: String

    data object All : KindFilter { override val key = "ALL" }
    data class Only(val kind: BookKind) : KindFilter { override val key: String get() = kind.name }

    companion object {
        /** Every choice, in the order shown. */
        val entries: List<KindFilter> get() = listOf(All) + BookKind.entries.map(::Only)
    }
}

/**
 * What the Library knows about a book's text, for an ebook-only book's card (Step 42): its chapters (where each starts,
 * its words, its number). Read from the EPUB once; the text never changes.
 */
data class TextFacts(val chapters: List<TextChapter>) {
    val totalWords: Int get() = chapters.sumOf { it.words }
}

/**
 * One contents section: where it starts, its words, its chapter number ("Chapter 14" → 14, else its place among the real
 * chapters; null = not a chapter, Step 48) and its name (shown instead of a number).
 */
data class TextChapter(val start: com.trnzdeus.reed.epub.SentenceId, val words: Int, val number: Int?, val name: String = "")

/**
 * What the Library knows about a book's audio (only looked up for books opened or played): the files' lengths, the
 * chapters, and where the reading bookmark's sentence is in the audio ([bookmarkMs]: from the sync map, or the start of
 * its chapter if that isn't synced yet; null if unknown).
 */
data class AudioFacts(val fileDurationsMs: List<Long?>, val chapters: List<BookChapter>, val bookmarkMs: Long? = null) {
    val bookTime = BookTime(fileDurationsMs)
}

/**
 * One book as the Library shows it, with every label worked out beforehand (so the screen never builds text while
 * scrolling). [chapterLine] and [timeLeft] are only filled for books in the Continue deck, and only when the audio's
 * length is known.
 */
data class LibraryBook(
    val book: Book,
    /** The real progress, 0–1: the more recent of reading and listening. */
    val progress: Float,
    val status: BookStatus,
    /** "42%" (for New / Finished the screen shows its own words) */
    val percent: String,
    /** When the book was last read or listened to (0 = never). */
    val lastUsed: Long,
    /** "CH 18 · 5:51:02" */
    val chapterLine: String? = null,
    /** "1:14": hours:minutes left at the book's speed (an ebook-only book: reading time, see [toRead]) */
    val timeLeft: String? = null,
    /** Step 42: [timeLeft] is reading time ("TO READ"), not listening time ("LEFT"): an ebook-only book. */
    val toRead: Boolean = false,
    /** Step 48: [timeLeft] is a number of pages ("8 PAGES LEFT"): a comic. */
    val pagesLeft: Boolean = false,
) {
    val id: String get() = book.id
}

/** The pure rules behind the Library (tested on the Mac in LibraryModelTest). */
object LibraryModel {

    const val DECK_SIZE = 3
    private const val FINISHED_AT = 0.999f

    /**
     * The real progress: whichever happened last. Reading saves its % with the bookmark; listening saves only the audio
     * position, so then it's that position ÷ the book's length.
     */
    fun realProgress(book: Book, facts: AudioFacts?): Float {
        val listening = book.listening ?: return book.progress
        if ((book.listenedAt ?: 0L) <= (book.bookmarkAt ?: -1L)) return book.progress
        val total = facts?.bookTime?.totalMs?.takeIf { it > 0 } ?: return book.progress
        return (facts.bookTime.bookPosition(listening).toFloat() / total).coerceIn(0f, 1f)
    }

    fun status(book: Book, progress: Float): BookStatus = when {
        progress >= FINISHED_AT -> BookStatus.FINISHED
        book.started || book.listening != null -> BookStatus.READING
        else -> BookStatus.NEW
    }

    /** "42%". Rounded down, so a book is only "100%" when it's really finished. */
    fun percent(progress: Float): String = "${(progress * 100).toInt().coerceIn(0, 100)}%"

    fun lastUsed(book: Book): Long = maxOf(book.bookmarkAt ?: 0L, book.listenedAt ?: 0L, book.comicAt ?: 0L)

    /**
     * Where the book is in its audio (whole-book ms): the listening position if listening was last; else the bookmark's
     * sentence in the audio ([AudioFacts.bookmarkMs]); else, as a last resort, the reading % applied to the audio's length
     * (rough: the text and the audio don't run at exactly the same pace).
     */
    fun audioPosition(book: Book, facts: AudioFacts, progress: Float): Long? {
        val total = facts.bookTime.totalMs ?: return null
        val listening = book.listening
        return when {
            listening != null && (book.listenedAt ?: 0L) > (book.bookmarkAt ?: -1L) ->
                facts.bookTime.bookPosition(listening).coerceIn(0L, total)
            facts.bookmarkMs != null -> facts.bookmarkMs.coerceIn(0L, total)
            else -> (progress * total).toLong()
        }
    }

    /**
     * "CH 18": the chapter's number ([com.trnzdeus.reed.audio.ChapterNumbers]: the number in its name, else its place among
     * the real chapters); a part that isn't a chapter (opening credits, a prologue…) by its name (Step 48).
     */
    fun chapterLabel(chapters: List<BookChapter>, positionMs: Long): String? {
        val index = BookChapters.indexAt(chapters, positionMs) ?: return null
        return com.trnzdeus.reed.audio.ChapterNumbers.of(com.trnzdeus.reed.audio.ChapterNumbers.parts(chapters))[index]
            ?.let { "CH %02d".format(it) }
            ?: chapters[index].let { it.epubTitle ?: it.audioTitle }
                ?.let(com.trnzdeus.reed.ui.ChapterTitles::tidy)?.takeIf(String::isNotEmpty) // W9a: shown tidy
    }

    /** The number of the chapter at [positionMs] (see [chapterLabel]); null before the first or for a part that isn't one. */
    fun chapterNumber(chapters: List<BookChapter>, positionMs: Long): Int? {
        val index = BookChapters.indexAt(chapters, positionMs) ?: return null
        return com.trnzdeus.reed.audio.ChapterNumbers.of(com.trnzdeus.reed.audio.ChapterNumbers.parts(chapters))[index]
    }

    /** "1:14" (hours:minutes) of real time left at [speed] (CLAUDE.md: time left is divided by the speed). */
    fun timeLeft(totalMs: Long, positionMs: Long, speed: Float): String {
        val minutes = Speed.realTimeMs(totalMs - positionMs, speed) / 60_000
        return "%d:%02d".format(minutes / 60, minutes % 60)
    }

    /** Words read a minute, for reading times (Step 42, design.md: "~230 words a minute"). */
    const val WORDS_PER_MINUTE = 230

    /** Minutes it takes to read [words], rounded up ("19 MIN" in the Chapters panel); 0 words = 0. */
    fun readingMinutes(words: Int): Int = if (words <= 0) 0 else (words + WORDS_PER_MINUTE - 1) / WORDS_PER_MINUTE

    /** "1:14" (hours:minutes) of reading left at [progress] (0–1). Speed doesn't matter: it's reading, not listening. */
    fun readingLeft(totalWords: Int, progress: Float): String {
        val minutes = readingMinutes((totalWords * (1f - progress.coerceIn(0f, 1f))).toInt())
        return "%d:%02d".format(minutes / 60, minutes % 60)
    }

    /** The text chapter [at] is in; null before the first. */
    fun textChapter(facts: TextFacts, at: com.trnzdeus.reed.epub.SentenceId): TextChapter? =
        facts.chapters.lastOrNull { it.start <= at }

    /** The number of the chapter [at] is in ([TextChapter.number]); null before the first or in a part that isn't one. */
    fun textChapterNumber(facts: TextFacts, at: com.trnzdeus.reed.epub.SentenceId): Int? = textChapter(facts, at)?.number

    /**
     * An ebook-only book ([Book.kind] EBOOK; Step 42) for the Library: in the deck, "CH 14 · 73%" and the reading time
     * left ("TO READ"). Without [text] (not read yet) only the percentage.
     */
    fun describeEbook(book: Book, text: TextFacts?, inDeck: Boolean): LibraryBook {
        val progress = book.progress
        val status = status(book, progress)
        var chapterLine: String? = null
        var timeLeft: String? = null
        if (inDeck) {
            val chapter = text?.let { t -> book.bookmark?.let { textChapter(t, it) } }
            val label = chapter?.let { c -> c.number?.let { "CH %02d".format(it) } ?: c.name.takeIf(String::isNotBlank) }
            chapterLine = listOfNotNull(label, percent(progress)).joinToString(" · ")
            timeLeft = text?.let { readingLeft(it.totalWords, progress) }
        }
        return LibraryBook(book, progress, status, percent(progress), lastUsed(book), chapterLine, timeLeft, toRead = true)
    }

    /**
     * A comic (Step 48) for the Library: its progress is the share of pages reached (page 4 of 12 = 33%, the last page =
     * Finished); in the deck, mono "PAGE 4 OF 12" and the pages left ("8 PAGES LEFT").
     */
    fun describeComic(book: Book, inDeck: Boolean): LibraryBook {
        val progress = book.progress
        val status = status(book, progress)
        val page = (book.comicPage ?: 0).coerceIn(0, (book.pageCount - 1).coerceAtLeast(0))
        val line = if (inDeck) "PAGE ${page + 1} OF ${book.pageCount}" else null
        val left = if (inDeck) (book.pageCount - page - 1).coerceAtLeast(0).toString() else null
        return LibraryBook(book, progress, status, percent(progress), lastUsed(book), line, left, pagesLeft = true)
    }

    /** Whether [book] is shown for the kind filter [kind]. */
    fun matchesKind(book: LibraryBook, kind: KindFilter): Boolean = when (kind) {
        KindFilter.All -> true
        is KindFilter.Only -> book.book.kind == kind.kind
    }

    /** The Shelf: the books shown for both filters (the chips and the kind), in the library's order. */
    fun shelf(books: List<LibraryBook>, filter: ShelfFilter, kind: KindFilter): List<LibraryBook> =
        books.filter { matches(it, filter) && matchesKind(it, kind) }

    /** Builds one [LibraryBook]. [inDeck] adds the chapter line and time left (when the audio's length is known). */
    fun describe(book: Book, facts: AudioFacts?, inDeck: Boolean): LibraryBook {
        val progress = realProgress(book, facts)
        val status = status(book, progress)
        var chapterLine: String? = null
        var timeLeft: String? = null
        val position = facts?.let { audioPosition(book, it, progress) }
        val total = facts?.bookTime?.totalMs
        if (inDeck && facts != null && position != null && total != null) {
            chapterLine = listOfNotNull(chapterLabel(facts.chapters, position), formatTime(position)).joinToString(" · ")
            timeLeft = timeLeft(total, position, book.speed)
        }
        return LibraryBook(book, progress, status, percent(progress), lastUsed(book), chapterLine, timeLeft)
    }

    /** The Continue deck: up to [DECK_SIZE] books in progress, most recently used first (their ids). */
    fun deck(books: List<LibraryBook>): List<String> =
        books.filter { it.status == BookStatus.READING }.sortedByDescending { it.lastUsed }.take(DECK_SIZE).map { it.id }

    /** Swiping the front card away sends it to the back. */
    fun cycle(order: List<String>): List<String> = if (order.size < 2) order else order.drop(1) + order.first()

    /** Tapping a peeking card brings it to the front; the others keep their order. */
    fun bringForward(order: List<String>, id: String): List<String> = if (id !in order) order else listOf(id) + (order - id)

    /** Keeps the user's deck order across library updates: known books stay where they were, new ones go to the back. */
    fun keepOrder(previous: List<String>, current: List<String>): List<String> =
        previous.filter { it in current } + current.filter { it !in previous }

    fun matches(book: LibraryBook, filter: ShelfFilter): Boolean = when (filter) {
        ShelfFilter.ALL -> true
        ShelfFilter.READING -> book.status == BookStatus.READING
        ShelfFilter.FINISHED -> book.status == BookStatus.FINISHED
        ShelfFilter.TO_START -> book.status == BookStatus.NEW
    }

    fun counts(books: List<LibraryBook>): Map<ShelfFilter, Int> =
        ShelfFilter.entries.associateWith { f -> books.count { matches(it, f) } }

}
