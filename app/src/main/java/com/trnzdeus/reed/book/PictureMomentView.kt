package com.trnzdeus.reed.book

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.trnzdeus.reed.comic.PageFit
import com.trnzdeus.reed.comic.PageZoom
import com.trnzdeus.reed.data.HighlightStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/**
 * W8 / Step 52b: the picture moments of the chapter playing, as the Book screen sees them (docs/design.md "Pictures read
 * aloud"). [clock] is the highlight's clock (audio time + the eye lead, Timing applied), written every frame while playing
 * and read only while DRAWING the pictures, so the page itself never recomposes for it.
 */
@Stable
class PictureMoments {
    /** The moments by row of the Book screen's list. */
    var byRow by mutableStateOf<Map<Int, PictureMoment>>(emptyMap())
    val clock = mutableLongStateOf(Long.MIN_VALUE)
    /** The row of the picture whose moment is on now (it is centred while following), or null. */
    var activeRow by mutableStateOf<Int?>(null)
        private set
    /** The reader tapped for the whole picture during this moment (reset when the moment ends). */
    var whole by mutableStateOf(false)
    var following by mutableStateOf(true)
    var reduceMotion by mutableStateOf(false)
    var style by mutableStateOf(HighlightStyle.FLOW)
    var textSizeSp by mutableStateOf(18)

    /** This frame's eye time: which moment is on (only a change recomposes anything). */
    fun update(eyeMs: Long) {
        val moments = byRow
        if (moments.isEmpty()) {
            if (activeRow != null) activeRow = null
            return
        }
        clock.longValue = eyeMs
        var on: Int? = null
        for ((row, m) in moments) if (m.isActive(eyeMs)) { on = row; break }
        if (on != activeRow) {
            activeRow = on
            whole = false
        }
    }

    /**
     * Is the narrator reading a picture's words at [eyeMs], after a sentence that started at [sentenceStartMs]? Then that
     * sentence has been said in full (its sweep is complete while the picture is read).
     */
    fun readingPictureAfter(sentenceStartMs: Long, eyeMs: Long): Boolean {
        val m = activeRow?.let { byRow[it] } ?: return false
        return eyeMs >= m.startMs && eyeMs < m.endMs && sentenceStartMs < m.startMs
    }

    /**
     * W8b: the sentence to tint at [eyeMs] when the timeline says [index]. While a picture's words are read, sentences
     * that start among those words (an unread caption laid over them by the aligner) are skipped back over, so the tint
     * stays on the sentence before the picture (said in full, [readingPictureAfter]); −1 when there is none. [startAt] =
     * the timeline's start of a sentence (null = unknown: kept as it is).
     */
    fun shownSentence(index: Int, eyeMs: Long, startAt: (Int) -> Long?): Int {
        val m = activeRow?.let { byRow[it] } ?: return index
        if (!m.isReading(eyeMs)) return index
        var k = index
        while (k >= 0) {
            val start = startAt(k) ?: break
            if (!m.startsAmongWords(start)) break
            k--
        }
        return k
    }

    /** Stopped, or another chapter: nothing is on. */
    fun clear() {
        activeRow = null
        whole = false
    }
}

/**
 * The picture's frame during its moments: the picture zooms and moves INSIDE it (clipped by the caller), with the band and
 * the sweep painted on the picture itself (so they zoom with it). [content] draws the picture filling the frame.
 */
@Composable
fun PictureMomentFrame(
    moment: PictureMoment,
    row: Int,
    state: PictureMoments,
    file: File?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val night = androidx.compose.material3.MaterialTheme.colorScheme.background.let { (it.red + it.green + it.blue) / 3 < 0.5f }
    val band = Color(0xFF000000 or PictureMomentStyle.BAND_RGB.toLong())
        .copy(alpha = if (night) PictureMomentStyle.BAND_ALPHA_NIGHT else PictureMomentStyle.BAND_ALPHA_LIGHT)
    // The picture's own paper colour round each read line (the wash of the words still to come)
    val paper by produceState<List<Color>?>(null, file, moment) { value = file?.let { paperColors(it, moment) } }
    var camera by remember(moment) { mutableStateOf(moment.whole()) }
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    // The camera eases every frame while the moment is on (or until it's back to the whole picture), then rests
    LaunchedEffect(moment) {
        while (true) {
            snapshotFlow { state.activeRow == row }.first { it }
            var last = 0L
            while (state.activeRow == row || camera != moment.whole()) {
                withFrameNanos { now ->
                    val dt = if (last == 0L) 0.016f else (now - last) / 1e9f
                    last = now
                    val textPx = with(density) { state.textSizeSp.sp.toPx() }
                    val allowed = state.activeRow == row && state.following && !state.reduceMotion && !state.whole
                    val target = moment.target(state.clock.longValue, sizePx.width.toFloat(), textPx, allowed)
                    val next = moment.ease(camera, target, dt)
                    camera = if (state.activeRow != row && kotlin.math.abs(next.scale - 1f) < 0.002f) moment.whole() else next
                }
            }
        }
    }
    Box(modifier.onSizeChanged { sizePx = it }) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val c = camera
                    val fit = size.width / moment.frameW
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = c.scale
                    scaleY = c.scale
                    translationX = size.width / 2 - c.cx * fit * c.scale
                    translationY = size.height / 2 - c.cy * fit * c.scale
                },
        ) {
            content()
            Canvas(Modifier.matchParentSize()) {
                val t = state.clock.longValue
                if (t == Long.MIN_VALUE || state.activeRow != row) return@Canvas
                val fit = size.width / moment.frameW
                val alpha = moment.bandAlpha(t)
                if (alpha > 0f && state.style != HighlightStyle.OFF) {
                    val b = moment.band()
                    val radius = moment.lines.first().h * PictureMomentStyle.BAND_RADIUS * fit
                    drawRoundRect(band, Offset(b.x0 * fit, b.y0 * fit), Size((b.x1 - b.x0) * fit, (b.y1 - b.y0) * fit),
                        CornerRadius(radius, radius), alpha = alpha)
                }
                if (state.style == HighlightStyle.FLOW && !state.reduceMotion && moment.isReading(t)) {
                    val pos = moment.position(t)
                    for (i in moment.lines.indices) {
                        val w = moment.wash(i, pos) ?: continue
                        val c = paper?.getOrNull(i) ?: Color(0xFF000000 or PictureMomentStyle.WASH_FALLBACK_RGB.toLong())
                        val wash = c.copy(alpha = PictureMomentStyle.WASH_ALPHA)
                        val top = w.y0 * fit
                        val h = (w.y1 - w.y0) * fit
                        if (w.withEdge) {
                            drawRect(Brush.horizontalGradient(listOf(c.copy(alpha = 0f), wash), w.edgeFrom * fit, w.solidFrom * fit),
                                Offset(w.edgeFrom * fit, top), Size((w.solidFrom - w.edgeFrom) * fit, h))
                        }
                        drawRect(wash, Offset(w.solidFrom * fit, top), Size(((w.to - w.solidFrom) * fit).coerceAtLeast(0f), h))
                    }
                }
            }
        }
    }
}

/** The paper colour round each read line, from a small copy of the picture (null colours = the fallback). */
private suspend fun paperColors(file: File, moment: PictureMoment): List<Color>? = withContext(Dispatchers.IO) {
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return@withContext null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@withContext null
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val k = bmp.width / moment.frameW
        val pad = moment.frameW * PictureMomentStyle.BAND_PAD_X
        moment.lines.map { l ->
            PictureMoment.paperColor(px, bmp.width, bmp.height, ((l.x0 - pad) * k).toInt(), ((l.y0 - pad) * k).toInt(),
                ((l.x1 + pad) * k).toInt() + 1, ((l.y1 + pad) * k).toInt() + 1)
                ?.let { Color(0xFF000000 or it.toLong()) } ?: Color(0xFF000000 or PictureMomentStyle.WASH_FALLBACK_RGB.toLong())
        }.also { bmp.recycle() }
    } catch (e: Exception) {
        null
    }
}

/**
 * A picture full screen (design.md "Pictures read aloud" › Taps): pinch and double-tap to zoom, drag to look around (the
 * comic reader's [PageZoom]), on a plain surround in the theme's comic colour; Back closes it.
 */
@Composable
fun PictureFullScreen(file: File, widthPx: Int?, heightPx: Int?, surround: Color, description: String?, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    var view by remember { mutableStateOf(PageZoom.View()) }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(surround)
            .androidSemantics(description),
        contentAlignment = Alignment.Center,
    ) {
        val areaW = constraints.maxWidth.toFloat()
        val areaH = constraints.maxHeight.toFloat()
        val box = PageFit.of(com.trnzdeus.reed.data.ComicFit.SCREEN, widthPx ?: 1, heightPx ?: 1, areaW, areaH)
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(box) {
                    detectTapGestures(
                        onDoubleTap = { p -> view = PageZoom.doubleTap(view, p.x, p.y, box, areaW, areaH, PageZoom.View()) },
                        onTap = { }, // taken here, so a tap never reaches the page underneath; only Back closes it
                    )
                }
                .pointerInput(box) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (zoom != 1f) {
                                val c = event.calculateCentroid()
                                view = PageZoom.zoomAt(view, view.zoom * zoom, c.x, c.y, box, areaW, areaH)
                            }
                            if (view.zoomed && pan != Offset.Zero) {
                                view = PageZoom.clamp(view.copy(x = view.x + pan.x, y = view.y + pan.y), box, areaW, areaH)
                            }
                            if (zoom != 1f || (view.zoomed && pan != Offset.Zero)) event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .graphicsLayer {
                    scaleX = view.zoom
                    scaleY = view.zoom
                    translationX = view.x
                    translationY = view.y
                },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(model = file, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
    }
}

private fun Modifier.androidSemantics(description: String?): Modifier =
    if (description == null) this else semantics { contentDescription = description }
