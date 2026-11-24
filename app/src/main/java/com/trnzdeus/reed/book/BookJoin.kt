package com.trnzdeus.reed.book

import android.net.Uri
import com.trnzdeus.reed.data.importing.ImportProgress
import com.trnzdeus.reed.data.importing.ImportResult
import com.trnzdeus.reed.data.importing.JoinAudio
import com.trnzdeus.reed.data.importing.PrepareResult
import com.trnzdeus.reed.data.importing.PreparedEpub

/** Step 43: which half is being added to the open book. */
enum class JoinHalf { EBOOK, AUDIOBOOK }

/**
 * The "join the other half" confirm panel (design.md "Pair later"): the picked file(s), and the title they give when
 * it clearly isn't the book's ([mismatchTitle]: then the panel's sentence says so; Join stays available).
 * [copying] = how far the copy has got (0–1) once Join was tapped, else null.
 */
data class JoinUi(
    val bookId: String,
    val adding: JoinHalf,
    val fileName: String,
    val fileCount: Int = 1,
    val totalMs: Long? = null,
    val mismatchTitle: String? = null,
    val copying: Float? = null,
)

/** Something the Book screen says after a join (or a picked file that can't be joined). */
sealed interface JoinEvent {
    /** [bookId] now has both halves; [adding] is the half that was added. */
    data class Joined(val bookId: String, val adding: JoinHalf) : JoinEvent

    /** The chapter you're in (synced first after a join) is ready: the toast "Synced · chapter [number] ready". */
    data class FirstChapterReady(val bookId: String, val number: Int?) : JoinEvent

    /** An audiobook that gained its text: its chapter is synced, so the page glides to the sentence spoken at the saved time. */
    data class GlideTo(val bookId: String, val sentence: com.trnzdeus.reed.epub.SentenceId) : JoinEvent

    data class NotAnEpub(val fileName: String) : JoinEvent
    data class Protected(val fileName: String) : JoinEvent
    data class AlreadyInLibrary(val title: String) : JoinEvent
    data class UnsupportedAudio(val fileName: String) : JoinEvent
    data object NotEnoughSpace : JoinEvent
    data class Failed(val fileName: String?) : JoinEvent
}

/** What a join needs from the app (the importer and the after-care), so the Book screen can be tested without them. */
interface Joiner {
    suspend fun prepareEbook(uri: Uri): PrepareResult
    suspend fun prepareAudio(uris: List<Uri>): JoinAudio
    fun discard(epub: PreparedEpub)
    suspend fun joinEbook(bookId: String, epub: PreparedEpub): ImportResult
    suspend fun joinAudio(bookId: String, uris: List<Uri>, onProgress: (ImportProgress) -> Unit): ImportResult

    /** Everything that remembered the book's old half looks again (chapters, caches, the queue, the word index). */
    suspend fun afterJoin(bookId: String)

    /** The one-time "How should Reed prepare your books?" was never answered. */
    suspend fun mustAskPrepare(): Boolean
}
