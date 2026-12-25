package io.github.audiz.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FluidMotionPhysicsTest {
    @Test
    fun pauseCoastsToRest() {
        var speed = 1f
        repeat(12) { speed = nextInkSpeed(1f / 30f, false, speed) }
        assertTrue(speed in .6f.. .8f)
        repeat(240) { speed = nextInkSpeed(1f / 30f, false, speed) }
        assertEquals(0f, speed)
    }

    @Test
    fun startRampsSmoothlyAtDifferentFrameRates() {
        fun speedAfterOneSecond(fps: Int): Float {
            var speed = 0f
            repeat(fps) {
                val next = nextInkSpeed(1f / fps, true, speed)
                assertTrue(next > speed && next <= 1f)
                speed = next
            }
            return speed
        }
        val speed = speedAfterOneSecond(30)
        assertTrue(speed > .95f)
        assertEquals(speed, speedAfterOneSecond(165), .00001f)
    }
}
