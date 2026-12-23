package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import io.github.audiz.dsp.AudioVisualizer
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val COVER_ALIGNED_HOLD_SEC = 0.72f
private const val FLOW_RAMP_DURATION_SEC = 2.40f
private const val SETTLE_TO_HOME_DURATION_SEC = 0.75f

internal const val FLUID_BASE_FLOW_SPEED = 0.16f
internal const val FLUID_START_TAU_SEC = 0.28f
internal const val FLUID_PAUSE_COAST_TAU_SEC = 1.15f
internal const val FLUID_BASS_ATTACK_TAU_SEC = 0.016f
internal const val FLUID_BASS_RELEASE_TAU_SEC = 0.21f
internal const val FLUID_BASS_PAUSE_RELEASE_TAU_SEC = 0.85f
internal const val FLUID_BASS_MAX_BOOST = 9.50f
internal const val FLUID_BASS_FLOOR_RISE_TAU_SEC = 0.90f
internal const val FLUID_BASS_FLOOR_FALL_TAU_SEC = 0.35f

internal fun computeFluidBassTarget(
    bands: FloatArray,
    isPlaying: Boolean,
    restingLevel: Float = AudioVisualizer.RESTING_LEVEL,
    bassFloor: Float = 0f
): Float {
    if (!isPlaying || bands.isEmpty()) return 0f
    val normScale = 1f / (1f - restingLevel).coerceAtLeast(0.01f)
    val subBass = ((bands.getOrElse(0) { restingLevel } - restingLevel) * normScale).coerceIn(0f, 1f)
    val lowBass = ((bands.getOrElse(1) { restingLevel } - restingLevel) * normScale).coerceIn(0f, 1f)
    val rawCombined = (subBass * 0.78f + lowBass * 0.22f).coerceIn(0f, 1f)
    val floor = bassFloor.coerceIn(0f, 0.72f)
    val transientExcess = ((rawCombined - floor * 0.78f) / (1f - floor * 0.78f).coerceAtLeast(0.18f)).coerceIn(0f, 1f)
    val gated = ((rawCombined - 0.04f) / 0.96f).coerceIn(0f, 1f)
    val blended = (transientExcess * 0.74f + gated * 0.26f).coerceIn(0f, 1f)
    return (blended * sqrt(blended)).coerceIn(0f, 1f)
}

internal data class FluidMotionTickResult(
    val nextSpeed: Float,
    val nextBass: Float,
    val nextBassFloor: Float,
    val phaseDelta: Float
)

internal fun stepFluidMotion(
    dtSec: Float,
    isPlaying: Boolean,
    currentSpeed: Float,
    currentBass: Float,
    bands: FloatArray,
    flowBlend: Float,
    restingLevel: Float = AudioVisualizer.RESTING_LEVEL,
    currentBassFloor: Float = 0f
): FluidMotionTickResult {
    val safeDt = dtSec.coerceIn(0f, 0.25f)
    val targetSpeed = if (isPlaying) 1f else 0f
    val speedTau = if (isPlaying) FLUID_START_TAU_SEC else FLUID_PAUSE_COAST_TAU_SEC
    val speedAlpha = 1f - exp(-safeDt / speedTau)
    var nextSpeed = (currentSpeed + speedAlpha * (targetSpeed - currentSpeed)).coerceIn(0f, 1f)
    if (!isPlaying && nextSpeed < 0.003f) nextSpeed = 0f

    val normScale = 1f / (1f - restingLevel).coerceAtLeast(0.01f)
    val subBass = if (isPlaying && bands.isNotEmpty()) ((bands.getOrElse(0) { restingLevel } - restingLevel) * normScale).coerceIn(0f, 1f) else 0f
    val lowBass = if (isPlaying && bands.isNotEmpty()) ((bands.getOrElse(1) { restingLevel } - restingLevel) * normScale).coerceIn(0f, 1f) else 0f
    val rawCombined = (subBass * 0.78f + lowBass * 0.22f).coerceIn(0f, 1f)

    val floorTau = when {
        !isPlaying -> FLUID_PAUSE_COAST_TAU_SEC
        rawCombined > currentBassFloor -> FLUID_BASS_FLOOR_RISE_TAU_SEC
        else -> FLUID_BASS_FLOOR_FALL_TAU_SEC
    }
    val floorAlpha = 1f - exp(-safeDt / floorTau)
    var nextBassFloor = (currentBassFloor + floorAlpha * ((if (isPlaying) rawCombined else 0f) - currentBassFloor)).coerceIn(0f, 1f)
    if (!isPlaying && nextBassFloor < 0.003f) nextBassFloor = 0f

    val bassTarget = computeFluidBassTarget(bands, isPlaying, restingLevel, currentBassFloor)
    val bassTau = when {
        !isPlaying -> FLUID_BASS_PAUSE_RELEASE_TAU_SEC
        bassTarget > currentBass -> FLUID_BASS_ATTACK_TAU_SEC
        else -> FLUID_BASS_RELEASE_TAU_SEC
    }
    val bassAlpha = 1f - exp(-safeDt / bassTau)
    var nextBass = (currentBass + bassAlpha * (bassTarget - currentBass)).coerceIn(0f, 1f)
    if (!isPlaying && nextBass < 0.003f) nextBass = 0f

    val bassMultiplier = 1f + nextBass * FLUID_BASS_MAX_BOOST * (0.35f + 0.65f * nextBass)
    val effectiveBlend = flowBlend.coerceIn(0f, 1f)
    val phaseDelta = safeDt * nextSpeed * FLUID_BASE_FLOW_SPEED * bassMultiplier * effectiveBlend
    return FluidMotionTickResult(
        nextSpeed = nextSpeed,
        nextBass = nextBass,
        nextBassFloor = nextBassFloor,
        phaseDelta = phaseDelta
    )
}

/**
 * Общее состояние «шёлкового» движения живого фона полноэкранного плеера (Apple Music Silk).
 * Значения читаются только внутри `DrawScope` / `graphicsLayer`, без покадровой перекомпозиции.
 */
@Stable
class LiquidMeshMotionState internal constructor(
    internal val phaseState: State<Float>,
    internal val vibrancyState: State<Float>,
    internal val energyState: State<Float>,
    internal val flowBlendState: State<Float>,
    internal val bassState: State<Float> = mutableFloatStateOf(0f),
    internal val midsState: State<Float> = mutableFloatStateOf(0f),
    internal val trebleState: State<Float> = mutableFloatStateOf(0f),
    internal val loadScale: State<Float> = mutableFloatStateOf(1f),
) {
    val phase: Float get() = phaseState.value
    val vibrancy: Float get() = vibrancyState.value
    val energy: Float get() = energyState.value
    val flowBlend: Float get() = flowBlendState.value
    val bass: Float get() = bassState.value
}

@Composable
fun rememberLiquidMeshMotionState(
    isPlaying: Boolean,
    isActiveProvider: () -> Boolean = { true },
    resetKey: Any? = null,
    backgroundStyle: PlayerBackgroundStyle = PlayerBackgroundStyle.SILK,
    preview: Boolean = false,
    inkFrameRate: InkFrameRate = InkFrameRate.FPS_60
): LiquidMeshMotionState {
    val currentIsPlaying by rememberUpdatedState(isPlaying)
    val currentIsActive by rememberUpdatedState(isActiveProvider)
    val currentResetKey by rememberUpdatedState(resetKey)
    val currentBackgroundStyle by rememberUpdatedState(backgroundStyle)

    val motionSpeedState = animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "liquidMeshMotionSpeed"
    )
    val vibrancyState = animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.86f,
        animationSpec = tween(
            durationMillis = if (backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) 900 else 240,
            easing = FastOutSlowInEasing
        ),
        label = "liquidMeshVibrancy"
    )

    val phaseState = remember { mutableFloatStateOf(0f) }
    val energyState = remember { mutableFloatStateOf(0f) }
    val flowBlendState = remember { mutableFloatStateOf(0f) }
    val fluidSpeedState = remember { mutableFloatStateOf(if (isPlaying) 1f else 0f) }
    val mids = remember { mutableFloatStateOf(0f) }
    val treble = remember { mutableFloatStateOf(0f) }
    val displacement = remember { mutableFloatStateOf(0f) }
    val fluidBassState = remember { mutableFloatStateOf(0f) }
    val fluidBassFloorState = remember { mutableFloatStateOf(0f) }

    val loadScale = remember { mutableFloatStateOf(1f) }
    val frameRate by rememberUpdatedState(inkFrameRate)
    LaunchedEffect(preview) {
        val cadence = BackgroundCadence()
        var sampleTime = 0L
        var frames = 0
        var healthyWindows = 0
        var previousRate = frameRate
        var momentum = 0f
        var lastSeenResetKey = currentResetKey
        var settleToHome = false
        var holdRemainingSec = if (currentBackgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) 0f else COVER_ALIGNED_HOLD_SEC
        var flowProgress = 0f

        fun shouldTick(): Boolean {
            if (!currentIsActive()) return false
            if (currentResetKey != lastSeenResetKey || settleToHome) return true
            if (currentBackgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) {
                return currentIsPlaying ||
                    displacement.floatValue > 0.003f ||
                    fluidSpeedState.floatValue > 0.003f ||
                    fluidBassState.floatValue > 0.003f ||
                    energyState.floatValue > 0.002f
            }
            return currentIsPlaying ||
                motionSpeedState.value > 0.001f ||
                energyState.floatValue > 0.002f
        }

        while (true) {
            if (!shouldTick()) {
                sampleTime = 0L
                frames = 0
                cadence.reset()
                snapshotFlow { shouldTick() }.first { it }
                continue
            }

            val isFluidStyle = currentBackgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER
            withInfiniteAnimationFrameNanos { frameNanos ->
                val selectedRate = frameRate
                if (previousRate != selectedRate) {
                    sampleTime = 0L
                    frames = 0
                    healthyWindows = 0
                    previousRate = selectedRate
                }
                val rate = if (selectedRate != InkFrameRate.DISPLAY && isFluidStyle &&
                    !preview && loadScale.floatValue <= .55f
                ) InkFrameRate.FPS_30 else selectedRate
                val targetIntervalNs = rate.fixedIntervalNs
                val latestKey = currentResetKey
                if (latestKey != lastSeenResetKey) {
                    lastSeenResetKey = latestKey
                    if (currentBackgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) {
                        // Keep the stream moving while new cover pigments arrive.
                        settleToHome = false
                        holdRemainingSec = 0f
                    } else if (flowProgress > 0.02f) {
                        settleToHome = true
                    } else {
                        flowProgress = 0f
                        flowBlendState.floatValue = 0f
                        phaseState.floatValue = 0f
                        holdRemainingSec = COVER_ALIGNED_HOLD_SEC
                        settleToHome = false
                    }
                }

                if (!currentIsActive()) {
                    cadence.reset()
                    return@withInfiniteAnimationFrameNanos
                }

                val elapsedNs = cadence.elapsedNs(frameNanos, rate)
                if (elapsedNs == 0L) return@withInfiniteAnimationFrameNanos
                if (isFluidStyle && !preview && targetIntervalNs != null) {
                    // Average presented intervals over two seconds. A single slow
                    // frame or a brief transition should not lower the budget.
                    sampleTime += elapsedNs
                    frames++
                    if (sampleTime >= 2_000_000_000L) {
                        val mean = sampleTime / frames
                        val scale = loadScale.floatValue
                        healthyWindows = if (mean < targetIntervalNs * 1.10f) healthyWindows + 1 else 0
                        loadScale.floatValue = when {
                            mean > targetIntervalNs * 1.23f -> (scale - .16f).coerceAtLeast(.52f)
                            healthyWindows >= 4 -> (scale + .08f).coerceAtMost(1f)
                            else -> scale
                        }
                        frames = 0
                        sampleTime = 0L
                    }
                }

                val dtSec = (elapsedNs.coerceIn(0L, 90_000_000L)) / 1_000_000_000f

                val playing = currentIsPlaying
                val isFluidStyleNow = currentBackgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER
                val bands = if (isFluidStyleNow) {
                    if (preview) AudioVisualizer.peekTargetBands(playing) else AudioVisualizer.consumeFluidBassBands(playing)
                } else {
                    AudioVisualizer.peekTargetBands(playing)
                }
                val normScale = 1f / (1f - AudioVisualizer.RESTING_LEVEL).coerceAtLeast(0.01f)
                if (isFluidStyleNow) {
                    // Fast impulse, slower transport. Integrate with elapsed time so a
                    // dropped frame cannot produce an oversized displacement.
                    val pressure = computeFluidBassTarget(bands, playing, AudioVisualizer.RESTING_LEVEL,
                        fluidBassFloorState.floatValue)
                    val drive = 1f - exp(-3.2f * pressure)
                    val tau = if (drive > momentum) 0.045f else 0.31f
                    momentum += (drive - momentum) * (1f - exp(-dtSec / tau))
                    displacement.floatValue += (momentum - displacement.floatValue) * (1f - exp(-dtSec / 0.095f))
                    val mid = if (playing) ((bands[2] - AudioVisualizer.RESTING_LEVEL) *
                        normScale).coerceIn(0f, 1f) else 0f
                    mids.floatValue += (mid - mids.floatValue) * (1f - exp(-dtSec / .22f))
                    val high = ((bands[3] * 0.35f + bands[4] * 0.65f - AudioVisualizer.RESTING_LEVEL) *
                        normScale).coerceIn(0f, 1f)
                    val target = if (playing) high else 0f
                    treble.floatValue += (target - treble.floatValue) * (1f - exp(-dtSec / 0.18f))
                }
                val weightedRaw = (
                    (bands[0] * 0.25f + bands[1] * 0.25f + bands[2] * 0.30f + bands[3] * 0.14f + bands[4] * 0.06f - AudioVisualizer.RESTING_LEVEL) *
                        normScale
                    ).coerceIn(0f, 1f)
                val paceRaw = if (playing) AudioVisualizer.currentPaceFactor().coerceIn(0f, 1f) else 0f
                val baseEnergyTarget = if (playing) (weightedRaw * 0.62f + paceRaw * 0.38f).coerceIn(0f, 1f) else 0f

                if (settleToHome) {
                    val prevEnergy = energyState.floatValue
                    val energyAlpha = 1f - exp(-dtSec / 0.18f)
                    var nextEnergy = (prevEnergy + energyAlpha * (baseEnergyTarget - prevEnergy)).coerceIn(0f, 1f)
                    if (!playing && nextEnergy < 0.002f) nextEnergy = 0f
                    if (nextEnergy != prevEnergy) energyState.floatValue = nextEnergy

                    if (isFluidStyleNow) {
                        val step = stepFluidMotion(
                            dtSec = dtSec,
                            isPlaying = playing,
                            currentSpeed = fluidSpeedState.floatValue,
                            currentBass = fluidBassState.floatValue,
                            bands = bands,
                            flowBlend = 0f,
                            currentBassFloor = fluidBassFloorState.floatValue
                        )
                        fluidSpeedState.floatValue = step.nextSpeed
                        fluidBassState.floatValue = step.nextBass
                        fluidBassFloorState.floatValue = step.nextBassFloor
                    }

                    flowProgress = (flowProgress - dtSec / SETTLE_TO_HOME_DURATION_SEC).coerceAtLeast(0f)
                    val blend = flowProgress * flowProgress * (3f - 2f * flowProgress)
                    flowBlendState.floatValue = blend
                    var nextPhase = phaseState.floatValue + dtSec * (if (isFluidStyleNow) 0.16f else 0.32f) * blend
                    if (nextPhase > 1256.637f) nextPhase -= 1256.637f
                    phaseState.floatValue = nextPhase
                    if (flowProgress <= 0f) {
                        settleToHome = false
                        phaseState.floatValue = 0f
                        holdRemainingSec = COVER_ALIGNED_HOLD_SEC
                    }
                } else if (isFluidStyleNow) {
                    if (playing && holdRemainingSec > 0f) {
                        holdRemainingSec = (holdRemainingSec - dtSec).coerceAtLeast(0f)
                        if (flowBlendState.floatValue != 0f) flowBlendState.floatValue = 0f
                        if (phaseState.floatValue != 0f) phaseState.floatValue = 0f
                        flowProgress = 0f
                    } else if (playing) {
                        flowProgress = (flowProgress + dtSec / FLOW_RAMP_DURATION_SEC).coerceAtMost(1f)
                        val blend = flowProgress * flowProgress * (3f - 2f * flowProgress)
                        if (flowBlendState.floatValue != blend) flowBlendState.floatValue = blend
                    } else if (flowProgress <= 0.001f && holdRemainingSec > 0.15f) {
                        holdRemainingSec = (holdRemainingSec - dtSec).coerceAtLeast(0.15f)
                    }

                    val step = stepFluidMotion(
                        dtSec = dtSec,
                        isPlaying = playing,
                        currentSpeed = fluidSpeedState.floatValue,
                        currentBass = fluidBassState.floatValue,
                        bands = bands,
                        flowBlend = flowBlendState.floatValue,
                        currentBassFloor = fluidBassFloorState.floatValue
                    )
                    fluidSpeedState.floatValue = step.nextSpeed
                    fluidBassState.floatValue = step.nextBass
                    fluidBassFloorState.floatValue = step.nextBassFloor

                    val fluidEnergyTarget = if (playing) max(baseEnergyTarget, step.nextBass * 0.92f) else 0f
                    val prevEnergy = energyState.floatValue
                    val energyTau = when {
                        !playing -> FLUID_PAUSE_COAST_TAU_SEC
                        fluidEnergyTarget > prevEnergy -> 0.08f
                        else -> 0.35f
                    }
                    val energyAlpha = 1f - exp(-dtSec / energyTau)
                    var nextEnergy = (prevEnergy + energyAlpha * (fluidEnergyTarget - prevEnergy)).coerceIn(0f, 1f)
                    if (!playing && nextEnergy < 0.002f) nextEnergy = 0f
                    if (nextEnergy != prevEnergy) energyState.floatValue = nextEnergy

                    if (step.phaseDelta > 0f) {
                        var nextPhase = phaseState.floatValue + dtSec * FLUID_BASE_FLOW_SPEED * step.nextSpeed * flowBlendState.floatValue
                        if (nextPhase >= 32f) nextPhase -= 32f
                        phaseState.floatValue = nextPhase
                    }
                } else {
                    val prevEnergy = energyState.floatValue
                    val energyTau = when {
                        !playing -> 0.18f
                        baseEnergyTarget > prevEnergy -> 0.95f
                        else -> 1.65f
                    }
                    val energyAlpha = 1f - exp(-dtSec / energyTau)
                    var nextEnergy = (prevEnergy + energyAlpha * (baseEnergyTarget - prevEnergy)).coerceIn(0f, 1f)
                    if (!playing && nextEnergy < 0.002f) nextEnergy = 0f
                    if (nextEnergy != prevEnergy) {
                        energyState.floatValue = nextEnergy
                    }

                    if (playing) {
                        if (holdRemainingSec > 0f) {
                            holdRemainingSec = (holdRemainingSec - dtSec).coerceAtLeast(0f)
                            if (flowBlendState.floatValue != 0f) flowBlendState.floatValue = 0f
                            if (phaseState.floatValue != 0f) phaseState.floatValue = 0f
                            flowProgress = 0f
                        } else {
                            flowProgress = (flowProgress + dtSec / FLOW_RAMP_DURATION_SEC).coerceAtMost(1f)
                            val blend = flowProgress * flowProgress * (3f - 2f * flowProgress)
                            if (flowBlendState.floatValue != blend) flowBlendState.floatValue = blend

                            val speedMultiplier = 1f + nextEnergy * 0.55f
                            var nextPhase = phaseState.floatValue +
                                dtSec * motionSpeedState.value * 0.66f * speedMultiplier * blend
                            if (nextPhase > 1256.637f) nextPhase -= 1256.637f
                            phaseState.floatValue = nextPhase
                        }
                    } else {
                        if (flowProgress <= 0.001f && holdRemainingSec > 0.15f) {
                            holdRemainingSec = (holdRemainingSec - dtSec).coerceAtLeast(0.15f)
                        }
                        val speed = motionSpeedState.value
                        val blend = flowBlendState.floatValue
                        if (speed > 0.001f && blend > 0.001f) {
                            var nextPhase = phaseState.floatValue + dtSec * speed * 0.66f * blend
                            if (nextPhase > 1256.637f) nextPhase -= 1256.637f
                            phaseState.floatValue = nextPhase
                        }
                    }
                }
            }
        }
    }

    return remember(phaseState, vibrancyState, energyState, flowBlendState, fluidBassState) {
        LiquidMeshMotionState(
            phaseState = phaseState,
            vibrancyState = vibrancyState,
            energyState = energyState,
            flowBlendState = flowBlendState,
            bassState = displacement,
            midsState = mids,
            trebleState = treble,
            loadScale = loadScale,
        )
    }
}

@Composable
fun LiquidMeshBackground(
    color1: Color?,
    color2: Color?,
    color3: Color?,
    isPlaying: Boolean,
    isDark: Boolean,
    isActiveProvider: () -> Boolean = { true },
    color4: Color? = null,
    meshColors: List<Color> = emptyList(),
    fluidAccents: List<Color> = emptyList(),
    resetKey: Any? = null,
    patternSeedKey: Any? = resetKey,
    reversePour: Boolean = false,
    preview: Boolean = false,
    motionState: LiquidMeshMotionState? = null,
    inkFrameRate: InkFrameRate = InkFrameRate.FPS_60,
    inkQuality: InkQuality = InkQuality.HIGH,
    intensityProvider: () -> Float = { 1f },
    lyricsProgressProvider: () -> Float = { 0f },
    backgroundStyle: PlayerBackgroundStyle = PlayerBackgroundStyle.SILK,
    modifier: Modifier = Modifier
) {
    val fallbackPrimary = MaterialTheme.colorScheme.surfaceVariant
    val fallbackSecondary = MaterialTheme.colorScheme.secondaryContainer
    val fallbackTertiary = MaterialTheme.colorScheme.primaryContainer
    val baseColor = if (isDark) Color(0xFF0E0E13) else Color(0xFFF3F4F8)

    val isFluidStyle = backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER
    val normalizeZone: (Color) -> Color = { raw ->
        if (isFluidStyle) enhanceFluidMeshColor(raw, baseColor, isDark)
        else normalizeDominantMeshColor(raw, baseColor, isDark)
    }

    val cTL = normalizeZone(meshColors.getOrNull(0) ?: color1 ?: fallbackPrimary)
    val cTR = normalizeZone(meshColors.getOrNull(2) ?: color2 ?: color1 ?: fallbackSecondary)
    val cBL = normalizeZone(meshColors.getOrNull(6) ?: color3 ?: color2 ?: fallbackTertiary)
    val cBR = normalizeZone(meshColors.getOrNull(8) ?: color4 ?: color3 ?: color1 ?: fallbackSecondary)

    val baseGrid = listOf(
        cTL,
        normalizeZone(meshColors.getOrNull(1) ?: lerp(cTL, cTR, 0.5f)),
        cTR,
        normalizeZone(meshColors.getOrNull(3) ?: lerp(cTL, cBL, 0.5f)),
        normalizeZone(
            meshColors.getOrNull(4) ?: lerp(lerp(cTL, cTR, 0.5f), lerp(cBL, cBR, 0.5f), 0.5f)
        ),
        normalizeZone(meshColors.getOrNull(5) ?: lerp(cTR, cBR, 0.5f)),
        cBL,
        normalizeZone(meshColors.getOrNull(7) ?: lerp(cBL, cBR, 0.5f)),
        cBR,
    )

    val rawGrid = if (isFluidStyle && fluidAccents.isNotEmpty()) {
        buildFluidMeshGrid(
            baseGrid = baseGrid,
            fluidAccents = fluidAccents,
            baseColor = baseColor,
            isDark = isDark
        )
    } else {
        baseGrid
    }

    val inkFrame = if (isFluidStyle) rememberInkTransition(rawGrid, reversePour) else null
    val animatedGrid = inkFrame?.colors ?: rawGrid.map { target ->
        animateColorAsState(target, tween(750, easing = FastOutSlowInEasing)).value
    }

    val activeMotion = motionState ?: rememberLiquidMeshMotionState(
        isPlaying = isPlaying,
        isActiveProvider = isActiveProvider,
        resetKey = resetKey,
        preview = preview,
        inkFrameRate = inkFrameRate,
        backgroundStyle = backgroundStyle
    )

    // Keep material coordinates continuous across tracks. Palette transitions
    // change the incoming colours without resetting the velocity field.
    val inkSeed = remember { patternSeedKey?.hashCode() ?: Random.nextInt() }

    val palette = inkFrame?.palette ?: InkPalette(patternSeedKey, animatedGrid)

    LiquidMeshSurface(
        colors = animatedGrid,
        baseColor = baseColor,
        phaseProvider = { activeMotion.phase },
        vibrancyProvider = { activeMotion.vibrancy },
        energyProvider = { if (isFluidStyle) activeMotion.midsState.value else activeMotion.energy },
        flowBlendProvider = { activeMotion.flowBlend },
        intensityProvider = intensityProvider,
        lyricsProgressProvider = lyricsProgressProvider,
        inkSeed = inkSeed,
        inkQuality = inkQuality,
        palette = palette,
        trebleProvider = { activeMotion.trebleState.value },
        preview = preview,
        bassProvider = { if (isFluidStyle) activeMotion.bass else 0f },
        isDark = isDark,
        backgroundStyle = backgroundStyle,
        modifier = modifier
    )
}

private fun normalizeDominantMeshColor(color: Color, baseColor: Color, isDark: Boolean): Color {
    if (color.alpha < 0.05f) return baseColor
    val maxChannel = max(color.red, max(color.green, color.blue))
    val minChannel = min(color.red, min(color.green, color.blue))
    return if (isDark) {
        when {
            maxChannel < 0.06f -> lerp(color, Color(0xFF1E222D), 0.48f)
            minChannel > 0.88f -> lerp(color, Color(0xFF7B8598), 0.42f)
            else -> color
        }
    } else {
        when {
            maxChannel < 0.14f -> lerp(color, Color(0xFF7A8296), 0.48f)
            minChannel > 0.93f -> lerp(color, Color(0xFFD2D8E6), 0.30f)
            else -> color
        }
    }
}

private fun normalizeFluidAccentColor(color: Color, baseColor: Color, isDark: Boolean): Color {
    if (color.alpha < 0.05f) return baseColor
    val minChannel = min(color.red, min(color.green, color.blue))
    return if (isDark) {
        if (minChannel > 0.90f) lerp(color, Color(0xFF9EAAC2), 0.25f) else color
    } else {
        if (minChannel > 0.93f) lerp(color, Color(0xFFD2D8E6), 0.20f) else color
    }
}

internal fun fluidColorDistSq(a: Color, b: Color): Float {
    val dr = a.red - b.red
    val dg = a.green - b.green
    val db = a.blue - b.blue
    return dr * dr + dg * dg + db * db
}

internal fun buildFluidMeshGrid(
    baseGrid: List<Color>,
    fluidAccents: List<Color>,
    baseColor: Color,
    isDark: Boolean
): List<Color> {
    if (fluidAccents.isEmpty() || baseGrid.isEmpty()) return baseGrid
    val accents = fluidAccents.map {
        enhanceFluidMeshColor(normalizeFluidAccentColor(it, baseColor, isDark), baseColor, isDark)
    }
    val result = baseGrid.toMutableList()
    val candidateSlots = intArrayOf(4, 1, 6, 3, 8, 0, 2, 5, 7)
    val neutralSlots = candidateSlots.filter { slot ->
        slot < result.size && isNeutralOrDarkFluidSlot(result[slot])
    }

    val unrepresentedAccents = accents.filter { accent ->
        baseGrid.none { gridColor -> fluidColorDistSq(gridColor, accent) < 0.09f }
    }.sortedByDescending { accent ->
        val minDist = baseGrid.minOfOrNull { fluidColorDistSq(it, accent) } ?: 0f
        val maxCh = max(accent.red, max(accent.green, accent.blue))
        val minCh = min(accent.red, min(accent.green, accent.blue))
        val chroma = maxCh - minCh
        chroma * 0.7f + minDist * 0.6f
    }

    val placedInNeutral = mutableListOf<Color>()
    if (neutralSlots.isNotEmpty()) {
        val orderedForNeutral = unrepresentedAccents + accents.filter { it !in unrepresentedAccents }
        neutralSlots.take(accents.size.coerceAtMost(4)).forEachIndexed { idx, slot ->
            val chosen = orderedForNeutral[idx % orderedForNeutral.size]
            result[slot] = chosen
            placedInNeutral += chosen
        }
    }

    if (unrepresentedAccents.isNotEmpty()) {
        val focalSlots = intArrayOf(4, 3, 6, 1, 8).filter { slot ->
            slot < result.size && slot !in neutralSlots
        }
        val targetTotalSlots = if (unrepresentedAccents.size >= 2) 3 else 2
        val placedAccentSlots = placedInNeutral.count { placed ->
            unrepresentedAccents.any { fluidColorDistSq(it, placed) < 0.05f }
        }
        val missingDistinct = unrepresentedAccents.filter { acc ->
            placedInNeutral.none { fluidColorDistSq(it, acc) < 0.05f }
        }
        val slotsToInject = when {
            missingDistinct.isNotEmpty() -> maxOf(missingDistinct.size, targetTotalSlots - placedAccentSlots)
            neutralSlots.size < targetTotalSlots -> (targetTotalSlots - placedAccentSlots).coerceAtLeast(0)
            else -> 0
        }
        val injectionSource = if (missingDistinct.isNotEmpty()) missingDistinct else unrepresentedAccents
        focalSlots.take(slotsToInject).forEachIndexed { idx, slot ->
            result[slot] = injectionSource[idx % injectionSource.size]
        }
    }

    return result
}

private fun isNeutralOrDarkFluidSlot(color: Color): Boolean {
    val maxCh = max(color.red, max(color.green, color.blue))
    val minCh = min(color.red, min(color.green, color.blue))
    val chroma = maxCh - minCh
    return maxCh < 0.24f || chroma < 0.10f
}

private fun enhanceFluidMeshColor(color: Color, baseColor: Color, isDark: Boolean): Color {
    if (color.alpha < 0.05f) return baseColor
    val maxChannel = max(color.red, max(color.green, color.blue))
    val minChannel = min(color.red, min(color.green, color.blue))
    val bounded = if (isDark) {
        when {
            maxChannel < 0.05f -> lerp(color, Color(0xFF1A1E2B), 0.36f)
            minChannel > 0.94f -> lerp(color, Color(0xFFA8B3C8), 0.25f)
            else -> color
        }
    } else {
        when {
            maxChannel < 0.14f -> lerp(color, Color(0xFF7A8296), 0.42f)
            minChannel > 0.95f -> lerp(color, Color(0xFFD8DFED), 0.22f)
            else -> color
        }
    }
    val luma = bounded.red * 0.299f + bounded.green * 0.587f + bounded.blue * 0.114f
    val chroma = max(bounded.red, max(bounded.green, bounded.blue)) - min(bounded.red, min(bounded.green, bounded.blue))
    if (chroma < 0.03f) return bounded
    val satScale = if (isDark) 1.18f else 1.12f
    return Color(
        red = (luma + (bounded.red - luma) * satScale).coerceIn(0f, 1f),
        green = (luma + (bounded.green - luma) * satScale).coerceIn(0f, 1f),
        blue = (luma + (bounded.blue - luma) * satScale).coerceIn(0f, 1f),
        alpha = 1f
    )
}

@Composable
internal expect fun LiquidMeshSurface(
    colors: List<Color>,
    baseColor: Color,
    phaseProvider: () -> Float,
    vibrancyProvider: () -> Float,
    energyProvider: () -> Float,
    flowBlendProvider: () -> Float,
    intensityProvider: () -> Float,
    lyricsProgressProvider: () -> Float = { 0f },
    inkSeed: Int,
    inkQuality: InkQuality = InkQuality.HIGH,
    palette: InkPalette,
    bassProvider: () -> Float = { 0f },
    trebleProvider: () -> Float = { 0f },
    preview: Boolean = false,
    isDark: Boolean,
    backgroundStyle: PlayerBackgroundStyle = PlayerBackgroundStyle.SILK,
    modifier: Modifier = Modifier
)

@Composable
internal fun rememberFallbackGrainBrush(): ShaderBrush {
    return remember {
        val size = 64
        val bitmap = ImageBitmap(size, size)
        val canvas = ComposeCanvas(bitmap)
        val paint = androidx.compose.ui.graphics.Paint()
        var rng = 0x517CC1B7
        for (y in 0 until size) {
            for (x in 0 until size) {
                rng = rng xor (rng shl 13)
                rng = rng xor (rng ushr 17)
                rng = rng xor (rng shl 5)
                val u1 = (rng and 0xFF) / 255f
                val u2 = ((rng ushr 8) and 0xFF) / 255f
                val tri = (u1 + u2) - 1f
                val a = (abs(tri) * 0.08f).coerceIn(0f, 1f)
                paint.color = if (tri >= 0f) Color.White.copy(alpha = a) else Color.Black.copy(alpha = a)
                canvas.drawRect(
                    left = x.toFloat(),
                    top = y.toFloat(),
                    right = (x + 1).toFloat(),
                    bottom = (y + 1).toFloat(),
                    paint = paint
                )
            }
        }
        ShaderBrush(ImageShader(bitmap, TileMode.Repeated, TileMode.Repeated))
    }
}

// Position is a canvas translation, not part of the shader. Compare the packed
// stop color so sub-step alpha changes reuse the brush without extra rounding.
internal class SilkSpot(private val color: Color) {
    private var lastTint = Color.Unspecified
    private var lastRadius = 0f
    private lateinit var brush: Brush

    fun brushFor(radius: Float, alpha: Float): Brush {
        val tint = color.copy(alpha = alpha)
        if (tint != lastTint || radius != lastRadius) {
            brush = Brush.radialGradient(
                colors = listOf(tint, Color.Transparent),
                center = Offset.Zero,
                radius = radius
            )
            lastTint = tint
            lastRadius = radius
        }
        return brush
    }

    fun draw(scope: DrawScope, center: Offset, radius: Float, alpha: Float) {
        val gradient = brushFor(radius, alpha)
        scope.translate(center.x, center.y) {
            drawCircle(gradient, radius = radius, center = Offset.Zero)
        }
    }
}

internal fun silkSpots(colors: List<Color>, quality: InkQuality): Array<SilkSpot?> =
    Array(min(colors.size, 9)) { i ->
        // Preserve the corners and centre on the reduced Silk mesh.
        when {
            quality == InkQuality.ECONOMY && i % 2 == 1 -> null
            quality == InkQuality.BALANCED && (i == 1 || i == 7) -> null
            else -> SilkSpot(colors[i])
        }
    }

internal fun silkCenter(index: Int, w: Float, h: Float, phase: Float, motionBlend: Float): Offset {
    fun blend(a: Float, b: Float) = a + (b - a) * motionBlend

    return when (index) {
        0 -> Offset(
            w * blend(0.14f, 0.14f + 0.34f * (1f - cos(phase * 0.72f)) + 0.08f * sin(phase * 1.13f)),
            h * blend(0.13f, 0.13f + 0.24f * (1f - cos(phase * 0.58f)) + 0.12f * sin(phase * 0.44f))
        )
        1 -> Offset(
            w * blend(0.50f, 0.50f + 0.32f * sin(phase * 0.65f)),
            h * blend(0.12f, 0.12f + 0.26f * (1f - cos(phase * 0.53f)))
        )
        2 -> Offset(
            w * blend(0.86f, 0.86f - 0.34f * (1f - cos(phase * 0.69f)) - 0.08f * sin(phase * 1.07f)),
            h * blend(0.13f, 0.13f + 0.24f * (1f - cos(phase * 0.55f)) + 0.10f * sin(phase * 0.41f))
        )
        3 -> Offset(
            w * blend(0.11f, 0.11f + 0.36f * (1f - cos(phase * 0.61f))),
            h * blend(0.37f, 0.37f + 0.24f * sin(phase * 0.52f))
        )
        4 -> Offset(
            w * blend(0.50f, 0.50f + 0.32f * sin(phase * 0.76f)),
            h * blend(0.37f, 0.37f - 0.22f * sin(phase * 0.63f) + 0.14f * (1f - cos(phase * 0.49f)))
        )
        5 -> Offset(
            w * blend(0.89f, 0.89f - 0.36f * (1f - cos(phase * 0.66f))),
            h * blend(0.37f, 0.37f + 0.26f * sin(phase * 0.48f))
        )
        6 -> Offset(
            w * blend(0.14f, 0.14f + 0.34f * (1f - cos(phase * 0.63f)) + 0.08f * sin(phase * 0.95f)),
            h * blend(0.67f, 0.67f - 0.24f * (1f - cos(phase * 0.57f)) + 0.10f * sin(phase * 0.43f))
        )
        7 -> Offset(
            w * blend(0.50f, 0.50f + 0.30f * sin(phase * 0.68f)),
            h * blend(0.69f, 0.69f - 0.25f * (1f - cos(phase * 0.54f)))
        )
        8 -> Offset(
            w * blend(0.86f, 0.86f - 0.34f * (1f - cos(phase * 0.67f)) - 0.08f * sin(phase * 0.91f)),
            h * blend(0.67f, 0.67f - 0.24f * (1f - cos(phase * 0.51f)) - 0.10f * sin(phase * 0.46f))
        )
        else -> error("Invalid Silk zone: $index")
    }
}

@Composable
internal fun LiquidMeshFallbackCanvas(
    colors: List<Color>,
    baseColor: Color,
    phaseProvider: () -> Float,
    vibrancyProvider: () -> Float,
    energyProvider: () -> Float,
    flowBlendProvider: () -> Float,
    intensityProvider: () -> Float,
    lyricsProgressProvider: () -> Float = { 0f },
    inkSeed: Int,
    inkQuality: InkQuality = InkQuality.HIGH,
    palette: InkPalette,
    trebleProvider: () -> Float = { 0f },
    bassProvider: () -> Float = { 0f },
    preview: Boolean,
    isDark: Boolean,
    backgroundStyle: PlayerBackgroundStyle = PlayerBackgroundStyle.SILK,
    modifier: Modifier = Modifier
) {
    if (backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) {
        InkFallback(colors, palette, baseColor, phaseProvider, bassProvider, energyProvider,
            trebleProvider, intensityProvider, inkSeed, inkQuality, preview, modifier)
        return
    }
    val spots = remember(colors, inkQuality) { silkSpots(colors, inkQuality) }
    val shade = remember(isDark) {
        Brush.verticalGradient(
            colors = if (isDark) {
                listOf(
                    Color.Transparent,
                    Color(0xFF0E0E13).copy(alpha = 0.14f),
                    Color(0xFF0E0E13).copy(alpha = 0.42f)
                )
            } else {
                listOf(
                    Color(0xFFF3F4F8).copy(alpha = 0.08f),
                    Color(0xFFF3F4F8).copy(alpha = 0.16f),
                    Color(0xFFF3F4F8).copy(alpha = 0.38f)
                )
            }
        )
    }
    Canvas(modifier = modifier.fillMaxSize()) {
        val phase = phaseProvider()
        val vibrancy = vibrancyProvider()
        val energy = energyProvider()
        val fb = flowBlendProvider().coerceIn(0f, 1f)
        val intensity = intensityProvider().coerceIn(0.45f, 1.15f)

        val liveScale = (0.86f + 0.14f * vibrancy + 0.08f * energy * fb) * intensity
        val blobAlpha = (if (isDark) 0.54f else 0.44f) * liveScale.coerceAtMost(1.06f)
        drawRect(baseColor)

        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        val radiusBase = max(w, h) * (0.44f + 0.10f * fb)

        for (i in spots.indices) {
            val spot = spots[i] ?: continue
            spot.draw(this, silkCenter(i, w, h, phase, fb), radiusBase, blobAlpha)
        }
        drawRect(brush = shade)
    }
}

internal class InkPalette(val key: Any?, val previous: List<Color>)

private class InkFrame(val colors: List<Color>, val palette: InkPalette)

@Composable
private fun rememberInkTransition(target: List<Color>, reverse: Boolean): InkFrame {
    var frame by remember { mutableStateOf(InkFrame(target, InkPalette(0, target))) }
    LaunchedEffect(target, reverse) {
        val start = frame
        if (start.colors == target && start.palette.previous == target) return@LaunchedEffect
        // Ignore transient cover placeholders and tracks skipped in quick succession.
        kotlinx.coroutines.delay(180)
        // Reset the transported mask only when its two endpoints are identical.
        // On interruption keep the mask and resume both ramps from the visible mix.
        val key = if (start.colors == start.palette.previous) Any() else start.palette.key
        val duration = 1200
        val stagger = 220
        val lag = 480
        val total = duration + 2 * stagger + lag
        val clock = Animatable(0f)
        clock.animateTo(total.toFloat(), tween(total, easing = LinearEasing)) {
            val elapsed = value
            fun ramp(from: List<Color>, delay: Int) = List(target.size) { i ->
                val column = if (reverse) i % 3 else 2 - i % 3
                val fraction = ((elapsed - delay - column * stagger) / duration).coerceIn(0f, 1f)
                when (fraction) {
                    0f -> from[i]
                    1f -> target[i]
                    else -> lerp(from[i], target[i], FastOutSlowInEasing.transform(fraction))
                }
            }
            frame = InkFrame(ramp(start.colors, 0), InkPalette(key, ramp(start.palette.previous, lag)))
        }
    }
    return frame
}

internal class InkScene(val budget: () -> Float, val opaqueBounds: () -> androidx.compose.ui.geometry.Rect?)
internal val LocalInkScene = androidx.compose.runtime.compositionLocalOf<InkScene?> { null }

internal data class InkLimits(
    val visible: Boolean = true,
    val scale: Float = 1f,
    val capFrames: Boolean = false
) {
    // A previous fixed-rate sampling window must not limit display-synced rendering.
    fun renderScale(rate: InkFrameRate, loadScale: Float): Float =
        if (rate == InkFrameRate.DISPLAY) scale else minOf(scale, loadScale)

    fun frameRate(selected: InkFrameRate, reduceForScene: Boolean = false): InkFrameRate =
        if (capFrames || (reduceForScene && selected != InkFrameRate.DISPLAY)) InkFrameRate.FPS_30
        else selected
}

internal val LocalInkLimits = androidx.compose.runtime.compositionLocalOf { InkLimits() }
internal val LocalDisplayDecor = androidx.compose.runtime.compositionLocalOf { false }

@Composable
internal expect fun rememberInkLimits(): InkLimits
internal expect fun isOpaqueInkCover(image: ImageBitmap): Boolean
