package com.trnzdeus.reed.audio

import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.audio.analysis.LoudnessMeter
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.ChapterStore
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.sync.chapters.SingleFileChapters
import com.trnzdeus.reed.sync.chapters.TitleBreak
import com.trnzdeus.reed.sync.words.Fbank
import kotlinx.coroutines.ensureActive
import com.trnzdeus.reed.audio.analysis.Mp3Indexes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Finds the chapter breaks of a book with one audio file and no markers (Step 39), as they're needed: before a chapter
 * is synced, its start and its end are listened for (only a few minutes of audio round each guess are decoded), saved,
 * and every chapter not found yet is guessed again from what's been found (the narrator's real pace). The preparing
 * queue decides the order: the chapter you open first, then the next, then the rest in the background.
 */
class ChapterRefiner(
    private val repository: LibraryRepository,
    private val loader: ChapterLoader,
    private val store: ChapterStore,
    /** Step 52d: the speech model, to hear each found break's chapter title ([TitleBreak]); null = off. */
    private val speech: com.trnzdeus.reed.speech.Speech? = null,
) {
    private val lock = Mutex()
    private val sections = HashMap<String, List<BookSections.Section>>()

    /**
     * Makes sure [audioChapter]'s start and end are found. Does nothing for books whose chapters come from markers or
     * from one file per chapter (they're all found already). Returns the chapters as they now stand.
     */
    suspend fun ensure(bookId: String, audioChapter: Int): List<BookChapter> = lock.withLock { withContext(Dispatchers.IO) { ensureLocked(bookId, audioChapter) } }

    private suspend fun ensureLocked(bookId: String, audioChapter: Int): List<BookChapter> {
        val chapters = loader.chapters(bookId)
        val needed = listOf(audioChapter, audioChapter + 1).filter { it in chapters.indices }
        if (chapters.isEmpty() || needed.all { chapters[it].startFound }) return chapters
        val book = repository.bookForListening(bookId) ?: return chapters
        val file = book.audioFiles.singleOrNull()?.takeIf(File::exists) ?: return chapters
        val narrated = sections.getOrPut(bookId) { loader.narratedSections(bookId) ?: return chapters }
        if (chapters.size != narrated.size + 2) return chapters // not a book this finder made
        val reported = withContext(Dispatchers.IO) { AudioFiles.durationOf(file) } ?: return chapters
        val total = loader.lengthOf(file, reported)

        // Boundary b = where chapter b + 1 starts (chapter 0 is the opening credits)
        val found = chapters.indices.drop(1).filter { chapters[it].startFound }.associate { it - 1 to chapters[it].startMs }
        // The silence map (Step 39b): quiet stretches from the MP3's frames, the candidates for each break
        val quiet = Mp3Indexes.of(file)?.quietRunsMs().orEmpty()
        // Step 41i: the pattern's firm guesses (breaks on clear pauses of the silence map) lead the rest, not the file's edges
        val priors = loader.oneFilePlan(bookId)?.priors.orEmpty()
        val search = SingleFileChapters.Search(narrated.map { it.section.words }, total, found, quiet, priors = priors)
        val began = SystemClock.elapsedRealtime()
        // This chapter's start and end at the same time, one decoder each (the rest of the phone, playback included,
        // keeps its cores). Cancellable: opening another chapter stops this at once.
        suspend fun findOne(b: Int): SingleFileChapters.Found {
            val one = SystemClock.elapsedRealtime()
            var decodeMs = 0L
            val f = search.find(b) { window ->
                val loudness = LoudnessMeter().measure(listOf(file), listOf(total), window.first, window.last, maxDecoders = 1)
                decodeMs += loudness.decodeMs
                loudness.frames
            }
            Log.i(
                TAG,
                "Chapter break ${b + 1} (${narrated.getOrNull(b)?.entry?.title ?: "closing credits"}): " +
                    (f.pause?.let { "found at ${f.ms} ms after a ${it.pauseMs} ms pause" } ?: "no clear break heard, guess ${f.ms} ms kept") +
                    " (guess ${f.plan.guessMs} ms ± ${f.plan.sigmaMs / 1000} s; listened to ${f.listenedMs / 1000} s of audio, ${f.stage}; " +
                    "took ${SystemClock.elapsedRealtime() - one} ms, decoding $decodeMs ms)",
            )
            return f
        }
        val todo = search.boundariesFor(audioChapter).filter { it !in search.found }
        val results = kotlinx.coroutines.coroutineScope { todo.map { b -> async { findOne(b) } }.awaitAll() }
        // Found side by side, the two can't see each other: if both took the same pause, look for the second again
        if (results.size == 2 && kotlin.math.abs(results[0].ms - results[1].ms) < 1_500) {
            Log.i(TAG, "Both breaks of audio chapter $audioChapter took the same pause; looking for break ${todo[1] + 1} again")
            search.forget(todo[1])
            findOne(todo[1])
        }
        if (speech != null) hearTitles(bookId, file, total, narrated, todo, search)
        val updated = chaptersFrom(narrated, search.all(), search.found.keys, total)
        store.updateTimes(bookId, updated)
        loader.changed()
        Log.i(TAG, "Audio chapter $audioChapter ready to sync in ${SystemClock.elapsedRealtime() - began} ms (${search.found.size} of ${narrated.size + 1} breaks found)")
        return updated
    }

    /**
     * Step 52d part 2: hears ±[TitleBreak.HALF_WINDOW_MS] round each just-found break ([todo]) and moves it to where the
     * chapter's title is heard, when [TitleBreak.moved] says so (a break too late always; too early only when the end of
     * the previous chapter is heard before the title). The model is loaded once for these breaks and closed after. Any
     * failure keeps the breaks as found.
     */
    private suspend fun hearTitles(bookId: String, file: File, total: Long, narrated: List<BookSections.Section>, todo: List<Int>, search: SingleFileChapters.Search) {
        val model = speech ?: return
        val breaks = todo.filter { it < narrated.size } // the closing credits have no title
        if (breaks.isEmpty()) return
        val began = SystemClock.elapsedRealtime()
        try {
            val windows = com.trnzdeus.reed.audio.analysis.ClipDecoder().use { decoder ->
                breaks.associateWith { b ->
                    val at = search.found.getValue(b)
                    val from = (at - TitleBreak.HALF_WINDOW_MS).coerceAtLeast(0)
                    from to decoder.decode(listOf(file), listOf(total), from, minOf(total, at + TitleBreak.HALF_WINDOW_MS))
                }
            }
            val endings = previousEndings(bookId, narrated, breaks)
            model.open().use { session ->
                for (b in breaks) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val (from, samples) = windows.getValue(b)
                    val piece = (15_000L * Fbank.RATE / 1000).toInt()
                    val heard = ArrayList<Pair<String, Long>>()
                    for (p in samples.indices step piece) {
                        val x = samples.copyOfRange(p, minOf(samples.size, p + piece))
                        if (x.size < Fbank.RATE / 2) continue
                        val offset = from + p * 1000L / Fbank.RATE
                        session.recognise(x).forEach { heard += it.text to it.startMs + offset }
                    }
                    // Only found neighbours limit the move (a guess next door is as far off as this break was)
                    val found = search.found
                    val at = found.getValue(b)
                    val after = found.filterKeys { it < b }.values.maxOrNull() ?: 0L
                    val before = found.filterKeys { it > b }.values.minOrNull() ?: total
                    val m = TitleBreak.moved(at, heard, narrated[b].name, after, before, endings[b].orEmpty())
                    if (m != null) {
                        search.record(b, m.breakMs)
                        Log.i(TAG, "Chapter break ${b + 1}: title heard at ${m.firstWordMs} ms (share %.2f); break moved $at → ${m.breakMs} ms".format(m.share))
                    } else TitleBreak.find(heard, narrated[b].name)?.let { h ->
                        val ending = TitleBreak.endingShare(at, heard, h, endings[b].orEmpty())
                        Log.i(TAG, "Chapter break ${b + 1}: title heard at ${h.firstWordMs} ms, break kept at $at ms (heard before the title: " +
                            "${ending?.let { "%.2f".format(it) } ?: "too few words"} the previous chapter's ending)")
                    }
                }
            }
            Log.i(TAG, "Title check of ${breaks.size} breaks took ${SystemClock.elapsedRealtime() - began} ms")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Title check failed; breaks kept as found", e)
        }
    }

    /** The last sentences of the section before each break's chapter (what's heard before a title moved later). */
    private suspend fun previousEndings(bookId: String, narrated: List<BookSections.Section>, breaks: List<Int>): Map<Int, String> {
        val epub = repository.bookForReading(bookId)?.epubFile?.takeIf(File::exists) ?: return emptyMap()
        return com.trnzdeus.reed.epub.EpubFile.open(epub).use { e ->
            val chapters = e.chapters().toList()
            breaks.filter { it > 0 }.associateWith { b ->
                com.trnzdeus.reed.audio.sync.ChapterText.sentences(chapters, narrated[b - 1].range).takeLast(40).joinToString(" ") { it.text }
            }
        }
    }

    companion object {
        private const val TAG = "ChapterFinder"

        /** The chapters of a one-file book from its boundaries (see [SingleFileChapters]): credits, one per section, credits. */
        fun chaptersFrom(sections: List<BookSections.Section>, boundaries: LongArray, found: Set<Int>, totalMs: Long): List<BookChapter> {
            val n = sections.size
            return buildList {
                add(BookChapter("Opening Credits", 0, boundaries[0]))
                sections.forEachIndexed { k, s ->
                    add(BookSections.bookChapter(s.entry.title, boundaries[k], boundaries[k + 1], s, startFound = k in found))
                }
                add(BookChapter("End Credits", boundaries[n], totalMs, startFound = n in found))
            }
        }
    }
}
