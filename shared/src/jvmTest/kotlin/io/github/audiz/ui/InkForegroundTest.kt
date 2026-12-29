package io.github.audiz.ui

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InkForegroundTest {
    private fun palette(top: Color, middle: Color, bottom: Color) = AmbilightPalette(
        left = middle, right = middle, center = middle,
        meshColors = List(3) { top } + List(3) { middle } + List(3) { bottom }
    )

    @Test
    fun whiteAndSplitCoversSelectIndependentZonesInBothThemes() {
        val cream = Color(0xFFF9F5EF)
        val brown = Color(0xFF68461E)
        val gold = Color(0xFFD8B467)
        for (dark in listOf(true, false)) {
            val white = inkForeground(palette(cream, cream, cream), dark, InkForeground(false, false))
            assertEquals(InkForeground(true, true), white)
            val split = inkForeground(palette(cream, gold, brown), dark, white)
            assertEquals(InkForeground(true, false), split)
            assertEquals(InkForeground(false, true), inkForeground(palette(brown, cream, cream), dark, split))
            assertEquals(InkForeground(false, false), inkForeground(palette(brown, brown, brown), dark, white))
        }
    }

    @Test
    fun intermediateBrightnessKeepsEachPreviousDecision() {
        assertTrue(useDarkInkContent(.68f, true))
        assertFalse(useDarkInkContent(.68f, false))
        assertTrue(useDarkInkContent(.75f, false))
        assertFalse(useDarkInkContent(.62f, true))
        assertFalse(useDarkInkContent(.63f, null))
        assertTrue(useDarkInkContent(.74f, null))
    }

    @Test
    fun incompleteGridFallsBackToTheme() {
        val empty = palette(Color.White, Color.White, Color.White).copy(meshColors = emptyList())
        assertNull(inkForeground(empty, true, null))
    }
}
