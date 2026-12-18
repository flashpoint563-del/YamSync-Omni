package io.github.audiz.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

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
    modifier: Modifier
) {
    val ink = if (backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) desktopInkEffect else null
    if (ink != null) {
        InkSkia(
            effect = ink,
            colors = colors,
            base = baseColor,
            phase = phaseProvider,
            vibrancy = vibrancyProvider,
            energy = energyProvider,
            flowBlend = flowBlendProvider,
            intensity = intensityProvider,
            seed = inkSeed,
            quality = inkQuality,
            palette = palette,
            bass = bassProvider,
            treble = trebleProvider,
            preview = preview,
            isDark = isDark,
            modifier = modifier,
        )
        return
    }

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

@Composable
internal actual fun rememberInkLimits() = InkLimits()

internal actual fun isOpaqueInkCover(image: androidx.compose.ui.graphics.ImageBitmap) = false
