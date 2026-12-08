package io.github.audiz.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.audiz.playlist.PlaylistDownloadProgress

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CollectionDownloadPanel(
    progress: PlaylistDownloadProgress,
    onTogglePause: (() -> Unit)?,
    onCancel: (() -> Unit)?,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh
) {
    val colors = MaterialTheme.colorScheme
    val downloadColor = colors.primary
    val isDark = isAppThemeDark()
    val existingColor = if (isDark) Color(0xFF79D4A3) else Color(0xFF21673F)
    val localColor = if (isDark) Color(0xFFEAC276) else Color(0xFF8A5500)
    val processed = progress.downloadedCount + progress.skippedCount +
        progress.alreadyDownloadedCount + progress.localCount
    val stage = when {
        progress.isIndeterminate && progress.totalCount > 0 ->
            "Проверяем файлы · ${progress.checkedCount} из ${progress.totalCount}"
        progress.isIndeterminate -> "Получаем список треков…"
        progress.isPaused -> "На паузе · $processed из ${progress.totalCount}"
        progress.isPauseRequested -> "Пауза после текущего трека"
        else -> "$processed из ${progress.totalCount} обработано"
    }

    CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
        Column(
            modifier = modifier.fillMaxWidth().background(containerColor)
                .padding(start = 12.dp, end = 4.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = progress.playlistTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(stage, style = MaterialTheme.typography.bodySmall)
                }
                if (onTogglePause != null) {
                    IconButton(onClick = onTogglePause, enabled = !progress.isIndeterminate) {
                        Icon(
                            imageVector = if (progress.isPauseRequested) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            contentDescription = if (progress.isPauseRequested) "Продолжить скачивание" else "Приостановить скачивание"
                        )
                    }
                }
                if (onCancel != null) {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Filled.Close, contentDescription = "Отменить скачивание")
                    }
                }
            }

            val barModifier = Modifier.fillMaxWidth().padding(end = 8.dp).height(6.dp)
                .clip(RoundedCornerShape(3.dp))
            if (progress.isIndeterminate) {
                LinearProgressIndicator(modifier = barModifier, color = downloadColor)
            } else {
                val total = progress.totalCount.coerceAtLeast(1).toFloat()
                Canvas(barModifier.progressSemantics((processed / total).coerceIn(0f, 1f))) {
                    val unit = size.width / total
                    val downloadedWidth = progress.downloadedCount * unit
                    val localWidth = progress.localCount * unit
                    val existingWidth = progress.alreadyDownloadedCount * unit
                    drawRect(colors.surfaceVariant)
                    drawRect(downloadColor, size = Size(downloadedWidth, size.height))
                    drawRect(
                        colors.error,
                        topLeft = Offset(downloadedWidth, 0f),
                        size = Size(progress.skippedCount * unit, size.height)
                    )
                    drawRect(
                        existingColor,
                        topLeft = Offset(size.width - localWidth - existingWidth, 0f),
                        size = Size(existingWidth, size.height)
                    )
                    drawRect(
                        localColor,
                        topLeft = Offset(size.width - localWidth, 0f),
                        size = Size(localWidth, size.height)
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Скачано: ${progress.downloadedCount}", color = downloadColor, style = MaterialTheme.typography.labelSmall)
                    Text("Уже было: ${progress.alreadyDownloadedCount}", color = existingColor, style = MaterialTheme.typography.labelSmall)
                    Text("ЛОК: ${progress.localCount}", color = localColor, style = MaterialTheme.typography.labelSmall)
                    if (progress.skippedCount > 0) {
                        Text("Недоступно: ${progress.skippedCount}", color = colors.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (progress.currentTrackTitle.isNotBlank()) {
                    Text(
                        text = progress.currentTrackTitle,
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
