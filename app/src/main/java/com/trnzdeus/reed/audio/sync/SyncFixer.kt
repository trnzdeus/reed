package com.trnzdeus.reed.audio.sync

import android.util.Log
import com.trnzdeus.reed.audio.ChapterLoader
import com.trnzdeus.reed.data.SyncFixStep
import com.trnzdeus.reed.data.SyncLogEvent
import com.trnzdeus.reed.data.SyncLogKind
import com.trnzdeus.reed.data.SyncLogRules
import com.trnzdeus.reed.data.SyncReportChoice
import com.trnzdeus.reed.data.SyncReportOutcome
import com.trnzdeus.reed.data.SyncReportStatus
import com.trnzdeus.reed.data.SyncReports
import com.trnzdeus.reed.data.SyncStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * W10 "Try a fix" (design.md "Sync problem reports"): for one reported chapter, on the phone, playback never stops:
 * 1. re-listen to its opening (R3's listening check, its saved verdict forgotten first), which re-pairs it when the
 *    listening is clearly strong (the same rule as R3; else the chapter stays / becomes SYNC UNSURE);
 * 2. re-sync it in the background ("Re-sync this chapter": the old sync stays in use until the new one is saved);
 * 3. compare: re-paired? sentence starts moved? Saved into the report with what was tried; [done] tells the screen.
 * The fix carries on when the panel is closed (it runs in the app's scope).
 */
class SyncFixer(
    private val scope: CoroutineScope,
    private val reports: SyncReports,
    private val chapterLoader: ChapterLoader,
    private val store: SyncStore,
    private val queue: SyncQueue,
    private val openingPass: OpeningPass?,
    /** Asks for the chapter's re-sync ([BookPreparing.resync]). */
    private val resync: suspend (bookId: String, audioChapter: Int) -> Unit,
    /** How long to wait for the re-sync before giving up (the queue retries a failed chapter after 30 s, 2 and 10 min). */
    private val resyncTimeoutMs: Long = 15 * 60_000L,
) {
    enum class Step { LISTENING, REPAIRING, RESYNCING }

    /** What the panel's mono progress line shows. */
    data class Progress(val reportId: Long, val step: Step, val audioChapter: Int)

    /** A finished fix, for the toast. */
    data class Done(val reportId: Long, val audioChapter: Int, val choice: SyncReportChoice, val outcome: SyncReportOutcome, val toast: SyncLogRules.FixToast)

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    private val _done = MutableStateFlow<Done?>(null)
    /** The last finished fix (the Book screen shows its toast once, then calls [consumeDone]). */
    val done: StateFlow<Done?> = _done.asStateFlow()

    private var job: Job? = null

    fun consumeDone() { _done.value = null }

    /** Starts the fix for report [reportId] (already saved, status TRYING). */
    fun start(reportId: Long, bookId: String, audioChapter: Int, choice: SyncReportChoice) {
        job?.cancel()
        job = scope.launch {
            val outcome = try {
                run(reportId, bookId, audioChapter)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Fix of $bookId chapter $audioChapter failed", e)
                SyncReportOutcome.FAILED
            } finally {
                _progress.value = null
            }
            reports.report(reportId)?.let { r ->
                // the reader's answer to the toast decides FIXED / STILL_WRONG; until then a changed chapter counts as fixed
                val status = SyncLogRules.statusAfterFix(outcome, stillWrongTapped = false)
                reports.update(r.copy(outcome = outcome.code, status = status.code))
            }
            _done.value = Done(reportId, audioChapter, choice, outcome, SyncLogRules.toastFor(choice, outcome))
        }
    }

    /** "Still wrong" (or "Tap") on the toast: the report stays open. */
    suspend fun stillWrong(reportId: Long, tapped: Boolean) {
        val r = reports.report(reportId) ?: return
        val tried = if (tapped) addStep(r.tried, SyncFixStep.TAP) else r.tried
        reports.update(r.copy(tried = tried, status = SyncReportStatus.STILL_WRONG.code))
    }

    private suspend fun run(reportId: Long, bookId: String, audioChapter: Int): SyncReportOutcome {
        val tried = ArrayList<SyncFixStep>()
        var repairedFrom: Int? = null
        var repairedTo: Int? = null
        suspend fun note(startsMoved: Int? = null) {
            reports.report(reportId)?.let {
                reports.update(it.copy(tried = tried.joinToString(",") { s -> s.code }, repairedFrom = repairedFrom, repairedTo = repairedTo, startsMoved = startsMoved ?: it.startsMoved))
            }
        }
        val log = { e: SyncLogEvent -> reports.record(bookId, e) }
        val before = chapterLoader.chapters(bookId).getOrNull(audioChapter) ?: return SyncReportOutcome.FAILED
        val sections = chapterLoader.sectionsOf(bookId).orEmpty()
        fun sectionOf(c: com.trnzdeus.reed.data.BookChapter?) = c?.text?.let { t -> sections.indexOfFirst { it.range == t }.takeIf { it >= 0 } }

        // 1–2. re-listen to the opening; the listening check re-pairs when it's clearly strong
        if (openingPass != null) {
            _progress.value = Progress(reportId, Step.LISTENING, audioChapter)
            tried += SyncFixStep.LISTEN
            val old = openingPass.forget(bookId, before.startMs)
            openingPass.run(bookId)
            val heard = openingPass.verdict(bookId, before.startMs)
            val after = chapterLoader.chapters(bookId).getOrNull(audioChapter)
            log(SyncLogEvent.of(
                SyncLogKind.PAIRING, "fix" to reportId, "audio_ch" to audioChapter,
                "old_kind" to old?.kind?.ordinal, "old_best" to old?.best, "old_score" to old?.bestScore,
                "kind" to heard?.kind?.ordinal, "best" to heard?.best, "score" to heard?.bestScore,
                "second" to heard?.second, "second_score" to heard?.secondScore, "heard_words" to heard?.heardWords,
                "from_section" to sectionOf(before), "to_section" to sectionOf(after),
            ))
            if (after != null && after.text != before.text) {
                _progress.value = Progress(reportId, Step.REPAIRING, audioChapter)
                tried += SyncFixStep.REPAIR
                repairedFrom = sectionOf(before)
                repairedTo = sectionOf(after)
            }
            note()
        }

        // 3. re-sync the chapter (the old sync stays in use until the new one is saved)
        _progress.value = Progress(reportId, Step.RESYNCING, audioChapter)
        tried += SyncFixStep.RESYNC
        note()
        val chapter = chapterLoader.chapters(bookId).getOrNull(audioChapter) ?: return SyncReportOutcome.FAILED
        val oldSync = store.syncedChapter(bookId, audioChapter)
        val oldStarts = chapter.text?.let { startsOf(bookId, it) }.orEmpty()
        resync(bookId, audioChapter)
        suspend fun newer() = store.syncedChapter(bookId, audioChapter)?.takeIf { it.syncedAt > (oldSync?.syncedAt ?: -1) }
        // the new sync saved (or the queue gave up on the chapter)
        withTimeoutOrNull(resyncTimeoutMs) {
            combine(queue.finished, queue.failed) { _, failed -> failed }.first { failed -> (bookId to audioChapter) in failed || newer() != null }
        }
        // compare like with like: when the old starts had been corrected from the word times (Step 47), wait (a while)
        // for the new ones to be corrected too
        if (newer() != null && oldSync?.startVersion != null) {
            withTimeoutOrNull(START_WAIT_MS) { while (newer()?.startVersion == null) kotlinx.coroutines.delay(5_000) }
        }
        val newSync = newer()
        val moved = newSync?.let { s -> s.text?.let { SyncLogRules.startsMoved(oldStarts, startsOf(bookId, it)) } }
        note(moved)
        log(SyncLogEvent.of(
            SyncLogKind.FIX, "fix" to reportId, "audio_ch" to audioChapter, "resynced" to if (newSync != null) 1 else 0,
            "starts_moved" to moved, "sentences" to newSync?.sentenceCount, "engine" to newSync?.engineVersion,
            "landmarks" to newSync?.landmarkVersion, "words" to newSync?.wordVersion, "starts" to newSync?.startVersion,
        ))
        return SyncLogRules.outcomeOf(repaired = SyncFixStep.REPAIR in tried, startsMoved = moved, resyncFailed = newSync == null)
    }

    private suspend fun startsOf(bookId: String, range: com.trnzdeus.reed.data.TextRange): Map<Long, Long> =
        store.sentenceStarts(bookId, range).associate { it.id.chapter.toLong() * 1_000_000L + it.id.sentence to it.startMs }

    private fun addStep(tried: String, step: SyncFixStep) =
        (tried.split(',').filter { it.isNotEmpty() } + step.code).joinToString(",")

    companion object {
        private const val TAG = "SyncFixer"
        /** How long to wait for the re-synced chapter's starts to be corrected from its word times. */
        private const val START_WAIT_MS = 10 * 60_000L
    }
}
