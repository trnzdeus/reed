package com.trnzdeus.reed.sync.words

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * R1 (5 Dec 2026, docs/diagnosis-razorblade.md): Terry's "listening check" tried on the Mac. For every audio chapter
 * (M4B marker) of the local Razorblade Tears copy: decode the first 90 s with ffmpeg (16 kHz mono), hear it with Reed's
 * own speech model (the same model file and Kotlin path as the app: [Fbank] → [OrtScorer] → [CtcGreedy]) in 15 s
 * pieces, skip whatever comes before the first heard word (silence, music), take 30 s of words from there, and score them
 * against every section's title + opening words (from RazorbladeDiagnosisTest's local/razorblade-tears/r1-sections.tsv).
 *
 * Writes local/razorblade-tears/r1-listen.tsv (with the heard words: BOOK TEXT, local only) and prints numbers only.
 *
 *   ./gradlew :app:testDebugUnitTest --tests '*RazorbladeDiagnosisTest*'          (writes the sections and Reed's pairing)
 *   export REED_R1_LISTEN=1 && ./gradlew :sync-engine:test --tests '*RazorbladeListenStudy*'
 */
class RazorbladeListenStudy {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val local = File(root, "local/razorblade-tears")
    private val m4b = File(root, "testdata/razorblade-tears/razorblade-tears.m4b")

    @Test
    fun listen() {
        assumeTrue(System.getenv("REED_R1_LISTEN") == "1", "only on request")
        assumeTrue(m4b.exists() && File(local, "r1-sections.tsv").exists(), "needs the local copy and r1-sections.tsv")
        val sections = File(local, "r1-sections.tsv").readLines().drop(1).map { it.split("\t") }
            .map { Triple(it[0].toInt(), it[1], ListenMatch.tokens(it[1]) + ListenMatch.tokens(it.getOrElse(3) { "" })) }
        val chapters = File(local, "r1-reed-pairing.tsv").readLines().drop(1).map { it.split("\t") }
        val model = OrtScorer.modelDir(root)
        val tokens = Tokens.parse(File(model, "tokens.txt").readText())
        val out = StringBuilder("audio\tstart_ms\tfirst_loud_ms\tfirst_word_ms\treed\tbest\tbest_score\tsecond\tsecond_score\tagrees\theard\n")
        val began = System.nanoTime()
        OrtScorer(File(model, "model.int8.onnx")).use { scorer ->
            for (c in chapters) {
                val n = c[0].toInt()
                val start = c[2].toLong()
                val length = c[3].toLong() - start
                val reed = c[4].toIntOrNull()
                val samples = decode(start, minOf(90_000L, length))
                val firstLoud = firstLoudMs(samples)
                val heard = mutableListOf<Heard>()
                val piece = 15 * Fbank.RATE
                for (p in samples.indices step piece) {
                    val x = samples.copyOfRange(p, minOf(samples.size, p + piece))
                    if (x.size < Fbank.RATE / 2) continue
                    val offset = p * 1000L / Fbank.RATE
                    CtcGreedy.words(scorer.score(Fbank.normalise(Fbank.of(x))), tokens).forEach { heard += Heard(it.text, it.startMs + offset) }
                }
                val firstWord = heard.firstOrNull()?.startMs
                val window = heard.filter { firstWord != null && it.startMs < firstWord + 30_000 }
                val words = window.flatMap { ListenMatch.tokens(it.text) }
                val scores = sections.map { (j, _, text) -> j to ListenMatch.score(words, text) }.sortedByDescending { it.second }
                val (best, bestScore) = scores[0]
                val (second, secondScore) = scores[1]
                out.append("$n\t$start\t$firstLoud\t${firstWord ?: ""}\t${reed ?: ""}\t$best\t${"%.3f".format(bestScore)}\t$second\t${"%.3f".format(secondScore)}\t${reed == best}\t${window.joinToString(" ") { it.text }}\n")
                println("audio %2d: first loud %5d ms, first word %s ms, %3d words; Reed → %s, heard best → %d (%.2f), second %d (%.2f)%s".format(
                    n, firstLoud, firstWord ?: "-", words.size, reed ?: "-", best, bestScore, second, secondScore, if (reed == best) "" else "  DISAGREES"))
            }
        }
        println("heard ${chapters.size} chapters in %.0f s".format((System.nanoTime() - began) / 1e9))
        File(local, "r1-listen.tsv").writeText(out.toString())
    }

    /** local/razorblade-tears/diagnosis-full.md from the TSVs above (BOOK TEXT: local only). */
    @Test
    fun writeFull() {
        assumeTrue(System.getenv("REED_R1_LISTEN") == "1", "only on request")
        val listen = File(local, "r1-listen.tsv")
        assumeTrue(listen.exists(), "run listen() first")
        val sections = File(local, "r1-sections.tsv").readLines().drop(1).map { it.split("\t") }.associateBy { it[0] }
        fun name(j: String) = sections[j]?.get(1) ?: "(none)"
        val md = StringBuilder("# R1 diagnosis, full (LOCAL ONLY: contains book text; never commit)\n\n")
        md.append("Committed summary: docs/diagnosis-razorblade.md. Raw data in this folder: r1-pairing.md, r1-reed-pairing.tsv, ")
        md.append("r1-sections.tsv, r1-listen.tsv.\n\n## Per audio chapter: Reed's pairing, what was heard (30 s from the first heard word), the best section\n\n")
        for (r in listen.readLines().drop(1).map { it.split("\t") }) {
            md.append("### Track ${r[0]} (starts at %.1f s; first sound +${r[2]} ms, first heard word +${r[3]} ms)\n".format(r[1].toLong() / 1000.0))
            md.append("- Reed pairs: [${r[4]}] ${name(r[4])}\n")
            md.append("- Heard best: [${r[5]}] ${name(r[5])} (score ${r[6]}; second [${r[7]}] ${name(r[7])}, ${r[8]})\n")
            md.append("- Heard: ${r.getOrElse(10) { "" }}\n")
            md.append("- Best section's opening: ${sections[r[5]]?.getOrNull(3).orEmpty().take(400)}\n\n")
        }
        File(local, "diagnosis-full.md").writeText(md.toString())
    }

    private data class Heard(val text: String, val startMs: Long)

    /** [ms] of audio from [startMs] of the M4B, 16 kHz mono floats (ffmpeg; Mac tests only). */
    private fun decode(startMs: Long, ms: Long): FloatArray {
        val p = ProcessBuilder("ffmpeg", "-v", "error", "-ss", "%.3f".format(startMs / 1000.0), "-t", "%.3f".format(ms / 1000.0),
            "-i", m4b.path, "-ac", "1", "-ar", "${Fbank.RATE}", "-f", "s16le", "-").redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val bytes = p.inputStream.readBytes()
        check(p.waitFor() == 0) { "ffmpeg failed" }
        return FloatArray(bytes.size / 2) { ((bytes[2 * it].toInt() and 0xff) or (bytes[2 * it + 1].toInt() shl 8)).toShort() / 32768f }
    }

    /** The first 10 ms frame of a 300 ms stretch that's mostly above 25% of the way from quiet to loud (any sound: voice or music). */
    private fun firstLoudMs(x: FloatArray): Long {
        val f = Fbank.RATE / 100
        val db = FloatArray(x.size / f) { i -> var s = 0.0; for (k in i * f until (i + 1) * f) s += x[k] * x[k]; (20 * log10(sqrt(s / f) + 1e-9)).toFloat() }
        if (db.isEmpty()) return 0
        val sorted = db.sortedArray()
        val p10 = sorted[sorted.size / 10]
        val p90 = sorted[sorted.size * 9 / 10]
        val level = p10 + 0.25f * (p90 - p10)
        for (i in 0 until db.size - 30) if ((i until i + 30).count { db[it] > level } >= 24) return i * 10L
        return -1
    }
}

/** R1's matching of heard words to a section's title + opening: normalised words, then an in-order fuzzy overlap. */
object ListenMatch {
    private val UNITS = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven",
        "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen").withIndex().associate { (i, w) -> w to i }
    private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

    /** Lower case, letters and digits only, number words as digits ("Twenty-One" → "21", "three" → "3"). */
    fun tokens(text: String): List<String> {
        val raw = text.lowercase().replace(Regex("[’']"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().split(" ").filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        var i = 0
        while (i < raw.size) {
            val t = raw[i]
            val tens = TENS[t]
            val next = raw.getOrNull(i + 1)?.let(UNITS::get)
            when {
                tens != null && next != null && next in 1..9 -> { out += "${tens + next}"; i += 2; continue }
                tens != null -> out += "$tens"
                UNITS[t] != null -> out += "${UNITS[t]}"
                else -> out += t
            }
            i++
        }
        return out
    }

    /** Share of [heard] words found in order in [text] (longest common subsequence; misheard words: ≥ 75% letters alike). */
    fun score(heard: List<String>, text: List<String>): Double {
        if (heard.isEmpty() || text.isEmpty()) return 0.0
        val prev = IntArray(text.size + 1)
        val cur = IntArray(text.size + 1)
        for (h in heard) {
            for (j in 1..text.size) cur[j] = if (alike(h, text[j - 1])) prev[j - 1] + 1 else maxOf(prev[j], cur[j - 1])
            cur.copyInto(prev)
        }
        return prev[text.size].toDouble() / heard.size
    }

    private fun alike(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < 4 || b.length < 4) return false
        return 1.0 - distance(a, b).toDouble() / maxOf(a.length, b.length) >= 0.75
    }

    private fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1).also { it[0] = i }
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }
}
