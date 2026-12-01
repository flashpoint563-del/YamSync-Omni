package io.github.audiz.ui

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
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.effectiveCoverUri

private val CompactButtonSize = 28.dp

/** 1 234 → «1,2 тыс.», 2 811 657 → «2,8 млн». */
internal fun formatCompactCount(value: Int): String = when {
    value >= 1_000_000 -> "${value / 1_000_000},${(value % 1_000_000) / 100_000} млн"
    value >= 10_000 -> "${value / 1_000} тыс."
    value >= 1_000 -> "${value / 1_000},${(value % 1_000) / 100} тыс."
    else -> value.toString()
}

/** Цвет типа результата: адаптируется к светлой и тёмной теме. */
@Composable
internal fun searchTypeColor(type: String): Color {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return when (type) {
        "artist" -> if (isDark) Color(0xFFD0BCFF) else Color(0xFF6750A4)
        "playlist" -> if (isDark) Color(0xFFFB7185) else Color(0xFFE11D48)
        "album" -> if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

/** Карточка артиста, плейлиста или альбома: подпись типа, название на всю ширину, мета-строка. */
@Composable
internal fun CompactEntityRow(
    title: String,
    typeLabel: String,
    typeColor: Color,
    meta: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    entityType: String = "",
    coverUri: String? = null,
    artistId: String? = null
) {
    LiquidGlassEntityRow(
        title = title,
        typeLabel = typeLabel,
        typeColor = typeColor,
        meta = meta,
        entityType = entityType,
        coverUri = coverUri,
        artistId = artistId,
        onClick = onClick,
        modifier = modifier
    )
}

/**
 * Карточка артиста / плейлиста / альбома для Liquid Glass:
 * матовое стекло с лёгкой цветной тонировкой и цветным акцентом бейджа.
 */
@Composable
private fun LiquidGlassEntityRow(
    title: String,
    typeLabel: String,
    typeColor: Color,
    meta: List<String>,
    entityType: String,
    coverUri: String?,
    artistId: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val shape = RoundedCornerShape(18.dp)
    val badgeShape = if (entityType == "artist") CircleShape else RoundedCornerShape(12.dp)
    val coverBitmap = if (!coverUri.isNullOrBlank()) rememberCoverBitmap(coverUri, 200) else null
    val icon = when (entityType) {
        "artist" -> Icons.Filled.Person
        "playlist" -> Icons.AutoMirrored.Filled.QueueMusic
        "album" -> Icons.Filled.Album
        else -> Icons.Filled.MusicNote
    }

    GlassBox(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        style = GlassStyle.ULTRA_THIN,
        tintColor = null,
        useHaze = false,
        interactivePress = true,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            typeColor.copy(alpha = if (isDark) 0.16f else 0.11f),
                            typeColor.copy(alpha = if (isDark) 0.06f else 0.04f),
                            Color.Transparent
                        )
                    )
                )
                .border(
                    width = 0.75.dp,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            typeColor.copy(alpha = if (isDark) 0.34f else 0.26f),
                            typeColor.copy(alpha = if (isDark) 0.10f else 0.08f),
                            Color.Transparent
                        )
                    ),
                    shape = shape
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(badgeShape)
                    .background(typeColor.copy(alpha = if (isDark) 0.22f else 0.14f))
                    .border(
                        width = 0.75.dp,
                        color = typeColor.copy(alpha = if (isDark) 0.40f else 0.30f),
                        shape = badgeShape
                    ),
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
                        tint = typeColor,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            val isArtistAi = if (entityType == "artist") {
                io.github.audiz.ai.rememberArtistAiStatus(artistId)
            } else false

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = typeLabel.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = typeColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isArtistAi) {
                        AiContentBadge(
                            description = "ИИ-исполнитель (Slopless)",
                            compact = true
                        )
                    }
                }
                val metaText = meta.filter { it.isNotBlank() }.joinToString(" · ")
                if (metaText.isNotEmpty()) {
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(typeColor.copy(alpha = if (isDark) 0.14f else 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = typeColor.copy(alpha = 0.9f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** Карточка трека: название и длительность, ниже исполнитель и кнопки действий. */
@Composable
internal fun CompactTrackRow(
    track: FullTrackInfo,
    state: TrackItemState,
    actions: TrackItemActions,
    modifier: Modifier = Modifier
) {
    LiquidGlassSearchTrackRow(
        track = track,
        state = state,
        actions = actions,
        modifier = modifier
    )
}

/**
 * Карточка трека в результатах поиска для Liquid Glass:
 * стеклянная капсула с обложкой, лёгкой тонировкой активного трека и быстрыми действиями.
 */
@Composable
private fun LiquidGlassSearchTrackRow(
    track: FullTrackInfo,
    state: TrackItemState,
    actions: TrackItemActions,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cardShape = RoundedCornerShape(16.dp)
    val coverBitmap = rememberCoverBitmap(track.effectiveCoverUri, 200)
    val artists = track.artists.joinToString { it.name }
    val album = track.albums.firstOrNull()?.title
    val subtitle = listOfNotNull(artists.takeIf { it.isNotBlank() }, album).joinToString(" · ")
        .ifBlank { "Яндекс Музыка" }
    val accentPink = LiquidGlassTokens.LiquidAccentPink

    GlassBox(
        modifier = modifier.fillMaxWidth(),
        shape = cardShape,
        style = GlassStyle.ULTRA_THIN,
        tintColor = null,
        useHaze = false,
        interactivePress = true,
        onClick = {
            if (state.isActive) actions.onTogglePlayPause() else actions.onPlay()
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (state.isActive) {
                        Modifier
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        accentPink.copy(alpha = if (isDark) 0.16f else 0.11f),
                                        accentPink.copy(alpha = if (isDark) 0.05f else 0.03f),
                                        Color.Transparent
                                    )
                                )
                            )
                            .border(
                                width = 0.75.dp,
                                color = accentPink.copy(alpha = if (isDark) 0.36f else 0.28f),
                                shape = cardShape
                            )
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 10.dp, vertical = 9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Обложка трека 44x44
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    LiquidGlassTokens.LiquidAccentPurple.copy(alpha = 0.45f),
                                    accentPink.copy(alpha = 0.45f)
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
                            tint = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    if (state.isActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.36f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (state.isPlaying) {
                                NowPlayingIndicator(isPlaying = true, color = Color.White, maxHeight = 16.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Pause,
                                    contentDescription = "Пауза",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                val aiStatus = io.github.audiz.ai.rememberTrackAiStatus(track)

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                                fontWeight = if (state.isActive) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (state.isActive) accentPink else MaterialTheme.colorScheme.onSurface,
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
                        if (track.durationMs > 0) {
                            val sec = track.durationMs / 1000
                            Text(
                                text = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        CompactTrackActionButtons(state = state, actions = actions)
                    }
                }
            }

            if (state.isActive) {
                Spacer(modifier = Modifier.height(6.dp))
                ThinTrackProgressBar(
                    playbackPositionMs = state.playbackPositionMs,
                    playbackPositionProvider = state.playbackPositionProvider,
                    playbackDurationMs = state.playbackDurationMs,
                    onSeek = actions.onSeek
                )
            }
        }
    }
}

@Composable
private fun CompactTrackActionButtons(
    state: TrackItemState,
    actions: TrackItemActions
) {
    val activeAccent = LiquidGlassTokens.LiquidAccentPink
    val subtleBorder = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.isActive) {
            FilledIconButton(
                icon = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (state.isPlaying) "Пауза" else "Воспроизвести",
                containerColor = activeAccent,
                contentColor = Color.White,
                size = CompactButtonSize,
                onClick = actions.onTogglePlayPause
            )
        } else {
            OutlineIconButton(
                icon = Icons.Filled.PlayArrow,
                contentDescription = "Воспроизвести",
                size = CompactButtonSize,
                borderColor = subtleBorder,
                onClick = actions.onPlay
            )
        }
        actions.onAddToPlaylist?.let { add ->
            OutlineIconButton(
                icon = if (state.isInPlaylist) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                contentDescription = if (state.isInPlaylist) "В плейлисте" else "Добавить в плейлист",
                size = CompactButtonSize,
                contentColor = if (state.isInPlaylist) activeAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                borderColor = if (state.isInPlaylist) activeAccent.copy(alpha = 0.5f) else subtleBorder,
                onClick = add
            )
        }
        if (state.isDownloading) {
            CircularProgressIndicator(
                modifier = Modifier.size(CompactButtonSize).padding(5.dp),
                strokeWidth = 2.dp,
                color = activeAccent
            )
        } else {
            DownloadStateButton(
                isDownloaded = state.isDownloaded,
                size = CompactButtonSize,
                onClick = actions.onDownload
            )
            if (state.isDownloaded && actions.onDelete != null) {
                OutlineIconButton(
                    icon = Icons.Filled.DeleteOutline,
                    contentDescription = "Удалить с диска",
                    size = CompactButtonSize,
                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.error,
                    onClick = actions.onDelete
                )
            }
        }
    }
}
