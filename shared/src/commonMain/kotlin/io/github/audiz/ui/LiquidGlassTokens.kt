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

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn

/**
 * 💎 Дизайн-токены и эффекты для стиля "Liquid Glass".
 */
object LiquidGlassTokens {
    // Вложенная шкала скруглений (Morphe nested corner scale)
    val CornerInner: Dp = 4.dp
    val CornerSmall: Dp = 8.dp
    val CornerMedium: Dp = 12.dp
    val CornerLarge: Dp = 16.dp
    val CornerCard: Dp = 18.dp
    val CornerSheet: Dp = 26.dp

    // Единые отступы и промежутки
    val SpaceSmall: Dp = 8.dp
    val SpaceMedium: Dp = 12.dp
    val SpaceLarge: Dp = 16.dp
    val SegmentGap: Dp = 2.dp

    // Ограничения ширины для читаемости на широких экранах (Desktop / Планшеты)
    val ContentMaxWidth: Dp = 640.dp
    val WideContentMaxWidth: Dp = 880.dp
    val DialogMaxWidth: Dp = 620.dp

    // Единые тайминги анимаций
    const val ANIMATION_DURATION_MS: Int = 220
    const val ANIMATION_DURATION_SHORT_MS: Int = 180
    const val DIALOG_SCALE: Float = 0.95f

    // Формы и скругления
    // Умеренное скругление суперэллипса вместо вытянутой таблетки
    val MiniPlayerCornerRadius: Dp = 22.dp
    val MiniPlayerShape: Shape = RoundedCornerShape(MiniPlayerCornerRadius)

    val CardCornerRadius: Dp = CornerCard
    val CardShape: Shape = RoundedCornerShape(CardCornerRadius)

    val DialogCornerRadius: Dp = CornerSheet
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
 * Ограничивает ширину колонки контента на широких экранах, сохраняя полную ширину на телефонах.
 */
fun Modifier.contentColumn(maxWidth: Dp = LiquidGlassTokens.ContentMaxWidth): Modifier =
    this.widthIn(max = maxWidth).fillMaxWidth()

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
