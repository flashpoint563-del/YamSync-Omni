package io.github.audiz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    modifier: Modifier = Modifier
) {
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
