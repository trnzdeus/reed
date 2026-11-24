package com.trnzdeus.reed.data.comics

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * What Reed uses from a comic's ComicInfo.xml (Step 48b; the ComicRack format most comic tools write). Pure JVM (the XML
 * parser built into both Android and the Mac): tested on the Mac.
 *
 * @param pages the `<Pages><Page Image="n" …/>` entries by Image number (the n-th picture of the comic, 0 = the first)
 */
data class ComicInfo(
    val title: String? = null,
    val series: String? = null,
    val number: String? = null,
    val writer: String? = null,
    /** "YesAndRightToLeft": the comic is read right to left. ("Yes" alone means manga read left to right.) */
    val rightToLeft: Boolean = false,
    /** The picture marked Type="FrontCover", if any. */
    val frontCover: Int? = null,
    /** Each picture's Bookmark name ("Chapter 2"), by Image number. */
    val bookmarks: Map<Int, String> = emptyMap(),
) {
    /**
     * The comic's title from these fields: "Series #3: Title", "Series #3", "Series: Title", "Series" or "Title"; null when
     * there's neither a title nor a series (then the file or folder name is used).
     */
    val displayTitle: String?
        get() {
            val s = series
            val n = number?.let { if (it.startsWith("#")) it else "#$it" }
            return when {
                s != null && n != null && title != null -> "$s $n: $title"
                s != null && n != null -> "$s $n"
                s != null && title != null && title != s -> "$s: $title"
                s != null -> s
                else -> title
            }
        }

    companion object {
        /** Bigger than this is not a real ComicInfo.xml (they're a few KB): ignored. */
        const val MAX_BYTES = 1_000_000

        /**
         * Reads [bytes] as a ComicInfo.xml. Never throws: broken XML, a file that isn't one or anything odd gives null (the
         * comic is then named from its file names), and an odd field is just left out.
         */
        fun parse(bytes: ByteArray): ComicInfo? {
            if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
            return try {
                val root = builder().parse(ByteArrayInputStream(bytes)).documentElement ?: return null
                if (!root.tagName.equals("ComicInfo", ignoreCase = true)) return null
                fun text(name: String): String? = root.child(name)?.textContent?.clean()
                val pages = root.child("Pages")?.let { p -> p.childElements().filter { it.tagName.equals("Page", ignoreCase = true) } }.orEmpty()
                var cover: Int? = null
                val marks = mutableMapOf<Int, String>()
                for (page in pages) {
                    val image = page.getAttribute("Image").trim().toIntOrNull()?.takeIf { it in 0 until ComicPageWriter.MAX_PAGES } ?: continue
                    if (cover == null && page.getAttribute("Type").split(' ', ',').any { it.equals("FrontCover", ignoreCase = true) }) cover = image
                    page.getAttribute("Bookmark").clean()?.let { marks[image] = it.take(MAX_NAME) }
                }
                ComicInfo(
                    title = text("Title")?.take(MAX_NAME),
                    series = text("Series")?.take(MAX_NAME),
                    number = text("Number")?.take(16),
                    writer = text("Writer")?.take(MAX_NAME),
                    rightToLeft = text("Manga")?.equals("YesAndRightToLeft", ignoreCase = true) == true,
                    frontCover = cover,
                    bookmarks = marks,
                )
            } catch (e: Exception) {
                null
            } catch (e: StackOverflowError) {
                null
            }
        }

        private const val MAX_NAME = 200

        /** A parser that never reads anything outside the file: no DTDs, no external entities (a hostile file can't reach other files). */
        private fun builder() = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            isExpandEntityReferences = false
            trySet("http://apache.org/xml/features/disallow-doctype-decl", true)
            trySet("http://xml.org/sax/features/external-general-entities", false)
            trySet("http://xml.org/sax/features/external-parameter-entities", false)
            trySet("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            trySet(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        }.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> throw java.io.IOException("No external entities") }
            setErrorHandler(null)
        }

        private fun DocumentBuilderFactory.trySet(feature: String, on: Boolean) {
            try { setFeature(feature, on) } catch (e: Exception) { /* not every parser knows every feature */ }
        }

        private fun Element.childElements(): List<Element> =
            (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

        private fun Element.child(name: String): Element? = childElements().firstOrNull { it.tagName.equals(name, ignoreCase = true) }

        /** Trimmed, inner runs of spaces and line breaks made one space; blank = null. */
        private fun String.clean(): String? = trim().replace(Regex("\\s+"), " ").takeIf { it.isNotEmpty() }
    }
}
