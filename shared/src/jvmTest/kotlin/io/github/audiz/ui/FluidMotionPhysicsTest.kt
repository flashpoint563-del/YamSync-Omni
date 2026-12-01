package io.github.audiz.ui

import io.github.audiz.dsp.AudioVisualizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FluidMotionPhysicsTest {

    @Test
    fun fluidMotionCoastsDownSmoothlyOnPauseInsteadOfStoppingAbruptly() {
        val resting = AudioVisualizer.RESTING_LEVEL
        val quietBands = FloatArray(5) { resting }

        var speed = 1.0f
        var bass = 0.5f
        var totalCoastPhase = 0f

        // После 0.4 с паузы движение всё ещё продолжается (> 60% скорости)
        repeat(12) {
            val step = stepFluidMotion(
                dtSec = 0.033f,
                isPlaying = false,
                currentSpeed = speed,
                currentBass = bass,
                bands = quietBands,
                flowBlend = 1.0f,
                restingLevel = resting
            )
            speed = step.nextSpeed
            bass = step.nextBass
            totalCoastPhase += step.phaseDelta
        }
        assertTrue(speed in 0.60f..0.80f, "Expected smooth coast speed after 0.4s pause, got $speed")
        assertTrue(totalCoastPhase > 0.05f, "Expected visible residual paint drift during coast-down")

        // Через ~8 секунд паузы движение полностью и плавно затухает в 0
        repeat(240) {
            val step = stepFluidMotion(
                dtSec = 0.033f,
                isPlaying = false,
                currentSpeed = speed,
                currentBass = bass,
                bands = quietBands,
                flowBlend = 1.0f,
                restingLevel = resting
            )
            speed = step.nextSpeed
            bass = step.nextBass
        }
        assertEquals(0f, speed, "Expected speed to coast cleanly to 0 after extended pause")
        assertEquals(0f, bass, "Expected bass momentum to decay cleanly to 0 after pause")
    }

    @Test
    fun fluidMotionAcceleratesOnLowFrequenciesAndStaysCalmAtRest() {
        val resting = AudioVisualizer.RESTING_LEVEL
        val calmBands = floatArrayOf(resting, resting, resting, 0.90f, 0.95f)
        val heavyBassBands = floatArrayOf(0.95f, 0.85f, 0.25f, 0.15f, 0.10f)

        assertEquals(0f, computeFluidBassTarget(calmBands, isPlaying = true, restingLevel = resting))
        val heavyTarget = computeFluidBassTarget(heavyBassBands, isPlaying = true, restingLevel = resting)
        assertTrue(heavyTarget > 0.80f, "Expected high bass target for sub-bass/bass kick, got $heavyTarget")

        var calmBass = 0f
        var calmPhase = 0f
        var bassState = 0f
        var bassPhase = 0f

        // За 0.5 секунды низкие частоты должны заметно ускорить интеграцию фазы относительно спокойного трека
        repeat(15) {
            val calmStep = stepFluidMotion(
                dtSec = 0.033f,
                isPlaying = true,
                currentSpeed = 1f,
                currentBass = calmBass,
                bands = calmBands,
                flowBlend = 1f,
                restingLevel = resting
            )
            calmBass = calmStep.nextBass
            calmPhase += calmStep.phaseDelta

            val bassStep = stepFluidMotion(
                dtSec = 0.033f,
                isPlaying = true,
                currentSpeed = 1f,
                currentBass = bassState,
                bands = heavyBassBands,
                flowBlend = 1f,
                restingLevel = resting
            )
            bassState = bassStep.nextBass
            bassPhase += bassStep.phaseDelta
        }

        assertTrue(
            bassPhase > calmPhase * 2.5f,
            "Expected bass playback to accelerate paint flow (bassPhase=$bassPhase, calmPhase=$calmPhase)"
        )
        assertEquals(0.16f, FLUID_BASE_FLOW_SPEED)
    }

    @Test
    fun fluidMotionPulsesOnPeriodicBassHitsAndDeceleratesBetweenHits() {
        val resting = AudioVisualizer.RESTING_LEVEL
        val floorBands = floatArrayOf(0.40f, 0.35f, 0.30f, 0.25f, 0.20f)
        val kickBands = floatArrayOf(0.96f, 0.88f, 0.35f, 0.25f, 0.20f)

        var bass = 0f
        var bassFloor = 0f

        // Прогреваем фоновый уровень низких частот в течение 1 секунды до первого удара
        repeat(30) {
            val step = stepFluidMotion(
                dtSec = 0.033f,
                isPlaying = true,
                currentSpeed = 1f,
                currentBass = bass,
                bands = floorBands,
                flowBlend = 1f,
                restingLevel = resting,
                currentBassFloor = bassFloor
            )
            bass = step.nextBass
            bassFloor = step.nextBassFloor
        }

        // Удар бочки длительностью ~0.10 с (3 кадра по 33 мс)
        var peakDelta = 0f
        repeat(3) {
            val step = stepFluidMotion(
                dtSec = 0.033f,
                isPlaying = true,
                currentSpeed = 1f,
                currentBass = bass,
                bands = kickBands,
                flowBlend = 1f,
                restingLevel = resting,
                currentBassFloor = bassFloor
            )
            bass = step.nextBass
            bassFloor = step.nextBassFloor
            if (step.phaseDelta > peakDelta) peakDelta = step.phaseDelta
        }

        // Пауза между ударами длительностью ~0.90 с (27 кадров по 33 мс)
        var valleyDelta = Float.MAX_VALUE
        repeat(27) {
            val step = stepFluidMotion(
                dtSec = 0.033f,
                isPlaying = true,
                currentSpeed = 1f,
                currentBass = bass,
                bands = floorBands,
                flowBlend = 1f,
                restingLevel = resting,
                currentBassFloor = bassFloor
            )
            bass = step.nextBass
            bassFloor = step.nextBassFloor
            if (step.phaseDelta < valleyDelta) valleyDelta = step.phaseDelta
        }

        val hitToValleyRatio = peakDelta / valleyDelta.coerceAtLeast(1e-6f)
        assertTrue(
            hitToValleyRatio >= 2.2f,
            "Expected distinct per-beat surge and deceleration between hits (peakDelta=$peakDelta, valleyDelta=$valleyDelta, ratio=$hitToValleyRatio)"
        )
    }

    @Test
    fun fluidMotionReactsStronglyToTypicalBassHitOverBackgroundFloor() {
        val resting = AudioVisualizer.RESTING_LEVEL
        val floorBands = floatArrayOf(0.36f, 0.32f, 0.30f, 0.25f, 0.20f)
        val mediumKickBands = floatArrayOf(0.72f, 0.60f, 0.35f, 0.25f, 0.20f)

        var bass = 0f
        var bassFloor = 0f
        repeat(30) {
            val step = stepFluidMotion(
                dtSec = 0.033f,
                isPlaying = true,
                currentSpeed = 1f,
                currentBass = bass,
                bands = floorBands,
                flowBlend = 1f,
                restingLevel = resting,
                currentBassFloor = bassFloor
            )
            bass = step.nextBass
            bassFloor = step.nextBassFloor
        }
        val valleyBass = bass
        val valleyDelta = stepFluidMotion(
            dtSec = 0.033f,
            isPlaying = true,
            currentSpeed = 1f,
            currentBass = bass,
            bands = floorBands,
            flowBlend = 1f,
            restingLevel = resting,
            currentBassFloor = bassFloor
        ).phaseDelta

        repeat(3) {
            val step = stepFluidMotion(
                dtSec = 0.033f,
                isPlaying = true,
                currentSpeed = 1f,
                currentBass = bass,
                bands = mediumKickBands,
                flowBlend = 1f,
                restingLevel = resting,
                currentBassFloor = bassFloor
            )
            bass = step.nextBass
            bassFloor = step.nextBassFloor
        }
        val hitDelta = stepFluidMotion(
            dtSec = 0.033f,
            isPlaying = true,
            currentSpeed = 1f,
            currentBass = bass,
            bands = mediumKickBands,
            flowBlend = 1f,
            restingLevel = resting,
            currentBassFloor = bassFloor
        ).phaseDelta

        assertTrue(bass > 0.40f, "Expected strong reactive bass pulse (> 0.40) on typical kick, got $bass (valley=$valleyBass)")
        assertTrue(hitDelta > valleyDelta * 2.5f, "Expected hitDelta ($hitDelta) > 2.5x valleyDelta ($valleyDelta)")
    }
}
