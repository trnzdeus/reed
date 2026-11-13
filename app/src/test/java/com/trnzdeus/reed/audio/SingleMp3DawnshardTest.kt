package com.trnzdeus.reed.audio

import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.sync.chapters.SingleFileChapters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Step 39 on real material (the owner's Dawnshard, in testdata/, git-ignored, never committed): the chapter finder for
 * one MP3 without markers, run exactly as the app runs it (the chapter opened first, then the rest in the queue's
 * order), on loudness measured from the test MP3 on the Mac (tools/mp3-loudness.py), against the M4B's 26 markers.
 * Skips itself when the files aren't there (CI).
 */
class SingleMp3DawnshardTest {
    private val dir = File(System.getProperty("user.dir")).parentFile.resolve("testdata")
    private val epub = dir.resolve("dawnshard-mp3-test.epub")
    private val key = dir.resolve("dawnshard-m4b-chapters.json")

    private fun markers(): List<Pair<String, Long>> = Regex(""""start_time":\s*"([0-9.]+)".*?"title":\s*"([^"]*)"""", RegexOption.DOT_MATCHES_ALL)
        .findAll(key.readText()).map { it.groupValues[2] to (it.groupValues[1].toDouble() * 1000).toLong() }.toList()

    private fun loudness(frames: File): FloatArray {
        val bytes = frames.readBytes()
        val out = FloatArray(bytes.size / 4)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
        return out
    }

    /** Step 39: listening to windows of decoded audio only (no silence map). */
    @Test
    fun allChaptersFoundWithinOneSecondOfTheM4bMarkers() = findAll(dir.resolve("dawnshard-mp3.f32"), null, "VBR, windows only")

    /** Step 39b: the VBR file's silence map (frame sizes) first, each candidate confirmed with a few seconds. */
    @Test
    fun withTheSilenceMapVbr() = findAll(dir.resolve("dawnshard-mp3.f32"), dir.resolve("dawnshard-mp3-test.mp3"), "VBR, silence map")

    /** Step 39b: the constant-bitrate copy's silence map (global gain) first. */
    @Test
    fun withTheSilenceMapCbr() = findAll(dir.resolve("dawnshard-cbr.f32"), dir.resolve("dawnshard-cbr-test.mp3"), "CBR, silence map")

    private fun findAll(frames: File, mp3: File?, label: String) {
        assumeTrue("needs testdata/ (the owner's files)", epub.exists() && frames.exists() && key.exists() && (mp3 == null || mp3.exists()))
        println("== $label")
        val (sections, title) = EpubFile.open(epub).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) to it.metadata().title }
        val narrated = SingleFileChapters.narrated(sections.map { it.section }, title)
        val loud = loudness(frames)
        val totalMs = loud.size * 10L
        val quiet = mp3?.let { f -> com.trnzdeus.reed.sync.chapters.FileSource(f).use { com.trnzdeus.reed.sync.chapters.Mp3Index.build(it)!! }.quietRunsMs() }.orEmpty()
        val search = SingleFileChapters.Search(narrated.map { sections[it].section.words }, totalMs, quiet = quiet)
        println("Narrated: " + narrated.joinToString { sections[it].entry.title })

        // As in the app: open audio chapter 13 first (its start and end), then the next, then every other in order
        val n = narrated.size
        val order = (listOf(13, 14) + (0..n + 1)).distinct()
        var decodedMs = 0L
        var opened = 0L
        for ((k, chapter) in order.withIndex()) for (b in search.boundariesFor(chapter)) {
            if (b in search.found) continue
            val f = kotlinx.coroutines.runBlocking { search.find(b) { w ->
                val from = (w.first / 10).toInt()
                loud.copyOfRange(from, (w.last / 10).toInt().coerceAtMost(loud.size))
            } }
            decodedMs += f.listenedMs
            if (k == 0) opened += f.listenedMs
            println("boundary $b: guess ${f.plan.guessMs / 1000.0} s ± ${f.plan.sigmaMs / 1000} s, ${f.stage} ${f.plan.window.first / 1000}–${f.plan.window.last / 1000} s → " +
                (f.pause?.let { "${it.startMs / 1000.0} s (pause ${it.pauseMs} ms)" } ?: "NO BREAK, guess kept") + ", listened ${f.listenedMs / 1000} s")
        }
        println("The chapter opened first: ${opened / 1000} s of audio listened to")
        // Compare with the M4B: markers 1…25 are boundaries 0…24 (marker 0 is the opening credits at 0:00)
        val marks = markers()
        assertEquals(26, marks.size)
        val found = search.all()
        assertEquals(marks.size - 1, found.size)
        val errors = found.indices.map { i -> found[i] - marks[i + 1].second }
        errors.forEachIndexed { i, e -> println("%-18s marker %10.3f s  found %10.3f s  error %+6d ms".format(marks[i + 1].first, marks[i + 1].second / 1000.0, found[i] / 1000.0, e)) }
        val sorted = errors.map { abs(it) }.sorted()
        println("Median error ${sorted[sorted.size / 2]} ms, worst ${sorted.last()} ms; audio listened to: ${decodedMs / 60_000} min of ${totalMs / 60_000}")
        // Within 1 s of the marker; or, where the publisher put a marker in the middle of the silence (Dedication), at
        // least inside that same silence: nothing is heard between the marker and the start found
        val threshold = com.trnzdeus.reed.sync.align.Pauses.threshold(loud)
        errors.forEachIndexed { i, e ->
            val a = (minOf(found[i], marks[i + 1].second) / 10).toInt()
            val b = (maxOf(found[i], marks[i + 1].second) / 10).toInt()
            val silent = (a until b).all { loud[it] < threshold }
            assertTrue("${marks[i + 1].first}: $e ms off", abs(e) <= 1_000 || silent)
            if (abs(e) > 1_000) println("${marks[i + 1].first}: ${e} ms from the marker, inside the same silence")
        }
    }

    /** Step 39b: the first guesses moved onto the silence map's best candidates (nothing decoded), as right after import. */
    @Test
    fun theFirstGuessesSnappedToTheSilenceMap() {
        for ((label, mp3) in listOf("VBR" to "dawnshard-mp3-test.mp3", "CBR" to "dawnshard-cbr-test.mp3")) {
            val file = dir.resolve(mp3)
            assumeTrue(epub.exists() && file.exists() && key.exists())
            val (sections, title) = EpubFile.open(epub).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) to it.metadata().title }
            val narrated = SingleFileChapters.narrated(sections.map { it.section }, title)
            val index = com.trnzdeus.reed.sync.chapters.FileSource(file).use { com.trnzdeus.reed.sync.chapters.Mp3Index.build(it)!! }
            val search = SingleFileChapters.Search(narrated.map { sections[it].section.words }, index.durationMs, quiet = index.quietRunsMs())
            for (b in 0..narrated.size) search.likelyStart(b)
            val errors = search.all().mapIndexed { i, ms -> abs(ms - markers()[i + 1].second) }
            println("$label first guesses from the silence map: ${errors.count { it <= 1_000 }} of ${errors.size} within 1 s, worst ${errors.max()} ms")
        }
    }
}
