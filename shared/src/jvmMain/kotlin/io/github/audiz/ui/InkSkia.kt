package io.github.audiz.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.skiaCanvas
import org.jetbrains.skia.Canvas as SkiaCanvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader
import kotlin.math.roundToInt

internal val desktopInkEffect by lazy {
    if (System.getProperty("skiko.renderApi", "").startsWith("SOFTWARE", ignoreCase = true)) null
    else runCatching { RuntimeEffect.makeForShader(FLUID_PAINT_SHADER) }.getOrNull()
}

@Composable
internal fun InkSkia(
    effect: RuntimeEffect,
    colors: List<Color>,
    base: Color,
    phase: () -> Float,
    vibrancy: () -> Float,
    energy: () -> Float,
    flowBlend: () -> Float,
    intensity: () -> Float,
    seed: Int,
    quality: InkQuality,
    palette: InkPalette,
    bass: () -> Float,
    treble: () -> Float,
    preview: Boolean,
    isDark: Boolean,
    modifier: Modifier,
) {
    val textures = remember(effect, preview, seed, quality) {
        val width = quality.meshWidth
        val atlas = if (preview) InkAtlas(width * 7 / 9, width * 4 / 3, seed) else InkAtlas(width, width * 2, seed)
        SkiaInkTextures(effect, atlas)
    }
    RunInkSimulation(textures.atlas, phase, bass, energy, palette.key, textures::publish)

    val accent = remember(colors, base) { computeShimmerAccent(colors, base) }
    val scene = LocalInkScene.current
    Canvas(modifier.fillMaxSize()) {
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) return@Canvas
        val scale = inkRenderScale(width, height, quality, preview, scene?.budget() ?: 1f)
        val targetWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (height * scale).roundToInt().coerceAtLeast(1)
        val builder = textures.builder
        textures.configure(targetWidth, targetHeight, colors, palette.previous, base, accent, isDark)
        builder.uniform("uVibrancy", vibrancy())
        builder.uniform("uEnergy", energy())
        builder.uniform("uFlowBlend", flowBlend())
        builder.uniform("uIntensity", intensity())
        builder.uniform("uTreble", treble())
        textures.bind()

        textures.draw(drawContext.canvas.skiaCanvas, width, height, targetWidth, targetHeight)
    }
}

private val inkColors = Array(9) { "uColor$it" }
private val oldInkColors = Array(9) { "uOld$it" }

private fun RuntimeShaderBuilder.setColor(name: String, color: Color) {
    uniform(name, color.red, color.green, color.blue, 1f)
}

private class SkiaInkTextures(effect: RuntimeEffect, val atlas: InkAtlas) : RememberObserver {
    val builder = RuntimeShaderBuilder(effect)
    private val paint = Paint()
    private val pixels = ByteArray(atlas.pixels.size * 4)
    private val info = ImageInfo(atlas.width, atlas.height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE)
    private val noise = makeInkTexture(
        createInkNoise(), ByteArray(INK_NOISE_SIZE * INK_NOISE_SIZE * 4),
        ImageInfo(INK_NOISE_SIZE, INK_NOISE_SIZE, ColorType.RGBA_8888, ColorAlphaType.OPAQUE),
        FilterTileMode.REPEAT,
    )
    private val maps = Array(2) { makeInkTexture(atlas.pixels, pixels, info, FilterTileMode.CLAMP) }
    private val pearl = FloatArray(2)
    private var generation by mutableIntStateOf(0)
    private var boundGeneration = -1
    private var targetWidth = 0
    private var targetHeight = 0
    private var colors: List<Color>? = null
    private var previous: List<Color>? = null
    private var base = Color.Unspecified
    private var accent = Color.Unspecified
    private var dark: Boolean? = null

    init {
        builder.child("inkNoiseMap", noise)
        builder.uniform("uGrid", atlas.width.toFloat(), atlas.bandHeight.toFloat())
    }

    fun configure(
        width: Int, height: Int, colors: List<Color>, previous: List<Color>,
        base: Color, accent: Color, isDark: Boolean,
    ) {
        if (width != targetWidth || height != targetHeight) {
            builder.uniform("uSize", width.toFloat(), height.toFloat())
            builder.uniform("inkGeometry", (height.toFloat() / width).coerceIn(.38f, 2.08f),
                inkEdgeWidth(width, height))
            targetWidth = width
            targetHeight = height
        }
        if (this.colors != colors || this.previous != previous || this.base != base || this.accent != accent) {
            for (i in 0..8) {
                builder.setColor(inkColors[i], colors.getOrElse(i) { base })
                builder.setColor(oldInkColors[i], previous.getOrElse(i) { base })
            }
            builder.setColor("uBaseColor", base)
            builder.setColor("uShimmerAccent", accent)
            this.colors = colors
            this.previous = previous
            this.base = base
            this.accent = accent
        }
        if (dark != isDark) {
            builder.uniform("uIsDark", if (isDark) 1f else 0f)
            dark = isDark
        }
    }

    fun publish() {
        val next = 1 - (generation and 1)
        val updated = makeInkTexture(atlas.pixels, pixels, info, FilterTileMode.CLAMP)
        maps[next].close()
        maps[next] = updated
        pearl[next] = atlas.fluid.release
        generation++
    }

    fun bind() {
        val version = generation
        val index = version and 1
        val blend = atlas.blend
        val pulse = pearl[1 - index] + (pearl[index] - pearl[1 - index]) * blend
        builder.uniform("uPearl", 4f * pulse * (1f - pulse))
        builder.uniform("uBlend", blend)
        if (boundGeneration != version) {
            builder.child("previousInk", maps[1 - index])
            builder.child("currentInk", maps[index])
            boundGeneration = version
        }
    }

    fun draw(canvas: SkiaCanvas, width: Float, height: Float, targetWidth: Int, targetHeight: Int) {
        val bounds = Rect.makeWH(width, height)
        val checkpoint = canvas.save()
        try {
            canvas.clipRect(bounds)
            builder.makeShader().use { shader ->
                if (width == targetWidth.toFloat() && height == targetHeight.toFloat()) {
                    paint.shader = shader
                    canvas.drawRect(bounds, paint)
                } else {
                    // Evaluate the shader in the inverse-mapped filter bounds on
                    // the canvas backend, then upscale the resulting image.
                    ImageFilter.makeShader(shader, crop = null).use { source ->
                        ImageFilter.makeMatrixTransform(
                            Matrix33.makeScale(width / targetWidth, height / targetHeight),
                            SamplingMode.LINEAR,
                            source,
                        ).use { upscale ->
                            paint.imageFilter = upscale
                            canvas.drawRect(bounds, paint)
                        }
                    }
                }
            }
        } finally {
            paint.shader = null
            paint.imageFilter = null
            canvas.restoreToCount(checkpoint)
        }
    }

    override fun onRemembered() = Unit
    override fun onForgotten() = close()
    override fun onAbandoned() = close()

    private fun close() {
        builder.close()
        paint.close()
        noise.close()
        maps.forEach(Shader::close)
    }
}

private fun makeInkTexture(pixels: IntArray, bytes: ByteArray, info: ImageInfo, mode: FilterTileMode): Shader {
    for (i in pixels.indices) {
        val pixel = pixels[i]
        val offset = i * 4
        bytes[offset] = (pixel ushr 16).toByte()
        bytes[offset + 1] = (pixel ushr 8).toByte()
        bytes[offset + 2] = pixel.toByte()
        bytes[offset + 3] = 0xff.toByte()
    }
    return Image.makeRaster(info, bytes, info.width * 4).use { image ->
        image.makeShader(mode, mode, SamplingMode.LINEAR)
    }
}
