package com.trnzdeus.reed.audio.sync

import android.os.SystemClock
import android.util.Log
import com.trnzdeus.reed.data.Dictionary
import com.trnzdeus.reed.sync.align.MapPronunciations
import com.trnzdeus.reed.sync.align.SpokenLength
import kotlinx.coroutines.CancellationException

/**
 * How long each word of some text takes to say (Step 40, engine v6): the text's words looked up in the built-in
 * dictionary's CMUdict phonemes in one go, handed to the pure engine as a [SpokenLength]. Used for a chapter's sentence
 * lengths (the aligner) and the "Narrator is here" re-align, so both measure sentences the same way.
 */
class WordLengths(private val dictionary: Dictionary) {
    suspend fun forTexts(texts: Iterable<String>): SpokenLength {
        val began = SystemClock.elapsedRealtime()
        return try {
            val keys = SpokenLength.keysIn(texts)
            val found = dictionary.phonemesFor(keys)
            Log.i(TAG, "${found.size} of ${keys.size} words have phonemes, looked up in ${SystemClock.elapsedRealtime() - began} ms")
            SpokenLength(MapPronunciations(found))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Never fails a sync: an empty dictionary still sounds every word out from its letters
            Log.w(TAG, "Couldn't read the dictionary's phonemes; words are sounded out from their letters", e)
            SpokenLength(MapPronunciations(emptyMap()))
        }
    }

    private companion object {
        const val TAG = "WordLengths"
    }
}
