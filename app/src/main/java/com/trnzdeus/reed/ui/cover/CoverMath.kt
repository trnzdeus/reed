package com.trnzdeus.reed.ui.cover

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.util.lerp
import kotlin.math.max

/**
 * The open/close transition's maths (design prototype: `artXf`, `clip`, `decode`). Pure, so it's tested on the Mac.
 * All sizes in px, in the screen's coordinates.
 */
object CoverMath {

    /** The prototype's --ease: fast out, gently settling. */
    val Ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** A cover is the same picture at every size: centre-cropped into its box, scaled by this. */
    fun cropScale(box: Size, image: Size): Float = max(box.width / image.width, box.height / image.height)

    /** How the full-screen art is moved and scaled (around the screen's centre). Identity = full screen. */
    data class ArtTransform(val scale: Float, val dx: Float, val dy: Float) {
        companion object {
            val Identity = ArtTransform(1f, 0f, 0f)
        }
    }

    /**
     * The transform that makes the full-screen art look exactly like the cover in [slot] (same centre crop): scaled by
     * (the slot's crop ÷ the screen's crop), centred on the slot.
     */
    fun artTransform(slot: Rect, screen: Size, image: Size): ArtTransform = ArtTransform(
        scale = cropScale(slot.size, image) / cropScale(screen, image),
        dx = slot.center.x - screen.width / 2,
        dy = slot.center.y - screen.height / 2,
    )

    fun lerpArt(a: ArtTransform, b: ArtTransform, t: Float) =
        ArtTransform(lerp(a.scale, b.scale, t), lerp(a.dx, b.dx, t), lerp(a.dy, b.dy, t))

    /** The window: a rounded rectangle. */
    data class Window(val rect: Rect, val radius: Float)

    /** [rect] grown by [by] on every side (the "slightly larger" window of the keyframe). */
    fun grow(rect: Rect, by: Float) = Rect(rect.left - by, rect.top - by, rect.right + by, rect.bottom + by)

    /** The window at progress [e] (already eased), going in straight lines between [keys] (offset 0…1 → window). */
    fun window(keys: List<Pair<Float, Window>>, e: Float): Window {
        val p = e.coerceIn(0f, 1f)
        val next = keys.indexOfFirst { it.first >= p }.let { if (it <= 0) 1 else it }
        val (o0, w0) = keys[next - 1]
        val (o1, w1) = keys[next]
        val t = if (o1 > o0) ((p - o0) / (o1 - o0)).coerceIn(0f, 1f) else 1f
        return Window(
            Rect(lerp(w0.rect.left, w1.rect.left, t), lerp(w0.rect.top, w1.rect.top, t),
                lerp(w0.rect.right, w1.rect.right, t), lerp(w0.rect.bottom, w1.rect.bottom, t)),
            lerp(w0.radius, w1.radius, t),
        )
    }

    /** The decode effect's characters: blocks, capitals, digits and a few marks. */
    const val GLYPHS = "█▓▒░ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_:/·"

    /**
     * [text] typing in at progress [p] (0…1): the part typed so far, then up to 3 scrambling glyphs ([glyph] picks one
     * per position; spaces stay spaces). At 1: exactly [text].
     */
    fun decodeText(text: String, p: Float, glyph: (Int) -> Char): String {
        if (p >= 1f) return text
        val n = (p.coerceAtLeast(0f) * text.length).toInt()
        val sb = StringBuilder(text.substring(0, n))
        for (k in n until minOf(text.length, n + 3)) sb.append(if (text[k] == ' ') ' ' else glyph(k))
        return sb.toString()
    }
}
