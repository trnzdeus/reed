package com.trnzdeus.reed.ui.cover

import com.trnzdeus.reed.ui.reduceMotion
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.data.BookKind
import com.trnzdeus.reed.library.BookCover
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.roundToInt

/** The pill's mini cover (where the cover flies when opening, and from when closing). */
const val PILL_SLOT = "pill"
/** Step 42b: the listening view's big cover (an audiobook alone): where it is now, and where it will be with the sheet open. */
const val LISTEN_SLOT = "listen"
const val LISTEN_OPEN_SLOT = "listen-open"
/** Step 48: a comic's page 1 in the page reader (only there while page 1 is the page shown). */
const val COMIC_SLOT = "comic-page"
fun deckSlot(bookId: String) = "deck:$bookId"
fun shelfSlot(bookId: String) = "shelf:$bookId"

/** Which way the cover is flying. */
enum class Flight { NONE, IN, OUT }

/**
 * Opening and closing a book (docs/design.md v4, "Opening a book: into the pill"): the tapped cover flies straight from
 * its place in the Library into the player pill's mini cover (460 ms), while the Library fades back and the Book page
 * rises; Back flies it out of the pill to its exact place again (420 ms). Owned by MainActivity; screens read it through
 * [LocalCoverTransition].
 *
 * There is only ever ONE cover on screen: the flying one. The cover in its Library slot and the pill's mini cover are
 * hidden until it lands. Everything that moves is a Compose state read only while laying out or drawing, so a frame of
 * the flight never rebuilds anything.
 */
@Stable
class CoverTransition internal constructor(
    private val scope: CoroutineScope,
    val reduceMotion: Boolean,
    /** Loads a cover picture once (whichever screen draws the flying cover uses this same bitmap). */
    private val loadPicture: suspend (path: String) -> ImageBitmap?,
) {
    /** Where each cover slot is on screen (px): deck:<id>, shelf:<id>, pill. A plain map: written while laying out. */
    internal val slots = HashMap<String, Rect>()
    private val measuredAt = HashMap<String, Long>()
    /** The pill's mini cover if it hasn't been measured (its fixed place above the navigation bar), set by MainActivity. */
    var pillFallback = Rect.Zero

    /** The covers hidden in their slots while the flying cover stands in for them. */
    var hidden by mutableStateOf<Set<String>>(emptySet())
        private set
    /** The book whose cover is flying (null: nothing running). */
    var book by mutableStateOf<Book?>(null)
        private set
    var flight by mutableStateOf(Flight.NONE)
        private set
    /** True while a transition runs: taps that would start another are ignored (a Back while opening waits, see [close]). */
    var running by mutableStateOf(false)
        private set
    /** Keep the Library drawn under the Book screen while it fades out (opening). */
    var keepLibrary by mutableStateOf(false)
        private set
    /** Keep this book's screen drawn over the Library while it fades out (closing). */
    var keepBook by mutableStateOf<String?>(null)
        private set

    /** The flight's progress, 0…1 (eased while drawing). */
    internal val progress = Animatable(0f)
    internal var from = Rect.Zero
    internal var to = Rect.Zero
    val libraryAlpha = Animatable(1f)
    val libraryScale = Animatable(1f)
    val bookAlpha = Animatable(1f)
    val bookOffsetDp = Animatable(0f)
    /** The cover's picture, loaded once (null: a generated cover, or it couldn't be read). */
    var picture by mutableStateOf<ImageBitmap?>(null)
        private set
    private var picturePath: String? = null
    /** Where the open book's cover came from (its slot in the Library), to fly back to. */
    private var openedSlot: String? = null
    /** True while an OPEN runs. */
    private var opening = false
    /** A close asked for while the book was still opening: done as soon as the open lands (so Back is never lost). */
    private var pendingClose: Pair<String, () -> Unit>? = null

    /** A cover reports where it is (called while laying out). */
    internal fun report(key: String, rect: Rect) {
        slots[key] = rect
        measuredAt[key] = System.nanoTime()
    }

    /** Waits (a frame at a time, at most [frames]) until [key] has reported its place since [since]. */
    private suspend fun awaitSlot(key: String, since: Long, frames: Int = 6) {
        repeat(frames) { if ((measuredAt[key] ?: 0L) < since) withFrameMillis { } }
    }

    /**
     * Opens [book] from its cover in [slotKey]: the cover flies into the pill. [showBook] adds the Book screen (built
     * first, invisibly, so laying out its text happens before anything moves).
     */
    fun open(book: Book, slotKey: String?, showBook: () -> Unit) {
        if (running) return
        val start = slotKey?.let { slots[it] }
        running = true
        opening = true
        scope.launch {
            this@CoverTransition.book = book
            if (reduceMotion || start == null) {
                crossfadeOpen(showBook)
            } else if (book.kind == BookKind.COMIC && (book.comicPage ?: 0) == 0 && book.comicCoverPage == 0) {
                // Step 48: a comic opening at page 1: the cover flies straight into the page (it is the same picture; Step 48b:
                // only when its cover is page 1 — a ComicInfo FrontCover elsewhere fades like a comic opened further on)
                openedSlot = slotKey
                preparePicture(book)
                bookAlpha.snapTo(0f)
                bookOffsetDp.snapTo(22f)
                keepLibrary = true
                hidden = setOf(slotKey!!, COMIC_SLOT)
                slots.remove(COMIC_SLOT)
                val asked = System.nanoTime()
                showBook()
                awaitSlot(COMIC_SLOT, asked, frames = 12)
                val target = slots[COMIC_SLOT]
                if (target == null) {
                    hidden = emptySet()
                    fadeOpen {}
                } else {
                    from = start
                    to = target
                    flight = Flight.IN
                    fly(COMIC_OPEN_MS, libraryTo = 0f, libraryScaleTo = 0.97f, bookTo = 1f, bookOffsetTo = 0f)
                }
            } else if (!book.kind.hasAudio) {
                // Step 42: an ebook alone has no pill to fly into: the cover stays in its spot, the page fades up
                openedSlot = slotKey
                fadeOpen(showBook)
            } else if (!book.kind.hasEbook) {
                // Step 42b: an audiobook alone: the cover flies into the big listening cover while the sheet springs open.
                // It lands where that cover will be once the sheet is open (the listening view works that place out).
                openedSlot = slotKey
                preparePicture(book)
                bookAlpha.snapTo(0f)
                bookOffsetDp.snapTo(22f)
                keepLibrary = true
                hidden = setOf(slotKey!!, LISTEN_SLOT)
                val asked = System.nanoTime()
                showBook()
                awaitSlot(LISTEN_OPEN_SLOT, asked)
                val target = slots[LISTEN_OPEN_SLOT]
                if (target == null) {
                    hidden = emptySet()
                    crossfadeOpen {}
                } else {
                    from = start
                    to = target
                    flight = Flight.IN
                    fly(LISTEN_OPEN_MS, libraryTo = 0f, libraryScaleTo = 0.97f, bookTo = 1f, bookOffsetTo = 0f)
                }
            } else {
                openedSlot = slotKey
                preparePicture(book)
                // Build the Book screen underneath, invisible; its pill reports where the mini cover is
                bookAlpha.snapTo(0f)
                bookOffsetDp.snapTo(22f)
                keepLibrary = true
                hidden = setOf(slotKey!!, PILL_SLOT)
                val asked = System.nanoTime()
                showBook()
                awaitSlot(PILL_SLOT, asked)
                from = start
                to = slots[PILL_SLOT] ?: pillFallback
                flight = Flight.IN
                fly(OPEN_MS, libraryTo = 0f, libraryScaleTo = 0.97f, bookTo = 1f, bookOffsetTo = 0f)
            }
            opening = false
            finish()
            pendingClose?.let { (bookId, showLibrary) ->
                pendingClose = null
                close(bookId, showLibrary)
            }
        }
    }

    /**
     * Closes the book: the cover flies out of the pill back to its place in the Library. Asked while the book is still
     * opening, it waits for the open to land and then closes (a Back straight after a tap is never lost).
     */
    fun close(bookId: String, showLibrary: () -> Unit) {
        if (running) {
            if (opening) pendingClose = bookId to showLibrary
            return
        }
        val slot = openedSlot
        // Step 42b: an audiobook alone flies back from its big listening cover, not from the pill
        val listening = book?.kind?.let { it.hasAudio && !it.hasEbook } == true
        val pill = if (listening) slots[LISTEN_SLOT] else slots[PILL_SLOT]
        running = true
        scope.launch {
            keepBook = bookId
            val comicPage = slots[COMIC_SLOT].takeIf { book?.kind == BookKind.COMIC }
            if (reduceMotion || slot == null || book?.id != bookId) {
                crossfadeClose(showLibrary)
            } else if (comicPage != null) {
                // Step 48: closing a comic on page 1: the page flies back into its cover
                hidden = setOf(slot, COMIC_SLOT)
                libraryAlpha.snapTo(0f)
                libraryScale.snapTo(0.97f)
                val asked = System.nanoTime()
                showLibrary()
                awaitSlot(slot, asked)
                from = comicPage
                to = slots[slot] ?: comicPage
                flight = Flight.OUT
                fly(CLOSE_MS, libraryTo = 1f, libraryScaleTo = 1f, bookTo = 0f, bookOffsetTo = 22f)
            } else if (book?.kind?.hasAudio == false) {
                fadeClose(showLibrary) // Step 42: the reverse of [fadeOpen]
            } else if (pill == null) {
                crossfadeClose(showLibrary)
            } else {
                hidden = setOf(slot, if (listening) LISTEN_SLOT else PILL_SLOT)
                libraryAlpha.snapTo(0f)
                libraryScale.snapTo(0.97f)
                // The Library comes back under the page (at its saved scroll position) and reports the cover's place
                val asked = System.nanoTime()
                showLibrary()
                awaitSlot(slot, asked)
                from = pill
                to = slots[slot] ?: pill
                flight = Flight.OUT
                fly(CLOSE_MS, libraryTo = 1f, libraryScaleTo = 1f, bookTo = 0f, bookOffsetTo = 22f)
            }
            openedSlot = null
            finish()
        }
    }

    /**
     * Step 43: the open book gained its other half while it was open (the Book screen changed in place): from now on the
     * transition treats it as [book] (closing flies out of the pill, not the listening cover).
     */
    fun joined(book: Book) {
        if (this.book?.id == book.id) this.book = book
    }

    /**
     * Step 43, an audiobook gaining its text (design.md "Pair later"): the big listening cover shrinks into the pill's
     * cover slot ([JOIN_MS]) while the caller fades the listening view out over the page. Returns false (nothing flew)
     * when animations are off or the covers aren't on screen: the caller just crossfades.
     */
    suspend fun shrinkIntoPill(book: Book): Boolean {
        joined(book)
        val start = slots[LISTEN_SLOT]
        if (running || reduceMotion || start == null) return false
        running = true
        try {
            this.book = book
            preparePicture(book)
            hidden = setOf(LISTEN_SLOT, PILL_SLOT)
            val asked = System.nanoTime()
            awaitSlot(PILL_SLOT, asked)
            from = start
            to = slots[PILL_SLOT] ?: pillFallback
            flight = Flight.IN
            progress.snapTo(0f)
            progress.animateTo(1f, tween(JOIN_MS, easing = LinearEasing)) // eased while drawing
        } finally {
            flight = Flight.NONE
            hidden = emptySet()
            running = false
        }
        return true
    }

    /** One flight: the cover moves while the Library and the page fade, all with the same easing and length. */
    private suspend fun fly(ms: Int, libraryTo: Float, libraryScaleTo: Float, bookTo: Float, bookOffsetTo: Float) = coroutineScope {
        val spec = tween<Float>(ms, easing = CoverMath.Ease)
        launch { libraryAlpha.animateTo(libraryTo, spec) }
        launch { libraryScale.animateTo(libraryScaleTo, spec) }
        launch { bookAlpha.animateTo(bookTo, spec) }
        launch { bookOffsetDp.animateTo(bookOffsetTo, spec) }
        progress.snapTo(0f)
        progress.animateTo(1f, tween(ms, easing = LinearEasing)) // eased while drawing
    }

    private suspend fun preparePicture(book: Book) {
        val path = book.coverImagePath
        if (path == null) {
            picture = null
            picturePath = null
            return
        }
        if (path == picturePath && picture != null) return // the same book as last time: already loaded
        val bitmap = withTimeoutOrNull(400) { loadPicture(path) }
        picture = bitmap
        picturePath = path.takeIf { bitmap != null }
    }

    /** True while a book without audio opens or closes (Step 42): no cover flies, and the player pill fades with the Library. */
    val withoutPill: Boolean get() = running && book?.kind?.hasAudio == false

    /**
     * Opening an ebook-only book (Step 42, design.md "Ebook only"): the page fades up from 22 dp below while the Library
     * fades and steps back to 0.97, all in [OPEN_MS] with the flight's easing. The cover doesn't move.
     */
    private suspend fun fadeOpen(showBook: () -> Unit) {
        keepLibrary = true
        bookAlpha.snapTo(0f)
        bookOffsetDp.snapTo(22f)
        showBook()
        withFrameMillis { } // the page is laid out before anything moves
        val spec = tween<Float>(OPEN_MS, easing = CoverMath.Ease)
        coroutineScope {
            launch { libraryAlpha.animateTo(0f, spec) }
            launch { libraryScale.animateTo(0.97f, spec) }
            launch { bookOffsetDp.animateTo(0f, spec) }
            bookAlpha.animateTo(1f, spec)
        }
    }

    /** Closing an ebook-only book: the page sinks 22 dp and fades while the Library comes forward again ([CLOSE_MS]). */
    private suspend fun fadeClose(showLibrary: () -> Unit) {
        libraryAlpha.snapTo(0f)
        libraryScale.snapTo(0.97f)
        showLibrary()
        val spec = tween<Float>(CLOSE_MS, easing = CoverMath.Ease)
        coroutineScope {
            launch { libraryAlpha.animateTo(1f, spec) }
            launch { libraryScale.animateTo(1f, spec) }
            launch { bookOffsetDp.animateTo(22f, spec) }
            bookAlpha.animateTo(0f, spec)
        }
    }

    private suspend fun crossfadeOpen(showBook: () -> Unit) {
        keepLibrary = true
        bookAlpha.snapTo(0f)
        bookOffsetDp.snapTo(0f)
        showBook()
        coroutineScope {
            launch { libraryAlpha.animateTo(0f, tween(CROSSFADE_MS)) }
            bookAlpha.animateTo(1f, tween(CROSSFADE_MS))
        }
    }

    private suspend fun crossfadeClose(showLibrary: () -> Unit) {
        libraryAlpha.snapTo(0f)
        libraryScale.snapTo(1f)
        showLibrary()
        coroutineScope {
            launch { libraryAlpha.animateTo(1f, tween(CROSSFADE_MS)) }
            bookAlpha.animateTo(0f, tween(CROSSFADE_MS))
        }
    }

    private suspend fun finish() {
        flight = Flight.NONE
        hidden = emptySet()
        keepLibrary = false
        keepBook = null
        bookAlpha.snapTo(1f)
        bookOffsetDp.snapTo(0f)
        libraryAlpha.snapTo(1f)
        libraryScale.snapTo(1f)
        running = false
    }

    /** The flying cover right now (px): its rectangle and corner radius. */
    internal fun coverNow(density: Float): CoverMath.FlyingCover {
        val e = CoverMath.Ease.transform(progress.value)
        // The pill's mini cover has 5 dp corners; the listening cover 6 dp, like the Library's
        val small = when {
            book?.kind == BookKind.COMIC -> 0f // a comic's page has square corners
            book?.kind?.let { it.hasAudio && !it.hasEbook } == true -> 6f
            else -> 5f
        }
        val (r0, r1) = if (flight == Flight.IN) 6f to small else small to 6f
        return CoverMath.flight(from, to, r0 * density, r1 * density, e)
    }

    companion object {
        const val OPEN_MS = 460
        const val CLOSE_MS = 420
        const val CROSSFADE_MS = 200
        /** Step 42b: into the listening cover while the sheet springs open (design: ~540 ms). */
        const val LISTEN_OPEN_MS = 540
        /** Step 48: a comic's cover into its page 1 (design: ~520 ms). */
        const val COMIC_OPEN_MS = 520
        /** Step 43: the listening cover into the pill when an audiobook gains its text (design: ~440 ms). */
        const val JOIN_MS = 440
    }
}

/** The app's one transition, for the screens. */
val LocalCoverTransition = staticCompositionLocalOf<CoverTransition?> { null }

/** Whether this screen is the one on top (only that one draws the flying cover). */
val LocalHeroHost = staticCompositionLocalOf { true }

@Composable
fun rememberCoverTransition(): CoverTransition {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember {
        val loader = context.applicationContext.imageLoader
        CoverTransition(scope, reduceMotion = reduceMotion(context)) { path ->
            // The largest cover slot is the deck card's (104 × 170 dp): decode a little above that, off the main thread
            val px = (200 * context.resources.displayMetrics.density).roundToInt()
            val request = ImageRequest.Builder(context).data(File(path)).size(px * 2 / 3, px).build()
            (loader.execute(request) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
        }
    }
}

/** Step 48: [key] is no longer on screen (a comic left page 1): closing then fades instead of flying. */
fun CoverTransition.forgetSlot(key: String) {
    slots.remove(key)
}

/** Reports a place worked out rather than measured (Step 42b: where the listening cover will be with the sheet open). */
fun CoverTransition.reportPlanned(key: String, rect: Rect) = report(key, rect)

/**
 * A cover's slot: reports where the cover is (so the flight can start or end exactly there), and hides the cover while
 * the flying cover stands in for it.
 */
@Composable
fun Modifier.coverSlot(key: String): Modifier {
    val t = LocalCoverTransition.current ?: return this
    return this
        .onGloballyPositioned { t.report(key, it.boundsInRoot()) }
        .graphicsLayer { alpha = if (key in t.hidden) 0f else 1f }
}

/**
 * The flying cover: the book's cover (the same picture, the same centre crop as in its slots) at the flight's
 * rectangle, its corners rounded by the flight's radius. Put it in a full-screen Box, AFTER the player pill (it flies
 * above it).
 */
@Composable
fun FlyingCover() {
    val t = LocalCoverTransition.current ?: return
    if (!LocalHeroHost.current) return
    val book = t.book ?: return
    if (t.flight == Flight.NONE) return
    val density = LocalDensity.current
    val picture = t.picture
    Box(
        Modifier.layout { measurable, constraints ->
            val c = t.coverNow(density.density)
            val placeable = measurable.measure(
                Constraints.fixed(c.rect.width.roundToInt().coerceAtLeast(1), c.rect.height.roundToInt().coerceAtLeast(1)),
            )
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeable.placeWithLayer(c.rect.left.roundToInt(), c.rect.top.roundToInt()) {
                    // A rounded layer outline: clipped by the graphics hardware
                    clip = true
                    shape = RoundedCornerShape(t.coverNow(density.density).radius)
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
