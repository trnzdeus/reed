package com.trnzdeus.reed.comic

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs

/**
 * The page reader's fingers (Steps 48, 48b; the prototype's pointer handling):
 * - one finger: drags the page when it's zoomed or larger than the screen, and the strip once the page's edge is reached
 *   (or at once when it isn't); let go to turn or spring back; let go of a page drag and it glides on, slowing to a stop
 *   at its edges (F3; never turns the page; the next touch stops it);
 * - two fingers: pinch zoom (1–4×, giving way softly past them and easing back on letting go) with the point between them
 *   following the fingers; the strip goes back to its place first; the finger left after a pinch only moves the page;
 * - a tap: the outer 28% turns (not while zoomed), the middle shows or hides the controls after a short wait, and two taps
 *   in the middle (or anywhere on a zoomed page) are a double-tap zoom. A tap on an edge never starts a double-tap, so
 *   tapping fast flips pages.
 */
fun Modifier.comicGestures(state: ComicReaderState): Modifier = pointerInput(state) {
    val slop = PageSwipe.TAP_SLOP * density
    val doubleSlop = PageZoom.DOUBLE_TAP_SLOP_DP * density
    var lastTapAt = 0L
    var lastTap = Offset.Zero
    var lastTapCounts = false
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        state.finishTurn()
        state.stopZoom()
        val tracker = VelocityTracker()
        var tracked: PointerId = down.id
        tracker.addPosition(down.uptimeMillis, down.position)
        var moved = 0f
        var dragging = false
        var multi = false
        var pinch: Triple<Float, PageZoom.View, Offset>? = null // (distance, view, middle) when the pinch started
        var lastMid = Offset.Zero // the pinch's middle last seen
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) {
                val up = event.changes.firstOrNull { it.id == tracked } ?: event.changes.first()
                val quick = up.uptimeMillis - down.uptimeMillis < PageSwipe.TAP_MS
                if (!multi && !dragging && moved < slop && quick) {
                    val at = up.position
                    val double = lastTapCounts && up.uptimeMillis - lastTapAt < PageZoom.DOUBLE_TAP_MS && (at - lastTap).getDistance() < doubleSlop
                    if (double) {
                        lastTapCounts = false
                        state.cancelMiddleTap()
                        state.doubleTap(at)
                    } else {
                        val where = if (state.zoomed) PageSwipe.Tap.Middle else PageSwipe.tap(at.x, state.widthPx, state.rtl)
                        when (where) {
                            PageSwipe.Tap.Previous -> { lastTapCounts = false; state.turn(-1) }
                            PageSwipe.Tap.Next -> { lastTapCounts = false; state.turn(1) }
                            PageSwipe.Tap.Middle -> {
                                state.middleTap()
                                lastTapCounts = true
                                lastTapAt = up.uptimeMillis
                                lastTap = at
                            }
                        }
                    }
                } else {
                    lastTapCounts = false
                    tracker.addPosition(up.uptimeMillis, up.position)
                    when {
                        state.offset != 0f -> state.release(tracker.calculateVelocity().x / 1000f / density) // dp per ms
                        // after a pinch: past 1× or 4× the page eases back into range
                        multi -> state.pinchEnd(lastMid)
                        // F3: the page glides on after the finger lifts and slows to a stop (never turns the page)
                        dragging -> tracker.calculateVelocity().let { state.fling(it.x, it.y, density) }
                        else -> state.clampView()
                    }
                }
                break
            }
            if (pressed.size >= 2) {
                multi = true
                val a = pressed[0].position
                val b = pressed[1].position
                val distance = (a - b).getDistance().coerceAtLeast(1f)
                val start = pinch ?: Triple(distance, state.viewOf(state.page), (a + b) / 2f).also {
                    pinch = it
                    state.stripBack()
                }
                lastMid = (a + b) / 2f
                state.pinch(start.second, start.second.zoom * distance / start.first, start.third, lastMid)
                event.changes.forEach { it.consume() }
                continue
            }
            if (pinch != null) state.pinchEnd(lastMid) // one finger lifted: back into 1–4× if past it
            pinch = null // the finger left after a pinch moves the page
            val change = pressed[0]
            if (change.id != tracked) {
                tracked = change.id
                tracker.resetTracking()
            }
            val delta = change.positionChange()
            moved += abs(delta.x) + abs(delta.y)
            tracker.addPosition(change.uptimeMillis, change.position)
            if (!dragging && moved >= slop) dragging = true
            if (dragging) {
                state.drag(delta.x, delta.y, panOnly = multi)
                change.consume()
            }
        }
    }
}
