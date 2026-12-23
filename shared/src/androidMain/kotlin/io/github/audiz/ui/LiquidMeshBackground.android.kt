package io.github.audiz.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import kotlin.math.roundToInt

private const val LIQUID_MESH_AGSL = """
uniform float2 uSize;
uniform float uTime;
uniform half4 uColor0;
uniform half4 uColor1;
uniform half4 uColor2;
uniform half4 uColor3;
uniform half4 uColor4;
uniform half4 uColor5;
uniform half4 uColor6;
uniform half4 uColor7;
uniform half4 uColor8;
uniform half4 uBaseColor;
uniform float uVibrancy;
uniform float uEnergy;
uniform float uFlowBlend;
uniform float uIntensity;
uniform float uIsDark;

float2 rotateStretch(float2 p, float angle, float sx, float sy) {
    float c = cos(angle);
    float s = sin(angle);
    float2 r = float2(p.x * c - p.y * s, p.x * s + p.y * c);
    return float2(r.x * sx, r.y * sy);
}

half4 main(float2 fragCoord) {
    float2 res = max(uSize, float2(1.0, 1.0));
    float2 uv = fragCoord / res;
    float aspect = res.x / res.y;

    float flowT = uTime;
    float fb = clamp(uFlowBlend, 0.0, 1.0);
    float liveMix = clamp((uVibrancy - 0.86) / 0.14, 0.0, 1.0);
    float swirlStrength = (0.105 + 0.045 * uEnergy) * fb;

    float2 wuv = uv;
    wuv += float2(
        sin(uv.y * 2.8 + flowT * 0.92) * 0.65 + cos((uv.x + uv.y) * 2.1 - flowT * 0.68) * 0.42,
        cos(uv.x * 2.6 - flowT * 0.84) * 0.65 + sin((uv.x - uv.y) * 2.4 + flowT * 0.72) * 0.42
    ) * swirlStrength;
    wuv += float2(
        cos(wuv.y * 4.4 - flowT * 1.08) * 0.30,
        sin(wuv.x * 4.1 + flowT * 1.02) * 0.30
    ) * (swirlStrength * 0.50);

    // 9 стартовых позиций: сетка 3×3 обложки (TL, TC, TR, ML, C, MR, BL, BC, BR), продолженная на экран
    float2 c0 = mix(
        float2(0.14, 0.13),
        float2(0.14 + 0.34 * (1.0 - cos(flowT * 0.72)) + 0.08 * sin(flowT * 1.13), 0.13 + 0.24 * (1.0 - cos(flowT * 0.58)) + 0.12 * sin(flowT * 0.44)),
        fb
    );
    float2 c1 = mix(
        float2(0.50, 0.12),
        float2(0.50 + 0.32 * sin(flowT * 0.65), 0.12 + 0.26 * (1.0 - cos(flowT * 0.53))),
        fb
    );
    float2 c2 = mix(
        float2(0.86, 0.13),
        float2(0.86 - 0.34 * (1.0 - cos(flowT * 0.69)) - 0.08 * sin(flowT * 1.07), 0.13 + 0.24 * (1.0 - cos(flowT * 0.55)) + 0.10 * sin(flowT * 0.41)),
        fb
    );
    float2 c3 = mix(
        float2(0.11, 0.37),
        float2(0.11 + 0.36 * (1.0 - cos(flowT * 0.61)), 0.37 + 0.24 * sin(flowT * 0.52)),
        fb
    );
    float2 c4 = mix(
        float2(0.50, 0.37),
        float2(0.50 + 0.32 * sin(flowT * 0.76), 0.37 - 0.22 * sin(flowT * 0.63) + 0.14 * (1.0 - cos(flowT * 0.49))),
        fb
    );
    float2 c5 = mix(
        float2(0.89, 0.37),
        float2(0.89 - 0.36 * (1.0 - cos(flowT * 0.66)), 0.37 + 0.26 * sin(flowT * 0.48)),
        fb
    );
    float2 c6 = mix(
        float2(0.14, 0.67),
        float2(0.14 + 0.34 * (1.0 - cos(flowT * 0.63)) + 0.08 * sin(flowT * 0.95), 0.67 - 0.24 * (1.0 - cos(flowT * 0.57)) + 0.10 * sin(flowT * 0.43)),
        fb
    );
    float2 c7 = mix(
        float2(0.50, 0.69),
        float2(0.50 + 0.30 * sin(flowT * 0.68), 0.69 - 0.25 * (1.0 - cos(flowT * 0.54))),
        fb
    );
    float2 c8 = mix(
        float2(0.86, 0.67),
        float2(0.86 - 0.34 * (1.0 - cos(flowT * 0.67)) - 0.08 * sin(flowT * 0.91), 0.67 - 0.24 * (1.0 - cos(flowT * 0.51)) - 0.10 * sin(flowT * 0.46)),
        fb
    );

    float2 scale = float2(mix(0.82, max(aspect, 0.62), fb), 1.0);
    float sxA = mix(1.0, 0.80, fb);
    float syA = mix(1.0, 1.24, fb);
    float sxB = mix(1.0, 1.22, fb);
    float syB = mix(1.0, 0.82, fb);

    float2 p0 = rotateStretch((wuv - c0) * scale, flowT * 0.36 * fb, sxA, syA);
    float2 p1 = rotateStretch((wuv - c1) * scale, (-flowT * 0.30 + 0.5) * fb, sxB, syB);
    float2 p2 = rotateStretch((wuv - c2) * scale, (flowT * 0.31 + 1.1) * fb, sxA, syA);
    float2 p3 = rotateStretch((wuv - c3) * scale, (-flowT * 0.28 + 1.6) * fb, sxB, syB);
    float2 p4 = rotateStretch((wuv - c4) * scale, (flowT * 0.38 + 2.2) * fb, sxA, syA);
    float2 p5 = rotateStretch((wuv - c5) * scale, (-flowT * 0.33 + 2.7) * fb, sxB, syB);
    float2 p6 = rotateStretch((wuv - c6) * scale, (flowT * 0.29 + 3.2) * fb, sxA, syA);
    float2 p7 = rotateStretch((wuv - c7) * scale, (-flowT * 0.35 + 3.8) * fb, sxB, syB);
    float2 p8 = rotateStretch((wuv - c8) * scale, (flowT * 0.32 + 4.3) * fb, sxA, syA);

    float k = mix(8.6, 6.0, fb);
    float w0 = exp(-dot(p0, p0) * k);
    float w1 = exp(-dot(p1, p1) * k);
    float w2 = exp(-dot(p2, p2) * k);
    float w3 = exp(-dot(p3, p3) * k);
    float w4 = exp(-dot(p4, p4) * (k * 0.86));
    float w5 = exp(-dot(p5, p5) * k);
    float w6 = exp(-dot(p6, p6) * k);
    float w7 = exp(-dot(p7, p7) * k);
    float w8 = exp(-dot(p8, p8) * k);

    float baseW = 0.08;
    float totalW = w0 + w1 + w2 + w3 + w4 + w5 + w6 + w7 + w8 + baseW;
    half3 mesh = (
        uColor0.rgb * half(w0) +
        uColor1.rgb * half(w1) +
        uColor2.rgb * half(w2) +
        uColor3.rgb * half(w3) +
        uColor4.rgb * half(w4) +
        uColor5.rgb * half(w5) +
        uColor6.rgb * half(w6) +
        uColor7.rgb * half(w7) +
        uColor8.rgb * half(w8) +
        uBaseColor.rgb * half(baseW)
    ) / half(totalW);

    half luma = dot(mesh, half3(0.299, 0.587, 0.114));
    float satBoost = mix(1.04, 1.22, liveMix) + 0.14 * uEnergy * fb;
    mesh = mix(half3(luma), mesh, half(satBoost));

    if (uIsDark > 0.5) {
        float topBoost = 1.0 - smoothstep(0.0, 0.94, uv.y) * 0.15;
        float glowPresence = clamp((0.86 + 0.08 * liveMix + 0.05 * uEnergy * fb) * topBoost * uIntensity, 0.44, 0.98);
        mesh = mix(uBaseColor.rgb, mesh, half(glowPresence));
        float bottomScrim = smoothstep(0.56, 0.99, uv.y) * 0.36;
        mesh = mix(mesh, half3(0.045, 0.045, 0.065), half(bottomScrim));
    } else {
        float topBoost = 1.0 - smoothstep(0.0, 0.94, uv.y) * 0.14;
        float glowPresence = clamp((0.72 + 0.10 * liveMix + 0.06 * uEnergy * fb) * topBoost * uIntensity, 0.36, 0.90);
        mesh = mix(uBaseColor.rgb, mesh, half(glowPresence));
        float bottomScrim = smoothstep(0.58, 0.99, uv.y) * 0.30;
        mesh = mix(mesh, half3(0.955, 0.96, 0.98), half(bottomScrim));
    }

    return half4(clamp(mesh, 0.0, 1.0), 1.0);
}
"""

private val inkNoiseTile by lazy {
    Bitmap.createBitmap(createInkNoise(), INK_NOISE_SIZE, INK_NOISE_SIZE, Bitmap.Config.ARGB_8888)
}

@Composable
internal actual fun LiquidMeshSurface(
    colors: List<Color>,
    baseColor: Color,
    phaseProvider: () -> Float,
    vibrancyProvider: () -> Float,
    energyProvider: () -> Float,
    flowBlendProvider: () -> Float,
    intensityProvider: () -> Float,
    lyricsProgressProvider: () -> Float,
    inkSeed: Int,
    inkQuality: InkQuality,
    palette: InkPalette,
    bassProvider: () -> Float,
    trebleProvider: () -> Float,
    preview: Boolean,
    isDark: Boolean,
    backgroundStyle: PlayerBackgroundStyle,
    modifier: Modifier,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val density = LocalDensity.current
        val scene = LocalInkScene.current
        val activeShader = remember(backgroundStyle) {
            RuntimeShader(when (backgroundStyle) {
                PlayerBackgroundStyle.SILK -> LIQUID_MESH_AGSL
                PlayerBackgroundStyle.FLUID_GLITTER -> FLUID_PAINT_SHADER
            })
        }
        val fluid = if (backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) {
            remember(activeShader) {
                val noise = BitmapShader(inkNoiseTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                noise.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
                activeShader.setInputBuffer("inkNoiseMap", noise)
            }
            rememberPaintTextures(phaseProvider, bassProvider, energyProvider, inkSeed, palette, preview)
        } else null
        val uniforms = remember(activeShader) { MeshUniforms(activeShader) }
        val paint = remember { Paint() }
        val renderNode = remember(backgroundStyle) {
            RenderNode("LiquidMeshBg").apply {
                // A plain display list replays at the parent resolution. Rasterize
                // the shader into the budgeted layer before applying its scale.
                if (backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) {
                    setUseCompositingLayer(true, null)
                    pivotX = 0f
                    pivotY = 0f
                }
            }
        }
        val blurState = remember(backgroundStyle) { floatArrayOf(-1f) }
        val shimmerAccent = remember(colors, baseColor) { computeShimmerAccent(colors, baseColor) }

        Canvas(modifier = modifier.fillMaxSize()) {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val currentVibrancy = vibrancyProvider()
            val currentEnergy = energyProvider()
            val currentFlowBlend = flowBlendProvider()
            val currentIntensity = intensityProvider()
            val currentLyricsT = lyricsProgressProvider().coerceIn(0f, 1f)
            val nativeCanvas = drawContext.canvas.nativeCanvas
            val hwAccelerated = nativeCanvas.isHardwareAccelerated
            val downscale = if (hwAccelerated) {
                if (backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) {
                    inkRenderScale(w, h, inkQuality, preview, scene?.budget() ?: 1f)
                } else {
                    val scale = kotlin.math.sqrt(inkQuality.pixels.toFloat() / InkQuality.HIGH.pixels)
                    (440f / minOf(w, h)).coerceIn(0.25f, 1f) * scale
                }
            } else {
                1f
            }
            val targetW = if (hwAccelerated) (w * downscale).roundToInt().coerceAtLeast(1) else w.roundToInt().coerceAtLeast(1)
            val targetH = if (hwAccelerated) (h * downscale).roundToInt().coerceAtLeast(1) else h.roundToInt().coerceAtLeast(1)

            uniforms.update(
                targetW, targetH, colors, baseColor, isDark,
                if (fluid != null) palette.previous else null, shimmerAccent
            )
            if (fluid == null) {
                activeShader.setFloatUniform("uTime", phaseProvider())
            } else {
                fluid.bind(activeShader)
                activeShader.setFloatUniform("uTreble", trebleProvider())
            }
            activeShader.setFloatUniform("uVibrancy", currentVibrancy)
            activeShader.setFloatUniform("uEnergy", currentEnergy)
            activeShader.setFloatUniform("uFlowBlend", currentFlowBlend)
            activeShader.setFloatUniform("uIntensity", currentIntensity)

            // Сброс и повторное назначение гарантирует обновление native SkShader uniform-ов на Android HWUI
            paint.shader = null
            paint.shader = activeShader

            val isFluidStyle = backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                if (nc.isHardwareAccelerated) {
                    if (isFluidStyle && currentLyricsT > .01f) {
                        val targetBlurScreenDp = 4f * currentLyricsT
                        val targetBlurScreenPx = targetBlurScreenDp * density.density
                        val nodeBlurPx = (targetBlurScreenPx * (targetW.toFloat() / w)).coerceIn(0.45f, 12f)
                        if (abs(blurState[0] - nodeBlurPx) > 0.06f) {
                            blurState[0] = nodeBlurPx
                            renderNode.setRenderEffect(
                                AndroidRenderEffect.createBlurEffect(
                                    nodeBlurPx,
                                    nodeBlurPx,
                                    Shader.TileMode.CLAMP
                                )
                            )
                        }
                    } else if (blurState[0] != 0f) {
                        blurState[0] = 0f
                        renderNode.setRenderEffect(null)
                    }
                    if (renderNode.width != targetW || renderNode.height != targetH) {
                        renderNode.setPosition(0, 0, targetW, targetH)
                    }
                    val recCanvas = renderNode.beginRecording(targetW, targetH)
                    if (isFluidStyle && currentLyricsT == 0f) {
                        scene?.opaqueBounds()?.let { rect ->
                            recCanvas.clipOutRect(rect.left * targetW / w, rect.top * targetH / h,
                                rect.right * targetW / w, rect.bottom * targetH / h)
                        }
                    }
                    recCanvas.drawRect(0f, 0f, targetW.toFloat(), targetH.toFloat(), paint)
                    renderNode.endRecording()

                    if (isFluidStyle) {
                        renderNode.scaleX = w / targetW
                        renderNode.scaleY = h / targetH
                        nc.drawRenderNode(renderNode)
                    } else {
                        nc.save()
                        nc.scale(w / targetW, h / targetH)
                        nc.drawRenderNode(renderNode)
                        nc.restore()
                    }
                } else {
                    nc.drawRect(0f, 0f, w, h, paint)
                }
                fluid?.drawGrains(nc, w, h, trebleProvider(), currentIntensity, scene?.budget() ?: 1f)
            }
        }
    } else {
        LiquidMeshFallbackCanvas(
            colors = colors,
            baseColor = baseColor,
            phaseProvider = phaseProvider,
            vibrancyProvider = vibrancyProvider,
            energyProvider = energyProvider,
            flowBlendProvider = flowBlendProvider,
            intensityProvider = intensityProvider,
            lyricsProgressProvider = lyricsProgressProvider,
            inkSeed = inkSeed,
            inkQuality = inkQuality,
            palette = palette,
            preview = preview,
            bassProvider = bassProvider,
            trebleProvider = trebleProvider,
            isDark = isDark,
            backgroundStyle = backgroundStyle,
            modifier = modifier
        )
    }
}


private val meshColors = Array(9) { "uColor$it" }
private val oldInkColors = Array(9) { "uOld$it" }

// One cache per RuntimeShader. Palette lists are immutable snapshots of the two ramps.
@androidx.annotation.RequiresApi(33)
private class MeshUniforms(private val shader: RuntimeShader) {
    private var width = 0
    private var height = 0
    private var current: List<Color>? = null
    private var previous: List<Color>? = null
    private var base = Color.Unspecified
    private var shimmer = Color.Unspecified
    private var dark: Boolean? = null

    private fun setColor(name: String, color: Color) {
        shader.setFloatUniform(name, color.red, color.green, color.blue, 1f)
    }

    private fun setRamp(names: Array<String>, next: List<Color>, last: List<Color>?, fallback: Color) {
        if (next === last && base == fallback) return
        for (i in names.indices) {
            val color = next.getOrElse(i) { fallback }
            if (last == null || color != last.getOrElse(i) { base }) setColor(names[i], color)
        }
    }

    fun update(
        w: Int, h: Int, colors: List<Color>, baseColor: Color, isDark: Boolean,
        oldColors: List<Color>?, accent: Color
    ) {
        if (width != w || height != h) {
            shader.setFloatUniform("uSize", w.toFloat(), h.toFloat())
            if (oldColors != null) {
                shader.setFloatUniform("inkGeometry", (h.toFloat() / w).coerceIn(.38f, 2.08f), inkEdgeWidth(w, h))
            }
            width = w
            height = h
        }
        setRamp(meshColors, colors, current, baseColor)
        if (oldColors != null) {
            setRamp(oldInkColors, oldColors, previous, baseColor)
            previous = oldColors
            if (shimmer != accent) {
                setColor("uShimmerAccent", accent)
                shimmer = accent
            }
        }
        current = colors
        if (base != baseColor) {
            setColor("uBaseColor", baseColor)
            base = baseColor
        }
        if (dark != isDark) {
            shader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
            dark = isDark
        }
    }
}

// Three triplets of concentrations per atlas. Only the worker touches the
// numerical buffers. Two completed states are sampled together by the GPU.
@androidx.annotation.RequiresApi(33)
private class PaintTextures(cols: Int, rows: Int, seed: Int) {
    val atlas = InkAtlas(cols, rows, seed)
    private val fluid = atlas.fluid
    private val maps = Array(2) { Bitmap.createBitmap(atlas.width, atlas.height, Bitmap.Config.ARGB_8888) }
    private val shaders = maps.map {
        BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }
    }
    private var generation by mutableIntStateOf(0)
    private val current get() = generation and 1
    private var boundShader: RuntimeShader? = null
    private var boundGeneration = -1
    private val pearl = FloatArray(2)
    private val grains = Array(2) { fluid.flecks.copyOf() }
    private val points = Array(8) { FloatArray(fluid.flecks.size) }
    private val counts = IntArray(points.size)
    private val detail = FloatArray(2) { 1f }
    private val gold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xffffce82.toInt()
        strokeCap = Paint.Cap.ROUND
    }
    init {
        for (map in maps) writeAtlas(map)
    }

    private fun writeAtlas(bitmap: Bitmap) {
        bitmap.setPixels(atlas.pixels, 0, atlas.width, 0, 0, atlas.width, atlas.height)
    }

    fun drawGrains(canvas: android.graphics.Canvas, w: Float, h: Float, treble: Float, intensity: Float, budget: Float) {
        val old = grains[1 - current]
        val next = grains[current]
        val t = atlas.blend
        counts.fill(0)
        val count = (next.size / 2 * budget.coerceIn(.25f, 1f)).toInt()
        for (i in 0 until count * 2 step 2) {
            val dx = next[i] - old[i]
            val dy = next[i + 1] - old[i + 1]
            val fraction = if (dx * dx + dy * dy > .04f) 1f else t
            val x = old[i] + dx * fraction
            val y = old[i + 1] + dy * fraction
            val opacity = when (i / 2 % 20) {
                in 0..9 -> .36f
                in 10..16 -> .65f
                else -> 1f
            }
            val bucket = (opacity * inkFleckFade(x, y) * counts.size).roundToInt() - 1
            if (bucket < 0) continue
            val offset = counts[bucket]
            points[bucket][offset] = x * w
            points[bucket][offset + 1] = y * h
            counts[bucket] += 2
        }
        val activity = detail[1 - current] + (detail[current] - detail[1 - current]) * t
        gold.strokeWidth = (w * .0025f).coerceIn(1f, 4f)
        for (k in counts.indices) {
            if (counts[k] == 0) continue
            gold.alpha = ((130f + 36f * treble) * intensity * activity * (k + 1) / counts.size)
                .toInt().coerceIn(0, 255)
            canvas.drawPoints(points[k], 0, counts[k], gold)
        }
    }

    fun publish() {
        val next = 1 - current
        writeAtlas(maps[next])
        fluid.flecks.copyInto(grains[next])
        pearl[next] = fluid.release
        detail[next] = fluid.current.detail
        generation++
    }

    fun bind(shader: RuntimeShader) {
        // Two publishes can happen between draws, restoring the same indices
        // with different pixels. Only interpolation frames can reuse the bindings.
        val version = generation
        val index = version and 1
        if (boundShader !== shader) {
            shader.setFloatUniform("uGrid", atlas.width.toFloat(), atlas.bandHeight.toFloat())
        }
        if (boundShader !== shader || boundGeneration != version) {
            shader.setInputBuffer("previousInk", shaders[1 - index])
            shader.setInputBuffer("currentInk", shaders[index])
            boundShader = shader
            boundGeneration = version
        }
        val blend = atlas.blend
        val pulse = pearl[1 - index] + (pearl[index] - pearl[1 - index]) * blend
        shader.setFloatUniform("uPearl", 4f * pulse * (1f - pulse))
        shader.setFloatUniform("uBlend", blend)
    }
}

@androidx.annotation.RequiresApi(33)
@Composable
private fun rememberPaintTextures(
    phaseProvider: () -> Float,
    bassProvider: () -> Float,
    energyProvider: () -> Float,
    inkSeed: Int,
    palette: InkPalette,
    preview: Boolean
): PaintTextures {
    val textures = remember(preview, inkSeed) {
        if (preview) PaintTextures(28, 48, inkSeed) else PaintTextures(36, 72, inkSeed)
    }
    RunInkSimulation(textures.atlas, phaseProvider, bassProvider, energyProvider, palette.key, textures::publish)
    return textures
}
