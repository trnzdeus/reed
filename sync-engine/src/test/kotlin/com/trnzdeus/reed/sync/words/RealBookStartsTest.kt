package com.trnzdeus.reed.sync.words

import com.trnzdeus.reed.sync.align.CmuDict
import com.trnzdeus.reed.sync.align.Pauses
import com.trnzdeus.reed.sync.align.RealChapters
import com.trnzdeus.reed.sync.align.SpokenLength
import com.trnzdeus.reed.sync.landmarks.LandmarkMatcher
import com.trnzdeus.reed.sync.landmarks.Landmarks
import com.trnzdeus.reed.sync.landmarks.SpokenWords
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Step 47 (docs/results-starts.md): sentence starts from word timings, on the five books, on the Mac.
 * The word pass is run once per book with the app's Kotlin path and cached in `testdata/<book>/word-pass-v<N>.tsv`
 * (audio chapter, sentence index, char, start ms, end ms, all chapter-relative), so studying the rule never re-runs
 * the model.
 */
class RealBookStartsTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val testdata = File(root, "testdata")

    /** folder → the key sets (the first is the one judged) */
    private val books = listOf(
        "dawnshard-aligner" to listOf("truth-heldout.tsv", "truth.tsv"),
        "jekyll-aligner" to listOf("truth.tsv"),
        "cotw-aligner" to listOf("truth.tsv"),
        "carol-aligner" to listOf("truth.tsv"),
        "pp-aligner-41h" to listOf("truth.tsv"),
    )

    private fun heard(folder: String): Map<Int, List<Landmarks.Clip>> {
        val f = File(testdata, "$folder/landmark-words.tsv")
        if (!f.exists()) return emptyMap()
        return f.readLines().drop(1).map { it.split("\t") }.groupBy { it[0].toInt() }.mapValues { (_, r) ->
            r.groupBy { it[1].toLong() to it[2].toLong() }.map { (span, words) ->
                Landmarks.Clip(span.first, span.second, words.filter { it.size > 4 && it[3].isNotEmpty() }
                    .flatMap { w -> SpokenWords.heard(w[3]).map { LandmarkMatcher.Heard(it, w[4].toLong()) } })
            }
        }
    }

    private val length: SpokenLength? by lazy { CmuDict.pronunciations?.let(::SpokenLength) }

    /** The word pass over every chapter (chapter-relative ms), from the cache or run now with the model. */
    private fun wordPass(folder: String, book: RealChapters, starts: Map<Int, List<Long>>): Map<Int, List<WordTime>> {
        val cache = File(testdata, "$folder/word-pass-v${WordAligner.VERSION}.tsv")
        if (cache.exists()) {
            return cache.readLines().drop(1).map { it.split("\t") }.groupBy({ it[0].toInt() }) {
                WordTime(it[1].toInt(), it[2].toInt(), it[3].toLong(), it[4].takeIf(String::isNotEmpty)?.toLong(),
                    it.getOrNull(5)?.takeIf(String::isNotEmpty)?.toFloat(), it.getOrNull(6)?.takeIf(String::isNotEmpty)?.toLong())
            }
        }
        val modelDir = OrtScorer.modelDir(root)
        val tokens = Tokens.parse(File(modelDir, "tokens.txt").readText())
        val out = LinkedHashMap<Int, List<WordTime>>()
        OrtScorer(File(modelDir, "model.int8.onnx")).use { scorer ->
            for (c in book.chapters) {
                val f = File(testdata, "$folder/audio16k/c${c.index}.s16")
                if (!f.exists()) continue
                val texts = c.sentences.map { it.text }
                val chStarts = starts.getValue(c.index).map { it - c.startMs }
                val found = ArrayList<WordTime>()
                RandomAccessFile(f, "r").use { raf ->
                    val total = raf.length() / 2
                    for (p in WordPlan.pieces(c.endMs - c.startMs, chStarts)) {
                        val a = (p.startMs * 16).coerceAtMost(total)
                        val b = (p.endMs * 16).coerceAtMost(total)
                        if (b <= a) continue
                        val bytes = ByteArray(((b - a) * 2).toInt())
                        raf.seek(a * 2)
                        raf.readFully(bytes)
                        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                        val x = FloatArray((b - a).toInt()) { bb.getShort(it * 2) / 32768f }
                        found += WordAligner.align(p, texts, x, scorer.score(Fbank.normalise(Fbank.of(x))), tokens).words
                    }
                }
                out[c.index] = WordAligner.merge(found)
            }
        }
        cache.writeText("audio_chapter\tsentence\tchar\tstart_ms\tend_ms\tconfidence\tonset_ms\n" + out.flatMap { (ch, ws) ->
            ws.map { "$ch\t${it.sentenceIndex}\t${it.char}\t${it.startMs}\t${it.endMs ?: ""}\t${it.confidence ?: ""}\t${it.onsetMs ?: ""}" }
        }.joinToString("\n") + "\n")
        return out
    }

    /** One sentence where the first word and the sync map disagree by more than 0.3 s. */
    class Disagreement(val folder: String, val id: String, val mapMs: Long, val wordMs: Long, val onsetMs: Long?, val trueMs: Long)

    private enum class Who { WORD, MAP, NEITHER }

    private fun who(word: Long, map: Long, truth: Long): Who {
        val w = abs(word - truth)
        val m = abs(map - truth)
        return when {
            w <= 300 && w < m -> Who.WORD
            m <= 300 && m < w -> Who.MAP
            else -> Who.NEITHER
        }
    }

    private fun disagreements(folder: String, truthFile: String): List<Disagreement> {
        val book = RealChapters.load(File(testdata, folder), truthFile, null, length, clauses = true)
        val full = book.alignWithLandmarks(heard(folder))
        val starts = book.starts(full)
        val pass = wordPass(folder, book, starts)
        val out = ArrayList<Disagreement>()
        for (c in book.chapters) {
            val truth = book.truthOf(c.index)
            val pauses = Pauses.detect(c.loudness)
            val st = starts.getValue(c.index)
            for ((k, ws) in pass[c.index].orEmpty().groupBy { it.sentenceIndex }) {
                val id = c.sentences[k].id
                val trueMs = truth[id] ?: continue
                val firstChar = SpokenWords.of(c.sentences[k].text).firstOrNull()?.char ?: continue
                val w = ws.firstOrNull { it.char == firstChar } ?: continue
                val wordMs = c.startMs + w.startMs
                if (abs(wordMs - st[k]) <= 300) continue
                val onset = Landmarks.onsetNear(w.startMs, pauses, Landmarks.Settings(), pauses.minPauseFrames)?.let { c.startMs + it }
                out += Disagreement(folder, id, st[k], wordMs, onset, trueMs)
            }
        }
        return out
    }

    @Test
    fun diagnose() {
        assumeTrue(System.getenv("REED_STARTS") == "1", "only on request")
        assumeTrue(length != null && File(OrtScorer.modelDir(root), "model.int8.onnx").exists(), "no model or CMUdict")
        val report = StringBuilder("== Step 47 diagnosis: sentences whose first word is > 0.3 s from the sync map — who is right?\n")
        report.append("book/keys | disagreements | word right | map right | neither | (onset-snapped word: word right / map right / neither) | map misses > 0.5 s fixed by the word\n")
        var pooledN = 0
        var pooledWord = 0
        var booksWordWins = 0
        for ((folder, sets) in books) {
            for ((i, truthFile) in sets.withIndex()) {
                if (!File(testdata, "$folder/$truthFile").exists() || !File(testdata, "$folder/audio16k").isDirectory) {
                    report.append("$folder/$truthFile: missing\n"); continue
                }
                val d = disagreements(folder, truthFile)
                val raw = d.groupingBy { who(it.wordMs, it.mapMs, it.trueMs) }.eachCount()
                val snapped = d.groupingBy { who(it.onsetMs ?: it.wordMs, it.mapMs, it.trueMs) }.eachCount()
                val fixes = d.count { abs(it.mapMs - it.trueMs) > 500 && abs(it.wordMs - it.trueMs) <= 500 }
                val misses = d.count { abs(it.mapMs - it.trueMs) > 500 }
                fun pct(x: Int) = if (d.isEmpty()) 0.0 else 100.0 * x / d.size
                val wr = raw[Who.WORD] ?: 0
                val mr = raw[Who.MAP] ?: 0
                val ne = raw[Who.NEITHER] ?: 0
                report.append("%s/%s | %d | %d (%.0f%%) | %d (%.0f%%) | %d (%.0f%%) | (%d / %d / %d) | %d of %d\n".format(
                    folder, truthFile, d.size, wr, pct(wr), mr, pct(mr), ne, pct(ne),
                    snapped[Who.WORD] ?: 0, snapped[Who.MAP] ?: 0, snapped[Who.NEITHER] ?: 0, fixes, misses))
                // the worst few, to look at
                for (x in d.sortedByDescending { abs(it.wordMs - it.trueMs) }.take(3)) {
                    report.append("    %s: map %+d ms, word %+d ms, onset %s from the true start\n".format(x.id, x.mapMs - x.trueMs, x.wordMs - x.trueMs,
                        x.onsetMs?.let { "%+d ms".format(it - x.trueMs) } ?: "none"))
                }
                if (i == 0) {
                    pooledN += d.size; pooledWord += wr
                    if (wr > mr) booksWordWins++
                }
            }
        }
        val pooled = if (pooledN == 0) 0.0 else 100.0 * pooledWord / pooledN
        val go = pooled >= 60.0 && booksWordWins >= 4
        report.append("Pooled (judged key sets): word right in %d of %d (%.1f%%); word right more often than the map on %d of 5 books → %s\n".format(
            pooledWord, pooledN, pooled, booksWordWins, if (go) "GO (build the rule)" else "STOP (report, don't build)"))
        println(report)
        File(testdata, "starts-diagnosis.txt").writeText(report.toString())
    }

    // ---- the rule: tuning (Dawnshard's tuning set only) and before → after on the five books ----

    /** One book with one key set, aligned as the app does, with its word pass and the landmark-anchored sentences. */
    private inner class Prepared(val folder: String, truthFile: String) {
        val book = RealChapters.load(File(testdata, folder), truthFile, if (truthFile == "truth.tsv") "words.tsv" else "words-heldout.tsv", length, clauses = true)
        private val found = HashMap<Int, Landmarks.Result>()
        val full = book.alignWithLandmarks(heard(folder), found = found)
        val starts = book.starts(full)
        val pass = wordPass(folder, book, starts)
        private val fixed = found.mapValues { (_, r) -> r.kept.map { it.sentenceIndex }.toSet() }

        /** The sync map with the rule applied (whole-book ms). */
        fun corrected(settings: StartRule.Settings): Pair<Map<Int, List<Long>>, Map<StartRule.Why, Int>> {
            val why = HashMap<StartRule.Why, Int>()
            val out = book.chapters.associate { c ->
                val st = starts.getValue(c.index).map { it - c.startMs }
                val input = StartRule.Input(
                    st,
                    c.sentences.map { s -> SpokenWords.of(s.text).map { it.char }.distinct() },
                    pass[c.index].orEmpty(),
                    full.getValue(c.index).map { a -> a.clauses.firstOrNull()?.let { it.startMs - c.startMs } },
                    fixed[c.index].orEmpty(),
                )
                val r = StartRule.apply(input, settings)
                r.why.forEach { why.merge(it, 1, Int::plus) }
                c.index to r.starts.map { it + c.startMs }
            }
            return out to why
        }

        fun score(aligned: Map<Int, List<Long>>): Starts {
            val gaps = ArrayList<Long>()
            for (c in book.chapters) {
                val st = c.sentences.map { it.id }.zip(aligned.getValue(c.index)).toMap()
                for ((id, trueMs) in book.truthOf(c.index)) gaps += abs((st[id] ?: continue) - trueMs)
            }
            return Starts(100.0 * gaps.count { it <= 500 } / gaps.size, 100.0 * gaps.count { it <= 50 } / gaps.size, RealChapters.median(gaps), gaps.size)
        }

        /** The sweep's word-start error (Step 46's figure) with sentence starts [aligned]. */
        fun sweep(aligned: Map<Int, List<Long>>): Pair<Long, Double> {
            val perSentence = book.chapters.associate { c ->
                val st = aligned.getValue(c.index)
                c.index to pass[c.index].orEmpty().groupBy { it.sentenceIndex }.mapValues { (k, ws) ->
                    ws.map { com.trnzdeus.reed.sync.timing.SweepTiming.Word(it.char, c.startMs + it.startMs - st[k], it.endMs?.let { e -> c.startMs + e - st[k] }) }
                }
            }
            val fullNow = full.mapValues { (ch, l) -> l.zip(aligned.getValue(ch)) { a, s -> a.copy(startMs = s) } }
            val e = book.wordErrors(aligned, length, fullNow, perSentence).following
            return RealChapters.median(e) to (if (e.isEmpty()) 0.0 else 100.0 * e.count { it <= 100 } / e.size)
        }
    }

    class Starts(val within500: Double, val within50: Double, val median: Long, val n: Int) {
        override fun toString() = "%.2f%% within 0.5 s, %.2f%% within 50 ms, median %d ms (n %d)".format(within500, within50, median, n)
    }

    private fun ready() = length != null && File(OrtScorer.modelDir(root), "model.int8.onnx").exists()

    @Test
    fun tuneOnDawnshardsTuningSet() {
        assumeTrue(System.getenv("REED_STARTS_TUNE") == "1", "only on request")
        assumeTrue(ready(), "no model or CMUdict")
        val p = Prepared("dawnshard-aligner", "truth.tsv")
        val out = StringBuilder("== Step 47 rule settings on Dawnshard's tuning set ONLY\nbefore: ${p.score(p.starts)}\n")
        data class Row(val s: StartRule.Settings, val r: Starts, val moved: Int)
        val rows = ArrayList<Row>()
        for (conf in listOf(Float.NEGATIVE_INFINITY, -3f, -2f, -1f, -0.5f)) for (shift in listOf(1_000L, 2_000L, 3_000L, 5_000L)) for (snap in listOf(true, false)) {
            val s = StartRule.Settings(minConfidence = conf, maxShiftMs = shift, snap = snap)
            val (st, why) = p.corrected(s)
            val r = p.score(st)
            rows += Row(s, r, why[StartRule.Why.MOVED] ?: 0)
            out.append("confidence ≥ %s, max shift %d s, snap %s: %s; moved %d\n".format(if (conf.isInfinite()) "any" else conf.toString(), shift / 1000, snap, r, why[StartRule.Why.MOVED] ?: 0))
        }
        val best = rows.sortedWith(compareByDescending<Row> { it.r.within500 }.thenByDescending { it.r.within50 }.thenBy { it.s.maxShiftMs }).first()
        out.append("CHOSEN: confidence ≥ ${best.s.minConfidence}, max shift ${best.s.maxShiftMs} ms, snap ${best.s.snap}: ${best.r}\n")
        println(out)
        File(testdata, "starts-tune.txt").writeText(out.toString())
    }

    @Test
    fun beforeAndAfter() {
        assumeTrue(System.getenv("REED_STARTS") == "1", "only on request")
        assumeTrue(ready(), "no model or CMUdict")
        val out = StringBuilder("== Step 47 sentence starts before → after (rule settings ${StartRule.Settings()})\n")
        val failures = ArrayList<String>()
        for ((folder, sets) in books) for (truthFile in sets) {
            if (!File(testdata, "$folder/$truthFile").exists() || !File(testdata, "$folder/audio16k").isDirectory) continue
            val p = Prepared(folder, truthFile)
            val (after, why) = p.corrected(StartRule.Settings())
            val b = p.score(p.starts)
            val a = p.score(after)
            val (wb, wbIn) = p.sweep(p.starts)
            val (wa, waIn) = p.sweep(after)
            out.append("%s/%s: BEFORE %s → AFTER %s | sweep %d ms / %.1f%% → %d ms / %.1f%% | %s\n".format(
                folder, truthFile, b, a, wb, wbIn, wa, waIn, why.entries.sortedBy { it.key }.joinToString { "${it.key} ${it.value}" }))
            floors["$folder/$truthFile"]?.let { (min500, min50) ->
                if (a.within500 < min500) failures += "$folder/$truthFile: %.2f%% within 0.5 s, below its floor %.1f%%".format(a.within500, min500)
                if (a.within50 < min50) failures += "$folder/$truthFile: %.2f%% within 50 ms, below its floor %.1f%%".format(a.within50, min50)
            }
        }
        println(out)
        File(testdata, "starts-summary.txt").writeText(out.toString())
        kotlin.test.assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    /**
     * Floors (docs/results-starts.md, the rule kept 23 Nov 2026): the measured shares within 0.5 s minus 2 points (as
     * RealBookAlignmentTest) and within 50 ms minus 3 points.
     */
    private val floors: Map<String, Pair<Double, Double>> = mapOf(
        "dawnshard-aligner/truth-heldout.tsv" to (96.9 to 82.8),
        "dawnshard-aligner/truth.tsv" to (97.1 to 84.1),
        "jekyll-aligner/truth.tsv" to (95.7 to 89.7),
        "cotw-aligner/truth.tsv" to (95.2 to 87.0),
        "carol-aligner/truth.tsv" to (97.2 to 91.8),
        "pp-aligner-41h/truth.tsv" to (96.1 to 88.8),
    )
}
