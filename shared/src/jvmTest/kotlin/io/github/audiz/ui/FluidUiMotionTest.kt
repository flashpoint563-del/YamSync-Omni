package io.github.audiz.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FluidUiMotionTest {

    private val density = Density(1f)
    private val pillSize = Size(200f, 50f)
    private val cardSize = Size(400f, 100f)

    @Test
    fun connectedShapesInRowReturnsExpectedCorners() {
        val single = ConnectedShapes.Pill.inRow(0, 1)
        assertEquals(25f, single.topStart.toPx(pillSize, density))
        assertEquals(25f, single.topEnd.toPx(pillSize, density))
        assertEquals(25f, single.bottomStart.toPx(pillSize, density))
        assertEquals(25f, single.bottomEnd.toPx(pillSize, density))

        val leading = ConnectedShapes.Pill.inRow(0, 3)
        assertEquals(25f, leading.topStart.toPx(pillSize, density))
        assertEquals(25f, leading.bottomStart.toPx(pillSize, density))
        assertEquals(4f, leading.topEnd.toPx(pillSize, density))
        assertEquals(4f, leading.bottomEnd.toPx(pillSize, density))

        val middle = ConnectedShapes.Pill.inRow(1, 3)
        assertEquals(4f, middle.topStart.toPx(pillSize, density))
        assertEquals(4f, middle.topEnd.toPx(pillSize, density))
        assertEquals(4f, middle.bottomStart.toPx(pillSize, density))
        assertEquals(4f, middle.bottomEnd.toPx(pillSize, density))

        val trailing = ConnectedShapes.Pill.inRow(2, 3)
        assertEquals(4f, trailing.topStart.toPx(pillSize, density))
        assertEquals(4f, trailing.bottomStart.toPx(pillSize, density))
        assertEquals(25f, trailing.topEnd.toPx(pillSize, density))
        assertEquals(25f, trailing.bottomEnd.toPx(pillSize, density))
    }

    @Test
    fun connectedShapesInColumnReturnsExpectedCorners() {
        val single = ConnectedShapes.Card.inColumn(0, 1)
        assertEquals(18f, single.topStart.toPx(cardSize, density))
        assertEquals(18f, single.bottomEnd.toPx(cardSize, density))

        val top = ConnectedShapes.Card.inColumn(0, 3)
        assertEquals(18f, top.topStart.toPx(cardSize, density))
        assertEquals(18f, top.topEnd.toPx(cardSize, density))
        assertEquals(4f, top.bottomStart.toPx(cardSize, density))
        assertEquals(4f, top.bottomEnd.toPx(cardSize, density))

        val middle = ConnectedShapes.Card.inColumn(1, 3)
        assertEquals(4f, middle.topStart.toPx(cardSize, density))
        assertEquals(4f, middle.bottomEnd.toPx(cardSize, density))

        val bottom = ConnectedShapes.Card.inColumn(2, 3)
        assertEquals(4f, bottom.topStart.toPx(cardSize, density))
        assertEquals(4f, bottom.topEnd.toPx(cardSize, density))
        assertEquals(18f, bottom.bottomStart.toPx(cardSize, density))
        assertEquals(18f, bottom.bottomEnd.toPx(cardSize, density))
    }

    @Test
    fun widenPressedPreservesTotalWidthAndRespectsFloors() {
        val twoWidths = intArrayOf(500, 500)
        widenPressed(
            widths = twoWidths,
            press = floatArrayOf(1f, 0f),
            floor = intArrayOf(200, 200)
        )
        assertEquals(1000, twoWidths.sum())
        assertTrue(twoWidths[0] > 500, "Pressed button should expand")
        assertTrue(twoWidths[1] in 200 until 500, "Neighbor should shrink but stay above floor")

        val threeWidths = intArrayOf(300, 300, 300)
        widenPressed(
            widths = threeWidths,
            press = floatArrayOf(0f, 1f, 0f),
            floor = intArrayOf(150, 150, 150)
        )
        assertEquals(900, threeWidths.sum())
        assertTrue(threeWidths[1] > 300)
        assertEquals(threeWidths[0], threeWidths[2])

        val clampedWidths = intArrayOf(300, 150)
        widenPressed(
            widths = clampedWidths,
            press = floatArrayOf(1f, 0f),
            floor = intArrayOf(150, 150)
        )
        assertEquals(300, clampedWidths[0])
        assertEquals(150, clampedWidths[1])

        val singleWidths = intArrayOf(400)
        widenPressed(
            widths = singleWidths,
            press = floatArrayOf(1f),
            floor = intArrayOf(100)
        )
        assertEquals(400, singleWidths[0])
    }

    @Test
    fun listRowResizingTracksActiveCount() {
        val state = ListRowResizing()
        assertFalse(state.isActive)
        assertEquals(0, state.count)

        state.count++
        assertTrue(state.isActive)
        state.count++
        assertEquals(2, state.count)

        state.count--
        assertTrue(state.isActive)
        state.count--
        assertFalse(state.isActive)
    }

    @Test
    fun resolveContrastContentPaletteAdaptsToDarkAndLightFills() {
        val onDark = resolveContrastContentPalette(Color(0xFF14141A))
        assertEquals(Color.White, onDark.primaryContent)
        assertTrue(onDark.useTextShadow)

        val onLight = resolveContrastContentPalette(Color(0xFFA7F3D0))
        assertEquals(Color(0xFF0F172A), onLight.primaryContent)
        assertFalse(onLight.useTextShadow)
    }

    @Test
    fun headerBackdropStateTracksAndReleasesSafely() {
        val backdrop = HeaderBackdropState()
        assertTrue(backdrop.atStart)
        assertEquals(0f, backdrop.scrolledPastPx)

        val scrolled = ScrollState(24)
        val other = ScrollState(0)

        backdrop.track(scrolled)
        assertFalse(backdrop.atStart)
        assertEquals(24f, backdrop.scrolledPastPx)

        backdrop.release(other)
        assertFalse(backdrop.atStart, "Releasing an untracked state must not clear active source")
        assertEquals(24f, backdrop.scrolledPastPx)

        backdrop.release(scrolled)
        assertTrue(backdrop.atStart)
        assertEquals(0f, backdrop.scrolledPastPx)
    }
}
