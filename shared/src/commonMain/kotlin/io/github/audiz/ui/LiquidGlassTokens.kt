package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 💎 Дизайн-токены и эффекты для стиля "Liquid Glass".
 */
object LiquidGlassTokens {
    // Формы и скругления
    // Apple Liquid Glass: умеренное скругление суперэллипса вместо вытянутой таблетки
    val MiniPlayerCornerRadius: Dp = 22.dp
    val MiniPlayerShape: Shape = RoundedCornerShape(MiniPlayerCornerRadius)

    val CardCornerRadius: Dp = 18.dp
    val CardShape: Shape = RoundedCornerShape(CardCornerRadius)

    val DialogCornerRadius: Dp = 26.dp
    val DialogShape: Shape = RoundedCornerShape(DialogCornerRadius)

    val PillCornerRadius: Dp = 22.dp
    val PillShape: Shape = RoundedCornerShape(PillCornerRadius)

    // Цвета матового стекла для темной и светлой тем
    val GlassDarkBackground = Color(0xCC18181D)
    val GlassDarkSurface = Color(0xB322222B)
    val GlassDarkBorder = Color(0x33FFFFFF)
    val GlassDarkBorderHighlight = Color(0x55FFFFFF)

    val GlassLightBackground = Color(0xD9F5F5F7)
    val GlassLightSurface = Color(0xB3FFFFFF)
    val GlassLightBorder = Color(0x40000000)
    val GlassLightBorderHighlight = Color(0x60000000)

    // Фирменный сочный акцент в стиле Liquid Glass (если не переопределен пользователем)
    val LiquidAccentPink = Color(0xFFFA2D48)
    val LiquidAccentPurple = Color(0xFF9D4EDD)
}

/**
 * 🪟 Модификатор матового стекла с градиентным бликом на гранях (Liquid Frosted Glass)
 * Делегирует в единый оптический GlassMaterial.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape = LiquidGlassTokens.CardShape,
    borderWidth: Dp = 1.dp,
    alphaMultiplier: Float = 1.0f
): Modifier = this.glassMaterial(
    shape = shape,
    style = if (alphaMultiplier > 0.9f) GlassStyle.REGULAR else GlassStyle.ULTRA_THIN,
    borderWidth = borderWidth
)

/**
 * 🌊 Динамический фоновый градиент на основе акцентного цвета или обложки трека
 */
@Composable
fun rememberLiquidAmbientBrush(
    primaryColor: Color,
    secondaryColor: Color = MaterialTheme.colorScheme.background,
    isDark: Boolean = true
): Brush {
    val animatedPrimary by animateColorAsState(
        targetValue = primaryColor,
        animationSpec = tween(durationMillis = 650)
    )
    val animatedSecondary by animateColorAsState(
        targetValue = secondaryColor,
        animationSpec = tween(durationMillis = 650)
    )

    return if (isDark) {
        Brush.verticalGradient(
            colors = listOf(
                animatedPrimary.copy(alpha = 0.40f),
                animatedPrimary.copy(alpha = 0.18f),
                animatedSecondary.copy(alpha = 0.95f),
                animatedSecondary
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                animatedPrimary.copy(alpha = 0.28f),
                animatedPrimary.copy(alpha = 0.12f),
                animatedSecondary.copy(alpha = 0.85f),
                animatedSecondary
            )
        )
    }
}
