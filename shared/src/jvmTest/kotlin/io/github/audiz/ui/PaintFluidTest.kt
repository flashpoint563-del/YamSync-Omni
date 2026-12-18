package io.github.audiz.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaintFluidTest {
    @Test
    fun checkerDampingPreservesMassAndHalo() {
        val field = FloatArray(64) { ((it / 8 + it % 8) % 2).toFloat() }
        val original = field.copyOf()
        dampInkChecks(field, 8, 8, FloatArray(64), .055f)
        assertEquals(original.sum(), field.sum(), .0001f)
        assertTrue(field.all { it in 0f..1f })
        assertTrue(field[27] > .2f && field[28] < .8f)
        for (i in field.indices) {
            if (i / 8 !in 1..6 || i % 8 !in 1..6) assertEquals(original[i], field[i])
        }
    }

    @Test
    fun checkerDampingLeavesSharpSlantedEdgesUntouched() {
        val field = FloatArray(64) { if (it % 8 >= it / 8) 1f else 0f }
        val original = field.copyOf()
        dampInkChecks(field, 8, 8, FloatArray(64), .055f)
        assertTrue(original.contentEquals(field))
    }

    @Test
    fun eachPigmentAccountsForInflowAndOutflowUnderImpulses() {
        val fluid = PaintFluid(32, 54, 17)
        fun mass(dye: FloatArray) = (1..52).sumOf { y ->
            (1..30).sumOf { x -> dye[y * 32 + x].toDouble() }
        }
        val initial = fluid.pigments.map(::mass)
        repeat(300) { fluid.advance(1f / 30f, if (it % 12 == 0) 1f else 0f, .5f) }
        fluid.pigments.forEachIndexed { index, dye ->
            assertTrue(dye.all { it in 0f..1f })
            assertEquals(initial[index] + fluid.exchangedMass[index], mass(dye), .01)
        }
    }

    @Test
    fun sustainedFlowDoesNotDevelopAlternatingGridNoise() {
        val fluid = PaintFluid(48, 96, 7)
        repeat(900) { fluid.advance(1f / 30f, .6f, .45f) }
        for (dye in fluid.pigments) {
            var roughness = 0f
            for (y in 2..93) for (x in 2..45) {
                val i = y * 48 + x
                val curvature = dye[i - 1] + dye[i + 1] - 2f * dye[i]
                roughness += curvature * curvature
            }
            assertTrue(roughness / dye.sum().coerceAtLeast(1f) < .08f, "roughness = ${roughness / dye.sum()}")
        }
    }

    @Test
    fun isolatedPigmentMovesUpAndLeftAndFreshInkEntersTheFrame() {
        val fluid = PaintFluid(48, 96, 7)
        val dye = fluid.pigments[4]
        dye.fill(0f)
        for (x in 20..28) for (y in 44..52) dye[y * 48 + x] = 1f
        repeat(30) { fluid.advance(1f / 30f, .4f, .4f) }
        var xMass = 0f
        var yMass = 0f
        var mass = 0f
        for (y in 24..64) for (x in 8..38) {
            val value = dye[y * 48 + x]
            xMass += x * value
            yMass += y * value
            mass += value
        }
        assertTrue(xMass / mass < 24f)
        assertTrue(yMass / mass < 43f)
        repeat(600) { fluid.advance(1f / 30f, .4f, .4f) }
        val occupied = (12..83).count { y -> fluid.pigments.any { it[y * 48 + 24] > .3f } }
        assertTrue(occupied > 50, "occupied = $occupied")
    }

    @Test
    fun adjacentDropsDevelopAContinuousBridge() {
        val fluid = PaintFluid(25, 25, 42)
        val dye = fluid.pigments[4]
        dye.fill(0f)
        for (y in 8..16) for (x in 4..20) {
            val dy = y - 12
            val dx = kotlin.math.abs(x - 12) - 4
            if (dx * dx + dy * dy < 16) dye[y * 25 + x] = 1f
        }
        val center = 12 * 25 + 12
        assertEquals(0f, dye[center])
        repeat(16) { fluid.advance(1f / 30f, 0f, 0f) }
        // Both drops have travelled two cells up and one left with the current.
        val bridge = center - 2 * 25 - 1
        assertTrue((bridge - 3..bridge + 3).all { dye[it] > .45f })
    }

    @Test
    fun bassChangesTheInletWithoutTranslatingTheWholeImage() {
        val quiet = PaintFluid(48, 96, 7)
        val loud = PaintFluid(48, 96, 7)
        repeat(8) {
            quiet.advance(1f / 30f, 0f, .4f)
            loud.advance(1f / 30f, 1f, .4f)
        }
        fun difference(x: Int, y: Int) = loud.pigments.indices.sumOf {
            val i = y * 48 + x
            kotlin.math.abs(loud.pigments[it][i] - quiet.pigments[it][i]).toDouble()
        }
        assertTrue(difference(44, 90) > difference(10, 10) + .001)
        assertTrue(loud.flecks.all { it in 0f..1f })
        assertTrue(loud.fibers.all { it in 0f..1f })
    }

    @Test
    fun slowCoastUsesEveryFractionOfTheStep() {
        val fluid = PaintFluid(24, 40, 4)
        fluid.advance(.05f, .5f, .5f)
        val before = fluid.travel
        repeat(24) {
            val fraction = fluid.fraction
            fluid.advance(.001f, 0f, 0f)
            assertTrue(fluid.fraction > fraction)
            assertEquals(before, fluid.travel)
        }
    }

    @Test
    fun changingTracksLeavesOldPaintUntilTheNewInletReachesIt() {
        val fluid = PaintFluid(32, 54, 7)
        fluid.palette("first")
        fluid.advance(.04f, .2f, .4f)
        fluid.palette("second")
        repeat(20) { fluid.advance(1f / 30f, .5f, .3f) }
        assertTrue(fluid.fresh[52 * 32 + 30] > fluid.fresh[27 * 32 + 16])
        assertTrue(fluid.fresh[27 * 32 + 16] in .01f.. .3f)
    }

    @Test
    fun longRunChangesDirectionWithoutRepeatingRecentInlets() {
        val current = InkCurrent(42)
        val corners = mutableListOf(0)
        var overlap = false
        var collision = false
        repeat(18000) { step ->
            val power = if (step % 540 < 130) .96f else .1f
            current.update(step / 30f, power, power)
            if (current.corner != corners.last()) {
                assertTrue(current.corner !in corners.takeLast(2))
                corners.add(current.corner)
            }
            assertTrue(current.activeCount in 1..3)
            overlap = overlap || current.activeCount > 1
            collision = collision || current.colliding
        }
        assertTrue(corners.size > 12 && overlap && collision)
    }

    @Test
    fun changingCurrentsKeepDyesAndCellsBounded() {
        val fluid = PaintFluid(24, 40, 47)
        var peak = 0f
        repeat(2100) { step ->
            fluid.advance(1f / 30f, if (step % 120 < 25) .95f else .14f, .7f)
            if (step % 30 == 0) {
                peak = maxOf(peak, fluid.cells.max())
                assertTrue(fluid.pigments.all { dye -> dye.all { it in 0f..1f } })
                assertTrue(fluid.flecks.all { it in 0f..1f })
                assertTrue(fluid.cells.all { it in 0f..1f })
            }
        }
        assertTrue(peak > .1f)
    }

    @Test
    fun closedImpactCornerSplitsTheStreamAlongBothWalls() {
        val current = InkCurrent(17)
        current.update(1f, .4f, .3f)
        for (i in 0..38) {
            val t = i * .01f
            assertEquals(0f, current.stream(t, 0f), .00001f)
            assertEquals(0f, current.stream(0f, t), .00001f)
        }
        // Positive tangential speeds to the right and down from the impact.
        assertTrue(current.stream(.24f, .02f) > .005f)
        assertTrue(current.stream(.02f, .24f) < -.005f)
        assertTrue(current.stream(.65f, 0f) > .1f)
        assertTrue(current.stream(0f, .65f) < -.1f)
    }

    @Test
    fun auxiliaryFeedChoosesQuietWallAndCrossfades() {
        val current = InkCurrent(42)
        val u = FloatArray(14 * 18) { .35f }
        val v = u.copyOf()
        for (y in 5..8) for (x in 1..4) {
            u[y * 14 + x] = 0f
            v[y * 14 + x] = 0f
        }
        for (i in 1..3) {
            val time = i * 6f
            current.observe(time, 14, 18, u, v)
            current.update(time, 0f, 0f)
        }
        assertEquals(3, current.sideZone)
        assertTrue(current.stream(0f, .32f) < current.stream(0f, .39f))
        assertEquals(0f, inkFleckFade(1f, .6f))
        assertEquals(1f, inkFleckFade(.2f, .7f))
    }

    @Test
    fun transportedLayersDivergeWithoutDependingOnPalette() {
        val a = PaintFluid(32, 54, 1035)
        val b = PaintFluid(32, 54, 1035)
        a.palette("first")
        b.palette("first")
        a.deep.copyInto(a.surface)
        b.deep.copyInto(b.surface)
        repeat(150) {
            if (it == 60) b.palette("second")
            a.advance(1f / 30f, .32f, .41f)
            b.advance(1f / 30f, .32f, .41f)
        }
        assertTrue(a.deep.indices.count { kotlin.math.abs(a.deep[it] - a.surface[it]) > .05f } > 100)
        assertTrue(a.folds.max() > .1f)
        for (field in listOf(a.deep, a.surface, a.folds, a.interfaceStrength)) {
            assertTrue(field.all { it in 0f..1f })
        }
        assertTrue(a.folds.contentEquals(b.folds))
        assertTrue(a.flecks.contentEquals(b.flecks))
        assertTrue(a.pigments.indices.all { a.pigments[it].contentEquals(b.pigments[it]) })
    }
}
