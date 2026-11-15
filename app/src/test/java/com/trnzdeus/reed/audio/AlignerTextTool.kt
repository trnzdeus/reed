package com.trnzdeus.reed.audio

import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.sync.align.Syllables
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * A Mac tool (Step 40), not a normal test: skipped unless `REED_TEXT_DIR` (an aligner export folder in testdata/) and
 * `REED_TEXT_EPUB` (the EPUB that book was imported from) are set.
 *
 * Exports made before Step 40 hold numbers only. This adds each sentence's spoken text (a 4th column), read with the
 * app's own EPUB parser and [ChapterText] rules, so the Mac can try other length estimates. Every row is checked: the
 * text's syllable units must equal the exported units, so a different edition or a shifted sentence can't slip in.
 */
class AlignerTextTool {
    @Test
    fun addText() {
        val dir = System.getenv("REED_TEXT_DIR")?.let(::File)
        val epubFile = System.getenv("REED_TEXT_EPUB")?.let(::File)
        assumeTrue("set REED_TEXT_DIR and REED_TEXT_EPUB", dir != null && epubFile != null)
        val all = EpubFile.open(epubFile!!).use { epub ->
            val chapters = epub.chapters().toList()
            ChapterText.forAligner(ChapterText.sentences(chapters, chapters.indices)).associateBy { it.id.toString() }
        }
        var rows = 0
        dir!!.listFiles { f -> f.name.matches(Regex("c\\d+\\.tsv")) }!!.forEach { file ->
            val lines = file.readLines()
            val out = StringBuilder("sentence\tunits\tends_paragraph\ttext\n")
            for (line in lines.drop(1)) {
                val cols = line.split("\t")
                val s = all[cols[0]] ?: error("${file.name}: no sentence ${cols[0]} in the EPUB")
                check(Syllables.units(s.text) == cols[1].toDouble()) { "${file.name} ${cols[0]}: ${cols[1]} units exported, ${Syllables.units(s.text)} from the EPUB: \"${s.text}\"" }
                out.append("${cols[0]}\t${cols[1]}\t${cols[2]}\t${s.text.replace('\t', ' ').replace('\n', ' ')}\n")
                rows++
            }
            file.writeText(out.toString())
        }
        println("AlignerTextTool: added the text of $rows sentences in $dir")
    }
}
