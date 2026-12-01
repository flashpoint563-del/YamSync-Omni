package io.github.audiz.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import io.github.audiz.dsp.AudioVisualizer
import kotlinx.coroutines.isActive

/**
 * 💡 Цветовая палитра обложки:
 * - left / right / center — яркие акцентные цвета (для Ambilight, спектра и тонких акцентов UI)
 * - dominant1 / dominant2 / dominant3 — основные (преобладающие по площади) оттенки обложки
 * - topLeft / topRight / bottomLeft / bottomRight — пространственные цвета 4 углов обложки
 * - meshColors — сетка 3×3 (9 точек отбора: TL, TC, TR, ML, C, MR, BL, BC, BR) для точного продолжения обложки в фоне
 */
data class AmbilightPalette(
    val left: Color,
    val right: Color,
    val center: Color,
    val dominant1: Color = center,
    val dominant2: Color = left,
    val dominant3: Color = right,
    val topLeft: Color = dominant1,
    val topRight: Color = dominant2,
    val bottomLeft: Color = dominant3,
    val bottomRight: Color = center,
    val meshColors: List<Color> = listOf(
        topLeft,
        lerp(topLeft, topRight, 0.5f),
        topRight,
        lerp(topLeft, bottomLeft, 0.5f),
        center,
        lerp(topRight, bottomRight, 0.5f),
        bottomLeft,
        lerp(bottomLeft, bottomRight, 0.5f),
        bottomRight,
    ),
    val fluidAccents: List<Color> = emptyList(),
)

private val ambilightCacheLock = Any()
private val ambilightPaletteCache = mutableMapOf<ImageBitmap, AmbilightPalette>()

/**
 * 🎨 Извлечение акцентных цветов и преобладающих основных оттенков из обложки альбома.
 */
fun extractAmbilightPalette(
    bitmap: ImageBitmap?,
    coverUri: String? = null
): AmbilightPalette? {
    if (bitmap == null) return null
    if (!coverUri.isNullOrBlank()) {
        CoverImageLoader.getCachedPalette(coverUri)?.let { return it }
    }
    io.github.audiz.synchronized(ambilightCacheLock) { ambilightPaletteCache[bitmap] }?.let { return it }

    return runCatching {
        val pixelMap = bitmap.toPixelMap()
        val w = pixelMap.width
        val h = pixelMap.height
        if (w <= 0 || h <= 0) return null

        fun findVibrantInRegion(minX: Int, maxX: Int): Color {
            var bestScore = 0f
            var bestColor = Color.Transparent
            val stepX = ((maxX - minX) / 14).coerceAtLeast(1)
            val stepY = (h / 14).coerceAtLeast(1)

            for (x in minX until maxX step stepX) {
                for (y in 0 until h step stepY) {
                    val c = pixelMap[x, y]
                    val rf = c.red
                    val gf = c.green
                    val bf = c.blue

                    val maxVal = maxOf(rf, gf, bf)
                    val minVal = minOf(rf, gf, bf)
                    val delta = maxVal - minVal
                    val saturation = if (maxVal > 0.05f) delta / maxVal else 0f
                    val brightness = maxVal

                    // Отсеиваем слишком тёмные или блеклые пиксели (рамки/фон)
                    if (brightness in 0.15f..0.98f && saturation > 0.20f) {
                        val score = saturation * brightness
                        if (score > bestScore) {
                            bestScore = score
                            bestColor = c
                        }
                    }
                }
            }
            return if (bestScore > 0f) bestColor else pixelMap[minX + (maxX - minX) / 2, h / 2]
        }

        val leftColor = findVibrantInRegion(0, w / 2)
        val rightColor = findVibrantInRegion(w / 2, w)
        val centerColor = pixelMap[w / 2, h / 2]

        // Гистограмма основных (доминантных) оттенков обложки 8×8×8
        val bucketCount = 512
        val weightSum = FloatArray(bucketCount)
        val rSum = FloatArray(bucketCount)
        val gSum = FloatArray(bucketCount)
        val bSum = FloatArray(bucketCount)

        val gridCols = 18
        val gridRows = 18
        for (gx in 0 until gridCols) {
            val px = ((gx + 0.5f) / gridCols * w).toInt().coerceIn(0, w - 1)
            for (gy in 0 until gridRows) {
                val py = ((gy + 0.5f) / gridRows * h).toInt().coerceIn(0, h - 1)
                val c = pixelMap[px, py]
                if (c.alpha < 0.2f) continue

                val maxCh = maxOf(c.red, c.green, c.blue)
                val minCh = minOf(c.red, c.green, c.blue)
                // Чуть снижаем вес экстремально чёрных/белых рамок, но сохраняем реальные тёмные/светлые тона обложки
                val sampleWeight = when {
                    maxCh < 0.045f || minCh > 0.96f -> 0.45f
                    else -> 1.0f
                }

                val rb = (c.red * 7.99f).toInt().coerceIn(0, 7)
                val gb = (c.green * 7.99f).toInt().coerceIn(0, 7)
                val bb = (c.blue * 7.99f).toInt().coerceIn(0, 7)
                val idx = (rb shl 6) or (gb shl 3) or bb

                weightSum[idx] += sampleWeight
                rSum[idx] += c.red * sampleWeight
                gSum[idx] += c.green * sampleWeight
                bSum[idx] += c.blue * sampleWeight
            }
        }

        val sortedBuckets = (0 until bucketCount)
            .filter { weightSum[it] > 0f }
            .sortedByDescending { weightSum[it] }

        fun bucketColor(idx: Int): Color {
            val tw = weightSum[idx].coerceAtLeast(0.001f)
            return Color(
                red = (rSum[idx] / tw).coerceIn(0f, 1f),
                green = (gSum[idx] / tw).coerceIn(0f, 1f),
                blue = (bSum[idx] / tw).coerceIn(0f, 1f),
                alpha = 1f
            )
        }

        fun colorDistSq(a: Color, b: Color): Float {
            val dr = a.red - b.red
            val dg = a.green - b.green
            val db = a.blue - b.blue
            return dr * dr + dg * dg + db * db
        }

        val dominant1 = sortedBuckets.firstOrNull()?.let { bucketColor(it) } ?: centerColor

        val dominant2 = sortedBuckets
            .asSequence()
            .map { bucketColor(it) }
            .firstOrNull { colorDistSq(it, dominant1) >= 0.025f }
            ?: run {
                val luma = dominant1.red * 0.299f + dominant1.green * 0.587f + dominant1.blue * 0.114f
                if (luma < 0.5f) {
                    lerp(dominant1, Color(0xFFB8C0D0), 0.22f)
                } else {
                    lerp(dominant1, Color(0xFF282C38), 0.22f)
                }
            }

        val dominant3 = sortedBuckets
            .asSequence()
            .map { bucketColor(it) }
            .firstOrNull { colorDistSq(it, dominant1) >= 0.022f && colorDistSq(it, dominant2) >= 0.022f }
            ?: lerp(
                lerp(dominant1, dominant2, 0.5f),
                leftColor,
                0.24f
            )

        // 9-зонный пространственный отбор (сетка 3×3) с квантованием 6×6×6:
        // гладкие градиенты (например небо) объединяются в плотные кластеры, а тёмная виньетка/рамка
        // не заглушает яркие области внутри той же зоны.
        val zoneBuckets = 216
        val zWeightSum = FloatArray(zoneBuckets)
        val zRSum = FloatArray(zoneBuckets)
        val zGSum = FloatArray(zoneBuckets)
        val zBSum = FloatArray(zoneBuckets)

        fun extractZoneColor(
            xStartFrac: Float,
            xEndFrac: Float,
            yStartFrac: Float,
            yEndFrac: Float,
            fallback: Color
        ): Color {
            zWeightSum.fill(0f)
            zRSum.fill(0f)
            zGSum.fill(0f)
            zBSum.fill(0f)

            val qCols = 10
            val qRows = 10
            for (gx in 0 until qCols) {
                val fx = xStartFrac + ((gx + 0.5f) / qCols) * (xEndFrac - xStartFrac)
                val px = (fx * w).toInt().coerceIn(0, w - 1)
                for (gy in 0 until qRows) {
                    val fy = yStartFrac + ((gy + 0.5f) / qRows) * (yEndFrac - yStartFrac)
                    val py = (fy * h).toInt().coerceIn(0, h - 1)
                    val c = pixelMap[px, py]
                    if (c.alpha < 0.2f) continue

                    val maxCh = maxOf(c.red, c.green, c.blue)
                    val minCh = minOf(c.red, c.green, c.blue)
                    val chroma = maxCh - minCh
                    val sampleWeight = when {
                        maxCh < 0.20f -> 0.32f + 0.55f * (maxCh / 0.20f)
                        minCh > 0.95f -> 0.45f
                        else -> 1.0f + 1.4f * chroma
                    }

                    val rb = (c.red * 5.99f).toInt().coerceIn(0, 5)
                    val gb = (c.green * 5.99f).toInt().coerceIn(0, 5)
                    val bb = (c.blue * 5.99f).toInt().coerceIn(0, 5)
                    val idx = rb * 36 + gb * 6 + bb

                    zWeightSum[idx] += sampleWeight
                    zRSum[idx] += c.red * sampleWeight
                    zGSum[idx] += c.green * sampleWeight
                    zBSum[idx] += c.blue * sampleWeight
                }
            }

            // Учитываем соседние оттенки 3×3×3 при выборе победителя, чтобы плавные градиенты
            // (например небо) не проигрывали плоским тёмным областям
            var bestIdx = -1
            var bestScore = 0f
            for (r in 0 until 6) {
                for (g in 0 until 6) {
                    for (b in 0 until 6) {
                        val centerIdx = r * 36 + g * 6 + b
                        val centerW = zWeightSum[centerIdx]
                        if (centerW <= 0f) continue
                        var neighborScore = centerW
                        for (dr in -1..1) {
                            val nr = r + dr
                            if (nr !in 0..5) continue
                            for (dg in -1..1) {
                                val ng = g + dg
                                if (ng !in 0..5) continue
                                for (db in -1..1) {
                                    val nb = b + db
                                    if (nb !in 0..5 || (dr == 0 && dg == 0 && db == 0)) continue
                                    neighborScore += zWeightSum[nr * 36 + ng * 6 + nb] * 0.35f
                                }
                            }
                        }
                        if (neighborScore > bestScore) {
                            bestScore = neighborScore
                            bestIdx = centerIdx
                        }
                    }
                }
            }
            if (bestIdx < 0) return fallback
            val tw = zWeightSum[bestIdx].coerceAtLeast(0.001f)
            return Color(
                red = (zRSum[bestIdx] / tw).coerceIn(0f, 1f),
                green = (zGSum[bestIdx] / tw).coerceIn(0f, 1f),
                blue = (zBSum[bestIdx] / tw).coerceIn(0f, 1f),
                alpha = 1f
            )
        }

        val tl = extractZoneColor(0.03f, 0.35f, 0.03f, 0.35f, dominant1)
        val tc = extractZoneColor(0.34f, 0.66f, 0.03f, 0.35f, dominant1)
        val tr = extractZoneColor(0.65f, 0.97f, 0.03f, 0.35f, dominant2)

        val ml = extractZoneColor(0.03f, 0.35f, 0.34f, 0.66f, leftColor)
        val mc = extractZoneColor(0.34f, 0.66f, 0.34f, 0.66f, centerColor)
        val mr = extractZoneColor(0.65f, 0.97f, 0.34f, 0.66f, rightColor)

        val bl = extractZoneColor(0.03f, 0.35f, 0.65f, 0.97f, dominant3)
        val bc = extractZoneColor(0.34f, 0.66f, 0.65f, 0.97f, dominant3)
        val br = extractZoneColor(0.65f, 0.97f, 0.65f, 0.97f, dominant2)

        // Выделение ярких акцентных пятен (неоновые буквы, детали арта на тёмном фоне) для «Жидких красок»
        val accentWeight = FloatArray(bucketCount)
        val accentHits = IntArray(bucketCount)
        val accentR = FloatArray(bucketCount)
        val accentG = FloatArray(bucketCount)
        val accentB = FloatArray(bucketCount)

        val scanCols = 24
        val scanRows = 24
        for (gx in 0 until scanCols) {
            val px = ((gx + 0.5f) / scanCols * w).toInt().coerceIn(0, w - 1)
            for (gy in 0 until scanRows) {
                val py = ((gy + 0.5f) / scanRows * h).toInt().coerceIn(0, h - 1)
                val c = pixelMap[px, py]
                if (c.alpha < 0.4f) continue

                val maxCh = maxOf(c.red, c.green, c.blue)
                val minCh = minOf(c.red, c.green, c.blue)
                val chroma = maxCh - minCh
                val sat = if (maxCh > 0.05f) chroma / maxCh else 0f
                if (maxCh !in 0.20f..0.995f || sat < 0.22f || chroma < 0.14f) continue

                val wSample = chroma * (0.5f + sat) * (0.5f + 0.5f * maxCh)
                val rb = (c.red * 7.99f).toInt().coerceIn(0, 7)
                val gb = (c.green * 7.99f).toInt().coerceIn(0, 7)
                val bb = (c.blue * 7.99f).toInt().coerceIn(0, 7)
                val idx = (rb shl 6) or (gb shl 3) or bb

                accentHits[idx]++
                accentWeight[idx] += wSample
                accentR[idx] += c.red * wSample
                accentG[idx] += c.green * wSample
                accentB[idx] += c.blue * wSample
            }
        }

        val minHits = if ((0 until bucketCount).any { accentHits[it] >= 2 }) 2 else 1
        val accentCandidates = (0 until bucketCount)
            .filter { accentHits[it] >= minHits && accentWeight[it] > 0f }
            .sortedByDescending { accentWeight[it] }
            .map { idx ->
                val tw = accentWeight[idx].coerceAtLeast(0.001f)
                Color(
                    red = (accentR[idx] / tw).coerceIn(0f, 1f),
                    green = (accentG[idx] / tw).coerceIn(0f, 1f),
                    blue = (accentB[idx] / tw).coerceIn(0f, 1f),
                    alpha = 1f
                )
            }

        val fluidAccents = mutableListOf<Color>()
        for (candidate in accentCandidates) {
            if (fluidAccents.none { colorDistSq(it, candidate) < 0.055f }) {
                fluidAccents += candidate
                if (fluidAccents.size >= 5) break
            }
        }

        val palette = AmbilightPalette(
            left = leftColor,
            right = rightColor,
            center = centerColor,
            dominant1 = dominant1,
            dominant2 = dominant2,
            dominant3 = dominant3,
            topLeft = tl,
            topRight = tr,
            bottomLeft = bl,
            bottomRight = br,
            meshColors = listOf(tl, tc, tr, ml, mc, mr, bl, bc, br),
            fluidAccents = fluidAccents,
        )
        io.github.audiz.synchronized(ambilightCacheLock) {
            ambilightPaletteCache[bitmap] = palette
        }
        palette
    }.getOrNull()
}

/**
 * 🎛️ Неоновый спектральный визуализатор Winamp Pro вдоль нижнего края обложки альбома
 */
@Composable
fun CoverSpectrumVisualizer(
    isPlaying: Boolean,
    glowLeft: Color,
    glowRight: Color,
    onOpenEqualizer: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val isObscured = LocalBackdropObscured.current
    val effectivePlaying = isPlaying && !isObscured
    val frameState = remember {
        mutableStateOf(AudioVisualizer.advanceSpectrumFrame(0.016f, effectivePlaying))
    }

    LaunchedEffect(effectivePlaying) {
        if (!effectivePlaying) {
            frameState.value = AudioVisualizer.advanceSpectrumFrame(0.016f, false)
        } else {
            var lastTimeNs = 0L
            while (isActive) {
                withFrameNanos { nowNs ->
                    val dt = if (lastTimeNs > 0L) {
                        ((nowNs - lastTimeNs) / 1_000_000_000f).coerceIn(0.005f, 0.05f)
                    } else 0.016f
                    lastTimeNs = nowNs
                    frameState.value = AudioVisualizer.advanceSpectrumFrame(dt, true)
                }
            }
        }
    }

    val numBars = AudioVisualizer.SPECTRUM_BAND_COUNT

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(78.dp)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0x33080C16),
                        Color(0x99080C16),
                        Color(0xDE080C16)
                    )
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = onOpenEqualizer != null,
                onClick = { onOpenEqualizer?.invoke() }
            )
            .pointerHoverIcon(if (onOpenEqualizer != null) PointerIcon.Hand else PointerIcon.Default)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        ) {
            val frame = frameState.value
            val barLevels = frame.levels
            val capLevels = frame.peakCaps
            val totalW = size.width
            val maxH = size.height
            if (totalW <= 0f || maxH <= 0f) return@Canvas

            val spacing = if (numBars >= 25) 2.dp.toPx() else 4.dp.toPx()
            val availableW = totalW - 16.dp.toPx()
            val barW = ((availableW - (numBars - 1) * spacing) / numBars).coerceIn(2.5f.dp.toPx(), 14.dp.toPx())
            val totalBarsW = numBars * barW + (numBars - 1) * spacing
            val startX = (totalW - totalBarsW) / 2f
            val peakH = 2.dp.toPx()

            val barBrush = Brush.horizontalGradient(
                colors = listOf(
                    glowLeft.copy(alpha = 0.92f),
                    glowRight.copy(alpha = 0.92f)
                ),
                startX = startX,
                endX = startX + totalBarsW
            )

            for (i in 0 until numBars) {
                val level = if (i < barLevels.size) barLevels[i] else AudioVisualizer.RESTING_LEVEL
                val h = (maxH * level.coerceIn(0.08f, 1f)).coerceAtLeast(barW)
                val x = startX + i * (barW + spacing)
                val y = maxH - h

                if (i == 0 || i == numBars - 1) {
                    val cornerR = (barW * 0.75f).coerceAtMost(h)
                    val roundRect = RoundRect(
                        x,
                        y,
                        x + barW,
                        y + h,
                        CornerRadius.Zero,
                        CornerRadius.Zero,
                        if (i == numBars - 1) CornerRadius(cornerR, cornerR) else CornerRadius.Zero,
                        if (i == 0) CornerRadius(cornerR, cornerR) else CornerRadius.Zero
                    )
                    val barPath = Path().apply {
                        addRoundRect(roundRect)
                    }
                    drawPath(
                        path = barPath,
                        brush = barBrush
                    )
                } else {
                    drawRect(
                        brush = barBrush,
                        topLeft = Offset(x, y),
                        size = Size(barW, h)
                    )
                }

                val capLevel = if (i < capLevels.size) capLevels[i].coerceAtLeast(level) else level
                val targetPeakY = (maxH - (maxH * capLevel.coerceIn(0.08f, 1f))).coerceIn(0f, maxH - peakH)
                val peakY = targetPeakY.coerceAtMost(y - 2.dp.toPx()).coerceAtLeast(0f)
                drawRect(
                    color = Color.White.copy(alpha = 0.88f),
                    topLeft = Offset(x, peakY),
                    size = Size(barW, peakH)
                )
            }
        }
    }
}
