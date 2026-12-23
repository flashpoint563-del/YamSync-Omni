package io.github.audiz.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.rotate
import androidx.compose.ui.graphics.withSave
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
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
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

// Atlas columns are crystal patterns; rows progress from distant charcoal to soft foreground snow.
private const val PATTERNS = 12
private enum class SnowDetail(val counts: IntArray, val dust: Int, val flashes: Int) {
    LOW(intArrayOf(10, 9, 8, 6, 1, 1), 12, 1),
    MEDIUM(intArrayOf(14, 13, 11, 9, 2, 1), 24, 2),
    HIGH(intArrayOf(20, 18, 15, 12, 3, 1), 40, 3)
}

// Smaller cached tiles soften the outer planes through bilinear sampling.
private class SnowPlane(atlas: ImageBitmap, layer: Int, tile: Int, resolution: Int) {
    private val side = minOf(tile, resolution)
    val size = IntSize(side, side)
    val image = if (side == tile) atlas else ImageBitmap(side * PATTERNS, side).also {
        androidx.compose.ui.graphics.Canvas(it).drawImageRect(
            atlas, IntOffset(0, layer * tile), IntSize(tile * PATTERNS, tile),
            IntOffset.Zero, IntSize(it.width, it.height), Paint()
        )
    }
    private val top = if (side == tile) layer * tile else 0
    fun source(pattern: Int) = IntOffset(pattern * side, top)
}

private class SnowDust(count: Int, density: Float) {
    var clock = 0f
    private val seeds = FloatArray(count * 2) { Random.nextFloat() }
    private val fallScale = FloatArray(count) { 1f + seeds[it * 2] }
    val points = FloatArray(seeds.size)
    val paint = Paint().apply {
        color = Color.White.copy(alpha = .21f)
        strokeWidth = density
    }

    fun update(time: Float, width: Float, height: Float, density: Float) {
        val drift = sin(time * .45f) * 7f * density
        val reverseDrift = drift * -.6f
        val fall = time * 9f * density
        for (i in points.indices step 2) {
            points[i] = (seeds[i] * width + width + (if (i % 4 == 0) drift else reverseDrift)) % width
            points[i + 1] = (seeds[i + 1] * height + fall * fallScale[i / 2]) % height
        }
    }
}

private class Glint(private val candidates: List<SnowCrystal>) {
    private var target = candidates.random()
    private var age = -Random.nextFloat() * 2f
    private var duration = .65f

    fun advance(dt: Float) {
        age += dt
        if (age < 0f) return
        if (age >= duration) {
            target.highlight = 0f
            target = candidates.random()
            age = -(.65f + Random.nextFloat() * 2f)
            duration = .4f + Random.nextFloat() * .5f
        } else {
            val pulse = sin(PI * age / duration).toFloat()
            target.highlight = pulse * pulse * (1f - target.opacity)
        }
    }
}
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

private class SnowCrystal(val layer: Int, pattern: Int, val plane: SnowPlane, density: Float) {
    var x = Random.nextFloat()
    var y = Random.nextFloat()
    var angle = Random.nextFloat() * 360f
    val spin = Random.nextFloat() * 30f - 15f
    val phase = Random.nextFloat() * 6.28f
    val fall = 16f + layer * 10f + Random.nextFloat() * 10f
    val pass = if (layer == radiiDp.lastIndex) ForegroundPass() else null
    val opacity = when (layer) {
        4 -> 0.35f + Random.nextFloat() * 0.10f
        5 -> 0.20f + Random.nextFloat() * 0.10f
        else -> 0.60f + 0.035f * layer
    }
    val diameter = (2f * radiiDp[layer] * (1f + Random.nextFloat() * 0.18f) * density)
        .roundToInt().coerceAtLeast(1)
    val windScale = 95f + 25f * layer
    val radius = diameter * .5f
    // A rotated square always fits inside its circumcircle.
    val extent = radius * 1.414214f
    var highlight = 0f
    val source = plane.source(pattern)
    val spriteSize = IntSize(diameter, diameter)
}

@Composable
internal fun PlayerSnowBackground(
    change: TrackChange?,
    frameRate: InkFrameRate,
    quality: InkQuality,
    modifier: Modifier = Modifier,
    isActiveProvider: () -> Boolean
) {
    val atlas = imageResource(Res.drawable.snow_crystals)
    val tile = atlas.width / PATTERNS
    if (tile == 0) return
    val density = LocalDensity.current.density
    val detail = when (quality) {
        InkQuality.ECONOMY -> SnowDetail.LOW
        InkQuality.BALANCED -> SnowDetail.MEDIUM
        InkQuality.HIGH -> SnowDetail.HIGH
    }
    val planes = remember(atlas, tile) {
        intArrayOf(8, 16, tile, tile, 22, 12).mapIndexed { layer, side ->
            SnowPlane(atlas, layer, tile, side)
        }
    }
    val dust = remember(detail, density) { SnowDust(detail.dust, density) }
    val crystals = remember(density, planes, detail) {
        val layerCounts = detail.counts
        buildList {
            for (layer in layerCounts.indices) {
                val first = Random.nextInt(PATTERNS)
                repeat(layerCounts[layer]) { index ->
                    val pattern = if (layer >= 4) foregroundPatterns[(first + index) % foregroundPatterns.size]
                        else (first + index) % PATTERNS
                    add(SnowCrystal(layer, pattern, planes[layer], density))
                }
            }
        }
    }
    val glints = remember(crystals, detail) {
        val middle = crystals.filter { it.layer in 2..3 }
        List(detail.flashes) { slot ->
            Glint(middle.filterIndexed { index, _ -> index % detail.flashes == slot })
        }
    }
    val rate by rememberUpdatedState(frameRate)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    var frame by remember { mutableIntStateOf(0) }
    val spritePaint = remember { Paint().apply { filterQuality = FilterQuality.Low } }
    val latestChange by rememberUpdatedState(change)
    val isActive by rememberUpdatedState(isActiveProvider)

    LaunchedEffect(lifecycle, bounds, crystals, dust) {
        if (lifecycle != Lifecycle.State.RESUMED || bounds.width <= 0 || bounds.height <= 0) return@LaunchedEffect
        val width = bounds.width.toFloat()
        val height = bounds.height.toFloat()
        var observed = latestChange
        var gustAge = 2f
        var direction = 0f
        val cadence = BackgroundCadence()
        fun advance(now: Long) {
            if (!isActive()) return
            val elapsedNs = cadence.elapsedNs(now, rate)
            if (elapsedNs == 0L) return
            val dt = (elapsedNs / 1e9f).coerceAtMost(0.08f)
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
            dust.clock += dt
            dust.update(dust.clock, width, height, density)
            for (glint in glints) glint.advance(dt)
            gustAge += dt
            val t = (gustAge / 1.15f).coerceAtMost(1f)
            val gust = direction * sin(t * PI).toFloat() * (1f - 0.45f * t)
            val swayPhase = dust.clock * .7f
            val spinWind = gust * 32f
            for (crystal in crystals) {
                val pass = crystal.pass
                if (pass != null) {
                    pass.advance(crystal, dt, gust, (width + crystal.diameter) / density)
                    continue
                }
                val sway = sin(swayPhase + crystal.phase) * 5f
                val wind = gust * crystal.windScale
                val diameter = crystal.diameter
                crystal.x = (1f + crystal.x + (sway + wind) * dt * density / (width + diameter)) % 1f
                crystal.y = (crystal.y + crystal.fall * dt * density / (height + diameter)) % 1f
                crystal.angle = (crystal.angle + (crystal.spin + spinWind) * dt) % 360f
            }
            frame++
        }

        // Keep the particle field and wind, but never integrate time spent off screen.
        while (true) {
            if (!isActive()) {
                cadence.reset()
                snapshotFlow { isActive() }.first { it }
                observed = latestChange
            }
            withFrameNanos(::advance)
        }
    }

    Canvas(modifier.graphicsLayer().onSizeChanged { bounds = it }) {
        frame
        val width = size.width
        val height = size.height
        drawIntoCanvas { canvas ->
            canvas.drawRawPoints(PointMode.Points, dust.points, dust.paint)
            for (crystal in crystals) {
                if ((crystal.pass?.elapsed ?: 0f) < 0f) continue
                val diameter = crystal.diameter
                val left = (crystal.x * (width + diameter) - diameter).roundToInt()
                val top = (crystal.y * (height + diameter) - diameter).roundToInt()
                val cx = left + crystal.radius
                val cy = top + crystal.radius
                val extent = crystal.extent
                if (cx < -extent || cx > width + extent || cy < -extent || cy > height + extent) continue
                spritePaint.alpha = crystal.opacity + crystal.highlight
                canvas.withSave {
                    canvas.rotate(crystal.angle, cx, cy)
                    canvas.drawImageRect(
                        crystal.plane.image, crystal.source, crystal.plane.size,
                        IntOffset(left, top), crystal.spriteSize, spritePaint
                    )
                }
            }
        }
    }
}
