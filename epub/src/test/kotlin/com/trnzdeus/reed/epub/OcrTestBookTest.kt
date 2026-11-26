package com.trnzdeus.reed.epub

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Experiment 3 (OCR): Reed's own parser reads the made-up test book "Reed Test Pictures TEST 51"
 * (`tools/make-test-ocr-book.py`, written to testdata/ocr-51/, git-ignored). Skipped when the book isn't there (CI).
 */
class OcrTestBookTest {

    private val book = File("../testdata/ocr-51/Reed Test Pictures TEST 51.epub")

    @Test
    fun theTestBookParsesWithEveryPictureAndNoAltText() {
        if (!book.isFile) return println("skipped: no ${book.path} (run tools/make-test-ocr-book.py)")
        EpubFile.open(book).use { epub ->
            assertEquals("Reed Test Pictures TEST 51", epub.metadata().title)
            val chapters = epub.chapters().toList()
            assertEquals(13, chapters.size)
            val images = chapters.flatMap { c -> c.blocks.filterIsInstance<Block.Image>() }
            assertEquals(15, images.size, "every picture is found")
            assertTrue(images.all { it.alt.isEmpty() }, "no picture has alt text, so OCR is needed")
            assertTrue(images.all { (it.widthPx ?: 0) >= 600 }, "sizes read from the headers")
            val text = chapters.joinToString(" ") { c -> c.blocks.mapNotNull { it.textOrNull }.joinToString(" ") }
            assertTrue("The valley, as Arthur drew it." in text, "the map's caption is chapter text")
            assertTrue("Dear Margaret" !in text, "the letter's words are only in its picture")
            println("OCR test book: ${chapters.size} chapters, ${images.size} pictures, ${chapters.sumOf { it.sentenceCount }} sentences")
        }
    }
}
