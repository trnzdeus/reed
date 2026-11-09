package com.trnzdeus.reed.ui.cover

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class CoverMathTest {

    private val shelf = Rect(100f, 1600f, 400f, 2050f) // a shelf tile's cover (300 × 450 px)
    private val pill = Rect(72f, 2120f, 192f, 2300f) // the pill's mini cover (40 × 60 dp at 3×)

    @Test
    fun theFlightStartsAtTheCoverAndLandsExactlyInThePill() {
        assertEquals(shelf, CoverMath.flight(shelf, pill, 18f, 15f, 0f).rect)
        assertEquals(pill, CoverMath.flight(shelf, pill, 18f, 15f, 1f).rect)
        val half = CoverMath.flight(shelf, pill, 18f, 15f, 0.5f)
        assertEquals(86f, half.rect.left, 0.01f)
        assertEquals((450f + 180f) / 2, half.rect.height, 0.01f) // shrinking on the way
        assertEquals(16.5f, half.radius, 0.01f) // the corners go 6 → 5 dp (18 → 15 px at 3×)
    }

    @Test
    fun progressOutsideZeroToOneStaysAtTheEnds() {
        assertEquals(shelf, CoverMath.flight(shelf, pill, 18f, 15f, -0.2f).rect)
        assertEquals(pill, CoverMath.flight(shelf, pill, 18f, 15f, 1.3f).rect)
    }

    @Test
    fun theEaseIsFastThenSettles() {
        assertEquals(0f, CoverMath.Ease.transform(0f), 0.001f)
        assertEquals(1f, CoverMath.Ease.transform(1f), 0.001f)
        // Already 96% of the way at the halfway time: the cover arrives quickly, then settles gently
        assertEquals(0.96f, CoverMath.Ease.transform(0.5f), 0.01f)
    }
}
