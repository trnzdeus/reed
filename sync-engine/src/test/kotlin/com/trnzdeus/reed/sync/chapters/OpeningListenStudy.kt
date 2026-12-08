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

    private class Book(
        val audio: List<AudioChapter>, val files: List<File>, val truth: List<Int?>, val sections: List<OpeningCheck.Section>,
        val text: List<TextSection>, val names: List<String>,
    )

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
            names = s.map { it[1] },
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

    /**
     * RW1 (8 Dec 2026, docs/plan-rhythm-of-war.md, docs/diagnosis-rhythm-of-war.md): Rhythm of War, the seventh local
     * regression book (Terry's copy; skips without it, so never on CI). The answer key local/rhythm-of-war/answer-key.tsv
     * = Reed's pairing WITH listening on 8 Dec (audio chapter → section name, empty = audio only; SYNC UNSURE by words per
     * minute or doubted by its opening), checked by ear against the first look and the heard openings. Not all of it is
     * right: [RW_WRONG_PAIRING] and [RW_WRONGLY_UNSURE] are the known misses (the diagnosis). Every other audio chapter must
     * stay exactly as in the key (never worse); the known misses may change (a fix makes them right, then the key and the
     * two sets are updated). Key written with REED_RW1_WRITE_KEY=1. Also writes local/rhythm-of-war/rw1-pairing.tsv.
     */
    @Test
    fun rhythmOfWarPairsAsTheAnswerKey() {
        val book = load("rhythm-of-war") ?: return
        assumeTrue(book.audio.size == 136, "the exported Rhythm of War copy (136 markers)")
        val verdicts = verdicts("rhythm-of-war", book) ?: return
        val words = book.text.map { it.words }
        val without = ChapterMatcher.match(book.audio, book.text).map { it.textIndex }
        val with = ChapterMatcher.match(book.audio, book.text, verdicts).map { it.textIndex }
        val rows = book.audio.indices.map { i ->
            val j = with[i]
            val check = j?.let { SectionCheck.check(words[it], book.audio[i].endMs - book.audio[i].startMs) }
            val doubted = j != null && !verdicts[i].agreesWith(j, words)
            Triple(j, check, doubted)
        }
        val dir = File(root, "local/rhythm-of-war").apply { mkdirs() }
        File(dir, "rw1-pairing.tsv").writeText(buildString {
            append("audio\tstart_ms\tend_ms\twithout_listening\twith_listening\twords\twpm\twpm_unsure\tdoubted\tverdict\tbest\tbest_score\tsecond\tsecond_score\n")
            book.audio.forEachIndexed { i, a ->
                val (j, c, d) = rows[i]
                val v = verdicts[i]
                append("${i + 1}\t${a.startMs}\t${a.endMs}\t${without[i] ?: ""}\t${j ?: ""}\t${j?.let(words::get) ?: ""}\t${c?.let { "%.0f".format(it.wpm) } ?: ""}\t" +
                    "${c?.unsure ?: ""}\t$d\t${v.kind}\t${v.best ?: ""}\t${"%.2f".format(v.bestScore)}\t${v.second ?: ""}\t${"%.2f".format(v.secondScore)}\n")
            }
        })
        // by section NAME (BOOK TEXT-ish: local file only), so a fix that splits sections (new indexes) is still compared
        val result = rows.map { (j, c, d) -> j?.let { book.names[it] }.orEmpty() to ((c?.unsure ?: false) || d) }
        println("rhythm-of-war: verdicts " + verdicts.groupingBy { it.kind }.eachCount())
        println("rhythm-of-war: listening changed ${with.indices.count { with[it] != without[it] }} pairings; audio only ${with.count { it == null }}; " +
            "unsure by pace ${rows.count { it.second?.unsure == true }}; doubted ${rows.count { it.third }}; " +
            "verdicts agree ${book.audio.indices.count { verdicts[it].agreesWith(with[it], words) }} of ${book.audio.size}")
        val key = File(dir, "answer-key.tsv")
        if (System.getenv("REED_RW1_WRITE_KEY") == "1")
            key.writeText("audio\tsection\tunsure\n" + result.mapIndexed { i, (s, u) -> "${i + 1}\t$s\t$u" }.joinToString("\n") + "\n")
        assumeTrue(key.exists(), "no answer key yet (REED_RW1_WRITE_KEY=1)")
        val expected = key.readLines().drop(1).filter { it.isNotBlank() }.map { it.split("\t") }.map { it[1] to it[2].toBoolean() }
        assertEquals(expected.size, result.size, "audio chapters")
        val worse = expected.indices.mapNotNull { i ->
            val n = i + 1
            val (s, u) = result[i]
            when {
                n !in RW_WRONG_PAIRING && s != expected[i].first -> "audio $n: paired differently from the key"
                n !in RW_WRONG_PAIRING && n !in RW_WRONGLY_UNSURE && u != expected[i].second -> "audio $n: unsure $u, key ${expected[i].second}"
                else -> null
            }
        }
        val pairedRight = expected.size - RW_WRONG_PAIRING.size
        println("rhythm-of-war: $pairedRight of ${expected.size} audio chapters paired right as in the key, " +
            "${pairedRight - RW_WRONGLY_UNSURE.size} of them with the right sync status; known misses: pairing " +
            "${RW_WRONG_PAIRING.size}, wrongly unsure ${RW_WRONGLY_UNSURE.size}; now different from the key: ${worse.size}")
        assertEquals(emptyList<String>(), worse, "Rhythm of War: every right audio chapter as in the answer key")
    }

    /**
     * RW5 study (numbers only, REED_RW5_STUDY=1): for every book's audio chapters, how much of a section's first
     * [STUDY_N] words is found, in order, anywhere in the whole heard opening (all of [OpeningCheck.HEAR_MS], not only the
     * 45 s window). Printed for the right pairing and, where one is known, a wrong one (Razorblade without listening,
     * one chapter late), so a rule "the paired section's opening is heard later" can be judged on both.
     */
    @Test
    fun rw5LaterOpeningStudy() {
        assumeTrue(System.getenv("REED_RW5_STUDY") == "1", "only on request")
        val out = StringBuilder()
        fun later(name: String, i: Int, section: Int?, book: Book): Double? {
            section ?: return null
            val heard = heardAll(name)[i]
            val opening = book.sections[section].tokens.take(STUDY_N)
            if (opening.isEmpty()) return null
            return OpeningCheck.score(opening, heard)
        }
        for (name in listOf("jekyll", "cotw", "carol", "pp", "dawnshard", "razorblade", "rhythm-of-war")) {
            val book = load(name) ?: continue
            val verdicts = verdicts(name, book) ?: continue
            val words = book.text.map { it.words }
            val right = when (name) {
                "razorblade" -> (1..47).map { n -> if (n == 1 || n == 47) null else n + 3 }
                "rhythm-of-war" -> ChapterMatcher.match(book.audio, book.text, verdicts).map { it.textIndex }
                else -> book.truth
            }
            val wrong = ChapterMatcher.match(book.audio, book.text).map { it.textIndex }
            for (i in book.audio.indices) {
                val r = later(name, i, right[i], book)
                val w = if (wrong[i] != right[i]) later(name, i, wrong[i], book) else null
                val agrees = right[i] == null || verdicts[i].agreesWith(right[i], words)
                if (!agrees || w != null || (r != null && r < 0.6))
                    out.append("$name\t${i + 1}\tagrees $agrees\t${verdicts[i].kind}\tright later %s\twrong later %s\n".format(
                        r?.let { "%.2f".format(it) } ?: "-", w?.let { "%.2f".format(it) } ?: "-"))
            }
            // wrong on purpose: each rightly paired chapter against the sections just before and after its own
            val shifted = book.audio.indices.flatMap { i ->
                val j = right[i] ?: return@flatMap emptyList()
                listOf(j - 1, j + 1).filter { it in book.sections.indices }.mapNotNull { later(name, i, it, book) }
            }.sorted()
            out.append("$name: shifted pairings ${shifted.size}, later score ≥ 0.6: ${shifted.count { it >= 0.6 }}, ≥ 0.5: " +
                "${shifted.count { it >= 0.5 }}, top five ${shifted.takeLast(5).joinToString { "%.2f".format(it) }}\n")
            val rs = book.audio.indices.mapNotNull { later(name, it, right[it], book) }
            out.append("$name: right pairings ${rs.size}, later score min %.2f, below 0.5: ${rs.count { it < 0.5 }}\n".format(rs.minOrNull() ?: 0.0))
        }
        println(out)
        File(root, "local/rhythm-of-war/rw5-later-study.txt").writeText(out.toString())
    }

    /** Every heard word of each opening (the whole [OpeningCheck.HEAR_MS]), through [OpeningCheck.tokens]. */
    private fun heardAll(name: String): List<List<String>> = File(local, "$name-heard.tsv").readLines().drop(1).map { line ->
        line.split("\t").getOrElse(1) { "" }.split(" ").filter { "@" in it }.flatMap { OpeningCheck.tokens(it.substringBefore("@")) }
    }

    private companion object {
        const val STUDY_N = 30

        /**
         * Rhythm of War's known pairing misses (docs/diagnosis-rhythm-of-war.md): track 136 (closing credits) is paired
         * with About the Author. (Until RW4 also the interlude tracks 23–25, 50–52, 82–84, 110–112: each group of three
         * interludes was ONE section; their headings are pictures. RW4 made each interlude its own section; key rewritten.)
         */
        val RW_WRONG_PAIRING = setOf(136)

        /**
         * Paired right but SYNC UNSURE (doubted by the listening check): 26 and 85 (the narrator first reads a Part page
         * whose words are pictures), and since RW4 82 (I-7: first the group's title page and a sketchbook page, both
         * pictures; the same kind, left for RW5). (Until RW4 also 18: its chapter title ends in "Music", then a word on the
         * matcher's audio-only list.)
         */
        val RW_WRONGLY_UNSURE = setOf(26, 82, 85)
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
