package com.trnzdeus.reed.audio

import android.media.MediaMetadataRetriever
import android.util.Log
import com.trnzdeus.reed.BuildConfig
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.ChapterStore
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.sync.chapters.AudioChapter
import com.trnzdeus.reed.sync.chapters.AudioFileInfo
import com.trnzdeus.reed.sync.chapters.ChapterFinder
import com.trnzdeus.reed.sync.chapters.FileSource
import com.trnzdeus.reed.sync.chapters.Mp4Chapters
import com.trnzdeus.reed.sync.chapters.SingleFileChapters
import com.trnzdeus.reed.audio.analysis.Mp3Indexes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Finds a book's audio chapters and which EPUB chapter each one reads, the first time the book is played,
 * and saves them. After that they come straight from the database.
 */
class ChapterLoader(
    private val repository: LibraryRepository,
    private val store: ChapterStore,
) {
    private val _version = kotlinx.coroutines.flow.MutableStateFlow(0L)

    /** Goes up when a book's chapter times change (a chapter break found, Step 39): screens and the player read them again. */
    val version: kotlinx.coroutines.flow.StateFlow<Long> = _version

    /** Tells everyone the chapter times changed. */
    fun changed() {
        _version.value++
    }

    /**
     * The book's chapters. For one audio file without markers (Step 39) they start as guesses (word shares) and are
     * found one by one as they're needed ([ChapterRefiner]); empty only if nothing can be worked out.
     */
    suspend fun chapters(bookId: String): List<BookChapter> = withContext(Dispatchers.IO) {
        // (an empty list saved before Step 39 for a one-file book is looked at again: it can be estimated now)
        saved(bookId)?.let { return@withContext it }
        // Step 43: only ONE look per book at a time. After a join the player, the page, the Library and the queue all ask
        // at once; each finding them on its own made the first chapter wait (24 s on the emulator instead of a few)
        lockFor(bookId).withLock { saved(bookId)?.let { return@withContext it }; findAndSave(bookId) }
    }

    private suspend fun saved(bookId: String): List<BookChapter>? =
        (store.chapters(bookId, FINDER_VERSION) ?: keptFromOlderFinder(bookId))?.takeIf { it.isNotEmpty() || !isOneFile(bookId) }

    /**
     * Finders 8 (Step 52d: stories nested under a title page) and 9 (RW4: titles drawn as pictures) changed only which
     * contents entries are sections and their names. A book saved by finder 7 or 8 whose sections are the same under the
     * old and the new rule keeps its chapters exactly as they are (found breaks, pairing; so nothing is synced again);
     * only books whose sections changed (Just So Stories, Rhythm of War's interludes) are looked at again.
     */
    private suspend fun keptFromOlderFinder(bookId: String): List<BookChapter>? {
        val (version, old) = listOf(8, 7).firstNotNullOfOrNull { v -> store.chapters(bookId, v)?.let { v to it } } ?: return null
        val epub = repository.bookForReading(bookId)?.epubFile
        val same = try {
            epub == null || !epub.exists() || EpubFile.open(epub).use { e ->
                val chapters = e.chapters().toList()
                val toc = e.tableOfContents()
                val before = BookSections.of(chapters, toc, nestedRuns = version >= 8, pictureHeadings = false)
                BookSections.of(chapters, toc).map { it.range to it.name } == before.map { it.range to it.name }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't compare the sections; the chapters are looked for again", e)
            false
        }
        if (!same) {
            Log.i(TAG, "Finder $FINDER_VERSION: this book's contents give other sections than finder $version; its chapters are looked for again")
            return null
        }
        store.save(bookId, FINDER_VERSION, old)
        Log.i(TAG, "Finder $FINDER_VERSION: sections unchanged since finder $version, the ${old.size} saved chapters are kept")
        return old
    }

    private val locks = HashMap<String, kotlinx.coroutines.sync.Mutex>()
    private fun lockFor(bookId: String) = synchronized(locks) { locks.getOrPut(bookId) { kotlinx.coroutines.sync.Mutex() } }

    private suspend fun findAndSave(bookId: String): List<BookChapter> = run {
        val started = android.os.SystemClock.elapsedRealtime()
        val found = try {
            find(bookId)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't find the chapters", e)
            return@run emptyList() // not saved: it'll try again next time
        }
        if (found != null) store.save(bookId, FINDER_VERSION, found)
        Log.i(TAG, "Chapters of $bookId found in ${android.os.SystemClock.elapsedRealtime() - started} ms")
        found.orEmpty()
    }

    /** null = couldn't look (a file is missing); an empty list = looked and found none. */
    private suspend fun find(bookId: String): List<BookChapter>? {
        val book = repository.bookForListening(bookId) ?: return null
        if (book.audioFiles.isEmpty() || !book.audioFiles.all(File::exists)) return null
        val files = book.audioFiles.map { file ->
            AudioFileInfo(
                name = file.name,
                durationMs = AudioFiles.durationOf(file) ?: return null,
                title = if (book.audioFiles.size > 1) AudioFiles.titleOf(file) else null,
                markers = FileSource(file).use(Mp4Chapters::read),
            )
        }
        val readable = repository.bookForReading(bookId)
        // An audiobook with no text (Step 42b): markers, one chapter per file, else the whole file as one; nothing decoded
        if (readable == null) {
            val found = ChapterFinder.find(files)
            val perFile = files.size > 1 && found?.size == files.size && files.none { it.markers.isNotEmpty() }
            val audio = AudioOnlyChapters.of(found, files.sumOf { it.durationMs }, book.title, if (perFile) book.audioNames else emptyList())
            Log.i(TAG, "Audiobook only: ${audio.size} chapters (${if (files.size > 1) "one per file" else if (audio.size > 1) "markers" else "the whole file"})")
            return BookSections.chapters(audio, emptyList())
        }
        // One file without markers (Step 39): every chapter's start guessed from the words, found later as needed
        val audio = ChapterFinder.find(files) ?: return if (book.audioFiles.size == 1) estimated(bookId, book.audioFiles.single(), files.single().durationMs) else emptyList()

        val epub = readable.epubFile.takeIf(File::exists)
        val toc = epub?.let(::textSections).orEmpty()
        val chapters = BookSections.chapters(audio, toc)
        if (BuildConfig.DEBUG) logMatches(audio, chapters, toc)
        return chapters
    }

    private suspend fun isOneFile(bookId: String): Boolean = repository.bookForListening(bookId)?.audioFiles?.size == 1

    /** R3: the book's text sections (as the matcher sees them), or null if it has no readable EPUB. */
    suspend fun sectionsOf(bookId: String): List<BookSections.Section>? = withContext(Dispatchers.IO) {
        repository.bookForReading(bookId)?.epubFile?.takeIf(File::exists)?.let(::textSections)
    }

    /**
     * R3: is this one audio file without chapter markers (Step 39)? Then its chapters come from the words' shares and the
     * pauses, in the text's own order: listening can doubt a chapter's start, but there's no pairing to change.
     */
    suspend fun isEstimated(bookId: String): Boolean = withContext(Dispatchers.IO) {
        val file = repository.bookForListening(bookId)?.audioFiles?.singleOrNull() ?: return@withContext false
        file.exists() && FileSource(file).use(Mp4Chapters::read).isEmpty()
    }

    /**
     * R3: pairs the book's audio chapters with its sections again, now with what the listening check heard at each
     * opening ([heard], by audio chapter). Saves and tells everyone only if the pairing changed (the chapters whose text
     * changed are then synced again: a saved sync counts only for the same audio and text). True if it changed.
     */
    suspend fun repair(bookId: String, sections: List<BookSections.Section>, heard: List<com.trnzdeus.reed.sync.chapters.OpeningCheck.Verdict?>): Boolean =
        lockFor(bookId).withLock {
            val saved = saved(bookId) ?: return@withLock false
            if (saved.isEmpty() || saved.any { !it.startFound }) return@withLock false
            val audio = saved.map { AudioChapter(it.audioTitle, it.startMs, it.endMs) }
            val paired = BookSections.chapters(audio, sections, heard)
            if (paired.map { it.text } == saved.map { it.text }) return@withLock false
            store.save(bookId, FINDER_VERSION, paired)
            val moved = paired.indices.count { paired[it].text != saved[it].text }
            Log.i(TAG, "Listening check: $moved of ${paired.size} audio chapters now read other text; chapters saved again")
            if (BuildConfig.DEBUG) logMatches(audio, paired, sections)
            changed()
            true
        }

    /**
     * The read-aloud sections of [bookId]'s EPUB (Step 39: a book with one audio file and no markers), with their word
     * counts, in order. Null if the EPUB can't be read.
     */
    suspend fun narratedSections(bookId: String): List<BookSections.Section>? = oneFilePlan(bookId)?.sections

    private val plans = java.util.concurrent.ConcurrentHashMap<String, OneFilePlan.Plan>()

    /**
     * Step 41i: the read-aloud sections and first guesses for a one-file book ([OneFilePlan]): front and back matter may
     * or may not be read, and the pattern of chapter lengths in the silence map decides. Worked out once per book (the
     * same answer every time, so the finder and the refiner agree).
     */
    suspend fun oneFilePlan(bookId: String): OneFilePlan.Plan? = plans[bookId] ?: withContext(Dispatchers.IO) {
        val epub = repository.bookForReading(bookId)?.epubFile?.takeIf(File::exists) ?: return@withContext null
        val file = repository.bookForListening(bookId)?.audioFiles?.singleOrNull()?.takeIf(File::exists)
        val total = file?.let { f -> AudioFiles.durationOf(f)?.let { lengthOf(f, it) } } ?: 0L
        val quiet = file?.let { Mp3Indexes.of(it)?.quietRunsMs() }.orEmpty()
        val plan = EpubFile.open(epub).use { e ->
            val chapters = e.chapters().toList()
            OneFilePlan.of(chapters, BookSections.of(chapters, e.tableOfContents()), e.metadata().title, quiet, total)
        }
        plan.fit?.let { f ->
            Log.i(TAG, "One file: chapter pattern fitted in ${f.tookMs} ms at ${"%.0f".format(f.msPerWord)} ms per word; " +
                "front/back matter ${plan.optional.joinToString { it.entry.title }.ifEmpty { "none" }}; " +
                "not read: ${plan.skipped.joinToString { it.entry.title }.ifEmpty { "none" }}; ${plan.priors.size} firm guesses")
        }
        plans[bookId] = plan
        plan
    }

    /** The length of a one-file book's audio: counted from its MP3 frames when it's an MP3 (exact for VBR). */
    fun lengthOf(file: File, reportedMs: Long): Long = Mp3Indexes.of(file)?.durationMs ?: reportedMs

    /** First guesses: the opening credits, one chapter per read-aloud section (its start not found yet), the closing credits. */
    private suspend fun estimated(bookId: String, file: File, reportedMs: Long): List<BookChapter> {
        val sections = narratedSections(bookId).orEmpty()
        if (sections.isEmpty()) return emptyList()
        val total = lengthOf(file, reportedMs)
        // Step 39b: each guess moved onto the silence map's best candidate near it (nothing decoded; still to be confirmed),
        // so a chapter opened or played straight away already starts at a likely-right place
        val quiet = Mp3Indexes.of(file)?.quietRunsMs().orEmpty()
        val priors = oneFilePlan(bookId)?.priors.orEmpty()
        val search = SingleFileChapters.Search(sections.map { it.section.words }, total, quiet = quiet, priors = priors)
        var snapped = 0
        if (quiet.isNotEmpty()) for (b in 0..sections.size) if (search.likelyStart(b) != null) snapped++
        val guesses = search.all()
        Log.i(TAG, "One audio file without markers: ${sections.size} read-aloud sections, chapter starts guessed from their words, " +
            "$snapped of ${sections.size + 1} moved onto a likely pause (${quiet.size} quiet stretches in the file); confirmed as they're needed")
        return ChapterRefiner.chaptersFrom(sections, guesses, found = setOf(), totalMs = total)
    }

    private fun textSections(epubFile: File): List<BookSections.Section> = EpubFile.open(epubFile).use { epub ->
        val chapters = epub.chapters().toList()
        val toc = epub.tableOfContents()
        if (BuildConfig.DEBUG) {
            val listedPages = toc.map { it.chapterIndex }.toSet()
            chapters.filter { it.index !in listedPages }.forEach {
                Log.d(TAG, "  page ${it.index} not in the contents: name=${it.label}, ${BookSections.wordCount(it)} words")
            }
        }
        BookSections.of(chapters, toc)
    }

    private fun logMatches(audio: List<AudioChapter>, chapters: List<BookChapter>, toc: List<BookSections.Section>) {
        Log.d(TAG, "Found ${audio.size} audio chapters, ${toc.size} table-of-contents entries")
        chapters.forEach { c ->
            Log.d(TAG, "  ${formatTime(c.startMs)}  ${c.audioTitle}  →  ${c.epubTitle ?: "(audio only)"}")
        }
        val read = chapters.mapNotNull { it.text }.toSet()
        chapters.forEach { c -> c.text?.let { Log.d(TAG, "  ${c.epubTitle}: text $it") } }
        toc.filter { it.range !in read }.forEach {
            Log.d(TAG, "  not narrated: ${it.entry.title} (text ${it.range}, ${it.section.words} words)")
        }
        val end = ChapterSync.audioEndsAt(chapters)
        Log.d(TAG, if (end == null) "  the audio covers the whole book" else "  the audio stops covering the book at sentence $end")
    }

    companion object {
        /** Raise this when the finder or matcher improves: books are then looked at again. */
        // 4: text after the audio (omnibus), where each chapter's text ends
        // 5: chapters are table-of-contents sections, which can start and end inside a file (Step 41e)
        // 6: chapter names from the chapter's own heading, without picture captions (Step 41h; matching unchanged)
        // 7: one file: front/back matter may be unread; the pattern of chapter lengths finds where the reading is (Step 41i)
        // 8: chapters nested under a title page are sections (Step 52d; books whose sections didn't change keep theirs)
        // 9: a title drawn as a picture counts by its alt text (RW4: Rhythm of War's interludes; books whose sections didn't
        //    change keep theirs); one-word audio-only names ("Music") only as a whole name
        const val FINDER_VERSION = 9
        private const val TAG = "ChapterLoader"
    }
}

/** Reading facts about audio files with Android's MediaMetadataRetriever. */
object AudioFiles {
    fun durationOf(file: File): Long? = extract(file, MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()

    /** The file's title tag. Some taggers escape quotes (LibriVox: "09 - Dr. Lanyon\'s Narrative"); shown without the backslash. */
    fun titleOf(file: File): String? = extract(file, MediaMetadataRetriever.METADATA_KEY_TITLE)
        ?.replace("\\'", "'")?.replace("\\\"", "\"")?.takeIf { it.isNotBlank() }

    private fun extract(file: File, key: Int): String? = try {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(file.path)
            retriever.extractMetadata(key)
        }
    } catch (e: Exception) {
        Log.w("AudioFiles", "Couldn't read ${file.name}", e)
        null
    }
}
