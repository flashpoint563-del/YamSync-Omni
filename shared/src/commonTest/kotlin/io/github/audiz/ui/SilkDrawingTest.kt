package io.github.audiz.ui

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class SilkDrawingTest {
    @Test
    fun brushTracksTheActualStopColorAndRadius() {
        val spot = SilkSpot(Color.Cyan)
        val first = spot.brushFor(128f, 0.2f)
        // Both alpha values produce the same sRGB stop.
        assertSame(first, spot.brushFor(128f, 0.20001f))
        val faded = spot.brushFor(128f, 0.1f)
        assertNotSame(first, faded)
        assertNotSame(faded, spot.brushFor(129f, 0.1f))
    }

    @Test
    fun qualityKeepsTheOriginalPaletteIndices() {
        fun indices(quality: InkQuality, count: Int = 9): List<Int> {
            val spots = silkSpots(List(count) { Color.Red }, quality)
            return spots.indices.filter { spots[it] != null }
        }

        assertEquals(listOf(0, 2, 4, 6, 8), indices(InkQuality.ECONOMY))
        assertEquals(listOf(0, 2, 3, 4, 5, 6, 8), indices(InkQuality.BALANCED))
        assertEquals((0..8).toList(), indices(InkQuality.HIGH))
        assertEquals(listOf(0, 2), indices(InkQuality.ECONOMY, count = 4))
    }

    @Test
    fun coverHoldAndFlowUseTheSameNineOrigins() {
        val x = listOf(14, 50, 86, 11, 50, 89, 14, 50, 86)
        val y = listOf(13, 12, 13, 37, 37, 37, 67, 69, 67)
        for (i in 0..8) {
            val start = silkCenter(i, 100f, 200f, phase = 7f, motionBlend = 0f)
            assertEquals(x[i].toFloat(), start.x, 0.0001f)
            assertEquals(2f * y[i], start.y, 0.0001f)
            val end = silkCenter(i, 100f, 200f, phase = 7f, motionBlend = 1f)
            val mid = silkCenter(i, 100f, 200f, phase = 7f, motionBlend = 0.5f)
            val expected = (start + end) * 0.5f
            assertEquals(expected.x, mid.x, 0.0001f)
            assertEquals(expected.y, mid.y, 0.0001f)
        }
    }
}
