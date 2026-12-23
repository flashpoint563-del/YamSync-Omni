package io.github.audiz.ui.dejavu

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.dsp.AudioVisualizer
import io.github.audiz.player.SleepTimerMath
import io.github.audiz.ui.BouncingMarqueeText
import io.github.audiz.ui.DecorFrameTicker
import io.github.audiz.ui.LocalDisplayDecor
import io.github.audiz.ui.LocalBackdropObscured
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/**
 * Форматирование времени в стиле Winamp (всегда двузначные минуты, например `00:04` или `-02:15`).
 */
fun formatWinampTime(ms: Long, negative: Boolean = false): String {
    val safeSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val minutes = safeSeconds / 60L
    val seconds = safeSeconds % 60L
    val minStr = if (minutes < 10L) "0$minutes" else minutes.toString()
    val secStr = if (seconds < 10L) "0$seconds" else seconds.toString()
    return if (negative) "-$minStr:$secStr" else "$minStr:$secStr"
}

/**
 * Классическая заголовочная полоса окна Winamp с тёмным фоном, золотистыми рёбрами слева и справа
 * от центрированного названия и кнопками управления окном.
 */
@Composable
fun WinampTitleBar(
    title: String,
    modifier: Modifier = Modifier,
    isActive: Boolean = true,
    barHeight: Dp = DejaVuDimens.TitleBarHeight,
    actionButtonSize: Dp = 18.dp,
    actionTouchWidth: Dp = 30.dp,
    minimizeIconSize: Dp = 14.dp,
    closeIconSize: Dp = 12.dp,
    onVerticalDrag: ((Float) -> Unit)? = null,
    onVerticalDragEnd: (() -> Unit)? = null,
    onMinimize: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    leadingContent: (@Composable RowScope.() -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    faceHeight: Dp = barHeight
) {
    val bgColor = if (isActive) DejaVuColors.TitleBarBackground else DejaVuColors.TitleBarInactiveBackground
    val titleColor = if (isActive) DejaVuColors.TitleText else DejaVuColors.TitleTextInactive
    val dragModifier = if (onVerticalDrag != null) {
        Modifier.pointerInput(Unit) {
            detectVerticalDragGestures(
                onVerticalDrag = { change, dragAmount ->
                    change.consume()
                    onVerticalDrag(dragAmount)
                },
                onDragEnd = { onVerticalDragEnd?.invoke() },
                onDragCancel = { onVerticalDragEnd?.invoke() }
            )
        }
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
            .drawBehind {
                val height = faceHeight.toPx().coerceAtMost(size.height)
                val top = (size.height - height) / 2f
                drawRect(bgColor, Offset(0f, top), Size(size.width, height))
                drawRect(DejaVuColors.BevelSoftLight, Offset(0f, top), Size(size.width, 1.dp.toPx()))
                drawRect(
                    DejaVuColors.BevelDeepShadow,
                    Offset(0f, top + height - 1.dp.toPx()),
                    Size(size.width, 1.dp.toPx())
                )
            }
            .then(dragModifier)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (leadingContent != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                content = leadingContent
            )
        }

        WinampGoldRibs(
            isActive = isActive,
            modifier = Modifier.weight(1f).height(10.dp)
        )

        Text(
            text = title.uppercase(),
            style = DejaVuTypography.TitleBar,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        WinampGoldRibs(
            isActive = isActive,
            modifier = Modifier.weight(1f).height(10.dp)
        )

        if (trailingContent != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                content = trailingContent
            )
        }

        if (onMinimize != null) {
            WinampTitleIconButton(
                onClick = onMinimize,
                contentDescription = "Свернуть",
                buttonSize = actionButtonSize,
                touchWidth = actionTouchWidth,
                touchHeight = barHeight
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Свернуть",
                    tint = DejaVuColors.SilverGlyph,
                    modifier = Modifier.size(minimizeIconSize)
                )
            }
        }

        if (onClose != null) {
            WinampTitleIconButton(
                onClick = onClose,
                contentDescription = "Закрыть",
                buttonSize = actionButtonSize,
                touchWidth = actionTouchWidth,
                touchHeight = barHeight
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Закрыть",
                    tint = DejaVuColors.SilverGlyph,
                    modifier = Modifier.size(closeIconSize)
                )
            }
        }
    }
}

@Composable
private fun WinampGoldRibs(
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas

        val ribColor = if (isActive) DejaVuColors.TitleRibHighlight else DejaVuColors.BevelSoftLight
        val ribMid = if (isActive) DejaVuColors.TitleRibMid else DejaVuColors.ChassisElevated
        val ribShadow = if (isActive) DejaVuColors.TitleRibShadow else DejaVuColors.BevelDark
        val barH = 2.dp.toPx().coerceAtLeast(1.5f)
        val topY = (h * 0.22f)
        val bottomY = (h * 0.68f)

        // Верхнее ребро
        drawRect(color = ribColor, topLeft = Offset(0f, topY), size = Size(w, barH * 0.55f))
        drawRect(color = ribMid, topLeft = Offset(0f, topY + barH * 0.55f), size = Size(w, barH * 0.45f))
        drawRect(color = ribShadow, topLeft = Offset(0f, topY + barH), size = Size(w, 1f))

        // Нижнее ребро
        drawRect(color = ribColor, topLeft = Offset(0f, bottomY), size = Size(w, barH * 0.55f))
        drawRect(color = ribMid, topLeft = Offset(0f, bottomY + barH * 0.55f), size = Size(w, barH * 0.45f))
        drawRect(color = ribShadow, topLeft = Offset(0f, bottomY + barH), size = Size(w, 1f))
    }
}

@Composable
fun WinampTitleIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 18.dp,
    touchWidth: Dp = 30.dp,
    touchHeight: Dp = DejaVuDimens.TitleBarHeight,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    Box(
        modifier = modifier
            .size(width = touchWidth, height = touchHeight)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick
            )
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(buttonSize)
                .clip(DejaVuShapes.ControlShape)
                .winampSilverBevel(pressed = isPressed, bevelWidth = 1.dp),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

/**
 * Основная рельефная панель Winamp-шасси.
 */
@Composable
fun WinampPanel(
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    bevelWidth: Dp = 1.5.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .clip(DejaVuShapes.WindowShape)
            .winampOutsetBevel(
                bevelWidth = bevelWidth,
                surfaceColor = if (elevated) DejaVuColors.ChassisElevated else DejaVuColors.ChassisSurface
            ),
        content = content
    )
}

/**
 * Вдавленный чёрный LCD-контейнер Winamp.
 */
@Composable
fun WinampLcdBox(
    modifier: Modifier = Modifier,
    backgroundColor: Color = DejaVuColors.LcdBackground,
    showDotGrid: Boolean = true,
    bevelWidth: Dp = 1.5.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .clip(DejaVuShapes.LcdShape)
            .winampInsetLcd(
                bevelWidth = bevelWidth,
                backgroundColor = backgroundColor,
                showDotGrid = showDotGrid
            ),
        content = content
    )
}

/**
 * Индикаторный LED-огонёк Winamp (зелёный или янтарный).
 */
@Composable
fun WinampLedDot(
    active: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = DejaVuColors.LedGreenOn,
    glowColor: Color = DejaVuColors.LedGreenGlow,
    size: Dp = 7.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        if (active) {
            if (glowColor != Color.Transparent) {
                val halo = 0.5.dp.toPx()
                drawRect(
                    color = glowColor.copy(alpha = glowColor.alpha * 0.35f),
                    topLeft = Offset(-halo, -halo),
                    size = Size(w + halo * 2f, h + halo * 2f)
                )
            }
            val border = 0.5.dp.toPx()
            drawRect(
                color = DejaVuColors.BevelDeepShadow.copy(alpha = 0.45f),
                topLeft = Offset(-border, -border),
                size = Size(w + border * 2f, h + border * 2f)
            )
            drawRect(color = activeColor, topLeft = Offset.Zero, size = Size(w, h))
            drawRect(
                color = Color.White.copy(alpha = 0.38f),
                topLeft = Offset(0f, 0f),
                size = Size(w * 0.45f, h * 0.45f)
            )
        } else {
            drawRect(color = DejaVuColors.BevelDeepShadow, topLeft = Offset.Zero, size = Size(w, h))
            drawRect(
                color = DejaVuColors.LedOff,
                topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                size = Size((w - 1.dp.toPx()).coerceAtLeast(1f), (h - 1.dp.toPx()).coerceAtLeast(1f))
            )
        }
    }
}

/**
 * Контрастная серебристая 3D-кнопка Winamp с тактильной зоной не менее 44 dp.
 */
@Composable
fun WinampSilverButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    pressedHighlight: Boolean = false,
    minWidth: Dp = DejaVuDimens.MinTouchTarget,
    minHeight: Dp = DejaVuDimens.MinTouchTarget,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
    faceVerticalInset: Dp = 0.dp,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val effectivePressed = enabled && (isPressed || pressedHighlight)
    val contentColor = if (enabled) DejaVuColors.SilverGlyph else DejaVuColors.SilverGlyphMuted

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = minWidth, minHeight = minHeight)
            .alpha(if (enabled) 1f else 0.52f)
            .clip(DejaVuShapes.ControlShape)

            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .padding(vertical = faceVerticalInset)
            .winampSilverBevel(pressed = effectivePressed, bevelWidth = 1.5.dp)
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            ProvideTextStyle(DejaVuTypography.ButtonLabel) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    content = content
                )
            }
        }
    }
}

/**
 * Тёмная рельефная 3D-кнопка в цвет корпуса Winamp (для плиток, вкладок и второстепенных действий).
 */
@Composable
fun WinampChassisButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    minHeight: Dp = DejaVuDimens.MinTouchTarget,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val surface = when {
        selected -> DejaVuColors.PlaylistSelectedBg
        isPressed -> DejaVuColors.ChassisPressed
        else -> DejaVuColors.ChassisElevated
    }
    val lightEdge = if (isPressed) DejaVuColors.BevelDark else if (selected) DejaVuColors.LcdCyan.copy(alpha = 0.65f) else DejaVuColors.BevelLight
    val darkEdge = if (isPressed) DejaVuColors.BevelLight else DejaVuColors.BevelDark
    val contentColor = when {
        !enabled -> DejaVuColors.TextSecondary.copy(alpha = 0.5f)
        selected -> DejaVuColors.LcdAmber
        else -> DejaVuColors.TextPrimary
    }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = DejaVuDimens.MinTouchTarget, minHeight = minHeight)
            .alpha(if (enabled) 1f else 0.52f)
            .clip(DejaVuShapes.ControlShape)
            .winampOutsetBevel(
                bevelWidth = 1.5.dp,
                surfaceColor = surface,
                lightColor = lightEdge,
                darkColor = darkEdge
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            ProvideTextStyle(DejaVuTypography.ButtonLabel) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    content = content
                )
            }
        }
    }
}

/**
 * Серебристый тумблер Winamp с зелёным LED-индикатором (SHUFFLE, REPEAT, EQ, PL, ON, AUTO).
 */
@Composable
fun WinampLedToggleButton(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    activeLedColor: Color = DejaVuColors.LedGreenOn,
    pinLedLeft: Boolean = false,
    minWidth: Dp = DejaVuDimens.MinTouchTarget,
    minHeight: Dp = DejaVuDimens.MinTouchTarget,
    contentPadding: PaddingValues = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
    iconContentDescription: String? = null
) {
    val resolvedGlowColor = when (activeLedColor) {
        DejaVuColors.LedAmberOn -> DejaVuColors.LedAmberGlow
        DejaVuColors.LcdRed -> Color(0x66FF3B30)
        else -> DejaVuColors.LedGreenGlow
    }
    WinampSilverButton(
        onClick = onClick,
        enabled = enabled,
        pressedHighlight = false,
        minWidth = minWidth,
        minHeight = minHeight,
        contentPadding = contentPadding,
        modifier = modifier
    ) {
        if (pinLedLeft) {
            Box(modifier = Modifier.fillMaxWidth()) {
                WinampLedDot(
                    active = checked,
                    activeColor = activeLedColor,
                    glowColor = resolvedGlowColor,
                    size = 6.dp,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 4.dp)
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(start = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = iconContentDescription ?: label.ifEmpty { null },
                            modifier = Modifier.size(14.dp)
                        )
                        if (label.isNotEmpty()) {
                            Spacer(modifier = Modifier.width(3.dp))
                        }
                    }
                    if (label.isNotEmpty()) {
                        Text(
                            text = label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            WinampLedDot(
                active = checked,
                activeColor = activeLedColor,
                glowColor = resolvedGlowColor,
                size = 6.dp
            )
            Spacer(modifier = Modifier.width(4.dp))
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = iconContentDescription ?: label.ifEmpty { null },
                    modifier = Modifier.size(14.dp)
                )
                if (label.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(4.dp))
                }
            }
            if (label.isNotEmpty()) {
                Text(
                    text = label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

enum class WinampGlyphType {
    PREV,
    PLAY,
    PAUSE,
    STOP,
    NEXT
}

/**
 * Рельефный металлический символ транспортных клавиш Winamp с объёмным тиснением
 * (светлая фаска снизу-справа, тёмная кромка сверху-слева и углублённая сердцевина).
 */
@Composable
fun WinampTransportGlyph(
    type: WinampGlyphType,
    modifier: Modifier = Modifier,
    activeFillColor: Color? = null,
    size: Dp = 20.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val s = minOf(w, h)
        if (s <= 2f) return@Canvas
        val ox = (w - s) / 2f
        val oy = (h - s) / 2f

        fun buildGlyphPaths(dx: Float, dy: Float): List<Path> {
            val sx = ox + dx
            val sy = oy + dy
            return when (type) {
                WinampGlyphType.PREV -> listOf(
                    Path().apply {
                        moveTo(sx + s * 0.16f, sy + s * 0.18f)
                        lineTo(sx + s * 0.29f, sy + s * 0.18f)
                        lineTo(sx + s * 0.29f, sy + s * 0.82f)
                        lineTo(sx + s * 0.16f, sy + s * 0.82f)
                        close()
                    },
                    Path().apply {
                        moveTo(sx + s * 0.30f, sy + s * 0.50f)
                        lineTo(sx + s * 0.84f, sy + s * 0.18f)
                        lineTo(sx + s * 0.84f, sy + s * 0.82f)
                        close()
                    }
                )
                WinampGlyphType.PLAY -> listOf(
                    Path().apply {
                        moveTo(sx + s * 0.25f, sy + s * 0.16f)
                        lineTo(sx + s * 0.83f, sy + s * 0.50f)
                        lineTo(sx + s * 0.25f, sy + s * 0.84f)
                        close()
                    }
                )
                WinampGlyphType.PAUSE -> listOf(
                    Path().apply {
                        moveTo(sx + s * 0.22f, sy + s * 0.18f)
                        lineTo(sx + s * 0.42f, sy + s * 0.18f)
                        lineTo(sx + s * 0.42f, sy + s * 0.82f)
                        lineTo(sx + s * 0.22f, sy + s * 0.82f)
                        close()
                    },
                    Path().apply {
                        moveTo(sx + s * 0.58f, sy + s * 0.18f)
                        lineTo(sx + s * 0.78f, sy + s * 0.18f)
                        lineTo(sx + s * 0.78f, sy + s * 0.82f)
                        lineTo(sx + s * 0.58f, sy + s * 0.82f)
                        close()
                    }
                )
                WinampGlyphType.STOP -> listOf(
                    Path().apply {
                        moveTo(sx + s * 0.22f, sy + s * 0.22f)
                        lineTo(sx + s * 0.78f, sy + s * 0.22f)
                        lineTo(sx + s * 0.78f, sy + s * 0.78f)
                        lineTo(sx + s * 0.22f, sy + s * 0.78f)
                        close()
                    }
                )
                WinampGlyphType.NEXT -> listOf(
                    Path().apply {
                        moveTo(sx + s * 0.16f, sy + s * 0.18f)
                        lineTo(sx + s * 0.70f, sy + s * 0.50f)
                        lineTo(sx + s * 0.16f, sy + s * 0.82f)
                        close()
                    },
                    Path().apply {
                        moveTo(sx + s * 0.71f, sy + s * 0.18f)
                        lineTo(sx + s * 0.84f, sy + s * 0.18f)
                        lineTo(sx + s * 0.84f, sy + s * 0.82f)
                        lineTo(sx + s * 0.71f, sy + s * 0.82f)
                        close()
                    }
                )
            }
        }

        val edgeOffset = 0.65.dp.toPx()
        val coreColor = activeFillColor ?: DejaVuColors.SilverGlyph
        buildGlyphPaths(edgeOffset, edgeOffset).forEach {
            drawPath(it, color = DejaVuColors.SilverEdgeLight.copy(alpha = 0.65f))
        }
        buildGlyphPaths(0f, 0f).forEach { drawPath(it, color = coreColor) }
    }
}

private fun DrawScope.drawHorizontalSegment(
    x: Float,
    y: Float,
    length: Float,
    thickness: Float,
    color: Color
) {
    if (length <= thickness || thickness <= 0.5f) return
    val ht = thickness / 2f
    val path = Path().apply {
        moveTo(x + ht, y)
        lineTo(x + length - ht, y)
        lineTo(x + length, y + ht)
        lineTo(x + length - ht, y + thickness)
        lineTo(x + ht, y + thickness)
        lineTo(x, y + ht)
        close()
    }
    drawPath(path, color = color)
}

private fun DrawScope.drawVerticalSegment(
    x: Float,
    y: Float,
    length: Float,
    thickness: Float,
    color: Color
) {
    if (length <= thickness || thickness <= 0.5f) return
    val ht = thickness / 2f
    val path = Path().apply {
        moveTo(x + ht, y)
        lineTo(x + thickness, y + ht)
        lineTo(x + thickness, y + length - ht)
        lineTo(x + ht, y + length)
        lineTo(x, y + length - ht)
        lineTo(x, y + ht)
        close()
    }
    drawPath(path, color = color)
}

private fun DrawScope.drawSevenSegmentDigit(
    char: Char,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    litColor: Color,
    unlitColor: Color
) {
    // Bitmask: bit 0=a, 1=b, 2=c, 3=d, 4=e, 5=f, 6=g
    val mask = when (char) {
        '0' -> 0b0111111
        '1' -> 0b0000110
        '2' -> 0b1011011
        '3' -> 0b1001111
        '4' -> 0b1100110
        '5' -> 0b1101101
        '6' -> 0b1111101
        '7' -> 0b0000111
        '8' -> 0b1111111
        '9' -> 0b1101111
        '-' -> 0b1000000
        'E' -> 0b1111001
        'n' -> 0b1010100
        'd' -> 0b1011110
        else -> 0
    }
    val t = (w * 0.145f).coerceIn(0.85.dp.toPx(), 2.0.dp.toPx())
    val gap = (t * 0.30f).coerceAtLeast(0.55f)
    val midY = y + h / 2f
    val vLen = (h / 2f - gap - t * 0.1f).coerceAtLeast(t + 1f)
    val hLen = (w - gap * 2f).coerceAtLeast(t + 1f)

    val drawGhost = char in '0'..'9'
    fun segColor(bit: Int): Color? = when {
        (mask and (1 shl bit)) != 0 -> litColor
        drawGhost -> unlitColor
        else -> null
    }

    segColor(0)?.let { drawHorizontalSegment(x + gap, y, hLen, t, it) } // a
    segColor(1)?.let { drawVerticalSegment(x + w - t, y + gap, vLen, t, it) } // b
    segColor(2)?.let { drawVerticalSegment(x + w - t, midY + t * 0.1f, vLen, t, it) } // c
    segColor(3)?.let { drawHorizontalSegment(x + gap, y + h - t, hLen, t, it) } // d
    segColor(4)?.let { drawVerticalSegment(x, midY + t * 0.1f, vLen, t, it) } // e
    segColor(5)?.let { drawVerticalSegment(x, y + gap, vLen, t, it) } // f
    segColor(6)?.let { drawHorizontalSegment(x + gap, midY - t / 2f, hLen, t, it) } // g
}

/**
 * Семисегментный LCD-таймер Winamp с индикатором состояния (`▶`, `⏸`, `■`) и переключением elapsed / remaining.
 */
@Composable
fun WinampLcdTimer(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isPaused: Boolean,
    showRemaining: Boolean,
    onToggleMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val displayTime = remember(positionMs, durationMs, showRemaining) {
        if (showRemaining && durationMs > 0L) {
            val remaining = (durationMs - positionMs).coerceAtLeast(0L)
            formatWinampTime(remaining, negative = true)
        } else {
            formatWinampTime(positionMs, negative = false)
        }
    }

    var pauseBlinkVisible by remember { mutableStateOf(true) }
    LaunchedEffect(isPaused) {
        if (isPaused) {
            pauseBlinkVisible = true
            while (isActive) {
                delay(600.milliseconds)
                pauseBlinkVisible = !pauseBlinkVisible
            }
        } else {
            pauseBlinkVisible = true
        }
    }

    val statusType = when {
        isPlaying && !isPaused -> WinampGlyphType.PLAY
        isPaused -> WinampGlyphType.PAUSE
        else -> WinampGlyphType.STOP
    }
    val statusColor = when {
        isPlaying && !isPaused -> DejaVuColors.LcdGreenBright
        isPaused -> DejaVuColors.LcdGreenBright
        else -> DejaVuColors.LcdGreenMuted
    }
    val activeDigitColor = if (isPaused && !pauseBlinkVisible) {
        DejaVuColors.LcdUnlitSegment
    } else {
        DejaVuColors.LcdGreenBright
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(30.dp)
            .clip(DejaVuShapes.LcdShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleMode
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 2.dp, vertical = 2.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val availW = size.width
            val availH = size.height
            if (availW <= 4f || availH <= 4f) return@Canvas

            val digitAspect = 0.54f
            val colonAspect = 0.22f
            val minusAspect = 0.36f
            val charGapAspect = 0.16f
            val iconAspect = 0.66f
            val iconGapAspect = 0.26f

            val hasMinus = displayTime.startsWith('-')
            val timeBody = if (hasMinus) displayTime.drop(1) else displayTime

            // Всегда резервируем место под '-' (формат "-88:88"), чтобы размер и позиция цифр не прыгали при переключении
            val reservedBodyUnits = 4f * digitAspect + colonAspect + 4f * charGapAspect
            var actualBodyUnits = 0f
            timeBody.forEachIndexed { idx, ch ->
                actualBodyUnits += if (ch == ':') colonAspect else digitAspect
                if (idx < timeBody.lastIndex) actualBodyUnits += charGapAspect
            }
            val totalUnits = iconAspect + iconGapAspect + minusAspect + charGapAspect + maxOf(reservedBodyUnits, actualBodyUnits)

            val maxDigitH = 20.dp.toPx()
            val digitH = minOf(availH * 0.72f, availW / totalUnits, maxDigitH).coerceAtLeast(10f)
            val digitW = digitH * digitAspect
            val colonW = digitH * colonAspect
            val minusW = digitH * minusAspect
            val charGap = digitH * charGapAspect
            val iconSize = digitH * iconAspect
            val iconGap = digitH * iconGapAspect

            val topY = (availH - digitH) / 2f
            var cursorX = 0f

            // Индикатор воспроизведения слева (▶ / ⏸ / ■)
            val iconTop = (availH - iconSize) / 2f
            when (statusType) {
                WinampGlyphType.PLAY -> {
                    val lamp = (iconSize * 0.19f).coerceAtLeast(1f)
                    val lampX = cursorX + lamp * 0.3f
                    drawRect(statusColor, Offset(lampX, iconTop + iconSize * 0.20f), Size(lamp, lamp))
                    drawRect(DejaVuColors.LcdRed.copy(alpha = 0.45f),
                        Offset(lampX, iconTop + iconSize * 0.57f), Size(lamp, lamp))
                    val triangleX = cursorX + iconSize * 0.38f
                    val path = Path().apply {
                        moveTo(triangleX, iconTop + iconSize * 0.12f)
                        lineTo(cursorX + iconSize, iconTop + iconSize / 2f)
                        lineTo(triangleX, iconTop + iconSize * 0.88f)
                        close()
                    }
                    drawPath(path, color = statusColor)
                }
                WinampGlyphType.PAUSE -> {
                    val barW = iconSize * 0.22f
                    val barH = iconSize * 0.78f
                    val top = (availH - barH) / 2f
                    drawRect(statusColor, Offset(cursorX + iconSize * 0.12f, top), Size(barW, barH))
                    drawRect(statusColor, Offset(cursorX + iconSize * 0.66f, top), Size(barW, barH))
                }
                else -> {
                    drawRect(statusColor, topLeft = Offset(cursorX, iconTop), size = Size(iconSize, iconSize))
                }
            }
            cursorX += iconSize + iconGap

            // Зарезервированный слот для знака '-'
            if (hasMinus) {
                val t = (digitW * 0.145f).coerceIn(1.1.dp.toPx(), 2.0.dp.toPx())
                drawHorizontalSegment(
                    x = cursorX,
                    y = topY + digitH / 2f - t / 2f,
                    length = minusW,
                    thickness = t,
                    color = activeDigitColor
                )
            }
            cursorX += minusW + charGap

            // Семисегментные цифры и разделитель ':'
            timeBody.forEachIndexed { idx, ch ->
                when (ch) {
                    ':' -> {
                        val dotSize = (digitH * 0.095f).coerceAtLeast(1.4.dp.toPx())
                        val dotX = cursorX + (colonW - dotSize) / 2f
                        drawRect(
                            color = activeDigitColor,
                            topLeft = Offset(dotX, topY + digitH * 0.28f - dotSize / 2f),
                            size = Size(dotSize, dotSize)
                        )
                        drawRect(
                            color = activeDigitColor,
                            topLeft = Offset(dotX, topY + digitH * 0.72f - dotSize / 2f),
                            size = Size(dotSize, dotSize)
                        )
                        cursorX += colonW
                    }
                    else -> {
                        drawSevenSegmentDigit(
                            char = ch,
                            x = cursorX,
                            y = topY,
                            w = digitW,
                            h = digitH,
                            litColor = activeDigitColor,
                            unlitColor = DejaVuColors.LcdUnlitSegment
                        )
                        cursorX += digitW
                    }
                }
                if (idx < timeBody.lastIndex) {
                    cursorX += charGap
                }
            }
        }
    }
}

/**
 * Компактный 7-сегментный янтарный индикатор таймера сна для главного LCD-экрана.
 */
@Composable
fun WinampLcdSleepTimer(
    remainingSeconds: Long,
    waitingForTrackEnd: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val displayText = remember(remainingSeconds, waitingForTrackEnd) {
        if (waitingForTrackEnd) "End"
        else SleepTimerMath.formatCountdown(remainingSeconds)
    }

    val digitH = 10.5.dp
    val digitAspect = 0.54f
    val colonAspect = 0.22f
    val charGapAspect = 0.18f

    val widthUnits = remember(displayText) {
        var units = 0f
        displayText.forEachIndexed { idx, ch ->
            units += if (ch == ':') colonAspect else digitAspect
            if (idx < displayText.lastIndex) units += charGapAspect
        }
        units
    }
    val canvasWidth = digitH * widthUnits

    Row(
        modifier = modifier
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClick
                        )
                        .pointerHoverIcon(PointerIcon.Hand)
                } else Modifier
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Bedtime,
            contentDescription = "Таймер сна",
            tint = DejaVuColors.LcdAmber,
            modifier = Modifier.size(10.dp)
        )
        Canvas(
            modifier = Modifier
                .width(canvasWidth)
                .height(digitH)
        ) {
            val digitPxH = size.height
            val digitPxW = digitPxH * digitAspect
            val colonPxW = digitPxH * colonAspect
            val charGapPx = digitPxH * charGapAspect
            var cursorX = 0f
            val unlitAmber = DejaVuColors.LcdAmberDim.copy(alpha = 0.42f)

            displayText.forEachIndexed { idx, ch ->
                if (ch == ':') {
                    val dotSize = (digitPxH * 0.12f).coerceAtLeast(1.1.dp.toPx())
                    val dotX = cursorX + (colonPxW - dotSize) / 2f
                    drawRect(
                        color = DejaVuColors.LcdAmber,
                        topLeft = Offset(dotX, digitPxH * 0.28f - dotSize / 2f),
                        size = Size(dotSize, dotSize)
                    )
                    drawRect(
                        color = DejaVuColors.LcdAmber,
                        topLeft = Offset(dotX, digitPxH * 0.72f - dotSize / 2f),
                        size = Size(dotSize, dotSize)
                    )
                    cursorX += colonPxW
                } else {
                    drawSevenSegmentDigit(
                        char = ch,
                        x = cursorX,
                        y = 0f,
                        w = digitPxW,
                        h = digitPxH,
                        litColor = DejaVuColors.LcdAmber,
                        unlitColor = unlitAmber
                    )
                    cursorX += digitPxW
                }
                if (idx < displayText.lastIndex) {
                    cursorX += charGapPx
                }
            }
        }
    }
}

/**
 * Бегущая строка Winamp в чёрном LCD-экране с опциональной длительностью трека справа.
 */
@Composable
fun WinampMarqueeLcd(
    text: String,
    modifier: Modifier = Modifier,
    durationText: String? = null,
    textColor: Color = DejaVuColors.LcdGreenBright,
    showDotGrid: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    WinampLcdBox(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClick
                        )
                        .pointerHoverIcon(PointerIcon.Hand)
                } else Modifier
            ),
        showDotGrid = showDotGrid
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BouncingMarqueeText(
                text = text,
                style = DejaVuTypography.LcdTicker,
                color = textColor,
                modifier = Modifier.weight(1f)
            )
            if (!durationText.isNullOrBlank()) {
                Text(
                    text = durationText,
                    style = DejaVuTypography.LcdBadge,
                    color = DejaVuColors.LcdAmber,
                    maxLines = 1
                )
            }
        }
    }
}

enum class WinampVisualizerMode {
    SPECTRUM,
    OSCILLOSCOPE,
    OFF
}

/**
 * Канвас 25-полосного сегментированного спектра / осциллографа Winamp Pro с матрицей погасших пикселей и затуханием на паузе.
 */
@Composable
fun WinampSpectrumCanvas(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    showPeakCaps: Boolean = true,
    mode: WinampVisualizerMode = WinampVisualizerMode.SPECTRUM,
    deckStyle: Boolean = false
) {
    val isObscured = LocalBackdropObscured.current
    val effectivePlaying = isPlaying && !isObscured && mode != WinampVisualizerMode.OFF
    val frameState = remember {
        mutableStateOf(AudioVisualizer.advanceSpectrumFrame(0.016f, effectivePlaying && mode == WinampVisualizerMode.SPECTRUM))
    }
    var pauseDecayFactor by remember { mutableFloatStateOf(if (effectivePlaying) 1f else 0f) }
    val waveformBuffer = remember { FloatArray(AudioVisualizer.WAVEFORM_POINTS) }
    val scopePath = remember { Path() }
    var scopeTick by remember { mutableLongStateOf(0L) }

    val followDisplay = LocalDisplayDecor.current
    LaunchedEffect(effectivePlaying, mode, followDisplay, isObscured) {
        if (isObscured || mode == WinampVisualizerMode.OFF) {
            pauseDecayFactor = 0f
            return@LaunchedEffect
        }
        if (effectivePlaying) {
            pauseDecayFactor = 1f
            val ticker = DecorFrameTicker(followDisplay)
            if (mode == WinampVisualizerMode.SPECTRUM) {
                while (isActive) {
                    ticker.awaitFrame { _, dt ->
                        frameState.value = AudioVisualizer.advanceSpectrumFrame(dt.coerceIn(0.005f, 0.05f), true)
                    }
                }
            } else {
                while (isActive) {
                    ticker.awaitFrame { _, _ ->
                        AudioVisualizer.readWaveform(waveformBuffer, true)
                        scopeTick++
                    }
                }
            }
        } else {
            val ticker = DecorFrameTicker(followDisplay)
            while (isActive && pauseDecayFactor > 0.001f) {
                ticker.awaitFrame { _, dt ->
                    val safeDt = dt.coerceIn(0.005f, 0.05f)
                    if (mode == WinampVisualizerMode.SPECTRUM) {
                        frameState.value = AudioVisualizer.advanceSpectrumFrame(safeDt, false)
                    } else {
                        scopeTick++
                    }
                    pauseDecayFactor = (pauseDecayFactor - safeDt * 2.4f).coerceAtLeast(0f)
                }
            }
            pauseDecayFactor = 0f
            if (mode == WinampVisualizerMode.SPECTRUM) {
                frameState.value = AudioVisualizer.advanceSpectrumFrame(0.016f, false)
            } else {
                waveformBuffer.fill(0f)
                scopeTick++
            }
        }
    }

    val numBars = AudioVisualizer.SPECTRUM_BAND_COUNT

    if (mode == WinampVisualizerMode.OFF) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "VIS OFF",
                style = DejaVuTypography.LcdBadge.copy(fontSize = 9.sp),
                color = DejaVuColors.LcdGreenDim
            )
        }
        return
    }

    Canvas(modifier = modifier) {
        val totalW = size.width
        val maxH = size.height
        if (totalW <= 0f || maxH <= 0f) return@Canvas

        if (mode == WinampVisualizerMode.OSCILLOSCOPE) {
            if (scopeTick < 0L) return@Canvas
            val midY = maxH / 2f
            drawLine(
                color = DejaVuColors.LcdUnlitSegment,
                start = Offset(0f, midY),
                end = Offset(totalW, midY),
                strokeWidth = 1.dp.toPx()
            )
            val n = waveformBuffer.size
            if (n >= 2) {
                scopePath.reset()
                val ampScale = (maxH * 0.44f) * pauseDecayFactor
                val dx = totalW / (n - 1).toFloat()
                for (i in 0 until n) {
                    val x = i * dx
                    val y = (midY - waveformBuffer[i].coerceIn(-1f, 1f) * ampScale).coerceIn(1f, maxH - 1f)
                    if (i == 0) scopePath.moveTo(x, y) else scopePath.lineTo(x, y)
                }
                drawPath(
                    path = scopePath,
                    color = if (pauseDecayFactor > 0.05f) DejaVuColors.LcdGreenBright else DejaVuColors.LcdGreenDim,
                    style = Stroke(
                        width = 1.6.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
            return@Canvas
        }

        val frame = frameState.value
        val levels = frame.levels
        val caps = frame.peakCaps
        if (deckStyle) {
            drawDeckSpectrum(levels, caps, numBars, pauseDecayFactor, showPeakCaps)
            return@Canvas
        }

        val spacing = 1.5.dp.toPx()
        val barW = ((totalW - (numBars - 1) * spacing) / numBars).coerceAtLeast(1.5.dp.toPx())
        val totalBarsW = numBars * barW + (numBars - 1) * spacing
        val startX = (totalW - totalBarsW) / 2f

        val segmentH = 2.dp.toPx().coerceAtLeast(1.5f)
        val segmentGap = 1.dp.toPx().coerceAtLeast(1f)
        val stepY = segmentH + segmentGap
        val peakH = 1.8.dp.toPx()
        val decay = pauseDecayFactor

        for (i in 0 until numBars) {
            val rawLevel = if (i < levels.size) levels[i] else AudioVisualizer.RESTING_LEVEL
            val scaledLevel = (rawLevel * decay).coerceIn(0f, 1f)
            val activeH = maxH * scaledLevel
            val x = startX + i * (barW + spacing)

            // Активные LED-сегменты снизу вверх; запоминаем верхний край, чтобы не рисовать фон под ними
            var highestLitBottom = maxH + stepY
            if (activeH >= segmentH * 0.45f) {
                var segBottom = maxH
                while (segBottom > maxH - activeH && segBottom - segmentH >= -0.5f) {
                    val segTop = (segBottom - segmentH).coerceAtLeast(0f)
                    val heightRatio = ((maxH - segTop) / maxH).coerceIn(0f, 1f)
                    val segColor = when {
                        heightRatio > 0.82f -> DejaVuColors.SpectrumPeak
                        heightRatio > 0.58f -> DejaVuColors.SpectrumHigh
                        heightRatio > 0.34f -> DejaVuColors.SpectrumMid
                        else -> DejaVuColors.SpectrumLow
                    }
                    drawRect(
                        color = segColor,
                        topLeft = Offset(x, segTop),
                        size = Size(barW, (segBottom - segTop).coerceAtLeast(1f))
                    )
                    highestLitBottom = segBottom
                    segBottom -= stepY
                }
            }

            // Погасшие пиксельные ячейки рисуем только выше активных сегментов (экономия GPU)
            var bgBottom = if (highestLitBottom <= maxH) highestLitBottom - stepY else maxH
            while (bgBottom - segmentH >= -0.5f) {
                val bgTop = (bgBottom - segmentH).coerceAtLeast(0f)
                drawRect(
                    color = DejaVuColors.LcdUnlitSegment,
                    topLeft = Offset(x, bgTop),
                    size = Size(barW, (bgBottom - bgTop).coerceAtLeast(1f))
                )
                bgBottom -= stepY
            }

            if (showPeakCaps && decay > 0.05f) {
                val rawCap = if (i < caps.size) caps[i].coerceAtLeast(rawLevel) else rawLevel
                val scaledCap = (rawCap * decay).coerceIn(0f, 1f)
                if (scaledCap > 0.04f) {
                    val capY = (maxH - maxH * scaledCap).coerceIn(0f, maxH - peakH)
                    drawRect(
                        color = DejaVuColors.SpectrumPeakCap,
                        topLeft = Offset(x, capY),
                        size = Size(barW, peakH)
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawDeckSpectrum(
    levels: FloatArray,
    caps: FloatArray,
    bandCount: Int,
    decay: Float,
    showPeakCaps: Boolean
) {
    val dot = 0.75.dp.toPx().roundToInt().coerceAtLeast(1).toFloat()
    val axisEnd = (size.height - dot).coerceAtLeast(0f)
    val tickCount = (maxOf(size.width, size.height) / dot).toInt()
    repeat(tickCount) { index ->
        val color = when (index % 4) {
            0 -> DejaVuColors.LcdCyan.copy(alpha = 0.42f)
            2 -> DejaVuColors.LcdCyan.copy(alpha = 0.88f)
            else -> return@repeat
        }
        val offset = index * dot
        if (offset + dot <= size.width) drawRect(color, Offset(offset, axisEnd), Size(dot, dot))
        if (offset + dot <= axisEnd) drawRect(color, Offset(0f, axisEnd - offset - dot), Size(dot, dot))
    }

    val step = dot * 2f
    val columnCount = (axisEnd / step).toInt()
    val columnWidth = (size.width - step) / bandCount
    if (columnCount < 1 || columnWidth <= dot) return
    val floor = AudioVisualizer.RESTING_LEVEL
    fun litSegments(value: Float): Int =
        (((value - floor) / (1f - floor)).coerceIn(0f, 1f) * decay * columnCount).roundToInt()

    repeat(bandCount) { band ->
        val level = levels.getOrElse(band) { floor }
        val lit = litSegments(level)
        val cap = litSegments(caps.getOrElse(band) { level }).coerceAtLeast(lit)
        val x = step + band * columnWidth
        repeat(lit) { segment ->
            val ratio = (segment + 1f) / columnCount
            val color = when {
                ratio > 0.82f -> DejaVuColors.SpectrumPeak
                ratio > 0.58f -> DejaVuColors.SpectrumHigh
                ratio > 0.34f -> DejaVuColors.SpectrumMid
                else -> DejaVuColors.SpectrumLow
            }
            drawRect(color, Offset(x, axisEnd - (segment + 1) * step), Size(columnWidth - dot, dot))
        }
        if (showPeakCaps && cap > 0) {
            val capY = (axisEnd - (cap + 1) * step).coerceAtLeast(0f)
            drawRect(DejaVuColors.SpectrumPeakCap, Offset(x, capY), Size(columnWidth - dot, dot))
        }
    }
}

/**
 * 25-полосный сегментированный спектральный анализатор Winamp Pro с парящими пиками в отдельном LCD-окошке.
 */
@Composable
fun WinampSpectrumAnalyzer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    showPeakCaps: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    WinampLcdBox(
        modifier = modifier
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClick
                        )
                        .pointerHoverIcon(PointerIcon.Hand)
                } else Modifier
            ),
        showDotGrid = false
    ) {
        WinampSpectrumCanvas(
            isPlaying = isPlaying,
            showPeakCaps = showPeakCaps,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 5.dp, vertical = 4.dp)
        )
    }
}

/**
 * Компактный 5-полосный спектр Winamp для мини-плеера Windowshade с затуханием на паузе.
 */
@Composable
fun WinampMiniSpectrum(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val isObscured = LocalBackdropObscured.current
    val effectivePlaying = isPlaying && !isObscured
    val frameState = remember {
        mutableStateOf(AudioVisualizer.advanceFrame(0.016f, effectivePlaying))
    }
    var pauseDecayFactor by remember { mutableFloatStateOf(if (effectivePlaying) 1f else 0f) }

    val followDisplay = LocalDisplayDecor.current
    LaunchedEffect(effectivePlaying, followDisplay, isObscured) {
        if (isObscured) {
            pauseDecayFactor = 0f
            return@LaunchedEffect
        }
        if (effectivePlaying) {
            pauseDecayFactor = 1f
            val ticker = DecorFrameTicker(followDisplay)
            while (isActive) {
                ticker.awaitFrame { _, dt ->
                    frameState.value = AudioVisualizer.advanceFrame(dt.coerceIn(0.005f, 0.05f), true)
                }
            }
        } else {
            val ticker = DecorFrameTicker(followDisplay)
            while (isActive && pauseDecayFactor > 0.001f) {
                ticker.awaitFrame { _, dt ->
                    val safeDt = dt.coerceIn(0.005f, 0.05f)
                    frameState.value = AudioVisualizer.advanceFrame(safeDt, false)
                    pauseDecayFactor = (pauseDecayFactor - safeDt * 2.4f).coerceAtLeast(0f)
                }
            }
            pauseDecayFactor = 0f
            frameState.value = AudioVisualizer.advanceFrame(0.016f, false)
        }
    }

    WinampLcdBox(
        modifier = modifier
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClick
                        )
                        .pointerHoverIcon(PointerIcon.Hand)
                } else Modifier
            ),
        showDotGrid = false
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
        ) {
            val frame = frameState.value
            val levels = frame.levels
            val caps = frame.peakCaps
            val count = AudioVisualizer.BAND_COUNT
            val totalW = size.width
            val maxH = size.height
            if (totalW <= 0f || maxH <= 0f) return@Canvas

            val spacing = 1.5.dp.toPx()
            val barW = ((totalW - (count - 1) * spacing) / count).coerceAtLeast(2f)
            val segmentH = 2.dp.toPx()
            val stepY = segmentH + 1.dp.toPx()
            val peakH = 1.5.dp.toPx()
            val decay = pauseDecayFactor

            for (i in 0 until count) {
                val rawLevel = if (i < levels.size) levels[i] else AudioVisualizer.RESTING_LEVEL
                val scaledLevel = (rawLevel * decay).coerceIn(0f, 1f)
                val activeH = maxH * scaledLevel
                val x = i * (barW + spacing)

                var highestLitBottom = maxH + stepY
                if (activeH >= segmentH * 0.45f) {
                    var segBottom = maxH
                    while (segBottom > maxH - activeH && segBottom - segmentH >= -0.5f) {
                        val segTop = (segBottom - segmentH).coerceAtLeast(0f)
                        val ratio = ((maxH - segTop) / maxH).coerceIn(0f, 1f)
                        val color = when {
                            ratio > 0.78f -> DejaVuColors.SpectrumPeak
                            ratio > 0.50f -> DejaVuColors.SpectrumHigh
                            else -> DejaVuColors.SpectrumLow
                        }
                        drawRect(
                            color = color,
                            topLeft = Offset(x, segTop),
                            size = Size(barW, (segBottom - segTop).coerceAtLeast(1f))
                        )
                        highestLitBottom = segBottom
                        segBottom -= stepY
                    }
                }

                var bgBottom = if (highestLitBottom <= maxH) highestLitBottom - stepY else maxH
                while (bgBottom - segmentH >= -0.5f) {
                    val bgTop = (bgBottom - segmentH).coerceAtLeast(0f)
                    drawRect(
                        color = DejaVuColors.LcdUnlitSegment,
                        topLeft = Offset(x, bgTop),
                        size = Size(barW, (bgBottom - bgTop).coerceAtLeast(1f))
                    )
                    bgBottom -= stepY
                }

                if (decay > 0.05f) {
                    val rawCap = if (i < caps.size) caps[i].coerceAtLeast(rawLevel) else rawLevel
                    val scaledCap = (rawCap * decay).coerceIn(0f, 1f)
                    if (scaledCap > 0.04f) {
                        val capY = (maxH - maxH * scaledCap).coerceIn(0f, maxH - peakH)
                        drawRect(
                            color = DejaVuColors.SpectrumPeakCap,
                            topLeft = Offset(x, capY),
                            size = Size(barW, peakH)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Полоса перемотки Winamp (POSBAR) с широкой и низкой латунной кареткой и горизонтальной насечкой.
 */
@Composable
fun WinampSeekBar(
    progress: Float,
    onSeekChange: (Float) -> Unit,
    onSeekEnd: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onSeekStart: ((Float) -> Unit)? = null,
    enabled: Boolean = true,
    progressProvider: (() -> Float)? = null,
    touchHeight: Dp = 36.dp
) {
    val currentOnStart by rememberUpdatedState(onSeekStart)
    val currentOnChange by rememberUpdatedState(onSeekChange)
    val currentOnEnd by rememberUpdatedState(onSeekEnd)
    val haptic = LocalHapticFeedback.current
    var isDragging by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(touchHeight)
            .alpha(if (enabled) 1f else 0.45f)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    val thumbHalfW = 21.dp.toPx()
                    val usableW = (width - thumbHalfW * 2f).coerceAtLeast(1f)
                    fun calcFraction(x: Float): Float = ((x - thumbHalfW) / usableW).coerceIn(0f, 1f)

                    isDragging = true
                    var currentFraction = calcFraction(down.position.x)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnStart?.invoke(currentFraction)
                    currentOnChange(currentFraction)

                    val pointerId = down.id
                    var finished = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || !change.pressed) {
                                finished = true
                                isDragging = false
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnEnd(currentFraction)
                                break
                            }
                            change.consume()
                            currentFraction = calcFraction(change.position.x)
                            currentOnChange(currentFraction)
                        }
                    } finally {
                        if (!finished) {
                            isDragging = false
                            currentOnEnd(currentFraction)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val grooveH = 9.dp.toPx()
            val grooveTop = (h - grooveH) / 2f
            val bw = 1.4.dp.toPx()

            // Вдавленная канавка в цвете шасси
            drawRect(color = DejaVuColors.ChassisDeep, topLeft = Offset(0f, grooveTop), size = Size(w, grooveH))
            drawRect(color = DejaVuColors.BevelDeepShadow, topLeft = Offset(0f, grooveTop), size = Size(w, bw))
            drawRect(color = DejaVuColors.BevelDeepShadow, topLeft = Offset(0f, grooveTop), size = Size(bw, grooveH))
            drawRect(color = DejaVuColors.BevelSoftLight, topLeft = Offset(0f, grooveTop + grooveH - bw), size = Size(w, bw))
            drawRect(color = DejaVuColors.BevelSoftLight, topLeft = Offset(w - bw, grooveTop), size = Size(bw, grooveH))

            val fraction = (progressProvider?.invoke() ?: progress).coerceIn(0f, 1f)
            val thumbW = 42.dp.toPx()
            val thumbH = 14.dp.toPx()
            val travelW = (w - thumbW).coerceAtLeast(0f)
            val thumbX = travelW * fraction
            val thumbTop = (h - thumbH) / 2f

            // Широкий и узкий золото-латунный 3D-ползунок (Brass POSBAR thumb)
            val thumbBrush = Brush.verticalGradient(
                colors = if (isDragging) {
                    listOf(DejaVuColors.BrassMid, DejaVuColors.BrassTop, DejaVuColors.BrassMid)
                } else {
                    listOf(DejaVuColors.BrassTop, DejaVuColors.BrassMid, DejaVuColors.BrassBottom)
                },
                startY = thumbTop,
                endY = thumbTop + thumbH
            )
            drawRect(
                brush = thumbBrush,
                topLeft = Offset(thumbX, thumbTop),
                size = Size(thumbW, thumbH)
            )
            // 3D-фаска ползунка
            val thumbBw = 1.2.dp.toPx()
            drawRect(color = Color(0xFFFFF4C2), topLeft = Offset(thumbX, thumbTop), size = Size(thumbW, thumbBw))
            drawRect(color = Color(0xFFFFF4C2), topLeft = Offset(thumbX, thumbTop), size = Size(thumbBw, thumbH))
            drawRect(color = DejaVuColors.BrassNotch, topLeft = Offset(thumbX, thumbTop + thumbH - thumbBw), size = Size(thumbW, thumbBw))
            drawRect(color = DejaVuColors.BrassNotch, topLeft = Offset(thumbX + thumbW - thumbBw, thumbTop), size = Size(thumbBw, thumbH))

            // Горизонтальная полоска-тиснение по центру ползунка
            val grooveLineW = (thumbW - 10.dp.toPx()).coerceAtLeast(8f)
            val grooveLineX = thumbX + (thumbW - grooveLineW) / 2f
            val grooveLineY = thumbTop + thumbH / 2f - 0.9.dp.toPx()
            drawRect(
                color = DejaVuColors.BrassNotch,
                topLeft = Offset(grooveLineX, grooveLineY),
                size = Size(grooveLineW, 1.3.dp.toPx())
            )
            drawRect(
                color = Color(0xFFFFF4C2).copy(alpha = 0.78f),
                topLeft = Offset(grooveLineX, grooveLineY + 1.3.dp.toPx()),
                size = Size(grooveLineW, 0.9.dp.toPx())
            )
        }
    }
}

/**
 * Слайдер громкости Winamp с зелёно-жёлто-красным пазом и металлическим бегунком [|||].
 */
@Composable
fun WinampVolumeSlider(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val currentOnChange by rememberUpdatedState(onVolumeChange)
    val haptic = LocalHapticFeedback.current

    Box(
        modifier = modifier
            .height(DejaVuDimens.SliderTouchHeight)
            .alpha(if (enabled) 1f else 0.45f)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    val thumbHalfW = 10.dp.toPx()
                    val usableW = (width - thumbHalfW * 2f).coerceAtLeast(1f)
                    fun calcVol(x: Float): Float = ((x - thumbHalfW) / usableW).coerceIn(0f, 1f)

                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnChange(calcVol(down.position.x))
                    val pointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId }
                        if (change == null || !change.pressed) break
                        change.consume()
                        currentOnChange(calcVol(change.position.x))
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val grooveH = 10.dp.toPx()
            val grooveTop = (h - grooveH) / 2f
            val bw = 1.2.dp.toPx()

            drawRect(color = DejaVuColors.LcdBackground, topLeft = Offset(0f, grooveTop), size = Size(w, grooveH))
            val innerW = (w - bw * 2f).coerceAtLeast(1f)
            val innerH = (grooveH - bw * 2f).coerceAtLeast(1f)
            val volFraction = volume.coerceIn(0f, 1f)

            if (volFraction > 0.01f) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            DejaVuColors.LcdGreen,
                            DejaVuColors.LcdAmber,
                            DejaVuColors.LcdRed
                        ),
                        startX = bw,
                        endX = bw + innerW
                    ),
                    topLeft = Offset(bw, grooveTop + bw),
                    size = Size(innerW * volFraction, innerH)
                )
            }

            drawRect(color = DejaVuColors.BevelDeepShadow, topLeft = Offset(0f, grooveTop), size = Size(w, bw))
            drawRect(color = DejaVuColors.BevelSoftLight, topLeft = Offset(0f, grooveTop + grooveH - bw), size = Size(w, bw))

            val thumbW = 20.dp.toPx()
            val thumbH = 20.dp.toPx()
            val thumbX = ((w - thumbW).coerceAtLeast(0f)) * volFraction
            val thumbTop = (h - thumbH) / 2f

            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(DejaVuColors.SilverTop, DejaVuColors.SilverBottom),
                    startY = thumbTop,
                    endY = thumbTop + thumbH
                ),
                topLeft = Offset(thumbX, thumbTop),
                size = Size(thumbW, thumbH)
            )
            drawRect(color = DejaVuColors.SilverEdgeLight, topLeft = Offset(thumbX, thumbTop), size = Size(thumbW, bw))
            drawRect(color = DejaVuColors.SilverEdgeLight, topLeft = Offset(thumbX, thumbTop), size = Size(bw, thumbH))
            drawRect(color = DejaVuColors.SilverEdgeShadow, topLeft = Offset(thumbX, thumbTop + thumbH - bw), size = Size(thumbW, bw))
            drawRect(color = DejaVuColors.SilverEdgeShadow, topLeft = Offset(thumbX + thumbW - bw, thumbTop), size = Size(bw, thumbH))

            // Вертикальные риски [|||]
            val lineTop = thumbTop + 4.dp.toPx()
            val lineH = thumbH - 8.dp.toPx()
            for (offset in listOf(-3.dp.toPx(), 0f, 3.dp.toPx())) {
                drawRect(
                    color = DejaVuColors.SilverGlyph,
                    topLeft = Offset(thumbX + thumbW / 2f + offset - 0.5.dp.toPx(), lineTop),
                    size = Size(1.dp.toPx(), lineH)
                )
            }
        }
    }
}

/**
 * Вертикальный слайдер полосы эквалайзера Winamp:
 * - Жёлто-золотое заполнение канавки и серебристый прямоугольный бегунок `[=]`.
 * - Тап и вертикальное перетаскивание (шаг 0.5 дБ), двойной тап сбрасывает полосу в 0 дБ.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WinampVerticalEqSlider(
    gainDb: Float,
    freqLabel: String,
    enabled: Boolean,
    onGainChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 118.dp
) {
    val currentOnGainChange by rememberUpdatedState(onGainChange)
    val haptic = LocalHapticFeedback.current

    val dbText = remember(gainDb) {
        val rounded = (gainDb * 10f).roundToInt() / 10f
        when {
            rounded > 0.05f -> "+${if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()}"
            rounded < -0.05f -> if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
            else -> "0"
        }
    }

    Column(
        modifier = modifier
            .widthIn(min = DejaVuDimens.EqSliderTouchWidth)
            .alpha(if (enabled) 1f else 0.45f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = dbText,
            style = DejaVuTypography.LcdBadge.copy(fontSize = 9.sp),
            color = if (abs(gainDb) > 0.4f) DejaVuColors.LcdAmber else DejaVuColors.TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1
        )

        Box(
            modifier = Modifier
                .height(trackHeight)
                .fillMaxWidth()
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = enabled,
                    onClick = {},
                    onDoubleClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnGainChange(0f)
                    }
                )
                .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val thumbHalfH = 8.dp.toPx()
                        val usableH = (h - thumbHalfH * 2f).coerceAtLeast(1f)
                        fun calcGain(y: Float): Float {
                            val fraction = (1f - ((y - thumbHalfH) / usableH)).coerceIn(0f, 1f)
                            val raw = (fraction * 24f - 12f).coerceIn(-12f, 12f)
                            return (raw * 2f).roundToInt() / 2f
                        }

                        var lastReported = calcGain(down.position.y)
                        val startPos = down.position
                        var moved = false

                        val pointerId = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || !change.pressed) break

                            val dy = abs(change.position.y - startPos.y)
                            val dx = abs(change.position.x - startPos.x)
                            if (moved || (dy > viewConfiguration.touchSlop * 0.5f && dy >= dx)) {
                                moved = true
                                change.consume()
                                val next = calcGain(change.position.y)
                                if (next != lastReported) {
                                    lastReported = next
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                currentOnGainChange(next)
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas

                val grooveW = 8.dp.toPx()
                val grooveLeft = (w - grooveW) / 2f
                val bw = 1.2.dp.toPx()

                // Вдавленный паз
                drawRect(color = DejaVuColors.LcdBackground, topLeft = Offset(grooveLeft, 0f), size = Size(grooveW, h))

                // Центральная риска 0 dB
                drawLine(
                    color = DejaVuColors.BevelLight,
                    start = Offset((w - 16.dp.toPx()) / 2f, h / 2f),
                    end = Offset((w + 16.dp.toPx()) / 2f, h / 2f),
                    strokeWidth = 1.dp.toPx()
                )

                val norm = ((gainDb + 12f) / 24f).coerceIn(0f, 1f)
                val fillTop = (h - bw) * (1f - norm)
                val fillH = (h - bw - fillTop).coerceAtLeast(0f)
                val gainColor = if (norm < 0.5f) {
                    lerp(DejaVuColors.SpectrumLow, DejaVuColors.SpectrumHigh, norm * 2f)
                } else {
                    lerp(DejaVuColors.SpectrumHigh, DejaVuColors.SpectrumPeak, (norm - 0.5f) * 2f)
                }

                if (fillH > 1f) {
                    drawRect(
                        color = gainColor,
                        topLeft = Offset(grooveLeft + bw, fillTop.coerceAtLeast(bw)),
                        size = Size((grooveW - bw * 2f).coerceAtLeast(2f), fillH)
                    )
                }

                // Фаски паза
                drawRect(color = DejaVuColors.BevelDeepShadow, topLeft = Offset(grooveLeft, 0f), size = Size(grooveW, bw))
                drawRect(color = DejaVuColors.BevelDeepShadow, topLeft = Offset(grooveLeft, 0f), size = Size(bw, h))
                drawRect(color = DejaVuColors.BevelSoftLight, topLeft = Offset(grooveLeft, h - bw), size = Size(grooveW, bw))
                drawRect(color = DejaVuColors.BevelSoftLight, topLeft = Offset(grooveLeft + grooveW - bw, 0f), size = Size(bw, h))

                // Серебристый бегунок [=]
                val thumbW = 24.dp.toPx().coerceAtMost(w - 2.dp.toPx())
                val thumbH = 16.dp.toPx()
                val thumbLeft = (w - thumbW) / 2f
                val thumbTop = (h - thumbH) * (1f - norm)

                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(DejaVuColors.SilverTop, DejaVuColors.SilverBottom),
                        startY = thumbTop,
                        endY = thumbTop + thumbH
                    ),
                    topLeft = Offset(thumbLeft, thumbTop),
                    size = Size(thumbW, thumbH)
                )
                drawRect(color = DejaVuColors.SilverEdgeLight, topLeft = Offset(thumbLeft, thumbTop), size = Size(thumbW, bw))
                drawRect(color = DejaVuColors.SilverEdgeLight, topLeft = Offset(thumbLeft, thumbTop), size = Size(bw, thumbH))
                drawRect(color = DejaVuColors.SilverEdgeShadow, topLeft = Offset(thumbLeft, thumbTop + thumbH - bw), size = Size(thumbW, bw))
                drawRect(color = DejaVuColors.SilverEdgeShadow, topLeft = Offset(thumbLeft + thumbW - bw, thumbTop), size = Size(bw, thumbH))

                // Риска в центре бегунка
                drawRect(
                    color = gainColor,
                    topLeft = Offset(thumbLeft + 4.dp.toPx(), thumbTop + thumbH / 2f - 1.dp.toPx()),
                    size = Size((thumbW - 8.dp.toPx()).coerceAtLeast(4f), 2.dp.toPx())
                )
            }
        }

        Text(
            text = freqLabel,
            style = DejaVuTypography.LcdBadge.copy(fontSize = 9.sp),
            color = DejaVuColors.TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

/**
 * Кривая АЧХ с цветом, соответствующим усилению на каждой частоте.
 */
@Composable
fun WinampEqCurveDisplay(
    gains: FloatArray,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val curvePath = remember { Path() }
    val ysBuffer = remember(gains.size) { FloatArray(gains.size.coerceAtLeast(1)) }
    val tangentsBuffer = remember(gains.size) { FloatArray(gains.size.coerceAtLeast(1)) }

    WinampLcdBox(
        modifier = modifier,
        showDotGrid = true
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            val w = size.width
            val h = size.height
            if (w <= 2f || h <= 2f) return@Canvas

            val midY = h / 2f
            // Базовая линия 0 dB
            val dashW = 3.dp.toPx()
            val dashGap = 3.dp.toPx()
            var xCursor = 0f
            while (xCursor < w) {
                drawLine(
                    color = DejaVuColors.LcdAmberDim,
                    start = Offset(xCursor, midY),
                    end = Offset((xCursor + dashW).coerceAtMost(w), midY),
                    strokeWidth = 1.dp.toPx()
                )
                xCursor += dashW + dashGap
            }

            if (gains.isEmpty()) return@Canvas
            val count = gains.size
            curvePath.reset()
            if (count == 1) {
                val norm = ((gains[0] + 12f) / 24f).coerceIn(0f, 1f)
                val py = h - norm * h
                curvePath.moveTo(0f, py)
                curvePath.lineTo(w, py)
            } else {
                val segDx = w / (count - 1).toFloat()
                for (i in 0 until count) {
                    val norm = ((gains[i] + 12f) / 24f).coerceIn(0f, 1f)
                    ysBuffer[i] = h - norm * h
                }
                // Монотонная кусочно-кубическая интерполяция: плавная кривая через все точки без выбросов
                tangentsBuffer[0] = (ysBuffer[1] - ysBuffer[0]) * 0.75f
                tangentsBuffer[count - 1] = (ysBuffer[count - 1] - ysBuffer[count - 2]) * 0.75f
                for (i in 1 until count - 1) {
                    val dPrev = ysBuffer[i] - ysBuffer[i - 1]
                    val dNext = ysBuffer[i + 1] - ysBuffer[i]
                    tangentsBuffer[i] = if (dPrev * dNext <= 0f) {
                        0f
                    } else {
                        (2f * dPrev * dNext) / (dPrev + dNext)
                    }
                }

                curvePath.moveTo(0f, ysBuffer[0])
                for (i in 0 until count - 1) {
                    val x0 = i * segDx
                    val x1 = (i + 1) * segDx
                    val cp1x = x0 + segDx / 3f
                    val cp1y = (ysBuffer[i] + tangentsBuffer[i] / 3f).coerceIn(0f, h)
                    val cp2x = x1 - segDx / 3f
                    val cp2y = (ysBuffer[i + 1] - tangentsBuffer[i + 1] / 3f).coerceIn(0f, h)
                    curvePath.cubicTo(cp1x, cp1y, cp2x, cp2y, x1, ysBuffer[i + 1])
                }
            }

            drawPath(
                path = curvePath,
                brush = Brush.verticalGradient(
                    0f to if (enabled) DejaVuColors.SpectrumPeak else DejaVuColors.SpectrumPeak.copy(alpha = 0.4f),
                    0.5f to if (enabled) DejaVuColors.SpectrumHigh else DejaVuColors.SpectrumHigh.copy(alpha = 0.4f),
                    1f to if (enabled) DejaVuColors.SpectrumLow else DejaVuColors.SpectrumLow.copy(alpha = 0.4f),
                    startY = 0f,
                    endY = h
                ),
                style = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
    }
}

/**
 * Классический металлический вертикальный скроллбар Winamp для списков треков (Playlist Editor).
 */
@Composable
fun WinampScrollbar(
    state: LazyListState,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val canScroll by remember {
        derivedStateOf { state.canScrollBackward || state.canScrollForward }
    }
    if (!canScroll) return

    val scrollInfo by remember {
        derivedStateOf {
            val layoutInfo = state.layoutInfo
            val total = layoutInfo.totalItemsCount
            val visible = layoutInfo.visibleItemsInfo
            if (total <= 0 || visible.isEmpty()) {
                Triple(0f, 0.25f, 1)
            } else {
                val visibleCount = visible.size
                val maxFirst = (total - visibleCount).coerceAtLeast(1)
                val first = visible.first()
                val itemH = first.size.coerceAtLeast(1).toFloat()
                val fracIdx = first.index + (-first.offset.toFloat() / itemH).coerceIn(0f, 1f)
                val fraction = (fracIdx / maxFirst.toFloat()).coerceIn(0f, 1f)
                val ratio = (visibleCount.toFloat() / total.toFloat()).coerceIn(0.08f, 0.72f)
                Triple(fraction, ratio, maxFirst)
            }
        }
    }

    val (scrollFraction, thumbRatio, maxFirstIndex) = scrollInfo
    var isDragging by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .width(10.dp)
            .fillMaxHeight()
            .background(DejaVuColors.ChassisDeep),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        // Верхняя кнопка прокрутки [▲]
        Box(
            modifier = Modifier
                .size(10.dp)
                .winampSilverBevel(pressed = false, bevelWidth = 1.dp)
                .clickable {
                    val step = (state.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
                    val target = (state.firstVisibleItemIndex - step).coerceAtLeast(0)
                    coroutineScope.launch { state.animateScrollToItem(target) }
                }
                .pointerHoverIcon(PointerIcon.Hand),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(6.dp)) {
                val p = Path().apply {
                    moveTo(size.width / 2f, size.height * 0.2f)
                    lineTo(size.width * 0.85f, size.height * 0.8f)
                    lineTo(size.width * 0.15f, size.height * 0.8f)
                    close()
                }
                drawPath(p, color = DejaVuColors.SilverGlyph)
            }
        }

        // Желоб и серебристый ползунок
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .winampInsetLcd(
                    bevelWidth = 1.dp,
                    backgroundColor = DejaVuColors.ChassisDeep,
                    showDotGrid = false
                )
                .pointerHoverIcon(PointerIcon.Hand)
                .pointerInput(maxFirstIndex) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isDragging = true
                        val trackH = size.height.toFloat().coerceAtLeast(1f)
                        fun scrollToY(y: Float) {
                            val frac = (y / trackH).coerceIn(0f, 1f)
                            val targetIdx = (frac * maxFirstIndex).roundToInt().coerceIn(0, maxFirstIndex)
                            coroutineScope.launch { state.scrollToItem(targetIdx) }
                        }
                        scrollToY(down.position.y)
                        val pointerId = down.id
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                if (change == null || !change.pressed) break
                                change.consume()
                                scrollToY(change.position.y)
                            }
                        } finally {
                            isDragging = false
                        }
                    }
                }
        ) {
            val thumbH = (maxHeight * thumbRatio).coerceIn(22.dp, maxHeight)
            val travel = (maxHeight - thumbH).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .offset(y = travel * scrollFraction)
                    .fillMaxWidth()
                    .height(thumbH)
                    .winampSilverBevel(pressed = isDragging, bevelWidth = 1.dp),
                contentAlignment = Alignment.Center
            ) {
                // Классические горизонтальные насечки на бегунке
                Canvas(modifier = Modifier.size(width = 6.dp, height = 7.dp)) {
                    val lineH = 1.dp.toPx()
                    for (idx in 0..2) {
                        val y = idx * 2.5.dp.toPx()
                        if (y + lineH <= size.height) {
                            drawRect(
                                color = DejaVuColors.SilverGlyphMuted,
                                topLeft = Offset(0f, y),
                                size = Size(size.width, lineH)
                            )
                        }
                    }
                }
            }
        }

        // Нижняя кнопка прокрутки [▼]
        Box(
            modifier = Modifier
                .size(10.dp)
                .winampSilverBevel(pressed = false, bevelWidth = 1.dp)
                .clickable {
                    val step = (state.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
                    val target = (state.firstVisibleItemIndex + step).coerceAtMost(maxFirstIndex)
                    coroutineScope.launch { state.animateScrollToItem(target) }
                }
                .pointerHoverIcon(PointerIcon.Hand),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(6.dp)) {
                val p = Path().apply {
                    moveTo(size.width * 0.15f, size.height * 0.2f)
                    lineTo(size.width * 0.85f, size.height * 0.2f)
                    lineTo(size.width / 2f, size.height * 0.8f)
                    close()
                }
                drawPath(p, color = DejaVuColors.SilverGlyph)
            }
        }
    }
}

