package com.trnzdeus.reed.data.importing

/**
 * Small, plain rules for importing. No Android here, so they're tested quickly on the Mac (src/test).
 */
object ImportRules {

    /** Free space we always leave on the phone after an import, so it never fills up completely. */
    const val SPARE_BYTES: Long = 50L * 1024 * 1024

    private val epubMimeTypes = setOf("application/epub+zip")
    private val audioExtensions = setOf("mp3", "m4a", "m4b")
    private val audioMimeTypes = setOf("audio/mpeg", "audio/mp3", "audio/mp4", "audio/x-m4a", "audio/x-m4b", "audio/m4b")

    fun extensionOf(fileName: String): String =
        fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()

    /** Name OR type says EPUB. (Some file apps label files oddly, so either is enough; the content is checked too.) */
    fun isEpub(fileName: String, mimeType: String?): Boolean =
        extensionOf(fileName) == "epub" || mimeType?.lowercase() in epubMimeTypes

    /** MP3, M4A or M4B, by name or by type. */
    fun isSupportedAudio(fileName: String, mimeType: String?): Boolean =
        extensionOf(fileName) in audioExtensions || mimeType?.lowercase() in audioMimeTypes

    /** Every EPUB is a ZIP file, and every ZIP file starts with the letters "PK" (its inventor's initials). */
    fun looksLikeZip(firstBytes: ByteArray): Boolean =
        firstBytes.size >= 2 && firstBytes[0] == 'P'.code.toByte() && firstBytes[1] == 'K'.code.toByte()

    /**
     * A temporary title until we read the real one from inside the EPUB (next step).
     * "Dawnshard_ From the Stormlight Archive -.epub" → "Dawnshard From the Stormlight Archive"
     */
    fun titleFromFileName(fileName: String): String {
        val withoutExtension = if ('.' in fileName) fileName.substringBeforeLast('.') else fileName
        val tidy = withoutExtension
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('-', '–', '—', ' ', '.')
            .trim()
        return tidy.ifEmpty { "Untitled book" }
    }

    fun hasEnoughSpace(neededBytes: Long, availableBytes: Long, spareBytes: Long = SPARE_BYTES): Boolean =
        neededBytes + spareBytes <= availableBytes

    /**
     * Sorts names the way people read numbers: "Chapter 2" before "Chapter 10"
     * (a plain alphabetical sort would put "10" before "2"). Used for multi-file audiobooks,
     * where the file order is the chapter order.
     */
    val naturalOrder: Comparator<String> = Comparator { a, b -> compareNatural(a, b) }

    private fun compareNatural(a: String, b: String): Int {
        val partsA = splitNumbers(a)
        val partsB = splitNumbers(b)
        for (i in 0 until minOf(partsA.size, partsB.size)) {
            val pa = partsA[i]
            val pb = partsB[i]
            val na = pa.toBigIntegerOrNull()
            val nb = pb.toBigIntegerOrNull()
            val result = if (na != null && nb != null) na.compareTo(nb) else pa.compareTo(pb, ignoreCase = true)
            if (result != 0) return result
        }
        return partsA.size.compareTo(partsB.size).takeIf { it != 0 } ?: a.compareTo(b)
    }

    /** "Part 10b.mp3" → ["Part ", "10", "b.mp3"] */
    private fun splitNumbers(s: String): List<String> = Regex("\\d+|\\D+").findAll(s).map { it.value }.toList()
}
