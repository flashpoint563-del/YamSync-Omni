package io.github.audiz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

actual fun Modifier.liquidGlassOpticalSurface(
    cornerRadius: Dp,
    variant: LiquidGlassVariant,
    isDarkTheme: Boolean,
    hazeState: HazeState?,
    refractionScale: Float,
    cornerRadiusProvider: (() -> Dp)?,
    refractionScaleProvider: (() -> Float)?,
    @Suppress("UNUSED_PARAMETER") captureScale: Float
): Modifier = composed {
    val config = resolveLiquidGlassConfig(variant, isDarkTheme)
    val effectiveCornerRadius = cornerRadiusProvider?.invoke() ?: cornerRadius
    val shape = RoundedCornerShape(effectiveCornerRadius)
    val activeHaze = hazeState ?: LocalHazeState.current
    val baseModifier = this.clip(shape)

    val rimBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.72f * config.specularStrength),
            Color.White.copy(alpha = 0.14f),
            Color.White.copy(alpha = 0.28f * config.specularStrength)
        )
    )

    val fallbackTintAlpha = if (config.lightAdaptiveTintMax > 0f) {
        maxOf(config.tintAlpha, config.lightAdaptiveTintMax * 0.64f)
    } else {
        config.tintAlpha
    }

    if (activeHaze != null) {
        baseModifier
            .hazeEffect(
                state = activeHaze,
                style = HazeStyle(
                    tint = HazeTint(config.tintColor.copy(alpha = fallbackTintAlpha)),
                    blurRadius = config.blurRadius,
                    noiseFactor = 0.01f
                )
            )
            .border(width = 1.dp, brush = rimBrush, shape = shape)
    } else {
        baseModifier
            .background(config.tintColor.copy(alpha = (fallbackTintAlpha + 0.45f).coerceIn(0f, 0.85f)))
            .border(width = 1.dp, brush = rimBrush, shape = shape)
    }
}
