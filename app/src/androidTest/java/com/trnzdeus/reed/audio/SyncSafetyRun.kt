package com.trnzdeus.reed.audio

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.audio.sync.ChapterText
import com.trnzdeus.reed.audio.sync.SyncTimeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * R2 (docs/plan-razorblade.md): the two safety rules on the real player and database, with a PUBLIC-DOMAIN test copy
 * (never Razorblade, never Dawnshard): a Jekyll and Hyde multi-file copy whose title contains "TEST R2", imported first
 * with ImportTestBookRun. Only on request:
 *
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.SyncSafetyRun \
 *     -Pandroid.testInstrumentationRunnerArguments.r2=true
 *
 * 1. A jump while the book ISN'T loaded moves its saved listening place (Play then starts there; never silently skipped).
 * 2. A jump while it's loaded and paused moves the audio there and stays paused; 3. while playing, the same.
 *    The jumped-to chapters aren't synced yet when the jump happens ("still preparing").
 * 4. The sweep waits: no highlight before the chapter's sync, and once it's synced, the sentence at a mid-chapter moment
 *    is found there (never the chapter's first sentence).
 * Playback lasts a few seconds; the player is emptied at the end.
 */
@RunWith(AndroidJUnit4::class)
class SyncSafetyRun {

    @Test
    fun jumpsMoveTheAudioAndTheSweepWaits() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -e r2 true", args.getString("r2") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val all = app.libraryRepository.books().first()
        val book = all.firstOrNull { it.title == TEST_TITLE } ?: error("Import a public-domain \"TEST R2\" copy first")
        // Reed's own queue would sync the chapters meanwhile: stopped for this run (in memory only)
        for (b in all) app.syncQueue.cancel(b.id)
        val chapters = app.chapterLoader.chapters(book.id)
        val narrated = chapters.indices.filter { chapters[it].text != null }
        check(narrated.size >= 5) { "Needs a book with at least 5 narrated chapters, has ${narrated.size}" }
        val listening = app.libraryRepository.bookForListening(book.id) ?: error("No audio")
        val time = BookTime(withContext(Dispatchers.IO) { listening.audioFiles.map(AudioFiles::durationOf) })
        val player = app.audioPlayer
        val log = StringBuilder()
        try {
            // 1. not loaded
            player.unload(book.id)
            waitFor("the player to let go of the book") { player.state.value.bookId != book.id }
            val a = narrated[3]
            player.jumpWithPage(book.id, null, chapters[a].text!!.start)
            waitFor("the saved listening place to move to chapter $a") {
                app.libraryRepository.bookForListening(book.id)?.position?.let(time::bookPosition) == chapters[a].startMs
            }
            log.append("1. not loaded: the saved place moved to audio chapter $a (${chapters[a].startMs} ms)\n")

            // 2. loaded, paused; the target chapter still preparing
            player.load(book.id) // starts from the saved place
            waitFor("playback in chapter $a") { player.state.value.let { it.bookId == book.id && it.isPlaying && it.currentChapterIndex == a } }
            player.playPause()
            waitFor("the pause") { !player.state.value.isPlaying }
            val b = narrated[4]
            val bPreparing = app.syncStore.syncedChapter(book.id, b) == null
            player.jumpWithPage(book.id, null, chapters[b].text!!.start)
            waitFor("the audio in chapter $b") { player.state.value.currentChapterIndex == b }
            assertFalse("a jump never starts playback by itself", player.state.value.isPlaying)
            log.append("2. paused: the audio moved to audio chapter $b (still preparing: $bPreparing), still paused\n")

            // 3. playing (a row with its own start, as the Chapters panel gives)
            player.playPause()
            waitFor("playback") { player.state.value.isPlaying }
            val c = narrated[1]
            player.jumpWithPage(book.id, chapters[c].startMs, chapters[c].text!!.start)
            waitFor("the audio in chapter $c") { player.state.value.currentChapterIndex == c }
            assertTrue(player.state.value.isPlaying)
            log.append("3. playing: the audio moved to audio chapter $c and kept playing\n")
            player.playPause()

            // 4. the sweep waits for a confident sync of this pairing, then starts mid-chapter where the voice is
            val d = narrated.firstOrNull { app.syncStore.syncedChapter(book.id, it) == null } ?: narrated[2]
            val before = ChapterText.mayHighlight(app.syncStore.syncedChapter(book.id, d), chapters[d])
            app.chapterSyncer.syncOne(book.id, d) {}
            val synced = app.syncStore.syncedChapter(book.id, d)
            assertTrue("audio chapter $d synced and confident", ChapterText.mayHighlight(synced, chapters[d]))
            val range = ChapterSync.textFor(chapters, d)!!
            val timeline = SyncTimeline(app.syncStore.sentenceStarts(book.id, range))
            val middle = (chapters[d].startMs + chapters[d].endMs) / 2
            val i = timeline.indexAt(middle)
            assertTrue("the sentence spoken mid-chapter ($i) isn't the first", i > 0)
            assertEquals(i, timeline.indexAt(middle)) // (stable)
            log.append("4. audio chapter $d: highlight allowed before its sync: $before; after: true; mid-chapter sentence $i of ${timeline.size}\n")
            if (before) log.append("   (it was already synced before this run, so 'before' couldn't be tested on it)\n")
        } finally {
            player.unload(book.id)
            Log.i(TAG, "\n$log")
        }
        Unit // (a test method returns nothing)
    }

    /**
     * Afterwards: removes the test copy through Reed's own Remove (the Library's path, without the Undo wait), only a book
     * whose title is EXACTLY [TEST_TITLE]. `-e r2remove true`.
     */
    @Test
    fun removeTheTestCopy() = runBlocking {
        assumeTrue("Run with -e r2remove true", InstrumentationRegistry.getArguments().getString("r2remove") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val copies = app.libraryRepository.books().first().filter { it.title == TEST_TITLE }
        for (b in copies) {
            Log.i(TAG, "Removing \"${b.title}\" (${b.id})")
            app.audioPlayer.unload(b.id)
            app.bookRemoval.request(b.id, b.title)
            app.bookRemoval.commitNow()
        }
        waitFor("the test copies to be gone", 30_000) { app.libraryRepository.books().first().none { it.title == TEST_TITLE } }
        Log.i(TAG, "Removed ${copies.size} test cop${if (copies.size == 1) "y" else "ies"}")
        Unit
    }

    private suspend fun waitFor(what: String, timeoutMs: Long = 20_000, condition: suspend () -> Boolean) {
        val until = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting for $what" }
            delay(100)
        }
    }

    private companion object {
        const val TAG = "SyncSafetyRun"
        const val TEST_TITLE = "The Strange Case of Dr. Jekyll and Mr. Hyde - TEST R2"
    }
}
