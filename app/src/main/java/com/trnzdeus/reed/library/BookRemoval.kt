package com.trnzdeus.reed.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Removing a book, with Undo. "Remove" only HIDES the book; nothing is deleted while "Removed … · Undo" shows. Only when
 * the Undo time is up (or the app leaves the screen) is [remove] called, which deletes it for good. So Undo needs to
 * bring nothing back: nothing was gone yet.
 *
 * One app-wide instance (ReedApplication), so the wait carries on if you leave the Library.
 *
 * @param remove deletes the book for good (database and files)
 */
class BookRemoval(
    private val scope: CoroutineScope,
    private val undoMs: Long = UNDO_MS,
    private val remove: suspend (bookId: String) -> Unit,
) {
    /** A book waiting to be removed (hidden, with Undo shown), or null. */
    data class Pending(val bookId: String, val title: String)

    private val _pending = MutableStateFlow<Pending?>(null)
    val pending: StateFlow<Pending?> = _pending.asStateFlow()

    /** Books the Library must not show: the one waiting, and those removed (or being removed) since the app started. */
    private val _hidden = MutableStateFlow<Set<String>>(emptySet())
    val hidden: StateFlow<Set<String>> = _hidden.asStateFlow()

    private var timer: Job? = null

    /** Hides [bookId] now; removes it for good in [undoMs] unless [undo] is called. A book already waiting goes at once. */
    fun request(bookId: String, title: String) {
        commitNow()
        _pending.value = Pending(bookId, title)
        _hidden.update { it + bookId }
        timer = scope.launch {
            delay(undoMs)
            commitNow()
        }
    }

    /** Brings the waiting book back (nothing had been deleted). */
    fun undo() {
        val p = _pending.value ?: return
        timer?.cancel()
        timer = null
        _pending.value = null
        _hidden.update { it - p.bookId }
    }

    /** Removes the waiting book right away (time's up, the app is leaving the screen, or another book is removed). */
    fun commitNow() {
        val p = _pending.value ?: return
        timer?.cancel()
        timer = null
        _pending.value = null // no Undo from here on; the book stays hidden until it's gone from the database
        scope.launch {
            // On success the id simply stays hidden (ids are never reused), so the book can't flash back for the
            // moment before the database's change reaches the Library
            try {
                remove(p.bookId)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("BookRemoval", "Couldn't remove ${p.bookId}", e)
                _hidden.update { it - p.bookId } // it shows again: nothing is hidden away without being removed
            }
        }
    }

    companion object {
        const val UNDO_MS = 5_000L
    }
}
