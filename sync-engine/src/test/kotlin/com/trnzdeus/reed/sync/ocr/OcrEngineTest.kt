package com.trnzdeus.reed.sync.ocr

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Step 52: the Kotlin PaddleOCR pipeline ([PaddleOcr]) on Experiment 3's TEST 51 pictures must give Experiment 3's score
 * for engine B (97.3 on the emulator, 97.4 on the Mac; docs/experiment-3-ocr.md). Scored exactly as
 * tools/experiment-3/score.py: 100 − mean CER (%) over the text pictures, handwriting (p02a–c) and the clipping (p03)
 * counting double; the picture with no text must give none. Needs testdata/ocr-51 and the models; skipped without them (CI).
 */
class OcrEngineTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val dir = File(root, "testdata/ocr-51")

    @Test
    fun test51ScoreMatchesExperiment3() {
        val keyFile = File(dir, "key.json")
        val models = if (keyFile.exists()) OrtOcrModels.find(root) else null
        if (models == null) println("OcrEngineTest: testdata/ocr-51 or the OCR models missing, skipped")
        assumeTrue(models != null, "testdata/ocr-51 or the OCR models missing")
        @Suppress("UNCHECKED_CAST")
        val pictures = (Json.parse(keyFile.readText()) as Map<String, Any?>)["pictures"] as List<Map<String, Any?>>
        models!!.use { m ->
            val ocr = PaddleOcr(m)
            val first = readArgb(File(dir, "pictures/" + pictures[0]["file"]))
            ocr.read(first.first, first.second, first.third) // warm-up (onnxruntime's first run), not timed
            var num = 0.0
            var den = 0.0
            val times = mutableListOf<Double>()
            println("pic   CER%    ms  lines  hasText")
            for (p in pictures) {
                val id = p["id"] as String
                val (px, w, h) = readArgb(File(dir, "pictures/" + p["file"]))
                val t0 = System.nanoTime()
                val lines = ocr.read(px, w, h)
                val ms = (System.nanoTime() - t0) / 1e6
                times += ms
                val t1 = System.nanoTime()
                val has = ocr.hasText(px, w, h)
                val checkMs = (System.nanoTime() - t1) / 1e6
                @Suppress("UNCHECKED_CAST")
                val keyLines = p["lines"] as List<Map<String, Any?>>
                val ref = tidy(keyLines.joinToString(" ") { it["text"] as String })
                val hyp = tidy(lines.joinToString(" ") { it.text })
                if (ref.isEmpty()) {
                    println("%-5s    –  %5.0f  %5d  %s (check %.0f ms)  false text: %d chars %s".format(id, ms, lines.size, has, checkMs, hyp.length, hyp.take(30)))
                    assertEquals("", hyp, "$id has no text")
                    // the cheap check may still say yes here (the detector sees the fence; the recogniser then drops it):
                    // it only saves the full read on pictures the detector finds empty
                    continue
                }
                val cer = minOf(1.0, levenshtein(hyp, ref).toDouble() / ref.length)
                val wgt = if (id in DOUBLE) 2 else 1
                num += wgt * cer * 100
                den += wgt
                println("%-5s %5.1f %5.0f  %5d  %s (check %.0f ms)".format(id, cer * 100, ms, lines.size, has, checkMs))
                if (cer > 0) {
                    println("      got:  $hyp\n      want: $ref")
                    for (l in lines) println("        %-24s [%.0f, %.0f, %.0f, %.0f] %.3f".format(l.text, l.box.x0, l.box.y0, l.box.x1, l.box.y1, l.conf))
                }
                assertTrue(has || lines.isEmpty(), "$id: lines found but the cheap check said no text")
            }
            val score = 100 - num / den
            val sorted = times.sorted()
            println("OcrEngineTest: TEST 51 decision score %.2f (Experiment 3: Mac 97.4, emulator 97.3); per picture median %.0f ms, slowest %.0f ms (Mac)"
                .format(score, sorted[sorted.size / 2], sorted.last()))
            assertTrue(score in 96.8..97.9, "score $score, expected 97.3 ± 0.5")
        }
    }

    /** A picture's pixels as Android's Bitmap.getPixels gives them: ARGB, row by row. */
    private fun readArgb(f: File): Triple<IntArray, Int, Int> {
        val img: BufferedImage = ImageIO.read(f)
        val w = img.width
        val h = img.height
        return Triple(img.getRGB(0, 0, w, h, null, 0, w), w, h)
    }

    private companion object {
        val DOUBLE = setOf("p02a", "p02b", "p02c", "p03")
        val SPACES = Regex("(?U)\\s+")
        val DASHES = Regex("[—–‒−]")

        fun tidy(s: String): String {
            val t = s.lowercase().replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
            return SPACES.replace(DASHES.replace(t, "-"), " ").trim()
        }

        fun levenshtein(a: String, b: String): Int {
            var prev = IntArray(b.length + 1) { it }
            var cur = IntArray(b.length + 1)
            for (i in 1..a.length) {
                cur[0] = i
                for (j in 1..b.length) {
                    cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                }
                val t = prev; prev = cur; cur = t
            }
            return prev[b.length]
        }
    }
}

/** A small JSON reader for the answer key (objects → Map, arrays → List, numbers → Double). Tests only. */
internal object Json {
    fun parse(s: String): Any? = Reader(s).run { value().also { ws(); require(i == s.length) { "trailing text at $i" } } }

    private class Reader(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws()
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> { val st = i; while (i < s.length && (s[i] == '-' || s[i] == '+' || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i].isDigit())) i++
                    require(i > st) { "unexpected '$c' at $st" }; s.substring(st, i).toDouble() }
            }
        }
        fun obj(): Map<String, Any?> {
            i++
            val m = LinkedHashMap<String, Any?>()
            ws()
            if (s[i] == '}') { i++; return m }
            while (true) {
                ws(); val k = str(); ws(); require(s[i++] == ':'); m[k] = value(); ws()
                if (s[i++] == '}') return m
            }
        }
        fun arr(): List<Any?> {
            i++
            val l = ArrayList<Any?>()
            ws()
            if (s[i] == ']') { i++; return l }
            while (true) { l += value(); ws(); if (s[i++] == ']') return l }
        }
        fun str(): String {
            require(s[i++] == '"')
            val b = StringBuilder()
            while (true) {
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> when (val e = s[i++]) {
                        'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                        'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> b.append(e)
                    }
                    else -> b.append(c)
                }
            }
        }
    }
}
