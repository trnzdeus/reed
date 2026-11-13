package com.trnzdeus.reed.audio.analysis

import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.sync.chapters.FileSource
import com.trnzdeus.reed.sync.chapters.Mp3Index
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The frame index of each MP3 file (Step 39, see [Mp3Index]): made once, by reading every frame header (a few seconds
 * for a whole book on a phone), and kept next to the file (`audio-001.mp3.reed-index` in the book's own folder, so
 * removing the book removes it too). After that, any second of the file can be decoded straight away.
 */
object Mp3Indexes {
    private val loaded = ConcurrentHashMap<String, Mp3Index>()

    fun isMp3(file: File): Boolean = file.extension.equals("mp3", ignoreCase = true)

    /** The index of [file] (made now if there's none yet), or null if it isn't an MP3 that could be read. */
    @Synchronized
    fun of(file: File): Mp3Index? {
        if (!isMp3(file)) return null
        loaded[file.path]?.let { return it }
        val saved = File(file.path + SUFFIX)
        val fromDisk = if (saved.exists() && saved.lastModified() >= file.lastModified()) saved.inputStream().buffered().use(Mp3Index::read) else null
        val index = fromDisk ?: run {
            val began = SystemClock.elapsedRealtime()
            val built = FileSource(file).use(Mp3Index::build) ?: return null
            runCatching { saved.outputStream().buffered().use(built::write) }
            Log.i(TAG, "Indexed ${file.name}: ${built.frameCount} frames, ${built.durationMs / 1000} s of audio, " +
                "${file.length() / 1_000_000} MB, in ${SystemClock.elapsedRealtime() - began} ms")
            built
        }
        loaded[file.path] = index
        return index
    }

    private const val SUFFIX = ".reed-index"
    private const val TAG = "ChapterFinder"
}
