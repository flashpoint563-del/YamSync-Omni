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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

private const val FLUID_PAINT_AGSL = """
uniform float2 uSize;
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
uniform half4 uShimmerAccent;
uniform float uVibrancy;
uniform float uEnergy;
uniform float uFlowBlend;
uniform float uIntensity;
uniform float uIsDark;
uniform shader previousInk;
uniform shader currentInk;
uniform float2 uGrid;
uniform float uTreble;
uniform float uPearl;
uniform half4 uOld0;
uniform half4 uOld1;
uniform half4 uOld2;
uniform half4 uOld3;
uniform half4 uOld4;
uniform half4 uOld5;
uniform half4 uOld6;
uniform half4 uOld7;
uniform half4 uOld8;
uniform float uBlend;


// The three dye triplets occupy consecutive rows of the same atlas.
half3 dyeAt(float2 coord) {
    return mix(previousInk.eval(coord).rgb, currentInk.eval(coord).rgb, half(uBlend));
}

uniform shader inkNoiseMap;
uniform float2 inkGeometry;

half inkNoise(float2 p) {
    return inkNoiseMap.eval(p + 0.5).r;
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uSize, float2(1.0));
    float fb = uFlowBlend;
    float liveMix = clamp((uVibrancy - 0.86) / 0.14, 0.0, 1.0);
    float detail = 1.0 - 0.64 * smoothstep(0.50, 0.88, uv.y);

    float2 coord = uv * (uGrid - 5.0) + 2.5;
    half3 material = dyeAt(coord + float2(0.0, uGrid.y * 3.0));
    half3 layers = dyeAt(coord + float2(0.0, uGrid.y * 4.0));
    float under = float(layers.r) - 0.5;
    float veil = float(layers.g) - 0.5;
    float strain = float(layers.b);
    float tracer = float(material.r) - 0.5;
    float cell = smoothstep(0.055, 0.30, float(material.g));
    half fresh = material.b;
    float2 p = (uv - 0.5) * float2(1.0, inkGeometry.x);
    // Anchor the fine structure in transported material coordinates.
    float2 fold = p * 0.32 + float2(tracer + 0.48 * under, veil - 0.37 * tracer);
    fold += float2(0.10, -0.16) * strain;
    float bend = inkNoise(fold * 2.75) - 0.5;
    float grain = inkNoise(fold * float2(12.0, 6.5)) - 0.5;
    half3 a = dyeAt(coord);
    half3 b = dyeAt(coord + float2(0.0, uGrid.y));
    half3 c = dyeAt(coord + float2(0.0, uGrid.y * 2.0));
    half mass = dot(a + b + c, half3(1.0));
    half contrast = half(0.54 + 0.46 * strain);
    half3 wa = mix(a, a * a, contrast);
    half3 wb = mix(b, b * b, contrast);
    half3 wc = mix(c, c * c, contrast);
    half sharp = half(smoothstep(0.26, 0.82, strain) * 0.65);
    wa *= mix(half3(1.0), a, sharp);
    wb *= mix(half3(1.0), b, sharp);
    wc *= mix(half3(1.0), c, sharp);
    half total = dot(wa + wb + wc, half3(1.0));
    half3 ink0 = mix(uOld0.rgb, uColor0.rgb, fresh);
    half3 ink1 = mix(uOld1.rgb, uColor1.rgb, fresh);
    half3 ink2 = mix(uOld2.rgb, uColor2.rgb, fresh);
    half3 ink3 = mix(uOld3.rgb, uColor3.rgb, fresh);
    half3 ink4 = mix(uOld4.rgb, uColor4.rgb, fresh);
    half3 ink5 = mix(uOld5.rgb, uColor5.rgb, fresh);
    half3 ink6 = mix(uOld6.rgb, uColor6.rgb, fresh);
    half3 ink7 = mix(uOld7.rgb, uColor7.rgb, fresh);
    half3 ink8 = mix(uOld8.rgb, uColor8.rgb, fresh);
    half3 carrier = mix(mix(ink0, ink2, half(uv.x)),
        mix(ink6, ink8, half(uv.x)), half(uv.y));
    half3 mesh = (wa.r * ink0 + wa.g * ink1 + wa.b * ink2 +
        wb.r * ink3 + wb.g * ink4 + wb.b * ink5 +
        wc.r * ink6 + wc.g * ink7 + wc.b * ink8 + carrier * half(0.045)) /
        (total + half(0.045));

    // The local composition traces ribbons even when two pigments have
    // similar colours. Only a few of the folds collect metallic sediment.
    float strand = float(dot(a - c, half3(0.32, -0.26, 0.14)) +
        dot(b, half3(-0.19, 0.23, -0.33)));
    float across = 0.55 * tracer + 0.31 * veil + 0.41 * strand + 0.16 * under
        + 0.13 * strain + 0.037 * grain;
    float clouds = inkNoise(float2(under, tracer) * 4.7 + fold * 0.8);
    half3 lower = mix(ink1, ink7, half(under + 0.5));
    half3 upper = mix(ink3, ink5, half(veil + 0.5));
    mesh = mix(mesh, lower, half(0.06 + 0.14 * clouds));
    mesh = mix(mesh, upper, half(0.055 + 0.14 * abs(veil) + 0.07 * strain));
    float concentration = clamp(float(mass), 0.0, 1.65);
    mesh *= half(1.08 - 0.08 * concentration - 0.06 * strain);
    mesh += half3(0.045, 0.052, 0.056) * half((1.0 - smoothstep(0.15, 1.0, concentration)) * clouds);
    float mineral = inkNoise(float2(across * 5.3, fold.y * 2.0));
    half3 textureBands = inkNoiseMap.eval(float2(across * 32.0, fold.y * 5.2)).rgb;
    half fiber = textureBands.g;
    half silk = textureBands.b;
    float band = abs(fract(across * 2.12 + 0.37 * bend + 0.17 * mineral) - 0.5);
    float dust = 1.0 - smoothstep(0.006, 0.079, band);
    float aa = inkGeometry.y;
    float thread = (1.0 - smoothstep(0.001, 0.018 + aa, band)) * (0.018 / (0.018 + aa));
    float deposit = (dust * (0.14 + 0.50 * fiber) + thread * 0.32)
        * smoothstep(0.14, 0.75, mineral + 0.14 * silk);
    float shadow = 1.0 - smoothstep(0.0, 0.064, abs(band - 0.093));
    half powder = inkNoiseMap.eval(float2(tracer + veil, under - tracer) * 32.0).b - 0.5;
    float light = 0.25 * strand + 0.095 * powder + 0.15 * grain + 0.102 * (fiber - 0.5)
                + 0.050 * (silk - 0.5) - 0.11 * shadow;
    mesh *= half(1.0 + detail * light);
    half3 metal = mix(half3(1.0, 0.76, 0.36), uShimmerAccent.rgb, half(0.19));
    float edge = clamp(1.0 - float(dot(a,a) + dot(b,b) + dot(c,c)) /
        max(0.01, float(mass * mass)), 0.0, 1.0);
    float suspension = smoothstep(0.46, 0.93, mineral) * (0.21 + 0.55 * grain + 0.30 * clouds);
    float seams = deposit * (0.55 + 1.25 * strain) + edge * strain * fiber;
    float pearl = smoothstep(0.40, 0.94, silk) * strain * (0.45 + veil);
    mesh = mix(mesh, metal, half(detail * (0.50 * suspension * 0.31 + 0.35 * seams * 1.28)));
    mesh += half3(0.065, 0.082, 0.088) * half(detail * pearl);
    float rim = 4.0 * cell * (1.0 - cell);
    mesh = mix(mesh, mix(ink2, ink6, half(0.5 + tracer)), half(0.57 * cell));
    mesh += metal * half(detail * (0.20 * rim + deposit * (0.065 * uTreble + 0.08 * cell + 0.36 * uPearl)));
    half luma = dot(mesh, half3(0.299, 0.587, 0.114));
    mesh = clamp(mix(half3(luma), mesh, half(1.04 + 0.065 * liveMix)), 0.0, 1.0);

    if (uIsDark > 0.5) {
        float topBoost = 1.0 - smoothstep(0.0, 0.94, uv.y) * 0.12;
        float glowPresence = clamp((0.91 + 0.07 * liveMix + 0.02 * uEnergy * fb) * topBoost * uIntensity, 0.50, 0.99);
        mesh = mix(uBaseColor.rgb, mesh, half(glowPresence));
        float bottomScrim = smoothstep(0.58, 0.99, uv.y) * 0.36;
        mesh = mix(mesh, half3(0.045, 0.045, 0.065), half(bottomScrim));
    } else {
        float topBoost = 1.0 - smoothstep(0.0, 0.94, uv.y) * 0.12;
        float glowPresence = clamp((0.82 + 0.09 * liveMix + 0.04 * uEnergy * fb) * topBoost * uIntensity, 0.44, 0.94);
        mesh = mix(uBaseColor.rgb, mesh, half(glowPresence));
        float bottomScrim = smoothstep(0.60, 0.99, uv.y) * 0.28;
        mesh = mix(mesh, half3(0.955, 0.96, 0.98), half(bottomScrim));
    }

    return half4(clamp(mesh, 0.0, 1.0), 1.0);
}
"""

// Hardware bilinear sampling replaces four procedural hashes per noise lookup.
private val inkNoiseTile by lazy {
    val random = kotlin.random.Random(1035)
    val pixels = IntArray(256 * 256) { random.nextInt() or 0xff000000.toInt() }
    Bitmap.createBitmap(pixels, 256, 256, Bitmap.Config.ARGB_8888)
}

private fun computeShimmerAccent(colors: List<Color>, baseColor: Color): Color {
    var best = colors.firstOrNull() ?: baseColor
    var bestScore = -1f
    for (i in 0 until 9) {
        val c = colors.getOrElse(i) { baseColor }
        val maxC = maxOf(c.red, c.green, c.blue)
        val minC = minOf(c.red, c.green, c.blue)
        val score = (maxC - minC) * 1.4f + (c.red + c.green + c.blue) * 0.25f
        if (score > bestScore) {
            bestScore = score
            best = c
        }
    }
    val lifted = Color(
        red = (best.red * 1.18f + 0.10f).coerceIn(0f, 1f),
        green = (best.green * 1.18f + 0.10f).coerceIn(0f, 1f),
        blue = (best.blue * 1.18f + 0.10f).coerceIn(0f, 1f),
        alpha = 1f
    )
    return lerp(lifted, Color.White, 0.25f)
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
                PlayerBackgroundStyle.FLUID_GLITTER -> FLUID_PAINT_AGSL
            })
        }
        val fluid = if (backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) {
            remember(activeShader) {
                val noise = BitmapShader(inkNoiseTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                noise.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
                activeShader.setInputShader("inkNoiseMap", noise)
            }
            rememberPaintTextures(phaseProvider, bassProvider, energyProvider, inkSeed, palette, preview)
        } else null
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
                    val budget = if (preview) 58000f * inkQuality.pixels / InkQuality.HIGH.pixels else inkQuality.pixels * (scene?.budget() ?: 1f)
                    val shortSide = 350f * kotlin.math.sqrt(budget / InkQuality.HIGH.pixels)
                    minOf(kotlin.math.sqrt(budget / (w * h)), shortSide / minOf(w, h), 1f)
                } else {
                    val scale = kotlin.math.sqrt(inkQuality.pixels.toFloat() / InkQuality.HIGH.pixels)
                    (440f / minOf(w, h)).coerceIn(0.25f, 1f) * scale
                }
            } else {
                1f
            }
            val targetW = if (hwAccelerated) (w * downscale).roundToInt().coerceAtLeast(1) else w.roundToInt().coerceAtLeast(1)
            val targetH = if (hwAccelerated) (h * downscale).roundToInt().coerceAtLeast(1) else h.roundToInt().coerceAtLeast(1)

            activeShader.setFloatUniform("uSize", targetW.toFloat(), targetH.toFloat())
            if (fluid == null) activeShader.setFloatUniform("uTime", phaseProvider())
            for (i in 0 until 9) {
                val c = colors.getOrElse(i) { baseColor }
                activeShader.setFloatUniform("uColor$i", c.red, c.green, c.blue, 1f)
            }
            activeShader.setFloatUniform("uBaseColor", baseColor.red, baseColor.green, baseColor.blue, 1f)
            if (backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) {
                activeShader.setFloatUniform(
                    "uShimmerAccent",
                    shimmerAccent.red,
                    shimmerAccent.green,
                    shimmerAccent.blue,
                    1f
                )
                for (i in 0 until 9) {
                    val old = palette.previous[i]
                    activeShader.setFloatUniform("uOld$i", old.red, old.green, old.blue, 1f)
                }
                activeShader.setFloatUniform("inkGeometry",
                    (targetH.toFloat() / targetW).coerceIn(.38f, 2.08f),
                    (2.12f / targetW).coerceIn(.003f, .03f))
                requireNotNull(fluid).bind(activeShader)
                activeShader.setFloatUniform("uTreble", trebleProvider())
            }
            activeShader.setFloatUniform("uVibrancy", currentVibrancy)
            activeShader.setFloatUniform("uEnergy", currentEnergy)
            activeShader.setFloatUniform("uFlowBlend", currentFlowBlend)
            activeShader.setFloatUniform("uIntensity", currentIntensity)
            activeShader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)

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
                    renderNode.setPosition(0, 0, targetW, targetH)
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


// Three triplets of concentrations per atlas. Only the worker touches the
// numerical buffers. Two completed states are sampled together by the GPU.
@androidx.annotation.RequiresApi(33)
private class PaintTextures(cols: Int, rows: Int, seed: Int) {
    val fluid = PaintFluid(cols, rows, seed)
    private val reconstruction = InkReconstruction(cols, rows)
    private val width = reconstruction.width
    private val height = reconstruction.height
    private val red = FloatArray(width * height)
    private val green = FloatArray(width * height)
    private val blue = FloatArray(width * height)
    private val pixels = IntArray(width * height * 5)
    private val maps = Array(2) { Bitmap.createBitmap(width, height * 5, Bitmap.Config.ARGB_8888) }
    private val shaders = maps.map {
        BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }
    }
    private var current by mutableIntStateOf(0)
    private val pearl = FloatArray(2)
    private val grains = Array(2) { fluid.flecks.copyOf() }
    private val points = Array(8) { FloatArray(fluid.flecks.size) }
    private val counts = IntArray(points.size)
    private val detail = FloatArray(2) { 1f }
    private val gold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xffffce82.toInt()
        strokeCap = Paint.Cap.ROUND
    }
    var blend by mutableFloatStateOf(1f)
        private set
    fun position(fraction: Float) {
        blend = fraction
    }

    init {
        pack()
        for (map in maps) map.setPixels(pixels, 0, width, 0, 0, width, height * 5)
    }

    fun pack() {
        for (k in 0..2) {
            packLayer(k, fluid.pigments[k * 3], fluid.pigments[k * 3 + 1], fluid.pigments[k * 3 + 2])
        }
        packLayer(3, fluid.fibers, fluid.cells, fluid.fresh)
        packLayer(4, fluid.deep, fluid.surface, fluid.folds)
    }

    private fun packLayer(layer: Int, r: FloatArray, g: FloatArray, b: FloatArray) {
        reconstruction.expand(r, red)
        reconstruction.expand(g, green)
        reconstruction.expand(b, blue)
        val offset = layer * width * height
        for (i in red.indices) {
            pixels[offset + i] = (255 shl 24) or ((red[i] * 255f).roundToInt() shl 16) or
                ((green[i] * 255f).roundToInt() shl 8) or (blue[i] * 255f).roundToInt()
        }
    }

    fun drawGrains(canvas: android.graphics.Canvas, w: Float, h: Float, treble: Float, intensity: Float, budget: Float) {
        val old = grains[1 - current]
        val next = grains[current]
        val t = blend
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
        current = 1 - current
        maps[current].setPixels(pixels, 0, width, 0, 0, width, height * 5)
        fluid.flecks.copyInto(grains[current])
        pearl[current] = fluid.release
        detail[current] = fluid.current.detail
    }

    fun bind(shader: RuntimeShader) {
        shader.setFloatUniform("uGrid", width.toFloat(), height.toFloat())
        val pulse = pearl[1 - current] + (pearl[current] - pearl[1 - current]) * blend
        shader.setFloatUniform("uPearl", 4f * pulse * (1f - pulse))
        shader.setFloatUniform("uBlend", blend)
        shader.setInputShader("previousInk", shaders[1 - current])
        shader.setInputShader("currentInk", shaders[current])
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
    val phase by rememberUpdatedState(phaseProvider)
    val bass by rememberUpdatedState(bassProvider)
    val energy by rememberUpdatedState(energyProvider)
    val textures = remember(preview, inkSeed) {
        if (preview) PaintTextures(28, 48, inkSeed) else PaintTextures(36, 72, inkSeed)
    }
    val history by rememberUpdatedState(palette)
    LaunchedEffect(textures) {
        textures.fluid.palette(history.key)
        var previousPhase = phase()
        snapshotFlow { phase() }.collect { currentPhase ->
            val seconds = inkElapsed(currentPhase - previousPhase)
            previousPhase = currentPhase
            if (seconds <= 0f) return@collect
            if (!textures.fluid.needsStep(seconds)) {
                textures.fluid.advance(seconds, 0f, 0f)
                textures.position(textures.fluid.fraction)
                return@collect
            }
            val impulse = bass()
            val motion = energy()
            val track = history.key
            val advanced = withContext(Dispatchers.Default) {
                textures.fluid.palette(track)
                val before = textures.fluid.travel
                textures.fluid.advance(seconds, impulse, motion)
                if (textures.fluid.travel == before) return@withContext false
                textures.pack()
                true
            }
            if (advanced) textures.publish()
            // Render the residual simulated time, even between very distant steps on pause.
            textures.position(textures.fluid.fraction)
        }
    }
    return textures
}
