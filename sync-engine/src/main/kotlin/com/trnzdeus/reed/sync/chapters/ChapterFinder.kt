package com.trnzdeus.reed.sync.chapters

/**
 * One chapter of the audiobook: THE shared result every chapter-finding method produces.
 *
 * Times are in whole-book audio time: milliseconds from the start of the first audio file, counting
 * the files one after another (the same time the progress bar shows). [endMs] is where the next chapter starts.
 *
 * @param title the audio's own name for it ("Chapter 3", "Opening Credits"), or null if it has none
 */
data class AudioChapter(val title: String?, val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = endMs - startMs
}

/**
 * What the chapter finder needs to know about one audio file.
 * @param name the file's name (used as a chapter title when there's no better one)
 * @param title the file's own title tag, if it has one
 * @param markers chapter markers embedded in this file (from [Mp4Chapters]), in this file's own time
 */
data class AudioFileInfo(
    val name: String,
    val durationMs: Long,
    val title: String? = null,
    val markers: List<AudioChapter> = emptyList(),
)

/**
 * Finds the audiobook's chapters with the easy methods ("adapters"):
 * 1. chapter markers embedded in the file (M4B / M4A), or
 * 2. one file per chapter (file order = chapter order).
 * Both give the same kind of list, so everything after this step doesn't care which one was used.
 */
object ChapterFinder {

    /**
     * The chapters, in order, or null when these easy methods can't tell: one single file without markers
     * (common for MP3). That case needs the estimate-and-listen method (a later step).
     */
    fun find(files: List<AudioFileInfo>): List<AudioChapter>? {
        if (files.isEmpty()) return null
        if (files.size == 1 && files[0].markers.size < 2) return null
        return FilePerChapter.chapters(files)
    }
}

/**
 * Adapter 2: one chapter per file, in file order. A file that has its own markers (e.g. a long book split into
 * "Part 1.m4b" and "Part 2.m4b") gives its marked chapters instead, moved along by the length of the files before it.
 */
object FilePerChapter {

    fun chapters(files: List<AudioFileInfo>): List<AudioChapter> {
        val result = mutableListOf<AudioChapter>()
        var offset = 0L
        for (file in files) {
            if (file.markers.size >= 2) {
                file.markers.forEach { marker ->
                    val start = marker.startMs.coerceIn(0L, file.durationMs)
                    val end = marker.endMs.coerceIn(start, file.durationMs)
                    result += AudioChapter(marker.title, offset + start, offset + end)
                }
            } else {
                result += AudioChapter(file.title?.takeIf { it.isNotBlank() } ?: nameWithoutExtension(file.name), offset, offset + file.durationMs)
            }
            offset += file.durationMs
        }
        return result
    }

    private fun nameWithoutExtension(name: String): String = name.substringAfterLast('/').substringBeforeLast('.')
}
