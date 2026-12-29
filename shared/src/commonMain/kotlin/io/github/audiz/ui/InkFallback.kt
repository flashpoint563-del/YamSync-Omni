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
    val history by rememberUpdatedState(palette)
    LaunchedEffect(mesh) {
        mesh.fluid.palette(history.key)
        var previous = phase()
        snapshotFlow { phase() }.collect { now ->
            val seconds = inkElapsed(now - previous)
            previous = now
            if (seconds > 0f) mesh.advance(seconds, history.key)
        }
    }

    val paint = remember { Paint().apply { color = Color.White } }
    Canvas(modifier.fillMaxSize()) {
        val intensity = intensityProvider().coerceIn(0f, 1f)
        val blend = mesh.blend
        val vertices = mesh.vertices(colors, palette, base, intensity, blend)
        scale(size.width, size.height, Offset.Zero) {
            drawContext.canvas.drawVertices(vertices, BlendMode.Modulate, paint)
        }
        val gold = Color(0xFFFFCE82).copy(alpha = .21f * intensity)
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
    private val pigmentSamples = FloatArray(9)
    private val sources = fluid.pigments.toList() + listOf(
        fluid.fresh, fluid.deep, fluid.surface, fluid.folds, fluid.interfaceStrength, fluid.fibers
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

    suspend fun advance(seconds: Float, track: Any?) {
        // Preserve even a rapid A → B → A palette change between physics steps.
        fluid.palette(track)
        if (fluid.needsStep(seconds)) {
            // The worker never writes either frame currently used for interpolation.
            val next = spare
            withContext(Dispatchers.Default) {
                fluid.advance(seconds)
                next.capture()
            }
            spare = prior
            prior = samples
            samples = next
        } else {
            fluid.advance(seconds)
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
            val fold = mix(12, i)
            val fresh = mix(9, i)
            var r = 0f
            var g = 0f
            var b = 0f
            var total = 0f
            var mass = 0f
            var peak = 0f
            for (k in pigmentSamples.indices) {
                val value = mix(k, i)
                pigmentSamples[k] = value
                mass += value
                peak = maxOf(peak, value)
            }
            val boundary = smoothInkRange(.13f, .66f, mix(13, i))
            val stretch = smoothInkRange(.18f, .68f, fold)
            val seam = boundary * (.32f + .68f * stretch)
            val sharp = .48f + .52f * seam
            val normalization = 1f / peak.coerceAtLeast(.01f)
            for (k in pigmentSamples.indices) {
                val value = pigmentSamples[k]
                val relative = value * normalization
                val weight = value * (1f - sharp + sharp * relative * relative * relative)
                val color = lerp(palette.previous[k], colors[k], fresh)
                r += weight * color.red
                g += weight * color.green
                b += weight * color.blue
                total += weight
            }
            val depth = intensity * depthScale[i]
            // The mesh can resolve only the broad variation of the moving fibres.
            val body = smoothInkRange(.35f, .95f, peak + .55f * (mass.coerceAtMost(1f) - peak))
            val pigment = (mix(14, i) - .5f) * (.02f + .07f * body)
            val light = depth * (1.04f - .09f * fold + pigment) / total.coerceAtLeast(.02f)
            val glint = (.1f - kotlin.math.abs(peak - .52f)).coerceAtLeast(0f) + .05f * boundary * fold
            val shade = Color(
                (r * light + base.red * (1f - depth) + glint).coerceAtMost(1f),
                (g * light + base.green * (1f - depth) + glint * .78f).coerceAtMost(1f),
                (b * light + base.blue * (1f - depth) + glint * .4f).coerceAtMost(1f)
            )
            val lower = lerp(colors[1], colors[7], mix(10, i))
            val upper = lerp(colors[3], colors[5], mix(11, i))
            val dominance = peak / mass.coerceAtLeast(.01f)
            val layerOpacity = 1f - .65f * maxOf(seam, smoothInkRange(.48f, .90f, dominance))
            val layered = lerp(shade, lower, .12f * depth * layerOpacity)
            val mixed = lerp(layered, upper, .09f * depth * layerOpacity)
            shades[i] = restoreInkChroma(mixed, boundary, dominance)
        }
        return Vertices(VertexMode.Triangles, points, points, shades, indices)
    }

    private fun restoreInkChroma(color: Color, boundary: Float, dominance: Float): Color {
        val competition = smoothInkRange(.38f, .49f, dominance) *
            (1f - smoothInkRange(.58f, .72f, dominance))
        if (competition == 0f || boundary == 0f) return color
        val maximum = maxOf(color.red, color.green, color.blue)
        val minimum = minOf(color.red, color.green, color.blue)
        val saturation = (maximum - minimum) / maximum.coerceAtLeast(.01f)
        val restore = .74f * boundary * competition * (1f - smoothInkRange(.14f, .40f, saturation))
        if (restore == 0f) return color
        val luma = .299f * color.red + .587f * color.green + .114f * color.blue
        val gamutLimit = minOf(
            (1f - luma) / (maximum - luma).coerceAtLeast(.001f),
            luma / (luma - minimum).coerceAtLeast(.001f)
        )
        val scale = (1f + restore).coerceAtMost(gamutLimit.coerceAtLeast(1f))
        return Color(
            (luma + (color.red - luma) * scale).coerceIn(0f, 1f),
            (luma + (color.green - luma) * scale).coerceIn(0f, 1f),
            (luma + (color.blue - luma) * scale).coerceIn(0f, 1f)
        )
    }

    private fun smoothInkRange(min: Float, max: Float, value: Float): Float {
        val t = ((value - min) / (max - min)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
