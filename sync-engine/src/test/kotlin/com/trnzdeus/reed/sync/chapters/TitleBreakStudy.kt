package com.trnzdeus.reed.sync.chapters

import com.trnzdeus.reed.sync.words.CtcGreedy
import com.trnzdeus.reed.sync.words.Fbank
import com.trnzdeus.reed.sync.words.OrtScorer
import com.trnzdeus.reed.sync.words.Tokens
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Step 52d part 2 (W7): the title search ([TitleBreak]) measured on the local one-file books (testdata/, never committed;
 * skips without them). The app's RealBookChaptersTest (REED_52D_EXPORT=1) writes local/52d/<book>.tsv: every break as the
 * pause search found it, its truth and the stretch where a break is still right. Here ±[TitleBreak.HALF_WINDOW_MS] round
 * each found break is heard with Reed's own model and Kotlin path (15 s pieces, as the app), saved to
 * local/52d/<book>-heard.tsv (reused; REED_52D_HEAR_AGAIN=1 to hear again), and the rule decides. Prints numbers only.
 *
 * The bar: no break that was right may become wrong.
 *
 *   export REED_52D_EXPORT=1 && ./gradlew :app:testDebugUnitTest --tests '*RealBookChaptersTest*' && ./gradlew :sync-engine:test --tests '*TitleBreakStudy*'
 */
class TitleBreakStudy {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val local = File(root, "local/52d")

    private class Row(val b: Int, val found: Long, val truth: Long, val okFrom: Long, val okTo: Long, val name: String, val mp3: File, val prev: Long, val next: Long, val ending: String) {
        fun ok(ms: Long) = ms in okFrom..okTo
    }

    @Test
    fun theTitleSearchOnTheOneFileBooks() {
        val books = local.listFiles { f -> f.extension == "tsv" && !f.name.endsWith("-heard.tsv") }.orEmpty().sortedBy { it.name }
        if (books.isEmpty()) return println("TitleBreakStudy: no local/52d exports, skipped")
        var broken = 0
        for (file in books) {
            val rows = file.readLines().drop(1).map { it.split("\t") }.map {
                Row(it[0].toInt(), it[1].toLong(), it[2].toLong(), it[3].toLong(), it[4].toLong(), it[5], File(it[6]), it[7].toLong(), it[8].toLong(), it.getOrElse(9) { "" })
            }
            val heard = heard(file.nameWithoutExtension, rows) ?: continue
            var moved = 0; var fixed = 0; var hurt = 0; var heardTitles = 0; var okBefore = 0; var okAfter = 0
            val errBefore = ArrayList<Long>(); val errAfter = ArrayList<Long>()
            for (r in rows) {
                val words = heard[r.b].orEmpty()
                if (TitleBreak.find(words, r.name) != null) heardTitles++
                val m = TitleBreak.moved(r.found, words, r.name, r.prev, r.next, r.ending)
                val after = m?.breakMs ?: r.found
                if (m != null) moved++
                if (r.ok(r.found)) okBefore++
                if (r.ok(after)) okAfter++
                if (!r.ok(r.found) && r.ok(after)) fixed++
                if (r.ok(r.found) && !r.ok(after)) {
                    hurt++
                    println("  ${file.nameWithoutExtension} break ${r.b}: was right at ${r.found} ms, moved to $after ms (right: ${r.okFrom}–${r.okTo}; share ${m?.share})")
                }
                errBefore += kotlin.math.abs(r.found - r.truth); errAfter += kotlin.math.abs(after - r.truth)
            }
            // What it would fix: each right break put 20 s too early / too late (as a read picture's words do, TEST 51)
            for (shift in listOf(-20_000L, 20_000L)) {
                val tried = rows.filter { r -> r.ok(r.found) && !r.ok(r.found + shift) }
                val back = tried.count { r -> TitleBreak.moved(r.found + shift, heard[r.b].orEmpty(), r.name, r.prev, r.next, r.ending)?.let { r.ok(it.breakMs) } == true }
                val wrong = tried.count { r -> TitleBreak.moved(r.found + shift, heard[r.b].orEmpty(), r.name, r.prev, r.next, r.ending)?.let { !r.ok(it.breakMs) } == true }
                println("  ${file.nameWithoutExtension}: breaks put ${shift / 1000} s off: $back of ${tried.size} moved back right, $wrong moved somewhere still wrong")
            }
            // The ending shares: before a title heard after the break as found (a notice, an intro: must stay) and 20 s early
            // (the previous chapter's text: should move)
            fun shares(shift: Long) = rows.mapNotNull { r ->
                val words = heard[r.b].orEmpty()
                TitleBreak.find(words, r.name)?.takeIf { it.breakMs > r.found + shift }?.let { TitleBreak.endingShare(r.found + shift, words, it, r.ending) }
            }.sorted().joinToString(" ") { "%.2f".format(it) }
            println("  ${file.nameWithoutExtension}: ending shares as found [${shares(0)}]; 20 s early [${shares(-20_000)}]")
            fun med(x: List<Long>) = x.sorted()[x.size / 2]
            println("${file.nameWithoutExtension}: ${rows.size} breaks; title heard at $heardTitles; moved $moved; right before $okBefore, after $okAfter " +
                "(fixed $fixed, hurt $hurt); median error ${med(errBefore)} → ${med(errAfter)} ms, worst ${errBefore.max()} → ${errAfter.max()} ms")
            broken += hurt
        }
        assertEquals(0, broken, "breaks that were right and became wrong")
    }

    /** The words heard round each found break (whole-book ms), by boundary. Null if the model or the audio isn't there. */
    private fun heard(name: String, rows: List<Row>): Map<Int, List<Pair<String, Long>>>? {
        val tsv = File(local, "$name-heard.tsv")
        if (!tsv.exists() || System.getenv("REED_52D_HEAR_AGAIN") == "1") {
            if (rows.any { !it.mp3.exists() }) return null
            val model = runCatching { OrtScorer.modelDir(root) }.getOrNull() ?: return null
            val tokens = Tokens.parse(File(model, "tokens.txt").readText())
            val began = System.nanoTime()
            val out = StringBuilder("boundary\theard\n")
            OrtScorer(File(model, "model.int8.onnx")).use { scorer ->
                for (r in rows) {
                    val from = (r.found - TitleBreak.HALF_WINDOW_MS).coerceAtLeast(0)
                    val samples = decode(r.mp3, from, 2 * TitleBreak.HALF_WINDOW_MS)
                    val words = ArrayList<String>()
                    val piece = 15 * Fbank.RATE
                    for (p in samples.indices step piece) {
                        val x = samples.copyOfRange(p, minOf(samples.size, p + piece))
                        if (x.size < Fbank.RATE / 2) continue
                        val offset = from + p * 1000L / Fbank.RATE
                        CtcGreedy.words(scorer.score(Fbank.normalise(Fbank.of(x))), tokens).forEach { words += "${it.text}@${it.startMs + offset}" }
                    }
                    out.append("${r.b}\t${words.joinToString(" ")}\n")
                }
            }
            tsv.writeText(out.toString())
            println("$name: heard ${rows.size} windows in %.0f s".format((System.nanoTime() - began) / 1e9))
        }
        return tsv.readLines().drop(1).associate { line ->
            val p = line.split("\t")
            p[0].toInt() to p.getOrElse(1) { "" }.split(" ").filter { "@" in it }.map { it.substringBefore("@") to it.substringAfter("@").toLong() }
        }
    }

    /** [ms] of audio from [startMs] of [file], 16 kHz mono floats (ffmpeg; Mac tests only). */
    private fun decode(file: File, startMs: Long, ms: Long): FloatArray {
        val p = ProcessBuilder("ffmpeg", "-v", "error", "-ss", "%.3f".format(startMs / 1000.0), "-t", "%.3f".format(ms / 1000.0),
            "-i", file.path, "-ac", "1", "-ar", "${Fbank.RATE}", "-f", "s16le", "-").redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val bytes = p.inputStream.readBytes()
        check(p.waitFor() == 0) { "ffmpeg failed" }
        return FloatArray(bytes.size / 2) { ((bytes[2 * it].toInt() and 0xff) or (bytes[2 * it + 1].toInt() shl 8)).toShort() / 32768f }
    }
}
