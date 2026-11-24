package com.trnzdeus.reed.comic

import kotlin.math.abs
import kotlin.math.sign

/**
 * How the page strip answers the finger (Step 48, design.md "Comics" › Page reader; the prototype's numbers). Pure Kotlin:
 * tested on the Mac. Left to right only for now (right to left comes in Step 48b and flips which way is "next").
 *
 * The strip's [offset] is in px: negative = pulled left (towards the next page), positive = pulled right (the previous).
 * - The strip follows the finger; past the first or the last page it moves only [RUBBER_BAND] as far (a light rubber band).
 * - Let go: a quick flick turns ([FLICK] dp/ms the same way), a slow drag turns once past [TURN_AT] of the width, and a
 *   flick back ([BACKTRACK] dp/ms the other way) cancels.
 * - A tap is under [TAP_SLOP] dp and [TAP_MS]: the outer [EDGE] of the width on either side turns; the middle shows or hides
 *   the controls.
 */
object PageSwipe {
    const val RUBBER_BAND = 0.35f
    const val TURN_AT = 0.16f
    const val FLICK = 0.45f
    const val BACKTRACK = 0.15f
    const val EDGE = 0.28f
    const val TAP_SLOP = 6f
    const val TAP_MS = 350L
    /** The middle's tap waits this long before toggling the controls (Step 48b's double-tap zoom needs the wait). */
    const val TAP_WAIT_MS = 290L
    /** The controls hide by themselves this long after they're shown (design: "~3 s"; the prototype's 2.8 s). */
    const val CONTROLS_MS = 2_800L

    /** The strip's offset after the finger moved [dx] px on page [page] of [count]. */
    fun drag(offset: Float, dx: Float, page: Int, count: Int): Float {
        val next = offset + dx
        val towardMissing = (next > 0f && page <= 0) || (next < 0f && page >= count - 1)
        if (!towardMissing) return next
        // the part of the move on the side with no page is damped (the part bringing the strip back to 0 isn't)
        val crossing = if (offset != 0f && sign(offset) != sign(next)) -offset else 0f
        return offset + crossing + (dx - crossing) * RUBBER_BAND
    }

    /** What letting go does. [velocity] in dp/ms (positive = moving right); [widthPx] the strip's width; [density] px per dp. */
    fun release(offset: Float, velocity: Float, widthPx: Float, page: Int, count: Int, density: Float = 1f): Release {
        if (offset == 0f) return Release.Stay
        val sameWay = sign(velocity) == sign(offset) && velocity != 0f
        val backtrack = !sameWay && abs(velocity) > BACKTRACK
        val turn = !backtrack && (abs(offset) > widthPx * TURN_AT || (sameWay && abs(velocity) > FLICK))
        if (!turn) return Release.Stay
        val to = if (offset < 0f) page + 1 else page - 1
        return when {
            to >= count -> Release.End
            to < 0 -> Release.Stay
            else -> Release.Turn(to)
        }
    }

    /** Where a tap at [x] (px) on a strip [widthPx] wide lands. */
    fun tap(x: Float, widthPx: Float): Tap = when {
        x < widthPx * EDGE -> Tap.Previous
        x > widthPx * (1f - EDGE) -> Tap.Next
        else -> Tap.Middle
    }

    sealed interface Release {
        data object Stay : Release
        /** Past the last page: spring back and say "The end of <title>". */
        data object End : Release
        data class Turn(val page: Int) : Release
    }

    enum class Tap { Previous, Next, Middle }
}

/**
 * Where a page sits on the screen with fit "Screen" (Step 48; Width and Height come in 48b): the whole page, as large as
 * fits, centred. Pure: used for laying out, for decoding at that size, and for where the opening cover lands.
 */
object PageFit {
    data class Box(val left: Float, val top: Float, val width: Float, val height: Float)

    fun screen(pageW: Int, pageH: Int, areaW: Float, areaH: Float): Box {
        if (pageW <= 0 || pageH <= 0 || areaW <= 0f || areaH <= 0f) return Box(0f, 0f, areaW, areaH)
        val scale = minOf(areaW / pageW, areaH / pageH)
        val w = pageW * scale
        val h = pageH * scale
        return Box((areaW - w) / 2, (areaH - h) / 2, w, h)
    }

    /**
     * The size to decode a [pageW]×[pageH] picture at to fill [box] (never larger than the picture itself): never the full
     * resolution of a big scan.
     */
    fun decodeSize(pageW: Int, pageH: Int, box: Box): Pair<Int, Int> {
        val scale = minOf(1f, box.width / pageW, box.height / pageH)
        return (pageW * scale).toInt().coerceAtLeast(1) to (pageH * scale).toInt().coerceAtLeast(1)
    }
}
