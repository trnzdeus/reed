package com.trnzdeus.reed.data.comics

import java.io.ByteArrayOutputStream

/** Just enough of each picture format for the header readers (the rest is padding: nothing here is decoded). */
object TestPictures {
    fun png(w: Int, h: Int, padding: Int = 100): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
        write(be32(13)); write("IHDR".toByteArray()); write(be32(w)); write(be32(h)); write(byteArrayOf(8, 2, 0, 0, 0))
        write(ByteArray(padding))
    }.toByteArray()

    /** A JPEG with an EXIF-like APP1 block before its SOF0, so the reader has to skip a segment. */
    fun jpeg(w: Int, h: Int): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0x00, 0x10)); write(ByteArray(14))
        write(byteArrayOf(0xFF.toByte(), 0xC0.toByte(), 0x00, 0x11, 0x08)); write(be16(h)); write(be16(w)); write(ByteArray(12))
        write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
    }.toByteArray()

    fun webpLossless(w: Int, h: Int): ByteArray = riff("VP8L", ByteArray(14).also {
        it[0] = 0x2F
        val bits = (w - 1) or ((h - 1) shl 14)
        for (i in 0..3) it[1 + i] = (bits ushr (8 * i)).toByte()
    })

    fun webpExtended(w: Int, h: Int): ByteArray = riff("VP8X", ByteArray(14).also {
        for (i in 0..2) it[4 + i] = ((w - 1) ushr (8 * i)).toByte()
        for (i in 0..2) it[7 + i] = ((h - 1) ushr (8 * i)).toByte()
    })

    private fun riff(chunk: String, body: ByteArray) = ByteArrayOutputStream().apply {
        write("RIFF".toByteArray()); write(ByteArray(4)); write("WEBP".toByteArray()); write(chunk.toByteArray()); write(ByteArray(4)); write(body)
    }.toByteArray()

    private fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun be16(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())
}
