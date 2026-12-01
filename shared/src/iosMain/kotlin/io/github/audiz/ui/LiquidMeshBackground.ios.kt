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
    seedParams: FloatArray,
    swirlPresenceProvider: () -> Float,
    bassProvider: () -> Float,
    isDark: Boolean,
    backgroundStyle: PlayerBackgroundStyle,
    modifier: Modifier
) {
    LiquidMeshFallbackCanvas(
        colors = colors,
        baseColor = baseColor,
        phaseProvider = phaseProvider,
        vibrancyProvider = vibrancyProvider,
        energyProvider = energyProvider,
        flowBlendProvider = flowBlendProvider,
        intensityProvider = intensityProvider,
        lyricsProgressProvider = lyricsProgressProvider,
        seedParams = seedParams,
        swirlPresenceProvider = swirlPresenceProvider,
        bassProvider = bassProvider,
        isDark = isDark,
        backgroundStyle = backgroundStyle,
        modifier = modifier
    )
}
