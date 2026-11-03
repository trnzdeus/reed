package com.trnzdeus.reed.epub

import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeFilter
import org.jsoup.select.NodeFilter.FilterResult

/**
 * Turns one chapter's HTML body into [Block]s (headings, paragraphs, scene breaks) with sentence IDs.
 *
 * It walks the HTML node by node: block tags (p, div, h1…) start a new paragraph, inline tags (em, span…)
 * just add their text, and pictures/scripts/styles are skipped. Whitespace is tidied while reading, so every
 * paragraph is one line of text with single spaces.
 */
internal object ChapterTextReader {

    private val BLOCK_TAGS = setOf(
        "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "ul", "ol", "dl", "dt", "dd",
        "blockquote", "figure", "figcaption", "pre", "section", "article", "aside", "header", "footer",
        "main", "nav", "table", "tr", "td", "th", "caption", "address", "body",
    )
    private val SKIP_TAGS = setOf("img", "image", "svg", "script", "style", "head", "title", "audio", "video", "object", "math")
    private val ITALIC_TAGS = setOf("em", "i", "cite", "dfn", "var")
    private val BOLD_TAGS = setOf("strong", "b")

    fun read(body: Element, chapterIndex: Int): List<Block> {
        val builder = Builder(chapterIndex)
        body.filter(object : NodeFilter {
            override fun head(node: Node, depth: Int): FilterResult {
                when (node) {
                    is TextNode -> builder.append(node.wholeText)
                    is Element -> {
                        val tag = node.normalName().substringAfter(':')
                        when {
                            tag in SKIP_TAGS -> return FilterResult.SKIP_ENTIRELY
                            tag == "br" -> builder.lineBreak()
                            tag == "hr" -> builder.sceneBreak()
                            tag in BLOCK_TAGS -> builder.startBlock(headingLevel(tag))
                            tag in ITALIC_TAGS -> builder.openStyle(TextStyle.ITALIC)
                            tag in BOLD_TAGS -> builder.openStyle(TextStyle.BOLD)
                        }
                    }
                }
                return FilterResult.CONTINUE
            }

            override fun tail(node: Node, depth: Int): FilterResult {
                if (node is Element) {
                    val tag = node.normalName().substringAfter(':')
                    when {
                        tag in BLOCK_TAGS -> builder.endBlock(headingLevel(tag))
                        tag in ITALIC_TAGS -> builder.closeStyle(TextStyle.ITALIC)
                        tag in BOLD_TAGS -> builder.closeStyle(TextStyle.BOLD)
                    }
                }
                return FilterResult.CONTINUE
            }
        })
        builder.flush()
        return builder.blocks
    }

    private fun headingLevel(tag: String): Int? =
        if (tag.length == 2 && tag[0] == 'h' && tag[1] in '1'..'6') tag[1] - '0' else null

    /** Collects text into the current paragraph and hands out sentence numbers. */
    private class Builder(private val chapterIndex: Int) {
        val blocks = mutableListOf<Block>()
        private val text = StringBuilder()
        private var pendingSpace = false
        private var headingLevel: Int? = null
        private var nextSentence = 0
        private val styles = mutableListOf<StyleSpan>()
        /** Styles currently open, with where they started in [text]. */
        private val openStyles = mutableListOf<Pair<TextStyle, Int>>()

        fun append(raw: String) {
            for (c in raw) {
                when (c) {
                    '­', '​', '﻿' -> Unit                          // soft hyphen, zero-width chars: drop
                    ' ', ' ', ' ' -> pendingSpace = true           // non-breaking spaces count as spaces
                    else -> if (c.isWhitespace()) {
                        pendingSpace = true
                    } else {
                        if (pendingSpace && text.isNotEmpty()) text.append(' ')
                        pendingSpace = false
                        text.append(c)
                    }
                }
            }
        }

        fun lineBreak() {
            pendingSpace = true
        }

        fun sceneBreak() {
            flush()
            if (blocks.isNotEmpty() && blocks.last() != Block.SceneBreak) blocks += Block.SceneBreak
        }

        fun startBlock(level: Int?) {
            flush()
            if (level != null) headingLevel = level
        }

        fun endBlock(level: Int?) {
            flush()
            if (level != null) headingLevel = null
        }

        fun openStyle(style: TextStyle) {
            openStyles += style to text.length
        }

        fun closeStyle(style: TextStyle) {
            val index = openStyles.indexOfLast { it.first == style }
            if (index < 0) return
            val (_, start) = openStyles.removeAt(index)
            addStyle(start, text.length, style)
        }

        /** Ends the current paragraph (if it has any text) and turns it into a Block. */
        fun flush() {
            // Styles still open continue into the next paragraph (e.g. <i><p>…</p><p>…</p></i>)
            openStyles.replaceAll { (style, start) -> addStyle(start, text.length, style); style to 0 }

            val content = text.toString()
            if (content.isNotEmpty()) {
                val sentences = SentenceSplitter.split(content).map { range ->
                    Sentence(SentenceId(chapterIndex, nextSentence++), range.start, range.end)
                }
                val spans = styles.toList()
                blocks += headingLevel?.let { Block.Heading(it, content, sentences, spans) }
                    ?: Block.Paragraph(content, sentences, spans)
            }
            text.setLength(0)
            styles.clear()
            pendingSpace = false
        }

        private fun addStyle(start: Int, end: Int, style: TextStyle) {
            // A style can start just before the space that joins it to earlier text ("thought, <i>not</i>"): skip that space
            var from = start
            while (from < end && text[from] == ' ') from++
            if (end > from) styles += StyleSpan(from, end, style)
        }
    }
}
