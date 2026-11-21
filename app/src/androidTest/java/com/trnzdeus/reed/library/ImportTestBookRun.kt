package com.trnzdeus.reed.library

import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.ReedApplication
import com.trnzdeus.reed.data.importing.ImportResult
import com.trnzdeus.reed.data.importing.PrepareResult
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Imports a test copy of a book (an EPUB whose title ends in "TEST … <step>" and its audio files) from a folder in Reed's
 * own files folder, through the real importer, as the "Add a book" panel would (Step 46; no file picker to drive).
 * Push the files first, then run it only on request:
 *
 *   adb push <files> /sdcard/Android/data/com.trnzdeus.reed/files/import-test/
 *   tools/device-test.sh :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.library.ImportTestBookRun \
 *     -Pandroid.testInstrumentationRunnerArguments.importTest=true
 *
 * The folder is deleted afterwards (Reed keeps its own copies). Remove the test copy from the Library when done.
 */
@RunWith(AndroidJUnit4::class)
class ImportTestBookRun {

    @Test
    fun importIt() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -e importTest true", args.getString("importTest") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ReedApplication
        val dir = File(app.getExternalFilesDir(null), "import-test")
        val epubFile = dir.listFiles()?.firstOrNull { it.name.endsWith(".epub") } ?: error("no EPUB in $dir")
        val audio = dir.listFiles()!!.filter { it.name.endsWith(".mp3") || it.name.endsWith(".m4b") || it.name.endsWith(".m4a") }.sortedBy { it.name }
        val epub = when (val r = app.bookImporter.prepareEpub(Uri.fromFile(epubFile))) {
            is PrepareResult.Ready -> r.epub
            else -> error("Couldn't prepare ${epubFile.name}: $r")
        }
        val result = app.bookImporter.import(epub, audio.map(Uri::fromFile))
        Log.i(TAG, "Imported: $result")
        check(result is ImportResult.Success) { "Import failed: $result" }
        check(result.title.contains("TEST")) { "Not a test copy: ${result.title}" }
        dir.deleteRecursively()
        Unit // (a test method returns nothing)
    }

    private companion object {
        const val TAG = "ImportTestBookRun"
    }
}
