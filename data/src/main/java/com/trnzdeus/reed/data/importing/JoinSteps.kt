package com.trnzdeus.reed.data.importing

import java.io.File

/**
 * Step 43: the order of a join (adding the missing half to a book), so it's all or nothing. The steps are passed in, so
 * a test can make any of them fail.
 *  1. [stage]: copy the new files into a temporary folder inside the book's folder;
 *  2. [moveIn]: move each one in beside the book's files, under names that can't clash with what's there;
 *  3. [save]: ONE database transaction changes the book's row;
 *  4. only once that's saved, [afterSaved] (e.g. delete the cover the book no longer uses).
 * If 1–3 fail (or are cancelled), every new file is deleted again ([discard]) and the book's row is as it was, because
 * the transaction either saved everything or nothing.
 */
object JoinSteps {

    suspend fun <T> run(
        stage: suspend () -> List<File>,
        moveIn: (File) -> File,
        save: suspend (List<File>) -> T,
        afterSaved: () -> Unit,
        discard: (List<File>) -> Unit,
    ): T {
        val made = mutableListOf<File>()
        var saved = false
        try {
            val staged = stage()
            made += staged
            val moved = staged.map { file -> moveIn(file).also { made += it } } // each one remembered, so a failure halfway still cleans up
            val result = save(moved)
            saved = true
            runCatching(afterSaved) // the join is saved: tidying up can't undo it
            return result
        } finally {
            if (!saved) discard(made)
        }
    }

    /** A name for [wanted] that isn't taken in [folder] ("cover.jpg" → "cover-2.jpg", "cover-3.jpg"…). */
    fun freeName(folder: File, wanted: String): String {
        if (!File(folder, wanted).exists()) return wanted
        val dot = wanted.lastIndexOf('.')
        val base = if (dot > 0) wanted.substring(0, dot) else wanted
        val ext = if (dot > 0) wanted.substring(dot) else ""
        return generateSequence(2) { it + 1 }.map { "$base-$it$ext" }.first { !File(folder, it).exists() }
    }
}
