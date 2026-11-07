package com.trnzdeus.reed.ui.cover

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.withTimeoutOrNull
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.library.BookCover
import com.trnzdeus.reed.library.generatedCoverColors
import com.trnzdeus.reed.ui.cover.CoverMath.ArtTransform
import com.trnzdeus.reed.ui.cover.CoverMath.Window
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.Doto
import com.trnzdeus.reed.ui.theme.ReedText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.random.Random

/** The pill's mini cover (the transition's target when opening, its start when closing). */
const val PILL_SLOT = "pill"
fun deckSlot(bookId: String) = "deck:$bookId"
fun shelfSlot(bookId: String) = "shelf:$bookId"

/** What the labels say while the book opens (stage 2). */
data class HeroLabels(val line1: String, val line2: String, val line3: String, val percent: String, val footer: String)

/** Which part of the transition is running: the window's keyframes and the art's start and end differ per stage. */
enum class HeroStage { NONE, PREPARE, OPEN_GROW, OPEN_TUCK, CLOSE_GROW, CLOSE_SHRINK }

/**
 * The open/close transition (docs/design.md "Opening a book"): ONE cover, drawn full screen above the page and seen
 * through a rounded "window" that grows from the cover's slot to the whole screen, then shrinks into the player pill;
 * Back reverses it into the cover's exact place. Owned by MainActivity; screens read it through [LocalCoverTransition].
 *
 * Everything that moves is a Compose state read only while DRAWING (graphicsLayer / drawWithContent), so a frame of the
 * transition redraws, nothing is rebuilt.
 */
@Stable
class CoverTransition internal constructor(
    private val scope: CoroutineScope,
    val reduceMotion: Boolean,
    /** Loads a cover picture once (whichever screen draws the overlay uses this same bitmap). */
    private val loadPicture: suspend (path: String) -> ImageBitmap?,
) {
    /** Where each cover slot is on screen (px): deck:<id>, shelf:<id>, pill. A plain map: written while laying out. */
    internal val slots = HashMap<String, Rect>()
    internal var pillMeasuredAt = 0L
    /** The screen's size (px), set by MainActivity. */
    var screen = Size.Zero
    /** The pill's mini cover if it hasn't been measured (the pill's fixed place above the navigation bar). */
    var pillFallback = Rect.Zero

    /** The cover hidden in its slot while the transition shows it elsewhere. */
    var hiddenSlot by mutableStateOf<String?>(null)
        private set
    /** The book in the window (null: nothing running). */
    var book by mutableStateOf<Book?>(null)
        private set
    var labels by mutableStateOf<HeroLabels?>(null)
        private set
    var stage by mutableStateOf(HeroStage.NONE)
        private set
    /** True while a transition runs: taps and Back that would start another are ignored. */
    var running by mutableStateOf(false)
        private set
    /** Keep the Library drawn under the Book screen (opening: from stage 3; closing: the second half). */
    var keepLibrary by mutableStateOf(false)
        private set
    /** Keep this book's screen drawn over the Library while it fades out (closing: the first half). */
    var keepBook by mutableStateOf<String?>(null)
        private set

    /** The current stage's eased progress, 0…1. */
    internal val progress = Animatable(0f)
    internal var from = Rect.Zero
    internal var to = Rect.Zero
    val labelAlpha = Animatable(0f)
    var labelsStartedAt by mutableLongStateOf(0L)
        internal set
    val libraryAlpha = Animatable(1f)
    val libraryScale = Animatable(1f)
    val bookAlpha = Animatable(1f)
    val bookOffsetDp = Animatable(0f)
    /** The cover's own shape (px), known once its picture has loaded; 2:3 until then. */
    var imageSize by mutableStateOf(Size(2f, 3f))
    /** The cover's picture, loaded once per opening (null: a generated cover, or it couldn't be read). */
    var picture by mutableStateOf<ImageBitmap?>(null)
        private set
    private var picturePath: String? = null

    private var openedSlot: String? = null
    private var openedBefore = false
    private var job: Job? = null

    /** A cover reports where it is (called while laying out). */
    internal fun report(key: String, rect: Rect) {
        slots[key] = rect
        if (key == PILL_SLOT) pillMeasuredAt = System.nanoTime()
    }

    /**
     * Opens [book] from the cover in [slotKey]: the window opens, labels decode in, the cover tucks into the pill.
     * [showBook] adds the Book screen (at stage 3); [done] is called at the end.
     */
    fun open(book: Book, slotKey: String?, labels: HeroLabels, showBook: () -> Unit) {
        if (running) return
        val start = slotKey?.let { slots[it] }
        running = true
        job = scope.launch {
            this@CoverTransition.book = book
            if (reduceMotion || start == null) {
                crossfadeOpen(showBook)
            } else {
                openedSlot = slotKey
                this@CoverTransition.labels = labels.takeIf { !openedBefore }
                // First load the cover's picture, once (the cover stays in its slot meanwhile), so the window never shows
                // a half-loaded picture and every screen that draws the overlay uses the very same bitmap. At most 0.4 s.
                stage = HeroStage.PREPARE
                preparePicture(book)
                hiddenSlot = slotKey
                from = start
                val quick = openedBefore
                // Later opens skip the label hold: 450 + 450 ms, about 0.9 s
                val grow = if (quick) 450 else 650
                // The Library fades and steps back behind the window (alongside; the stages don't wait for it)
                val fade = if (quick) 350 else 500
                val move = if (quick) 400 else 600
                launch { libraryAlpha.animateTo(0f, tween(fade, easing = CoverMath.Ease)) }
                launch { libraryScale.animateTo(0.97f, tween(move, easing = CoverMath.Ease)) }
                coroutineScope {
                    // Stage 2: the labels decode in over the cover (first open of the session only)
                    if (!quick) launch {
                        delay(330)
                        labelsStartedAt = System.currentTimeMillis()
                        labelAlpha.animateTo(1f, tween(250))
                    }
                    // Stage 1: the window opens onto the cover
                    stage = HeroStage.OPEN_GROW
                    runStage(grow)
                }
                // The window now fills the screen: build the Book screen underneath, invisible, while nothing moves (laying
                // out the book's text takes a moment; done here, it can't be seen as a hitch in the motion)
                bookAlpha.snapTo(0f)
                bookOffsetDp.snapTo(22f)
                keepLibrary = true
                val asked = System.nanoTime()
                showBook()
                // The Book screen's pill reports its place within a frame or two
                repeat(10) { if (pillMeasuredAt < asked) withFrameMillis { } }
                if (!quick) delay((1000L - grow - 32).coerceAtLeast(0)) // the label hold until 1 s
                // Stage 3: the cover tucks into the pill while the page rises underneath
                launch { labelAlpha.animateTo(0f, tween(250)) }
                to = slots[PILL_SLOT] ?: pillFallback
                stage = HeroStage.OPEN_TUCK
                coroutineScope {
                    launch { bookAlpha.animateTo(1f, tween(fade, easing = CoverMath.Ease)) }
                    launch { bookOffsetDp.animateTo(0f, tween(move, easing = CoverMath.Ease)) }
                    runStage(if (quick) 450 else 620)
                }
                openedBefore = true
            }
            finish()
        }
    }

    /**
     * Closes the book: the cover grows out of the pill over the page, then shrinks back into its place in the Library.
     * [showLibrary] makes the Library the screen on top (the Book screen stays drawn over it, fading, until halfway).
     */
    fun close(bookId: String, showLibrary: () -> Unit) {
        if (running) return
        val slot = openedSlot
        val pill = slots[PILL_SLOT]
        running = true
        job = scope.launch {
            keepBook = bookId
            if (reduceMotion || slot == null || pill == null || book?.id != bookId) {
                crossfadeClose(showLibrary)
            } else {
                hiddenSlot = slot
                from = pill
                stage = HeroStage.CLOSE_GROW
                showLibrary()
                coroutineScope {
                    launch { bookAlpha.animateTo(0f, tween(500, easing = CoverMath.Ease)) }
                    launch { bookOffsetDp.animateTo(22f, tween(600, easing = CoverMath.Ease)) }
                    launch { libraryAlpha.animateTo(1f, tween(500, easing = CoverMath.Ease)) }
                    launch { libraryScale.animateTo(1f, tween(600, easing = CoverMath.Ease)) }
                    runStage(520)
                    delay(20)
                }
                keepBook = null
                // Back into its cover, which the Library (restored at the same scroll position) has reported again
                to = slots[slot] ?: from
                stage = HeroStage.CLOSE_SHRINK
                runStage(600)
            }
            openedSlot = null
            finish()
        }
    }

    private suspend fun preparePicture(book: Book) {
        val path = book.coverImagePath
        if (path == null) {
            picture = null
            picturePath = null
            imageSize = Size(2f, 3f)
            return
        }
        if (path == picturePath && picture != null) return // the same book as last time: already loaded
        val bitmap = withTimeoutOrNull(400) { loadPicture(path) }
        picture = bitmap
        picturePath = path.takeIf { bitmap != null }
        imageSize = bitmap?.let { Size(it.width.toFloat(), it.height.toFloat()) } ?: Size(2f, 3f)
    }

    private suspend fun runStage(durationMs: Int) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMs, easing = LinearEasing)) // eased while drawing (keyframes in between)
    }

    private suspend fun crossfadeOpen(showBook: () -> Unit) {
        keepLibrary = true
        bookAlpha.snapTo(0f)
        bookOffsetDp.snapTo(0f)
        showBook()
        coroutineScope {
            launch { libraryAlpha.animateTo(0f, tween(200)) }
            bookAlpha.animateTo(1f, tween(200))
        }
    }

    private suspend fun crossfadeClose(showLibrary: () -> Unit) {
        libraryAlpha.snapTo(0f)
        libraryScale.snapTo(1f)
        showLibrary()
        coroutineScope {
            launch { libraryAlpha.animateTo(1f, tween(200)) }
            bookAlpha.animateTo(0f, tween(200))
        }
        keepBook = null
    }

    private suspend fun finish() {
        stage = HeroStage.NONE
        hiddenSlot = null
        labels = null
        keepLibrary = false
        keepBook = null
        labelAlpha.snapTo(0f)
        bookAlpha.snapTo(1f)
        bookOffsetDp.snapTo(0f)
        libraryAlpha.snapTo(1f)
        libraryScale.snapTo(1f)
        running = false
    }

    /** The window right now (px), from the stage's keyframes and the eased progress. */
    internal fun windowNow(d: Float): Window {
        val e = CoverMath.Ease.transform(progress.value)
        val full = Window(Rect(Offset.Zero, screen), 0f)
        val keys = when (stage) {
            HeroStage.OPEN_GROW -> listOf(0f to Window(from, 6 * d), 0.3f to Window(CoverMath.grow(from, 24 * d), 34 * d), 1f to full)
            HeroStage.OPEN_TUCK -> listOf(0f to full, 1f to Window(to, 5 * d))
            HeroStage.CLOSE_GROW -> listOf(0f to Window(from, 5 * d), 1f to full)
            HeroStage.CLOSE_SHRINK -> listOf(0f to full, 0.65f to Window(CoverMath.grow(to, 24 * d), 34 * d), 1f to Window(to, 6 * d))
            HeroStage.NONE, HeroStage.PREPARE -> return full
        }
        return CoverMath.window(keys, e)
    }

    /** The art's transform right now: from "the cover in its slot" to full screen, or back. */
    internal fun artNow(): ArtTransform {
        val e = CoverMath.Ease.transform(progress.value)
        val image = imageSize
        fun at(r: Rect) = CoverMath.artTransform(r, screen, image)
        return when (stage) {
            HeroStage.OPEN_GROW -> CoverMath.lerpArt(at(from), ArtTransform.Identity, e)
            HeroStage.OPEN_TUCK -> CoverMath.lerpArt(ArtTransform.Identity, at(to), e)
            HeroStage.CLOSE_GROW -> CoverMath.lerpArt(at(from), ArtTransform.Identity, e)
            HeroStage.CLOSE_SHRINK -> CoverMath.lerpArt(ArtTransform.Identity, at(to), e)
            HeroStage.NONE, HeroStage.PREPARE -> ArtTransform.Identity
        }
    }
}

/** The app's one transition, for the screens. */
val LocalCoverTransition = staticCompositionLocalOf<CoverTransition?> { null }

/** Whether this screen is the one on top (only that one draws the overlay). */
val LocalHeroHost = staticCompositionLocalOf { true }

@Composable
fun rememberCoverTransition(): CoverTransition {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember {
        val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val loader = context.applicationContext.imageLoader
        CoverTransition(scope, reduceMotion = scale == 0f) { path ->
            // Decoded at the screen's size at most (enough for full screen), off the main thread
            val metrics = context.resources.displayMetrics
            val request = ImageRequest.Builder(context).data(File(path))
                .size(metrics.widthPixels * 3 / 2, metrics.heightPixels).build()
            (loader.execute(request) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
        }
    }
}

/**
 * A cover's slot: reports where the cover is (so the transition can start or end exactly there), and hides the cover
 * while the transition is showing it in the window instead.
 */
@Composable
fun Modifier.coverSlot(key: String): Modifier {
    val t = LocalCoverTransition.current ?: return this
    return this
        .onGloballyPositioned { t.report(key, it.boundsInRoot()) }
        .graphicsLayer { alpha = if (t.hiddenSlot == key) 0f else 1f }
}

private val GlyphRandom = Random(7)

/**
 * The overlay: the cover, full screen, moved and scaled to look like the cover in its slot (or anywhere between), seen
 * through the rounded window; the labels on top. Put it in a full-screen Box, below the player pill.
 */
@Composable
fun HeroLayer() {
    val t = LocalCoverTransition.current ?: return
    if (!LocalHeroHost.current) return
    val book = t.book ?: return
    if (t.stage == HeroStage.NONE) return
    val density = LocalDensity.current
    val colors = generatedCoverColors(book)
    // The cover's picture, loaded once by the transition (the same bitmap whichever screen draws this)
    val picture = t.picture
    val image = t.imageSize
    // The art at its full-screen crop size: may be larger than the screen (only the window clips it)
    val fullScale = CoverMath.cropScale(t.screen, image)
    val windowBackground = colors?.first ?: DarkSurface
    val artWpx = image.width * fullScale
    val artHpx = image.height * fullScale

    Box(Modifier.fillMaxSize()) {
        // The window: a layer placed and sized at the window's rectangle, clipped to its rounded outline. A rounded
        // layer outline is clipped by the graphics hardware (much cheaper than clipping to a drawn path every frame).
        // Position and size are read while laying out and the radius while drawing: no rebuilding, frame after frame.
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val w = t.windowNow(density.density)
                    val width = w.rect.width.roundToInt().coerceAtLeast(0)
                    val height = w.rect.height.roundToInt().coerceAtLeast(0)
                    val placeable = measurable.measure(Constraints.fixed(width, height))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.placeWithLayer(w.rect.left.roundToInt(), w.rect.top.roundToInt()) {
                            if (t.stage == HeroStage.PREPARE) alpha = 0f // loading the picture: nothing to show yet
                            clip = true
                            shape = RoundedCornerShape(t.windowNow(density.density).radius)
                        }
                    }
                }
                .background(windowBackground),
        ) {
            // The art: the cover at its full-screen crop size (it may be larger than the screen), centred on the screen
            // plus the art's move, scaled by the art transform. Placed relative to the window, which clips it.
            Box(
                Modifier
                    .layout { measurable, _ ->
                        val placeable = measurable.measure(Constraints.fixed(artWpx.roundToInt(), artHpx.roundToInt()))
                        val w = t.windowNow(density.density)
                        layout(0, 0) {
                            val x = (t.screen.width - artWpx) / 2 - w.rect.left
                            val y = (t.screen.height - artHpx) / 2 - w.rect.top
                            placeable.placeWithLayer(x.roundToInt(), y.roundToInt()) {
                                val a = t.artNow()
                                scaleX = a.scale
                                scaleY = a.scale
                                translationX = a.dx
                                translationY = a.dy
                            }
                        }
                    },
            ) {
                if (picture != null) {
                    Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    BookCover(book, Modifier.fillMaxSize(), keepShape = false, corner = 0.dp, withShadow = false)
                }
            }
        }
        t.labels?.let { labels -> HeroLabelsLayer(t, labels, colors?.second) }
    }
}

/** The labels, typing in with scrambling glyphs at the front (design: "Labels decode in"). */
@Composable
private fun HeroLabelsLayer(t: CoverTransition, labels: HeroLabels, coverText: Color?) {
    var now by remember { mutableLongStateOf(0L) }
    val started = t.labelsStartedAt
    LaunchedEffect(started) {
        if (started == 0L) return@LaunchedEffect
        // Redraw every frame until the longest label (700 ms) has typed in
        while (System.currentTimeMillis() - started < 800) withFrameMillis { now = System.currentTimeMillis() }
        now = System.currentTimeMillis()
    }
    fun decoded(text: String, durationMs: Int): String {
        if (started == 0L) return ""
        val p = ((now - started).toFloat() / durationMs).coerceIn(0f, 1f)
        return CoverMath.decodeText(text, p) { CoverMath.GLYPHS[GlyphRandom.nextInt(CoverMath.GLYPHS.length)] }
    }
    // Photos: cream on a soft dark gradient (readable on any picture); generated covers: their own text colour
    val color = coverText ?: Cream
    val style = ReedText.mono.copy(fontSize = 12.sp, lineHeight = (12 * 1.7).sp, letterSpacing = 0.14.em, fontWeight = FontWeight.Normal)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = t.labelAlpha.value }
            .then(
                if (coverText == null) Modifier.background(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.35f to Color.Transparent, 0.65f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.5f)),
                ) else Modifier,
            ),
    ) {
        Column(Modifier.padding(start = 26.dp, top = 118.dp)) {
            Text(decoded(labels.line1, 420), color = color, style = style)
            Text(decoded(labels.line2, 560), color = color, style = style)
            Text(decoded(labels.line3, 520), color = color, style = style)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 26.dp, bottom = 124.dp)) {
            Text(decoded(labels.percent, 380), color = color, fontFamily = Doto, fontWeight = FontWeight.Bold, fontSize = 64.sp, lineHeight = 64.sp)
            Text(decoded(labels.footer, 700), color = color, style = style, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

