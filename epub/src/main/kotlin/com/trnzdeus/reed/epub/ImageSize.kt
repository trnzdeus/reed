package com.trnzdeus.reed.epub

/**
 * Reads an image's width and height from the first bytes of its file, WITHOUT decoding the picture.
 * The Reader uses this to reserve exactly the right space before the picture loads, so the page never jumps.
 *
 * Knows PNG, GIF, JPEG and WebP (the formats EPUBs use). Returns null for anything else or broken data.
 */
object ImageSize {

    /** How many bytes from the start of the file are enough to find the size (JPEGs can have big headers). */
    const val PREFIX_BYTES = 256 * 1024

    data class Size(val width: Int, val height: Int)

    fun read(bytes: ByteArray): Size? = try {
        when {
            bytes.startsWith(0x89, 'P'.code, 'N'.code, 'G'.code) -> png(bytes)
            bytes.startsWith('G'.code, 'I'.code, 'F'.code) -> gif(bytes)
            bytes.startsWith(0xFF, 0xD8) -> jpeg(bytes)
            bytes.startsWith('R'.code, 'I'.code, 'F'.code, 'F'.code) && bytes.ascii(8, 4) == "WEBP" -> webp(bytes)
            else -> null
        }?.takeIf { it.width > 0 && it.height > 0 }
    } catch (e: IndexOutOfBoundsException) {
        null // the file is cut short or broken
    }

    // PNG: the "IHDR" block right after the 8-byte signature holds width and height (big-endian)
    private fun png(b: ByteArray) = Size(b.int32be(16), b.int32be(20))

    // GIF: width and height are the two 16-bit numbers right after "GIF89a" (little-endian)
    private fun gif(b: ByteArray) = Size(b.u16le(6), b.u16le(8))

    // JPEG: walk the "segments" until a Start-Of-Frame segment, which holds height then width
    private fun jpeg(b: ByteArray): Size? {
        var i = 2
        while (i + 9 < b.size) {
            if (b.u8(i) != 0xFF) return null
            var marker = b.u8(i + 1)
            while (marker == 0xFF) { i++; marker = b.u8(i + 1) } // padding bytes
            if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { i += 2; continue } // markers without a length
            val length = b.u16be(i + 2)
            val isStartOfFrame = marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC
            if (isStartOfFrame) return Size(width = b.u16be(i + 7), height = b.u16be(i + 5))
            i += 2 + length
        }
        return null
    }

    // WebP: three kinds of first chunk, each storing the size its own way
    private fun webp(b: ByteArray): Size? = when (b.ascii(12, 4)) {
        "VP8 " -> Size(b.u16le(26) and 0x3FFF, b.u16le(28) and 0x3FFF)
        "VP8L" -> {
            val b0 = b.u8(21); val b1 = b.u8(22); val b2 = b.u8(23); val b3 = b.u8(24)
            Size(1 + (((b1 and 0x3F) shl 8) or b0), 1 + (((b3 and 0x0F) shl 10) or (b2 shl 2) or ((b1 and 0xC0) shr 6)))
        }
        "VP8X" -> Size(1 + b.u24le(24), 1 + b.u24le(27))
        else -> null
    }

    private fun ByteArray.startsWith(vararg values: Int) =
        size >= values.size && values.indices.all { this[it].toInt() and 0xFF == values[it] }

    private fun ByteArray.ascii(from: Int, count: Int) = String(this, from, count, Charsets.US_ASCII)
    private fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF
    private fun ByteArray.u16be(i: Int) = (u8(i) shl 8) or u8(i + 1)
    private fun ByteArray.u16le(i: Int) = u8(i) or (u8(i + 1) shl 8)
    private fun ByteArray.u24le(i: Int) = u8(i) or (u8(i + 1) shl 8) or (u8(i + 2) shl 16)
    private fun ByteArray.int32be(i: Int) = (u8(i) shl 24) or (u8(i + 1) shl 16) or (u8(i + 2) shl 8) or u8(i + 3)
}
