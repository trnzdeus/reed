package com.trnzdeus.reed.data.comics

/**
 * A picture's width and height from its first bytes (Step 48), so import never has to decode a page: PNG (IHDR),
 * JPEG (the first SOF marker) and WebP (VP8, VP8L, VP8X). Pure Kotlin: tested on the Mac. Null = not one of those, or
 * the header is cut short (a JPEG's size can sit after its EXIF block: pass enough bytes, 256 KB is plenty).
 */
data class ImageSize(val width: Int, val height: Int, val type: String) {

    val pixels: Long get() = width.toLong() * height

    companion object {
        fun of(b: ByteArray): ImageSize? = png(b) ?: jpeg(b) ?: webp(b)

        private fun png(b: ByteArray): ImageSize? {
            if (b.size < 24 || u8(b, 0) != 0x89 || String(b, 1, 3, Charsets.US_ASCII) != "PNG") return null
            if (String(b, 12, 4, Charsets.US_ASCII) != "IHDR") return null
            return sized(be32(b, 16), be32(b, 20), "png")
        }

        private fun jpeg(b: ByteArray): ImageSize? {
            if (b.size < 4 || u8(b, 0) != 0xFF || u8(b, 1) != 0xD8) return null
            var i = 2
            while (i + 9 < b.size) {
                if (u8(b, i) != 0xFF) { i++; continue }
                val marker = u8(b, i + 1)
                if (marker == 0xFF) { i++; continue }
                if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { i += 2; continue }
                val length = be16(b, i + 2)
                // SOF0–SOF15, except DHT (C4), JPG (C8) and DAC (CC)
                if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                    return sized(be16(b, i + 7), be16(b, i + 5), "jpeg")
                }
                if (length < 2) return null
                i += 2 + length
            }
            return null
        }

        private fun webp(b: ByteArray): ImageSize? {
            if (b.size < 30 || String(b, 0, 4, Charsets.US_ASCII) != "RIFF" || String(b, 8, 4, Charsets.US_ASCII) != "WEBP") return null
            return when (String(b, 12, 4, Charsets.US_ASCII)) {
                "VP8 " -> sized(le16(b, 26) and 0x3FFF, le16(b, 28) and 0x3FFF, "webp")
                "VP8L" -> {
                    if (u8(b, 20) != 0x2F) return null
                    val bits = le32(b, 21)
                    sized((bits and 0x3FFF) + 1, ((bits ushr 14) and 0x3FFF) + 1, "webp")
                }
                "VP8X" -> sized(le24(b, 24) + 1, le24(b, 27) + 1, "webp")
                else -> null
            }
        }

        private fun sized(w: Int, h: Int, type: String) = if (w > 0 && h > 0) ImageSize(w, h, type) else null
        private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
        private fun be16(b: ByteArray, i: Int) = (u8(b, i) shl 8) or u8(b, i + 1)
        private fun be32(b: ByteArray, i: Int) = (u8(b, i) shl 24) or (u8(b, i + 1) shl 16) or (u8(b, i + 2) shl 8) or u8(b, i + 3)
        private fun le16(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)
        private fun le24(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8) or (u8(b, i + 2) shl 16)
        private fun le32(b: ByteArray, i: Int) = le24(b, i) or (u8(b, i + 3) shl 24)
    }
}
