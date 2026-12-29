package io.github.audiz.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

internal const val FLUID_PAINT_SHADER = """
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
uniform float uIntensity;
uniform float uIsDark;
uniform shader previousInk;
uniform shader currentInk;
uniform float2 uGrid;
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
    if (uBlend >= 1.0) return currentInk.eval(coord).rgb;
    if (uBlend <= 0.0) return previousInk.eval(coord).rgb;
    return mix(previousInk.eval(coord).rgb, currentInk.eval(coord).rgb, half(uBlend));
}

uniform shader inkNoiseMap;
uniform float2 inkGeometry;

half3 inkNoise(float2 p) {
    // Rotate the sampling lattice away from the advected folds.
    return inkNoiseMap.eval(float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) + 32.5).rgb;
}

half4 main(float2 fragCoord) {
    float2 uv = clamp(fragCoord / max(uSize, float2(1.0)), 0.0, 1.0);
    float liveMix = clamp((uVibrancy - 0.86) / 0.14, 0.0, 1.0);
    float detail = 1.0 - 0.64 * smoothstep(0.50, 0.88, uv.y);

    float2 coord = uv * (uGrid - 5.0) + 2.5;
    half3 material = dyeAt(coord + float2(0.0, uGrid.y * 3.0));
    half3 layers = dyeAt(coord + float2(0.0, uGrid.y * 4.0));
    float under = float(layers.r) - 0.5;
    float veil = float(layers.g) - 0.5;
    float strain = float(layers.b);
    float boundary = smoothstep(0.13, 0.66, float(material.g));
    float stretch = smoothstep(0.18, 0.68, strain);
    float tracer = float(material.r) - 0.5;
    half fresh = material.b;
    float2 p = (uv - 0.5) * float2(1.0, inkGeometry.x);
    // Anchor the fine structure in transported material coordinates.
    float2 fold = p * 0.32 + float2(tracer + 0.48 * under, veil - 0.37 * tracer);
    fold += float2(0.10, -0.16) * strain;
    half3 broadNoise = inkNoise(fold * 2.75);
    float bend = broadNoise.r - 0.5;
    half3 foldsNoise = inkNoise(fold * float2(12.0, 6.5));
    float mottle = foldsNoise.r - 0.5;
    half3 a = dyeAt(coord);
    half3 b = dyeAt(coord + float2(0.0, uGrid.y));
    half3 c = dyeAt(coord + float2(0.0, uGrid.y * 2.0));
    half mass = dot(a + b + c, half3(1.0));
    half3 peaks = max(max(a, b), c);
    half peak = max(max(peaks.r, peaks.g), peaks.b);
    float dominance = float(peak) / max(float(mass), 0.01);
    float seam = boundary * (0.32 + 0.68 * stretch);
    // Relative weights keep the sharpening independent of the total paint mass.
    half3 ra = a / max(peak, half(0.01));
    half3 rb = b / max(peak, half(0.01));
    half3 rc = c / max(peak, half(0.01));
    half sharp = half(0.48 + 0.52 * seam);
    half3 wa = a * mix(half3(1.0), ra * ra * ra, sharp);
    half3 wb = b * mix(half3(1.0), rb * rb * rb, sharp);
    half3 wc = c * mix(half3(1.0), rc * rc * rc, sharp);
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
        + 0.13 * strain + 0.037 * mottle;
    float clouds = broadNoise.b;
    half3 lower = mix(ink1, ink7, half(under + 0.5));
    half3 upper = mix(ink3, ink5, half(veil + 0.5));
    float layerOpacity = 1.0 - 0.65 * max(seam, smoothstep(0.48, 0.90, dominance));
    // The moving veil hides the slower pigment. Stretch lights its crest
    // and shades the opposite side without tracing another line at the seam.
    float cover = smoothstep(-0.30, 0.30, veil);
    float exposed = (1.0 - cover) * (0.70 + 0.60 * under);
    float relief = 0.12 * stretch * (2.0 * cover - 1.0) - 0.10 * exposed;
    mesh = mix(mesh, lower, half(layerOpacity * (0.045 + 0.08 * clouds + 0.15 * exposed)));
    mesh = mix(mesh, upper, half(layerOpacity * (0.035 + cover * (0.12 + 0.10 * stretch))));
    float concentration = clamp(float(mass), 0.0, 1.65);
    mesh *= half(1.035 - 0.045 * concentration - 0.035 * strain + detail * relief);
    float wash = (1.0 - smoothstep(0.15, 1.0, concentration)) * clouds * cover;
    mesh += half3(0.030, 0.035, 0.038) * half(wash);
    float mineral = inkNoise(float2(across * 5.3, fold.y * 2.0)).r;
    // The two labels are carried by the flow. Their contours stretch into
    // ribbons without a screen-space offset or a separate animation clock.
    float2 labels = float2(tracer + 0.35 * strand, veil - 0.24 * tracer);
    half3 textureBands = inkNoise(labels * float2(30.0, 24.0));
    // A dense mixture still has body even when no individual dye dominates.
    float body = smoothstep(0.35, 0.95, mix(float(peak), min(concentration, 1.0), 0.55));
    // R minus its low-pass copy in G isolates fine pigment in one lookup.
    float speckle = float(textureBands.r - textureBands.g);
    float resolve = 1.0 - 0.86 * smoothstep(0.009, 0.024, inkGeometry.y * (1.0 + strain));
    // Tight folds and pigment boundaries can cross a texel between frames.
    float pigment = speckle * (0.055 + 0.165 * body) * resolve * (1.0 - 0.50 * max(boundary, stretch));
    // Keep the metal on the coarser folds when the pigment scale changes.
    half fiber = mix(half(0.5), foldsNoise.g, half(resolve));
    half silk = mix(half(0.5), foldsNoise.b, half(resolve));
    float band = abs(fract(across * 2.12 + 0.37 * bend + 0.17 * mineral) - 0.5);
    // Break the metallic outline into pockets along the fold.
    float aa = inkGeometry.y * (0.80 + 0.80 * strain);
    float dust = 1.0 - smoothstep(0.012, 0.105 + aa, band);
    float pockets = smoothstep(0.36, 0.82, mineral + 0.42 * (silk - 0.5));
    float deposit = dust * (0.11 + 0.31 * fiber) * pockets;
    float shadow = pockets * (1.0 - smoothstep(0.0, 0.064, abs(band - 0.105)));
    float light = 0.28 * strand + 0.13 * mottle + 0.068 * (fiber - 0.5)
                + 0.075 * (silk - 0.5) - 0.09 * shadow;
    // Two nested bands follow the pigment interface. Material coordinates
    // vary their position and brightness as the pigments stretch.
    float veinDistance = abs(dominance - (0.62 + 0.08 * bend));
    float shoulder = 1.0 - smoothstep(0.034, 0.076 + aa, veinDistance);
    float lineWidth = 0.019 + aa;
    float coreAttenuation = 0.019 / lineWidth;
    float core = (1.0 - smoothstep(0.004, lineWidth, veinDistance)) * coreAttenuation;
    // At small render sizes the broadened core loses peak brightness. Fade
    // the shoulder with it so it cannot hide the light center in previews.
    float shoulderAttenuation = mix(1.0, coreAttenuation, smoothstep(0.014, 0.019, aa));
    float vein = seam * smoothstep(0.20, 0.90, mineral + 0.23 * float(silk));
    float seamLight = vein * (core * 0.36 - shoulder * 0.18 * shoulderAttenuation);
    mesh *= half(1.0 + detail * (light + pigment) + seamLight);
    half3 metal = mix(half3(1.0, 0.76, 0.36), uShimmerAccent.rgb, half(0.19));
    float edge = clamp(1.0 - float(dot(a,a) + dot(b,b) + dot(c,c)) /
        max(0.01, float(mass * mass)), 0.0, 1.0);
    // The fine gold has its own moving coordinates. Isolate small peaks
    // against the prefiltered channel and soften them in reduced buffers.
    float2 drift = float2(tracer + 0.28 * strand, veil - 0.23 * tracer);
    half3 flakes = inkNoise(drift * float2(76.0, 54.0));
    float sparks = smoothstep(0.025, 0.33, float(flakes.r - flakes.g));
    // Soften only the brightest peaks on tightly stretched folds.
    sparks -= 0.55 * stretch * max(sparks - 0.55, 0.0);
    float cluster = (0.38 + 0.62 * pockets) * (0.19 + 0.54 * boundary + 0.27 * dust);
    float powder = cluster * mix(0.10, sparks, resolve) * (0.15 + 0.16 * body);
    float suspension = smoothstep(0.46, 0.93, mineral) * (0.21 + 0.55 * mottle + 0.30 * clouds);
    float seams = deposit * (0.55 + 1.25 * strain) + edge * strain * fiber;
    float pearl = smoothstep(0.40, 0.94, silk) * strain * (0.45 + veil);
    float gold = detail * (0.108 * suspension + 0.50 * seams + powder);
    mesh = mix(mesh, metal, half(min(gold, 0.82)));
    mesh += half3(0.065, 0.082, 0.088) * half(detail * pearl);
    mesh += metal * half(detail * deposit * 0.36 * uPearl);
    half luma = dot(mesh, half3(0.299, 0.587, 0.114));
    mesh = clamp(mix(half3(luma), mesh, half(1.04 + 0.065 * liveMix + 0.14 * boundary)), 0.0, 1.0);
    // Restore some of the mixture's own chroma where two pigments compete.
    // Scale along the existing hue and stop before any RGB channel clips.
    half maximum = max(max(mesh.r, mesh.g), mesh.b);
    half minimum = min(min(mesh.r, mesh.g), mesh.b);
    float saturation = float(maximum - minimum) / max(float(maximum), 0.01);
    float competition = smoothstep(0.38, 0.49, dominance) * (1.0 - smoothstep(0.58, 0.72, dominance));
    float restore = 0.74 * boundary * competition * (1.0 - smoothstep(0.14, 0.40, saturation));
    if (restore > 0.0) {
        half mixedLuma = dot(mesh, half3(0.299, 0.587, 0.114));
        half gamutLimit = min((1.0 - mixedLuma) / max(maximum - mixedLuma, half(0.001)),
            mixedLuma / max(mixedLuma - minimum, half(0.001)));
        half scale = min(half(1.0 + restore), max(half(1.0), gamutLimit));
        mesh = mix(half3(mixedLuma), mesh, scale);
    }

    if (uIsDark > 0.5) {
        float topBoost = 1.0 - smoothstep(0.0, 0.94, uv.y) * 0.12;
        float glowPresence = clamp((0.91 + 0.07 * liveMix) * topBoost * uIntensity, 0.50, 0.99);
        mesh = mix(uBaseColor.rgb, mesh, half(glowPresence));
        float bottomScrim = smoothstep(0.58, 0.99, uv.y) * 0.36;
        mesh = mix(mesh, half3(0.045, 0.045, 0.065), half(bottomScrim));
    } else {
        float topBoost = 1.0 - smoothstep(0.0, 0.94, uv.y) * 0.12;
        float glowPresence = clamp((0.82 + 0.09 * liveMix) * topBoost * uIntensity, 0.44, 0.94);
        mesh = mix(uBaseColor.rgb, mesh, half(glowPresence));
        float bottomScrim = smoothstep(0.60, 0.99, uv.y) * 0.28;
        mesh = mix(mesh, half3(0.955, 0.96, 0.98), half(bottomScrim));
    }

    return half4(clamp(mesh, 0.0, 1.0), 1.0);
}
"""

internal fun computeShimmerAccent(colors: List<Color>, baseColor: Color): Color {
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

internal fun inkRenderScale(width: Float, height: Float, quality: InkQuality, preview: Boolean, sceneBudget: Float): Float {
    val budget = if (preview) 58_000f * quality.pixels / InkQuality.HIGH.pixels else quality.pixels * sceneBudget
    val shortSide = 350f * sqrt(budget / InkQuality.HIGH.pixels)
    return minOf(sqrt(budget / (width * height)), shortSide / min(width, height), 1f)
}

internal fun inkEdgeWidth(width: Int, height: Int): Float =
    (2.8f / minOf(width, height)).coerceIn(.004f, .036f)

internal const val INK_NOISE_SIZE = 64

internal fun createInkNoise(): IntArray {
    val size = INK_NOISE_SIZE
    val random = Random(1035)
    val pixels = IntArray(size * size) { random.nextInt() or 0xff000000.toInt() }
    // Wrap every tap, including the corners. The low-pass copy in G
    // lets the shader isolate fine detail in a single bilinear lookup.
    fun red(x: Int, y: Int) = pixels[y * size + x] ushr 16 and 255
    return IntArray(pixels.size) { i ->
        val x = i % size
        val y = i / size
        val left = (x + size - 1) % size
        val right = (x + 1) % size
        val above = (y + size - 1) % size
        val below = (y + 1) % size
        val corners = red(left, above) + red(left, below) + red(right, above) + red(right, below)
        val sides = red(left, y) + red(right, y) + red(x, above) + red(x, below)
        val green = (corners + 2 * sides + 4 * red(x, y) + 8) / 16
        val blue = ((pixels[above * size + x] and 255) + 2 * (pixels[i] and 255) +
            (pixels[below * size + x] and 255)) / 4
        (pixels[i] and 0xffff0000.toInt()) or (green shl 8) or blue
    }
}
