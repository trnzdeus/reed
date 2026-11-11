package com.trnzdeus.reed.book

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.ui.MonoLabel
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.FrauncesDisplay
import com.trnzdeus.reed.ui.theme.Literata
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelKey
import com.trnzdeus.reed.ui.theme.PanelLine
import com.trnzdeus.reed.ui.theme.PanelMuted
import com.trnzdeus.reed.ui.theme.ReedText

/** What the Narrator chip can do now. */
enum class NarratorChip { READY, PREPARING, PLAYING, NONE }

/**
 * One mention in "In this book": where it is, its chapter label ("CH 03"), and where the word is in its sentence. The
 * sentence's text is only fetched ([sentenceText]) when the row is shown.
 */
class MentionLine(val sentence: SentenceId, val chapter: String, val start: Int, val length: Int, val sentenceText: () -> String)

/** What the word card shows. [mentions] is null while they're being looked up. */
data class WordCardView(
    val headword: String,
    val from: String?,
    val known: Boolean,
    val pronunciation: String?,
    val senses: List<Pair<String, String>>,
    val mentions: List<MentionLine>?,
    val narrator: NarratorChip,
)

/**
 * The word card (design v4.3 "Word card"): the headword (the base form, with "FROM “WARPED”" when it differs), its
 * pronunciation spelling, the Narrator chip, up to three senses, every mention in this book (the first tagged), and the
 * dictionary's credit. A word the dictionary doesn't know: one sentence instead of the senses, no pronunciation.
 */
@Composable
fun WordCardContent(card: WordCardView, onNarrator: () -> Unit, onMention: (MentionLine) -> Unit) {
    Column(Modifier.testTag(WORD_CARD_TAG)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(card.headword, color = Cream, fontFamily = FrauncesDisplay, fontWeight = FontWeight.Medium, fontSize = 34.sp, lineHeight = 38.sp)
                card.from?.let { MonoLabel(stringResource(R.string.word_from, it), Modifier.padding(top = 4.dp)) }
                card.pronunciation?.let {
                    Text(it, color = PanelMuted, style = ReedText.mono.copy(fontSize = 13.sp, letterSpacing = 0.04.em, fontWeight = FontWeight.Normal),
                        modifier = Modifier.padding(top = 6.dp).testTag(PRONUNCIATION_TAG))
                }
            }
            NarratorChipView(card.narrator, onNarrator, Modifier.padding(start = 12.dp, top = 6.dp))
        }
        Spacer(Modifier.height(16.dp))
        if (!card.known) {
            Text(stringResource(R.string.word_unknown), color = PanelMuted, fontFamily = Manrope, fontSize = 14.sp, lineHeight = 20.sp)
        } else card.senses.forEach { (pos, definition) ->
            Row(Modifier.padding(bottom = 10.dp)) {
                Text(pos.uppercase(), color = PanelKey, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.14.em, fontWeight = FontWeight.Normal),
                    modifier = Modifier.width(84.dp).padding(top = 3.dp))
                Text(definition, color = Cream, fontFamily = Literata, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(10.dp))
        val mentions = card.mentions
        MonoLabel(stringResource(R.string.word_in_this_book, mentions?.size?.toString() ?: "…"), Modifier.padding(bottom = 6.dp))
        if (mentions != null) {
            LazyColumn(Modifier.heightIn(max = 210.dp)) {
                itemsIndexed(mentions, key = { i, _ -> i }) { i, m -> MentionRow(m, first = i == 0, onClick = { onMention(m) }) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.dictionary_credit).uppercase(), color = PanelKey,
            style = ReedText.mono.copy(fontSize = 9.5.sp, letterSpacing = 0.1.em, fontWeight = FontWeight.Normal, lineHeight = 14.sp))
    }
}

@Composable
private fun MentionRow(m: MentionLine, first: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp)
            .testTag(MENTION_TAG),
        verticalAlignment = Alignment.Top,
    ) {
        Text(m.chapter.uppercase(), color = PanelKey, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.1.em, fontWeight = FontWeight.Normal),
            maxLines = 2, modifier = Modifier.width(72.dp).padding(top = 3.dp, end = 8.dp))
        Column(Modifier.weight(1f)) {
            if (first) MonoLabel(stringResource(R.string.word_first_mention), Modifier.padding(bottom = 2.dp), color = Cream)
            val snippet = remember(m) { mentionSnippet(m.sentenceText(), m.start, m.length) }
            Text(snippet, color = PanelMuted, fontFamily = Literata, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "Narrator" (plays the word), "Preparing…" (its chapter isn't synced yet), or small moving bars while it plays. */
@Composable
private fun NarratorChipView(state: NarratorChip, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (state == NarratorChip.NONE) return
    val label = stringResource(if (state == NarratorChip.PREPARING) R.string.word_narrator_preparing else R.string.word_narrator)
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .border(1.dp, PanelLine, CircleShape)
            .background(if (state == NarratorChip.PLAYING) Cream else DarkSurface, CircleShape)
            .clickable(enabled = state == NarratorChip.READY, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 14.dp)
            .testTag(NARRATOR_CHIP_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state == NarratorChip.PLAYING) PlayingBars() else Box(Modifier.size(6.dp).background(if (state == NarratorChip.READY) Cream else PanelKey, CircleShape))
        Text(label, color = if (state == NarratorChip.PLAYING) DarkSurface else if (state == NarratorChip.READY) Cream else PanelMuted,
            fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

/** Three small bars moving up and down while the narrator says the word. */
@Composable
private fun PlayingBars() {
    val t = rememberInfiniteTransition(label = "bars")
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(14.dp)) {
        listOf(0, 120, 240).forEach { delayMs ->
            val h by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(360, delayMillis = delayMs), RepeatMode.Reverse), label = "bar")
            Box(Modifier.width(3.dp).height((14 * h).dp).background(DarkSurface, RoundedCornerShape(1.dp)))
        }
    }
}

/** The snippet of [sentence] around the word at [start, start + length), the word in bold, cut with "…" if long. */
fun mentionSnippet(sentence: String, start: Int, length: Int, around: Int = 42): AnnotatedString {
    val a = start.coerceIn(0, sentence.length)
    val b = (start + length).coerceIn(a, sentence.length)
    val from = (a - around).coerceAtLeast(0).let { f -> if (f > 0) sentence.lastIndexOf(' ', f).takeIf { it in 0 until a }?.plus(1) ?: f else 0 }
    val to = (b + around).coerceAtMost(sentence.length).let { t -> if (t < sentence.length) sentence.indexOf(' ', t).takeIf { it >= 0 } ?: t else t }
    return buildAnnotatedString {
        if (from > 0) append("…")
        append(sentence.substring(from, a))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Cream)) { append(sentence.substring(a, b)) }
        append(sentence.substring(b, to))
        if (to < sentence.length) append("…")
    }
}

const val WORD_CARD_TAG = "word-card"
const val MENTION_TAG = "word-mention"
const val NARRATOR_CHIP_TAG = "narrator-chip"
const val PRONUNCIATION_TAG = "word-pronunciation"
