package io.github.audiz.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal class InkAtlas(columns: Int, rows: Int, seed: Int) {
    val fluid = PaintFluid(columns, rows, seed)
    private val reconstruction = InkReconstruction(columns, rows)
    val width = reconstruction.width
    val bandHeight = reconstruction.height
    val height = bandHeight * 5
    val pixels = IntArray(width * height)
    private val red = FloatArray(width * bandHeight)
    private val green = FloatArray(red.size)
    private val blue = FloatArray(red.size)
    var blend by mutableFloatStateOf(1f)
        private set

    init {
        pack()
    }

    private fun pack() {
        for (k in 0..2) {
            packLayer(k, fluid.pigments[k * 3], fluid.pigments[k * 3 + 1], fluid.pigments[k * 3 + 2])
        }
        packLayer(3, fluid.fibers, fluid.cells, fluid.fresh)
        packLayer(4, fluid.deep, fluid.surface, fluid.folds)
    }

    private fun packLayer(layer: Int, r: FloatArray, g: FloatArray, b: FloatArray) {
        // Pigments are already filtered by the solver. Optical tracers only
        // need correction for the display; leave their transport untouched.
        val optical = layer >= 3
        reconstruction.expand(r, red, suppressChecks = optical)
        reconstruction.expand(g, green, suppressChecks = optical)
        reconstruction.expand(b, blue, suppressChecks = optical)
        val offset = layer * red.size
        for (i in red.indices) {
            pixels[offset + i] = 0xff000000.toInt() or
                ((red[i] * 255f).roundToInt() shl 16) or
                ((green[i] * 255f).roundToInt() shl 8) or
                (blue[i] * 255f).roundToInt()
        }
    }

    suspend fun advance(seconds: Float, palette: Any?, bass: () -> Float, energy: () -> Float, publish: () -> Unit) {
        if (seconds <= 0f) return
        if (!fluid.needsStep(seconds)) {
            fluid.advance(seconds, 0f, 0f)
        } else {
            val impulse = bass()
            val motion = energy()
            val advanced = withContext(Dispatchers.Default) {
                fluid.palette(palette)
                val before = fluid.travel
                fluid.advance(seconds, impulse, motion)
                val stepped = before != fluid.travel
                if (stepped) pack()
                stepped
            }
            if (advanced) publish()
        }
        blend = fluid.fraction
    }
}

@Composable
internal fun RunInkSimulation(
    atlas: InkAtlas,
    phaseProvider: () -> Float,
    bassProvider: () -> Float,
    energyProvider: () -> Float,
    paletteKey: Any?,
    publish: () -> Unit,
) {
    val phase by rememberUpdatedState(phaseProvider)
    val bass by rememberUpdatedState(bassProvider)
    val energy by rememberUpdatedState(energyProvider)
    val palette by rememberUpdatedState(paletteKey)
    val upload by rememberUpdatedState(publish)
    LaunchedEffect(atlas) {
        atlas.fluid.palette(palette)
        var previousPhase = phase()
        snapshotFlow { phase() }.collect { currentPhase ->
            val seconds = inkElapsed(currentPhase - previousPhase)
            previousPhase = currentPhase
            atlas.advance(seconds, palette, bass, energy, upload)
        }
    }
}
