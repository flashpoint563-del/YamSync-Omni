package io.github.audiz.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import org.jetbrains.compose.resources.imageResource
import yandexmusicdownloader.shared.generated.resources.Res
import yandexmusicdownloader.shared.generated.resources.snow_crystals
import kotlin.math.roundToInt
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.audiz.TrackPlaySource
import io.github.audiz.player.TrackChange
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

// Atlas columns are crystal patterns; rows progress from distant charcoal to soft foreground snow.
private const val PATTERNS = 12
private val layerCounts = intArrayOf(20, 18, 15, 12, 3, 1)
private val radiiDp = floatArrayOf(2.4f, 3.3f, 4.5f, 6f, 14.6f, 31.25f)

private val foregroundPatterns = intArrayOf(2, 4, 7, 9, 11)

// Negative elapsed time is the quiet interval between passes. Only an active pass catches wind.
private class ForegroundPass {
    var elapsed = -Random.nextDouble(4.0, 9.0).toFloat()
        private set
    private var duration = 0f
    private var side = 1f
    private var startX = 0f
    private var startY = 0f
    private var arc = 0f
    private var drift = 0f

    fun advance(crystal: SnowCrystal, dt: Float, gust: Float, width: Float) {
        val wasWaiting = elapsed < 0f
        elapsed += dt
        if (elapsed < 0f) return
        if (wasWaiting) {
            duration = 2f + Random.nextFloat()
            side = if (Random.nextBoolean()) 1f else -1f
            val sideEntry = Random.nextBoolean()
            startX = if (sideEntry) 0f else 0.06f + Random.nextFloat() * 0.16f
            if (side < 0f) startX = 1f - startX
            startY = if (sideEntry) 0.08f + Random.nextFloat() * 0.30f else 0f
            arc = 0.06f + Random.nextFloat() * 0.15f
            drift = 0f
        }
        if (elapsed >= duration) {
            elapsed = -Random.nextDouble(4.0, 9.0).toFloat()
            return
        }
        val progress = elapsed / duration
        drift += gust * dt * 340f / width
        crystal.x = startX + side * arc * sin(progress * PI).toFloat() + drift
        crystal.y = startY + (1f - startY) * progress
        crystal.angle += (crystal.spin + gust * 48f) * dt
    }
}

private class SnowCrystal(val layer: Int, pattern: Int, tile: Int, density: Float) {
    var x = Random.nextFloat()
    var y = Random.nextFloat()
    var angle = Random.nextFloat() * 360f
    val spin = Random.nextFloat() * 30f - 15f
    val phase = Random.nextFloat() * 6.28f
    val fall = 16f + layer * 10f + Random.nextFloat() * 10f
    val pass = if (layer == layerCounts.lastIndex) ForegroundPass() else null
    val opacity = when (layer) {
        4 -> 0.35f + Random.nextFloat() * 0.10f
        5 -> 0.20f + Random.nextFloat() * 0.10f
        else -> 0.60f + 0.035f * layer
    }
    val diameter = (2f * radiiDp[layer] * (1f + Random.nextFloat() * 0.18f) * density)
        .roundToInt().coerceAtLeast(1)
    val source = IntOffset(pattern * tile, layer * tile)
    val spriteSize = IntSize(diameter, diameter)
}

@Composable
internal fun PlayerSnowBackground(change: TrackChange?, modifier: Modifier = Modifier) {
    val atlas = imageResource(Res.drawable.snow_crystals)
    val tile = atlas.width / PATTERNS
    if (tile == 0) return
    val density = LocalDensity.current.density
    val sourceSize = IntSize(tile, tile)
    val crystals = remember(density, tile) {
        buildList {
            for (layer in layerCounts.indices) {
                val first = Random.nextInt(PATTERNS)
                repeat(layerCounts[layer]) { index ->
                    val pattern = if (layer >= 4) foregroundPatterns[(first + index) % foregroundPatterns.size]
                        else (first + index) % PATTERNS
                    add(SnowCrystal(layer, pattern, tile, density))
                }
            }
        }
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    var frame by remember { mutableIntStateOf(0) }
    val latestChange by rememberUpdatedState(change)

    LaunchedEffect(lifecycle, bounds, density) {
        if (lifecycle != Lifecycle.State.RESUMED || bounds.width <= 0 || bounds.height <= 0) return@LaunchedEffect
        var observed = latestChange
        var gustAge = 2f
        var direction = 0f
        var clock = 0f
        var last = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            val seconds = (now - last) / 1e9f
            if (seconds < 0.029f) return@withFrameNanos
            last = now
            val dt = seconds.coerceAtMost(0.08f)
            val selected = latestChange
            if (selected != observed) {
                direction = when (selected?.source) {
                    TrackPlaySource.NEXT -> -1f
                    TrackPlaySource.PREV -> 1f
                    else -> 0f
                }
                gustAge = 0f
                observed = selected
            }
            clock += dt
            gustAge += dt
            val t = (gustAge / 1.15f).coerceAtMost(1f)
            val gust = direction * sin(t * PI).toFloat() * (1f - 0.45f * t)
            for (crystal in crystals) {
                val pass = crystal.pass
                if (pass != null) {
                    pass.advance(crystal, dt, gust, (bounds.width + crystal.diameter) / density)
                    continue
                }
                val sway = sin(clock * 0.7f + crystal.phase) * 5f
                val wind = gust * (95f + 25f * crystal.layer)
                val diameter = crystal.diameter
                crystal.x = (1f + crystal.x + (sway + wind) * dt * density / (bounds.width + diameter)) % 1f
                crystal.y = (crystal.y + crystal.fall * dt * density / (bounds.height + diameter)) % 1f
                crystal.angle = (crystal.angle + (crystal.spin + gust * 32f) * dt) % 360f
            }
            frame++
        }
    }

    Canvas(modifier.graphicsLayer().onSizeChanged { bounds = it }) {
        frame
        for (crystal in crystals) {
            if ((crystal.pass?.elapsed ?: 0f) < 0f) continue
            val diameter = crystal.diameter
            val left = (crystal.x * (size.width + diameter) - diameter).roundToInt()
            val top = (crystal.y * (size.height + diameter) - diameter).roundToInt()
            rotate(crystal.angle, Offset(left + diameter * 0.5f, top + diameter * 0.5f)) {
                drawImage(
                    image = atlas,
                    srcOffset = crystal.source,
                    srcSize = sourceSize,
                    dstOffset = IntOffset(left, top),
                    dstSize = crystal.spriteSize,
                    alpha = crystal.opacity
                )
            }
        }
    }
}
