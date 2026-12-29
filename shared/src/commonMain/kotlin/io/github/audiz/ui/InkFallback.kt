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
        val gold = Color(0xFFFFCE82).copy(alpha = .34f * intensity)
        mesh.samples.flecks.drawFrom(mesh.prior.flecks, blend) { x, y, opacity ->
            drawCircle(gold, size.width * .0011f, Offset(x * size.width, y * size.height), alpha = opacity)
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

    private val depthScale = FloatArray(height) { row ->
        val y = points[row * width].y
        1f - .42f * y * y
    }
    private val foldDetail = FloatArray(height) { row ->
        1f - .64f * smoothInkRange(.50f, .88f, points[row * width].y)
    }
    private val shades = MutableList(points.size) { Color.Black }
    private val pigmentSamples = FloatArray(9)
    private val sources = fluid.pigments.toList() + listOf(
        fluid.fresh, fluid.deep, fluid.surface, fluid.folds, fluid.interfaceStrength, fluid.fibers
    )

    inner class Frame {
        val layers = Array(sources.size) { FloatArray(points.size) }
        val flecks = InkFleckFrame(fluid)

        fun capture() {
            for (k in sources.indices) {
                val source = sources[k]
                for (y in 0 until height) {
                    val start = (y + 1) * fluid.width + 1
                    source.copyInto(layers[k], y * width, start, start + width)
                }
            }
            flecks.capture(fluid)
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
            fun ink(k: Int) = if (fresh == 1f) colors[k] else lerp(palette.previous[k], colors[k], fresh)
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
            // Share the palette transition between the weighted paint and both layers.
            val ink1 = ink(1)
            val ink3 = ink(3)
            val ink5 = ink(5)
            val ink7 = ink(7)
            for (k in pigmentSamples.indices) {
                val value = pigmentSamples[k]
                val relative = value * normalization
                val weight = value * (1f - sharp + sharp * relative * relative * relative)
                val color = when (k) {
                    1 -> ink1
                    3 -> ink3
                    5 -> ink5
                    7 -> ink7
                    else -> ink(k)
                }
                r += weight * color.red
                g += weight * color.green
                b += weight * color.blue
                total += weight
            }
            val row = i / width
            // The mesh can resolve only the broad variation of the moving fibres.
            val body = smoothInkRange(.35f, .95f, peak + .55f * (mass.coerceAtMost(1f) - peak))
            val pigment = (mix(14, i) - .5f) * (.02f + .07f * body)
            // Mirror the shader's broad folds at mesh resolution.
            val under = mix(10, i)
            val surface = mix(11, i)
            val cover = smoothInkRange(.20f, .80f, surface)
            val exposed = (1f - cover) * (.40f + .60f * under)
            val relief = .12f * stretch * (2f * cover - 1f) - .10f * exposed
            val detail = foldDetail[row]
            val light = (1.02f - .06f * fold + pigment + detail * relief) / total.coerceAtLeast(.02f)
            val ridge = (.1f - kotlin.math.abs(peak - .52f)).coerceAtLeast(0f)
            val glint = .45f * ridge + .10f * boundary * fold * mix(14, i)
            val shade = Color(
                (r * light + glint).coerceAtMost(1f),
                (g * light + glint * .78f).coerceAtMost(1f),
                (b * light + glint * .4f).coerceAtMost(1f)
            )
            val lower = lerp(ink1, ink7, under)
            val upper = lerp(ink3, ink5, surface)
            val dominance = peak / mass.coerceAtLeast(.01f)
            val layerOpacity = 1f - .65f * maxOf(seam, smoothInkRange(.48f, .90f, dominance))
            val layered = lerp(shade, lower, layerOpacity * (.085f + .15f * exposed))
            val mixed = lerp(layered, upper, layerOpacity * (.035f + cover * (.12f + .10f * stretch)))
            val paint = restoreInkChroma(mixed, boundary, dominance)
            // Apply the fade to the finished paint, including both moving layers.
            val depth = intensity * depthScale[row]
            shades[i] = Color(
                base.red + depth * (paint.red - base.red),
                base.green + depth * (paint.green - base.green),
                base.blue + depth * (paint.blue - base.blue)
            )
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
