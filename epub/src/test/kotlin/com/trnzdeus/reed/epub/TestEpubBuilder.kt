package com.trnzdeus.reed.epub

import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds tiny EPUB files for tests, so no real (copyrighted) books are ever needed or committed.
 *
 * An EPUB is just a ZIP with:
 *  - "mimetype"                → the text "application/epub+zip" (stored first, uncompressed)
 *  - "META-INF/container.xml"  → points to the package (OPF) file
 *  - the OPF file              → metadata (title, author…), manifest (every file), spine (reading order)
 *  - the content               → XHTML chapters, images, styles
 */
class TestEpubBuilder(private val files: MutableMap<String, ByteArray> = linkedMapOf()) {

    fun file(path: String, text: String) = apply { files[path] = text.toByteArray() }
    fun file(path: String, bytes: ByteArray) = apply { files[path] = bytes }
    fun remove(path: String) = apply { files.remove(path) }

    fun container(opfPath: String) = file(
        "META-INF/container.xml",
        """
        <?xml version="1.0"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles><rootfile full-path="$opfPath" media-type="application/oebps-package+xml"/></rootfiles>
        </container>
        """.trimIndent(),
    )

    /** Writes the EPUB into [folder] and returns the file. */
    fun writeTo(folder: File, name: String = "test.epub"): File {
        val out = File(folder, name)
        ZipOutputStream(out.outputStream()).use { zip ->
            // The mimetype entry must come first and be stored without compression (EPUB rule)
            val mimetype = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimetype.size.toLong()
                compressedSize = mimetype.size.toLong()
                crc = CRC32().apply { update(mimetype) }.value
            })
            zip.write(mimetype)
            zip.closeEntry()
            files.forEach { (path, bytes) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out
    }

    companion object {
        /** A real, valid 1×1 pixel PNG image (67 bytes). */
        val TINY_PNG: ByteArray = intArrayOf(
            0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4,
            0x89, 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54, 0x78, 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4, 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE,
            0x42, 0x60, 0x82,
        ).map { it.toByte() }.toByteArray()

        private const val CHAPTER = """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>Chapter 1</title></head>
<body><h1>Chapter 1</h1><p>It was a quiet morning. The kettle sang.</p></body></html>"""

        /** EPUB 3 style: OPF inside OEBPS/, cover marked with properties="cover-image". */
        fun epub3(
            title: String = "The Tiny Test Book",
            author: String = "Ada Example",
            withCover: Boolean = true,
        ): TestEpubBuilder {
            val coverItem = if (withCover) """<item id="cover-img" href="images/cover.png" media-type="image/png" properties="cover-image"/>""" else ""
            val builder = TestEpubBuilder()
                .container("OEBPS/content.opf")
                .file(
                    "OEBPS/content.opf",
                    """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:identifier id="bookid">urn:uuid:11111111-2222-3333-4444-555555555555</dc:identifier>
                        <dc:title id="t1">$title</dc:title>
                        <meta refines="#t1" property="title-type">main</meta>
                        <dc:creator id="c1">$author</dc:creator>
                        <meta refines="#c1" property="role" scheme="marc:relators">aut</meta>
                        <dc:language>en</dc:language>
                      </metadata>
                      <manifest>
                        <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                        <item id="ch1" href="text/chapter1.xhtml" media-type="application/xhtml+xml"/>
                        $coverItem
                      </manifest>
                      <spine><itemref idref="ch1"/></spine>
                    </package>
                    """.trimIndent(),
                )
                .file("OEBPS/text/chapter1.xhtml", CHAPTER)
            if (withCover) builder.file("OEBPS/images/cover.png", TINY_PNG)
            return builder
        }

        /** EPUB 2 style, like Calibre makes: OPF at the top, <meta name="cover">, opf:role, an extra contributor. */
        fun epub2Calibre(): TestEpubBuilder = TestEpubBuilder()
            .container("content.opf")
            .file(
                "content.opf",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="uuid_id">
                  <metadata xmlns:opf="http://www.idpf.org/2007/opf" xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>Second Test: A Subtitle</dc:title>
                    <dc:creator opf:role="aut" opf:file-as="Writer, Wren">Wren   Writer</dc:creator>
                    <dc:creator opf:role="edt">Ed Editor</dc:creator>
                    <dc:contributor opf:role="bkp">calibre (5.4.2)</dc:contributor>
                    <dc:identifier opf:scheme="ISBN">9780000000001</dc:identifier>
                    <dc:identifier id="uuid_id" opf:scheme="uuid">aaaa-bbbb</dc:identifier>
                    <meta name="cover" content="cover"/>
                  </metadata>
                  <manifest>
                    <item id="cover" href="cover.jpeg" media-type="image/jpeg"/>
                    <item id="p1" href="text/part0001.html" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine><itemref idref="p1"/></spine>
                </package>
                """.trimIndent(),
            )
            .file("cover.jpeg", TINY_PNG) // the bytes don't matter for metadata tests
            .file("text/part0001.html", CHAPTER)
    }
}
