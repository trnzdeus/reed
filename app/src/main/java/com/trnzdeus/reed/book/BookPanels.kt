package com.trnzdeus.reed.book

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import com.trnzdeus.reed.data.HighlightStyle
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.formatTime
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.FrauncesTitle
import com.trnzdeus.reed.ui.theme.Literata
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.ReedText
import com.trnzdeus.reed.ui.theme.readingColorScheme

// The prototype's panel colours (.panel, .prow .k, .ch .n / .tm, .ch .bar)
private val Key = Color(0xFFA08B77)
private val Number = Color(0xFF8C7865)
private val Track = Color(0xFF4A3236)
private val Ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * A dark panel sliding up from the bottom over a 38% scrim (design: "Aa panel and Chapters panel"). Tapping the scrim
 * closes it. Stays composed while sliding out, then disappears.
 */
@Composable
fun BoxScope.Panel(visible: Boolean, title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val shown by animateFloatAsState(if (visible) 1f else 0f, tween(500, easing = Ease), label = "panel")
    if (!visible && shown == 0f) return
    // The scrim: tap to close (and it catches touches meant for the page behind)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown }
            .background(Color(0xFF120A0A).copy(alpha = 0.38f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    )
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .graphicsLayer {
                translationY = (1f - shown) * size.height * 1.05f
            }
            .background(DarkSurface, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { } // touches stay in the panel
            .semantics { paneTitle = title }
            .padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 30.dp + nav),
    ) {
        Text(title, color = Cream, fontFamily = FrauncesTitle, fontWeight = FontWeight.Medium, fontSize = 22.sp,
            modifier = Modifier.padding(bottom = 18.dp))
        content()
    }
}

/** One labelled row of the Aa panel: "SIZE", "THEME", "HIGHLIGHT" in mono on the left (one line). */
@Composable
private fun PanelRow(label: String, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label.uppercase(), color = Key, style = ReedText.mono.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Normal),
            maxLines = 1, softWrap = false, modifier = Modifier.width(82.dp))
        Spacer(Modifier.width(10.dp))
        content()
    }
}

/**
 * The Aa panel ("Reading"): text size (a slider over Reed's sizes), theme (Paper / Sepia / Night swatches) and the
 * listening highlight (Flow / Sentence / Off).
 * Changes apply at once; the screen keeps the same sentence in place while the text re-flows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AaPanelContent(
    settings: ReaderSettings,
    theme: ReadingTheme,
    onTextSize: (Int) -> Unit,
    onTheme: (ReadingTheme) -> Unit,
    onHighlight: (HighlightStyle) -> Unit,
) {
    val sizes = ReaderSettings.TEXT_SIZES
    val index = sizes.indexOf(settings.textSizeSp).coerceAtLeast(0)
    PanelRow(stringResource(R.string.panel_size)) {
        Text("A", color = Cream, style = ReedText.mono.copy(fontSize = 12.sp, letterSpacing = 0.em))
        val sizeLabel = stringResource(R.string.panel_size_value, settings.textSizeSp)
        Slider(
            value = index.toFloat(),
            onValueChange = { v -> sizes.getOrNull(v.roundToInt())?.let { if (it != settings.textSizeSp) onTextSize(it) } },
            valueRange = 0f..(sizes.size - 1).toFloat(),
            steps = sizes.size - 2,
            // The prototype's look: a thin track (cream up to the value) and a round cream thumb
            thumb = { Box(Modifier.size(20.dp).background(Cream, CircleShape)) },
            track = { state ->
                val fraction = (state.value - state.valueRange.start) / (state.valueRange.endInclusive - state.valueRange.start)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Track)
                        .drawBehind { drawRect(Cream, size = Size(size.width * fraction, size.height)) },
                )
            },
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp).semantics { contentDescription = sizeLabel },
        )
        Text("A", color = Cream, fontFamily = Literata, fontSize = 22.sp)
    }
    PanelRow(stringResource(R.string.panel_theme)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReadingTheme.entries.forEach { option ->
                val colors = readingColorScheme(option)
                val on = option == theme
                val name = stringResource(
                    when (option) {
                        ReadingTheme.PAPER -> R.string.reader_theme_paper
                        ReadingTheme.SEPIA -> R.string.reader_theme_sepia
                        ReadingTheme.NIGHT -> R.string.reader_theme_night
                    },
                )
                Box(
                    Modifier
                        .size(46.dp)
                        // The chosen one: a cream ring with a thin dark gap (drawn just outside the swatch)
                        .then(
                            if (on) Modifier.drawBehind {
                                drawCircle(Cream, radius = size.minDimension / 2 + 4.dp.toPx())
                                drawCircle(DarkSurface, radius = size.minDimension / 2 + 2.dp.toPx())
                            } else Modifier,
                        )
                        .background(colors.background, CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape)
                        .clip(CircleShape)
                        .clickable(role = Role.RadioButton, onClickLabel = name) { onTheme(option) }
                        .semantics { contentDescription = name; selected = on },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Aa", color = colors.onBackground, fontFamily = Literata, fontSize = 15.sp)
                }
            }
        }
    }
    PanelRow(stringResource(R.string.panel_highlight)) {
        // A segmented choice (the prototype's): a dark track; the chosen option is a cream pill with dark text
        Row(
            Modifier
                .weight(1f)
                .height(52.dp)
                .background(SegmentTrack, RoundedCornerShape(26.dp))
                .padding(4.dp)
                .selectableGroup(),
        ) {
            HighlightStyle.entries.forEach { option ->
                val on = option == settings.highlight
                val name = stringResource(
                    when (option) {
                        HighlightStyle.FLOW -> R.string.highlight_flow
                        HighlightStyle.SENTENCE -> R.string.highlight_sentence
                        HighlightStyle.OFF -> R.string.highlight_off
                    },
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(22.dp))
                        .background(if (on) Cream else Color.Transparent)
                        .selectable(selected = on, role = Role.RadioButton) { onHighlight(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(name, color = if (on) DarkSurface else Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
        }
    }
}

/** The Highlight choice's track: darker than the panel. */
private val SegmentTrack = Color(0xFF1C1214)

/** One line of the Chapters panel. [startMs] null = no audio for it (a contents entry); [page] null = audio only. */
data class ChapterLine(
    val number: String,
    val name: String,
    val length: String?,
    val progress: Float,
    val current: Boolean,
    val startMs: Long?,
    val page: Int?,
)

/** The Chapters panel: mono number, name, mono length, a thin progress line; the current chapter in cream. */
@Composable
fun ChaptersPanelContent(lines: List<ChapterLine>, onPick: (ChapterLine) -> Unit) {
    val currentIndex = lines.indexOfFirst { it.current }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0))
    val playingNow = stringResource(R.string.reader_current_chapter)
    LazyColumn(state = listState, modifier = Modifier.heightIn(max = 380.dp).padding(horizontal = 0.dp)) {
        itemsIndexed(lines, key = { i, _ -> i }) { _, line ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onPick(line) }
                    .semantics { if (line.current) contentDescription = "${line.name}, $playingNow" }
                    .padding(horizontal = 0.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(line.number, color = if (line.current) Cream else Number,
                        style = ReedText.mono.copy(fontSize = 12.sp, letterSpacing = 0.em, fontWeight = FontWeight.Normal),
                        modifier = Modifier.width(44.dp))
                    Text(line.name, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.Medium, fontSize = 14.5.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    line.length?.let {
                        Text(it, color = Key, style = ReedText.mono.copy(fontSize = 11.5.sp, letterSpacing = 0.em, fontWeight = FontWeight.Normal),
                            modifier = Modifier.padding(start = 10.dp))
                    }
                }
                if (line.startMs != null) {
                    val p = line.progress
                    Box(
                        Modifier
                            .padding(start = 44.dp, top = 10.dp)
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Track)
                            .drawBehind { drawRect(Cream, size = Size(size.width * p, size.height)) },
                    )
                }
            }
        }
    }
}

/** The Chapters panel's lines from the audio's chapters: lengths, and progress from where the audio is. */
fun chapterLines(
    chapters: List<com.trnzdeus.reed.data.BookChapter>,
    positionMs: Long?,
    name: (Int) -> String,
): List<ChapterLine> {
    val current = positionMs?.let { com.trnzdeus.reed.audio.BookChapters.indexAt(chapters, it) }
    return chapters.mapIndexed { i, c ->
        val length = c.endMs - c.startMs
        val progress = when {
            positionMs == null -> 0f
            positionMs >= c.endMs -> 1f
            positionMs <= c.startMs -> 0f
            else -> ((positionMs - c.startMs).toFloat() / length.coerceAtLeast(1)).coerceIn(0f, 1f)
        }
        ChapterLine("%02d".format(i + 1), name(i), formatTime(length), progress, i == current, c.startMs, c.epubChapter)
    }
}
