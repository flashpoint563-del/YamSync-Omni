package io.github.audiz.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.DispatcherIO
import io.github.audiz.SearchViewModel
import io.github.audiz.censor.TrackSourceMode
import io.github.audiz.censor.TrackSourceOverride
import io.github.audiz.isPlatformPickerSupported
import io.github.audiz.launchAudioOrPlaylistFilePicker
import io.github.audiz.localFileExists
import io.github.audiz.models.FckCensorOriginalTrackMeta
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.resolvedYandexTrackId
import io.github.audiz.player.LocalMatchQuality
import io.github.audiz.player.LocalMatchSource
import io.github.audiz.player.LocalTrackResolution
import io.github.audiz.player.TrackMatchQuery
import io.github.audiz.resolveLocalPath
import kotlinx.coroutines.withContext

private data class TrackSourceInspectSnapshot(
    val cleanTrackId: String,
    val originalMeta: FckCensorOriginalTrackMeta?,
    val hasFckAudio: Boolean,
    val isFckMetaSpoofed: Boolean,
    val detectedLocalMatch: LocalTrackResolution?
)

/**
 * Диалог выбора и ручного переопределения источника воспроизведения трека (Этап 3).
 * Позволяет пользователю:
 * - Увидеть, откуда берётся аудио и метаданные (Мои папки / скачанное / FckCensor / Яндекс);
 * - Принудительно выбрать локальный файл, поток FckCensor, оригинал Яндекса или сбросить в «Авто».
 */
@Composable
fun TrackSourceDialog(
    track: FullTrackInfo?,
    viewModel: SearchViewModel,
    onDismiss: () -> Unit
) {
    if (track == null) return

    val cleanId = remember(track.id, track.realId) {
        viewModel.trackSourceOverrideManager.normalizeKey(track.resolvedYandexTrackId() ?: track.id)
            ?: track.id.removePrefix("local:").substringBefore(":")
    }
    val artistName = remember(track.id, track.artists) {
        track.artists.joinToString(", ") { it.name }.trim()
    }
    val registry = viewModel.fckCensorRegistry
    val overrideManager = viewModel.trackSourceOverrideManager
    @Suppress("UNUSED_VARIABLE")
    val overrideVersion = overrideManager.overrideVersion
    val activeOverride = overrideManager.getOverride(cleanId) ?: TrackSourceOverride()

    var snapshot by remember(cleanId, track.title, artistName) {
        mutableStateOf<TrackSourceInspectSnapshot?>(null)
    }

    LaunchedEffect(cleanId, track.title, artistName, overrideVersion, viewModel.enableCensorBypass, viewModel.prioritizeCustomLocalSources, viewModel.fuzzyLocalMatching) {
        val inspected = withContext(DispatcherIO) {
            val origMeta = registry.getOriginalMeta(cleanId)
            val alts = if (origMeta != null && origMeta.title.isNotBlank() &&
                (!origMeta.title.equals(track.title, ignoreCase = true) ||
                    !origMeta.artist.equals(artistName, ignoreCase = true))
            ) {
                listOf(
                    TrackMatchQuery(
                        trackId = cleanId,
                        artist = origMeta.artist,
                        title = origMeta.title,
                        durationMs = origMeta.durationMs
                    )
                )
            } else {
                emptyList()
            }
            val localMatch = viewModel.localTrackResolver.resolveForPlayback(
                trackId = cleanId,
                artist = artistName,
                title = track.title,
                selectedQuality = viewModel.settingsManager.selectedQuality,
                durationMs = track.durationMs,
                alternativeQueries = alts
            )
            TrackSourceInspectSnapshot(
                cleanTrackId = cleanId,
                originalMeta = origMeta,
                hasFckAudio = registry.hasAnyAudioReplacement(cleanId),
                isFckMetaSpoofed = registry.isMetadataSpoofed(cleanId) ||
                    registry.isAlbumSpoofed(track.albums.firstOrNull()?.id),
                detectedLocalMatch = localMatch
            )
        }
        snapshot = inspected
    }

    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val titleColor = if (isDejaVu) MaterialTheme.colorScheme.onSurface else Color.White
    val mutedColor = if (isDejaVu) MaterialTheme.colorScheme.onSurfaceVariant else Color.White.copy(alpha = 0.72f)
    val selectedMode = activeOverride.mode
    val customPath = activeOverride.customLocalPath?.trim().orEmpty()
    val hasValidCustomFile = customPath.isNotBlank() && localFileExists(resolveLocalPath(customPath))

    AppAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Источник воспроизведения",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (artistName.isNotBlank()) "$artistName — ${track.title}" else track.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val orig = snapshot?.originalMeta
                if (orig != null && (!orig.title.equals(track.title, ignoreCase = true) || !orig.artist.equals(artistName, ignoreCase = true))) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFF59E0B).copy(alpha = 0.12f),
                        border = BorderStroke(0.75.dp, Color(0xFFF59E0B).copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Метаданные в Яндекс Музыке (до подмены FckCensor):",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFFBBF24)
                            )
                            Text(
                                text = listOfNotNull(
                                    orig.artist.takeIf { it.isNotBlank() },
                                    orig.title.takeIf { it.isNotBlank() }
                                ).joinToString(" — ").ifBlank { "—" },
                                style = MaterialTheme.typography.bodySmall,
                                color = titleColor
                            )
                        }
                    }
                }

                // Вариант 1: Авто (по приоритетам)
                val autoSummary = buildString {
                    val localMatch = snapshot?.detectedLocalMatch
                    when {
                        localMatch != null && localMatch.source == LocalMatchSource.CUSTOM_SOURCE -> {
                            val pct = (localMatch.score * 100).toInt().coerceIn(0, 100)
                            val q = when (localMatch.matchQuality) {
                                LocalMatchQuality.EXACT -> "100%"
                                LocalMatchQuality.NORMALIZED -> "$pct%"
                                LocalMatchQuality.FUZZY -> "нечётко $pct%"
                            }
                            append("Сейчас: папка «${localMatch.sourceName ?: "Мои папки"}» ($q)")
                        }
                        localMatch != null && localMatch.source == LocalMatchSource.DOWNLOADED_LIBRARY -> {
                            append("Сейчас: скачанный файл в библиотеке")
                        }
                        snapshot?.hasFckAudio == true -> {
                            append("Сейчас: внешний аудиопоток FckCensor")
                        }
                        else -> {
                            append("Сейчас: онлайн-поток Яндекс Музыки")
                        }
                    }
                }
                TrackSourceOptionRow(
                    title = "Авто (по приоритетам)",
                    subtitle = "$autoSummary\nПриоритет: Мои папки → Скачанное → FckCensor → Яндекс",
                    icon = Icons.Filled.AutoFixHigh,
                    selected = selectedMode == TrackSourceMode.AUTO,
                    enabled = true,
                    onClick = {
                        viewModel.clearTrackSourceOverride(cleanId)
                    }
                )

                // Вариант 2: Локальный файл вручную
                val manualFileSubtitle = when {
                    hasValidCustomFile -> "Файл: ${activeOverride.customLocalLabel ?: customPath.replace('\\', '/').substringAfterLast('/')}"
                    customPath.isNotBlank() -> "Файл не найден: $customPath"
                    else -> "Привязать конкретный MP3/FLAC/M4A/OGG с устройства"
                }
                TrackSourceOptionRow(
                    title = "Локальный файл вручную",
                    subtitle = manualFileSubtitle,
                    icon = Icons.Filled.FolderOpen,
                    selected = selectedMode == TrackSourceMode.LOCAL_FILE,
                    enabled = true,
                    onClick = {
                        if (hasValidCustomFile) {
                            viewModel.setTrackSourceMode(cleanId, TrackSourceMode.LOCAL_FILE)
                        } else if (isPlatformPickerSupported) {
                            launchAudioOrPlaylistFilePicker { picked ->
                                if (!picked.isNullOrBlank()) {
                                    viewModel.setTrackCustomLocalFile(cleanId, picked)
                                }
                            }
                        }
                    },
                    trailingAction = if (isPlatformPickerSupported) {
                        {
                            GlassSecondaryButton(
                                onClick = {
                                    launchAudioOrPlaylistFilePicker { picked ->
                                        if (!picked.isNullOrBlank()) {
                                            viewModel.setTrackCustomLocalFile(cleanId, picked)
                                        }
                                    }
                                },
                                cornerRadius = 10.dp,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Выбрать", fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    } else null
                )

                // Вариант 3: Поток FckCensor
                val hasFckAudio = snapshot?.hasFckAudio == true
                TrackSourceOptionRow(
                    title = "Поток FckCensor",
                    subtitle = if (hasFckAudio) {
                        "Воспроизводить из базы FckCensor (игнорировать локальные файлы)"
                    } else {
                        "Для этого трека нет аудиоподмены в базе FckCensor"
                    },
                    icon = Icons.Filled.MusicNote,
                    selected = selectedMode == TrackSourceMode.FCK_CENSOR,
                    enabled = hasFckAudio,
                    onClick = {
                        if (hasFckAudio) {
                            viewModel.setTrackSourceMode(cleanId, TrackSourceMode.FCK_CENSOR)
                        }
                    }
                )

                // Вариант 4: Оригинал Яндекс Музыки
                TrackSourceOptionRow(
                    title = "Оригинал (Яндекс Музыка)",
                    subtitle = "Игнорировать локальные папки и аудиоподмену FckCensor",
                    icon = Icons.Filled.Cloud,
                    selected = selectedMode == TrackSourceMode.YANDEX_ORIGINAL,
                    enabled = true,
                    onClick = {
                        viewModel.setTrackSourceMode(cleanId, TrackSourceMode.YANDEX_ORIGINAL)
                    }
                )

                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = mutedColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(14.dp).padding(top = 2.dp)
                    )
                    Text(
                        text = "Дисклеймер: разблокированные аудиопотоки и метаданные FkCensorData / FckCensor поступают из сторонних публичных источников «как есть»; ваш токен Яндекс Музыки им не передаётся.",
                        style = MaterialTheme.typography.labelSmall,
                        color = mutedColor.copy(alpha = 0.85f)
                    )
                }
            }
        },
        confirmButton = {
            GlassPrimaryButton(
                onClick = onDismiss,
                cornerRadius = 12.dp,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text("Готово")
            }
        },
        dismissButton = if (selectedMode != TrackSourceMode.AUTO) {
            {
                GlassSecondaryButton(
                    onClick = {
                        viewModel.clearTrackSourceOverride(cleanId)
                    },
                    cornerRadius = 12.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("Сбросить в Авто")
                }
            }
        } else null
    )
}

@Composable
private fun TrackSourceOptionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val accent = MaterialTheme.colorScheme.primary
    val bgColor = when {
        selected -> accent.copy(alpha = if (isDejaVu) 0.22f else 0.18f)
        isDejaVu -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        else -> Color.White.copy(alpha = 0.06f)
    }
    val borderColor = if (selected) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f)
    val titleColor = if (isDejaVu) MaterialTheme.colorScheme.onSurface else Color.White
    val subtitleColor = if (isDejaVu) MaterialTheme.colorScheme.onSurfaceVariant else Color.White.copy(alpha = 0.72f)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 1.1.dp else 0.75.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.48f)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) accent else subtitleColor,
                modifier = Modifier.size(18.dp)
            )
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else subtitleColor,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor
                )
            }
            if (trailingAction != null) {
                trailingAction()
            }
        }
    }
}
