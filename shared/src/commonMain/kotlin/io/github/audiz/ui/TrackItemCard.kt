package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.TrackOrigin
import io.github.audiz.models.effectiveCoverUri
import io.github.audiz.ui.dejavu.DejaVuTrackItemRow

/**
 * 📦 Состояние отображения трека в списке
 */
data class TrackItemState(
    val isDownloading: Boolean = false,
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isDownloaded: Boolean = false,
    val trackOrigin: TrackOrigin = TrackOrigin.YANDEX_ONLINE,
    val isInPlaylist: Boolean = false,
    val playbackPositionMs: Long = 0L,
    val playbackPositionProvider: (() -> Long)? = null,
    val playbackDurationMs: Long = 0L,
    val isHighlighted: Boolean = false,
    val isBestResult: Boolean = false,
    val trackNumber: Int? = null,
    val designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS
)

/**
 * ⚡ Обработчики действий для трека
 */
data class TrackItemActions(
    val onPlay: () -> Unit,
    val onTogglePlayPause: () -> Unit = {},
    val onSeek: (Long) -> Unit = {},
    val onDownload: () -> Unit,
    val onDelete: (() -> Unit)? = null,
    val onAddToPlaylist: (() -> Unit)? = null,
    val onRemoveFromPlaylist: (() -> Unit)? = null,
    val onPlayNext: (() -> Unit)? = null,
    val onAddToQueue: (() -> Unit)? = null,
    val onOpenArtist: (() -> Unit)? = null,
    val onOpenAlbum: (() -> Unit)? = null,
    val onSelectAudioSource: (() -> Unit)? = null,
    val queueEdit: QueueRowEdit? = null,
)

data class QueueRowEdit(
    val index: Int,
    val first: Int,
    val last: Int,
    val change: (Int, Int?) -> Unit
)

@Composable
internal fun QueueRowMenu(edit: QueueRowEdit, dismiss: () -> Unit) {
    fun applyChange(to: Int?) {
        dismiss()
        edit.change(edit.index, to)
    }
    HorizontalDivider()
    if (edit.index > edit.first) {
        DropdownMenuItem(text = { Text("Выше в очереди") }, onClick = { applyChange(edit.index - 1) })
    }
    if (edit.index < edit.last) {
        DropdownMenuItem(text = { Text("Ниже в очереди") }, onClick = { applyChange(edit.index + 1) })
    }
    DropdownMenuItem(text = { Text("Убрать из очереди") }, onClick = { applyChange(null) })
}

/**
 * 🎵 Единая карточка трека для экранов артиста, плейлистов и результатов поиска.
 */
@Composable
fun TrackItemCard(
    track: FullTrackInfo,
    state: TrackItemState,
    actions: TrackItemActions,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") showAlbum: Boolean = true,
) {
    if (state.designStyle == AppDesignStyle.DEJA_VU || LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        DejaVuTrackItemRow(
            track = track,
            state = state,
            actions = actions,
            modifier = modifier
        )
    } else {
        LiquidGlassTrackItemRow(
            track = track,
            state = state,
            actions = actions,
            modifier = modifier
        )
    }
}

/**
 * 🍏 Строка трека в чистом стиле Apple Music (Flat Inset List):
 * - Квадратная обложка альбома слева (46х46) со скруглением 8 dp.
 * - Чистый белый заголовок и серый артист без серых рамок.
 * - Три вертикальные точки справа с контекстным меню всех действий.
 * - Тонкий разделитель Inset Divider.
 */
@Composable
private fun LiquidGlassTrackItemRow(
    track: FullTrackInfo,
    state: TrackItemState,
    actions: TrackItemActions,
    modifier: Modifier = Modifier
) {
    val coverBitmap = rememberCoverBitmap(if (state.trackNumber == null) track.effectiveCoverUri else null, 200)
    val artistsString = remember(track.id, track.artists) { track.artists.joinToString { it.name } }
    var menuExpanded by remember { mutableStateOf(false) }
    val isDarkTheme = isAppThemeDark()
    val accentPalette = LocalLiquidAccentPalette.current
    val highlightAccent = accentPalette.primary
    val animatedTitleColor by animateColorAsState(
        targetValue = if (state.isActive) highlightAccent else MaterialTheme.colorScheme.onSurface,
        animationSpec = FluidMotion.defaultTween(160),
        label = "trackItemTitle"
    )
    val animatedHighlightBg by animateColorAsState(
        targetValue = if (state.isHighlighted) highlightAccent.copy(alpha = if (isDarkTheme) 0.16f else 0.10f) else Color.Transparent,
        animationSpec = FluidMotion.defaultTween(160),
        label = "trackItemBg"
    )
    val animatedHighlightBorder by animateColorAsState(
        targetValue = if (state.isHighlighted) highlightAccent.copy(alpha = if (isDarkTheme) 0.45f else 0.35f) else Color.Transparent,
        animationSpec = FluidMotion.defaultTween(160),
        label = "trackItemBorder"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (state.isHighlighted) {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(animatedHighlightBg)
                        .border(
                            width = 0.85.dp,
                            color = animatedHighlightBorder,
                            shape = RoundedCornerShape(14.dp)
                        )
                } else {
                    Modifier
                }
            )
            .clickable {
                if (state.isActive) {
                    actions.onTogglePlayPause()
                } else {
                    actions.onPlay()
                }
            }
            .pointerHoverIcon(PointerIcon.Hand)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (state.isHighlighted) 8.dp else 4.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.trackNumber != null) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (state.isActive || state.isHighlighted) {
                                highlightAccent.copy(alpha = if (isDarkTheme) 0.18f else 0.12f)
                            } else {
                                Color.Transparent
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.isActive) {
                        if (state.isPlaying) {
                            NowPlayingIndicator(
                                isPlaying = true,
                                color = highlightAccent,
                                maxHeight = 16.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Воспроизвести",
                                tint = highlightAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        Text(
                            text = state.trackNumber.toString(),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (state.isHighlighted) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 14.sp
                            ),
                            color = if (state.isHighlighted) highlightAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // 🎨 Обложка трека (46x46 dp, закругление 8 dp)
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    accentPalette.badgeGradientStart,
                                    accentPalette.badgeGradientEnd
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    // Индикатор воспроизведения прямо на обложке
                    if (state.isActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (state.isPlaying) {
                                NowPlayingIndicator(isPlaying = true, color = Color.White, maxHeight = 16.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Воспроизвести",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            val aiStatus = io.github.audiz.ai.rememberTrackAiStatus(track)
            val sourceStatus = io.github.audiz.censor.rememberTrackSourceStatus(track)
            val localSubStatus = io.github.audiz.censor.rememberTrackLocalSubstitution(track)
            val isLocalSubstituted = state.trackOrigin != TrackOrigin.LOCAL_FILE && localSubStatus.isLocalSubstituted
            val localOnSelectSource = io.github.audiz.censor.LocalOnSelectTrackSource.current
            val effectiveSelectSource: (() -> Unit)? = actions.onSelectAudioSource
                ?: localOnSelectSource?.let { cb -> { cb(track) } }

            // 📝 Название и исполнитель
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (state.isActive) FontWeight.Bold else FontWeight.SemiBold,
                            fontSize = 15.sp
                        ),
                        color = animatedTitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (aiStatus.isAiTrack) {
                        AiContentBadge(
                            description = "Трек создан с помощью ИИ (Slopless)",
                            compact = true
                        )
                    }
                    if (sourceStatus.hasBadge) {
                        TrackSourceBadge(
                            status = sourceStatus,
                            compact = true,
                            onClick = effectiveSelectSource
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    TrackOriginBadgeIcon(
                        origin = state.trackOrigin,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        size = 13.dp
                    )
                    Text(
                        text = if (artistsString.isNotBlank()) {
                            artistsString
                        } else if (state.trackOrigin == TrackOrigin.LOCAL_FILE) {
                            "Локальный файл"
                        } else {
                            "Яндекс Музыка"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (aiStatus.isAiArtist) {
                        AiContentBadge(
                            description = "ИИ-исполнитель (Slopless)",
                            compact = true
                        )
                    }
                }
            }

            // 🔘 Индикатор загруженного трека + статус загрузки / кнопка «...»
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AnimatedRowPill(
                    visible = state.trackOrigin != TrackOrigin.LOCAL_FILE && (state.isDownloaded || isLocalSubstituted) && !state.isDownloading,
                    gap = 0.dp
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF1D9E75)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Трек скачан",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                if (state.isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp).padding(2.dp),
                        strokeWidth = 2.dp,
                        color = highlightAccent
                    )
                } else {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "Действия с треком",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                    // Контекстное меню действий Apple Music
                    AppDropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (state.isActive && state.isPlaying) "Пауза" else "Слушать") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (state.isActive && state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                if (state.isActive) actions.onTogglePlayPause() else actions.onPlay()
                            }
                        )

                        if (actions.onAddToPlaylist != null) {
                            DropdownMenuItem(
                                text = { Text(if (state.isInPlaylist) "В плейлисте" else "Добавить в плейлист") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (state.isInPlaylist) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                                        contentDescription = null,
                                        tint = if (state.isInPlaylist) highlightAccent else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    actions.onAddToPlaylist.invoke()
                                }
                            )
                        }

                        if (state.trackOrigin != TrackOrigin.LOCAL_FILE) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when {
                                            state.isDownloaded -> "Скачано на устройство"
                                            isLocalSubstituted -> "Локальный файл (ЛОК)"
                                            else -> "Скачать на диск"
                                        }
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (state.isDownloaded || isLocalSubstituted) Icons.Filled.Check else Icons.Filled.CloudDownload,
                                        contentDescription = null,
                                        tint = if (state.isDownloaded || isLocalSubstituted) highlightAccent else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    if (isLocalSubstituted && !state.isDownloaded && effectiveSelectSource != null) {
                                        effectiveSelectSource()
                                    } else {
                                        actions.onDownload()
                                    }
                                }
                            )
                            if (effectiveSelectSource != null) {
                                DropdownMenuItem(
                                    text = { Text("Источник воспроизведения...") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.AutoFixHigh,
                                            contentDescription = null,
                                            tint = if (sourceStatus.isOverridden) highlightAccent else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    trailingIcon = if (sourceStatus.hasBadge) {
                                        { TrackSourceBadge(status = sourceStatus, compact = true) }
                                    } else null,
                                    onClick = {
                                        menuExpanded = false
                                        effectiveSelectSource()
                                    }
                                )
                            }
                        }

                        if ((state.isDownloaded || state.trackOrigin == TrackOrigin.LOCAL_FILE) && actions.onDelete != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (state.trackOrigin == TrackOrigin.LOCAL_FILE) "Удалить с устройства" else "Удалить с диска",
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    actions.onDelete.invoke()
                                }
                            )
                        } else if (actions.onRemoveFromPlaylist != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Убрать из плейлиста", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    actions.onRemoveFromPlaylist.invoke()
                                }
                            )
                        }

                        if (actions.onOpenArtist != null || actions.onOpenAlbum != null) {
                            HorizontalDivider()
                            if (actions.onOpenArtist != null) {
                                DropdownMenuItem(
                                    text = { Text("Перейти к исполнителю") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Person,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        actions.onOpenArtist.invoke()
                                    }
                                )
                            }
                            if (actions.onOpenAlbum != null) {
                                DropdownMenuItem(
                                    text = { Text("Перейти к альбому") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Album,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        actions.onOpenAlbum.invoke()
                                    }
                                )
                            }
                        }

                        actions.queueEdit?.let { edit ->
                            io.github.audiz.ui.QueueRowMenu(edit) { menuExpanded = false }
                        }
                        if (actions.onPlayNext != null || actions.onAddToQueue != null) {
                            HorizontalDivider()
                            if (actions.onPlayNext != null) {
                                DropdownMenuItem(
                                    text = { Text("Следующим") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.SkipNext,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        actions.onPlayNext.invoke()
                                    }
                                )
                            }
                            if (actions.onAddToQueue != null) {
                                DropdownMenuItem(
                                    text = { Text("В очередь") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        actions.onAddToQueue.invoke()
                                    }
                                )
                            }
                        }
                    }
                }
            }
            }
        }

        // Тонкий Inset Divider снизу строки
        if (!state.isHighlighted) {
            HorizontalDivider(
                modifier = Modifier.padding(start = if (state.trackNumber != null) 52.dp else 62.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
            )
        }
    }
}

@Composable
private fun TrackOriginBadgeIcon(
    origin: TrackOrigin,
    tint: Color,
    size: androidx.compose.ui.unit.Dp = 14.dp
) {
    val (icon, description) = when (origin) {
        TrackOrigin.LOCAL_FILE -> Icons.Filled.Folder to "Локальный файл"
        TrackOrigin.YANDEX_DOWNLOADED -> Icons.Filled.Cloud to "Яндекс Музыка (скачан)"
        TrackOrigin.YANDEX_ONLINE -> Icons.Filled.Cloud to "Яндекс Музыка (онлайн)"
    }
    Icon(
        imageVector = icon,
        contentDescription = description,
        tint = tint,
        modifier = Modifier.size(size)
    )
}
