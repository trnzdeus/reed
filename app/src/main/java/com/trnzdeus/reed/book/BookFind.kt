package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.sentencesOrEmpty
import com.trnzdeus.reed.epub.textOrNull
import com.trnzdeus.reed.ui.MonoLabel
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.Literata
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelKey
import com.trnzdeus.reed.ui.theme.PanelLine
import com.trnzdeus.reed.ui.theme.PanelMuted
import com.trnzdeus.reed.ui.theme.PanelTrack
import com.trnzdeus.reed.ui.theme.ReedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.text.Normalizer

/**
 * "Find in this book" (Step 42, built before a mockup; design.md "Find in this book"): every sentence that contains what
 * you type, ignoring capitals and accents ("cafe" finds "Café") and curly vs straight quotes. Pure, so the Mac tests run it.
 */
object BookFind {
    /** One sentence found: [start] and [length] are where the match is in [text] (the sentence's own text). */
    data class Hit(val id: SentenceId, val text: String, val start: Int, val length: Int)

    /** [hits]: the first [LIMIT] sentences; [total]: how many sentences match in all. */
    data class Result(val hits: List<Hit>, val total: Int)

    const val LIMIT = 200
    const val MIN_LENGTH = 2

    /** One character as it's compared: lower case, without accents, with straight quotes and a plain dash. */
    fun fold(c: Char): Char {
        val plain = when (c) {
            '‘', '’', 'ʼ', '′' -> '\''
            '“', '”', '″' -> '"'
            '–', '—', '‒' -> '-'
            ' ' -> ' '
            else -> if (c.code < 128) c else Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first()
        }
        return plain.lowercaseChar()
    }

    /** A whole text folded character by character, so a position in it is the same position in the original. */
    fun fold(text: String): String = buildString(text.length) { text.forEach { append(fold(it)) } }

    /** The query as it's compared: trimmed, inner spaces made one, folded. */
    private fun foldQuery(query: String): String = fold(query.trim().replace(Regex("\\s+"), " "))

    /**
     * W9a: the book's sentences folded ONCE (when Find opens), so each search is only a look through ready text: Pride and
     * Prejudice is searched in a few ms on the Mac instead of folding ~700,000 characters again for every word typed.
     * Holds about twice the book's text in memory, so Find drops it when its panel closes.
     */
    class Index(private val sentences: List<Pair<SentenceId, String>>) {
        private val folded = Array(sentences.size) { fold(sentences[it].second) }
        val size: Int get() = sentences.size

        /**
         * As [BookFind.search]. [wanted] is asked every [CHECK_EVERY] sentences; when it says no (a newer search started),
         * this one stops and returns null.
         */
        fun search(query: String, limit: Int = LIMIT, wanted: () -> Boolean = { true }): Result? {
            val q = foldQuery(query)
            if (q.length < MIN_LENGTH) return Result(emptyList(), 0)
            val hits = ArrayList<Hit>()
            var total = 0
            for (i in folded.indices) {
                if (i % CHECK_EVERY == 0 && !wanted()) return null
                val at = folded[i].indexOf(q)
                if (at < 0) continue
                total++
                if (hits.size < limit) sentences[i].let { (id, text) -> hits += Hit(id, text, at, q.length) }
            }
            return Result(hits, total)
        }

        companion object {
            private const val CHECK_EVERY = 512
            fun of(chapters: List<Chapter>) = Index(sentencesOf(chapters).toList())
        }
    }

    /** Every sentence of [sentences] that contains [query] (trimmed; at least [MIN_LENGTH] characters), in reading order. */
    fun search(query: String, sentences: Sequence<Pair<SentenceId, String>>, limit: Int = LIMIT): Result {
        val q = foldQuery(query)
        if (q.length < MIN_LENGTH) return Result(emptyList(), 0)
        val hits = ArrayList<Hit>()
        var total = 0
        for ((id, text) in sentences) {
            val at = fold(text).indexOf(q)
            if (at < 0) continue
            total++
            if (hits.size < limit) hits += Hit(id, text, at, q.length)
        }
        return Result(hits, total)
    }

    /** The book's sentences in reading order, with their text. */
    fun sentencesOf(chapters: List<Chapter>): Sequence<Pair<SentenceId, String>> = sequence {
        for (chapter in chapters) for (block in chapter.blocks) {
            val text = block.textOrNull ?: continue
            for (s in block.sentencesOrEmpty) yield(s.id to text.substring(s.start.coerceIn(0, text.length), s.end.coerceIn(s.start, text.length)))
        }
    }
}

const val FIND_FIELD_TAG = "find-field"
const val FIND_RESULT_TAG = "find-result"

/**
 * The Find panel's content: a text box (the keyboard raises the panel, like the Note panel's) and the sentences found,
 * each with its chapter in mono ("CH 07") and the match in bold; tapping one opens the page there.
 */
@Composable
fun FindPanelContent(
    open: Boolean,
    chapters: List<Chapter>,
    chapterNumber: (SentenceId) -> Int?,
    onPick: (SentenceId) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<BookFind.Result?>(null) }
    // W9a: the book's text folded once per opening (see BookFind.Index), dropped when the panel closes
    var index by remember(chapters) { mutableStateOf<BookFind.Index?>(null) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(open) { if (open) runCatching { focus.requestFocus() } else index = null }
    LaunchedEffect(query, chapters) {
        if (query.trim().length < BookFind.MIN_LENGTH) { result = null; return@LaunchedEffect }
        delay(250) // not on every letter typed
        val ready = index ?: withContext(Dispatchers.Default) { BookFind.Index.of(chapters) }.also { index = it }
        // A newer letter typed cancels this effect; the search then stops at its next check instead of running on
        result = withContext(Dispatchers.Default) { ready.search(query) { isActive } } ?: return@LaunchedEffect
    }
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(PanelTrack, RoundedCornerShape(16.dp))
            .border(1.dp, PanelLine, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (query.isEmpty()) Text(stringResource(R.string.find_placeholder), color = PanelMuted, fontFamily = Manrope, fontSize = 15.sp)
        BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = TextStyle(color = Cream, fontFamily = Manrope, fontSize = 15.sp),
            cursorBrush = SolidColor(Cream),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(FIND_FIELD_TAG),
        )
    }
    val r = result
    if (r != null) {
        MonoLabel(
            if (r.total == 0) stringResource(R.string.find_none)
            else pluralStringResource(R.plurals.find_count, r.total, r.total).uppercase() +
                (if (r.total > r.hits.size) " · " + stringResource(R.string.find_first, r.hits.size).uppercase() else ""),
            Modifier.padding(top = 16.dp, bottom = 4.dp),
        )
        LazyColumn(Modifier.heightIn(max = 340.dp)) {
            itemsIndexed(r.hits, key = { _, h -> h.id.toString() }) { _, hit ->
                val chapter = chapterNumber(hit.id)?.let { stringResource(R.string.bookmark_row_chapter, it) }.orEmpty()
                val snippet = remember(hit) { mentionSnippet(hit.text, hit.start, hit.length) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { keyboard?.hide(); onPick(hit.id) }
                        .heightIn(min = 48.dp)
                        .padding(vertical = 8.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "$chapter, ${hit.text}" }
                        .testTag(FIND_RESULT_TAG),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(chapter.uppercase(), color = PanelKey, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.1.em, fontWeight = FontWeight.Normal),
                        maxLines = 1, modifier = Modifier.width(56.dp).padding(top = 3.dp, end = 8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(snippet, color = PanelMuted, fontFamily = Literata, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
