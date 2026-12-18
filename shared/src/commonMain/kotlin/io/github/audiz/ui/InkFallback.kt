package io.github.audiz.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
    var samples by remember(mesh) { mutableStateOf(mesh.snapshot()) }
    var prior by remember(mesh) { mutableStateOf(samples) }
    var blend by remember(mesh) { mutableStateOf(1f) }
    LaunchedEffect(mesh) {
        mesh.fluid.palette(history.key)
        var previous = phase()
        snapshotFlow { phase() }.collect { now ->
            val seconds = inkElapsed(now - previous)
            previous = now
            val impulse = bass()
            val motion = energy()
            if (seconds <= 0f) return@collect
            val track = history.key
            val next = withContext(Dispatchers.Default) {
                val before = mesh.fluid.travel
                mesh.fluid.palette(track)
                mesh.fluid.advance(seconds, impulse, motion)
                if (before == mesh.fluid.travel) null else mesh.snapshot()
            }
            if (next != null) {
                prior = samples
                samples = next
            }
            blend = mesh.fluid.fraction
        }
    }

    val paint = remember { Paint().apply { color = Color.White } }
    val grain = rememberFallbackGrainBrush()
    Canvas(modifier.fillMaxSize()) {
        val frame = samples.first
        fun mix(k: Int, i: Int): Float {
            val old = prior.first[k][i]
            return old + (frame[k][i] - old) * blend
        }
        val intensity = intensityProvider().coerceIn(0f, 1f)
        val shades = List(mesh.points.size) { i ->
            var r = 0f
            var g = 0f
            var b = 0f
            var total = 0f
            var peak = 0f
            for (k in 0..8) {
                val value = mix(k, i)
                val weight = value * (.32f + .68f * value + .22f * mix(13, i) * (value - .5f))
                val color = androidx.compose.ui.graphics.lerp(palette.previous[k], colors[k], mix(9, i))
                r += weight * color.red
                g += weight * color.green
                b += weight * color.blue
                total += weight
                peak = maxOf(peak, value)
            }
            val depth = intensity * (1f - .42f * mesh.points[i].y * mesh.points[i].y)
            val light = depth * (1.04f - .09f * mix(13, i)) / total.coerceAtLeast(.02f)
            val glint = (.1f - kotlin.math.abs(peak - .52f)).coerceAtLeast(0f) + .05f * mix(14, i) * mix(13, i)
            val shade = Color(
                (r * light + base.red * (1f - depth) + glint).coerceAtMost(1f),
                (g * light + base.green * (1f - depth) + glint * .78f).coerceAtMost(1f),
                (b * light + base.blue * (1f - depth) + glint * .4f).coerceAtMost(1f)
            )
            val lower = androidx.compose.ui.graphics.lerp(colors[1], colors[7], mix(11, i))
            val upper = androidx.compose.ui.graphics.lerp(colors[3], colors[5], mix(12, i))
            val layered = androidx.compose.ui.graphics.lerp(shade, lower, .12f * depth)
            val veil = androidx.compose.ui.graphics.lerp(layered, upper, .09f * depth)
            androidx.compose.ui.graphics.lerp(veil, colors[2], mix(10, i) * .55f)
        }
        val vertices = Vertices(VertexMode.Triangles, mesh.points, mesh.points, shades, mesh.indices)
        scale(size.width, size.height, Offset.Zero) {
            drawContext.canvas.drawVertices(vertices, BlendMode.Modulate, paint)
        }
        val gold = Color(0xFFFFCE82).copy(alpha = (.21f + .15f * trebleProvider()) * intensity)
        val dots = samples.second
        for (i in dots.indices step 2) {
            val dx = dots[i] - prior.second[i]
            val dy = dots[i + 1] - prior.second[i + 1]
            val t = if (dx * dx + dy * dy > .04f) 1f else blend
            val x = prior.second[i] + dx * t
            val y = prior.second[i + 1] + dy * t
            drawCircle(gold, size.width * .0014f, Offset(x * size.width, y * size.height),
                alpha = inkFleckFade(x, y))
        }
        drawRect(grain, alpha = .64f)
    }
}

private class InkGrid(val width: Int, val height: Int, seed: Int) {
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

    fun snapshot() = Array(15) { k ->
        val dye = when (k) {
            9 -> fluid.fresh
            10 -> fluid.cells
            11 -> fluid.deep
            12 -> fluid.surface
            13 -> fluid.folds
            14 -> fluid.interfaceStrength
            else -> fluid.pigments[k]
        }
        FloatArray(points.size) { i -> dye[(i / width + 1) * fluid.width + i % width + 1] }
    } to fluid.flecks.copyOf()
}
