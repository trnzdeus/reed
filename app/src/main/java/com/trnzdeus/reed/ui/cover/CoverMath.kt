package com.trnzdeus.reed.ui.cover

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.util.lerp

/** The open/close flight's maths (docs/design.md v4, "Opening a book"). Pure, so it's tested on the Mac. Sizes in px. */
object CoverMath {

    /** The prototype's ease-out curve: fast at first, gently settling. */
    val Ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** The flying cover at one moment: where it is and how round its corners are. */
    data class FlyingCover(val rect: Rect, val radius: Float)

    /** The cover [e] of the way (already eased) from [from] to [to], its corner radius going [r0] → [r1]. */
    fun flight(from: Rect, to: Rect, r0: Float, r1: Float, e: Float): FlyingCover {
        val t = e.coerceIn(0f, 1f)
        return FlyingCover(
            Rect(lerp(from.left, to.left, t), lerp(from.top, to.top, t), lerp(from.right, to.right, t), lerp(from.bottom, to.bottom, t)),
            lerp(r0, r1, t),
        )
    }
}
