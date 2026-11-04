package com.trnzdeus.reed.sync.chapters

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** Something we can read bytes from at any position: a real file, or bytes made up in a test. */
interface ByteSource {
    val size: Long

    /** Up to [length] bytes starting at [offset] (fewer if the end is reached). */
    fun read(offset: Long, length: Int): ByteArray
}

class ByteArraySource(private val bytes: ByteArray) : ByteSource {
    override val size: Long get() = bytes.size.toLong()
    override fun read(offset: Long, length: Int): ByteArray {
        if (offset < 0 || offset >= bytes.size) return ByteArray(0)
        val end = minOf(bytes.size.toLong(), offset + length).toInt()
        return bytes.copyOfRange(offset.toInt(), end)
    }
}

class FileSource(file: File) : ByteSource, Closeable {
    private val raf = RandomAccessFile(file, "r")
    override val size: Long = raf.length()
    override fun read(offset: Long, length: Int): ByteArray {
        if (offset < 0 || offset >= size) return ByteArray(0)
        val buffer = ByteArray(minOf(length.toLong(), size - offset).toInt())
        raf.seek(offset)
        raf.readFully(buffer)
        return buffer
    }
    override fun close() = raf.close()
}

/**
 * Adapter 1: reads the chapter markers embedded in an MP4-family audio file (M4B, M4A, MP4).
 *
 * An MP4 file is a row of "boxes" (4-letter name + size). The sound itself is in a huge "mdat" box, which we hop over
 * without reading. The "moov" box is the file's index: lengths, and where everything is. Chapters can be stored two ways:
 * - a QuickTime chapter track: a hidden text track (the sound track points to it with "tref/chap"); each text sample is
 *   one chapter title and its time is the chapter's start (Dawnshard uses this);
 * - a Nero chapter list: "moov/udta/chpl" with (start, title) pairs.
 */
object Mp4Chapters {

    /** The file's chapters in its own time (ms), or an empty list if it has none or can't be read. */
    fun read(source: ByteSource): List<AudioChapter> = try {
        // Every MP4-family file starts with an "ftyp" box; anything else (an MP3, say) has no MP4 markers
        require(String(source.read(4, 4), Charsets.ISO_8859_1) == "ftyp")
        val moov = findTopLevel(source, "moov")?.let { (offset, size) ->
            if (size > MAX_MOOV) null else source.read(offset, size.toInt())
        }
        if (moov == null) emptyList() else fromMoov(moov, source)
    } catch (e: Exception) {
        emptyList() // a damaged or unusual file, or it couldn't be read: just "no markers"
    }

    private const val MAX_MOOV = 64L * 1024 * 1024

    /** Offset and size of the body of the first top-level box called [type]. */
    private fun findTopLevel(source: ByteSource, type: String): Pair<Long, Long>? {
        var offset = 0L
        while (offset + 8 <= source.size) {
            val header = ByteBuffer.wrap(source.read(offset, 16).copyOf(16))
            var size = header.int.toLong() and 0xFFFFFFFFL
            val name = boxName(header)
            var headerSize = 8
            if (size == 1L) { size = header.long; headerSize = 16 }
            if (size == 0L) size = source.size - offset
            if (size < headerSize) return null
            if (name == type) return (offset + headerSize) to (size - headerSize)
            offset += size
        }
        return null
    }

    private class Box(val type: String, val body: ByteArray)

    /** The boxes directly inside [data] (from [from], to the end). */
    private fun children(data: ByteArray, from: Int = 0): List<Box> {
        val boxes = mutableListOf<Box>()
        var offset = from
        while (offset + 8 <= data.size) {
            val buffer = ByteBuffer.wrap(data, offset, data.size - offset)
            var size = buffer.int.toLong() and 0xFFFFFFFFL
            val name = boxName(buffer)
            var headerSize = 8
            if (size == 1L) { size = buffer.long; headerSize = 16 }
            if (size == 0L) size = (data.size - offset).toLong()
            if (size < headerSize || offset + size > data.size) break
            boxes += Box(name, data.copyOfRange(offset + headerSize, (offset + size).toInt()))
            offset += size.toInt()
        }
        return boxes
    }

    private fun boxName(buffer: ByteBuffer): String {
        val bytes = ByteArray(4).also { buffer.get(it) }
        return String(bytes, Charsets.ISO_8859_1)
    }

    private fun List<Box>.child(type: String): Box? = firstOrNull { it.type == type }

    private class Track(
        val id: Int,
        val handler: String,
        val timescale: Long,
        val chapterTrackIds: List<Int>,
        val stbl: List<Box>,
    )

    private fun fromMoov(moov: ByteArray, source: ByteSource): List<AudioChapter> {
        val boxes = children(moov)
        val fileDurationMs = boxes.child("mvhd")?.let { durationMs(it.body) } ?: return emptyList()
        val tracks = boxes.filter { it.type == "trak" }.mapNotNull { parseTrack(it.body) }

        // 1. QuickTime chapter track
        val chapterIds = tracks.flatMap { it.chapterTrackIds }.toSet()
        val chapterTrack = tracks.firstOrNull { it.id in chapterIds && it.handler == "text" }
            ?: tracks.firstOrNull { it.id in chapterIds }
        val fromTrack = chapterTrack?.let { chaptersFromTrack(it, source) }.orEmpty()
        val starts = if (fromTrack.size >= 1) fromTrack else {
            // 2. Nero chapter list
            boxes.child("udta")?.let { children(it.body).child("chpl") }?.let { neroChapters(it.body) }.orEmpty()
        }
        return withEnds(starts, fileDurationMs)
    }

    /** Turns (start, title) pairs into chapters: each ends where the next starts, the last at the end of the file. */
    private fun withEnds(starts: List<Pair<Long, String?>>, fileDurationMs: Long): List<AudioChapter> {
        val sorted = starts.filter { it.first in 0 until fileDurationMs }.sortedBy { it.first }.distinctBy { it.first }
        return sorted.mapIndexed { i, (start, title) ->
            AudioChapter(title, start, sorted.getOrNull(i + 1)?.first ?: fileDurationMs)
        }
    }

    /** "mvhd" and "mdhd" both hold a timescale (ticks per second) and a duration in ticks. */
    private fun timescaleAndDuration(body: ByteArray): Pair<Long, Long> {
        val b = ByteBuffer.wrap(body)
        return if (body[0].toInt() == 1) {
            b.position(20); (b.int.toLong() and 0xFFFFFFFFL) to b.long
        } else {
            b.position(12); (b.int.toLong() and 0xFFFFFFFFL) to (b.int.toLong() and 0xFFFFFFFFL)
        }
    }

    private fun durationMs(body: ByteArray): Long? {
        val (timescale, duration) = timescaleAndDuration(body)
        return if (timescale > 0) duration * 1000 / timescale else null
    }

    private fun parseTrack(trak: ByteArray): Track? {
        val boxes = children(trak)
        val tkhd = boxes.child("tkhd")?.body ?: return null
        val id = ByteBuffer.wrap(tkhd).getInt(if (tkhd[0].toInt() == 1) 20 else 12)
        val chapterIds = boxes.child("tref")?.let { tref ->
            children(tref.body).filter { it.type == "chap" }.flatMap { chap ->
                val b = ByteBuffer.wrap(chap.body)
                List(chap.body.size / 4) { b.int }
            }
        }.orEmpty()
        val mdia = boxes.child("mdia")?.let { children(it.body) } ?: return null
        val timescale = mdia.child("mdhd")?.let { timescaleAndDuration(it.body).first } ?: return null
        val handler = mdia.child("hdlr")?.body?.let { String(it.copyOfRange(8, 12), Charsets.ISO_8859_1) }.orEmpty()
        val stbl = mdia.child("minf")?.let { children(it.body) }?.child("stbl")?.let { children(it.body) }.orEmpty()
        return Track(id, handler, timescale, chapterIds, stbl)
    }

    /** Each sample of the chapter track = one chapter: its time is the start, its text is the title. */
    private fun chaptersFromTrack(track: Track, source: ByteSource): List<Pair<Long, String?>> {
        if (track.timescale <= 0) return emptyList()
        val stts = track.stbl.child("stts")?.body ?: return emptyList()
        val starts = mutableListOf<Long>()
        ByteBuffer.wrap(stts).let { b ->
            b.position(4)
            val entries = b.int
            var ticks = 0L
            repeat(entries) {
                val count = b.int
                val delta = b.int.toLong() and 0xFFFFFFFFL
                repeat(count) { starts += ticks * 1000 / track.timescale; ticks += delta }
            }
        }
        val titles = sampleLocations(track.stbl)?.take(starts.size)?.map { (offset, size) -> readTitle(source, offset, size) }
        return starts.mapIndexed { i, start -> start to titles?.getOrNull(i) }
    }

    /** Where each sample is in the file (offset, size), worked out from the sample tables. */
    private fun sampleLocations(stbl: List<Box>): List<Pair<Long, Int>>? {
        val stsz = stbl.child("stsz")?.body ?: return null
        val sizes = ByteBuffer.wrap(stsz).let { b ->
            b.position(4)
            val fixed = b.int
            val count = b.int
            if (fixed != 0) List(count) { fixed } else List(count) { b.int }
        }
        val chunkOffsets = stbl.child("stco")?.body?.let { body ->
            val b = ByteBuffer.wrap(body); b.position(4); List(b.int) { b.int.toLong() and 0xFFFFFFFFL }
        } ?: stbl.child("co64")?.body?.let { body ->
            val b = ByteBuffer.wrap(body); b.position(4); List(b.int) { b.long }
        } ?: return null
        val stsc = stbl.child("stsc")?.body?.let { body ->
            val b = ByteBuffer.wrap(body); b.position(4); List(b.int) { Triple(b.int, b.int, b.int) }
        } ?: return null

        val locations = mutableListOf<Pair<Long, Int>>()
        var sample = 0
        stsc.forEachIndexed { i, (firstChunk, samplesPerChunk, _) ->
            val lastChunk = stsc.getOrNull(i + 1)?.first?.minus(1) ?: chunkOffsets.size
            for (chunk in firstChunk..lastChunk) {
                var offset = chunkOffsets.getOrNull(chunk - 1) ?: return locations
                repeat(samplesPerChunk) {
                    val size = sizes.getOrNull(sample) ?: return locations
                    locations += offset to size
                    offset += size
                    sample++
                }
            }
        }
        return locations
    }

    /** A text sample: 2-byte length, then the title (UTF-8, or UTF-16 if it starts with a byte-order mark). */
    private fun readTitle(source: ByteSource, offset: Long, size: Int): String? {
        if (size < 2 || size > 4096) return null
        val bytes = source.read(offset, size)
        if (bytes.size < 2) return null
        val length = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
        val text = bytes.copyOfRange(2, minOf(bytes.size, 2 + length))
        val utf16 = text.size >= 2 && ((text[0] == 0xFE.toByte() && text[1] == 0xFF.toByte()) || (text[0] == 0xFF.toByte() && text[1] == 0xFE.toByte()))
        return String(text, if (utf16) Charsets.UTF_16 else Charsets.UTF_8).trim().ifEmpty { null }
    }

    /** Nero "chpl": version, flags, (4 reserved bytes in version 1), count, then (start in 100 ns units, length, title). */
    private fun neroChapters(body: ByteArray): List<Pair<Long, String?>> {
        val b = ByteBuffer.wrap(body)
        b.position(if (body[0].toInt() == 1) 8 else 4)
        val count = b.get().toInt() and 0xFF
        return List(count) {
            val start = b.long / 10_000
            val length = b.get().toInt() and 0xFF
            val title = ByteArray(length).also { b.get(it) }
            start to String(title, Charsets.UTF_8).trim().ifEmpty { null }
        }
    }
}
