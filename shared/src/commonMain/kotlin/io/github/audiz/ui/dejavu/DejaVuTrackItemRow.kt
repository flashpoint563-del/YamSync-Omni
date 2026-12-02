package io.github.audiz.ui.dejavu

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.TrackOrigin
import io.github.audiz.models.effectiveCoverUri
import io.github.audiz.ui.AiContentBadge
import io.github.audiz.ui.AppDropdownMenu
import io.github.audiz.ui.NowPlayingIndicator
import io.github.audiz.ui.TrackItemActions
import io.github.audiz.ui.TrackItemState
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
                if (state.trackOrigin != TrackOrigin.LOCAL_FILE && state.isDownloaded && !state.isDownloading) {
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
                                    text = { Text(if (state.isDownloaded) "Скачано на устройство" else "Скачать на диск") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (state.isDownloaded) Icons.Filled.Check else Icons.Filled.CloudDownload,
                                            contentDescription = null,
                                            tint = if (state.isDownloaded) DejaVuColors.LcdGreenBright else Color.Unspecified
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        actions.onDownload()
                                    }
                                )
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

    WinampPanel(
        modifier = modifier.fillMaxWidth(),
        elevated = state.isActive,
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

                if (state.isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp).padding(3.dp),
                        strokeWidth = 2.dp,
                        color = DejaVuColors.LcdAmber
                    )
                } else {
                    WinampLedToggleButton(
                        label = if (state.isDownloaded) "SAVED" else "SAVE",
                        checked = state.isDownloaded,
                        icon = if (state.isDownloaded) Icons.Filled.Check else Icons.Filled.CloudDownload,
                        onClick = actions.onDownload,
                        minHeight = 36.dp
                    )
                    if (state.isDownloaded && actions.onDelete != null) {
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
    modifier: Modifier = Modifier
) {
    val coverBitmap = if (!coverUri.isNullOrBlank()) rememberCoverBitmap(coverUri, 200) else null
    val icon = when (entityType) {
        "artist" -> Icons.Filled.Person
        "playlist" -> Icons.AutoMirrored.Filled.QueueMusic
        "album" -> Icons.Filled.Album
        else -> Icons.Filled.MusicNote
    }
    val isArtistAi = if (entityType == "artist") rememberArtistAiStatus(artistId) else false
    val metaText = buildList {
        if (typeLabel.isNotBlank()) add(typeLabel)
        meta.forEach { part ->
            if (part.isNotBlank()) add(part)
        }
    }.joinToString(" • ")

    WinampPanel(modifier = modifier.fillMaxWidth(), bevelWidth = 1.5.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                        tint = DejaVuColors.LcdAmber,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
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
                if (metaText.isNotEmpty()) {
                    Text(
                        text = metaText,
                        style = DejaVuTypography.LcdBadge.copy(fontWeight = FontWeight.Normal, fontSize = 11.sp),
                        color = DejaVuColors.LcdGreenMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = DejaVuColors.LcdAmber,
                modifier = Modifier.size(20.dp)
            )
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
    modifier: Modifier = Modifier
) {
    WinampPanel(modifier = modifier.fillMaxWidth(), bevelWidth = 1.5.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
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
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = DejaVuTypography.PlaylistRow.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    color = DejaVuColors.LcdGreenBright,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull("Моя волна", subtitle?.takeIf { it.isNotBlank() }).joinToString(" • "),
                    style = DejaVuTypography.LcdBadge.copy(fontWeight = FontWeight.Normal, fontSize = 11.sp),
                    color = DejaVuColors.LcdGreenMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
