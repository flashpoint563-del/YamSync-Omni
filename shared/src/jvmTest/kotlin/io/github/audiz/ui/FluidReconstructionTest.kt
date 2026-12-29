package io.github.audiz.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FluidReconstructionTest {
    @Test
    fun pigmentNoiseIsStableAndFilteredAcrossTileEdges() {
        val noise = createInkNoise()
        val size = INK_NOISE_SIZE
        assertEquals(64, size)
        assertEquals(size * size, noise.size)
        assertTrue(noise.contentEquals(createInkNoise()))
        val kernel = intArrayOf(1, 2, 1)
        var detail = 0L
        for (y in 0 until size) for (x in 0 until size) {
            var sum = 0
            for (dy in -1..1) for (dx in -1..1) {
                val sample = noise[(y + dy).mod(size) * size + (x + dx).mod(size)]
                sum += (sample ushr 16 and 255) * kernel[dx + 1] * kernel[dy + 1]
            }
            val pixel = noise[y * size + x]
            val filtered = pixel ushr 8 and 255
            assertEquals((sum + 8) / 16, filtered)
            detail += kotlin.math.abs((pixel ushr 16 and 255) - filtered)
        }
        assertTrue(detail > 0)
    }

    @Test
    fun preservesNodesAndReconstructsQuadraticSurface() {
        val grid = InkReconstruction(5, 4)
        val src = FloatArray(20) { i -> ((i % 5) * (i % 5) + (i / 5) * (i / 5)).toFloat() }
        val dst = FloatArray(9 * 7)
        grid.expand(src, dst, suppressChecks = true)
        for (y in 0..3) for (x in 0..4) assertEquals(src[y * 5 + x], dst[2 * y * 9 + 2 * x])
        assertEquals(4.5f, dst[3 * 9 + 3])
    }

    @Test
    fun sharpEdgeHasNoHaloOrLeakFromPreviousLayer() {
        val grid = InkReconstruction(4, 4)
        val dst = FloatArray(49)
        grid.expand(FloatArray(16) { if (it % 4 < 2) 0f else 1f }, dst, suppressChecks = true)
        for (i in dst.indices) assertEquals(when (i % 7) {
            in 0..2 -> 0f
            3 -> .5f
            else -> 1f
        }, dst[i])
        grid.expand(FloatArray(16), dst)
        assertTrue(dst.all { it == 0f })
    }

    @Test
    fun atlasPacksBoundaryStrengthWithoutReplacingTheOtherMaterialChannels() {
        val atlas = InkAtlas(36, 72, 1035)
        val offset = 3 * atlas.width * atlas.bandHeight
        val material = atlas.pixels.sliceArray(offset until offset + atlas.width * atlas.bandHeight)
        val edges = material.map { it ushr 8 and 255 }
        assertTrue(edges.any { it > 128 })
        assertTrue(edges.any { it == 0 })
        assertTrue(material.any { (it ushr 16 and 255) in 1..254 })
        assertTrue(material.filterIndexed { i, _ -> edges[i] > 128 }.all { (it and 255) == 255 })
    }

    @Test
    fun suppressesAlternatingDiagonalsBeforeTextureSampling() {
        val grid = InkReconstruction(6, 6)
        val src = FloatArray(36) { i -> ((i % 6 + i / 6) % 2).toFloat() }
        val dst = FloatArray(grid.width * grid.height)
        grid.expand(src, dst, suppressChecks = true)

        for (y in 4..6) for (x in 4..6) {
            assertTrue(dst[y * grid.width + x] in 0.39f..0.61f)
        }
    }
}
