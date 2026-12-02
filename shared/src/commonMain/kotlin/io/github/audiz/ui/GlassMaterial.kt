package io.github.audiz.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.winampOutsetBevel
import kotlinx.coroutines.launch

/**
 * 🌊 Глобальный CompositionLocal для состояния фонового размытия Haze.
 * Предоставляется в корне приложения (App.kt) и передается ко всем плавающим элементам Liquid Glass.
 */
val LocalHazeState = compositionLocalOf<HazeState?> { null }

/**
 * 💎 Уровни оптической плотности и глубины материала Liquid Glass
 */
enum class GlassStyle(
    val blurRadius: Dp,
    val tintAlpha: Float,
    val specularAlpha: Float,
    val elevationDp: Dp
) {
    /** Ультратонкое стекло (для бейджей, тонких кнопок и статусных меток) */
    ULTRA_THIN(16.dp, 0.20f, 0.40f, 4.dp),

    /** Стандартное матовое стекло (для карточек контента, списков) */
    REGULAR(24.dp, 0.35f, 0.60f, 10.dp),

    /** Плотное монолитное жидкое стекло (для плавающего мини-плеера и панелей) */
    FLOATING_ISLAND(32.dp, 0.40f, 0.85f, 18.dp),

    /** Полноэкранное кристальное стекло (для диалогов, шторок и полноэкранного плеера) */
    SURFACE_MODAL(36.dp, 0.60f, 0.90f, 24.dp)
}

/**
 * 🪟 Универсальный модификатор "Жидкое стекло" (Liquid Glass Modifier):
 * Реализует 4 ключевых принципа Apple Liquid Glass:
 * 1. Реальное фоновое размытие сквозь аппаратный шейдер (Backdrop Blur via Haze)
 * 2. Рефракционный каустический кант по фаске (Specular Edge Refraction)
 * 3. Цилиндрический блик выпуклой линзы (Cylindrical Specular Sheen)
 * 4. Пружинный тактильный отклик при нажатии (Fluid Spring Feedback)
 */
fun Modifier.glassMaterial(
    shape: Shape = RoundedCornerShape(18.dp),
    style: GlassStyle = GlassStyle.REGULAR,
    borderWidth: Dp = 1.dp,
    tintColor: Color? = null,
    useHaze: Boolean = false,
    customHazeState: HazeState? = null,
    interactivePress: Boolean = false,
    onClick: (() -> Unit)? = null
): Modifier = composed {
    val hazeState = customHazeState ?: if (useHaze) LocalHazeState.current else null

    val isDark = MaterialTheme.colorScheme.surface.let {
        (it.red * 0.299f + it.green * 0.587f + it.blue * 0.114f) < 0.5f
    }

    val coroutineScope = rememberCoroutineScope()
    val pressScale = remember { Animatable(1f) }
    val pressSheenBoost = remember { Animatable(0f) }
    val currentOnClick by rememberUpdatedState(onClick)

    val pressGestureModifier = if (interactivePress && onClick != null) {
        Modifier
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    coroutineScope.launch {
                        pressScale.animateTo(
                            targetValue = 0.972f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioLowBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }
                    coroutineScope.launch {
                        pressSheenBoost.animateTo(
                            targetValue = 0.25f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                        )
                    }

                    val up = waitForUpOrCancellation()
                    coroutineScope.launch {
                        pressScale.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessLow
                            )
                        )
                    }
                    coroutineScope.launch {
                        pressSheenBoost.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(stiffness = Spring.StiffnessLow)
                        )
                    }

                    if (up != null) {
                        up.consume()
                        currentOnClick?.invoke()
                    }
                }
            }
            .pointerHoverIcon(PointerIcon.Hand)
    } else if (onClick != null) {
        Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .pointerHoverIcon(PointerIcon.Hand)
    } else {
        Modifier
    }

    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    if (isDejaVu) {
        val pressClickModifier = if (onClick != null) {
            Modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick
                )
                .pointerHoverIcon(PointerIcon.Hand)
        } else {
            Modifier
        }
        return@composed this
            .clip(DejaVuShapes.WindowShape)
            .winampOutsetBevel(
                bevelWidth = 1.5.dp,
                surfaceColor = DejaVuColors.ChassisSurface
            )
            .then(pressClickModifier)
    }

    // 🎨 Цвета материалов
    val baseDark = Color(0xFF14141A)
    val baseLight = Color(0xFFF7F7FA)

    // 💡 Оптические блики на гранях (Specular Refraction Highlight)
    val sheen = (style.specularAlpha + pressSheenBoost.value).coerceIn(0f, 1f)
    val borderColors = if (isDark) {
        listOf(
            Color.White.copy(alpha = 0.50f * sheen),
            Color.White.copy(alpha = 0.18f * sheen),
            Color.Black.copy(alpha = 0.35f)
        )
    } else {
        listOf(
            Color.White.copy(alpha = 0.95f * sheen),
            Color(0xFFE2E8F0).copy(alpha = 0.60f * sheen),
            Color.Black.copy(alpha = 0.10f)
        )
    }

    // 🌑 Двойная объемная тень: Key Light Shadow + Ambient Occlusion
    val spotShadow = if (isDark) Color.Black.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.16f)
    val ambientShadow = if (isDark) Color.Black.copy(alpha = 0.50f) else Color.Black.copy(alpha = 0.08f)

    // 🪟 Применение фонового размытия (Haze) или градиентного стекла
    val hazeStyle = remember(isDark, style, tintColor) {
        val tint = if (isDark) {
            (tintColor ?: baseDark).copy(alpha = style.tintAlpha)
        } else {
            (tintColor ?: Color.White).copy(alpha = style.tintAlpha)
        }
        HazeStyle(
            tint = HazeTint(tint),
            blurRadius = style.blurRadius,
            noiseFactor = 0.04f
        )
    }

    val glassBackgroundModifier = if (hazeState != null) {
        Modifier
            .hazeEffect(state = hazeState, style = hazeStyle)
            .background(
                Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(
                            Color.White.copy(alpha = 0.06f),
                            Color.Transparent
                        )
                    } else {
                        listOf(
                            Color.White.copy(alpha = 0.25f),
                            Color.White.copy(alpha = 0.05f)
                        )
                    }
                )
            )
    } else {
        // Fallback без Haze
        val backgroundColors = if (isDark) {
            listOf(
                (tintColor ?: baseDark).copy(alpha = (0.75f * (style.tintAlpha + 0.3f)).coerceIn(0f, 1f)),
                baseDark.copy(alpha = (0.90f * (style.tintAlpha + 0.3f)).coerceIn(0f, 1f))
            )
        } else {
            listOf(
                Color.White.copy(alpha = (0.90f * (style.tintAlpha + 0.3f)).coerceIn(0f, 1f)),
                (tintColor ?: baseLight).copy(alpha = (0.85f * (style.tintAlpha + 0.3f)).coerceIn(0f, 1f))
            )
        }
        Modifier.background(Brush.verticalGradient(colors = backgroundColors))
    }

    this
        .graphicsLayer {
            scaleX = pressScale.value
            scaleY = pressScale.value
        }
        .shadow(
            elevation = style.elevationDp,
            shape = shape,
            spotColor = spotShadow,
            ambientColor = ambientShadow
        )
        .clip(shape)
        .then(glassBackgroundModifier)
        .border(
            width = borderWidth,
            brush = Brush.verticalGradient(colors = borderColors),
            shape = shape
        )
        .then(pressGestureModifier)
}

/**
 * 💎 Универсальный контейнер-карточка в стиле Apple Liquid Glass.
 */
@Composable
fun GlassBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    style: GlassStyle = GlassStyle.REGULAR,
    borderWidth: Dp = 1.dp,
    tintColor: Color? = null,
    useHaze: Boolean = false,
    customHazeState: HazeState? = null,
    interactivePress: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.glassMaterial(
            shape = shape,
            style = style,
            borderWidth = borderWidth,
            tintColor = tintColor,
            useHaze = useHaze,
            customHazeState = customHazeState,
            interactivePress = interactivePress,
            onClick = onClick
        ),
        content = content
    )
}
