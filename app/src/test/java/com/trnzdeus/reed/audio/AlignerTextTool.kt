package com.trnzdeus.reed.audio

import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.sync.align.Syllables
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * A Mac tool (Steps 40 and 40c), not a normal test: skipped unless `REED_TEXT_DIR` (an aligner export folder in testdata/) and
 * `REED_TEXT_EPUB` (the EPUB that book was imported from) are set.
 *
 * Exports made before Step 40 hold numbers only. This adds each sentence's spoken text (a 4th column), read with the
 * app's own EPUB parser and [ChapterText] rules, so the Mac can try other length estimates; Step 40c adds whether it's a title (5th column). Every row is checked: the
 * text's syllable units must equal the exported units, so a different edition or a shifted sentence can't slip in.
 */
class AlignerTextTool {
    @Test
    fun addText() {
        val dir = System.getenv("REED_TEXT_DIR")?.let(::File)
        val epubFile = System.getenv("REED_TEXT_EPUB")?.let(::File)
        assumeTrue("set REED_TEXT_DIR and REED_TEXT_EPUB", dir != null && epubFile != null)
        val (all, headings) = EpubFile.open(epubFile!!).use { epub ->
            val chapters = epub.chapters().toList()
            val sentences = ChapterText.sentences(chapters, com.trnzdeus.reed.data.TextRange.ofPages(0, null))
            ChapterText.forAligner(sentences).associateBy { it.id.toString() } to sentences.filter { it.isHeading }.map { it.id.toString() }.toSet()
        }
        var rows = 0
        dir!!.listFiles { f -> f.name.matches(Regex("c\\d+\\.tsv")) }!!.forEach { file ->
            val lines = file.readLines()
            val out = StringBuilder("sentence\tunits\tends_paragraph\ttext\tis_heading\n")
            for (line in lines.drop(1)) {
                val cols = line.split("\t")
                val s = all[cols[0]] ?: error("${file.name}: no sentence ${cols[0]} in the EPUB")
                check(Syllables.units(s.text) == cols[1].toDouble()) { "${file.name} ${cols[0]}: ${cols[1]} units exported, ${Syllables.units(s.text)} from the EPUB: \"${s.text}\"" }
                val text = s.text.replace('\t', ' ').replace('\n', ' ')
                if (cols.size > 3) check(cols[3] == text) { "${file.name} ${cols[0]}: the text differs from the EPUB's" }
                out.append("${cols[0]}\t${cols[1]}\t${cols[2]}\t$text\t${cols[0] in headings}\n")
                rows++
            }
            file.writeText(out.toString())
        }
        println("AlignerTextTool: added the text of $rows sentences in $dir")
    }

    /**
     * Step 41b: every sentence of a book (ID, spoken text, title flag), in reading order, for building an answer key before
     * the chapter finder or the aligner has run. Skipped unless `REED_SENTENCES_EPUB` and `REED_SENTENCES_OUT` are set.
     */
    @Test
    fun allSentences() {
        val epubFile = System.getenv("REED_SENTENCES_EPUB")?.let(::File)
        val out = System.getenv("REED_SENTENCES_OUT")?.let(::File)
        assumeTrue("set REED_SENTENCES_EPUB and REED_SENTENCES_OUT", epubFile != null && out != null)
        val rows = StringBuilder("sentence\ttext\tis_heading\n")
        var n = 0
        EpubFile.open(epubFile!!).use { epub ->
            val chapters = epub.chapters().toList()
            val sentences = ChapterText.sentences(chapters, com.trnzdeus.reed.data.TextRange.ofPages(0, null))
            val spoken = ChapterText.forAligner(sentences)
            for ((s, a) in sentences.zip(spoken)) {
                rows.append("${s.id}\t${a.text.replace('\t', ' ').replace('\n', ' ')}\t${s.isHeading}\n"); n++
            }
        }
        out!!.writeText(rows.toString())
        println("AlignerTextTool: $n sentences written to $out")
    }
}
