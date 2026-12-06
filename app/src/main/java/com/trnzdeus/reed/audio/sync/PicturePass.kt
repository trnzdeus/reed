package com.trnzdeus.reed.audio.sync

import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.audio.AudioFiles
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.audio.analysis.ClipDecoder
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.SyncStore
import com.trnzdeus.reed.data.db.PictureChapterEntity
import com.trnzdeus.reed.data.db.PictureDao
import com.trnzdeus.reed.data.db.PictureLineEntity
import com.trnzdeus.reed.data.db.PictureLineTimingEntity
import com.trnzdeus.reed.data.db.PictureStartEntity
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.epub.sentencesOrEmpty
import com.trnzdeus.reed.sync.ocr.OcrLine
import com.trnzdeus.reed.sync.pictures.PictureLineRule
import com.trnzdeus.reed.sync.pictures.SpokenWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Step 52 (docs/plan-step-52-ocr.md): the words in a chapter's pictures. After the chapter's word pass, as one more quiet
 * background stage (the chapter is already usable, so nothing waits for it):
 *  1. every picture in the chapter's text gets the cheap check (the detector alone); pictures with text boxes are read
 *     (the OCR model, loaded for this batch only and closed after);
 *  2. lines worth trying (≥ 3 letters, not repeating the text right next to the picture) are decided by the "path and
 *     ears" rule (sync-engine `PictureLineRule`, v3.1 frozen by the Step 52 exam) on an audio window around the
 *     picture, with the speech model (loaded after the OCR model is closed, never both at once);
 *  3. Step 52c (docs/plan-step-52c.md): the first sentence after a picture with a read line gets its first word's time
 *     from the same path as its new start, when sync-engine `PictureStartRule` is sure (ears, order, > 300 ms, not
 *     corrected by the listener);
 *  4. one transaction saves the lines found, the times of the lines the narrator reads, the moved starts (the sync map's
 *     start, the aligner's kept as `aligned_ms`, a `picture_starts` row) and the chapter's marker; the word pieces around
 *     a move are forgotten so the word pass redoes just those with the new start.
 * Never touches sentence IDs or landmarks; the sync map only for moves (Dawnshard's pictures hold no text: nothing of it
 * changes).
 */
class PicturePass(
    private val repository: LibraryRepository,
    private val chapterLoader: ChapterLoader,
    private val store: SyncStore,
    private val pictures: PictureDao,
    private val ocr: com.trnzdeus.reed.speech.Ocr,
    private val speech: com.trnzdeus.reed.speech.Speech?,
    /** Step 52c: the listener's "Narrator is here" corrections (a corrected sentence and its neighbours never move). */
    private val landmarks: com.trnzdeus.reed.data.LandmarkStore? = null,
) {
    /** Whether chapters [bookId] has already done with the current versions. */
    suspend fun done(bookId: String): Set<Int> =
        pictures.chapters(bookId).filter { it.ocrVersion == OCR_VERSION && it.ruleVersion == PictureLineRule.VERSION }.map { it.audioChapter }.toSet()

    private class Found(val file: Int, val index: Int, val path: String, val before: Int?, val after: Int?)

    suspend fun run(bookId: String, audioChapter: Int, dispatcher: CoroutineDispatcher = Dispatchers.Default): SyncStatus {
        val began = SystemClock.elapsedRealtime()
        return try {
            val chapter = chapterLoader.chapters(bookId).getOrNull(audioChapter) ?: return SyncStatus.NoText
            val range = chapter.text ?: return mark(bookId, audioChapter, 0, 0, 0, 0, 0)
            val synced = store.syncedChapter(bookId, audioChapter)
            if (!ChapterText.isUpToDate(synced, chapter)) return SyncStatus.Synced // its normal sync comes first
            val epubFile = repository.bookForReading(bookId)?.epubFile?.takeIf(File::exists) ?: return SyncStatus.Failed("Couldn't read the book")
            withContext(dispatcher) {
                // the chapter's pictures: each with the sentence before it and the first sentence after it (sentence IDs)
                val found = ArrayList<Found>()
                val sentences = ArrayList<com.trnzdeus.reed.audio.sync.BookSentence>()
                val bytes = HashMap<Found, ByteArray>()
                EpubFile.open(epubFile).use { epub ->
                    val files = epub.chapters().toList()
                    sentences += ChapterText.sentences(files, range)
                    for (c in files) {
                        if (c.index !in range.pages) continue
                        var before: Int? = null
                        var pictureIndex = 0
                        val waiting = ArrayList<Pair<Int, String>>()
                        fun flush(after: Int?) {
                            for ((i, p) in waiting) {
                                val inRange = (after?.let { com.trnzdeus.reed.epub.SentenceId(c.index, it) in range } ?: false) ||
                                    (before?.let { com.trnzdeus.reed.epub.SentenceId(c.index, it) in range } ?: false)
                                if (inRange) found += Found(c.index, i, p, before, after)
                            }
                            waiting.clear()
                        }
                        for (b in c.blocks) {
                            if (b is Block.Image) waiting += pictureIndex++ to b.path
                            val first = b.sentencesOrEmpty.firstOrNull()?.id
                            if (first != null) {
                                flush(first.sentence)
                                before = b.sentencesOrEmpty.last().id.sentence
                            }
                        }
                        flush(null)
                    }
                    for (f in found) {
                        val out = ByteArrayOutputStream()
                        try { epub.copyEntry(f.path, out); bytes[f] = out.toByteArray() } catch (e: Exception) { Log.w(TAG, "Pictures: couldn't read ${f.path}: $e") }
                    }
                }
                // 1. read them (the OCR model for this batch only)
                val lines = HashMap<Found, List<OcrLine>>()
                var ocrMs = 0L
                var slowest = 0L
                var loadMs = 0L
                if (bytes.isNotEmpty()) {
                    for (batch in found.filter { it in bytes }.chunked(BATCH)) {
                        ocr.open().use { session ->
                            loadMs += session.loadMs
                            for (f in batch) {
                                val t0 = SystemClock.elapsedRealtime()
                                val pic = decode(bytes.getValue(f)) ?: continue
                                lines[f] = session.read(pic.first, pic.second, pic.third) // the detector first; nothing found = no recogniser run
                                val ms = SystemClock.elapsedRealtime() - t0
                                ocrMs += ms
                                slowest = maxOf(slowest, ms)
                                Log.i(TAG, "OcrTimings picture ${f.path} (${pic.second}×${pic.third}): $ms ms, ${lines[f]!!.size} lines")
                            }
                        }
                    }
                }
                // which lines are worth trying: ≥ 3 letters, and not the same words as the text within ±3 sentences
                val order = sentences.withIndex().associate { (i, s) -> (s.id.chapter to s.id.sentence) to i }
                fun place(f: Found): Int? = f.after?.let { order[f.file to it] } // the first sentence after the picture
                val rows = ArrayList<PictureLineEntity>()
                val tryThem = LinkedHashMap<Found, List<Int>>()
                for ((f, ls) in lines) {
                    val at = place(f) ?: f.before?.let { order[f.file to it]?.plus(1) }
                    val nearby = if (at == null) emptyList() else sentences.subList((at - 3).coerceAtLeast(0), (at + 3).coerceAtMost(sentences.size)).map { it.text }
                    val tried = ArrayList<Int>()
                    ls.forEachIndexed { li, l ->
                        val worth = at != null && PictureLineRule.worthTrying(l.text, nearby)
                        if (worth) tried += li
                        rows += PictureLineEntity(bookId, f.file, f.index, li, f.path, l.text, l.box.x0, l.box.y0, l.box.x1, l.box.y1, l.conf,
                            f.before, worth, OCR_VERSION)
                    }
                    if (tried.isNotEmpty()) tryThem[f] = tried
                }
                // 2. decide them (the speech model, after the OCR model is closed)
                val timings = ArrayList<PictureLineTimingEntity>()
                val moves = LinkedHashMap<com.trnzdeus.reed.epub.SentenceId, PictureStartEntity>()
                val redo = ArrayList<LongRange>()
                val model = speech
                if (tryThem.isNotEmpty() && model != null) {
                    val book = repository.bookForListening(bookId) ?: error("Book not found")
                    val durations = withContext(Dispatchers.IO) { book.audioFiles.map { AudioFiles.durationOf(it) ?: error("Unknown length: ${it.name}") } }
                    val startRows = store.startRows(bookId, range)
                    val starts = startRows.associate { (it.id.chapter to it.id.sentence) to it.startMs }
                    val aligned = startRows.associate { it.id to (it.alignedMs ?: it.startMs) }
                    // Step 52c: sentences that keep their start (as Step 47's correctStarts): the listener's corrections and
                    // the sentences on either side, and kept automatic landmarks
                    val fixed = HashSet<com.trnzdeus.reed.epub.SentenceId>()
                    for (l in landmarks?.forRange(bookId, range).orEmpty()) order[l.sentence.chapter to l.sentence.sentence]?.let { k ->
                        for (j in (k - 1)..(k + 1)) sentences.getOrNull(j)?.let { fixed += it.id }
                    }
                    for (l in store.autoLandmarks(bookId, audioChapter)) if (l.kept) l.sentence?.let { fixed += it }
                    ClipDecoder().use { decoder ->
                        model.open().use { session ->
                            loadMs += session.loadMs
                            for ((f, tried) in tryThem) {
                                val after = place(f)
                                val beforeIdx = f.before?.let { order[f.file to it] }
                                // the window: from the sentence before the picture (− 0.5 s) to the second sentence after it
                                // (+ 0.3 s), as Experiment 3 measured; a picture that opens the chapter starts at its start
                                val firstText = beforeIdx ?: after ?: continue
                                val secondAfter = (after ?: (beforeIdx!! + 1)) + 1
                                val fromMs = if (beforeIdx != null) (starts[sentences[beforeIdx].let { it.id.chapter to it.id.sentence }] ?: continue) - 500 else chapter.startMs
                                val synced = (sentences.getOrNull(secondAfter)?.let { starts[it.id.chapter to it.id.sentence] }?.plus(300)) ?: chapter.endMs
                                val lineTexts = tried.map { lines.getValue(f)[it].text }
                                // the sentence starts right after a read picture are the ones the pause aligner gets wrong (it
                                // doesn't know the picture's words are spoken there: Experiment 3 saw up to 23 s), so the
                                // window also reaches as far as saying the window's text AND the picture's lines would take
                                // (generous: text and lines are optional in the path, and the ears still have to agree)
                                val spoken = (firstText until secondAfter.coerceAtMost(sentences.size)).sumOf { SpokenWords.of(sentences[it].text).size } +
                                    lineTexts.sumOf { SpokenWords.of(it).size }
                                val toMs = maxOf(synced, fromMs + 2_000 + spoken * MS_PER_WORD)
                                val a = fromMs.coerceIn(chapter.startMs, chapter.endMs)
                                val b = toMs.coerceIn(a, minOf(chapter.endMs, a + MAX_WINDOW_MS))
                                if (b - a < 1000) continue
                                val x = decoder.decode(book.audioFiles, durations, a, b)
                                val items = ArrayList<PictureLineRule.Item>()
                                var afterItem: Int? = null // the item of the first sentence after the picture
                                if (beforeIdx == null) items += PictureLineRule.Item.Picture(0, lineTexts)
                                for (i in firstText until secondAfter.coerceAtMost(sentences.size)) {
                                    if (i == after) afterItem = items.size
                                    items += PictureLineRule.Item.Text(SpokenWords.of(sentences[i].text))
                                    if (i == beforeIdx) items += PictureLineRule.Item.Picture(0, lineTexts)
                                }
                                val scores = scoresInParts(session, x)
                                val decision = PictureLineRule.decide(scores, session.tokens, items, textOptional = true)
                                Log.i(TAG, "Pictures: ${f.path} window ${a / 1000.0}–${b / 1000.0} s, ${items.size} items, picture after text ${beforeIdx?.let { it - firstText }}")
                                decision.pictures[0].orEmpty().forEachIndexed { k, d ->
                                    if (!d.read) Log.i(TAG, "Pictures: not read '${d.text}' (used ${d.used}, heard '${d.heard}', sim ${d.sim})")
                                    if (!d.read || d.wordFrames.isEmpty()) return@forEachIndexed
                                    val words = d.wordFrames.toSortedMap().values.map { a + it.toLong() * com.trnzdeus.reed.sync.words.Scores.FRAME_MS }
                                    timings += PictureLineTimingEntity(bookId, f.file, f.index, tried[k], audioChapter, words.first(), null,
                                        PictureLineRule.VERSION, words.joinToString(","))
                                    Log.i(TAG, "Pictures: read line '${d.text}' placed at ${words.first() / 1000.0} s (heard '${d.heard}', sim %.2f)".format(d.sim ?: 0.0))
                                }
                                // Step 52c: the first sentence after a picture with a read line starts after the line's words
                                val lastLineFrame = decision.pictures[0].orEmpty().filter { it.read }.flatMap { it.wordFrames.values }.maxOrNull()
                                val next = after?.let { sentences[it] }
                                if (lastLineFrame != null && after != null && next != null && afterItem != null && MOVE_STARTS) {
                                    val old = starts[next.id.chapter to next.id.sentence] ?: continue
                                    val nextStart = sentences.getOrNull(after + 1)?.let { starts[it.id.chapter to it.id.sentence] } ?: chapter.endMs
                                    val r = com.trnzdeus.reed.sync.pictures.PictureStartRule.check(scores, session.tokens, SpokenWords.of(next.text),
                                        decision.text[afterItem].orEmpty(), lastLineFrame, a, old, nextStart, next.id in fixed)
                                    Log.i(TAG, "PictureStarts: sentence ${next.id.chapter}:${next.id.sentence} at ${old / 1000.0} s: ${r.why}" +
                                        (r.toMs?.let { " → ${it / 1000.0} s" } ?: "") + (r.sim?.let { " (heard '${r.heard}', sim %.2f)".format(it) } ?: ""))
                                    val to = r.toMs
                                    if (to != null && to > (moves[next.id]?.toMs ?: Long.MIN_VALUE)) {
                                        moves[next.id] = PictureStartEntity(bookId, next.id.chapter, next.id.sentence, audioChapter,
                                            aligned[next.id] ?: old, to, com.trnzdeus.reed.sync.pictures.PictureStartRule.VERSION)
                                        redo += a..b
                                    }
                                }
                            }
                        }
                    }
                }
                val placed = timings.size
                pictures.saveChapter(found.map { it.file to it.index }, rows, timings,
                    PictureChapterEntity(bookId, audioChapter, OCR_VERSION, PictureLineRule.VERSION, found.size, rows.size, placed, ocrMs, slowest, System.currentTimeMillis()),
                    moves.values.toList(), redo)
                if (moves.isEmpty() && placed > 0) store.announceChange() // W8: an open book picks up its picture moments
                if (moves.isNotEmpty()) {
                    store.announceChange()
                    Log.i(TAG, "PictureStarts for audio chapter $audioChapter: ${moves.size} moved (" +
                        moves.values.joinToString { "${it.chapter}:${it.sentence} +${it.toMs - it.fromMs} ms" } + "); word pieces in ${redo.size} windows redone next")
                }
                Log.i(TAG, "Pictures for audio chapter $audioChapter: ${found.size} pictures, ${lines.count { it.value.isNotEmpty() }} with text, " +
                    "${rows.size} lines found, ${tryThem.values.sumOf { it.size }} tried, $placed placed | OCR $ocrMs ms (slowest $slowest ms) | " +
                    "model loads $loadMs ms | total ${SystemClock.elapsedRealtime() - began} ms | peak memory %d MB".format(com.trnzdeus.reed.speech.ModelSpeech.peakMemoryMb()))
            }
            SyncStatus.Synced
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Pictures for audio chapter $audioChapter failed", e)
            SyncStatus.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private suspend fun mark(bookId: String, audioChapter: Int, pictures: Int, found: Int, placed: Int, ms: Long, slowest: Long): SyncStatus {
        this.pictures.insertChapter(PictureChapterEntity(bookId, audioChapter, OCR_VERSION, PictureLineRule.VERSION, pictures, found, placed, ms, slowest, System.currentTimeMillis()))
        return SyncStatus.Synced
    }

    /**
     * The speech model's scores for a window of any length, [PART_S] s at a time with [CONTEXT_S] s of sound on each side
     * for context, keeping only each part's own frames (as Experiment 3's optalign did with 30 s parts). The model's memory
     * grows much faster than the length it is given: a 90 s window in one go took Reed to 851 MB on the emulator; 15 s parts
     * keep it to the word pass's peaks (Step 46).
     */
    private fun scoresInParts(session: com.trnzdeus.reed.speech.SpeechSession, x: FloatArray): com.trnzdeus.reed.sync.words.Scores {
        val part = PART_S * 16_000
        val ctx = CONTEXT_S * 16_000
        val fpp = com.trnzdeus.reed.sync.words.Scores.FRAME_MS * 16
        if (x.size <= part + 2 * ctx) return session.scores(x)
        val rows = ArrayList<FloatArray>()
        var vocab = 0
        var frames = 0
        var a = 0
        while (a < x.size) {
            val lo = maxOf(0, a - ctx)
            val hi = minOf(x.size, a + part + ctx)
            val s = session.scores(x.copyOfRange(lo, hi))
            vocab = s.vocab
            val first = (a - lo) / fpp
            val n = minOf((minOf(part, x.size - a) + fpp - 1) / fpp, s.frames - first)
            rows += s.lp.copyOfRange(first * s.vocab, (first + n) * s.vocab)
            frames += n
            a += part
        }
        val lp = FloatArray(frames * vocab)
        var at = 0
        for (r in rows) { r.copyInto(lp, at); at += r.size }
        return com.trnzdeus.reed.sync.words.Scores(frames, vocab, lp)
    }

    /** ARGB pixels, width, height; a picture over 4,000 px on its long side is decoded at most 1,280 px (plan §8). */
    private fun decode(data: ByteArray): Triple<IntArray, Int, Int>? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val long = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        if (long > BIG_PX) while (long / (sample * 2) >= SCALED_PX) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }) ?: return null
        val scaled = if (maxOf(bmp.width, bmp.height) > BIG_PX) {
            val r = SCALED_PX.toFloat() / maxOf(bmp.width, bmp.height)
            android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * r).toInt().coerceAtLeast(1), (bmp.height * r).toInt().coerceAtLeast(1), true).also { if (it !== bmp) bmp.recycle() }
        } else bmp
        val px = IntArray(scaled.width * scaled.height)
        scaled.getPixels(px, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        return Triple(px, scaled.width, scaled.height).also { scaled.recycle() }
    }

    companion object {
        private const val TAG = "PicturePass"

        /** Step 52c: move the start of the sentence after a read picture (false = only time the lines, as in Step 52). */
        const val MOVE_STARTS = true

        /** The OCR engine + reading order version (PaddleOCR PP-OCRv5 mobile, Experiment 3's XY-cut). */
        const val OCR_VERSION = 1

        /** Pictures per OCR batch (the model loaded once per batch, then closed). */
        const val BATCH = 20
        const val BIG_PX = 4000
        const val SCALED_PX = 1280

        /** The longest audio window decided at once (memory: the path search grows with it). */
        const val MAX_WINDOW_MS = 90_000L

        /** A slow narrator's time per word (~130 words a minute), for how far a window must reach. */
        const val MS_PER_WORD = 460L

        /** The speech model is given at most this much sound at once (plus the context on both sides). */
        const val PART_S = 15
        const val CONTEXT_S = 2
    }
}
