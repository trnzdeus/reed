package com.trnzdeus.reed.sync.pictures

import com.trnzdeus.reed.sync.words.Scores
import com.trnzdeus.reed.sync.words.Tokens
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Step 52: the Kotlin rule against Experiment 3's Python rule (decide.py v3.1), on the SAME speech-model scores.
 *
 * Fixtures (git-ignored, testdata/ocr-51/fixtures-52/) are dumped by the frozen Python code itself, wrapped at run time
 * by the Step 52 helper script (see the report / docs: `dump_fixtures.py test51 | real | exam`): per decision window the
 * scores (`<name>.lp`, float32, frames × vocab), the items, Python's decisions and, for TEST 51, the answer key.
 *  - t51-clean-*, t51-messy-*: TEST 51's 13 chapters, each copy (Experiment 3: 103/103 lines right, 0 unread placed);
 *  - real-*: the four public-domain real books' picture windows (real_decide.py; Python placed 4 of 150, all heard);
 *  - exam-*: Just So Stories, Step 52's sealed exam (exam52.py; Python placed 0 of 70).
 * Every line must get the same read / not read, the same heard words and similarity, and word frames within 1 frame.
 * Skips itself when the fixtures are missing (CI, cloud sessions).
 */
class PictureLineRuleTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val dir = File(root, "testdata/ocr-51/fixtures-52")

    private fun unhex(s: String) = if (s == "-") "" else String(s.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), Charsets.UTF_8)

    private fun frames(s: String): Map<Int, Int> =
        if (s == "-") emptyMap() else s.split(",").associate { p -> p.split(":").let { it[0].toInt() to it[1].toInt() } }

    private class Expected(val used: Boolean, val read: Boolean, val sim: Double?, val heard: String?, val words: Map<Int, Int>)
    private class Key(val id: String, val read: Boolean, val cover: List<Int>)

    private class Totals {
        var windows = 0; var lines = 0; var mismatches = 0; var placed = 0; var framesOff = 0
        var keyLines = 0; var keyRight = 0; var unreadPlaced = 0; var extraPlaced = 0
    }

    private fun compare(name: String, tokens: Tokens, t: Totals) {
        val meta = File(dir, "$name.txt").readLines().map { it.split("\t") }
        val nFrames = meta.first { it[0] == "frames" }[1].toInt()
        val vocab = meta.first { it[0] == "vocab" }[1].toInt()
        val textOptional = meta.first { it[0] == "text_optional" }[1] == "1"
        val bytes = File(dir, "$name.lp").readBytes()
        assertEquals(nFrames * vocab * 4, bytes.size, "$name: scores size")
        val lp = FloatArray(nFrames * vocab)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(lp)
        val items = ArrayList<PictureLineRule.Item>()
        val expectText = HashMap<Int, Map<Int, Int>>()
        val expectLine = HashMap<Pair<Int, Int>, Expected>()
        val keys = HashMap<Int, MutableList<Key>>()
        var i = 0
        while (i < meta.size) {
            val r = meta[i]
            when (r[0]) {
                "text" -> items += PictureLineRule.Item.Text(unhex(r[1]).split(" ").filter { it.isNotEmpty() })
                "picture" -> {
                    val n = r[2].toInt()
                    items += PictureLineRule.Item.Picture(r[1].toInt(), (1..n).map { unhex(meta[i + it][1]) })
                    i += n
                }
                "expect_text" -> expectText[r[1].toInt()] = frames(r[2])
                "expect_line" -> expectLine[r[1].toInt() to r[2].toInt()] = Expected(r[3] == "1", r[4] == "1",
                    r[5].takeIf { it != "-" }?.toDouble(), if (r[6] == "-") null else unhex(r[6]), frames(r[7]))
                "key" -> keys.getOrPut(r[1].toInt()) { ArrayList() } += Key(r[2], r[3] == "1",
                    if (r[4] == "-") emptyList() else r[4].split(",").map { it.toInt() })
            }
            i++
        }
        val d = PictureLineRule.decide(Scores(nFrames, vocab, lp), tokens, items, textOptional)
        t.windows++

        fun near(a: Map<Int, Int>, b: Map<Int, Int>, what: String): Boolean {
            if (a.keys != b.keys) { println("  $name $what: words ${a.keys} vs Python ${b.keys}"); return false }
            val off = a.keys.maxOfOrNull { abs(a.getValue(it) - b.getValue(it)) } ?: 0
            if (off > 0) t.framesOff++
            if (off > 1) println("  $name $what: frames off by $off")
            return off <= 1
        }
        for ((ii, want) in expectText) if (!near(d.text[ii] ?: emptyMap(), want, "text item $ii")) t.mismatches++
        for ((ii, it) in items.withIndex()) {
            if (it !is PictureLineRule.Item.Picture) continue
            val mine = d.pictures.getValue(it.id)
            assertEquals(it.lines.size, mine.size, "$name: lines of picture $ii")
            for ((ci, o) in mine.withIndex()) {
                val want = expectLine.getValue(ii to ci)
                t.lines++
                if (o.read) t.placed++
                val same = o.used == want.used && o.read == want.read && o.heard == want.heard &&
                    (o.sim == null) == (want.sim == null) && (o.sim == null || abs(o.sim - want.sim!!) < 1e-9) &&
                    near(o.wordFrames, want.words, "line $ii.$ci")
                if (!same) {
                    t.mismatches++
                    println("  MISMATCH $name line $ii.$ci ${o.text.take(40).trim()}: Kotlin used ${o.used} read ${o.read} " +
                        "sim ${o.sim} heard '${o.heard}' / Python used ${want.used} read ${want.read} sim ${want.sim} heard '${want.heard}'")
                }
            }
            // TEST 51's answer key, scored as proof.py does: a key line is placed when any OCR line covering it is read
            val kl = keys[ii] ?: continue
            for (k in kl) {
                val placed = k.cover.any { mine[it].read }
                t.keyLines++
                if (placed == k.read) t.keyRight++
                if (placed && !k.read) t.unreadPlaced++
            }
            val covered = kl.flatMap { it.cover }.toSet()
            t.extraPlaced += mine.indices.count { mine[it].read && it !in covered }
        }
    }

    private fun run(prefix: String, label: String, required: Boolean): Totals? {
        val names = dir.listFiles { f -> f.name.startsWith(prefix) && f.name.endsWith(".txt") }?.map { it.name.removeSuffix(".txt") }?.sorted()
        if (names.isNullOrEmpty() || !File(dir, "tokens.txt").exists()) {
            println("PictureLineRuleTest: no $label fixtures in $dir (made on the Mac by the Step 52 dump script)${if (required) "" else ", skipped"}")
            return null
        }
        val tokens = Tokens.parse(File(dir, "tokens.txt").readText())
        val t = Totals()
        for (n in names) compare(n, tokens, t)
        println("PictureLineRuleTest $label: ${t.windows} windows, ${t.lines} lines compared with Python, ${t.mismatches} mismatches, " +
            "${t.placed} placed, ${t.framesOff} items with a frame off by 1" +
            if (t.keyLines > 0) "; vs the key: ${t.keyRight}/${t.keyLines} right, ${t.unreadPlaced} unread placed, " +
                "${t.extraPlaced} OCR lines matching no key line placed" else "")
        assertEquals(0, t.mismatches, "$label: decisions differ from Python")
        return t
    }

    @Test
    fun test51SameAsPython() {
        for (copy in listOf("clean", "messy")) {
            val t = run("t51-$copy-", "TEST 51 $copy", true) ?: return
            assertEquals(0, t.unreadPlaced + t.extraPlaced, "TEST 51 $copy: unread lines placed")
            assertTrue(t.keyRight * 10 >= t.keyLines * 9, "TEST 51 $copy: ≥ 90% of lines decided right")
        }
    }

    @Test
    fun realBooksSameAsPython() {
        run("real-", "real books (Jekyll, Carol, Call of the Wild, P&P)", false)
    }

    @Test
    fun examBookSameAsPython() {
        val t = run("exam-", "Just So Stories (Step 52 exam)", false) ?: return
        assertEquals(0, t.placed, "the exam placed none of its lines")
    }
}
