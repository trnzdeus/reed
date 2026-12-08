package com.trnzdeus.reed.book

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import com.trnzdeus.reed.data.PrepareMode
import com.trnzdeus.reed.ui.CreamButton
import com.trnzdeus.reed.ui.ChipGap
import com.trnzdeus.reed.ui.DarkCheckbox
import com.trnzdeus.reed.ui.DarkChip
import com.trnzdeus.reed.ui.DarkMenu
import com.trnzdeus.reed.ui.DarkSwitch
import com.trnzdeus.reed.ui.MenuAction
import com.trnzdeus.reed.ui.MonoLabel
import com.trnzdeus.reed.ui.PanelTextButton
import com.trnzdeus.reed.ui.StatusWidth
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import com.trnzdeus.reed.ui.theme.PanelMuted
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import com.trnzdeus.reed.ui.DarkSegmented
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
 * closes it.
 *
 * [keepBuilt] (Step 34c, the Book screen's panels): a closed panel isn't thrown away but kept built and laid out, hidden
 * (not drawn, below the screen, untouchable, invisible to TalkBack), so opening it only has to show it. Without it, a
 * closed panel stays composed only while sliding out, then disappears.
 */
@Composable
fun BoxScope.Panel(
    visible: Boolean,
    title: String,
    onDismiss: () -> Unit,
    showTitle: Boolean = true,
    keepBuilt: Boolean = false,
    /** Swiping the panel down (past ~80 dp) closes it too (Step 37: "Match the pulse"); null: no swipe. */
    onSwipeDown: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shown by animateFloatAsState(if (visible) 1f else 0f, tween(500, easing = Ease), label = "panel")
    val hidden = !visible && shown == 0f
    if (hidden && !keepBuilt) return
    // The scrim: tap to close (and it catches touches meant for the page behind). Not there at all while hidden.
    if (!hidden) Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown }
            .background(Color(0xFF120A0A).copy(alpha = 0.38f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    )
    val nav = com.trnzdeus.reed.ui.steadyNavBottom() // F2: steady when the bars hide
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .graphicsLayer {
                // Hidden: below the screen and not drawn (alpha 0), so it costs nothing per frame and catches no touch
                translationY = (1f - shown) * size.height * 1.05f
                alpha = if (hidden) 0f else 1f
            }
            .then(if (hidden) Modifier.clearAndSetSemantics { } else Modifier.semantics { paneTitle = title }) // TalkBack skips it
            .background(DarkSurface, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .then(if (hidden) Modifier else Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }) // touches stay in the panel
            .then(
                if (onSwipeDown == null || hidden) Modifier
                else Modifier.pointerInput(onSwipeDown) {
                    var dragged = 0f
                    detectVerticalDragGestures(
                        onDragStart = { dragged = 0f },
                        onDragEnd = { if (dragged > 80.dp.toPx()) onSwipeDown() },
                    ) { _, dy -> dragged += dy }
                },
            )
            // Above the keyboard when one is open (the Note panel's text box); the navigation bar is already counted
            .windowInsetsPadding(WindowInsets.ime.exclude(com.trnzdeus.reed.ui.navBarsSteady()))
            .padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 30.dp + nav),
    ) {
        // (The word card shows its headword large instead; [title] still names the panel for TalkBack)
        if (showTitle) Text(title, color = Cream, fontFamily = FrauncesTitle, fontWeight = FontWeight.Medium, fontSize = 22.sp,
            modifier = Modifier.padding(bottom = 18.dp))
        content()
    }
    // How long opening took (tag PanelTiming): from the tap that asked for it to its first frame on screen
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        withFrameNanos { }
        PanelTiming.shown(title)
    }
}

/**
 * Times opening a panel (Step 34c): [markOpen] when a tap asks for one, [shown] on its first frame on screen; logged
 * as "‹title› on screen X ms after opening (first time / again)".
 */
object PanelTiming {
    private var askedAt = 0L
    private val opened = HashSet<String>()

    fun markOpen() {
        askedAt = android.os.SystemClock.elapsedRealtime()
    }

    fun shown(title: String) {
        if (askedAt == 0L) return
        val ms = android.os.SystemClock.elapsedRealtime() - askedAt
        askedAt = 0L
        android.util.Log.i("PanelTiming", "$title on screen $ms ms after opening (${if (opened.add(title)) "first time" else "again"})")
    }
}

/** One labelled row of the Aa panel: "SIZE", "THEME", "HIGHLIGHT" in mono on the left (one line). */
@Composable
internal fun PanelRow(label: String, content: @Composable RowScope.() -> Unit) {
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
    timing: AaTiming? = null,
    onTimingChange: (Int) -> Unit = {},
    onTimingDone: (Int) -> Unit = {},
    /** "Check timing…" (Step 37): opens "Match the pulse"; null hides the button. */
    onCheckTiming: (() -> Unit)? = null,
    /** W10 "Sync looks wrong?": opens the report panel for the chapter playing / on the page; null hides it. */
    onSyncLooksWrong: (() -> Unit)? = null,
    /** Step 42: false for a book with no audio: no Narrator row (and no [timing]: Size and Theme only). */
    narrator: Boolean = true,
    /** Step 42b: false for a book with no text (an audiobook alone): Theme only. */
    textSize: Boolean = true,
) {
    val sizes = ReaderSettings.TEXT_SIZES
    val index = sizes.indexOf(settings.textSizeSp).coerceAtLeast(0)
    if (textSize) PanelRow(stringResource(R.string.panel_size)) {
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
    if (narrator) PanelRow(stringResource(R.string.panel_highlight)) {
        // A segmented choice (the prototype's): a dark track; the chosen option is a cream pill with dark text
        DarkSegmented(
            options = HighlightStyle.entries,
            selected = settings.highlight,
            label = { option ->
                stringResource(
                    when (option) {
                        HighlightStyle.FLOW -> R.string.highlight_flow
                        HighlightStyle.SENTENCE -> R.string.highlight_sentence
                        HighlightStyle.OFF -> R.string.highlight_off
                    },
                )
            },
            onSelect = onHighlight,
            modifier = Modifier.weight(1f),
        )
    }
    if (timing != null) TimingRow(timing, onTimingChange, onTimingDone, onCheckTiming, onSyncLooksWrong)
}

/** The Timing row's state: the offset shown (ms, + = later), and the name of the output (earphone profile) it's for. */
data class AaTiming(val offsetMs: Int, val outputName: String)

/**
 * "Timing" (Step 35, design v4.4): a slider from −400 to +400 ms in 10 ms steps, "Earlier" on the left and "Later" on the
 * right, the value in mono ("+40 MS"; double-tap it to reset to 0) and the output's name under it (Step 36:
 * "GALAXY BUDS3", "PHONE SPEAKER", "WIRED"). While dragging,
 * [onChange] moves the highlight live; [onDone] saves.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun TimingRow(timing: AaTiming, onChange: (Int) -> Unit, onDone: (Int) -> Unit, onCheckTiming: (() -> Unit)?, onSyncLooksWrong: (() -> Unit)? = null) {
    var value by remember(timing.offsetMs) { mutableFloatStateOf(timing.offsetMs.toFloat()) }
    val ms = (value / 10f).roundToInt() * 10
    val description = when {
        ms > 0 -> stringResource(R.string.timing_described_later, ms)
        ms < 0 -> stringResource(R.string.timing_described_earlier, -ms)
        else -> stringResource(R.string.timing_described_zero)
    }
    val output = timing.outputName
    val reset = stringResource(R.string.timing_reset)
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.Top) {
        Text(stringResource(R.string.panel_timing).uppercase(), color = Key, style = ReedText.mono.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Normal),
            maxLines = 1, softWrap = false, modifier = Modifier.width(82.dp).padding(top = 16.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            TimingSlider(value, description, onChange = { v -> value = v.toFloat(); onChange(v) }, onDone = onDone)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The value: double-tap to put it back to 0
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .widthIn(min = 72.dp)
                        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { value = 0f; onDone(0) }) }
                        .semantics { contentDescription = "$description. $reset"; onClick(label = reset) { value = 0f; onDone(0); true } }
                        .testTag(TIMING_VALUE_TAG),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(com.trnzdeus.reed.audio.Timing.label(ms), color = Cream, style = ReedText.mono.copy(fontSize = 12.sp, letterSpacing = 0.1.em, fontWeight = FontWeight.Normal))
                }
                Spacer(Modifier.weight(1f))
                Text(output.uppercase(), color = Key, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.14.em, fontWeight = FontWeight.Normal),
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).testTag(TIMING_OUTPUT_TAG))
            }
            // "Match the pulse" (Step 37): a quick check of this output's timing
            // "Check timing…" and (W10) "Sync looks wrong?", side by side
            if (onCheckTiming != null || onSyncLooksWrong != null) Row(verticalAlignment = Alignment.CenterVertically) {
                if (onCheckTiming != null) {
                    com.trnzdeus.reed.ui.PanelTextButton(stringResource(R.string.pulse_check_timing), onCheckTiming,
                        Modifier.offset(x = (-14).dp).testTag(CHECK_TIMING_TAG))
                }
                if (onSyncLooksWrong != null) {
                    com.trnzdeus.reed.ui.PanelTextButton(stringResource(R.string.sync_looks_wrong), onSyncLooksWrong,
                        Modifier.offset(x = (-14).dp).testTag(SYNC_LOOKS_WRONG_TAG))
                }
            }
        }
    }
}

/**
 * The Timing slider (Steps 35–37; the Aa panel and "Match the pulse" share it): −400…+400 ms in 10 ms steps, "Earlier"
 * on the left and "Later" on the right, a thin track that's cream from the middle (0) to the value. [onChange] while
 * dragging (whole 10 ms steps), [onDone] when let go. [description]: what TalkBack says.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TimingSlider(value: Float, description: String, onChange: (Int) -> Unit, onDone: (Int) -> Unit, modifier: Modifier = Modifier) {
    var latest by remember { mutableFloatStateOf(value) }
    latest = value
    Box(modifier) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.timing_earlier), color = PanelMuted, fontFamily = Manrope, fontSize = 12.sp)
                // The Slider sizes itself to its 20 dp thumb, so a 48 dp box around it gives the touch target
                Box(Modifier.weight(1f).padding(horizontal = 10.dp).height(48.dp).testTag(TIMING_SLIDER_TAG), contentAlignment = Alignment.Center) {
                Slider(
                    value = value,
                    onValueChange = { v ->
                        latest = v
                        onChange((v / 10f).roundToInt() * 10)
                    },
                    onValueChangeFinished = { onDone((latest / 10f).roundToInt() * 10) },
                    valueRange = -400f..400f,
                    steps = 79, // 10 ms steps
                    thumb = { Box(Modifier.size(20.dp).background(Cream, CircleShape)) },
                    track = { state ->
                        // A thin track; cream from the middle (0) to the value, so "earlier" and "later" read at a glance
                        val f = (state.value + 400f) / 800f
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Track)
                                .drawBehind {
                                    val mid = size.width / 2
                                    val x = size.width * f
                                    drawRect(Cream, topLeft = androidx.compose.ui.geometry.Offset(minOf(mid, x), 0f), size = Size(kotlin.math.abs(x - mid), size.height))
                                    drawRect(Cream, topLeft = androidx.compose.ui.geometry.Offset(mid - 1.dp.toPx(), 0f), size = Size(2.dp.toPx(), size.height))
                                },
                        )
                    },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
                )
                }
                Text(stringResource(R.string.timing_later), color = PanelMuted, fontFamily = Manrope, fontSize = 12.sp)
            }
    }
}

const val TIMING_SLIDER_TAG = "timing-slider"
const val TIMING_OUTPUT_TAG = "timing-output"
const val CHECK_TIMING_TAG = "check-timing"
const val TIMING_VALUE_TAG = "timing-value"


/**
 * One line of the Chapters panel. [startMs] null = no audio for it (a contents entry); [page] null = audio only.
 * Step 31: [audioIndex] its audio chapter; [ready] null = nothing to prepare (no text or no audio), else whether its
 * sentence sync is ready; [preparing] how far its preparing got (0…1) while it's being prepared; [audioMs] its length.
 */
data class ChapterLine(
    val number: String,
    val name: String,
    val length: String?,
    val progress: Float,
    val current: Boolean,
    val startMs: Long?,
    val page: Int?,
    val audioIndex: Int? = null,
    val ready: Boolean? = null,
    val preparing: Float? = null,
    /** Step 41h: every try to prepare it failed ("Couldn't prepare" + "Retry"). */
    val failed: Boolean = false,
    val audioMs: Long = 0,
    /** Step 41e: where its text starts (a chapter can start inside a file); the panel opens the book there. */
    val at: com.trnzdeus.reed.epub.SentenceId? = null,
)

/** The Chapters panel's preparing controls (Step 31). Null = the book has no audio chapters to prepare. */
class ChapterPreparing(
    val mode: PrepareMode,
    val onModeChange: (PrepareMode) -> Unit,
    /** "~2 min" for chapters of these audio lengths, from this phone's measured speed. */
    val estimate: (List<Long>) -> String,
    val onPrepare: (List<Int>) -> Unit,
    val onResync: (Int) -> Unit,
    /** Step 41h: "Retry" on a chapter that couldn't be prepared. */
    val onRetry: (Int) -> Unit = {},
    /** W10: "Report a sync problem" on a chapter's long-press menu (an audio chapter index); null hides it. */
    val onReport: ((Int) -> Unit)? = null,
)

/**
 * The Chapters panel: mono number, name, mono length, a thin progress line; the current chapter in cream.
 * Step 31: a dot after the length = not ready yet; a short thin line instead = being prepared. Below: the book's mode
 * and "Prepare…", which turns the list into a selection (checkboxes, quick chips, "Prepare 6 chapters · ~2 min").
 * Long-press a ready chapter: "Re-sync this chapter". Step 41h: a chapter whose every try failed shows a mono
 * "COULDN'T PREPARE" with a "Retry" text button under its name, instead of the dot.
 */
@Composable
fun ChaptersPanelContent(
    lines: List<ChapterLine>,
    preparing: ChapterPreparing? = null,
    /** Step 42: the bottom row's mono label when there's nothing to prepare ("NO AUDIOBOOK YET"); null: none. */
    footer: String? = null,
    /** Step 43: the bottom row's text button ("Add audiobook…" / "Add ebook…") and what it does; null: none. */
    footerAction: Pair<String, () -> Unit>? = null,
    onPick: (ChapterLine) -> Unit,
) {
    val currentIndex = lines.indexOfFirst { it.current }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0))
    val playingNow = stringResource(R.string.reader_current_chapter)
    val notReadyText = stringResource(R.string.chapters_not_ready)
    val beingPrepared = stringResource(R.string.chapters_being_prepared)
    val couldntPrepare = stringResource(R.string.chapters_couldnt_prepare)
    val retryText = stringResource(R.string.chapters_retry)
    var selecting by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(emptySet<Int>()) }
    var menu by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    // The lines that can be chosen: not ready yet (and not being prepared already)
    val choosable = lines.filter { it.ready == false && it.preparing == null && !it.failed && it.audioIndex != null }
    LazyColumn(state = listState, modifier = Modifier.heightIn(max = if (selecting) 330.dp else 380.dp)) {
        itemsIndexed(lines, key = { i, _ -> i }) { _, line ->
            val canChoose = selecting && line in choosable
            val isChosen = line.audioIndex in chosen
            val placed = remember { object { var centre = Offset.Zero } }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .onGloballyPositioned { placed.centre = it.boundsInWindow().center }
                    .then(
                        when {
                            selecting -> Modifier
                                .graphicsLayer { alpha = if (canChoose) 1f else 0.45f }
                                .toggleable(value = isChosen, enabled = canChoose, role = Role.Checkbox) { on ->
                                    chosen = if (on) chosen + line.audioIndex!! else chosen - line.audioIndex!!
                                }
                            else -> Modifier.combinedClickable(
                                onClick = { onPick(line) },
                                onLongClick = if (preparing != null && line.audioIndex != null && (line.ready == true || preparing.onReport != null)) {
                                    { menu = line.audioIndex to placed.centre }
                                } else null,
                            )
                        },
                    )
                    .semantics {
                        val state = when {
                            line.preparing != null -> beingPrepared
                            line.failed -> couldntPrepare
                            line.ready == false -> notReadyText
                            else -> null
                        }
                        val parts = listOfNotNull(line.name.takeIf { line.current || state != null }, playingNow.takeIf { line.current }, state)
                        if (parts.isNotEmpty()) contentDescription = parts.joinToString(", ")
                    }
                    .padding(horizontal = 0.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (selecting) {
                        Box(Modifier.width(44.dp)) { if (canChoose) DarkCheckbox(isChosen) }
                    } else {
                        Text(line.number, color = if (line.current) Cream else Number,
                            style = ReedText.mono.copy(fontSize = 12.sp, letterSpacing = 0.em, fontWeight = FontWeight.Normal),
                            modifier = Modifier.width(44.dp))
                    }
                    Text(line.name, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.Medium, fontSize = 14.5.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    line.length?.let {
                        Text(it, color = Key, style = ReedText.mono.copy(fontSize = 11.5.sp, letterSpacing = 0.em, fontWeight = FontWeight.Normal),
                            modifier = Modifier.padding(start = 10.dp))
                    }
                    // After the length: a dot (not ready yet) or a short thin line filling up (being prepared)
                    if (preparing != null && line.ready != null) {
                        Box(Modifier.padding(start = 8.dp).width(StatusWidth), contentAlignment = Alignment.Center) {
                            val p = line.preparing
                            when {
                                p != null -> Box(
                                    Modifier.testTag(PREPARING_LINE_TAG).fillMaxWidth().height(1.5.dp).clip(RoundedCornerShape(1.dp))
                                        .background(Track).drawBehind { drawRect(Key, size = Size(size.width * p, size.height)) },
                                )
                                line.ready == false && !line.failed -> Box(Modifier.testTag(NOT_READY_DOT_TAG).size(5.dp).background(Key, CircleShape))
                            }
                        }
                    }
                }
                // Step 41h: every try failed. Said plainly, in the quiet mono label (no warning colour), with a way out
                if (line.failed && preparing != null && !selecting && line.audioIndex != null) {
                    Row(Modifier.padding(start = 44.dp, top = 2.dp).testTag(COULDNT_PREPARE_TAG), verticalAlignment = Alignment.CenterVertically) {
                        MonoLabel(couldntPrepare, Modifier.weight(1f))
                        PanelTextButton(retryText, onClick = { preparing.onRetry(line.audioIndex) }, modifier = Modifier.testTag(RETRY_TAG))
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
    if (preparing == null) {
        if (footer != null) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            MonoLabel(footer.uppercase(), Modifier.weight(1f))
            footerAction?.let { (label, action) -> PanelTextButton(label, action) }
        }
        return
    }
    if (selecting) {
        PrepareSelection(lines, choosable, chosen, preparing, onChoose = { chosen = it }, onCancel = {
            selecting = false
            chosen = emptySet()
        }) {
            preparing.onPrepare(chosen.sorted())
            selecting = false
            chosen = emptySet()
        }
    } else {
        // The book's mode and "Prepare…"
        val label = stringResource(if (preparing.mode == PrepareMode.AUTOMATIC) R.string.chapters_preparing_auto else R.string.chapters_preparing_pick)
        val switchName = stringResource(R.string.chapters_mode_switch)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .toggleable(value = preparing.mode == PrepareMode.AUTOMATIC, role = Role.Switch) { on ->
                        preparing.onModeChange(if (on) PrepareMode.AUTOMATIC else PrepareMode.PICK)
                    }
                    .semantics { contentDescription = switchName },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoLabel(label)
                DarkSwitch(preparing.mode == PrepareMode.AUTOMATIC, Modifier.padding(start = 10.dp).scale(0.82f))
            }
            PanelTextButton(stringResource(R.string.chapters_prepare), onClick = { selecting = true })
        }
    }
    menu?.let { (index, at) ->
        val ready = lines.firstOrNull { it.audioIndex == index }?.ready == true
        val actions = buildList {
            if (ready) add(MenuAction(stringResource(R.string.chapters_resync)) { preparing.onResync(index) })
            preparing.onReport?.let { report -> add(MenuAction(stringResource(R.string.chapters_report)) { report(index) }) }
        }
        DarkMenu(at, actions, onDismiss = { menu = null }, overDarkPanel = true)
    }
}

/** "Prepare…": quick chips, then Cancel and "Prepare 6 chapters · ~2 min". */
@Composable
private fun PrepareSelection(
    lines: List<ChapterLine>,
    choosable: List<ChapterLine>,
    chosen: Set<Int>,
    preparing: ChapterPreparing,
    onChoose: (Set<Int>) -> Unit,
    onCancel: () -> Unit,
    onPrepare: () -> Unit,
) {
    BackHandler(onBack = onCancel)
    val chips = PrepareChips.of(lines, choosable)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = ChipGap) {
        DarkChip(stringResource(R.string.chapters_from_here), on = chosen.isNotEmpty() && chosen == chips.fromHere, onClick = { onChoose(chips.fromHere) })
        DarkChip(stringResource(R.string.chapters_next_3), on = chosen.isNotEmpty() && chosen == chips.next3, onClick = { onChoose(chips.next3) })
        DarkChip(stringResource(R.string.chapters_all), on = chosen.isNotEmpty() && chosen == chips.all, onClick = { onChoose(chips.all) })
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        PanelTextButton(stringResource(R.string.chapters_cancel), onClick = onCancel)
        Spacer(Modifier.weight(1f))
        val lengths = lines.filter { it.audioIndex in chosen }.map { it.audioMs }
        val label = if (chosen.isEmpty()) stringResource(R.string.chapters_choose_some)
            else pluralStringResource(R.plurals.chapters_prepare_button, chosen.size, chosen.size, preparing.estimate(lengths))
        CreamButton(label, onClick = onPrepare, enabled = chosen.isNotEmpty())
    }
}

/** The quick choices, as sets of audio chapters not ready yet: from the current chapter on, the next 3 of those, all. */
internal class PrepareChips(val fromHere: Set<Int>, val next3: Set<Int>, val all: Set<Int>) {
    companion object {
        fun of(lines: List<ChapterLine>, choosable: List<ChapterLine>): PrepareChips {
            val current = lines.indexOfFirst { it.current }.coerceAtLeast(0)
            val after = choosable.filter { lines.indexOf(it) >= current }.mapNotNull { it.audioIndex }
            return PrepareChips(after.toSet(), after.take(3).toSet(), choosable.mapNotNull { it.audioIndex }.toSet())
        }
    }
}

const val NOT_READY_DOT_TAG = "chapter-not-ready"
const val PREPARING_LINE_TAG = "chapter-preparing"
const val COULDNT_PREPARE_TAG = "chapter-couldnt-prepare"
const val RETRY_TAG = "chapter-retry"

/** The Chapters panel's lines from the audio's chapters: lengths, and progress from where the audio is. */
fun chapterLines(
    chapters: List<com.trnzdeus.reed.data.BookChapter>,
    positionMs: Long?,
    name: (Int) -> String,
): List<ChapterLine> {
    val current = positionMs?.let { com.trnzdeus.reed.audio.BookChapters.indexAt(chapters, it) }
    // Step 48: only real chapters are numbered (credits, a prologue, a title page… show just their name)
    val numbers = com.trnzdeus.reed.audio.ChapterNumbers.of(com.trnzdeus.reed.audio.ChapterNumbers.parts(chapters))
    // A chapter with no audio isn't listed (Step 39c: opening credits of no length, when a one-file book's intro runs
    // straight into chapter 1)
    return chapters.mapIndexedNotNull { i, c ->
        val length = c.endMs - c.startMs
        if (length <= 0) return@mapIndexedNotNull null
        val progress = when {
            positionMs == null -> 0f
            positionMs >= c.endMs -> 1f
            positionMs <= c.startMs -> 0f
            else -> ((positionMs - c.startMs).toFloat() / length.coerceAtLeast(1)).coerceIn(0f, 1f)
        }
        ChapterLine(numbers[i]?.let { "%02d".format(it) }.orEmpty(), name(i), formatTime(length), progress, i == current, c.startMs, c.epubChapter, audioIndex = i, audioMs = length, at = c.text?.start)
    }
}
