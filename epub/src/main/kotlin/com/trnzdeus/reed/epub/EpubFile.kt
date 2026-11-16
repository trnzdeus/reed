package com.trnzdeus.reed.epub

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.URLDecoder
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** What we learn about a book from inside its EPUB. */
data class EpubMetadata(
    val title: String?,
    /** Authors in the order the EPUB lists them (editors, translators etc. are left out when roles are given). */
    val authors: List<String>,
    /** The book's own ID (often a UUID or ISBN), used to spot the same book imported twice. */
    val identifier: String?,
    /** Path of the cover image INSIDE the EPUB (e.g. "OEBPS/images/cover.jpg"), or null if there is none. */
    val coverPath: String?,
)

/** Problems that mean "we can't use this EPUB". */
sealed class EpubException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    /** Not a valid EPUB: not a ZIP, or the signposts (container.xml / OPF) are missing or broken. */
    class Invalid(message: String, cause: Throwable? = null) : EpubException(message, cause)

    /** Copy-protected (DRM). Reed only supports DRM-free books. */
    class Protected : EpubException("This EPUB is protected by DRM")
}

/**
 * An open EPUB file. An EPUB is a ZIP file; we read individual files ("entries") from it on demand,
 * without unpacking the whole book.
 *
 * Use it like: `EpubFile.open(file).use { epub -> epub.metadata() }`
 */
class EpubFile private constructor(private val zip: ZipFile) : Closeable {

    companion object {
        private const val CONTAINER_PATH = "META-INF/container.xml"
        private const val ENCRYPTION_PATH = "META-INF/encryption.xml"
        private const val RIGHTS_PATH = "META-INF/rights.xml"

        /** Encryption used only to scramble embedded fonts. Allowed: the text itself is still readable. */
        private val FONT_OBFUSCATION = setOf(
            "http://www.idpf.org/2008/embedding",
            "http://ns.adobe.com/pdf/enc#RC",
        )

        /** Opens an EPUB, checking it's a ZIP and not copy-protected. */
        fun open(file: File): EpubFile {
            val zip = try {
                ZipFile(file)
            } catch (e: ZipException) {
                throw EpubException.Invalid("Not a ZIP file", e)
            }
            val epub = EpubFile(zip)
            try {
                epub.checkNotProtected()
            } catch (e: Exception) {
                zip.close()
                throw e
            }
            return epub
        }
    }

    /** Reads the title, authors, identifier and cover location. */
    fun metadata(): EpubMetadata {
        val opfPath = findOpfPath()
        val opf = readXml(opfPath) ?: throw EpubException.Invalid("Package file missing: $opfPath")
        val opfFolder = opfPath.substringBeforeLast('/', missingDelimiterValue = "")

        val metadata = opf.firstByName("metadata") ?: throw EpubException.Invalid("No <metadata> in $opfPath")
        val manifestItems = opf.firstByName("manifest")?.childrenByName("item").orEmpty()

        return EpubMetadata(
            title = findTitle(metadata),
            authors = findAuthors(metadata),
            identifier = findIdentifier(opf, metadata),
            coverPath = findCover(opf, metadata, manifestItems, opfFolder),
        )
    }

    /**
     * The book's text, one spine item ("chapter") at a time, in reading order.
     * It's a Sequence: each chapter is only read when it's asked for, so the first one can be shown quickly.
     * Use it while the EpubFile is still open.
     *
     * Every spine item gets an index, even title pages or picture-only pages (which may have no blocks),
     * so the chapter numbers inside [SentenceId]s never shift.
     */
    fun chapters(): Sequence<Chapter> {
        val pkg = readPackage()
        // A chapter's name = the first name the table of contents gives its file
        val titles = rawTableOfContents(pkg).groupBy { it.path }.mapValues { (_, entries) -> entries.first().title }
        val sizes = HashMap<String, ImageSize.Size?>() // the same picture can appear many times (chapter icons)
        val landmarks = landmarks(pkg)
        return pkg.spinePaths.asSequence().mapIndexed { index, path ->
            val body = path?.let { readXml(it) }?.let { doc -> doc.firstByName("body") ?: doc }
            val anchors = HashMap<String, Int>()
            val notes = mutableListOf<String>()
            val blocks = body?.let {
                ChapterTextReader.read(it, index, path.substringBeforeLast('/', ""), { p -> sizes.getOrPut(p) { imageSize(p) } }, anchors, notes)
            }.orEmpty()
            Chapter(
                index = index,
                title = path?.let { titles[it] },
                blocks = blocks,
                label = PageLabel.guess(body, path, blocks, path?.let { landmarks[it] }),
                anchors = anchors,
                notes = notes,
            )
        }
    }

    /** A picture's size in pixels, read from the start of its file (null if it's missing or not a known format). */
    fun imageSize(path: String): ImageSize.Size? {
        val entry = zip.getEntry(path) ?: return null
        val prefix = zip.getInputStream(entry).use { it.readNBytes(ImageSize.PREFIX_BYTES) }
        return ImageSize.read(prefix)
    }

    /**
     * The book's table of contents, in its own order, with each entry pointing at a chapter (spine index).
     * Nested entries (parts → chapters) have a higher [TocEntry.depth]. Entries pointing at files that aren't in the
     * spine are left out. Empty if the book has no table of contents (then use [TableOfContents.fromSpine]).
     */
    fun tableOfContents(): List<TocEntry> {
        val pkg = readPackage()
        val spineIndexByPath = pkg.spinePaths.withIndex()
            .filter { it.value != null }
            .groupBy({ it.value!! }, { it.index })
            .mapValues { it.value.first() }
        return rawTableOfContents(pkg).mapNotNull { raw ->
            spineIndexByPath[raw.path]?.let { TocEntry(raw.title, it, raw.depth, raw.anchor) }
        }
    }

    // ---- the package (OPF) file, read once per use ----

    private class Package(
        val opfFolder: String,
        val opf: Document,
        val items: List<Element>,
        val spine: Element?,
        /** File path of each spine item, in reading order (null if the spine names an unknown item). */
        val spinePaths: List<String?>,
    )

    private fun readPackage(): Package {
        val opfPath = findOpfPath()
        val opf = readXml(opfPath) ?: throw EpubException.Invalid("Package file missing: $opfPath")
        val opfFolder = opfPath.substringBeforeLast('/', missingDelimiterValue = "")
        val items = opf.firstByName("manifest")?.childrenByName("item").orEmpty()
        val itemsById = items.associateBy { it.id() }
        val spine = opf.firstByName("spine")
        val spinePaths = spine?.childrenByName("itemref").orEmpty().map { ref ->
            itemsById[ref.attr("idref")]?.let { resolve(opfFolder, it.attr("href").substringBefore('#')) }
        }
        return Package(opfFolder, opf, items, spine, spinePaths)
    }

    /**
     * The book's own list of special pages, file path → (type, title): the OPF "guide" (EPUB 2) and the nav page's
     * "landmarks" (EPUB 3). E.g. "text/part0001.html" → ("dedication", "Dedication").
     */
    private fun landmarks(pkg: Package): Map<String, Pair<String, String>> {
        val result = LinkedHashMap<String, Pair<String, String>>()
        pkg.opf.firstByName("guide")?.childrenByName("reference").orEmpty().forEach { ref ->
            val href = ref.attr("href").substringBefore('#')
            if (href.isNotEmpty()) result.putIfAbsent(resolve(pkg.opfFolder, href), ref.attr("type") to ref.attr("title"))
        }
        pkg.items.firstOrNull { "nav" in it.attr("properties").split(' ') }?.let { navItem ->
            val navPath = resolve(pkg.opfFolder, navItem.attr("href"))
            val navFolder = navPath.substringBeforeLast('/', "")
            val nav = readXml(navPath)?.allByName("nav")?.firstOrNull { n ->
                n.attributes().any { it.key.substringAfter(':') == "type" && it.value == "landmarks" }
            }
            nav?.allByName("a").orEmpty().forEach { a ->
                val href = a.attr("href").substringBefore('#')
                val type = a.attributes().firstOrNull { it.key.substringAfter(':') == "type" && it.key.contains(':') }?.value.orEmpty()
                if (href.isNotEmpty() && type.isNotEmpty()) result.putIfAbsent(resolve(navFolder, href), type to a.text())
            }
        }
        return result
    }

    private data class RawTocEntry(val title: String, val path: String, val depth: Int, val anchor: String? = null)

    /**
     * Every table-of-contents entry, in order: name, file path, nesting depth.
     * EPUB 3 uses a "nav" page; EPUB 2 uses a toc.ncx file. Empty if the book has neither.
     * A link to a place inside a file ("chapter1.xhtml#part2") keeps that place as [RawTocEntry.anchor] (Step 41e).
     */
    private fun rawTableOfContents(pkg: Package): List<RawTocEntry> {
        fun clean(label: String) = label.replace(Regex("\\s+"), " ").trim()

        // EPUB 3: <item properties="nav"> → <nav epub:type="toc"> <ol><li><a href="chapter1.xhtml">Name</a> <ol>…</ol></li></ol>
        pkg.items.firstOrNull { "nav" in it.attr("properties").split(' ') }?.let { navItem ->
            val navPath = resolve(pkg.opfFolder, navItem.attr("href"))
            val navFolder = navPath.substringBeforeLast('/', "")
            val tocNav = readXml(navPath)?.allByName("nav")?.let { navs ->
                navs.firstOrNull { n -> n.attributes().any { it.key.substringAfter(':') == "type" && it.value == "toc" } }
                    ?: navs.firstOrNull()
            }
            val entries = tocNav?.allByName("a").orEmpty().mapNotNull { a ->
                val href = a.attr("href").substringBefore('#')
                val anchor = a.attr("href").substringAfter('#', "").takeIf { it.isNotEmpty() }
                val title = clean(a.text())
                if (href.isEmpty() || title.isEmpty()) return@mapNotNull null
                // Depth = how many lists this link sits inside, minus the outer one
                val depth = (a.parents().takeWhile { it != tocNav }.count { it.localName == "ol" || it.localName == "ul" } - 1)
                    .coerceAtLeast(0)
                RawTocEntry(title, resolve(navFolder, href), depth, anchor)
            }
            if (entries.isNotEmpty()) return entries
        }

        // EPUB 2: <spine toc="ncx"> → toc.ncx → <navPoint><navLabel><text>Name</text></navLabel><content src="…"/> (nested)
        val ncxItem = pkg.items.firstOrNull { it.id() == pkg.spine?.attr("toc") }
            ?: pkg.items.firstOrNull { it.attr("media-type") == "application/x-dtbncx+xml" }
            ?: return emptyList()
        val ncxPath = resolve(pkg.opfFolder, ncxItem.attr("href"))
        val ncxFolder = ncxPath.substringBeforeLast('/', "")
        return readXml(ncxPath)?.allByName("navPoint").orEmpty().mapNotNull { point ->
            val title = clean(point.childrenByName("navLabel").firstOrNull()?.allByName("text")?.firstOrNull()?.text().orEmpty())
            val fullSrc = point.childrenByName("content").firstOrNull()?.attr("src").orEmpty()
            val src = fullSrc.substringBefore('#')
            val anchor = fullSrc.substringAfter('#', "").takeIf { it.isNotEmpty() }
            if (title.isEmpty() || src.isEmpty()) return@mapNotNull null
            val depth = point.parents().count { it.localName == "navPoint" }
            RawTocEntry(title, resolve(ncxFolder, src), depth, anchor)
        }
    }

    /**
     * Streams one file out of the EPUB into [out]. Returns the number of bytes copied.
     * Stops with an error if the entry is bigger than [maxBytes] (protects against huge or broken files).
     */
    fun copyEntry(path: String, out: OutputStream, maxBytes: Long = 20L * 1024 * 1024): Long {
        val entry = zip.getEntry(path) ?: throw IOException("No such file in the EPUB: $path")
        zip.getInputStream(entry).use { input ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw IOException("$path is larger than $maxBytes bytes")
                out.write(buffer, 0, n)
            }
            return total
        }
    }

    override fun close() = zip.close()

    // ---- the signposts ----

    /** META-INF/container.xml says where the package (OPF) file is. */
    private fun findOpfPath(): String {
        val container = readXml(CONTAINER_PATH) ?: throw EpubException.Invalid("$CONTAINER_PATH is missing")
        val rootFiles = container.allByName("rootfile")
        val rootFile = rootFiles.firstOrNull { it.attr("media-type") == "application/oebps-package+xml" }
            ?: rootFiles.firstOrNull()
        val path = rootFile?.attr("full-path")?.trim().orEmpty()
        if (path.isEmpty()) throw EpubException.Invalid("$CONTAINER_PATH doesn't name a package file")
        return path
    }

    private fun checkNotProtected() {
        if (zip.getEntry(RIGHTS_PATH) != null) throw EpubException.Protected()
        val encryption = readXml(ENCRYPTION_PATH) ?: return
        val methods = encryption.allByName("EncryptionMethod").map { it.attr("Algorithm").trim() }
        if (methods.any { it !in FONT_OBFUSCATION }) throw EpubException.Protected()
    }

    // ---- metadata details ----

    private fun findTitle(metadata: Element): String? {
        val titles = metadata.childrenByName("title").filter { it.text().isNotBlank() }
        // EPUB 3 can mark which title is the "main" one: <meta refines="#t1" property="title-type">main</meta>
        val mainId = refinements(metadata, "title-type").entries.firstOrNull { it.value == "main" }?.key
        val main = titles.firstOrNull { mainId != null && it.id() == mainId } ?: titles.firstOrNull()
        return main?.text()?.cleanSpaces()
    }

    private fun findAuthors(metadata: Element): List<String> {
        val creators = metadata.childrenByName("creator").filter { it.text().isNotBlank() }
        val epub3Roles = refinements(metadata, "role")
        fun roleOf(creator: Element): String? =
            creator.attributes().firstOrNull { it.key.substringAfter(':') == "role" }?.value // EPUB 2: opf:role="aut"
                ?: epub3Roles[creator.id()]                                                // EPUB 3: <meta refines>
        val withRoles = creators.filter { roleOf(it) != null }
        val authors = if (withRoles.isEmpty()) creators else creators.filter { roleOf(it) == "aut" }
        return authors.map { it.text().cleanSpaces() }.distinct()
    }

    private fun findIdentifier(opf: Document, metadata: Element): String? {
        val identifiers = metadata.childrenByName("identifier").filter { it.text().isNotBlank() }
        val uniqueId = opf.firstByName("package")?.attr("unique-identifier").orEmpty()
        val chosen = identifiers.firstOrNull { uniqueId.isNotEmpty() && it.id() == uniqueId } ?: identifiers.firstOrNull()
        return chosen?.text()?.trim()
    }

    private fun findCover(opf: Document, metadata: Element, items: List<Element>, opfFolder: String): String? {
        fun isImage(item: Element) = item.attr("media-type").startsWith("image/")
        fun pathOf(item: Element) = resolve(opfFolder, item.attr("href"))

        // 1. EPUB 3: <item properties="cover-image" .../>
        items.firstOrNull { "cover-image" in it.attr("properties").split(' ') }?.let { return existing(pathOf(it)) }

        // 2. EPUB 2: <meta name="cover" content="ITEM-ID"/> (some books put the file path in content instead)
        val metaCover = metadata.childrenByName("meta").firstOrNull { it.attr("name") == "cover" }?.attr("content")
        if (!metaCover.isNullOrBlank()) {
            items.firstOrNull { it.id() == metaCover && isImage(it) }?.let { return existing(pathOf(it)) }
            items.firstOrNull { it.attr("href") == metaCover && isImage(it) }?.let { return existing(pathOf(it)) }
        }

        // 3. An image whose id or file name says "cover"
        items.firstOrNull { isImage(it) && ("cover" in it.id().lowercase() || "cover" in it.attr("href").lowercase()) }
            ?.let { return existing(pathOf(it)) }

        // 4. The guide's cover page: use the first picture on that page
        val coverPage = opf.firstByName("guide")?.childrenByName("reference")?.firstOrNull { it.attr("type") == "cover" }
        if (coverPage != null) {
            val pagePath = resolve(opfFolder, coverPage.attr("href").substringBefore('#'))
            val page = readXml(pagePath)
            val src = page?.allByName("img")?.firstOrNull()?.attr("src")
                ?: page?.allByName("image")?.firstOrNull()?.attributes()?.firstOrNull { it.key.endsWith("href") }?.value
            if (!src.isNullOrBlank()) return existing(resolve(pagePath.substringBeforeLast('/', ""), src))
        }
        return null
    }

    /** EPUB 3 "refines" metadata: <meta refines="#id" property="X">value</meta> → map of id → value. */
    private fun refinements(metadata: Element, property: String): Map<String, String> =
        metadata.childrenByName("meta")
            .filter { it.attr("property") == property && it.attr("refines").startsWith("#") }
            .associate { it.attr("refines").removePrefix("#") to it.text().trim() }

    /** Only report a cover if the file really is in the EPUB. */
    private fun existing(path: String): String? = path.takeIf { zip.getEntry(it) != null }

    // ---- small helpers ----

    /** Reads an XML file from the EPUB, or null if it isn't there. */
    private fun readXml(path: String): Document? {
        val entry = zip.getEntry(path) ?: return null
        return zip.getInputStream(entry).use { Jsoup.parse(it, "UTF-8", "", Parser.xmlParser()) }
    }

    private fun String.cleanSpaces() = replace(Regex("\\s+"), " ").trim()
}

/** Tag name without its prefix: "dc:title" → "title", "opf:meta" → "meta". */
private val Element.localName: String get() = tagName().substringAfter(':')

private fun Element.childrenByName(name: String): List<Element> = children().filter { it.localName == name }

private fun Element.allByName(name: String): List<Element> = getAllElements().filter { it.localName == name }

private fun Element.firstByName(name: String): Element? = getAllElements().firstOrNull { it.localName == name }

/**
 * Turns a link written inside the EPUB into a path inside the ZIP.
 * resolve("OEBPS", "../Images/My%20Cover.jpg") → "Images/My Cover.jpg"
 */
internal fun resolve(baseFolder: String, href: String): String {
    val decoded = try {
        URLDecoder.decode(href.replace("+", "%2B"), "UTF-8")
    } catch (e: IllegalArgumentException) {
        href // not valid %-encoding: use it as written
    }
    val parts = ArrayDeque<String>()
    (if (decoded.startsWith("/")) decoded.split('/') else (baseFolder.split('/') + decoded.split('/')))
        .forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> parts.removeLastOrNull()
                else -> parts.addLast(part)
            }
        }
    return parts.joinToString("/")
}
