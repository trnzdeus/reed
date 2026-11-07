package com.trnzdeus.reed.player

import kotlin.math.abs

/**
 * The player sheet's numbers (design prototype: `layoutSheet`, `springStep`, the pointer handlers). Pure, so they're
 * tested on the Mac. Positions are in dp: 0 = fully open; [MINI_OFFSET] = closed (only the 84 dp pill shows).
 */
object SheetMath {
    const val SHEET_HEIGHT = 330f
    const val PILL_HEIGHT = 84f
    const val MINI_OFFSET = SHEET_HEIGHT - PILL_HEIGHT // 246: how far down the closed sheet sits
    const val INSET = 12f
    const val CORNER = 28f
    /** The prototype's spring: k = 420, c = 2·√k·0.86 → in Compose terms stiffness 420, damping ratio 0.86. */
    const val STIFFNESS = 420f
    const val DAMPING_RATIO = 0.86f
    const val FLICK_DP_PER_S = 500f
    const val TAP_SLOP_DP = 6f

    /** How far open (0 closed … 1 open) the sheet is at offset [y]. */
    fun openness(y: Float): Float = (1f - y / MINI_OFFSET).coerceIn(0f, 1f)

    /** Gap to the screen edges: 12 dp as a pill, 0 when docked open. */
    fun inset(p: Float): Float = INSET * (1f - p.coerceIn(0f, 1f))

    /** The bottom corners round off as it closes (the top ones stay 28 dp). */
    fun bottomCorner(p: Float): Float = if (p > 0.02f) CORNER * (1f - p) else CORNER

    /** The pill's row fades out quickly as it opens. */
    fun miniAlpha(p: Float): Float = (1f - p * 2.2f).coerceIn(0f, 1f)

    /** The full controls fade in once it's a quarter open. */
    fun fullAlpha(p: Float): Float = ((p - 0.25f) / 0.75f).coerceIn(0f, 1f)

    /** Dragged beyond the ends, the sheet moves at a quarter of the finger's speed (it feels held back, like rubber). */
    fun rubberBand(y: Float): Float = when {
        y < 0f -> y * 0.25f
        y > MINI_OFFSET -> MINI_OFFSET + (y - MINI_OFFSET) * 0.25f
        else -> y
    }

    /**
     * Where it goes when let go (true = open). A tap toggles; a quick flick goes the way it was flicked; otherwise the
     * nearer end. [velocity] in dp/s, negative = upwards.
     */
    fun settleOpen(y: Float, velocity: Float, moved: Float, wasOpen: Boolean): Boolean = when {
        moved < TAP_SLOP_DP -> !wasOpen
        abs(velocity) > FLICK_DP_PER_S -> velocity < 0f
        else -> y < MINI_OFFSET / 2f
    }
}
