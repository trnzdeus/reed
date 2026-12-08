package com.trnzdeus.reed.audio.sync

import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.audio.AudioFiles
import com.trnzdeus.reed.audio.BookSections
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.audio.analysis.ClipDecoder
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.speech.ModelSpeech
import com.trnzdeus.reed.speech.Speech
import com.trnzdeus.reed.speech.SpeechSession
import com.trnzdeus.reed.sync.chapters.OpeningCheck
import com.trnzdeus.reed.sync.words.Fbank
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * R3 (5 Dec 2026): the chapter-opening listening check, on the phone ([OpeningCheck] has the rule; docs/decisions.md).
 * One background job per book (a [SyncPlan.Pick] with `opening`): for every audio chapter not heard yet, decode its
 * opening in 15 s pieces (until [OpeningCheck.LISTEN_MS] after the first heard word, at most [OpeningCheck.HEAR_MS]), hear
 * it with the speech model (loaded once for the job, closed straight after), and judge it against every section's title
 * and opening words.
 * - A book with chapter markers or one file per chapter: the chapters are paired again with what was heard
 *   ([ChapterLoader.repair]); a chapter whose text changes is synced again (its old sync no longer counts).
 * - One file without markers: the pairing follows the text's order (nothing to change); listening can only doubt a start.
 * Either way, a chapter whose opening the listening heard as other text (without a clear answer that could fix it) is
 * doubted: SYNC UNSURE, no sentence highlight ([OpeningDoubts]).
 *
 * What was heard is kept per book in books/<id>/opening-check.tsv (numbers only: verdicts, no words), so it's done once.
 */
class OpeningPass(
    private val repository: LibraryRepository,
    private val chapterLoader: ChapterLoader,
    private val speech: Speech?,
    /** books/<id>/ for a book id (removed with the book). */
    private val folderOf: (String) -> File,
    /** RW2: the reader's own pairings ("Move the sync here"); null in tests without them. */
    private val userPairings: UserPairings? = null,
) {
    /** Does [bookId] have chapters the check hasn't heard yet (with the current rule)? */
    suspend fun needed(bookId: String): Boolean {
        if (speech == null) return false
        val chapters = chapterLoader.chapters(bookId)
        if (chapters.size < 2 || repository.bookForReading(bookId) == null) return false // one chapter: nothing to pair
        val saved = load(bookId)
        return toHear(chapters).any { it.startMs !in saved }
    }

    /** The chapters to hear: every one whose start is known (a one-file book's guessed starts wait until they're found). */
    private fun toHear(chapters: List<BookChapter>) = chapters.filter { it.startFound && it.endMs > it.startMs }

    suspend fun run(bookId: String, dispatcher: CoroutineDispatcher = Dispatchers.Default): SyncStatus {
        val model = speech ?: return SyncStatus.Synced
        val began = SystemClock.elapsedRealtime()
        return try {
            val chapters = chapterLoader.chapters(bookId)
            val sections = chapterLoader.sectionsOf(bookId) ?: return SyncStatus.Failed("Couldn't read the book")
            val book = repository.bookForListening(bookId) ?: return SyncStatus.Failed("Book not found")
            val epub = repository.bookForReading(bookId)?.epubFile?.takeIf(File::exists) ?: return SyncStatus.Failed("Couldn't read the book")
            val durations = withContext(Dispatchers.IO) { book.audioFiles.map { AudioFiles.durationOf(it) ?: error("Unknown length: ${it.name}") } }
            val checkSections = withContext(dispatcher) { openings(epub, sections) }
            val saved = load(bookId).toMutableMap()
            val missing = toHear(chapters).filter { it.startMs !in saved }
            var heardMs = 0L
            var loadMs = 0L
            if (missing.isNotEmpty()) withContext(dispatcher) {
                ClipDecoder().use { decoder ->
                    // A few openings at a time: decoded first (the slow part), then the model is loaded for the listening
                    // alone and closed straight after (Step 45's lesson: the model is the big part of the memory)
                    for (batch in missing.chunked(BATCH)) {
                        val clips = batch.map { c ->
                            ensureActive()
                            decoder.decode(book.audioFiles, durations, c.startMs, minOf(c.endMs, c.startMs + OpeningCheck.HEAR_MS))
                        }
                        model.open().use { session ->
                            loadMs += session.loadMs
                            for ((c, samples) in batch.zip(clips)) {
                                ensureActive()
                                val (words, ms) = hear(session, samples)
                                heardMs += ms
                                saved[c.startMs] = OpeningCheck.judge(OpeningCheck.window(words), checkSections)
                            }
                        }
                    }
                }
            }
            val heard = chapters.map { saved[it.startMs] }
            val (changed, final, doubts) = pairAgain(bookId, chapters, sections, saved)
            // W10 detailed log: each opening heard now, its verdict and scores, and the pairing it led to (numbers only)
            for (c in missing) {
                val v = saved[c.startMs] ?: continue
                val i = chapters.indexOf(c)
                val now = final.getOrNull(i)?.text?.let { t -> sections.indexOfFirst { it.range == t }.takeIf { it >= 0 } }
                SyncLog.record(
                    bookId, com.trnzdeus.reed.data.SyncLogKind.PAIRING, "audio_ch" to i, "kind" to v.kind.ordinal, "best" to v.best,
                    "score" to v.bestScore, "second" to v.second, "second_score" to v.secondScore, "heard_words" to v.heardWords,
                    "section" to now, "changed" to if (changed) 1 else 0, "doubted" to if (final.getOrNull(i)?.let { OpeningDoubts.Key.of(it) } in doubts) 1 else 0,
                )
            }
            val tookMs = SystemClock.elapsedRealtime() - began
            Log.i(TAG, "Listening check of $bookId: ${missing.size} openings heard (%.0f s of audio) in $tookMs ms (model load $loadMs ms); "
                .format(heardMs / 1000.0) + "verdicts ${heard.filterNotNull().groupingBy { it.kind }.eachCount()}; " +
                "${if (changed) "paired again" else "pairing kept"}; ${doubts.size} doubted; peak memory ${ModelSpeech.peakMemoryMb()} MB")
            SyncStatus.Synced
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Listening check of $bookId failed", e)
            SyncStatus.Failed("Listening check failed: ${e.message}")
        }
    }

    private data class Paired(val changed: Boolean, val chapters: List<BookChapter>, val doubts: Map<OpeningDoubts.Key, String>)

    /**
     * Pairs the chapters again with what was heard ([saved]) and the reader's own pairings (RW2: they win), then saves
     * the verdicts and the doubts. A one-file book without markers keeps its pairing (the text's order).
     */
    private suspend fun pairAgain(bookId: String, chapters: List<BookChapter>, sections: List<BookSections.Section>, saved: Map<Long, OpeningCheck.Verdict>): Paired {
        val estimated = chapterLoader.isEstimated(bookId)
        val users = userPairings?.load(bookId).orEmpty()
        val ranges = sections.map { it.range }
        val heard = UserPairingRules.merge(chapters.map { it.startMs }, saved, users, ranges)
        val changed = !estimated && chapterLoader.repair(bookId, sections, heard)
        val final = if (changed) chapterLoader.chapters(bookId) else chapters
        // the doubts judge each chapter by what decided its pairing: the reader's word where there is one
        val decided = saved + final.map { it.startMs }.zip(UserPairingRules.merge(final.map { it.startMs }, saved, users, ranges))
            .mapNotNull { (start, v) -> v?.let { start to it } }
        val doubts = doubtsOf(final, sections, decided)
        save(bookId, saved, doubts)
        OpeningDoubts.set(bookId, doubts)
        return Paired(changed, final, doubts)
    }

    /**
     * RW2: pairs [bookId]'s chapters again now, with the reader's pairings as they are saved (after "Move the sync here"
     * or its Undo). Nothing is heard. True if the pairing changed.
     */
    suspend fun applyPairings(bookId: String): Boolean {
        val chapters = chapterLoader.chapters(bookId)
        val sections = chapterLoader.sectionsOf(bookId) ?: return false
        return pairAgain(bookId, chapters, sections, load(bookId)).changed
    }

    /**
     * Hears one decoded opening ([samples], 16 kHz, from the chapter's start) in 15 s pieces, until [OpeningCheck.LISTEN_MS]
     * after the first heard word: (word, ms from the chapter's start) in order, and how much was heard (ms).
     */
    private fun hear(session: SpeechSession, samples: FloatArray): Pair<List<Pair<String, Long>>, Long> {
        val words = ArrayList<Pair<String, Long>>()
        val piece = (PIECE_MS * Fbank.RATE / 1000).toInt()
        var at = 0
        while (at < samples.size) {
            val atMs = at * 1000L / Fbank.RATE
            val first = words.firstOrNull()?.second
            if (first != null && atMs >= first + OpeningCheck.LISTEN_MS) break
            val to = minOf(samples.size, at + piece)
            if (to - at < Fbank.RATE / 2) break
            session.recognise(samples.copyOfRange(at, to)).forEach { words += it.text to it.startMs + atMs }
            at = to
        }
        return words to at * 1000L / Fbank.RATE
    }

    /** Each section as the check sees it: its name and its first words. */
    private fun openings(epub: File, sections: List<BookSections.Section>): List<OpeningCheck.Section> = EpubFile.open(epub).use { e ->
        val files = e.chapters().toList()
        sections.map { s ->
            val opening = StringBuilder()
            var words = 0
            for (sentence in ChapterText.sentences(files, s.range)) {
                opening.append(sentence.text).append(' ')
                words += sentence.text.split(' ').size
                if (words >= OpeningCheck.OPENING_WORDS) break
            }
            OpeningCheck.Section.of(s.name, opening.toString())
        }
    }

    // ---- saved verdicts: books/<id>/opening-check.tsv ----

    private fun file(bookId: String) = File(folderOf(bookId), FILE)

    private fun text(bookId: String): String? = try {
        file(bookId).takeIf(File::exists)?.readText()
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read the listening check of $bookId: $e")
        null
    }

    /** The saved verdicts by chapter start (ms). */
    internal fun load(bookId: String): Map<Long, OpeningCheck.Verdict> = text(bookId)?.let { readVerdicts(it) }.orEmpty()

    /**
     * W10 "Try a fix": forgets what was heard at [startMs] so the next [run] hears that opening again (with the latest
     * rule). Returns the old verdict (null = none was saved).
     */
    fun forget(bookId: String, startMs: Long): OpeningCheck.Verdict? {
        val verdicts = load(bookId).toMutableMap()
        val old = verdicts.remove(startMs) ?: return null
        save(bookId, verdicts, savedDoubts(bookId))
        return old
    }

    /** The saved verdict for the chapter starting at [startMs] (W10's log). */
    fun verdict(bookId: String, startMs: Long): OpeningCheck.Verdict? = load(bookId)[startMs]

    /** The saved doubts (read when [OpeningDoubts] first needs this book: no EPUB to open, nothing heard). */
    fun savedDoubts(bookId: String): Map<OpeningDoubts.Key, String> = text(bookId)?.let { readDoubts(it) }.orEmpty()

    private fun save(bookId: String, verdicts: Map<Long, OpeningCheck.Verdict>, doubts: Map<OpeningDoubts.Key, String>) {
        val f = file(bookId)
        if (f.parentFile?.exists() != true) return // the book is gone
        val tmp = File(f.path + ".tmp")
        tmp.writeText(format(verdicts, doubts))
        tmp.renameTo(f)
    }

    companion object {
        private const val TAG = "OpeningPass"
        private const val FILE = "opening-check.tsv"
        private const val HEADER = "# Reed listening check, rule"
        /** A line that names a doubted chapter (its audio and text) rather than a verdict. */
        private const val DOUBT = "D"
        private const val PIECE_MS = 15_000L
        /** Openings decoded per model load (~4.5 min of audio, ~17 MB of samples). */
        private const val BATCH = 3

        /** The saved file: a header with the rule's version, one line per verdict, one "D" line per doubted chapter. */
        fun format(verdicts: Map<Long, OpeningCheck.Verdict>, doubts: Map<OpeningDoubts.Key, String>): String = buildString {
            append("$HEADER ${OpeningCheck.VERSION}\n")
            for ((start, v) in verdicts.toSortedMap()) {
                append("$start\t${v.kind}\t${v.best ?: ""}\t${"%.4f".format(java.util.Locale.ROOT, v.bestScore)}\t${v.second ?: ""}\t")
                append("${"%.4f".format(java.util.Locale.ROOT, v.secondScore)}\t${v.heardWords}\n")
            }
            for ((k, reason) in doubts) {
                append("$DOUBT\t${k.startMs}\t${k.endMs}\t${k.text?.start?.chapter ?: ""}\t${k.text?.start?.sentence ?: 0}\t")
                append("${k.text?.end?.chapter ?: ""}\t${k.text?.end?.sentence ?: 0}\t${reason.replace('\t', ' ').replace('\n', ' ')}\n")
            }
        }

        /** The file's lines after its header; none if it was made with another rule. */
        private fun body(text: String): List<String> {
            val lines = text.lines().filter { it.isNotEmpty() }
            return if (lines.firstOrNull() != "$HEADER ${OpeningCheck.VERSION}") emptyList() else lines.drop(1)
        }

        fun readVerdicts(text: String): Map<Long, OpeningCheck.Verdict> = body(text).filterNot { it.startsWith("$DOUBT\t") }.mapNotNull { line ->
            val p = line.split("\t")
            if (p.size < 7) return@mapNotNull null
            p[0].toLong() to OpeningCheck.Verdict(
                OpeningCheck.Kind.valueOf(p[1]), p[2].toIntOrNull(), p[3].toDouble(), p[4].toIntOrNull(), p[5].toDouble(), p[6].toInt(),
            )
        }.toMap()

        fun readDoubts(text: String): Map<OpeningDoubts.Key, String> = body(text).filter { it.startsWith("$DOUBT\t") }.mapNotNull { line ->
            val p = line.split("\t")
            if (p.size < 8) return@mapNotNull null
            val range = p[3].toIntOrNull()?.let { c ->
                com.trnzdeus.reed.data.TextRange(
                    com.trnzdeus.reed.epub.SentenceId(c, p[4].toInt()),
                    p[5].toIntOrNull()?.let { e -> com.trnzdeus.reed.epub.SentenceId(e, p[6].toInt()) },
                )
            }
            OpeningDoubts.Key(p[1].toLong(), p[2].toLong(), range) to p[7]
        }.toMap()

        /**
         * The chapters (keyed as [OpeningDoubts] wants) whose opening was heard as other text: the verdict doesn't agree
         * with the text the chapter reads. Audio-only chapters are never doubted (nothing to highlight).
         */
        fun doubtsOf(chapters: List<BookChapter>, sections: List<BookSections.Section>, verdicts: Map<Long, OpeningCheck.Verdict>): Map<OpeningDoubts.Key, String> {
            val words = sections.map { it.section.words }
            val out = HashMap<OpeningDoubts.Key, String>()
            for (c in chapters) {
                val text = c.text ?: continue
                val v = verdicts[c.startMs] ?: continue
                val section = sections.indexOfFirst { it.range == text }.takeIf { it >= 0 }
                if (!v.agreesWith(section, words)) out[OpeningDoubts.Key.of(c)] = "the opening sounds like other text (${v.describe()})"
            }
            return out
        }
    }
}

/**
 * R3: chapters whose opening the listening check heard as other text, kept in memory for every screen (read from the
 * book's saved file the first time a book is asked about: [saved], set by the app). A doubted chapter is SYNC UNSURE: no
 * sentence highlight, the page follows at chapter level. Keyed by the chapter's audio and text, so a new pairing is judged
 * afresh.
 */
object OpeningDoubts {
    data class Key(val startMs: Long, val endMs: Long, val text: com.trnzdeus.reed.data.TextRange?) {
        companion object {
            fun of(c: BookChapter) = Key(c.startMs, c.endMs, c.text)
        }
    }

    private val byBook = java.util.concurrent.ConcurrentHashMap<String, Map<Key, String>>()

    /** Reads a book's saved doubts (a small file; null in tests = none saved). */
    @Volatile var saved: ((String) -> Map<Key, String>)? = null

    fun set(bookId: String, doubts: Map<Key, String>) {
        byBook[bookId] = doubts
    }

    /** Why [chapter] of [bookId] is doubted, or null if it isn't. */
    fun reason(bookId: String, chapter: BookChapter?): String? = chapter?.let {
        byBook.getOrPut(bookId) { saved?.invoke(bookId).orEmpty() }[Key.of(it)]
    }

    /** [status] made unsure when the listening doubts [chapter]. */
    fun apply(bookId: String, chapter: BookChapter?, status: SyncStatus): SyncStatus =
        if (status is SyncStatus.Synced) reason(bookId, chapter)?.let { SyncStatus.Unsure(it) } ?: status else status
}
