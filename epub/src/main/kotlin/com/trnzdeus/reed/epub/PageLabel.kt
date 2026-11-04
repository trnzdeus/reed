package com.trnzdeus.reed.epub

import org.jsoup.nodes.Element

/**
 * Guesses a name for a page of the book, for pages the table of contents doesn't list (Dawnshard's Dedication, say).
 * Four clues, best first:
 * 1. the book's own list of special pages: the "guide" (EPUB 2) or "landmarks" (EPUB 3), e.g. type "dedication";
 * 2. the page's own label for what it is, `epub:type="dedication"`;
 * 3. its first heading, if short ("Dedication", "Epigraph");
 * 4. its file name: `dedication.xhtml`, or publishers' short codes like `…_ded_r1.xhtml`.
 */
object PageLabel {

    /** [landmark] = the type and title the book's guide/landmarks give this page, if any. */
    fun guess(body: Element?, path: String?, blocks: List<Block>, landmark: Pair<String, String>? = null): String? =
        landmark?.let(::fromLandmark) ?: body?.let(::fromEpubType) ?: fromHeading(blocks) ?: path?.let(::fromFileName)

    /** ("dedication", "Dedication") → "Dedication"; an unknown type with a title → that title. "text"/"cover" → nothing. */
    internal fun fromLandmark(landmark: Pair<String, String>): String? {
        val (type, title) = landmark
        val key = type.lowercase().substringAfter(':')
        if (key in IGNORED_LANDMARKS) return null
        return EPUB_TYPES[key] ?: title.trim().takeIf { it.isNotEmpty() && it.length <= 40 }
    }

    private val IGNORED_LANDMARKS = setOf("text", "bodymatter", "cover", "start", "other.start")

    /** `epub:type` on the body or the first sections in it. Only kinds of page that are worth a name. */
    internal fun fromEpubType(body: Element): String? {
        val elements = listOf(body) + body.children().take(3).flatMap { listOf(it) + it.children().take(2) }
        for (element in elements) {
            val types = element.attributes().filter { it.key.substringAfter(':') == "type" && it.key.contains(':') }
                .flatMap { it.value.split(' ') }
            types.firstNotNullOfOrNull { EPUB_TYPES[it.lowercase()] }?.let { return it }
        }
        return null
    }

    internal fun fromHeading(blocks: List<Block>): String? {
        val heading = blocks.firstOrNull { it is Block.Heading || it is Block.Paragraph } as? Block.Heading ?: return null
        return heading.text.trim().takeIf { it.length in 2..40 }
    }

    /** "OEBPS/xhtml/Sand_9781250_ded_r1.xhtml" → "Dedication". */
    internal fun fromFileName(path: String): String? {
        val tokens = path.substringAfterLast('/').substringBeforeLast('.').lowercase()
            .split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        return tokens.firstNotNullOfOrNull { FILE_WORDS[it] }
    }

    private val EPUB_TYPES = mapOf(
        "dedication" to "Dedication",
        "epigraph" to "Epigraph",
        "foreword" to "Foreword",
        "preface" to "Preface",
        "introduction" to "Introduction",
        "acknowledgments" to "Acknowledgments",
        "acknowledgements" to "Acknowledgments",
        "afterword" to "Afterword",
        "prologue" to "Prologue",
        "epilogue" to "Epilogue",
        "copyright-page" to "Copyright",
        "titlepage" to "Title Page",
        "title-page" to "Title Page",
        "halftitlepage" to "Half Title",
        "seriespage" to "Also By",
        "toc" to "Contents",
        "glossary" to "Glossary",
        "appendix" to "Appendix",
        "colophon" to "Colophon",
        "contributors" to "About the Author",
    )

    private val FILE_WORDS = mapOf(
        "dedication" to "Dedication", "ded" to "Dedication",
        "epigraph" to "Epigraph",
        "foreword" to "Foreword", "preface" to "Preface", "introduction" to "Introduction", "intro" to "Introduction",
        "acknowledgments" to "Acknowledgments", "acknowledgements" to "Acknowledgments", "ack" to "Acknowledgments",
        "afterword" to "Afterword", "prologue" to "Prologue", "epilogue" to "Epilogue",
        "copyright" to "Copyright", "cop" to "Copyright",
        "titlepage" to "Title Page", "tp" to "Title Page",
        "alsoby" to "Also By", "adc" to "Also By",
        "toc" to "Contents", "contents" to "Contents",
        "ata" to "About the Author", "abouttheauthor" to "About the Author",
    )
}
