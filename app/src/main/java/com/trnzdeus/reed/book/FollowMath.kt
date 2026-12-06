package com.trnzdeus.reed.book

import kotlin.math.abs
import kotlin.math.pow

/**
 * Following the narrator (design prototype: `follow()`): every frame the page moves a fixed share of the way to where it
 * should be, so it glides and slows down as it arrives, and a new sentence simply gives it a new target (no animation
 * objects, nothing queues up at 3×). Pure, so it's tested on the Mac.
 */
object FollowMath {
    /** The spoken line sits this far down the part of the page you can see (above the player). */
    const val TARGET_SHARE = 0.4f
    /** W8: while a picture's words are read, the picture's centre sits here (the middle of the visible page). */
    const val PICTURE_SHARE = 0.5f
    /** Share of the remaining distance moved per frame at 60 frames a second. */
    const val STEP_AT_60FPS = 0.085f
    /** Further than this many screens away (a seek, a chapter jump): jump instead of gliding. */
    const val JUMP_SCREENS = 1.5f

    /** How far to scroll so the line at [lineTop] (px from the top of the page) sits at [TARGET_SHARE] of [visibleHeight]. */
    fun distance(lineTop: Float, visibleTop: Float, visibleHeight: Float): Float =
        lineTop - (visibleTop + visibleHeight * TARGET_SHARE)

    /**
     * This frame's move for [distance], when [frameNanos] passed since the last frame. The same glide at 60, 90 or 120
     * frames a second: the share is worked out for the real frame time.
     */
    fun step(distance: Float, frameNanos: Long): Float {
        if (abs(distance) < 0.5f) return 0f
        val frames = (frameNanos / 16_666_667.0).coerceIn(0.0, 4.0)
        val share = 1 - (1 - STEP_AT_60FPS).toDouble().pow(frames)
        return (distance * share).toFloat()
    }

    fun isFar(distance: Float, visibleHeight: Float): Boolean = abs(distance) > visibleHeight * JUMP_SCREENS

    /** What to do when the narrator's line is far away. */
    enum class FarMove { JUMP, GLIDE }

    /**
     * A seek or a chapter jump moves at once ([FarMove.JUMP]). But when a chapter's sentence sync has just arrived while
     * the page was following at chapter level (Step 30: "Preparing sync"), the page glides to the narrator's line instead,
     * so switching to the sentence highlight never jumps.
     */
    fun farMove(justSynced: Boolean): FarMove = if (justSynced) FarMove.GLIDE else FarMove.JUMP

    /** How long the glide (and the highlight fading in) takes after the sync arrives. */
    const val SYNC_ARRIVES_GLIDE_MS = 600
    const val SYNC_ARRIVES_FADE_MS = 300
}
