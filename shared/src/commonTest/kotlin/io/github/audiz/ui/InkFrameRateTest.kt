package io.github.audiz.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InkFrameRateTest {
    @Test
    fun displayIgnoresOldLoadScaleButRespectsSystemScale() {
        assertEquals(1f, InkLimits().renderScale(InkFrameRate.DISPLAY, .52f))
        val warm = InkLimits(scale = .75f)
        assertEquals(.75f, warm.renderScale(InkFrameRate.DISPLAY, .52f))
        assertEquals(.52f, warm.renderScale(InkFrameRate.FPS_60, .52f))
    }

    @Test
    fun skippedTicksAndModeSwitchesPreserveElapsedTime() {
        for (hz in listOf(60, 90, 120, 144, 165)) {
            val cadence = BackgroundCadence()
            var elapsed = 0L
            for (i in 0..hz * 3) {
                if (i % hz in 4..5) continue
                val rate = when (i / hz) {
                    0 -> InkFrameRate.FPS_30
                    1 -> InkFrameRate.FPS_60
                    else -> InkFrameRate.DISPLAY
                }
                val now = i * 1_000_000_000L / hz
                val delta = cadence.elapsedNs(now, rate)
                if (rate == InkFrameRate.DISPLAY || i % hz == 0) assertEquals(now - elapsed, delta)
                elapsed += delta
                assertEquals(0L, cadence.elapsedNs(now, rate))
            }
            assertEquals(3_000_000_000L, elapsed)
        }
    }

    @Test
    fun fixedRatesKeepFractionalDeadlines() {
        for (hz in listOf(60, 90, 120, 144)) {
            for (rate in listOf(InkFrameRate.FPS_30, InkFrameRate.FPS_60)) {
                val cadence = BackgroundCadence()
                cadence.elapsedNs(0L, rate)
                val count = (1..hz).count { i ->
                    cadence.elapsedNs(i * 1_000_000_000L / hz, rate) > 0
                }
                assertEquals(rate.fps, count)
            }
        }
    }

    @Test
    fun onlyPowerOrThermalLimitsOverrideDisplayMode() {
        val normal = InkLimits()
        val limited = InkLimits(capFrames = true)
        assertEquals(InkFrameRate.DISPLAY, normal.frameRate(InkFrameRate.DISPLAY, reduceForScene = true))
        assertEquals(InkFrameRate.FPS_30, normal.frameRate(InkFrameRate.FPS_60, reduceForScene = true))
        for (rate in InkFrameRate.entries) {
            assertEquals(rate, normal.frameRate(rate))
            assertEquals(InkFrameRate.FPS_30, limited.frameRate(rate))
            assertEquals(InkFrameRate.FPS_30, limited.frameRate(rate, reduceForScene = true))
        }
    }

    @Test
    fun preservesLegacyFrameRates() {
        assertEquals(InkFrameRate.FPS_30, InkFrameRate.fromKey("30"))
        assertEquals(InkFrameRate.FPS_60, InkFrameRate.fromKey("60"))
        assertEquals("30", InkFrameRate.FPS_30.key)
        assertEquals("60", InkFrameRate.FPS_60.key)
    }

    @Test
    fun missingOrUnknownKeyDefaultsTo60Fps() {
        for (key in listOf(null, "", "0", "120", "unknown")) {
            assertEquals(InkFrameRate.FPS_60, InkFrameRate.fromKey(key))
        }
    }

    @Test
    fun displayModeHasAStableKeyAndNoFixedInterval() {
        assertEquals("display", InkFrameRate.DISPLAY.key)
        assertEquals(InkFrameRate.DISPLAY, InkFrameRate.fromKey("display"))
        assertNull(InkFrameRate.DISPLAY.fps)
        assertNull(InkFrameRate.DISPLAY.fixedIntervalNs)
    }

    @Test
    fun fixedDeadlineDoesNotCarryOverToDisplayMode() {
        val cadence = BackgroundCadence()
        cadence.elapsedNs(0L, InkFrameRate.FPS_30)
        cadence.elapsedNs(33_333_333L, InkFrameRate.FPS_30)
        assertEquals(8_333_333L, cadence.elapsedNs(41_666_666L, InkFrameRate.DISPLAY))
    }

    @Test
    fun displayTracksEveryTickAcrossRefreshChanges() {
        val cadence = BackgroundCadence()
        var now = 0L
        cadence.elapsedNs(now, InkFrameRate.DISPLAY)
        for (hz in listOf(60, 90, 120, 144, 165, 180, 55)) {
            val start = now
            repeat(hz) { i ->
                val tick = start + (i + 1) * 1_000_000_000L / hz
                assertEquals(tick - now, cadence.elapsedNs(tick, InkFrameRate.DISPLAY))
                now = tick
            }
        }
    }

    @Test
    fun resumeExcludesTimeSpentInBackground() {
        val cadence = BackgroundCadence()
        val rate = InkFrameRate.DISPLAY
        cadence.elapsedNs(0L, rate)
        assertEquals(0L, cadence.elapsedNs(5_000_000_000L, rate))
        assertEquals(10_000_000L, cadence.elapsedNs(5_010_000_000L, rate))
        cadence.reset()
        assertEquals(0L, cadence.elapsedNs(5_030_000_000L, rate))
    }
}
