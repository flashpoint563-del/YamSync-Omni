package io.github.audiz.ui.sync

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.sync.YamSyncManager
import io.github.audiz.ui.GlassCheckCircle
import io.github.audiz.ui.GlassDivider
import io.github.audiz.ui.GlassPrimaryButton

/**
 * 📥 Вкладка 3: Выборочная загрузка аудиофайлов по требованию
 */
@Composable
internal fun YamSyncFilesTab(syncManager: YamSyncManager) {
    if (!syncManager.isConnected) {
        SyncEmptyState(
            icon = Icons.Default.LinkOff,
            title = "Нет активного соединения",
            subtitle = "Свяжите устройства на вкладке «Связь»"
        )
        return
    }

    if (syncManager.missingFiles.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF67C23A), modifier = Modifier.size(48.dp))
                Spacer(modifier = Modifier.height(8.dp))
                Text("Все файлы уже на месте!", fontWeight = FontWeight.Bold, color = Color.White)
                Text(
                    "Все треки из плейлистов присутствуют на диске устройства",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.65f),
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Панель массового выбора
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { syncManager.toggleSelectAllFiles() }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(vertical = 2.dp, horizontal = 2.dp)
            ) {
                GlassCheckCircle(
                    checked = syncManager.selectedFiles.size == syncManager.missingFiles.size,
                    size = 20.dp
                )
                Text(
                    text = "Выбрать все (${syncManager.missingFiles.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
            }

            val totalBytes = syncManager.missingFiles
                .filter { it.matchKey in syncManager.selectedFiles }
                .sumOf { it.fileSize }
            Text(
                text = formatMb(totalBytes),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.68f)
            )
        }

        GlassDivider()

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(syncManager.missingFiles, key = { index, track -> "${track.matchKey}_$index" }) { _, track ->
                val isSelected = syncManager.selectedFiles.contains(track.matchKey)
                val transfer = syncManager.fileTransfers[track.matchKey]
                val accent = MaterialTheme.colorScheme.primary
                val shape = RoundedCornerShape(14.dp)

                Surface(
                    shape = shape,
                    color = if (isSelected) accent.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.055f),
                    border = BorderStroke(
                        width = 0.75.dp,
                        color = if (isSelected) accent.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.11f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .clickable { syncManager.toggleFileSelection(track.matchKey) }
                        .pointerHoverIcon(PointerIcon.Hand)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GlassCheckCircle(
                                checked = isSelected,
                                size = 20.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.5.sp,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${track.artist} • ${track.fileName}",
                                    fontSize = 11.5.sp,
                                    color = Color.White.copy(alpha = 0.64f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (track.fileSize > 0) {
                                Text(
                                    text = formatMb(track.fileSize),
                                    fontSize = 11.5.sp,
                                    color = Color.White.copy(alpha = 0.68f)
                                )
                            }
                        }

                        // Прогресс загрузки трека
                        if (transfer != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            if (transfer.isCompleted) {
                                if (transfer.error != null) {
                                    Text(
                                        text = "Ошибка: ${transfer.error}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    Text(
                                        text = "✓ Загружено",
                                        fontSize = 11.sp,
                                        color = Color(0xFF2DD881),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                LinearProgressIndicator(
                                    progress = { transfer.progressFraction },
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                                )
                                val speedKb = transfer.speedBytesPerSec / 1024
                                Text(
                                    text = "${transfer.progressPercent}% • $speedKb КБ/с",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }

        GlassDivider()

        // Нижняя кнопка скачивания
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.04f))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            GlassPrimaryButton(
                onClick = { syncManager.downloadSelectedFiles() },
                enabled = syncManager.selectedFiles.isNotEmpty() && !syncManager.isDownloadingFiles,
                modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp)
            ) {
                if (syncManager.isDownloadingFiles) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Идёт скачивание...")
                } else {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Скачать выбранные файлы (${syncManager.selectedFiles.size})")
                }
            }
        }
    }
}
