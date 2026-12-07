package io.github.audiz.ui.dejavu

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.ai.rememberArtistAiStatus
import io.github.audiz.ai.rememberTrackAiStatus
import io.github.audiz.censor.LocalOnSelectTrackSource
import io.github.audiz.censor.rememberTrackLocalSubstitution
import io.github.audiz.censor.rememberTrackSourceStatus
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.TrackOrigin
import io.github.audiz.models.effectiveCoverUri
import io.github.audiz.ui.AiContentBadge
import io.github.audiz.ui.AppDropdownMenu
import io.github.audiz.ui.NowPlayingIndicator
import io.github.audiz.ui.TrackItemActions
import io.github.audiz.ui.TrackItemState
import io.github.audiz.ui.TrackSourceBadge
import io.github.audiz.ui.rememberCoverBitmap

/**
 * 🎛️ Строка трека в стиле "Deja Vu" (Winamp Playlist Editor):
 * - Чёрный LCD-фон `#030405`, зелёный шрифт `#00E63A` (активный — `#FFFFFF` на синем `#122C5E`).
 * - Табличное время длительности и компактная обложка/номер трека в вдавленной 3D-рамке.
 * - Кнопка контекстного меню `⋮` с зоной касания ≥ 44 dp.
 */
@Composable
fun DejaVuTrackItemRow(
    track: FullTrackInfo,
    state: TrackItemState,
    actions: TrackItemActions,
    modifier: Modifier = Modifier
) {
    val coverBitmap = rememberCoverBitmap(if (state.trackNumber == null) track.effectiveCoverUri else null, 180)
    val artistsString = remember(track.id, track.artists) { track.artists.joinToString { it.name } }
    var menuExpanded by remember { mutableStateOf(false) }

    val rowBg = when {
        state.isActive -> DejaVuColors.PlaylistSelectedBg
        state.isHighlighted -> DejaVuColors.ChassisElevated
        else -> DejaVuColors.LcdPlaylistBackground
    }
    val titleColor = when {
        state.isActive || state.isHighlighted -> DejaVuColors.PlaylistActiveText
        else -> DejaVuColors.PlaylistTrackGreen
    }
    val artistColor = if (state.isActive || state.isHighlighted) {
        DejaVuColors.TextPrimary
    } else {
        DejaVuColors.LcdGreenMuted
    }
    val durationText = if (track.durationMs > 0L) formatWinampTime(track.durationMs) else "--:--"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(rowBg)
            .drawBehind {
                drawRect(
                    color = if (state.isActive) DejaVuColors.LcdCyan.copy(alpha = 0.45f) else DejaVuColors.BevelDark,
                    topLeft = Offset(0f, size.height - 1.dp.toPx()),
                    size = Size(size.width, 1.dp.toPx())
                )
            }
            .clickable(role = Role.Button) {
                if (state.isActive) actions.onTogglePlayPause() else actions.onPlay()
            }
            .pointerHoverIcon(PointerIcon.Hand)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.trackNumber != null) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 40.dp)
                        .winampInsetLcd(
                            bevelWidth = 1.dp,
                            backgroundColor = if (state.isActive) DejaVuColors.PlaylistSelectedBg else DejaVuColors.LcdBackground,
                            showDotGrid = false
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.isActive) {
                        if (state.isPlaying) {
                            NowPlayingIndicator(
                                isPlaying = true,
                                color = DejaVuColors.PlaylistActiveText,
                                maxHeight = 14.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Воспроизвести",
                                tint = DejaVuColors.PlaylistActiveText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        Text(
                            text = "${state.trackNumber}.",
                            style = DejaVuTypography.PlaylistRow.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (state.isHighlighted) DejaVuColors.PlaylistCurrentAccent else DejaVuColors.LcdGreenMuted,
                            maxLines = 1
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .winampInsetLcd(bevelWidth = 1.dp, showDotGrid = false)
                        .padding(1.5.dp),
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
                            tint = DejaVuColors.LcdGreenMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    if (state.isActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (state.isPlaying) {
                                NowPlayingIndicator(
                                    isPlaying = true,
                                    color = DejaVuColors.PlaylistCurrentAccent,
                                    maxHeight = 14.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Воспроизвести",
                                    tint = DejaVuColors.PlaylistCurrentAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            val aiStatus = rememberTrackAiStatus(track)
            val sourceStatus = rememberTrackSourceStatus(track)
            val localSubStatus = rememberTrackLocalSubstitution(track)
            val isLocalSubstituted = state.trackOrigin != TrackOrigin.LOCAL_FILE && localSubStatus.isLocalSubstituted
            val localOnSelectSource = LocalOnSelectTrackSource.current
            val effectiveSelectSource: (() -> Unit)? = actions.onSelectAudioSource
                ?: localOnSelectSource?.let { cb -> { cb(track) } }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = track.title,
                        style = DejaVuTypography.PlaylistRow.copy(
                            fontSize = 13.5.sp,
                            fontWeight = if (state.isActive) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = titleColor,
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

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (state.trackOrigin == TrackOrigin.LOCAL_FILE) {
                            Icons.Filled.Folder
                        } else {
                            Icons.Filled.Cloud
                        },
                        contentDescription = null,
                        tint = artistColor,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (artistsString.isNotBlank()) {
                            artistsString
                        } else if (state.trackOrigin == TrackOrigin.LOCAL_FILE) {
                            "Локальный файл"
                        } else {
                            "Яндекс Музыка"
                        },
                        style = DejaVuTypography.LcdBadge.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        color = artistColor,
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

            // Длительность в стиле Winamp + статус загрузки + меню действий
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (state.trackOrigin != TrackOrigin.LOCAL_FILE && (state.isDownloaded || isLocalSubstituted) && !state.isDownloading) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .winampInsetLcd(
                                bevelWidth = 1.dp,
                                backgroundColor = DejaVuColors.LcdBackground,
                                showDotGrid = false
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Трек скачан",
                            tint = DejaVuColors.LcdGreenBright,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }

                Text(
                    text = durationText,
                    style = DejaVuTypography.LcdBadge.copy(fontSize = 11.sp),
                    color = if (state.isActive) DejaVuColors.PlaylistActiveText else DejaVuColors.LcdAmber,
                    maxLines = 1
                )

                if (state.isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp).padding(3.dp),
                        strokeWidth = 2.dp,
                        color = DejaVuColors.LcdAmber
                    )
                } else {
                    Box {
                        Box(
                            modifier = Modifier
                                .size(width = 36.dp, height = 44.dp)
                                .clickable(role = Role.Button) { menuExpanded = true }
                                .pointerHoverIcon(PointerIcon.Hand),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "Действия с треком",
                                tint = if (state.isActive) DejaVuColors.PlaylistActiveText else DejaVuColors.LcdGreenMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        AppDropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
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
                                            imageVector = if (state.isInPlaylist) {
                                                Icons.AutoMirrored.Filled.PlaylistAddCheck
                                            } else {
                                                Icons.AutoMirrored.Filled.PlaylistAdd
                                            },
                                            contentDescription = null,
                                            tint = if (state.isInPlaylist) DejaVuColors.LcdGreenBright else Color.Unspecified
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
                                            tint = if (state.isDownloaded || isLocalSubstituted) DejaVuColors.LcdGreenBright else Color.Unspecified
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
                                                tint = if (sourceStatus.isOverridden) DejaVuColors.LcdAmber else Color.Unspecified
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
                                        leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                                        onClick = {
                                            menuExpanded = false
                                            actions.onOpenArtist.invoke()
                                        }
                                    )
                                }
                                if (actions.onOpenAlbum != null) {
                                    DropdownMenuItem(
                                        text = { Text("Перейти к альбому") },
                                        leadingIcon = { Icon(Icons.Filled.Album, contentDescription = null) },
                                        onClick = {
                                            menuExpanded = false
                                            actions.onOpenAlbum.invoke()
                                        }
                                    )
                                }
                            }

                            if (actions.onPlayNext != null || actions.onAddToQueue != null) {
                                HorizontalDivider()
                                if (actions.onPlayNext != null) {
                                    DropdownMenuItem(
                                        text = { Text("Следующим") },
                                        leadingIcon = { Icon(Icons.Filled.SkipNext, contentDescription = null) },
                                        onClick = {
                                            menuExpanded = false
                                            actions.onPlayNext.invoke()
                                        }
                                    )
                                }
                                if (actions.onAddToQueue != null) {
                                    DropdownMenuItem(
                                        text = { Text("В очередь") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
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
    }
}

/**
 * 🎛️ Карточка трека в результатах поиска для стиля "Deja Vu".
 */
@Composable
fun DejaVuSearchTrackRow(
    track: FullTrackInfo,
    state: TrackItemState,
    actions: TrackItemActions,
    modifier: Modifier = Modifier
) {
    val coverBitmap = rememberCoverBitmap(track.effectiveCoverUri, 180)
    val artists = track.artists.joinToString { it.name }
    val album = track.albums.firstOrNull()?.title
    val subtitle = listOfNotNull(artists.takeIf { it.isNotBlank() }, album).joinToString(" • ")
        .ifBlank { "Яндекс Музыка" }
    val aiStatus = rememberTrackAiStatus(track)
    val searchSourceStatus = rememberTrackSourceStatus(track)
    val searchLocalSubStatus = rememberTrackLocalSubstitution(track)
    val isSearchLocalSubstituted = state.trackOrigin != TrackOrigin.LOCAL_FILE && searchLocalSubStatus.isLocalSubstituted
    val searchSelectSource = actions.onSelectAudioSource
        ?: LocalOnSelectTrackSource.current?.let { cb -> { cb(track) } }

    WinampPanel(
        modifier = modifier.fillMaxWidth(),
        elevated = state.isActive || state.isBestResult,
        bevelWidth = 1.5.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (state.isActive) DejaVuColors.PlaylistSelectedBg else DejaVuColors.LcdPlaylistBackground)
                .clickable(role = Role.Button) {
                    if (state.isActive) actions.onTogglePlayPause() else actions.onPlay()
                }
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .winampInsetLcd(bevelWidth = 1.dp, showDotGrid = false)
                        .padding(1.5.dp),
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
                            tint = DejaVuColors.LcdGreenMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (state.isActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.52f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (state.isPlaying) {
                                NowPlayingIndicator(
                                    isPlaying = true,
                                    color = DejaVuColors.PlaylistCurrentAccent,
                                    maxHeight = 14.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Воспроизвести",
                                    tint = DejaVuColors.PlaylistCurrentAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = track.title,
                            style = DejaVuTypography.PlaylistRow.copy(
                                fontSize = 13.5.sp,
                                fontWeight = if (state.isActive) FontWeight.Bold else FontWeight.SemiBold
                            ),
                            color = if (state.isActive) DejaVuColors.PlaylistActiveText else DejaVuColors.PlaylistTrackGreen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (aiStatus.isAiTrack) {
                            AiContentBadge(description = "Трек создан с помощью ИИ (Slopless)", compact = true)
                        }
                        if (searchSourceStatus.hasBadge) {
                            TrackSourceBadge(
                                status = searchSourceStatus,
                                compact = true,
                                onClick = searchSelectSource
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        if (track.durationMs > 0L) {
                            Text(
                                text = formatWinampTime(track.durationMs),
                                style = DejaVuTypography.LcdBadge,
                                color = if (state.isActive) DejaVuColors.PlaylistActiveText else DejaVuColors.LcdAmber
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (state.isBestResult) {
                            Text(
                                text = "TRK",
                                modifier = Modifier
                                    .winampInsetLcd(
                                        bevelWidth = 1.dp,
                                        backgroundColor = DejaVuColors.LcdBackground,
                                        showDotGrid = false
                                    )
                                    .padding(horizontal = 5.dp, vertical = 1.5.dp),
                                style = DejaVuTypography.LcdBadge.copy(fontSize = 9.5.sp),
                                color = DejaVuColors.LcdGreenBright,
                                maxLines = 1
                            )
                        }
                        Text(
                            text = subtitle,
                            style = DejaVuTypography.LcdBadge.copy(fontWeight = FontWeight.Normal, fontSize = 11.sp),
                            color = if (state.isActive) DejaVuColors.TextPrimary else DejaVuColors.LcdGreenMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (aiStatus.isAiArtist) {
                            AiContentBadge(description = "ИИ-исполнитель (Slopless)", compact = true)
                        }
                    }
                }
            }

            // Панель быстрых тактильных кнопок
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WinampSilverButton(
                    onClick = { if (state.isActive) actions.onTogglePlayPause() else actions.onPlay() },
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 36.dp)
                ) {
                    Icon(
                        imageVector = if (state.isActive && state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (state.isActive && state.isPlaying) "Пауза" else "Воспроизвести",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(if (state.isActive && state.isPlaying) "PAUSE" else "PLAY")
                }

                actions.onAddToPlaylist?.let { add ->
                    WinampLedToggleButton(
                        label = "PL",
                        checked = state.isInPlaylist,
                        icon = if (state.isInPlaylist) {
                            Icons.AutoMirrored.Filled.PlaylistAddCheck
                        } else {
                            Icons.AutoMirrored.Filled.PlaylistAdd
                        },
                        onClick = add,
                        minHeight = 36.dp
                    )
                }

                if (state.trackOrigin != TrackOrigin.LOCAL_FILE && searchSelectSource != null) {
                    WinampChassisButton(
                        onClick = searchSelectSource,
                        selected = searchSourceStatus.isOverridden,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.defaultMinSize(minWidth = 38.dp, minHeight = 36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoFixHigh,
                            contentDescription = "Источник воспроизведения",
                            tint = if (searchSourceStatus.isOverridden || searchSourceStatus.hasBadge) {
                                DejaVuColors.LcdAmber
                            } else {
                                DejaVuColors.TextPrimary
                            },
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                if (state.isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp).padding(3.dp),
                        strokeWidth = 2.dp,
                        color = DejaVuColors.LcdAmber
                    )
                } else {
                    val effectiveSaved = state.isDownloaded || isSearchLocalSubstituted
                    WinampLedToggleButton(
                        label = if (effectiveSaved) "SAVED" else "SAVE",
                        checked = effectiveSaved,
                        icon = if (effectiveSaved) Icons.Filled.Check else Icons.Filled.CloudDownload,
                        onClick = {
                            if (isSearchLocalSubstituted && !state.isDownloaded && searchSelectSource != null) {
                                searchSelectSource()
                            } else {
                                actions.onDownload()
                            }
                        },
                        minHeight = 36.dp
                    )
                    if (state.isDownloaded && state.trackOrigin != TrackOrigin.LOCAL_FILE && actions.onDelete != null) {
                        WinampChassisButton(
                            onClick = actions.onDelete,
                            minHeight = 36.dp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Удалить с диска",
                                tint = DejaVuColors.LcdRed,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            if (state.isActive && state.playbackDurationMs > 0L) {
                WinampSeekBar(
                    progress = if (state.playbackDurationMs > 0L) {
                        ((state.playbackPositionProvider?.invoke() ?: state.playbackPositionMs).toFloat() / state.playbackDurationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f,
                    progressProvider = if (state.playbackPositionProvider != null) {
                        {
                            val pos = state.playbackPositionProvider.invoke()
                            (pos.toFloat() / state.playbackDurationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                        }
                    } else null,
                    onSeekChange = {},
                    onSeekEnd = { fraction ->
                        actions.onSeek((fraction * state.playbackDurationMs).toLong())
                    },
                    modifier = Modifier.height(26.dp)
                )
            }
        }
    }
}

/**
 * 🎛️ Карточка артиста, альбома или плейлиста в результатах поиска для стиля "Deja Vu".
 */
@Composable
fun DejaVuEntityRow(
    title: String,
    typeLabel: String,
    meta: List<String>,
    entityType: String,
    coverUri: String?,
    artistId: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isBestResult: Boolean = false
) {
    val coverBitmap = if (!coverUri.isNullOrBlank()) rememberCoverBitmap(coverUri, 200) else null
    val icon = when (entityType) {
        "artist" -> Icons.Filled.Person
        "playlist" -> Icons.AutoMirrored.Filled.QueueMusic
        "album" -> Icons.Filled.Album
        else -> Icons.Filled.MusicNote
    }
    val entityColor = when (entityType) {
        "artist" -> DejaVuColors.LcdAmber
        "album" -> DejaVuColors.LcdCyan
        "playlist" -> DejaVuColors.LcdGreenBright
        else -> DejaVuColors.LcdAmber
    }
    val lcdBadgeLabel = when (entityType) {
        "artist" -> "ART"
        "album" -> when {
            typeLabel.equals("Сингл", ignoreCase = true) -> "SGL"
            typeLabel.equals("Сборник", ignoreCase = true) -> "CMP"
            else -> "ALB"
        }
        "playlist" -> "PL"
        else -> "ITEM"
    }
    val isArtistAi = if (entityType == "artist") rememberArtistAiStatus(artistId) else false
    val metaText = meta.filter { it.isNotBlank() }.joinToString(" • ")

    WinampPanel(
        modifier = modifier.fillMaxWidth(),
        elevated = isBestResult,
        bevelWidth = 1.5.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isBestResult) {
                        Modifier.border(1.dp, entityColor.copy(alpha = 0.45f))
                    } else {
                        Modifier
                    }
                )
                .clickable(role = Role.Button, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(start = 6.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Левый вертикальный LCD-индикатор типа сущности
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(34.dp)
                    .background(entityColor.copy(alpha = if (isBestResult) 0.95f else 0.72f))
            )

            DejaVuEntityCoverSilhouette(
                entityType = entityType,
                title = title,
                coverBitmap = coverBitmap,
                icon = icon,
                entityColor = entityColor
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = DejaVuTypography.PlaylistRow.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = DejaVuColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isArtistAi) {
                        AiContentBadge(description = "ИИ-исполнитель (Slopless)", compact = true)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = lcdBadgeLabel,
                        modifier = Modifier
                            .winampInsetLcd(
                                bevelWidth = 1.dp,
                                backgroundColor = DejaVuColors.LcdBackground,
                                showDotGrid = false
                            )
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                        style = DejaVuTypography.LcdBadge.copy(fontSize = 9.5.sp),
                        color = entityColor,
                        maxLines = 1
                    )
                    if (metaText.isNotEmpty()) {
                        Text(
                            text = metaText,
                            style = DejaVuTypography.LcdBadge.copy(fontWeight = FontWeight.Normal, fontSize = 11.sp),
                            color = DejaVuColors.LcdGreenMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = entityColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun DejaVuEntityCoverSilhouette(
    entityType: String,
    title: String,
    coverBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    entityColor: Color
) {
    when (entityType) {
        "artist" -> {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(DejaVuColors.LcdBackground, CircleShape)
                    .border(1.5.dp, entityColor.copy(alpha = 0.78f), CircleShape)
                    .padding(2.dp),
                contentAlignment = Alignment.Center
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = entityColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        "album" -> {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .drawBehind {
                        val discRadius = 18.dp.toPx()
                        val discCenter = Offset(size.width - discRadius - 1.dp.toPx(), size.height / 2f)
                        drawCircle(
                            color = Color(0xFF0A0D12),
                            radius = discRadius,
                            center = discCenter
                        )
                        drawCircle(
                            color = entityColor.copy(alpha = 0.65f),
                            radius = discRadius,
                            center = discCenter,
                            style = Stroke(width = 1.dp.toPx())
                        )
                        drawCircle(
                            color = entityColor.copy(alpha = 0.85f),
                            radius = discRadius * 0.28f,
                            center = discCenter
                        )
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .size(45.dp)
                        .winampInsetLcd(bevelWidth = 1.dp, showDotGrid = false)
                        .padding(1.5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = entityColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        "playlist" -> {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .drawBehind {
                        val cardSize = 44.dp.toPx()
                        val bottomY = size.height - cardSize
                        drawRect(
                            color = DejaVuColors.LcdGreenDim,
                            topLeft = Offset(7.dp.toPx(), (bottomY - 7.dp.toPx()).coerceAtLeast(0f)),
                            size = Size(cardSize, cardSize)
                        )
                        drawRect(
                            color = DejaVuColors.LcdGreenMuted.copy(alpha = 0.45f),
                            topLeft = Offset(3.5.dp.toPx(), (bottomY - 3.5.dp.toPx()).coerceAtLeast(0f)),
                            size = Size(cardSize, cardSize)
                        )
                    },
                contentAlignment = Alignment.BottomStart
            ) {
                Box(
                    modifier = Modifier
                        .size(45.dp)
                        .winampInsetLcd(bevelWidth = 1.dp, showDotGrid = false)
                        .padding(1.5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = entityColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        else -> {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .winampInsetLcd(bevelWidth = 1.dp, showDotGrid = false)
                    .padding(1.5.dp),
                contentAlignment = Alignment.Center
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = entityColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

/**
 * 🌊 Карточка волны в результатах поиска для стиля "Deja Vu".
 */
@Composable
fun DejaVuWaveResultRow(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isBestResult: Boolean = false
) {
    WinampPanel(
        modifier = modifier.fillMaxWidth(),
        elevated = isBestResult,
        bevelWidth = 1.5.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isBestResult) {
                        Modifier.border(1.dp, DejaVuColors.LcdGreenBright.copy(alpha = 0.45f))
                    } else {
                        Modifier
                    }
                )
                .clickable(role = Role.Button, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .winampInsetLcd(bevelWidth = 1.dp, showDotGrid = false),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Waves,
                    contentDescription = null,
                    tint = DejaVuColors.LcdGreenBright,
                    modifier = Modifier.size(26.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = DejaVuTypography.PlaylistRow.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    color = DejaVuColors.LcdGreenBright,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "WAVE",
                        modifier = Modifier
                            .winampInsetLcd(
                                bevelWidth = 1.dp,
                                backgroundColor = DejaVuColors.LcdBackground,
                                showDotGrid = false
                            )
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                        style = DejaVuTypography.LcdBadge.copy(fontSize = 9.5.sp),
                        color = DejaVuColors.LcdGreenBright,
                        maxLines = 1
                    )
                    Text(
                        text = listOfNotNull("Моя волна", subtitle?.takeIf { it.isNotBlank() }).joinToString(" • "),
                        style = DejaVuTypography.LcdBadge.copy(fontWeight = FontWeight.Normal, fontSize = 11.sp),
                        color = DejaVuColors.LcdGreenMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }

            WinampSilverButton(
                onClick = onClick,
                minHeight = 40.dp
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Слушать",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text("PLAY")
            }
        }
    }
}
