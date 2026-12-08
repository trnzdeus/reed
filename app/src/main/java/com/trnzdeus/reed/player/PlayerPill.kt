package com.trnzdeus.reed.player

import com.trnzdeus.reed.ui.reduceMotion
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.SleepTimer
import com.trnzdeus.reed.audio.Speed
import com.trnzdeus.reed.audio.formatTime
import com.trnzdeus.reed.audio.sync.SyncStatus
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.library.BookCover
import com.trnzdeus.reed.ui.BookTitles
import com.trnzdeus.reed.ui.cover.PILL_SLOT
import com.trnzdeus.reed.ui.cover.coverSlot
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.Doto
import com.trnzdeus.reed.ui.theme.FrauncesTitle
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.NightTokens
import com.trnzdeus.reed.ui.theme.PlexMono
import com.trnzdeus.reed.ui.theme.ReedText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// The prototype's colours for things on the dark pill (.sheet, .mini-text .b, .eyebrow, .scrub, .pchip, .grab)
private val Muted = Color(0xFFB8A68E)
private val Eyebrow = Color(0xFFA08B77)
private val BarDim = Color(0xFF5D4447)
private val Line = Color(0xFF4A3236)
private val Grab = Color(0xFF5B4446)
private val OnCream = NightTokens.background
private val Ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Where the player sheet is: a position in dp (0 = open, [SheetMath.MINI_OFFSET] = closed to the pill), moved by the
 * finger or by a spring. Kept above the screens (in MainActivity), so the pill stays put when you change screens.
 */
@Stable
class PlayerSheetState internal constructor(private val scope: CoroutineScope, private val reduceMotion: Boolean) {
    val offset = Animatable(SheetMath.MINI_OFFSET)
    var isOpen by mutableStateOf(false)
        private set

    /** 0 closed … 1 open. Reading it inside drawing/graphicsLayer code redraws without rebuilding the screen. */
    val openness: Float get() = SheetMath.openness(offset.value)

    fun open() = settle(true, 0f)
    fun close() = settle(false, 0f)

    /** Let go: spring to open or closed, starting at the finger's speed so it carries on smoothly. */
    internal fun settle(open: Boolean, velocityDpPerS: Float) {
        isOpen = open
        val target = if (open) 0f else SheetMath.MINI_OFFSET
        scope.launch {
            if (reduceMotion) offset.snapTo(target)
            else offset.animateTo(target, spring(SheetMath.DAMPING_RATIO, SheetMath.STIFFNESS), initialVelocity = velocityDpPerS)
        }
    }

    internal fun dragTo(y: Float) {
        scope.launch { offset.snapTo(y) }
    }

    /** How much of the screen's bottom the sheet covers right now, in dp (for keeping text above it). */
    fun coveredDp(navigationBarDp: Float): Float {
        val p = openness
        return SheetMath.SHEET_HEIGHT + navigationBarDp - offset.value + SheetMath.inset(p)
    }
}

/** A sheet state that respects the phone's "Remove animations" setting (then it moves without the spring). */
@Composable
fun rememberPlayerSheetState(): PlayerSheetState {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember {
        PlayerSheetState(scope, reduceMotion = reduceMotion(context))
    }
}

/**
 * The book the pill is for, with the numbers to show while the player doesn't have it loaded (from the Library's
 * numbers: chapter, time left, %).
 */
data class PillBook(
    val book: Book,
    val chapterShort: String?,
    val timeLeft: String?,
    val percent: String,
    val progress: Float,
    /** Where it is in its audio (whole-book ms), as worked out for these numbers; null if unknown (Step 42b: the listening view's chapter). */
    val positionMs: Long? = null,
)

/** What the pill's buttons do. */
class PillActions(
    val onPlay: () -> Unit,
    val onSkip: (deltaMs: Long) -> Unit,
    val onSeek: (positionMs: Long) -> Unit,
    val onSpeed: (Float) -> Unit,
    val onSleepFor: (durationMs: Long) -> Unit,
    val onSleepEndOfChapter: () -> Unit,
    val onSleepEndOfTrack: () -> Unit,
    val onSleepOff: () -> Unit,
    val onChapters: () -> Unit,
    /** Tapping the pill when the book isn't loaded (the Library: open the book); null = expand as usual. */
    val onTapIdle: (() -> Unit)? = null,
    /** Test builds: long-press the chapter title for the hidden loudness developer screen. */
    val onDevLoudness: (() -> Unit)? = null,
    /** The ribbon chip: bookmark the narrator's sentence (the Book screen; null = no chip). */
    val onBookmark: (() -> Unit)? = null,
)

/**
 * The player: one dark pill at the bottom (design: "Player: one dark pill with two heights"). Tap or drag it up and it
 * docks to the screen edges and grows into the full player; drag or flick it down to shrink it. Put it at the bottom of
 * a full-screen Box.
 *
 * @param live the player's state as it changes (10× a second): only the small parts that show time read it
 * @param loaded true when the player has [book] loaded (else the pill shows [book]'s saved numbers)
 * @param noAudioHere the page you're reading isn't covered by the audio (an omnibus's later books): the pill and the
 *   sheet say "No audio for this part" instead of a chapter
 * @param syncing Step 43: the book has just gained its audio and the chapter you're in is being synced first: the pill
 *   says "Ch 7 · SYNCING…" (design.md "Pair later")
 */
@Composable
fun PlayerPill(
    sheet: PlayerSheetState,
    live: State<PlayerState>,
    book: PillBook,
    loaded: Boolean,
    actions: PillActions,
    modifier: Modifier = Modifier,
    noAudioHere: Boolean = false,
    syncing: Boolean = false,
) {
    val density = LocalDensity.current
    val navDp = com.trnzdeus.reed.ui.steadyNavBottom() // F2: steady when the bars hide
    val tapIdle = actions.onTapIdle.takeIf { !loaded }
    // Which parts can be touched: decided only when crossing these thresholds, not on every frame of the movement
    val miniActive by remember { derivedStateOf { sheet.openness < 0.3f } }
    val fullActive by remember { derivedStateOf { SheetMath.fullAlpha(sheet.openness) > 0.6f } }

    Box(
        modifier
            .fillMaxWidth()
            .height(SheetMath.SHEET_HEIGHT.dp + navDp)
            .graphicsLayer {
                // Closed: only the top 84 dp shows, 12 dp above the bottom; open: docked to the edges
                translationY = (sheet.offset.value - SheetMath.inset(sheet.openness)) * density.density
            }
            .drawBehind {
                val p = sheet.openness
                val inset = SheetMath.inset(p).dp.toPx()
                val top = CornerRadius(SheetMath.CORNER.dp.toPx())
                val bottom = CornerRadius(SheetMath.bottomCorner(p).dp.toPx())
                val path = Path().apply {
                    addRoundRect(RoundRect(inset, 0f, size.width - inset, size.height, top, top, bottom, bottom))
                }
                drawPath(path, DarkSurface)
            }
            .sheetDrag(sheet, onTap = tapIdle)
            .semantics { contentDescription = "Player" },
    ) {
        // The grab bar
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
                .size(36.dp, 4.dp)
                .background(Grab, RoundedCornerShape(4.dp)),
        )
        // The pill's row: fades out and lifts as the sheet opens
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 14.dp)
                .height(58.dp)
                .graphicsLayer {
                    val p = sheet.openness
                    alpha = SheetMath.miniAlpha(p)
                    translationY = -p * 14 * density.density
                },
        ) {
            MiniRow(live, book, loaded, noAudioHere, enabled = miniActive, onPlay = actions.onPlay, syncing = syncing)
        }
        // The thin progress line along the pill's bottom edge
        Box(
            Modifier
                .padding(start = 36.dp, end = 36.dp, top = 82.dp)
                .fillMaxWidth()
                .height(2.dp)
                .graphicsLayer { alpha = (1 - sheet.openness * 3).coerceIn(0f, 1f) }
                .clip(RoundedCornerShape(2.dp))
                .background(Line)
                .drawBehind {
                    val s = live.value
                    val f = if (loaded) PillText.fraction(s.positionMs, s.durationMs) else book.progress
                    drawRect(Cream, size = Size(size.width * f, size.height))
                },
        )
        // The full player: fades in and rises once the sheet is a quarter open
        Box(
            Modifier
                .fillMaxSize()
                .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 18.dp + navDp)
                .graphicsLayer {
                    val q = SheetMath.fullAlpha(sheet.openness)
                    alpha = q
                    translationY = (1 - q) * 22 * density.density
                },
        ) {
            FullPlayer(live, book, loaded, noAudioHere, enabled = fullActive, actions = actions)
        }
    }
}

/**
 * Drag the sheet up and down (it follows the finger; past the ends it's held back), flick it, or tap it to open/close.
 * Buttons and the scrubber inside handle their own touches first: a tap they took doesn't also toggle the sheet.
 */
private fun Modifier.sheetDrag(sheet: PlayerSheetState, onTap: (() -> Unit)?): Modifier = pointerInput(sheet) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val startY = sheet.offset.value
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var dragging = false
        var totalDp = 0f
        var movedDp = 0f
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                if (dragging) {
                    change.consume()
                    val velocityDp = tracker.calculateVelocity().y / density
                    sheet.settle(SheetMath.settleOpen(sheet.offset.value, velocityDp, movedDp, sheet.isOpen), velocityDp)
                } else if (!change.isConsumed) {
                    // A tap on the sheet itself (not on a button inside it)
                    if (onTap != null) onTap() else sheet.settle(!sheet.isOpen, 0f)
                }
                break
            }
            if (change.isConsumed && !dragging) break // the scrubber (or a list inside) took it
            tracker.addPosition(change.uptimeMillis, change.position)
            val dyDp = change.positionChange().y / density
            totalDp += dyDp
            movedDp = maxOf(movedDp, abs(totalDp))
            if (!dragging && abs(totalDp) > viewConfiguration.touchSlop / density) dragging = true
            if (dragging) {
                change.consume()
                sheet.dragTo(SheetMath.rubberBand(startY + totalDp))
            }
        }
    }
}

/** What the pill's row shows, rounded to what it displays (so it redraws once a second, not 10×). */
private data class MiniInfo(
    val chapter: String?,
    val left: String?,
    val percent: String,
    val playing: Boolean,
    /** The chapter playing has no sentence sync yet (it's being prepared): the line says so, quietly. */
    val preparing: Boolean = false,
    /** Step 41e: the chapter playing is synced but its text and audio don't fit: "SYNC UNSURE", quietly. */
    val unsure: Boolean = false,
)

@Composable
private fun MiniRow(live: State<PlayerState>, book: PillBook, loaded: Boolean, noAudioHere: Boolean, enabled: Boolean, onPlay: () -> Unit, syncing: Boolean = false) {
    val info by remember(loaded, book) {
        derivedStateOf {
            val s = live.value
            if (loaded) MiniInfo(
                PillText.chapterShort(s.chapters, s.positionMs),
                PillText.chapterLeft(s.chapters, s.positionMs, s.speed),
                PillText.percent(s.positionMs, s.durationMs),
                s.isPlaying,
                preparing = s.sync is SyncStatus.Syncing, // only changes with the status, never per percent
                unsure = s.sync is SyncStatus.Unsure,
            ) else MiniInfo(book.chapterShort, book.timeLeft, book.percent, playing = false)
        }
    }
    val title = remember(book.book.title) { BookTitles.split(book.book.title).title }
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BookCover(book.book, Modifier.size(40.dp, 60.dp).coverSlot(PILL_SLOT), keepShape = false, corner = 5.dp)
        Column(Modifier.weight(1f)) {
            Text(title, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val preparing = stringResource(R.string.player_preparing_sync)
            val unsure = stringResource(R.string.player_sync_unsure)
            val line = when {
                noAudioHere -> AnnotatedString(stringResource(R.string.player_no_audio_here))
                // Step 43: just joined, the chapter you're in is synced first: "Ch 7 · SYNCING…"
                syncing -> preparingLine(info.chapter, stringResource(R.string.player_syncing))
                // "Ch 7 · PREPARING SYNC": a mono caps label (design.md: technical labels) instead of the time left
                info.preparing -> preparingLine(info.chapter, preparing)
                // Step 41e, the same quiet label: "Ch 3 · SYNC UNSURE" (design.md "Sync unsure")
                info.unsure -> preparingLine(info.chapter, unsure)
                else -> AnnotatedString(
                    listOfNotNull(info.chapter, info.left?.let { stringResource(R.string.mini_player_left, it) }).joinToString(" · "),
                )
            }
            if (line.isNotEmpty()) {
                Text(line, color = Muted, style = ReedText.mono.copy(fontSize = 11.5.sp, letterSpacing = 0.em, fontWeight = FontWeight.Normal),
                    maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Text(pillPercent(info.percent), color = Cream.copy(alpha = 0.9f), fontFamily = Doto, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        PlayButton(info.playing, 48, enabled, onPlay)
    }
}

/** "Ch 7 · PREPARING SYNC": the chapter as usual, the label as a quiet mono caps label in the eyebrow colour. */
internal fun preparingLine(chapter: String?, label: String): AnnotatedString = buildAnnotatedString {
    if (chapter != null) append("$chapter · ")
    withStyle(SpanStyle(color = Eyebrow, fontSize = 10.5.sp, letterSpacing = 0.14.em)) { append(label.uppercase()) }
}

/**
 * The pill's "8%": the digits in Doto (the dot-matrix numerals), the % sign in IBM Plex Mono, because Doto's own % is
 * made of dots that read like "8✗" at this size. A bit smaller, on the same baseline.
 */
internal fun pillPercent(text: String): AnnotatedString = buildAnnotatedString {
    append(text.removeSuffix("%"))
    if (text.endsWith("%")) withStyle(PERCENT_SIGN) { append("%") }
}

internal val PERCENT_SIGN = SpanStyle(fontFamily = PlexMono, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)

/** The cream round play/pause button. [sizeDp] 48 in the pill, 68 in the full player (with a soft halo). */
@Composable
private fun PlayButton(playing: Boolean, sizeDp: Int, enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (playing) R.string.player_pause else R.string.player_play)
    Box(
        Modifier
            .size(sizeDp.dp)
            .then(if (sizeDp > 48) Modifier.drawBehind { drawCircle(Cream.copy(alpha = 0.08f), radius = size.minDimension / 2 + 6.dp.toPx()) } else Modifier)
            .background(Cream, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play), contentDescription = null,
            tint = OnCream, modifier = Modifier.size(if (sizeDp > 48) 28.dp else 22.dp))
    }
}

/** What the full player's header and times show, rounded to the second. */
private data class FullInfo(
    val eyebrow: String?,
    val chapterIndex: Int?,
    val left: String?,
    val position: String,
    val playing: Boolean,
    val speed: Float,
    val sleep: SleepTimer?,
    val sleepLeftSeconds: Long?,
    val sync: SyncStatus?,
)

private enum class OptionRow { MAIN, SPEED, SLEEP }

@Composable
private fun FullPlayer(live: State<PlayerState>, book: PillBook, loaded: Boolean, noAudioHere: Boolean, enabled: Boolean, actions: PillActions) {
    // (again when the book's own numbers change: they can arrive a moment after the sheet is shown)
    val info by remember(loaded, book) {
        derivedStateOf {
            val s = live.value
            val index = if (loaded) s.currentChapterIndex else null
            FullInfo(
                eyebrow = index?.let { PillText.eyebrow(s.chapters, it) },
                chapterIndex = index,
                left = if (loaded) PillText.chapterLeft(s.chapters, s.positionMs, s.speed) else book.timeLeft,
                position = if (loaded) formatTime(s.positionMs) else "",
                playing = loaded && s.isPlaying,
                speed = if (loaded) s.speed else book.book.speed,
                sleep = if (loaded) s.sleep else null,
                sleepLeftSeconds = if (loaded) s.sleepRemainingMs?.div(1000) else null,
                sync = if (loaded) s.sync else null,
            )
        }
    }
    val numbered = rememberChapterNumbering()
    val chapterName = info.chapterIndex?.let { i -> live.value.chapters.getOrNull(i)?.let { BookChapters.name(it, i, numbered) } }
    val split = remember(book.book.title) { BookTitles.split(book.book.title) }
    var row by remember { mutableStateOf(OptionRow.MAIN) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Header: "CHAPTER 18 OF 26", the chapter's name, the time left in it
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text((info.eyebrow ?: split.subtitle ?: "").uppercase(), color = Eyebrow,
                    style = ReedText.mono.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Normal), maxLines = 1)
                Text(
                    text = chapterName ?: split.title,
                    color = Cream,
                    fontFamily = FrauncesTitle,
                    fontWeight = FontWeight.Medium,
                    fontSize = 22.sp,
                    lineHeight = (22 * 1.1).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .then(actions.onDevLoudness?.let { dev -> Modifier.combinedClickable(onClick = {}, onLongClick = dev) } ?: Modifier),
                )
            }
            info.left?.let {
                Text(stringResource(R.string.mini_player_left, it), color = Muted,
                    style = ReedText.mono.copy(fontSize = 12.sp, letterSpacing = 0.em, fontWeight = FontWeight.Normal),
                    modifier = Modifier.padding(start = 12.dp, bottom = 2.dp))
            }
        }
        DarkSyncLine(info.sync, noAudioHere)
        // The bar-style scrubber over the chapter playing
        Column {
            Scrubber(live, loaded, book.progress, enabled && loaded, actions.onSeek)
            Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                val mono = ReedText.mono.copy(fontSize = 11.5.sp, letterSpacing = 0.em, fontWeight = FontWeight.Normal)
                Text(info.position, color = Muted, style = mono, modifier = Modifier.weight(1f))
                info.left?.let { Text(stringResource(R.string.player_time_left, it), color = Muted, style = mono) }
            }
        }
        // −15 s · play · +30 s
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(34.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            SkipButton(R.drawable.ic_replay, "15", stringResource(R.string.player_back_15), enabled && loaded) { actions.onSkip(-15_000) }
            PlayButton(info.playing, 68, enabled, actions.onPlay)
            SkipButton(R.drawable.ic_forward, "30", stringResource(R.string.player_forward_30), enabled && loaded) { actions.onSkip(30_000) }
        }
        // Speed · sleep · Chapters; speed and sleep slide in as rows of options inside the sheet
        OptionRows(
            row = row,
            onRow = { row = it },
            info = info,
            loaded = loaded,
            enabled = enabled,
            hasChapters = live.value.chapters.isNotEmpty() && loaded,
            actions = actions,
        )
    }
}

@Composable
private fun DarkSyncLine(sync: SyncStatus?, noAudioHere: Boolean) {
    val text = when {
        noAudioHere -> stringResource(R.string.player_no_audio_here)
        else -> when (sync) {
        is SyncStatus.Syncing -> stringResource(R.string.sync_syncing, (sync.progress * 100).toInt()).uppercase()
        is SyncStatus.Failed -> stringResource(R.string.sync_failed)
        is SyncStatus.Unsure -> stringResource(R.string.player_sync_unsure).uppercase()
        else -> return // synced (the usual case) or nothing to sync: no line, keeps the sheet calm
        }
    }
    Text(text, color = Eyebrow, style = ReedText.mono.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Normal),
        modifier = Modifier.offset(y = (-8).dp))
}

private const val BARS = 46
/** The scrubber's bar heights (dp), worked out once (the prototype's formula). */
private val BAR_HEIGHTS = FloatArray(BARS) { i ->
    8f + (sin(i * 1.3) * cos(i * 0.45)).let { abs(it) }.toFloat() * 34f + if (i % 5 == 0) 6f else 0f
}

/**
 * 46 bars across the chapter playing: done ones in cream. Drawn in one pass that reads the position while drawing (so
 * it redraws 10× a second without rebuilding anything). Drag or tap: the time follows your finger, the jump happens
 * when you let go.
 */
@Composable
private fun Scrubber(live: State<PlayerState>, loaded: Boolean, idleProgress: Float, enabled: Boolean, onSeek: (Long) -> Unit) {
    var dragFraction by remember { mutableFloatStateOf(-1f) }
    val label = stringResource(R.string.player_position)
    BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp)) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        fun seekTo(fraction: Float) {
            val s = live.value
            PillText.positionInChapter(s.chapters, s.positionMs, s.durationMs, fraction)?.let(onSeek)
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = label }
                .then(
                    if (enabled) Modifier
                        .pointerInput(Unit) { detectTapGestures { seekTo(it.x / widthPx) } }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { dragFraction = (it.x / widthPx).coerceIn(0f, 1f) },
                                onDrag = { change, _ -> change.consume(); dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f) },
                                onDragEnd = { seekTo(dragFraction); dragFraction = -1f },
                                onDragCancel = { dragFraction = -1f },
                            )
                        }
                    else Modifier,
                ),
        ) {
            val s = live.value
            val f = when {
                dragFraction >= 0f -> dragFraction
                loaded -> PillText.chapterFraction(s.chapters, s.positionMs, s.durationMs)
                else -> idleProgress
            }
            val gap = 3.dp.toPx()
            val bar = (size.width - gap * (BARS - 1)) / BARS
            val radius = CornerRadius(3.dp.toPx())
            val done = (f * BARS).toInt()
            for (i in 0 until BARS) {
                val h = BAR_HEIGHTS[i].dp.toPx().coerceAtMost(size.height)
                drawRoundRect(if (i < done) Cream else BarDim, Offset(i * (bar + gap), (size.height - h) / 2), Size(bar, h), radius)
            }
            val x = (f * size.width).coerceIn(1f, size.width - 1f)
            drawRoundRect(Cream.copy(alpha = 0.15f), Offset(x - 4.dp.toPx(), 0f), Size(8.dp.toPx(), size.height), CornerRadius(4.dp.toPx()))
            drawRoundRect(Cream, Offset(x - 1.dp.toPx(), 2.dp.toPx()), Size(2.dp.toPx(), size.height - 4.dp.toPx()), CornerRadius(2.dp.toPx()))
        }
    }
}

@Composable
private fun SkipButton(icon: Int, seconds: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Cream, modifier = Modifier.size(30.dp))
        Text(seconds, color = Cream, style = ReedText.mono.copy(fontSize = 9.5.sp, letterSpacing = 0.em), modifier = Modifier.padding(top = 3.dp))
    }
}

/** The chip row (speed, sleep, Chapters) and the two option rows that slide in from the right in its place. */
@Composable
private fun OptionRows(
    row: OptionRow,
    onRow: (OptionRow) -> Unit,
    info: FullInfo,
    loaded: Boolean,
    enabled: Boolean,
    hasChapters: Boolean,
    actions: PillActions,
) {
    val slide = tween<Float>(450, easing = Ease)
    @Composable
    fun Layer(which: OptionRow, content: @Composable () -> Unit) {
        val shown = row == which
        // The main row slides away to the left; the option rows come in from the right
        val away by animateFloatAsState(if (shown) 0f else if (which == OptionRow.MAIN) -0.3f else 0.3f, slide, label = "slide")
        val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(300, easing = Ease), label = "fade")
        BoxWithConstraints(Modifier.fillMaxWidth().height(42.dp)) {
            val w = constraints.maxWidth
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = away * w; this.alpha = alpha }, contentAlignment = Alignment.Center) {
                if (shown || alpha > 0.01f) content()
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(42.dp)) {
        Layer(OptionRow.MAIN) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PChip(Speed.label(info.speed), on = false, mono = true, enabled = enabled && loaded && row == OptionRow.MAIN,
                    description = stringResource(R.string.player_speed_current, Speed.label(info.speed))) { onRow(OptionRow.SPEED) }
                val sleepText = when {
                    info.sleep is SleepTimer.EndOfTrack -> stringResource(R.string.sleep_end_of_track)
                    info.sleep is SleepTimer.AtPosition && info.sleepLeftSeconds == null -> stringResource(R.string.sleep_end_of_chapter)
                    info.sleep != null && info.sleepLeftSeconds != null -> formatTime(info.sleepLeftSeconds * 1000)
                    else -> stringResource(R.string.sleep_chip_off)
                }
                PChip(sleepText, on = info.sleep != null, icon = R.drawable.ic_bedtime, enabled = enabled && loaded && row == OptionRow.MAIN,
                    description = stringResource(R.string.sleep_timer)) { onRow(OptionRow.SLEEP) }
                PChip(stringResource(R.string.chapters), on = false, icon = R.drawable.ic_toc, enabled = enabled && row == OptionRow.MAIN,
                    onClick = actions.onChapters)
                // At the end: an icon-only ribbon that bookmarks the sentence the narrator is reading
                actions.onBookmark?.let { bookmark ->
                    PChip("", on = false, icon = R.drawable.ic_bookmark, enabled = enabled && loaded && row == OptionRow.MAIN,
                        description = stringResource(R.string.bookmark), onClick = bookmark)
                }
            }
        }
        Layer(OptionRow.SPEED) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val current = Speed.nearestStep(info.speed)
                Speed.STEPS.forEach { speed ->
                    PChip(Speed.label(speed), on = speed == current, mono = true, small = true, enabled = row == OptionRow.SPEED) {
                        actions.onSpeed(speed)
                        onRow(OptionRow.MAIN)
                    }
                }
            }
        }
        Layer(OptionRow.SLEEP) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val active = row == OptionRow.SLEEP
                fun pick(action: () -> Unit) { action(); onRow(OptionRow.MAIN) }
                PChip(stringResource(R.string.sleep_chip_off), on = info.sleep == null, small = true, enabled = active) { pick(actions.onSleepOff) }
                listOf(15, 30, 60).forEach { minutes ->
                    PChip(stringResource(R.string.sleep_chip_minutes, minutes), on = false, small = true, enabled = active) {
                        pick { actions.onSleepFor(minutes * 60_000L) }
                    }
                }
                if (hasChapters) {
                    PChip(stringResource(R.string.sleep_end_of_chapter), on = info.sleep is SleepTimer.AtPosition, small = true, enabled = active) {
                        pick(actions.onSleepEndOfChapter)
                    }
                }
                PChip(stringResource(R.string.sleep_end_of_track), on = info.sleep is SleepTimer.EndOfTrack, small = true, enabled = active) {
                    pick(actions.onSleepEndOfTrack)
                }
            }
        }
    }
}

/** A pill-shaped chip on the dark sheet; [on] = cream filled. */
@Composable
private fun PChip(
    text: String,
    on: Boolean,
    mono: Boolean = false,
    small: Boolean = false,
    icon: Int? = null,
    enabled: Boolean = true,
    description: String? = null,
    onClick: () -> Unit,
) {
    val fg = if (on) OnCream else Cream
    Row(
        Modifier
            .height(38.dp)
            .background(if (on) Cream else Color.Transparent, CircleShape)
            .border(1.dp, if (on) Cream else Line, CircleShape)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .then(if (on) Modifier.semantics { stateDescription = "Selected" } else Modifier)
            .padding(horizontal = if (small) 11.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        icon?.let { Icon(painterResource(it), contentDescription = null, tint = fg, modifier = Modifier.size(16.dp)) }
        if (text.isNotEmpty()) Text(
            text,
            color = fg,
            style = if (mono || small) ReedText.mono.copy(fontSize = 12.sp, letterSpacing = 0.em, fontWeight = FontWeight.Medium)
            else androidx.compose.ui.text.TextStyle(fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
            maxLines = 1,
        )
    }
}

/** The pill's buttons wired to the app's [player]. [onPlay] and [onChapters] differ per screen. */
fun pillActions(
    player: com.trnzdeus.reed.audio.ReedAudioPlayer,
    onPlay: () -> Unit,
    onChapters: () -> Unit,
    onTapIdle: (() -> Unit)? = null,
    onDevLoudness: (() -> Unit)? = null,
    onBookmark: (() -> Unit)? = null,
) = PillActions(
    onPlay = onPlay,
    onSkip = player::skipBy,
    onSeek = player::seekToBookPosition,
    onSpeed = player::setSpeed,
    onSleepFor = player::setSleepTimerMs,
    onSleepEndOfChapter = player::setSleepAtEndOfChapter,
    onSleepEndOfTrack = player::setSleepAtEndOfTrack,
    onSleepOff = player::cancelSleepTimer,
    onChapters = onChapters,
    onTapIdle = onTapIdle,
    onDevLoudness = onDevLoudness,
    onBookmark = onBookmark,
)
