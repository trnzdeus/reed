package com.trnzdeus.reed.epub

/**
 * The stable "address" of one sentence: which chapter (its position in the spine, counted from 0)
 * and which sentence inside that chapter (counted from 0, headings included).
 *
 * The same EPUB file always produces the same IDs, so a bookmark or a sync-map entry saved today
 * still points at the same sentence later.
 */
data class SentenceId(val chapter: Int, val sentence: Int) : Comparable<SentenceId> {
    override fun compareTo(other: SentenceId): Int =
        compareValuesBy(this, other, SentenceId::chapter, SentenceId::sentence)

    override fun toString() = "$chapter:$sentence"
}

/** One sentence: its ID and where it sits inside its paragraph's text ([start] inclusive, [end] exclusive). */
data class Sentence(val id: SentenceId, val start: Int, val end: Int)

enum class TextStyle { ITALIC, BOLD }

/** Part of a paragraph's text shown in italics or bold. */
data class StyleSpan(val start: Int, val end: Int, val style: TextStyle)

/** A piece of a chapter, in reading order. */
sealed interface Block {
    /** A chapter or section heading (level 1–6, like HTML's h1–h6). */
    data class Heading(
        val level: Int,
        val text: String,
        val sentences: List<Sentence>,
        val styles: List<StyleSpan>,
        /**
         * Step 41h: the heading as a chapter's name, without the picture caption that some books put inside it
         * (Pride and Prejudice: "I hope Mr. Bingley will like it. CHAPTER II." → "CHAPTER II."). Null = [text] itself.
         * The text and its sentences are untouched, so sentence IDs don't change.
         */
        val name: String? = null,
    ) : Block

    data class Paragraph(
        val text: String,
        val sentences: List<Sentence>,
        val styles: List<StyleSpan>,
        /**
         * Step 41h: letters put back in front of the text from a decorated first letter drawn as a picture (a "drop
         * cap": "HEN they were gone" → "WHEN they were gone"). Offsets saved in the paragraph's first sentence before
         * this existed are this much too small.
         */
        val restored: Int = 0,
        /** Where the letters went: 0, or after an opening quote mark ("“MY dear Lizzy"); in the sentence holding it. */
        val restoredAt: Int = 0,
    ) : Block {
        /** The sentence the restored letters are in (null if none). */
        val restoredSentence: Sentence? get() = if (restored == 0) null else sentences.firstOrNull { restoredAt >= it.start && restoredAt < it.end }
    }

    /** A break between scenes (an <hr> in the book). Has no text. */
    data object SceneBreak : Block

    /**
     * A picture, in its place in the text. Has no sentences (it isn't read aloud as text).
     * @param path the picture's file inside the EPUB
     * @param alt the book's description of the picture (for screen readers); empty if the book gives none
     * @param widthPx size of the picture file in pixels, read from its header; null if unknown
     * @param heading RW4: the level (1–6) of the heading the picture sits in (`<h1><img alt="I-1. …"/></h1>`: a title
     *   drawn as a picture, its name only in the alt text); null for a picture outside any heading
     */
    data class Image(val path: String, val alt: String, val widthPx: Int?, val heightPx: Int?, val heading: Int? = null) : Block
}

/** Text of a Heading or Paragraph, null for a SceneBreak or Image. */
val Block.textOrNull: String? get() = when (this) {
    is Block.Heading -> text
    is Block.Paragraph -> text
    Block.SceneBreak, is Block.Image -> null
}

/** Sentences of a Heading or Paragraph, empty for a SceneBreak or Image. */
val Block.sentencesOrEmpty: List<Sentence> get() = when (this) {
    is Block.Heading -> sentences
    is Block.Paragraph -> sentences
    Block.SceneBreak, is Block.Image -> emptyList()
}

/**
 * One item of the book's spine (reading order). Usually a chapter, but it can also be a title page,
 * copyright page or a page with only a picture (then [blocks] may be empty).
 *
 * @param index position in the spine, counted from 0 (the "chapter" part of every [SentenceId])
 * @param title the name the table of contents gives this part, if any
 * @param label a guessed name for what the page is ("Dedication"), from the page itself (see [PageLabel]); null if unknown
 * @param anchors every element id in the file → the sentence number where it is (the first sentence after it; the
 *   chapter's sentence count if no text follows). For links that point inside the file ("#part2", Step 41e).
 * @param notes Step 41h: what's worth logging while reading it (e.g. "drop cap without a letter: OEBPS/i_12.png").
 */
data class Chapter(
    val index: Int,
    val title: String?,
    val blocks: List<Block>,
    val label: String? = null,
    val anchors: Map<String, Int> = emptyMap(),
    /** Step 41h: things worth logging while reading it (a decorated first letter whose letter couldn't be told). */
    val notes: List<String> = emptyList(),
) {
    val sentenceCount: Int get() = blocks.sumOf { it.sentencesOrEmpty.size }
}
