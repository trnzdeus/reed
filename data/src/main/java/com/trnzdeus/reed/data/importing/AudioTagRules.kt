package com.trnzdeus.reed.data.importing

/**
 * One audio file's own tags (Step 42b), as read at import: MP3 ID3 or M4B/M4A atoms. Any of them may be missing.
 * [track] is the tag as written ("3", "3/7").
 */
data class AudioTags(
    val fileName: String,
    val album: String? = null,
    val albumArtist: String? = null,
    val artist: String? = null,
    val title: String? = null,
    val track: String? = null,
)

/**
 * Plain rules for an audiobook imported on its own (Step 42b): its title and author from the files' tags, their order,
 * and tidy chapter names. No Android here, so they're tested on the Mac.
 */
object AudioTagRules {

    /** Longer titles are cut here (a tag can hold anything); the screens show at most 2 lines anyway. */
    const val MAX_TITLE = 300

    /**
     * The book's title: the album most files say; else (a single file) its own title tag; else the tidied file names
     * (what the files' names share, or the first one's).
     */
    fun title(files: List<AudioTags>): String {
        val fromTags = mostCommon(files.map { it.album }) ?: files.singleOrNull()?.title?.clean()
        val title = fromTags ?: nameFromFiles(files.map { it.fileName })
        return title.take(MAX_TITLE).trim().ifEmpty { "Untitled audiobook" }
    }

    /** The author: the album artist most files say, else the artist most files say, else none (""). */
    fun author(files: List<AudioTags>): String =
        (mostCommon(files.map { it.albumArtist }) ?: mostCommon(files.map { it.artist }) ?: "").take(MAX_TITLE)

    /** The value most files share (blank ones ignored); a tie goes to the one in the earliest file. Null if none has one. */
    fun mostCommon(values: List<String?>): String? {
        val present = values.mapNotNull { it.clean() }
        if (present.isEmpty()) return null
        val counts = present.groupingBy { it }.eachCount()
        val best = counts.values.max()
        return present.first { counts.getValue(it) == best }
    }

    /** "3" / "3/7" / " 03 " → 3; null if it isn't a track number. */
    fun trackNumber(tag: String?): Int? = tag?.trim()?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it >= 0 }

    /**
     * The files in listening order: by track number when every file has a different one, otherwise by name the way people
     * read numbers ("2" before "10", [ImportRules.naturalOrder]).
     */
    fun <T> inOrder(files: List<T>, name: (T) -> String, track: (T) -> String?): List<T> {
        val numbers = files.map { trackNumber(track(it)) }
        val byTrack = files.size > 1 && numbers.all { it != null } && numbers.toSet().size == files.size
        return if (byTrack) files.zip(numbers).sortedBy { it.second }.map { it.first }
        else files.sortedWith(compareBy(ImportRules.naturalOrder, name))
    }

    /**
     * A chapter's name, tidied: "1 - Into the Primitive" → "Into the Primitive", "03_The_Toil.mp3" → "The Toil".
     * Leading numbers and separators, underscores and the file extension go; if nothing would be left, the name is kept.
     */
    fun chapterName(name: String): String {
        val tidy = name.withoutAudioExtension()
            .replace('_', ' ')
            .replace(LEADING_NUMBER, "")
            .replace(SPACES, " ")
            .trim()
            .trim('-', '–', '—', '.', ':', ' ')
        return tidy.ifEmpty { name.trim() }
    }

    /** The name the files' names share ("Book - 01.mp3", "Book - 02.mp3" → "Book"), else the first one's, tidied. */
    fun nameFromFiles(names: List<String>): String {
        val words = names.map { it.withoutAudioExtension().replace('_', ' ').split(SPACES).filter(String::isNotBlank) }
        val shared = if (words.size > 1) {
            words.reduce { a, b -> a.zip(b).takeWhile { (x, y) -> x.equals(y, ignoreCase = true) }.map { it.first } }
                .joinToString(" ").trim().trim('-', '–', '—', '.', ':', ' ')
        } else ""
        return shared.takeIf { it.length >= 3 } ?: chapterName((names.firstOrNull() ?: "").withoutAudioExtension()).trim('-', '–', '—', '.', ' ')
    }

    /**
     * Step 43's duplicate check for audiobooks: the same book when the title and the author are the same (ignoring case
     * and spacing) and the total lengths are about the same (within 2%, and never stricter than a minute).
     */
    fun sameAudiobook(titleA: String, authorA: String, msA: Long?, titleB: String, authorB: String, msB: Long?): Boolean {
        if (msA == null || msB == null) return false
        if (titleA.normal() != titleB.normal() || authorA.normal() != authorB.normal()) return false
        val allowed = maxOf(60_000L, (maxOf(msA, msB) * 0.02).toLong())
        return kotlin.math.abs(msA - msB) <= allowed
    }

    private fun String.normal(): String = replace(SPACES, " ").trim().lowercase()

    /** A picture's file type from its first bytes: "png", "webp" or (anything else, almost always JPEG) "jpg". */
    fun pictureExtension(bytes: ByteArray): String = when {
        bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() -> "png"
        bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
        else -> "jpg"
    }

    private fun String?.clean(): String? = this?.replace(SPACES, " ")?.trim()?.takeIf { it.isNotEmpty() }

    private fun String.withoutAudioExtension(): String =
        if (ImportRules.extensionOf(this) in AUDIO_EXTENSIONS) substringBeforeLast('.') else this

    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "m4b")
    private val LEADING_NUMBER = Regex("^\\s*(track|chapter|ch)?\\s*\\d+\\s*([-–—.:)]\\s*)?", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")
}
