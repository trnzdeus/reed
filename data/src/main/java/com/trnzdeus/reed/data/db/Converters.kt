package com.trnzdeus.reed.data.db

import androidx.room.TypeConverter

/**
 * A database column can only hold simple things (text, numbers). These two functions teach Room
 * how to store a list of audio file paths in one text column, and how to turn it back into a list.
 *
 * Paths are joined with a line break. That's safe because the paths are inside the app's own storage
 * (we choose the file names), so they never contain line breaks.
 */
class Converters {
    @TypeConverter
    fun pathsToText(paths: List<String>): String = paths.joinToString(separator = "\n")

    @TypeConverter
    fun textToPaths(text: String): List<String> = if (text.isEmpty()) emptyList() else text.split("\n")
}
