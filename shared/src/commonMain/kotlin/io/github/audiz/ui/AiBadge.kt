package io.github.audiz.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.winampInsetLcd

/**
 * Компактный бейдж «ИИ» в стиле проекта Slopless для маркировки треков и исполнителей,
 * созданных с помощью генеративного ИИ.
 */
@Composable
fun AiContentBadge(
    label: String = "ИИ",
    description: String = "Контент создан с помощью ИИ (Slopless)",
    onPlayerSurface: Boolean = false,
    compact: Boolean = false,
    active: Boolean = true,
    modifier: Modifier = Modifier
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        val glowProgress by animateFloatAsState(
            targetValue = if (active) 1f else 0f,
            animationSpec = tween(durationMillis = 180),
            label = "dejaVuAiGlow"
        )
        val inactiveTextColor = Color(0xFF3E2226)
        val activeBgTint = Color(0xFF1F0709)
        val activeHighlightTint = Color(0xFF6B2429)
        val textColor = lerp(inactiveTextColor, DejaVuColors.LcdRed, glowProgress)
        val textShadow = if (glowProgress > 0.01f) {
            Shadow(
                color = DejaVuColors.LcdRed.copy(alpha = 0.62f * glowProgress),
                offset = Offset.Zero,
                blurRadius = 8f * glowProgress
            )
        } else null

        Box(
            modifier = modifier
                .semantics { contentDescription = if (active) description else "ИИ-контент не обнаружен" }
                .clip(DejaVuShapes.LcdShape)
                .winampInsetLcd(
                    bevelWidth = 1.dp,
                    backgroundColor = DejaVuColors.LcdBackground,
                    topLeftShadow = DejaVuColors.BevelDeepShadow,
                    bottomRightHighlight = DejaVuColors.BevelSoftLight,
                    showDotGrid = false
                )
                .drawBehind {
                    if (glowProgress > 0.01f) {
                        val w = size.width
                        val h = size.height
                        val bw = 1.dp.toPx().coerceAtMost(minOf(w, h) / 3f)
                        drawRect(
                            color = activeBgTint.copy(alpha = glowProgress),
                            topLeft = Offset(bw, bw),
                            size = Size((w - bw * 2f).coerceAtLeast(0f), (h - bw * 2f).coerceAtLeast(0f))
                        )
                        val highlight = lerp(DejaVuColors.BevelSoftLight, activeHighlightTint, glowProgress)
                        drawRect(color = highlight, topLeft = Offset(0f, h - bw), size = Size(w, bw))
                        drawRect(color = highlight, topLeft = Offset(w - bw, 0f), size = Size(bw, h))
                    }
                }
                .padding(
                    horizontal = if (compact) 4.dp else 5.dp,
                    vertical = if (compact) 1.5.dp else 2.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label.uppercase(),
                style = DejaVuTypography.LcdBadge.copy(
                    fontSize = if (compact) 9.5.sp else 10.5.sp,
                    lineHeight = if (compact) 11.sp else 12.sp,
                    letterSpacing = 0.5.sp,
                    shadow = textShadow
                ),
                color = textColor,
                maxLines = 1,
                softWrap = false
            )
        }
        return
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accentRed = when {
        onPlayerSurface && isDark -> Color(0xFFFF7A7A)
        onPlayerSurface && !isDark -> Color(0xFFDC2626)
        isDark -> Color(0xFFF87171)
        else -> Color(0xFFDC2626)
    }
    val backgroundColor = when {
        onPlayerSurface && isDark -> Color(0xFF1F1214).copy(alpha = 0.58f)
        onPlayerSurface && !isDark -> Color.White.copy(alpha = 0.72f)
        else -> Color(0xFFEF4444).copy(alpha = if (isDark) 0.14f else 0.10f)
    }
    val borderColor = accentRed.copy(alpha = if (onPlayerSurface) 0.62f else 0.45f)
    val shape = RoundedCornerShape(if (compact) 4.dp else 5.dp)

    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = if (compact) 9.sp else 10.sp,
            lineHeight = if (compact) 11.sp else 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.2.sp
        ),
        color = accentRed,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            .semantics { contentDescription = description }
            .background(backgroundColor, shape)
            .border(width = 0.75.dp, color = borderColor, shape = shape)
            .padding(
                horizontal = if (compact) 4.dp else 5.dp,
                vertical = if (compact) 1.dp else 1.5.dp
            )
    )
}
