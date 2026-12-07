package io.github.audiz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.censor.TrackSourceStatus
import io.github.audiz.censor.TrackSubstitutionKind
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.winampInsetLcd

/**
 * Компактный бейдж источника воспроизведения и подмен (Этап 3):
 * - ЛОК: локальный файл из «Моих папок и плейлистов» или выбранный вручную
 * - FCK: разблокированные метаданные/обложка/аудиопоток по базе FckCensor
 * - ЯНД: вручную выбран оригинальный поток Яндекс Музыки
 */
@Composable
fun TrackSourceBadge(
    status: TrackSourceStatus,
    onPlayerSurface: Boolean = false,
    compact: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (!status.hasBadge) return

    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        val (lcdColor, bgTint, borderHighlight) = when (status.kind) {
            TrackSubstitutionKind.LOCAL_MANUAL,
            TrackSubstitutionKind.LOCAL_CUSTOM_FOLDER -> Triple(
                DejaVuColors.LcdGreenBright,
                Color(0xFF071D0E),
                Color(0xFF216A39)
            )
            TrackSubstitutionKind.FCK_CENSOR_AUDIO,
            TrackSubstitutionKind.FCK_CENSOR_META -> Triple(
                DejaVuColors.LcdAmber,
                Color(0xFF1F1606),
                Color(0xFF70511B)
            )
            TrackSubstitutionKind.YANDEX_FORCED_ORIGINAL -> Triple(
                DejaVuColors.LcdGreen,
                Color(0xFF0B171D),
                Color(0xFF2B596C)
            )
            TrackSubstitutionKind.NONE -> return
        }

        Box(
            modifier = modifier
                .semantics { contentDescription = status.badgeDescription }
                .clip(DejaVuShapes.LcdShape)
                .winampInsetLcd(
                    bevelWidth = 1.dp,
                    backgroundColor = DejaVuColors.LcdBackground,
                    topLeftShadow = DejaVuColors.BevelDeepShadow,
                    bottomRightHighlight = DejaVuColors.BevelSoftLight,
                    showDotGrid = false
                )
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    val bw = 1.dp.toPx().coerceAtMost(minOf(w, h) / 3f)
                    drawRect(
                        color = bgTint,
                        topLeft = Offset(bw, bw),
                        size = Size((w - bw * 2f).coerceAtLeast(0f), (h - bw * 2f).coerceAtLeast(0f))
                    )
                    drawRect(color = borderHighlight, topLeft = Offset(0f, h - bw), size = Size(w, bw))
                    drawRect(color = borderHighlight, topLeft = Offset(w - bw, 0f), size = Size(bw, h))
                }
                .then(
                    if (onClick != null) {
                        Modifier
                            .clickable(role = Role.Button, onClick = onClick)
                            .pointerHoverIcon(PointerIcon.Hand)
                    } else {
                        Modifier
                    }
                )
                .padding(
                    horizontal = if (compact) 4.dp else 5.dp,
                    vertical = if (compact) 1.5.dp else 2.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = status.badgeLabel.uppercase(),
                style = DejaVuTypography.LcdBadge.copy(
                    fontSize = if (compact) 9.5.sp else 10.5.sp,
                    lineHeight = if (compact) 11.sp else 12.sp,
                    letterSpacing = 0.5.sp,
                    shadow = Shadow(
                        color = lcdColor.copy(alpha = 0.52f),
                        offset = Offset.Zero,
                        blurRadius = 6f
                    )
                ),
                color = lcdColor,
                maxLines = 1,
                softWrap = false
            )
        }
        return
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accentColor = when (status.kind) {
        TrackSubstitutionKind.LOCAL_MANUAL,
        TrackSubstitutionKind.LOCAL_CUSTOM_FOLDER -> when {
            onPlayerSurface && isDark -> Color(0xFF4ADE80)
            isDark -> Color(0xFF34D399)
            else -> Color(0xFF059669)
        }
        TrackSubstitutionKind.FCK_CENSOR_AUDIO,
        TrackSubstitutionKind.FCK_CENSOR_META -> when {
            onPlayerSurface && isDark -> Color(0xFFFBBF24)
            isDark -> Color(0xFFF59E0B)
            else -> Color(0xFFD97706)
        }
        TrackSubstitutionKind.YANDEX_FORCED_ORIGINAL -> when {
            onPlayerSurface && isDark -> Color(0xFF60A5FA)
            isDark -> Color(0xFF38BDF8)
            else -> Color(0xFF0284C7)
        }
        TrackSubstitutionKind.NONE -> return
    }

    val backgroundColor = when {
        onPlayerSurface && isDark -> Color(0xFF14181E).copy(alpha = 0.60f)
        onPlayerSurface && !isDark -> Color.White.copy(alpha = 0.78f)
        else -> accentColor.copy(alpha = if (isDark) 0.14f else 0.11f)
    }
    val borderColor = accentColor.copy(alpha = if (onPlayerSurface) 0.65f else 0.45f)
    val shape = RoundedCornerShape(if (compact) 4.dp else 5.dp)

    Text(
        text = status.badgeLabel,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = if (compact) 9.sp else 10.sp,
            lineHeight = if (compact) 11.sp else 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.2.sp
        ),
        color = accentColor,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            .semantics { contentDescription = status.badgeDescription }
            .clip(shape)
            .background(backgroundColor, shape)
            .border(width = 0.75.dp, color = borderColor, shape = shape)
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(role = Role.Button, onClick = onClick)
                        .pointerHoverIcon(PointerIcon.Hand)
                } else {
                    Modifier
                }
            )
            .padding(
                horizontal = if (compact) 4.dp else 5.dp,
                vertical = if (compact) 1.dp else 1.5.dp
            )
    )
}
