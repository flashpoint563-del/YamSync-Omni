package io.github.audiz.ui

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class InkFallbackTest {
    @Test
    fun interpolationKeepsFramesUntilPhysicsStep() = runBlocking {
        val grid = InkGrid(16, 27, 413)
        val initial = grid.samples
        val old = grid.prior
        grid.advance(.01f, "a")
        grid.advance(.01f, "b")
        grid.advance(.01f, "a")
        assertSame(initial, grid.samples)
        assertSame(old, grid.prior)
        assertEquals(.6f, grid.blend, .00001f)
        grid.advance(.025f, "a")
        assertSame(initial, grid.prior)
        assertNotSame(initial, grid.samples)
        assertEquals(.1f, grid.blend, .00001f)
        grid.advance(.05f, "a")
        assertSame(old, grid.samples)
    }

    @Test
    fun recycledFramesMatchTheSolverAtDisplayRate() = runBlocking {
        val grid = InkGrid(16, 27, 413)
        val reference = PaintFluid(18, 29, 413)
        val frames = mutableSetOf(grid.samples, grid.prior)
        repeat(90) { i ->
            val seconds = if (i == 42) .1f else 1f / 165
            val key = if (i == 3 || i in 35..52) "b" else "a"
            val previous = grid.samples
            val before = reference.travel
            reference.palette(key)
            reference.advance(seconds)
            grid.advance(seconds, key)
            assertEquals(reference.fraction, grid.blend)
            if (reference.travel == before) {
                assertSame(previous, grid.samples)
            } else {
                assertSame(previous, grid.prior)
                frames.add(grid.samples)
                val sources = reference.pigments.toList() + listOf(
                    reference.fresh, reference.deep, reference.surface,
                    reference.folds, reference.interfaceStrength, reference.fibers
                )
                sources.forEachIndexed { k, source ->
                    val expected = FloatArray(grid.points.size) { j ->
                        source[(j / grid.width + 1) * reference.width + j % grid.width + 1]
                    }
                    assertContentEquals(expected, grid.samples.layers[k])
                }
                assertContentEquals(reference.flecks, grid.samples.dots)
            }
        }
        assertEquals(3, frames.size)
    }
}
