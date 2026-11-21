package com.trnzdeus.reed.sync.words

import com.trnzdeus.reed.sync.align.CmuDict
import com.trnzdeus.reed.sync.align.RealChapters
import com.trnzdeus.reed.sync.align.SpokenLength
import com.trnzdeus.reed.sync.landmarks.LandmarkMatcher
import com.trnzdeus.reed.sync.landmarks.Landmarks
import com.trnzdeus.reed.sync.landmarks.SpokenWords
import com.trnzdeus.reed.sync.timing.SweepTiming
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Step 46 (docs/results-words.md): the sweep's word-start error on the five books, before (the estimate) → after (word
 * times from the app's own Kotlin path: 15 s pieces → features → onnxruntime → forced alignment → snap), on the app's
 * sentence starts (the pause-rhythm sync with Step 45's landmarks). The books' audio at 16 kHz comes from
 * tools/words/decode_chapters.py. Only on request (it hears every book: ~25 h of sound):
 *
 *   REED_WORDS=1 ./gradlew :sync-engine:test --tests '*RealBookWordsTest*'
 *   REED_WORDS_TUNE=1 …   the settings grid on Dawnshard's tuning set only
 */
class RealBookWordsTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val testdata = File(root, "testdata")

    /** folder, the truth + words files (the first pair is the one judged) */
    private val books = listOf(
        "dawnshard-aligner" to listOf("truth-heldout.tsv" to "words-heldout.tsv", "truth.tsv" to "words.tsv"),
        "jekyll-aligner" to listOf("truth.tsv" to "words.tsv"),
        "cotw-aligner" to listOf("truth.tsv" to "words.tsv"),
        "carol-aligner" to listOf("truth.tsv" to "words.tsv"),
        "pp-aligner-41h" to listOf("truth.tsv" to "words.tsv"),
    )

    /**
     * Word-timing floors (Step 46's keep rule: the measured numbers with a 10 ms / 3-point margin, docs/results-words.md):
     * the sweep word-start median may not rise above, nor the share within 100 ms fall below.
     */
    private val floors = mapOf(
        "dawnshard-aligner/words-heldout.tsv" to (50L to 86.1),
        "dawnshard-aligner/words.tsv" to (50L to 87.4),
        "jekyll-aligner/words.tsv" to (60L to 85.6),
        "cotw-aligner/words.tsv" to (40L to 86.4),
        "carol-aligner/words.tsv" to (60L to 90.4),
        "pp-aligner-41h/words.tsv" to (60L to 87.3),
    )

    class Figures(val median: Long, val within100: Double, val n: Int) {
        override fun toString() = "median %d ms, %.1f%% within 100 ms (n %d)".format(median, within100, n)
    }

    private fun figures(errors: List<Long>) =
        Figures(RealChapters.median(errors), if (errors.isEmpty()) 0.0 else 100.0 * errors.count { it <= 100 } / errors.size, errors.size)

    private fun heard(folder: String): Map<Int, List<Landmarks.Clip>> {
        val f = File(testdata, "$folder/landmark-words.tsv")
        if (!f.exists()) return emptyMap()
        val rows = f.readLines().drop(1).map { it.split("\t") }
        return rows.groupBy { it[0].toInt() }.mapValues { (_, r) ->
            r.groupBy { it[1].toLong() to it[2].toLong() }.map { (span, words) ->
                Landmarks.Clip(span.first, span.second, words.filter { it.size > 4 && it[3].isNotEmpty() }
                    .flatMap { w -> SpokenWords.heard(w[3]).map { LandmarkMatcher.Heard(it, w[4].toLong()) } })
            }
        }
    }

    /** What one book's word pass found, and how long it took. */
    class Pass(val words: Map<Int, List<WordTime>>, val audioMs: Long, val workMs: Long, val pieces: Int, val unspellable: Int, val windowWords: Int)

    /** The app's word pass over every chapter of [book] (sentence starts [starts], chapter ms). */
    private fun wordPass(folder: String, book: RealChapters, starts: Map<Int, List<Long>>, scorer: CtcScorer, tokens: Tokens,
                         plan: WordPlan.Settings, align: WordAligner.Settings, onlyChapters: Set<Int>? = null): Pass {
        val out = HashMap<Int, List<WordTime>>()
        var audioMs = 0L
        var pieces = 0
        var unspellable = 0
        val began = System.nanoTime()
        for (c in book.chapters) {
            if (onlyChapters != null && c.index !in onlyChapters) continue
            val f = File(testdata, "$folder/audio16k/c${c.index}.s16")
            if (!f.exists()) continue
            val texts = c.sentences.map { it.text }
            val chStarts = starts.getValue(c.index).map { it - c.startMs }
            val chapterMs = c.endMs - c.startMs
            val found = ArrayList<WordTime>()
            RandomAccessFile(f, "r").use { raf ->
                val total = raf.length() / 2
                for (p in WordPlan.pieces(chapterMs, chStarts, plan)) {
                    val a = (p.startMs * 16).coerceAtMost(total)
                    val b = (p.endMs * 16).coerceAtMost(total)
                    if (b <= a) continue
                    val bytes = ByteArray(((b - a) * 2).toInt())
                    raf.seek(a * 2)
                    raf.readFully(bytes)
                    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    val x = FloatArray((b - a).toInt()) { bb.getShort(it * 2) / 32768f }
                    val r = WordAligner.align(p, texts, x, scorer.score(Fbank.normalise(Fbank.of(x))), tokens, align)
                    found += r.words
                    unspellable += r.unspellable
                    pieces++
                }
            }
            out[c.index] = WordAligner.merge(found)
            audioMs += chapterMs
        }
        return Pass(out, audioMs, (System.nanoTime() - began) / 1_000_000, pieces, unspellable, 0)
    }

    /** Word times per sentence, ms after each sentence's start (as the sweep takes them). */
    private fun perSentence(book: RealChapters, starts: Map<Int, List<Long>>, pass: Pass): Map<Int, Map<Int, List<SweepTiming.Word>>> =
        book.chapters.associate { c ->
            val st = starts.getValue(c.index)
            c.index to pass.words[c.index].orEmpty().groupBy { it.sentenceIndex }.mapValues { (k, ws) ->
                ws.map { SweepTiming.Word(it.char, c.startMs + it.startMs - st[k], it.endMs?.let { e -> c.startMs + e - st[k] }) }
            }
        }

    /** How many sentences' first word starts more than 0.3 s from the sentence's start (logged only, for Step 47). */
    private fun firstWordGaps(book: RealChapters, starts: Map<Int, List<Long>>, pass: Pass): Pair<Int, Int> {
        var far = 0
        var n = 0
        for (c in book.chapters) {
            val st = starts.getValue(c.index)
            for ((k, ws) in pass.words[c.index].orEmpty().groupBy { it.sentenceIndex }) {
                val firstChar = SpokenWords.of(c.sentences[k].text).firstOrNull()?.char ?: continue
                val w = ws.firstOrNull { it.char == firstChar } ?: continue
                n++
                if (abs(c.startMs + w.startMs - st[k]) > 300) far++
            }
        }
        return far to n
    }

    private fun totalWords(book: RealChapters, only: Set<Int>? = null) =
        book.chapters.filter { only == null || it.index in only }.sumOf { c -> c.sentences.sumOf { s -> SpokenWords.of(s.text).distinctBy { it.char }.size } }

    private fun setup(): Triple<OrtScorer, Tokens, SpokenLength>? {
        val model = OrtScorer.modelDir(root)
        val cmu = CmuDict.pronunciations ?: return null
        if (!File(model, "model.int8.onnx").exists()) return null
        return Triple(OrtScorer(File(model, "model.int8.onnx")), Tokens.parse(File(model, "tokens.txt").readText()), SpokenLength(cmu))
    }

    @Test
    fun beforeAndAfter() {
        assumeTrue(System.getenv("REED_WORDS") == "1", "only on request")
        val (scorer, tokens, length) = setup() ?: return println("no model or CMUdict")
        val summary = StringBuilder("== Step 46 word timings: sweep word-start error before → after (every word but a sentence's first)\n")
        val failures = ArrayList<String>()
        scorer.use {
            for ((folder, sets) in books) {
                for ((truth, wordsFile) in sets) {
                    val dir = File(testdata, folder)
                    if (!File(dir, wordsFile).exists() || !File(dir, "audio16k").isDirectory) { summary.append("$folder/$wordsFile: missing\n"); continue }
                    val book = RealChapters.load(dir, truth, wordsFile, length, clauses = true)
                    val full = book.alignWithLandmarks(heard(folder))
                    val starts = book.starts(full)
                    val before = figures(book.wordErrors(starts, length, full).following)
                    val pass = wordPass(folder, book, starts, scorer, tokens, WordPlan.Settings(), WordAligner.Settings())
                    val after = figures(book.wordErrors(starts, length, full, perSentence(book, starts, pass)).following)
                    val timed = pass.words.values.sumOf { it.size }
                    val (far, n) = firstWordGaps(book, starts, pass)
                    // (the figures go in as text: their "%" must not be read as a format)
                    val line = "$folder/$wordsFile: before $before → after $after; " + "words timed %d of %d (%.1f%%), %d not spellable; first word > 0.3 s from its sentence start: %d of %d (%.1f%%); %d pieces, %.0f× real time".format(
                        timed, totalWords(book), 100.0 * timed / totalWords(book), pass.unspellable, far, n, if (n == 0) 0.0 else 100.0 * far / n, pass.pieces,
                        pass.audioMs.toDouble() / pass.workMs.coerceAtLeast(1))
                    println(line)
                    summary.append(line).append('\n')
                    floors["$folder/$wordsFile"]?.let { (maxMedian, minWithin) ->
                        failures += listOfNotNull(
                            "$folder/$wordsFile: median ${after.median} ms above its floor $maxMedian ms".takeIf { after.median > maxMedian },
                            "$folder/$wordsFile: %.1f%% within 100 ms below its floor %.1f%%".format(after.within100, minWithin).takeIf { after.within100 < minWithin },
                        )
                    }
                }
            }
        }
        File(testdata, "words-summary.txt").writeText(summary.toString())
        kotlin.test.assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    /** Settings chosen on Dawnshard's tuning set ONLY (docs/results-words.md). */
    @Test
    fun tuneOnDawnshardsTuningSet() {
        assumeTrue(System.getenv("REED_WORDS_TUNE") == "1", "only on request")
        val (scorer, tokens, length) = setup() ?: return println("no model or CMUdict")
        val dir = File(testdata, "dawnshard-aligner")
        val book = RealChapters.load(dir, "truth.tsv", "words.tsv", length, clauses = true)
        val full = book.alignWithLandmarks(heard("dawnshard-aligner"))
        val starts = book.starts(full)
        val out = StringBuilder("== Step 46 settings on Dawnshard's tuning set\n")
        out.append("before: ${figures(book.wordErrors(starts, length, full).following)}\n")
        scorer.use {
            for (snap in listOf(true, false)) for (margin in listOf(1, 2)) for (overlap in listOf(2_000L)) {
                val pass = wordPass("dawnshard-aligner", book, starts, scorer, tokens, WordPlan.Settings(overlapMs = overlap, marginSentences = margin), WordAligner.Settings(snapAfterPause = snap))
                val line = "snap $snap margin $margin overlap $overlap: ${figures(book.wordErrors(starts, length, full, perSentence(book, starts, pass)).following)}"
                println(line)
                out.append(line).append('\n')
            }
        }
        File(testdata, "words-tune.txt").writeText(out.toString())
    }
}
