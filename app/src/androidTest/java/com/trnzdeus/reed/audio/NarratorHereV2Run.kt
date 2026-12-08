package com.trnzdeus.reed.audio

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.audio.sync.NarratorHere
import com.trnzdeus.reed.audio.sync.NarratorHereRules
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.data.Landmark
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RW2 ("Narrator is here", version 2) on the real app with a PUBLIC-DOMAIN test copy (title contains "TEST", text + audio
 * in several files, two neighbouring synced chapters; never Dawnshard). Only on request:
 *
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.NarratorHereV2Run \
 *     -Pandroid.testInstrumentationRunnerArguments.rw2=true
 *   (optional: -Pandroid.testInstrumentationRunnerArguments.title=<the test copy's exact title>)
 *
 * 1. What a tap does: near in a confident chapter = a correction; far in it = ask; another chapter = ask.
 * 2. An anchor (what a tap in a preparing / unsure chapter does): saved, the chapter synced again from it with priority;
 *    the seconds until it's synced are measured (the highlight can follow from then); the anchor holds; Undo.
 * 3. "Move the sync here": the audio playing paired with the next chapter's text by the reader's pairing; Undo restores
 *    the pairing exactly. The copy is left synced as it was (its chapters synced again where needed).
 */
@RunWith(AndroidJUnit4::class)
class NarratorHereV2Run {

    @Test
    fun anchorMoveAndUndo() = runBlocking<Unit> {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -e rw2 true", args.getString("rw2") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val nh = app.narratorHere
        val wanted = args.getString("title")
        var pick: Triple<com.trnzdeus.reed.data.Book, Int, List<BookChapter>>? = null
        for (b in app.libraryRepository.books().first().filter { it.title.contains("TEST") && it.hasEbook && it.audioFileCount > 1 && (wanted == null || it.title == wanted) }) {
            val chapters = app.chapterLoader.chapters(b.id)
            val synced = app.syncStore.syncedChapters(b.id).associateBy { it.audioChapter }
            fun ok(i: Int) = chapters.getOrNull(i)?.let { c -> c.text != null && ChapterText.mayHighlight(synced[i], c) } == true
            Log.i(TAG, "Candidate ${b.title}: ${chapters.size} chapters, confidently synced: ${chapters.indices.filter(::ok)}")
            val i = chapters.indices.firstOrNull { it > 0 && ok(it) && ok(it + 1) } ?: continue
            pick = Triple(b, i, chapters); break
        }
        val (book, c, chapters) = pick ?: error("Needs a public-domain TEST copy (text + several audio files) with two neighbouring synced chapters")
        check(!book.title.contains("Dawnshard", ignoreCase = true))
        val chapter = chapters[c]
        Log.i(TAG, "Test copy: ${book.title}, audio chapters $c and ${c + 1}")
        val log = StringBuilder()
        assertEquals("no reader's pairings to start with", emptyList<Any>(), app.userPairings.load(book.id))
        val landmarksBefore = app.landmarkStore.forBook(book.id).filter { it.source == Landmark.USER }.map { it.id }.toSet()
        app.syncQueue.playing(book.id, c)

        // 1. what a tap does
        val starts = app.syncStore.sentenceStarts(book.id, chapter.text!!).sortedBy { it.id }
        val target = starts[starts.size / 2]
        assertEquals(NarratorHereRules.Action.CORRECT, nh.plan(book.id, target.id, target.startMs + 300)?.action)
        // far in the same chapter (only testable in a chapter longer than the ~3 min rule)
        val farMs = chapter.endMs - 1_000
        val farTested = farMs - starts[2].startMs > NarratorHereRules.MAX_AWAY_MS
        if (farTested) {
            val far = nh.plan(book.id, starts[1].id, farMs)!!
            assertEquals(NarratorHereRules.Action.MOVE, far.action)
            assertEquals(c, far.sentenceChapter)
        }
        val next = chapters[c + 1]
        val nextStarts = app.syncStore.sentenceStarts(book.id, next.text!!).sortedBy { it.id }
        val other = nh.plan(book.id, nextStarts[2].id, chapter.startMs + 30_000)!!
        assertEquals(NarratorHereRules.Action.MOVE, other.action)
        assertEquals(c + 1, other.sentenceChapter)
        assertEquals(c, other.playingChapter)
        log.append("1. near = CORRECT, far in the chapter = ${if (farTested) "MOVE (same chapter)" else "not tested (chapter too short)"}, the next chapter's sentence = MOVE ($c → ${c + 1})\n")

        // 2. an anchor: the chapter synced again from it, first
        val at = target.startMs + 300
        val began = SystemClock.elapsedRealtime()
        val anchored = nh.anchor(book.id, c, target.id, at) as NarratorHere.Result.Anchored
        val confident = nh.awaitSync(book.id, anchored, timeoutMs = 10 * 60_000L)
        val tookMs = SystemClock.elapsedRealtime() - began
        assertNotNull("synced from the anchor within 10 min", confident)
        val after = app.syncStore.sentenceStarts(book.id, chapter.text!!).sortedBy { it.id }
        val k = after.indexOfFirst { it.id == target.id }
        val holds = after[k].startMs <= at + NarratorHereRules.SLACK_MS && (after.getOrNull(k + 1)?.startMs ?: chapter.endMs) >= at - NarratorHereRules.SLACK_MS
        assertTrue("the anchor holds in the new sync", holds)
        log.append("2. anchor: chapter $c synced from it in %.1f s (%s); the anchored sentence holds\n".format(tookMs / 1000.0, if (confident == true) "highlighting" else "not confident"))
        val synced1 = app.syncStore.syncedChapter(book.id, c)!!.syncedAt
        nh.undoAnchor(book.id, anchored)
        assertTrue("the anchor is gone", app.landmarkStore.forBook(book.id).none { it.id == anchored.landmarkId })
        waitSynced(app, book.id, c, after = synced1)
        log.append("2b. Undo: the anchor removed, the chapter synced again without it\n")

        // 3. "Move the sync here": the audio of chapter c paired with chapter c+1's text
        val pairingBefore = app.chapterLoader.chapters(book.id).map { it.text }
        val moveAt = chapter.startMs + 30_000
        when (val moved = nh.move(book.id, other, nextStarts[2].id, moveAt)) {
            is NarratorHere.Result.Anchored -> {
                assertTrue(moved.repaired)
                val now = app.chapterLoader.chapters(book.id)
                assertTrue("audio $c now reads the tapped sentence's text", now[c].text?.contains(nextStarts[2].id) == true)
                assertEquals(1, app.userPairings.load(book.id).size)
                val changed = now.indices.count { now[it].text != pairingBefore[it] }
                log.append("3. moved: audio $c paired with the next section ($changed audio chapters now read other text)\n")
                nh.undoAnchor(book.id, moved)
                assertEquals("Undo restores the pairing exactly", pairingBefore, app.chapterLoader.chapters(book.id).map { it.text })
                assertEquals("Undo removes the reader's pairing", emptyList<Any>(), app.userPairings.load(book.id))
                log.append("3b. Undo: the pairing is exactly as before, the reader's pairing removed\n")
            }
            NarratorHere.Result.CouldNotMove -> {
                assertEquals("nothing changed", pairingBefore, app.chapterLoader.chapters(book.id).map { it.text })
                log.append("3. move: the matcher couldn't pair audio $c with the next section; nothing changed\n")
            }
            else -> error("move answered $moved")
        }

        // Leave the copy as it was: every chapter whose sync no longer fits its pairing synced again
        withTimeout(20 * 60_000L) {
            while (true) {
                val cs = app.chapterLoader.chapters(book.id)
                val ss = app.syncStore.syncedChapters(book.id).associateBy { it.audioChapter }
                if (listOf(c, c + 1).all { i -> ss[i]?.let { ChapterText.samePairing(it, cs[i]) } == true }) break
                delay(5_000)
            }
        }
        assertEquals("no corrections left behind", landmarksBefore, app.landmarkStore.forBook(book.id).filter { it.source == Landmark.USER }.map { it.id }.toSet())
        log.append("4. the copy is left synced, no corrections or pairings left behind\n")
        Log.i(TAG, "RW2 run on ${book.title}:\n$log")
    }

    private suspend fun waitSynced(app: ReedApplication, bookId: String, audioChapter: Int, after: Long) = withTimeout(10 * 60_000L) {
        while ((app.syncStore.syncedChapter(bookId, audioChapter)?.syncedAt ?: 0) <= after) delay(2_000)
    }

    private companion object {
        const val TAG = "NarratorHereV2Run"
    }
}
