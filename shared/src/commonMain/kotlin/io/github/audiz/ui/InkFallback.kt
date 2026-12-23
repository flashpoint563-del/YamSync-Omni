package io.github.audiz.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.VertexMode
import androidx.compose.ui.graphics.Vertices
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reduced mesh for platforms without Android RuntimeShader. */
@Composable
internal fun InkFallback(
    colors: List<Color>,
    palette: InkPalette,
    base: Color,
    phaseProvider: () -> Float,
    bassProvider: () -> Float,
    energyProvider: () -> Float,
    trebleProvider: () -> Float,
    intensityProvider: () -> Float,
    seed: Int,
    quality: InkQuality,
    preview: Boolean,
    modifier: Modifier
) {
    val mesh = remember(seed, preview, quality) {
        if (preview) InkGrid(quality.meshWidth * 2 / 3, quality.meshWidth * 10 / 9, seed) else InkGrid(quality.meshWidth, quality.meshWidth * 2, seed)
    }
    val phase by rememberUpdatedState(phaseProvider)
    val bass by rememberUpdatedState(bassProvider)
    val energy by rememberUpdatedState(energyProvider)
    val history by rememberUpdatedState(palette)
    LaunchedEffect(mesh) {
        mesh.fluid.palette(history.key)
        var previous = phase()
        snapshotFlow { phase() }.collect { now ->
            val seconds = inkElapsed(now - previous)
            previous = now
            if (seconds > 0f) mesh.advance(seconds, history.key, bass, energy)
        }
    }

    val paint = remember { Paint().apply { color = Color.White } }
    val grain = rememberFallbackGrainBrush()
    Canvas(modifier.fillMaxSize()) {
        val intensity = intensityProvider().coerceIn(0f, 1f)
        val blend = mesh.blend
        val vertices = mesh.vertices(colors, palette, base, intensity, blend)
        scale(size.width, size.height, Offset.Zero) {
            drawContext.canvas.drawVertices(vertices, BlendMode.Modulate, paint)
        }
        val gold = Color(0xFFFFCE82).copy(alpha = (.21f + .15f * trebleProvider()) * intensity)
        val dots = mesh.samples.dots
        val oldDots = mesh.prior.dots
        for (i in dots.indices step 2) {
            val dx = dots[i] - oldDots[i]
            val dy = dots[i + 1] - oldDots[i + 1]
            val t = if (dx * dx + dy * dy > .04f) 1f else blend
            val x = oldDots[i] + dx * t
            val y = oldDots[i + 1] + dy * t
            drawCircle(gold, size.width * .0014f, Offset(x * size.width, y * size.height),
                alpha = inkFleckFade(x, y))
        }
        drawRect(grain, alpha = .64f)
    }
}

internal class InkGrid(val width: Int, val height: Int, seed: Int) {
    val fluid = PaintFluid(width + 2, height + 2, seed)
    val points = List(width * height) { i ->
        Offset((i % width).toFloat() / (width - 1), (i / width).toFloat() / (height - 1))
    }
    val indices = buildList {
        for (y in 0 until height - 1) for (x in 0 until width - 1) {
            val i = y * width + x
            add(i)
            add(i + 1)
            add(i + width)
            add(i + 1)
            add(i + width + 1)
            add(i + width)
        }
    }

    private val depthScale = FloatArray(points.size) { i -> 1f - .42f * points[i].y * points[i].y }
    private val shades = MutableList(points.size) { Color.Black }
    private val sources = fluid.pigments.toList() + listOf(
        fluid.fresh, fluid.cells, fluid.deep, fluid.surface, fluid.folds, fluid.interfaceStrength
    )

    inner class Frame {
        val layers = Array(sources.size) { FloatArray(points.size) }
        val dots = FloatArray(fluid.flecks.size)

        fun capture() {
            for (k in sources.indices) {
                val source = sources[k]
                for (y in 0 until height) {
                    val start = (y + 1) * fluid.width + 1
                    source.copyInto(layers[k], y * width, start, start + width)
                }
            }
            fluid.flecks.copyInto(dots)
        }
    }

    var samples by mutableStateOf(Frame().apply { capture() })
        private set
    var prior by mutableStateOf(Frame().apply { capture() })
        private set
    private var spare = Frame()
    var blend by mutableFloatStateOf(1f)
        private set

    suspend fun advance(seconds: Float, track: Any?, bass: () -> Float, energy: () -> Float) {
        // Preserve even a rapid A → B → A palette change between physics steps.
        fluid.palette(track)
        if (fluid.needsStep(seconds)) {
            val impulse = bass()
            val motion = energy()
            // The worker never writes either frame currently used for interpolation.
            val next = spare
            withContext(Dispatchers.Default) {
                fluid.advance(seconds, impulse, motion)
                next.capture()
            }
            spare = prior
            prior = samples
            samples = next
        } else {
            fluid.advance(seconds, 0f, 0f)
        }
        blend = fluid.fraction
    }

    fun vertices(colors: List<Color>, palette: InkPalette, base: Color, intensity: Float, blend: Float): Vertices {
        val frame = samples.layers
        val oldFrame = prior.layers
        fun mix(k: Int, i: Int): Float {
            val old = oldFrame[k][i]
            return old + (frame[k][i] - old) * blend
        }
        for (i in points.indices) {
            val fold = mix(13, i)
            val fresh = mix(9, i)
            var r = 0f
            var g = 0f
            var b = 0f
            var total = 0f
            var peak = 0f
            for (k in 0..8) {
                val value = mix(k, i)
                val weight = value * (.32f + .68f * value + .22f * fold * (value - .5f))
                val color = lerp(palette.previous[k], colors[k], fresh)
                r += weight * color.red
                g += weight * color.green
                b += weight * color.blue
                total += weight
                peak = maxOf(peak, value)
            }
            val depth = intensity * depthScale[i]
            val light = depth * (1.04f - .09f * fold) / total.coerceAtLeast(.02f)
            val glint = (.1f - kotlin.math.abs(peak - .52f)).coerceAtLeast(0f) + .05f * mix(14, i) * fold
            val shade = Color(
                (r * light + base.red * (1f - depth) + glint).coerceAtMost(1f),
                (g * light + base.green * (1f - depth) + glint * .78f).coerceAtMost(1f),
                (b * light + base.blue * (1f - depth) + glint * .4f).coerceAtMost(1f)
            )
            val lower = lerp(colors[1], colors[7], mix(11, i))
            val upper = lerp(colors[3], colors[5], mix(12, i))
            val layered = lerp(shade, lower, .12f * depth)
            val veil = lerp(layered, upper, .09f * depth)
            shades[i] = lerp(veil, colors[2], mix(10, i) * .55f)
        }
        return Vertices(VertexMode.Triangles, points, points, shades, indices)
    }
}
