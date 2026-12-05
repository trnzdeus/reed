package com.trnzdeus.reed.sync.chapters

import com.trnzdeus.reed.sync.words.CtcGreedy
import com.trnzdeus.reed.sync.words.Fbank
import com.trnzdeus.reed.sync.words.OrtScorer
import com.trnzdeus.reed.sync.words.Tokens
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * R3 (5 Dec 2026): the listening check on the local books (testdata/, never committed; skips without them).
 *
 * The app's OpeningTuningExport writes local/r3/<book>-audio.tsv (audio chapters, the matcher's pairing) and
 * -sections.tsv (every section's title + opening words: BOOK TEXT, local only). Here every audio chapter's opening is
 * heard with Reed's own model and Kotlin path ([Fbank] → [OrtScorer] → [CtcGreedy], 15 s pieces, as the app), saved to
 * local/r3/<book>-heard.tsv (reused next time; REED_R3_HEAR_AGAIN=1 to hear again), judged by [OpeningCheck] and fed to
 * [ChapterMatcher]. Prints numbers only.
 *
 * - The five tuning books (they chose [OpeningCheck]'s numbers): every verdict agrees with the right pairing, and the
 *   matcher with listening pairs exactly as without (RealBookChaptersTest checks that pairing is right).
 * - Razorblade Tears (the R3 regression book, never tuned on): every narrated track paired with the chapter heard in R1
 *   (track n → the book's chapter n − 1), both credit tracks audio only.
 *
 *   ./gradlew :app:testDebugUnitTest --tests '*OpeningTuningExport*' && ./gradlew :sync-engine:test --tests '*OpeningListenStudy*'
 */
class OpeningListenStudy {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val local = File(root, "local/r3")

    private class Book(val audio: List<AudioChapter>, val files: List<File>, val truth: List<Int?>, val sections: List<OpeningCheck.Section>, val text: List<TextSection>)

    private fun load(name: String): Book? {
        val audioTsv = File(local, "$name-audio.tsv")
        val sectionsTsv = File(local, "$name-sections.tsv")
        if (!audioTsv.exists() || !sectionsTsv.exists()) return null
        val a = audioTsv.readLines().drop(1).map { it.split("\t") }
        val s = sectionsTsv.readLines().drop(1).map { it.split("\t") }
        if (s.any { it.size < 7 }) return null // exported before R3's columns
        return Book(
            audio = a.map { AudioChapter(it[1].takeIf { t -> t != "null" }, it[3].toLong(), it[4].toLong()) },
            files = a.map { File(it[2]) },
            truth = a.map { it[5].toIntOrNull() },
            sections = s.map { OpeningCheck.Section.of(it[1], it[3]) },
            text = s.map { TextSection(it[6], it[2].toInt(), it[4].toBoolean(), it[5].toBoolean()) },
        )
    }

    @Test
    fun tuningBooksAgree() {
        for (name in listOf("jekyll", "cotw", "carol", "pp", "dawnshard")) {
            val book = load(name) ?: continue
            val verdicts = verdicts(name, book) ?: continue
            val words = book.text.map { it.words }
            val disagree = book.truth.indices.filter { !verdicts[it].agreesWith(book.truth[it], words) }
            println("$name: ${book.audio.size - disagree.size} of ${book.audio.size} verdicts agree; " +
                verdicts.groupingBy { it.kind }.eachCount())
            assertEquals(emptyList<Int>(), disagree, "$name: audio chapters whose listening disagrees with the right pairing")
            val withListening = ChapterMatcher.match(book.audio, book.text, verdicts).map { it.textIndex }
            assertEquals(book.truth, withListening, "$name: the pairing with listening")
        }
    }

    @Test
    fun razorbladePairsEveryChapter() {
        val book = load("razorblade") ?: return
        assumeTrue(book.audio.size == 47, "the exported Razorblade copy")
        val verdicts = verdicts("razorblade", book) ?: return
        // R1's heard truth (docs/diagnosis-razorblade.md): track 1 and 47 are credits; track n reads the book's chapter
        // n − 1, i.e. section index n + 3 (sections 5…49 are chapters One…Forty-five)
        val truth = (1..47).map { n -> if (n == 1 || n == 47) null else n + 3 }
        val words = book.text.map { it.words }
        val withoutListening = ChapterMatcher.match(book.audio, book.text).map { it.textIndex }
        val withListening = ChapterMatcher.match(book.audio, book.text, verdicts).map { it.textIndex }
        println("razorblade: verdicts " + verdicts.groupingBy { it.kind }.eachCount())
        println("razorblade: without listening ${truth.indices.count { withoutListening[it] == truth[it] }} of 47 right; " +
            "with listening ${truth.indices.count { withListening[it] == truth[it] }} of 47")
        println("razorblade: verdicts agree with the result: ${truth.indices.count { verdicts[it].agreesWith(withListening[it], words) }} of 47")
        assertEquals(truth, withListening, "Razorblade: every chapter paired as heard, both credit tracks audio only")
    }

    /** Hears (or reads back) each audio chapter's opening and judges it. Null if the model or the audio isn't there. */
    private fun verdicts(name: String, book: Book): List<OpeningCheck.Verdict>? {
        val heardTsv = File(local, "$name-heard.tsv")
        if (!heardTsv.exists() || System.getenv("REED_R3_HEAR_AGAIN") == "1") {
            if (book.files.any { !it.exists() }) return null
            val model = runCatching { OrtScorer.modelDir(root) }.getOrNull() ?: return null
            val tokens = Tokens.parse(File(model, "tokens.txt").readText())
            val began = System.nanoTime()
            val out = StringBuilder("audio\theard\n")
            OrtScorer(File(model, "model.int8.onnx")).use { scorer ->
                book.audio.forEachIndexed { i, a ->
                    val samples = decode(book.files[i], a.startMs, minOf(OpeningCheck.HEAR_MS, a.endMs - a.startMs))
                    val words = ArrayList<String>()
                    val piece = 15 * Fbank.RATE
                    for (p in samples.indices step piece) {
                        val x = samples.copyOfRange(p, minOf(samples.size, p + piece))
                        if (x.size < Fbank.RATE / 2) continue
                        val offset = p * 1000L / Fbank.RATE
                        CtcGreedy.words(scorer.score(Fbank.normalise(Fbank.of(x))), tokens).forEach { words += "${it.text}@${it.startMs + offset}" }
                    }
                    out.append("$i\t${words.joinToString(" ")}\n")
                }
            }
            heardTsv.writeText(out.toString())
            println("$name: heard ${book.audio.size} openings in %.0f s".format((System.nanoTime() - began) / 1e9))
        }
        return heardTsv.readLines().drop(1).map { line ->
            val heard = line.split("\t").getOrElse(1) { "" }
            val words = heard.split(" ").filter { "@" in it }.map { it.substringBefore("@") to it.substringAfter("@").toLong() }
            OpeningCheck.judge(OpeningCheck.window(words), book.sections)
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
