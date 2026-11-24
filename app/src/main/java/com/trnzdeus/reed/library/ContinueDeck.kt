package com.trnzdeus.reed.library

import com.trnzdeus.reed.ui.cover.deckSlot
import com.trnzdeus.reed.ui.cover.coverSlot
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.trnzdeus.reed.R
import com.trnzdeus.reed.ui.theme.DeckCardColors
import com.trnzdeus.reed.ui.BookTitles
import com.trnzdeus.reed.ui.theme.FrauncesDisplay
import com.trnzdeus.reed.ui.theme.FrauncesTitle
import com.trnzdeus.reed.ui.theme.ReedText
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

// The deck's numbers, from the design prototype (reed-prototype.html: .deck, .card, renderDeck, the swipe handlers)
/** Room above the top card for the dots: with 3 cards, 206 + 110 + 10 = the prototype's 326 dp. */
private val DotsRoom = 10.dp
private val CardHeight = 206.dp
private val CardShape = RoundedCornerShape(30.dp)
private val PEEK_DP = floatArrayOf(0f, -56f, -110f)
private val SCALE = floatArrayOf(1f, 0.95f, 0.9f)
private val DIM = floatArrayOf(0f, 0.12f, 0.24f) // brightness 100% / 88% / 76%, drawn as a black layer
private val DeckEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f) // the prototype's --ease
private const val MOVE_MS = 600
private const val FLY_MS = 260
private const val SWIPE_AWAY_DP = 70f
private const val FLY_TO_DP = 420f
private val ShadowColor = Color(0xFF2B1A17).copy(alpha = 0.55f)

/**
 * The "Continue" deck: up to three books in progress as stacked cards, the front one full size and the others peeking
 * above it. Tap a peeking card to bring it forward; swipe the front card sideways to send it to the back; tap the front
 * card to open the book. The page still scrolls up and down over the deck (see [swipeSideways]).
 */
@Composable
fun ContinueDeck(
    deck: List<LibraryBook>,
    colors: Map<String, Int>,
    onOpen: (book: LibraryBook, slot: String) -> Unit,
    onBringForward: (bookId: String) -> Unit,
    onSwiped: () -> Unit,
    modifier: Modifier = Modifier,
    /** A long-press on a card: the book's menu, at this point in the window (the card's centre). */
    onLongPress: (book: LibraryBook, at: Offset) -> Unit = { _, _ -> },
) {
    // As tall as the cards need: the front card, plus the peek of the cards behind (none when there's only one book)
    val height = CardHeight + abs(PEEK_DP[(deck.size - 1).coerceIn(0, 2)]).dp + (if (deck.size > 1) DotsRoom else 0.dp)
    Box(modifier.fillMaxWidth().height(height)) {
        deck.forEachIndexed { position, book ->
            // key: each card keeps its own animation state while the order changes, so it glides to its new place
            key(book.id) {
                DeckCard(
                    book = book,
                    position = position,
                    count = deck.size,
                    colors = DeckCardColors[(colors[book.id] ?: 0).coerceIn(0, DeckCardColors.lastIndex)],
                    onTap = { if (position == 0) onOpen(book, deckSlot(book.id)) else onBringForward(book.id) },
                    onSwiped = onSwiped,
                    onLongPress = { at -> onLongPress(book, at) },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        if (deck.size > 1) DeckDots(deck.size, Modifier.align(Alignment.TopEnd))
    }
}

/** Small dots, one per card; the first is the front card (the deck's order is the dots' order). */
@Composable
private fun DeckDots(count: Int, modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onBackground
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            Box(
                Modifier
                    .size(5.dp)
                    .graphicsLayer { if (i == 0) { scaleX = 1.25f; scaleY = 1.25f } }
                    .background(if (i == 0) ink else ink.copy(alpha = 0.22f), CircleShape),
            )
        }
    }
}

@Composable
private fun DeckCard(
    book: LibraryBook,
    position: Int,
    count: Int,
    colors: Pair<Color, Color>,
    onTap: () -> Unit,
    onSwiped: () -> Unit,
    onLongPress: (at: Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val placed = remember { object { var centre = Offset.Zero } } // read on long-press only, so not state
    val optionsLabel = stringResource(R.string.library_book_options)
    val scope = rememberCoroutineScope()
    val move = tween<Float>(MOVE_MS, easing = DeckEasing)
    // Where the card sits in the stack: animated, and only READ in the draw phase (graphicsLayer), so moving cards
    // redraw without rebuilding the screen
    val lift by animateFloatAsState(PEEK_DP[position.coerceIn(0, 2)], move, label = "lift")
    val scale by animateFloatAsState(SCALE[position.coerceIn(0, 2)], move, label = "scale")
    val dim by animateFloatAsState(DIM[position.coerceIn(0, 2)], move, label = "dim")
    /** The front card's sideways drag, in px. */
    val dragX = remember { Animatable(0f) }
    val isFront = position == 0
    val (background, text) = colors

    val nextLabel = stringResource(R.string.library_deck_next)
    val forwardLabel = stringResource(R.string.library_deck_bring_forward)
    val description = stringResource(R.string.library_deck_position, book.book.title, position + 1, count)

    Box(
        modifier
            .zIndex((3 - position).toFloat())
            .fillMaxWidth()
            .height(CardHeight)
            .graphicsLayer {
                translationY = lift * density.density
                translationX = dragX.value
                scaleX = scale
                scaleY = scale
                // A slight turn while it's dragged: dx/40 degrees (at most 8°, as when it flies out)
                rotationZ = (dragX.value / density.density / 40f).coerceIn(-8f, 8f)
            }
            .shadow(16.dp, CardShape, ambientColor = ShadowColor, spotColor = ShadowColor)
            .clip(CardShape)
            .background(background)
            .drawWithContent {
                drawContent()
                if (dim > 0f) drawRect(Color.Black, alpha = dim) // cards behind are a little darker
            }
            .then(
                if (isFront) Modifier.swipeSideways(
                    onDrag = { dx -> scope.launch { dragX.snapTo(dragX.value + dx) } },
                    onRelease = {
                        scope.launch {
                            val dxDp = dragX.value / density.density
                            if (abs(dxDp) > SWIPE_AWAY_DP && count > 1) {
                                // Far enough: fly out, then go to the back of the deck
                                dragX.animateTo(sign(dxDp) * FLY_TO_DP * density.density, tween(FLY_MS, easing = EaseIn))
                                onSwiped()
                                dragX.snapTo(0f)
                            } else {
                                dragX.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 500f))
                            }
                        }
                    },
                ) else Modifier,
            )
            .semantics {
                customActions = listOf(
                    if (isFront) CustomAccessibilityAction(nextLabel) { onSwiped(); true }
                    else CustomAccessibilityAction(forwardLabel) { onTap(); true },
                )
            }
            .onGloballyPositioned { placed.centre = it.boundsInWindow().center }
            .combinedClickable(
                onClickLabel = if (isFront) null else forwardLabel,
                onLongClickLabel = optionsLabel,
                onLongClick = { onLongPress(placed.centre) },
                onClick = onTap,
            ),
    ) {
        CardContent(book, text, description)
    }
}

/**
 * Tells a sideways swipe apart from scrolling the page. Compose shows every finger movement to the card first, then to
 * the scrolling page behind it. The card only watches until the finger has moved past the "touch slop" (~8 px):
 * - mostly sideways → it's the card's: from then on the card CONSUMES every movement, so the page never sees them;
 * - mostly up/down → the card lets go at once and the page scrolls as usual.
 * A tap never passes the slop, so tapping still works.
 */
private fun Modifier.swipeSideways(onDrag: (dx: Float) -> Unit, onRelease: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var total = Offset.Zero
        var dragging = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) { // finger lifted (or the gesture was cancelled)
                if (dragging) {
                    change.consume()
                    onRelease()
                }
                break
            }
            val delta = change.positionChange()
            if (!dragging) {
                if (change.isConsumed) break // something else (the page) already took it
                total += delta
                if (total.getDistance() > viewConfiguration.touchSlop) {
                    if (abs(total.x) > abs(total.y)) {
                        dragging = true
                        change.consume()
                        onDrag(total.x)
                    } else {
                        break // up/down: leave it to the page
                    }
                }
            } else {
                change.consume()
                onDrag(delta.x)
            }
        }
    }
}

@Composable
private fun CardContent(book: LibraryBook, text: Color, description: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(18.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.width(104.dp).fillMaxHeight().coverSlot(deckSlot(book.id))) {
            BookCover(book.book, Modifier.fillMaxSize(), keepShape = false)
            KindBadge(book.book.kind, Modifier.align(Alignment.TopEnd).padding(1.dp))
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp)) {
            // A long title ("Dawnshard: From the Stormlight Archive") shows as the title plus a smaller subtitle
            val split = remember(book.book.title) { BookTitles.split(book.book.title) }
            Text(
                text = split.title,
                color = text,
                fontFamily = FrauncesDisplay,
                fontWeight = FontWeight.Medium,
                fontSize = 23.sp,
                lineHeight = (23 * 1.08).sp,
                letterSpacing = (-0.01).em,
                maxLines = if (split.subtitle != null) 2 else 3,
                overflow = TextOverflow.Ellipsis,
            )
            split.subtitle?.let {
                Text(it, color = text.copy(alpha = 0.8f), fontFamily = FrauncesTitle, fontSize = 14.sp, lineHeight = 17.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            Text(
                text = book.book.author,
                color = text.copy(alpha = 0.72f),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.weight(1f))
            // An ebook alone has no audio to show as a waveform: a thin progress bar (Step 42)
            if (book.toRead || book.pagesLeft) ProgressBar(book.progress, text) else MiniWave(book.progress, text)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    text = book.chapterLine.orEmpty(),
                    color = text,
                    style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.1.em),
                    modifier = Modifier.weight(1f),
                )
                book.timeLeft?.let { left ->
                    Text(left, color = text, style = ReedText.numerals.copy(letterSpacing = 0.02.em))
                    Text(
                        text = stringResource(
                            when {
                                book.pagesLeft -> R.string.library_pages_left
                                book.toRead -> R.string.library_time_to_read
                                else -> R.string.library_time_left
                            },
                        ).uppercase(),
                        color = text.copy(alpha = 0.75f),
                        style = ReedText.mono.copy(fontSize = 10.sp, letterSpacing = 0.12.em),
                        modifier = Modifier.padding(start = 4.dp, bottom = 3.dp),
                    )
                }
            }
        }
    }
}

/** A thin progress bar (3 dp, rounded) for an ebook-only book's card, in the card's text colour. */
@Composable
private fun ProgressBar(progress: Float, color: Color) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 11.5.dp).height(3.dp).clip(RoundedCornerShape(3.dp))
            .background(color.copy(alpha = 0.22f)),
    ) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(color))
    }
}

private const val WAVE_BARS = 26
/** The waveform's bar heights (dp), worked out once: 6 + |sin(1.7 i) · cos(0.6 i)| · 20 (the prototype's). */
private val WAVE_HEIGHTS = FloatArray(WAVE_BARS) { i -> 6f + (sin(i * 1.7) * cos(i * 0.6)).absoluteValue.toFloat() * 20f }

/** A small waveform as a progress strip: bars up to [progress] at 90%, the rest at 28%. One draw pass, no objects made. */
@Composable
private fun MiniWave(progress: Float, color: Color) {
    Canvas(Modifier.width((WAVE_BARS * 6 - 3).dp).height(26.dp)) {
        val bar = 3.dp.toPx()
        val step = 6.dp.toPx()
        val radius = CornerRadius(2.dp.toPx())
        for (i in 0 until WAVE_BARS) {
            val h = WAVE_HEIGHTS[i].dp.toPx()
            val done = i.toFloat() / WAVE_BARS * 100 <= progress * 100
            drawRoundRect(
                color = color,
                topLeft = Offset(i * step, (size.height - h) / 2),
                size = Size(bar, h),
                cornerRadius = radius,
                alpha = if (done) 0.9f else 0.28f,
            )
        }
    }
}
