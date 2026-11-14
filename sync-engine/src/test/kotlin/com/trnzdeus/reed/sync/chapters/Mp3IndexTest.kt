package com.trnzdeus.reed.sync.chapters

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The MP3 frame index: counted frames, exact times, byte positions to start decoding from. */
class Mp3IndexTest {

    /** One MPEG 1 layer III frame header at [kbps] (44.1 kHz, stereo), filled to its length. */
    private fun frame(kbps: Int, padding: Boolean = false, xing: Boolean = false): ByteArray {
        val index = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320).indexOf(kbps)
        val length = 144 * kbps * 1000 / 44_100 + (if (padding) 1 else 0)
        return ByteArray(length).also {
            it[0] = 0xFF.toByte(); it[1] = 0xFB.toByte(); it[2] = ((index shl 4) or (if (padding) 2 else 0)).toByte(); it[3] = 0x44
            if (xing) "Info".toByteArray().copyInto(it, 4 + 32)
        }
    }

    @Test
    fun aVariableBitrateFileIsCountedFrameByFrame() {
        val id3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 1, 0) + ByteArray(128)
        val rates = List(200) { listOf(64, 128, 96, 320, 112)[it % 5] }
        val frames = rates.mapIndexed { i, r -> frame(r, padding = i % 3 == 0) }
        val bytes = id3 + frame(128, xing = true) + frames.reduce { a, b -> a + b } + "TAG".toByteArray() + ByteArray(125)
        val index = assertNotNull(Mp3Index.build(ByteArraySource(bytes)))
        assertEquals(200, index.frameCount) // the Info frame isn't sound, the tag at the end isn't a frame
        assertEquals(44_100, index.sampleRate)
        assertEquals(1152, index.samplesPerFrame)
        assertEquals(200L * 1152 * 1000 / 44_100, index.durationMs)
        // Frame 76 = the third indexed frame: its offset is right after the tag, the Info frame and 76 frames
        val (k, offset) = index.seekPoint(80)
        assertEquals(76, k)
        assertEquals(id3.size.toLong() + frame(128).size + frames.take(76).sumOf { it.size }, offset)
        assertEquals(76L * 1152 * 1_000_000 / 44_100, index.timeUsOf(76))
        assertEquals(38, index.frameAt(1_000)) // 1 s = 38.3 frames of 1,152 samples
    }

    @Test
    fun theIndexIsSavedAndReadBack() {
        val index = Mp3Index(44_100, 1152, 2, 1000, longArrayOf(0, 12_345, 99_999), Mp3Index.QuietBy.FRAME_SIZE, intArrayOf(100, 250))
        val out = ByteArrayOutputStream().also { index.write(it) }
        val back = assertNotNull(Mp3Index.read(ByteArrayInputStream(out.toByteArray())))
        assertEquals(1000, back.frameCount)
        assertEquals(2, back.channels)
        assertEquals(Mp3Index.QuietBy.FRAME_SIZE, back.quietBy)
        assertEquals(listOf(100, 250), back.quietRuns.toList())
        assertEquals(listOf(0L, 12_345, 99_999), back.offsets.toList())
        assertEquals(null, Mp3Index.read(ByteArrayInputStream(ByteArray(8))))
    }

    /**
     * One MPEG 2 layer III frame (22,050 Hz mono, 64 kbit/s, as LibriVox's files) with this side information: its
     * sound-data length (part2_3_length) and global gain.
     */
    private fun mpeg2Frame(dataBits: Int, gain: Int): ByteArray {
        val length = 576 / 8 * 64_000 / 22_050
        return ByteArray(length).also {
            it[0] = 0xFF.toByte(); it[1] = 0xF3.toByte(); it[2] = 0x80.toByte(); it[3] = 0xC0.toByte()
            // side info: main_data_begin 8, private 1, part2_3_length 12, big_values 9, global_gain 8
            var bit = 4 * 8 + 9
            fun put(value: Int, n: Int) { for (k in n - 1 downTo 0) { if ((value shr k) and 1 == 1) it[bit shr 3] = (it[bit shr 3].toInt() or (0x80 shr (bit and 7))).toByte(); bit++ } }
            put(dataBits, 12); put(if (dataBits == 0) 0 else 100, 9); put(gain, 8)
        }
    }

    /** Step 39c: digital silence in a constant-bitrate MPEG 2 file has no sound data, though LAME writes the top gain. */
    @Test
    fun digitalSilenceIsQuietWhateverItsGainSays() {
        val out = ByteArrayOutputStream()
        val speech = { n: Int -> repeat(n) { k -> out.write(mpeg2Frame(800 + k % 50, 155 + k % 10)) } }
        speech(800) // ~21 s
        repeat(250) { out.write(mpeg2Frame(0, 210)) } // 6.5 s of digital silence
        speech(800)
        val bytes = out.toByteArray()
        val index = assertNotNull(Mp3Index.build(ByteArraySource(bytes)))
        assertEquals(Mp3Index.QuietBy.GAIN, index.quietBy)
        val runs = index.quietRunsMs()
        assertEquals(1, runs.size, "$runs")
        val frameMs = 576 * 1000.0 / 22_050
        assertTrue(abs(runs[0].first - 800 * frameMs) < 60 && abs(runs[0].last - 1050 * frameMs) < 60, "${runs[0]}")
    }

    @Test
    fun theRealTestMp3MatchesFfprobesLength() {
        // Step 39's test file (the owner's audio, testdata/, git-ignored): skipped when it isn't there
        val file = File(System.getProperty("user.dir")).parentFile.resolve("testdata/dawnshard-mp3-test.mp3")
        if (!file.exists()) return
        val began = System.nanoTime()
        val index = assertNotNull(FileSource(file).use { Mp3Index.build(it) })
        val ms = (System.nanoTime() - began) / 1_000_000
        println("Indexed ${index.frameCount} frames (${index.durationMs / 1000.0} s) of ${file.length() / 1_000_000} MB in $ms ms")
        assertTrue(abs(index.durationMs - 25_546_686) < 60, "length ${index.durationMs} ms")
        silenceMapFindsTheBreaks(index, "VBR")
        val cbr = File(System.getProperty("user.dir")).parentFile.resolve("testdata/dawnshard-cbr-test.mp3")
        if (cbr.exists()) {
            val t = System.nanoTime()
            val c = assertNotNull(FileSource(cbr).use { Mp3Index.build(it) })
            println("CBR indexed in ${(System.nanoTime() - t) / 1_000_000} ms")
            silenceMapFindsTheBreaks(c, "CBR")
        }
        // Step 39c: the second book, joined into one constant-bitrate MPEG 2 file (testdata/, made from public-domain files)
        val jekyll = File(System.getProperty("user.dir")).parentFile.resolve("testdata/jekyll-one-test.mp3")
        if (jekyll.exists()) {
            val j = assertNotNull(FileSource(jekyll).use { Mp3Index.build(it) })
            // ffmpeg drops the encoder delay and end padding (1,105 + ~400 samples at 22,050 Hz); counted frames include them
            assertTrue(abs(j.durationMs - 10_192_835) < 120, "length ${j.durationMs} ms")
            println("Jekyll silence map (${j.quietBy}): ${j.quietRunsMs().size} quiet runs, ${j.quietRunsMs().count { it.last - it.first >= 3_000 }} ≥ 3 s")
        }
    }

    /** How many of the M4B's chapter breaks (testdata/dawnshard-m4b-chapters.json) a quiet run ≥ 2 s covers. */
    private fun silenceMapFindsTheBreaks(index: Mp3Index, label: String) {
        val key = File(System.getProperty("user.dir")).parentFile.resolve("testdata/dawnshard-m4b-chapters.json")
        if (!key.exists()) return
        val marks = Regex(""""start_time":\s*"([0-9.]+)"""").findAll(key.readText()).map { (it.groupValues[1].toDouble() * 1000).toLong() }.drop(1).toList()
        val runs = index.quietRunsMs()
        val long = runs.filter { it.last - it.first >= 2_000 }
        val covered = marks.count { m -> long.any { m in (it.first - 1_000)..(it.last + 2_000) } }
        val ends = marks.mapNotNull { m -> long.firstOrNull { m in (it.first - 1_000)..(it.last + 2_000) }?.let { it.last - m } }
        println("$label silence map (${index.quietBy}): ${runs.size} quiet runs, ${long.size} ≥ 2 s, ${long.count { it.last - it.first >= 3_000 }} ≥ 3 s; " +
            "covers $covered of ${marks.size} breaks; run end − marker: median ${ends.sorted().getOrNull(ends.size / 2)} ms")
    }
}
