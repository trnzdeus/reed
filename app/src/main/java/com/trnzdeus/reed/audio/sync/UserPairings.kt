package com.trnzdeus.reed.audio.sync

import android.util.Log
import com.trnzdeus.reed.data.TextRange
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.sync.chapters.OpeningCheck
import java.io.File

/**
 * RW2 (8 Dec 2026): the reader's own pairings, from "Narrator is here" → "Move the sync here": "the audio chapter that
 * starts at [audioStartMs] reads the section holding [sentence]". Kept per book in books/<id>/user-pairing.tsv (numbers
 * only; removed with the book). They count as a sure listening verdict for that audio chapter, so every re-pairing keeps
 * them and the listening check never overrides them ([merge]). The tapped sentence (not a section number) is saved, so a
 * new way of finding sections still finds the right one.
 */
data class UserPairing(val audioStartMs: Long, val sentence: SentenceId, val createdAt: Long)

object UserPairingRules {
    private const val HEADER = "# Reed user pairings 1"

    fun format(pairs: List<UserPairing>): String = buildString {
        append(HEADER).append('\n')
        for (p in pairs.sortedBy { it.audioStartMs }) append("${p.audioStartMs}\t${p.sentence.chapter}\t${p.sentence.sentence}\t${p.createdAt}\n")
    }

    fun read(text: String): List<UserPairing> {
        val lines = text.lines().filter { it.isNotEmpty() }
        if (lines.firstOrNull() != HEADER) return emptyList()
        return lines.drop(1).mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 4) return@mapNotNull null
            UserPairing(p[0].toLongOrNull() ?: return@mapNotNull null, SentenceId(p[1].toIntOrNull() ?: return@mapNotNull null, p[2].toIntOrNull() ?: return@mapNotNull null), p[3].toLongOrNull() ?: 0L)
        }
    }

    /** [pairs] with [pair] added: a newer pairing of the same audio chapter replaces the older one. */
    fun with(pairs: List<UserPairing>, pair: UserPairing): List<UserPairing> = pairs.filter { it.audioStartMs != pair.audioStartMs } + pair

    /** A sure verdict: "this audio reads section [section]" (scores 1 and 0: nothing else comes close). */
    fun verdict(section: Int): OpeningCheck.Verdict = OpeningCheck.Verdict(OpeningCheck.Kind.CLEAR, section, 1.0, null, 0.0, 0)

    /**
     * What the matcher hears for each audio chapter (by its start, [chapterStarts]): the reader's pairing where there is
     * one (its sentence's section among [sections]; a sentence no section holds is ignored), else what the listening check
     * heard ([listened]).
     */
    fun merge(chapterStarts: List<Long>, listened: Map<Long, OpeningCheck.Verdict>, pairs: List<UserPairing>, sections: List<TextRange>): List<OpeningCheck.Verdict?> {
        val byStart = pairs.associateBy { it.audioStartMs }
        return chapterStarts.map { start ->
            byStart[start]?.let { p -> sections.indexOfFirst { p.sentence in it }.takeIf { it >= 0 }?.let(::verdict) } ?: listened[start]
        }
    }
}

/** The saved file of [UserPairingRules] for each book; [folderOf] = books/<id>/. */
class UserPairings(private val folderOf: (String) -> File) {
    private fun file(bookId: String) = File(folderOf(bookId), FILE)

    fun load(bookId: String): List<UserPairing> = try {
        file(bookId).takeIf(File::exists)?.readText()?.let(UserPairingRules::read).orEmpty()
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read the pairings of $bookId: $e")
        emptyList()
    }

    /** Saves [pairs] (an empty list removes the file). False if the book's folder is gone. */
    fun save(bookId: String, pairs: List<UserPairing>): Boolean {
        val f = file(bookId)
        if (f.parentFile?.exists() != true) return false
        if (pairs.isEmpty()) return !f.exists() || f.delete()
        val tmp = File(f.path + ".tmp")
        tmp.writeText(UserPairingRules.format(pairs))
        return tmp.renameTo(f)
    }

    private companion object {
        const val TAG = "UserPairings"
        const val FILE = "user-pairing.tsv"
    }
}
