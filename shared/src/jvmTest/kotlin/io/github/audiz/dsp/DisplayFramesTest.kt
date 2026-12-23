package io.github.audiz.dsp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DisplayFramesTest {
    @Test
    fun concurrentIndicatorsAdvanceOnceAndKeepPreviousSnapshots() {
        var now = 1000L
        val five = FiveBandVisualizer { now }
        val spectrum = TwentyFiveBandVisualizer { now }
        val reference = FiveBandVisualizer { now }
        val referenceSpectrum = TwentyFiveBandVisualizer { now }
        var calls = 0
        val bars = DisplayFrames(5) {
            calls++
            five.advanceFrame(it, true)
        }
        val full = DisplayFrames(25) { spectrum.advanceFrame(it, true) }
        val step = 6_060_606L
        val dt = step / 1_000_000_000f
        repeat(165) { i ->
            now += 6
            val hit = if (i % 40 == 0) 1f else 0f
            val input = FloatArray(25) { if (it == 2) hit else .1f }
            five.updateBands(hit, 0f, 0f, 0f, 0f)
            reference.updateBands(hit, 0f, 0f, 0f, 0f)
            spectrum.updateSpectrum(input)
            referenceSpectrum.updateSpectrum(input)
            val stamp = (i + 1) * step
            val small = bars.at(stamp, dt)
            val large = full.at(stamp, dt)
            assertEquals(reference.advanceFrame(dt, true), small)
            assertEquals(referenceSpectrum.advanceFrame(dt, true), large)
            assertSame(small, bars.at(stamp, .033f))
            assertSame(large, full.at(stamp, .033f))
        }
        assertEquals(165, calls)
        val last = bars.at(165 * step, dt)
        bars.reset()
        assertNotSame(last, bars.at(165 * step, dt))
    }

    @Test
    fun previewAndFadeLeaveDelayedBassPeakForMainBackground() {
        var now = 1000L
        val five = FiveBandVisualizer { now }
        five.latencyCompensationMs = 40L
        val frames = DisplayFrames(5) { five.advanceFrame(it, true) }
        val bands = FloatArray(5)
        five.updateBands(1f, 0f, 0f, 0f, 0f)
        now += 2
        five.updateBands(0f, 0f, 0f, 0f, 0f)
        val before = frames.at(0L, .016f)
        frames.fade(before, .016f)
        assertEquals(FiveBandVisualizer.RESTING_LEVEL, before.levels[0])
        now += 41
        five.readTargetBands(bands, true, consumeBass = false)
        assertEquals(0f, bands[0])
        five.readTargetBands(bands, true, consumeBass = true)
        assertTrue(bands[0] > .7f)
        five.readTargetBands(bands, true, consumeBass = true)
        assertEquals(0f, bands[0])
        val peak = frames.at(43_000_000L, .043f)
        assertTrue(peak.peakCaps[0] > .7f)
        assertTrue(frames.fade(peak, .016f).levels[0] < peak.levels[0])
        assertSame(peak, frames.at(43_000_000L, .016f))
        five.readTargetBands(bands, false, consumeBass = true)
        assertTrue(bands.all { it == FiveBandVisualizer.RESTING_LEVEL })
    }
}
