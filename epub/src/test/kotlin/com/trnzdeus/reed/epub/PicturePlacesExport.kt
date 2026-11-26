package com.trnzdeus.reed.epub

import java.io.File
import kotlin.test.Test

/**
 * Experiment 3 (OCR), on request only (EXP3_PLACES=1): where every picture sits among Reed's own sentence IDs, for the
 * real test books (testdata/, git-ignored). Writes tools/experiment-3/work/real/places-<book>.tsv:
 * picture path, the sentence before it and the sentence after it (chapter:sentence, as in the books' sentences.tsv).
 */
class PicturePlacesExport {

    // Step 52's sealed exam (EXP3_EXAM=1): only the exam book, into its own folder (tools/experiment-3/exam52.py)
    private val exam = System.getenv("EXP3_EXAM") == "1"

    private val books = if (exam) mapOf("jss" to "just-so-stories/just-so-stories-gutenberg.epub") else mapOf(
        "jekyll" to "jekyll/jekyll-gutenberg.epub",
        "carol" to "christmas-carol/christmas-carol-gutenberg.epub",
        "cotw" to "call-of-the-wild/call-of-the-wild-gutenberg.epub",
        "pp" to "pride-and-prejudice/pride-and-prejudice-gutenberg.epub",
        "dawnshard" to "dawnshard-mp3-test.epub",
    )

    @Test
    fun export() {
        if (System.getenv("EXP3_PLACES") != "1") return
        val out = File(if (exam) "../tools/experiment-3/work/exam52/work/real" else "../tools/experiment-3/work/real").apply { mkdirs() }
        for ((name, rel) in books) {
            val f = File("../testdata/$rel")
            if (!f.isFile) continue
            val rows = mutableListOf("picture\tbefore\tafter\tchapter")
            EpubFile.open(f).use { epub ->
                for (c in epub.chapters()) {
                    var before: SentenceId? = null
                    val waiting = mutableListOf<String>()
                    for (b in c.blocks) {
                        if (b is Block.Image) waiting += b.path
                        val first = b.sentencesOrEmpty.firstOrNull()?.id
                        if (first != null) {
                            for (p in waiting) rows += "$p\t${before?.let { "${it.chapter}:${it.sentence}" } ?: ""}\t${first.chapter}:${first.sentence}\t${c.index}"
                            waiting.clear()
                            before = b.sentencesOrEmpty.last().id
                        }
                    }
                    for (p in waiting) rows += "$p\t${before?.let { "${it.chapter}:${it.sentence}" } ?: ""}\t\t${c.index}"
                }
            }
            File(out, "places-$name.tsv").writeText(rows.joinToString("\n") + "\n")
            println("$name: ${rows.size - 1} pictures")
        }
    }
}
