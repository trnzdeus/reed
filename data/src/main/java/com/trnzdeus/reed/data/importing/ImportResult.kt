package com.trnzdeus.reed.data.importing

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

/** Result of checking the chosen EPUB before asking for the audio. */
sealed interface EpubCheck {
    data class Ok(val file: PickedFile) : EpubCheck
    data class NotAnEpub(val fileName: String) : EpubCheck
    data class Unreadable(val fileName: String?) : EpubCheck
}

/** Every way an import can end. The screen turns each one into a friendly message. */
sealed interface ImportResult {
    data class Success(val bookId: String, val title: String) : ImportResult
    data class NotAnEpub(val fileName: String) : ImportResult
    data class UnsupportedAudio(val fileName: String) : ImportResult
    data object NoAudioChosen : ImportResult
    data class NotEnoughSpace(val neededBytes: Long, val availableBytes: Long) : ImportResult
    /** Something else went wrong, e.g. a file couldn't be read. [fileName] is the file involved, if known. */
    data class Failed(val fileName: String?) : ImportResult
}
