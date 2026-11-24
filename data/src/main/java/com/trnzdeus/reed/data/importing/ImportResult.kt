package com.trnzdeus.reed.data.importing

import java.io.File

/** How far the copy has got. [totalBytes] is null if the file app didn't tell us the size. */
data class ImportProgress(
    val fileName: String,
    val fileNumber: Int,
    val fileCount: Int,
    val copiedBytes: Long,
    val totalBytes: Long?,
)

/** A file the user picked, with what we could learn about it. */
data class PickedFile(val name: String, val sizeBytes: Long?, val mimeType: String?)

/**
 * An EPUB that has been checked and read (step 1 of import), waiting for its audio (step 2).
 * Its file sits in a temporary folder until the import finishes or is cancelled.
 */
class PreparedEpub internal constructor(
    internal val tempFile: File,
    /** File name as the user saw it in the picker. */
    val fileName: String,
    /** Real title from inside the EPUB (or the tidied file name if the EPUB has none). */
    val title: String,
    /** Author(s) as one line; empty if the EPUB doesn't say. */
    val author: String,
    internal val identifier: String?,
    internal val sha256: String,
    internal val coverPathInEpub: String?,
)

/**
 * Step 42: the audio files picked in the "Add a book" panel, described before anything is copied.
 * [totalMs] = their total length (null if any length couldn't be read); [unsupported] = the first file that isn't
 * MP3 / M4A / M4B, if any.
 */
data class AudioChoice(val uris: List<android.net.Uri>, val files: List<PickedFile>, val unsupported: String?, val totalMs: Long?)

/** Result of step 1: checking and reading the chosen EPUB. */
sealed interface PrepareResult {
    data class Ready(val epub: PreparedEpub) : PrepareResult
    data class NotAnEpub(val fileName: String) : PrepareResult
    data class Protected(val fileName: String) : PrepareResult
    data class AlreadyInLibrary(val title: String) : PrepareResult
    data class Unreadable(val fileName: String?) : PrepareResult
}

/** Every way the full import (step 2) can end. The screen turns each one into a friendly message. */
sealed interface ImportResult {
    data class Success(val bookId: String, val title: String) : ImportResult
    data class UnsupportedAudio(val fileName: String) : ImportResult
    data class NotEnoughSpace(val neededBytes: Long, val availableBytes: Long) : ImportResult
    data class AlreadyInLibrary(val title: String) : ImportResult
    /** Something else went wrong, e.g. a file couldn't be read. [fileName] is the file involved, if known. */
    data class Failed(val fileName: String?) : ImportResult
    /** A comic archive that can't be added (Step 49): locked, split, damaged, too big… */
    data class ComicCantOpen(val problem: ComicProblem) : ImportResult
}

/** Why a comic can't be added (Step 49); each has its own sentence in the Library. */
enum class ComicProblem { PROTECTED, SPLIT, DAMAGED, TOO_BIG, NOT_A_COMIC, NO_PAGES }

/** Step 43: audio picked to join an ebook-only book; [tagTitle] = the album its tags say (null if none). */
data class JoinAudio(val choice: AudioChoice, val tagTitle: String?)
