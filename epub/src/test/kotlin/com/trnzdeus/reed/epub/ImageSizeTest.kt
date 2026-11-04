package com.trnzdeus.reed.epub

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The file headers here are built by hand (only the bytes the size reader looks at). */
class ImageSizeTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `reads a real tiny PNG`() {
        assertEquals(ImageSize.Size(1, 1), ImageSize.read(TestEpubBuilder.TINY_PNG))
    }

    @Test
    fun `reads a GIF header`() {
        // "GIF89a", width 300 (0x012C), height 120 (0x0078), little-endian
        val gif = "GIF89a".toByteArray() + bytes(0x2C, 0x01, 0x78, 0x00, 0, 0, 0)
        assertEquals(ImageSize.Size(300, 120), ImageSize.read(gif))
    }

    @Test
    fun `reads a JPEG, skipping the segments before the frame`() {
        val jpeg = bytes(
            0xFF, 0xD8,                                  // start of image
            0xFF, 0xE0, 0x00, 0x06, 0x4A, 0x46, 0x49, 0x46, // an "APP0" segment of length 6 (skipped)
            0xFF, 0xC0, 0x00, 0x11, 0x08,               // start of frame, length 17, 8-bit
            0x03, 0x20,                                  // height 800
            0x02, 0x58,                                  // width 600
            0x03, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        )
        assertEquals(ImageSize.Size(600, 800), ImageSize.read(jpeg))
    }

    @Test
    fun `reads an extended WebP header`() {
        // RIFF....WEBP VP8X: width-1 and height-1 as 24-bit little-endian numbers at bytes 24 and 27
        val webp = "RIFF".toByteArray() + bytes(0, 0, 0, 0) + "WEBPVP8X".toByteArray() +
            bytes(0, 0, 0, 0, 0, 0, 0, 0) + bytes(0x3F, 0x01, 0x00) + bytes(0xC7, 0x00, 0x00)
        assertEquals(ImageSize.Size(320, 200), ImageSize.read(webp))
    }

    @Test
    fun `unknown or broken data gives no size`() {
        assertNull(ImageSize.read("hello".toByteArray()))
        assertNull(ImageSize.read(bytes(0x89, 'P'.code, 'N'.code, 'G'.code)))   // cut short
        assertNull(ImageSize.read(ByteArray(0)))
    }
}
