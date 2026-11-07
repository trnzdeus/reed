package com.trnzdeus.reed.ui.cover

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.trnzdeus.reed.ui.cover.CoverMath.ArtTransform
import com.trnzdeus.reed.ui.cover.CoverMath.Window
import org.junit.Assert.assertEquals
import org.junit.Test

class CoverMathTest {

    private val screen = Size(1080f, 2400f)
    private val cover = Size(600f, 900f) // a 2:3 cover

    /** Where the image ends up on screen for a transform: the full-screen crop, then moved/scaled around the centre. */
    private fun imageRect(t: ArtTransform, image: Size): Rect {
        val s = CoverMath.cropScale(screen, image) * t.scale
        val c = Offset(screen.width / 2 + t.dx, screen.height / 2 + t.dy)
        return Rect(c.x - image.width * s / 2, c.y - image.height * s / 2, c.x + image.width * s / 2, c.y + image.height * s / 2)
    }

    @Test
    fun aTwoByThreeCoverLandsExactlyOnItsSlot() {
        val slot = Rect(100f, 500f, 400f, 950f) // 300 × 450, 2:3 (a shelf tile)
        val r = imageRect(CoverMath.artTransform(slot, screen, cover), cover)
        assertEquals(slot.left, r.left, 0.01f); assertEquals(slot.top, r.top, 0.01f)
        assertEquals(slot.right, r.right, 0.01f); assertEquals(slot.bottom, r.bottom, 0.01f)
    }

    @Test
    fun aNarrowSlotCropsTheSidesTheSameWayTheSlotDoes() {
        // The deck card's cover slot is 104 × 170 dp: narrower than 2:3, so the cover fills its height and loses a bit
        // of both sides, centred, exactly like ContentScale.Crop in the slot
        val slot = Rect(0f, 0f, 312f, 510f)
        val r = imageRect(CoverMath.artTransform(slot, screen, cover), cover)
        assertEquals(slot.top, r.top, 0.01f); assertEquals(slot.bottom, r.bottom, 0.01f)
        assertEquals(slot.center.x, r.center.x, 0.01f)
        assertEquals(340f, r.width, 0.01f) // 510 × 2/3: wider than the slot, the extra cropped equally both sides
    }

    @Test
    fun aWideCoverUsesTheSameCentreCropEverywhere() {
        val square = Size(800f, 800f) // a cover that isn't 2:3
        val slot = Rect(100f, 100f, 400f, 550f)
        val r = imageRect(CoverMath.artTransform(slot, screen, square), square)
        // Fills the slot's height, centred: the same as ContentScale.Crop would show in the slot
        assertEquals(slot.top, r.top, 0.01f); assertEquals(slot.bottom, r.bottom, 0.01f)
        assertEquals(slot.center.x, r.center.x, 0.01f)
    }

    @Test
    fun theFullScreenIsTheIdentity() {
        assertEquals(ArtTransform(1f, 0f, 0f), CoverMath.artTransform(Rect(Offset.Zero, screen), screen, cover))
    }

    @Test
    fun theWindowGoesThroughItsKeyframes() {
        val slot = Rect(100f, 500f, 400f, 950f)
        val keys = listOf(0f to Window(slot, 18f), 0.3f to Window(CoverMath.grow(slot, 72f), 102f), 1f to Window(Rect(Offset.Zero, screen), 0f))
        assertEquals(Window(slot, 18f), CoverMath.window(keys, 0f))
        assertEquals(Window(CoverMath.grow(slot, 72f), 102f), CoverMath.window(keys, 0.3f))
        assertEquals(Window(Rect(Offset.Zero, screen), 0f), CoverMath.window(keys, 1f))
        val half = CoverMath.window(keys, 0.15f) // halfway to the keyframe
        assertEquals(slot.left - 36f, half.rect.left, 0.01f)
        assertEquals(60f, half.radius, 0.01f)
    }

    @Test
    fun theEaseIsFastThenSettles() {
        assertEquals(0f, CoverMath.Ease.transform(0f), 0.001f)
        assertEquals(1f, CoverMath.Ease.transform(1f), 0.001f)
        // Already 96% of the way at the halfway time: it moves quickly, then settles gently for a long time
        assertEquals(0.96f, CoverMath.Ease.transform(0.5f), 0.01f)
    }

    @Test
    fun decodingTypesInWithThreeScramblingGlyphs() {
        val text = "CHAPTER_18"
        assertEquals("###", CoverMath.decodeText(text, 0f) { '#' })
        assertEquals("CHAPT###", CoverMath.decodeText(text, 0.5f) { '#' })
        assertEquals("CHAPTER_1#", CoverMath.decodeText(text, 0.95f) { '#' })
        assertEquals(text, CoverMath.decodeText(text, 1f) { '#' })
        assertEquals("A # ", CoverMath.decodeText("A B C", 0.2f) { '#' }) // "A" typed; then space, glyph, space
    }
}
