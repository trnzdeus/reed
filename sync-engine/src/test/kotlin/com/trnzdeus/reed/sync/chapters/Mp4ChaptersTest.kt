package com.trnzdeus.reed.sync.chapters

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Builds small made-up MP4 files (only the boxes the chapter reader looks at), so no real audiobook is needed. */
private object FakeMp4 {

    fun box(type: String, vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArray(0)) { acc, p -> acc + p }
        return ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray(Charsets.ISO_8859_1)).put(body).array()
    }

    fun ints(vararg values: Int): ByteArray = ByteBuffer.allocate(4 * values.size).apply { values.forEach { putInt(it) } }.array()
    fun longs(vararg values: Long): ByteArray = ByteBuffer.allocate(8 * values.size).apply { values.forEach { putLong(it) } }.array()

    /** mvhd/mdhd version 0: flags, created, modified, timescale, duration. */
    fun header(type: String, timescale: Int, duration: Int) = box(type, ints(0, 0, 0, timescale, duration), ByteArray(80))
    fun tkhd(id: Int) = box("tkhd", ints(0, 0, 0, id, 0, 0), ByteArray(60))
    fun hdlr(kind: String) = box("hdlr", ints(0, 0), kind.toByteArray(), ByteArray(12))

    fun textSample(title: String): ByteArray {
        val text = title.toByteArray(Charsets.UTF_8)
        return ByteBuffer.allocate(2 + text.size).putShort(text.size.toShort()).put(text).array()
    }

    /**
     * A file laid out like Dawnshard: ftyp, then mdat (sound + the chapter titles), then moov with a sound track that points
     * to a text chapter track. [starts] are chapter starts in seconds; [durationS] the file's length.
     */
    fun withChapterTrack(titles: List<String>, starts: List<Int>, durationS: Int, use64BitOffsets: Boolean = false): ByteArray {
        val ftyp = box("ftyp", "M4B ".toByteArray(), ints(0), "M4B isom".toByteArray())
        val sound = ByteArray(1000) { 7 } // pretend audio
        val samples = titles.map(::textSample)
        val mdat = box("mdat", sound, *samples.toTypedArray())
        val firstSample = ftyp.size + 8 + sound.size.toLong()
        val timescale = 1000
        // stts: one entry per chapter (count 1, duration until the next start)
        val deltas = starts.indices.map { i -> ((starts.getOrNull(i + 1) ?: durationS) - starts[i]) * timescale }
        val stts = box("stts", ints(0, deltas.size), ints(*deltas.flatMap { listOf(1, it) }.toIntArray()))
        val stsz = box("stsz", ints(0, 0, samples.size), ints(*samples.map { it.size }.toIntArray()))
        val stsc = box("stsc", ints(0, 1, 1, samples.size, 1)) // one chunk holding all samples
        val offsets = if (use64BitOffsets) box("co64", ints(0, 1), longs(firstSample)) else box("stco", ints(0, 1, firstSample.toInt()))
        val textTrack = box(
            "trak", tkhd(2),
            box("mdia", header("mdhd", timescale, durationS * timescale), hdlr("text"),
                box("minf", box("stbl", stts, stsz, stsc, offsets))),
        )
        val soundTrack = box(
            "trak", tkhd(1), box("tref", box("chap", ints(2))),
            box("mdia", header("mdhd", 44100, durationS * 44100), hdlr("soun"), box("minf", box("stbl"))),
        )
        val moov = box("moov", header("mvhd", 600, durationS * 600), soundTrack, textTrack)
        return ByteArrayOutputStream().apply { write(ftyp); write(mdat); write(moov) }.toByteArray()
    }

    /** A file with a Nero chapter list (moov/udta/chpl), version 1. Starts in seconds. */
    fun withNeroList(titles: List<String>, starts: List<Int>, durationS: Int): ByteArray {
        val entries = titles.zip(starts).fold(ByteArray(0)) { acc, (title, start) ->
            val t = title.toByteArray()
            acc + longs(start * 10_000_000L) + byteArrayOf(t.size.toByte()) + t
        }
        val chpl = box("chpl", byteArrayOf(1, 0, 0, 0), ints(0), byteArrayOf(titles.size.toByte()), entries)
        val moov = box("moov", header("mvhd", 1000, durationS * 1000), box("udta", chpl))
        return box("ftyp", "M4A ".toByteArray()) + box("mdat", ByteArray(500)) + moov
    }
}

class Mp4ChaptersTest {

    @Test
    fun readsAChapterTrackLikeDawnshards() {
        val file = FakeMp4.withChapterTrack(listOf("Opening Credits", "Prologue", "1", "End Credits"), listOf(0, 16, 251, 600), durationS = 650)
        val chapters = Mp4Chapters.read(ByteArraySource(file))
        assertEquals(
            listOf(
                AudioChapter("Opening Credits", 0, 16_000),
                AudioChapter("Prologue", 16_000, 251_000),
                AudioChapter("1", 251_000, 600_000),
                AudioChapter("End Credits", 600_000, 650_000),
            ),
            chapters,
        )
    }

    @Test
    fun readsSixtyFourBitOffsets() {
        val file = FakeMp4.withChapterTrack(listOf("One", "Two"), listOf(0, 30), durationS = 60, use64BitOffsets = true)
        assertEquals(listOf("One", "Two"), Mp4Chapters.read(ByteArraySource(file)).map { it.title })
    }

    @Test
    fun readsANeroChapterList() {
        val file = FakeMp4.withNeroList(listOf("Intro", "Chapter 1", "Chapter 2"), listOf(0, 20, 300), durationS = 900)
        assertEquals(
            listOf(AudioChapter("Intro", 0, 20_000), AudioChapter("Chapter 1", 20_000, 300_000), AudioChapter("Chapter 2", 300_000, 900_000)),
            Mp4Chapters.read(ByteArraySource(file)),
        )
    }

    @Test
    fun aFileWithoutMarkersOrABrokenFileGivesNoChapters() {
        val plain = FakeMp4.box("ftyp", "M4A ".toByteArray()) + FakeMp4.box("moov", FakeMp4.header("mvhd", 1000, 5000))
        assertTrue(Mp4Chapters.read(ByteArraySource(plain)).isEmpty())
        assertTrue(Mp4Chapters.read(ByteArraySource(ByteArray(3000) { 0x55 })).isEmpty())
        val cut = FakeMp4.withChapterTrack(listOf("A", "B"), listOf(0, 10), 20).let { it.copyOf(it.size - 40) }
        assertTrue(Mp4Chapters.read(ByteArraySource(cut)).isEmpty())
    }
}
