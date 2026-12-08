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
    private val SKIP_TAGS = setOf("script", "style", "head", "title", "audio", "video", "object", "math")
    private val ITALIC_TAGS = setOf("em", "i", "cite", "dfn", "var")
    private val BOLD_TAGS = setOf("strong", "b")

    /**
     * @param chapterFolder the chapter file's folder inside the EPUB (picture links are relative to it)
     * @param imageSize looks up a picture's size in pixels by its path inside the EPUB (null if unknown)
     * @param anchors if given, filled with every element id → the number of the first sentence at or after it (Step 41e).
     *   An id on a block (or before one) points at that block's first sentence; an id inside a paragraph points at the
     *   paragraph's first sentence (sentences are numbered per paragraph). Never changes the numbering itself.
     */
    fun read(
        body: Element,
        chapterIndex: Int,
        chapterFolder: String = "",
        imageSize: (path: String) -> ImageSize.Size? = { null },
        anchors: MutableMap<String, Int>? = null,
        /** Step 41h: things worth logging (a decorated first letter whose letter couldn't be told). */
        notes: MutableList<String>? = null,
    ): List<Block> {
        val builder = Builder(chapterIndex)
        fun addImage(src: String, alt: String, parent: Element? = null) {
            if (src.isBlank() || src.startsWith("data:")) return // pictures embedded as text aren't supported
            val path = resolve(chapterFolder, src.substringBefore('#'))
            val size = imageSize(path)
            val image = Block.Image(path, alt.replace(Regex("\\s+"), " ").trim(), size?.width, size?.height)
            // Step 41h: a picture as a paragraph's very first thing may be its decorated first letter (decided at its text)
            if (builder.atParagraphStart()) builder.maybeDropCap(image, dropCapLetter(image.alt, path), DropCaps.hinted(parent, path))
            else builder.image(image)
        }
        body.filter(object : NodeFilter {
            override fun head(node: Node, depth: Int): FilterResult {
                when (node) {
                    is TextNode -> builder.append(node.wholeText)
                    is Element -> {
                        val tag = node.normalName().substringAfter(':')
                        when {
                            tag in SKIP_TAGS -> return FilterResult.SKIP_ENTIRELY
                            tag == "img" -> {
                                addImage(node.attr("src"), node.attr("alt"), node.parent())
                                return FilterResult.SKIP_ENTIRELY
                            }
                            tag == "svg" -> {
                                // A picture wrapped in SVG: <svg><image xlink:href="cover.jpg"/></svg> (common for covers)
                                val image = node.getAllElements().firstOrNull { it.normalName().substringAfter(':') == "image" }
                                val href = image?.attributes()?.firstOrNull { it.key.substringAfter(':') == "href" }?.value
                                if (href != null) addImage(href, node.getAllElements().firstOrNull { it.normalName() == "title" }?.text().orEmpty())
                                return FilterResult.SKIP_ENTIRELY
                            }
                            tag == "br" -> builder.lineBreak()
                            tag == "hr" -> builder.sceneBreak()
                            tag in BLOCK_TAGS -> builder.startBlock(headingLevel(tag))
                            tag in ITALIC_TAGS -> builder.openStyle(TextStyle.ITALIC)
                            tag in BOLD_TAGS -> builder.openStyle(TextStyle.BOLD)
                        }
                        if (isCaption(node, tag)) builder.openCaption()
                        // After a block tag's flush, so the id points at the text that follows it
                        if (anchors != null) node.id().takeIf { it.isNotEmpty() }?.let(builder::anchor)
                    }
                }
                return FilterResult.CONTINUE
            }

            override fun tail(node: Node, depth: Int): FilterResult {
                if (node is Element) {
                    val tag = node.normalName().substringAfter(':')
                    if (isCaption(node, tag)) builder.closeCaption()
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
        builder.releaseDropCap()
        notes?.addAll(builder.unknownDropCaps.map { "drop cap without a letter: $it" })
        anchors?.putAll(builder.anchors())
        return builder.blocks
    }

    /** Letters that are words on their own, so the next word may start in lower case ("I hope", "A few"). */
    private val WORD_LETTERS = setOf('I', 'A', 'O')

    /** Opening quote marks may come before a paragraph's decorated first letter ("“<img alt="M"/>Y dear Lizzy"). */
    private const val OPENING_QUOTES = "“‘\"'«‹„"

    /** The letter a decorated-first-letter picture stands for: its alt text if that's one letter, else a clear file name. */
    private fun dropCapLetter(alt: String, path: String): String? =
        alt.trim().takeIf { Regex("^[“‘\"']?\\p{L}$").matches(it) }?.uppercase() ?: DropCaps.letterFromFileName(path)

    /** A picture's caption ("figcaption", or class "caption"): text next to a picture, not part of a heading's name. */
    private fun isCaption(node: Element, tag: String): Boolean =
        tag == "figcaption" || node.classNames().any { it.equals("caption", ignoreCase = true) }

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
        private val resolved = LinkedHashMap<String, Int>()
        /** Step 41h: where caption text lies in [text] (left out of a heading's name), and the caption being read. */
        private val captions = mutableListOf<IntRange>()
        private var captionStart: Int? = null
        private var captionDepth = 0
        /** Ids seen since the last paragraph was numbered: they point at the next sentence to be numbered. */
        private val pending = mutableListOf<String>()

        fun anchor(id: String) {
            if (id !in resolved && id !in pending) pending += id
        }

        /** Every id → its sentence number; ids after the last text point just past the end. */
        fun anchors(): Map<String, Int> {
            pending.forEach { resolved.putIfAbsent(it, nextSentence) }
            pending.clear()
            return resolved
        }

        fun append(raw: String) {
            for (c in raw) {
                when (c) {
                    '­', '​', '﻿' -> Unit                          // soft hyphen, zero-width chars: drop
                    ' ', ' ', ' ' -> pendingSpace = true           // non-breaking spaces count as spaces
                    else -> if (c.isWhitespace()) {
                        pendingSpace = true
                    } else {
                        if (dropCap != null) settleDropCap(c)
                        if (pendingSpace && text.isNotEmpty()) text.append(' ')
                        pendingSpace = false
                        text.append(c)
                    }
                }
            }
        }

        fun openCaption() {
            if (captionDepth++ == 0) captionStart = text.length
        }

        fun closeCaption() {
            if (captionDepth == 0) return
            if (--captionDepth == 0) captionStart?.let { if (text.length > it) captions += it until text.length }
            captionStart = null
        }

        fun lineBreak() {
            pendingSpace = true
        }

        /** A picture ends the text before it; text after it starts a new paragraph. */
        fun image(block: Block.Image) {
            flush()
            blocks += if (headingLevel != null) block.copy(heading = headingLevel) else block // RW4: a title drawn as a picture
        }

        // ---- Step 41h: decorated first letters ("drop caps") ----
        private var dropCap: Triple<Block.Image, String?, Boolean>? = null // the picture, its letter, a class/name hint
        private var restored = 0
        private var restoredAt = 0 // where in [text] the letter went (0, or after an opening quote mark: "“MY dear Lizzy")
        /** Drop-cap pictures whose letter couldn't be told (left as pictures). */
        val unknownDropCaps = mutableListOf<String>()

        fun atParagraphStart() = headingLevel == null && dropCap == null && text.all { it in OPENING_QUOTES }

        /** A picture first in a paragraph: held until its text shows whether it's the paragraph's first letter. */
        fun maybeDropCap(image: Block.Image, letter: String?, hinted: Boolean) {
            // (Nothing to end here: the paragraph so far is empty or just an opening quote mark, which stays with it)
            dropCap = Triple(image, letter, hinted)
            pendingSpace = false // a space before the picture means nothing; one after it does ("A FEW days")
        }

        /** The next character of text decides: a capital (or a space, then a capital) right after it = its first letter. */
        private fun settleDropCap(next: Char) {
            val (image, letter, hinted) = dropCap ?: return
            dropCap = null
            // A capital straight after it ("W" + "HEN"), or a word after a space when the letter is a word itself ("“I" + " hope")
            val isFirstLetter = next.isUpperCase() || (pendingSpace && letter?.lastOrNull() in WORD_LETTERS)
            if (isFirstLetter && letter != null) {
                restoredAt = text.length
                text.append(letter)
                restored = letter.length + if (pendingSpace) 1 else 0 // (the space before the next word comes in too)
                return // the picture is the letter: it isn't shown again as a picture
            }
            if (isFirstLetter && hinted) unknownDropCaps += image.path
            blocks += image // an ordinary picture before the paragraph (as before Step 41h)
        }

        fun releaseDropCap() {
            dropCap?.let { (image, _, _) -> blocks += image }
            dropCap = null
        }

        fun sceneBreak() {
            flush()
            releaseDropCap()
            if (blocks.isNotEmpty() && blocks.last() != Block.SceneBreak) blocks += Block.SceneBreak
        }

        fun startBlock(level: Int?) {
            flush()
            releaseDropCap()
            if (level != null) headingLevel = level
        }

        fun endBlock(level: Int?) {
            flush()
            releaseDropCap()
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
                pending.forEach { resolved.putIfAbsent(it, nextSentence) }
                pending.clear()
                // Step 41h: sentence breaks are found in the text as it was before a decorated first letter was put back
                // ("RS. GARDINER’S…" split after "RS."), so no sentence number ever changes; the letter joins the first one
                // An opening quote mark before the letter was a sentence (and paragraph) of its own before Step 41h: it stays one
                val ranges = if (restored == 0) SentenceSplitter.split(content) else {
                    val after = restoredAt + restored
                    val rest = SentenceSplitter.split(content.substring(after)).mapIndexed { i, r ->
                        SentenceSplitter.Range(if (i == 0) restoredAt else r.start + after, r.end + after)
                    }
                    (if (restoredAt > 0) listOf(SentenceSplitter.Range(0, restoredAt)) else emptyList()) + rest
                }
                val sentences = ranges.map { range ->
                    Sentence(SentenceId(chapterIndex, nextSentence++), range.start, range.end)
                }
                val spans = styles.toList()
                // A caption still open at a flush (it spans blocks) counts up to here
                captionStart?.let { if (content.length > it) captions += it until content.length }
                blocks += headingLevel?.let { Block.Heading(it, content, sentences, spans, nameWithoutCaptions(content)) }
                    ?: Block.Paragraph(content, sentences, spans, restored, restoredAt)
            }
            text.setLength(0)
            styles.clear()
            restored = 0
            restoredAt = 0
            captions.clear()
            if (captionDepth > 0) captionStart = 0
            pendingSpace = false
        }

        /** The heading without its caption text; null if it has none (or nothing would be left). */
        private fun nameWithoutCaptions(content: String): String? {
            if (captions.isEmpty()) return null
            val kept = StringBuilder()
            content.forEachIndexed { i, c -> if (captions.none { i in it }) kept.append(c) }
            return kept.toString().replace(Regex("\\s+"), " ").trim().takeIf { it.any(Char::isLetterOrDigit) }
        }

        private fun addStyle(start: Int, end: Int, style: TextStyle) {
            // A style can start just before the space that joins it to earlier text ("thought, <i>not</i>"): skip that space
            var from = start
            while (from < end && text[from] == ' ') from++
            if (end > from) styles += StyleSpan(from, end, style)
        }
    }
}
