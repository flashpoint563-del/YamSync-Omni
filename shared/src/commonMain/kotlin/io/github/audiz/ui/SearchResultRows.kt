package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoFixHigh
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.TrackOrigin
import io.github.audiz.models.effectiveCoverUri
import io.github.audiz.ui.dejavu.DejaVuEntityRow
import io.github.audiz.ui.dejavu.DejaVuSearchTrackRow

private val CompactButtonSize = 28.dp

internal data class SearchEntityVisualStyle(
    val accent: Color,
    val icon: ImageVector,
    val defaultLabel: String
)

internal fun resolveSearchEntityVisualStyle(
    entityType: String,
    isDarkTheme: Boolean,
    accentPalette: LiquidAccentPalette
): SearchEntityVisualStyle = when (entityType) {
    "artist" -> SearchEntityVisualStyle(
        accent = if (isDarkTheme) Color(0xFFC084FC) else Color(0xFF7E22CE),
        icon = Icons.Filled.Person,
        defaultLabel = "Исполнитель"
    )
    "album" -> SearchEntityVisualStyle(
        accent = if (isDarkTheme) Color(0xFF38BDF8) else Color(0xFF0284C7),
        icon = Icons.Filled.Album,
        defaultLabel = "Альбом"
    )
    "playlist" -> SearchEntityVisualStyle(
        accent = if (isDarkTheme) Color(0xFF34D399) else Color(0xFF059669),
        icon = Icons.AutoMirrored.Filled.QueueMusic,
        defaultLabel = "Плейлист"
    )
    else -> SearchEntityVisualStyle(
        accent = accentPalette.primary,
        icon = Icons.Filled.MusicNote,
        defaultLabel = "Трек"
    )
}

/** 1 234 → «1,2 тыс.», 2 811 657 → «2,8 млн». */
internal fun formatCompactCount(value: Int): String = when {
    value >= 1_000_000 -> "${value / 1_000_000},${(value % 1_000_000) / 100_000} млн"
    value >= 10_000 -> "${value / 1_000} тыс."
    value >= 1_000 -> "${value / 1_000},${(value % 1_000) / 100} тыс."
    else -> value.toString()
}

/** Единая карточка артиста, плейлиста или альбома с явным цветовым, типографическим и силуэтным разделением. */
@Composable
internal fun CompactEntityRow(
    title: String,
    typeLabel: String,
    @Suppress("UNUSED_PARAMETER") typeColor: Color = Color.Unspecified,
    meta: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    entityType: String = "",
    coverUri: String? = null,
    artistId: String? = null,
    isBestResult: Boolean = false
) {
    if (designStyle == AppDesignStyle.DEJA_VU || LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        DejaVuEntityRow(
            title = title,
            typeLabel = typeLabel,
            meta = meta,
            entityType = entityType,
            coverUri = coverUri,
            artistId = artistId,
            isBestResult = isBestResult,
            onClick = onClick,
            modifier = modifier
        )
    } else {
        LiquidGlassEntityRow(
            title = title,
            typeLabel = typeLabel,
            meta = meta,
            entityType = entityType,
            coverUri = coverUri,
            artistId = artistId,
            isBestResult = isBestResult,
            onClick = onClick,
            modifier = modifier
        )
    }
}

@Composable
private fun LiquidGlassEntityRow(
    title: String,
    typeLabel: String,
    meta: List<String>,
    entityType: String,
    coverUri: String?,
    artistId: String?,
    isBestResult: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDarkTheme = isAppThemeDark()
    val accentPalette = LocalLiquidAccentPalette.current
    val visualStyle = resolveSearchEntityVisualStyle(entityType, isDarkTheme, accentPalette)
    val resolvedTypeLabel = typeLabel.ifBlank { visualStyle.defaultLabel }

    val baseCardContainerColor = if (isDarkTheme) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.White.copy(alpha = 0.84f)
    }
    val cardContainerColor = if (isBestResult) {
        visualStyle.accent.copy(alpha = if (isDarkTheme) 0.12f else 0.08f)
    } else {
        baseCardContainerColor
    }
    val baseCardBorderColor = if (isDarkTheme) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.08f)
    }
    val cardBorderColor = if (isBestResult) {
        visualStyle.accent.copy(alpha = if (isDarkTheme) 0.45f else 0.36f)
    } else {
        baseCardBorderColor
    }
    val primaryTextColor = if (isDarkTheme) Color.White else Color(0xFF0F172A)
    val secondaryTextColor = if (isDarkTheme) Color.White.copy(alpha = 0.68f) else Color(0xFF475569)

    val shape = RoundedCornerShape(18.dp)
    val coverBitmap = if (!coverUri.isNullOrBlank()) rememberCoverBitmap(coverUri, 240) else null
    val isArtistAi = if (entityType == "artist") {
        io.github.audiz.ai.rememberArtistAiStatus(artistId)
    } else false

    val metaText = meta.filter { it.isNotBlank() }.joinToString(" • ")
    val animatedCardContainerColor by animateColorAsState(
        targetValue = cardContainerColor,
        animationSpec = FluidMotion.defaultTween(160),
        label = "entityCardBg"
    )
    val animatedCardBorderColor by animateColorAsState(
        targetValue = cardBorderColor,
        animationSpec = FluidMotion.defaultTween(160),
        label = "entityCardBorder"
    )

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
                .background(animatedCardContainerColor)
                .border(if (isBestResult) 1.dp else 0.75.dp, animatedCardBorderColor, shape)
                .padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Левая цветовая полоска-маркер контейнерной сущности
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(visualStyle.accent.copy(alpha = if (isBestResult) 0.95f else 0.72f))
            )

            // Силуэт миниатюры зависит от типа: круг (артист), обложка с диском (альбом), стопка (плейлист)
            LiquidEntityCoverSilhouette(
                entityType = entityType,
                title = title,
                coverBitmap = coverBitmap,
                visualStyle = visualStyle,
                primaryTextColor = primaryTextColor,
                fallbackBorderColor = baseCardBorderColor,
                accentPalette = accentPalette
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
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        ),
                        color = primaryTextColor,
                        maxLines = 2,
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

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SearchEntityTypeBadge(
                        label = resolvedTypeLabel,
                        icon = visualStyle.icon,
                        accent = visualStyle.accent,
                        isDarkTheme = isDarkTheme
                    )
                    if (metaText.isNotEmpty()) {
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryTextColor,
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
                tint = secondaryTextColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun LiquidEntityCoverSilhouette(
    entityType: String,
    title: String,
    coverBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    visualStyle: SearchEntityVisualStyle,
    primaryTextColor: Color,
    fallbackBorderColor: Color,
    accentPalette: LiquidAccentPalette
) {
    when (entityType) {
        "artist" -> {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                visualStyle.accent.copy(alpha = 0.72f),
                                accentPalette.badgeGradientEnd
                            )
                        )
                    )
                    .border(1.4.dp, visualStyle.accent.copy(alpha = 0.72f), CircleShape),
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
                        imageVector = visualStyle.icon,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        "album" -> {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .drawBehind {
                        val discRadius = 21.dp.toPx()
                        val discCenter = Offset(size.width - discRadius - 1.dp.toPx(), size.height / 2f)
                        drawCircle(
                            color = Color(0xFF141822),
                            radius = discRadius,
                            center = discCenter
                        )
                        drawCircle(
                            color = visualStyle.accent.copy(alpha = 0.45f),
                            radius = discRadius,
                            center = discCenter,
                            style = Stroke(width = 1.dp.toPx())
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.16f),
                            radius = discRadius * 0.72f,
                            center = discCenter,
                            style = Stroke(width = 0.8.dp.toPx())
                        )
                        drawCircle(
                            color = visualStyle.accent.copy(alpha = 0.85f),
                            radius = discRadius * 0.28f,
                            center = discCenter
                        )
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                val coverShape = RoundedCornerShape(10.dp)
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(coverShape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    visualStyle.accent.copy(alpha = 0.76f),
                                    accentPalette.badgeGradientEnd
                                )
                            )
                        )
                        .border(0.75.dp, fallbackBorderColor, coverShape),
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
                            imageVector = visualStyle.icon,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        "playlist" -> {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .drawBehind {
                        val cardSize = 48.dp.toPx()
                        val corner = 9.dp.toPx()
                        val bottomY = size.height - cardSize
                        // Задний слой стопки
                        drawRoundRect(
                            color = visualStyle.accent.copy(alpha = 0.16f),
                            topLeft = Offset(8.dp.toPx(), (bottomY - 8.dp.toPx()).coerceAtLeast(0f)),
                            size = Size(cardSize, cardSize),
                            cornerRadius = CornerRadius(corner, corner)
                        )
                        // Средний слой стопки
                        drawRoundRect(
                            color = visualStyle.accent.copy(alpha = 0.30f),
                            topLeft = Offset(4.dp.toPx(), (bottomY - 4.dp.toPx()).coerceAtLeast(0f)),
                            size = Size(cardSize, cardSize),
                            cornerRadius = CornerRadius(corner, corner)
                        )
                    },
                contentAlignment = Alignment.BottomStart
            ) {
                val coverShape = RoundedCornerShape(10.dp)
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(coverShape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    visualStyle.accent.copy(alpha = 0.78f),
                                    accentPalette.badgeGradientEnd
                                )
                            )
                        )
                        .border(0.9.dp, visualStyle.accent.copy(alpha = 0.48f), coverShape),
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
                            imageVector = visualStyle.icon,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        else -> {
            val badgeShape = RoundedCornerShape(12.dp)
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(badgeShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                accentPalette.badgeGradientStart,
                                accentPalette.badgeGradientEnd
                            )
                        )
                    )
                    .border(0.75.dp, fallbackBorderColor, badgeShape),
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
                        imageVector = visualStyle.icon,
                        contentDescription = null,
                        tint = if (accentPalette.isAccentEnabled) {
                            Color.White.copy(alpha = 0.88f)
                        } else {
                            primaryTextColor.copy(alpha = 0.80f)
                        },
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun SearchEntityTypeBadge(
    label: String,
    icon: ImageVector,
    accent: Color,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val badgeShape = RoundedCornerShape(6.dp)
    Row(
        modifier = modifier
            .background(
                color = accent.copy(alpha = if (isDarkTheme) 0.16f else 0.11f),
                shape = badgeShape
            )
            .border(
                width = 0.7.dp,
                color = accent.copy(alpha = if (isDarkTheme) 0.40f else 0.32f),
                shape = badgeShape
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 13.sp
            ),
            color = accent,
            maxLines = 1,
            softWrap = false
        )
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
    if (state.designStyle == AppDesignStyle.DEJA_VU || LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        DejaVuSearchTrackRow(
            track = track,
            state = state,
            actions = actions,
            modifier = modifier
        )
    } else {
        LiquidGlassSearchTrackRow(
            track = track,
            state = state,
            actions = actions,
            modifier = modifier
        )
    }
}

/**
 * Карточка трека в результатах поиска для Liquid Glass:
 * стеклянная капсула с обложкой, тонировкой активного трека из текущей палитры и быстрыми действиями.
 */
@Composable
private fun LiquidGlassSearchTrackRow(
    track: FullTrackInfo,
    state: TrackItemState,
    actions: TrackItemActions,
    modifier: Modifier = Modifier
) {
    val isDarkTheme = isAppThemeDark()
    val accentPalette = LocalLiquidAccentPalette.current
    val cardContainerColor = if (isDarkTheme) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.White.copy(alpha = 0.84f)
    }
    val cardBorderColor = if (isDarkTheme) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.08f)
    }
    val primaryTextColor = if (isDarkTheme) Color.White else Color(0xFF0F172A)
    val secondaryTextColor = if (isDarkTheme) Color.White.copy(alpha = 0.68f) else Color(0xFF475569)

    val cardShape = RoundedCornerShape(16.dp)
    val coverBitmap = rememberCoverBitmap(track.effectiveCoverUri, 200)
    val artists = track.artists.joinToString { it.name }
    val album = track.albums.firstOrNull()?.title
    val subtitle = listOfNotNull(artists.takeIf { it.isNotBlank() }, album).joinToString(" • ")
        .ifBlank { "Яндекс Музыка" }

    val resolvedContainer = when {
        state.isActive -> accentPalette.tintContainer
        state.isBestResult -> accentPalette.tintContainer.copy(alpha = accentPalette.tintContainer.alpha * 0.62f)
        else -> cardContainerColor
    }
    val resolvedBorder = when {
        state.isActive || state.isBestResult -> accentPalette.tintBorder
        else -> cardBorderColor
    }
    val animatedContainer by animateColorAsState(
        targetValue = resolvedContainer,
        animationSpec = FluidMotion.defaultTween(160),
        label = "searchTrackBg"
    )
    val animatedBorder by animateColorAsState(
        targetValue = resolvedBorder,
        animationSpec = FluidMotion.defaultTween(160),
        label = "searchTrackBorder"
    )
    val animatedTitleColor by animateColorAsState(
        targetValue = if (state.isActive) accentPalette.primary else primaryTextColor,
        animationSpec = FluidMotion.defaultTween(160),
        label = "searchTrackTitle"
    )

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
                .background(animatedContainer)
                .border(
                    width = if (state.isActive || state.isBestResult) 1.dp else 0.75.dp,
                    color = animatedBorder,
                    shape = cardShape
                )
                .padding(horizontal = 10.dp, vertical = 9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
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
                            tint = if (accentPalette.isAccentEnabled) {
                                Color.White.copy(alpha = 0.85f)
                            } else {
                                primaryTextColor.copy(alpha = 0.78f)
                            },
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
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Воспроизвести",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                val aiStatus = io.github.audiz.ai.rememberTrackAiStatus(track)
                val sourceStatus = io.github.audiz.censor.rememberTrackSourceStatus(track)
                val localSubStatus = io.github.audiz.censor.rememberTrackLocalSubstitution(track)
                val isLocalSubstituted = state.trackOrigin != TrackOrigin.LOCAL_FILE && localSubStatus.isLocalSubstituted
                val effectiveSelectSource: (() -> Unit)? = actions.onSelectAudioSource
                    ?: io.github.audiz.censor.LocalOnSelectTrackSource.current?.let { cb -> { cb(track) } }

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
                        if (track.durationMs > 0) {
                            val sec = track.durationMs / 1000
                            Text(
                                text = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}",
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryTextColor.copy(alpha = 0.85f),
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
                            if (state.isBestResult) {
                                SearchEntityTypeBadge(
                                    label = "Трек",
                                    icon = Icons.Filled.MusicNote,
                                    accent = accentPalette.primary,
                                    isDarkTheme = isDarkTheme
                                )
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryTextColor,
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
                        CompactTrackActionButtons(
                            state = state,
                            actions = actions,
                            onSelectAudioSource = effectiveSelectSource,
                            isSourceOverridden = sourceStatus.isOverridden || sourceStatus.hasBadge,
                            isLocalSubstituted = isLocalSubstituted
                        )
                    }
                }
            }

            ListRowFold(visible = state.isActive) {
                Column {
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
}

@Composable
private fun CompactTrackActionButtons(
    state: TrackItemState,
    actions: TrackItemActions,
    onSelectAudioSource: (() -> Unit)? = null,
    isSourceOverridden: Boolean = false,
    isLocalSubstituted: Boolean = false
) {
    val accentPalette = LocalLiquidAccentPalette.current
    val activeAccent = accentPalette.primary
    val subtleBorder = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.isActive) {
            FilledIconButton(
                icon = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (state.isPlaying) "Пауза" else "Воспроизвести",
                containerColor = activeAccent,
                contentColor = accentPalette.onSolid,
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
        if (state.trackOrigin != TrackOrigin.LOCAL_FILE && onSelectAudioSource != null) {
            OutlineIconButton(
                icon = Icons.Filled.AutoFixHigh,
                contentDescription = "Источник воспроизведения",
                size = CompactButtonSize,
                contentColor = if (isSourceOverridden) activeAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                borderColor = if (isSourceOverridden) activeAccent.copy(alpha = 0.5f) else subtleBorder,
                onClick = onSelectAudioSource
            )
        }
        if (state.isDownloading) {
            CircularProgressIndicator(
                modifier = Modifier.size(CompactButtonSize).padding(5.dp),
                strokeWidth = 2.dp,
                color = activeAccent
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DownloadStateButton(
                    isDownloaded = state.isDownloaded || isLocalSubstituted,
                    size = CompactButtonSize,
                    onClick = {
                        if (isLocalSubstituted && !state.isDownloaded && onSelectAudioSource != null) {
                            onSelectAudioSource()
                        } else {
                            actions.onDownload()
                        }
                    }
                )
                AnimatedRowPill(
                    visible = state.isDownloaded && actions.onDelete != null,
                    gap = 6.dp
                ) {
                    actions.onDelete?.let { onDelete ->
                        OutlineIconButton(
                            icon = Icons.Filled.DeleteOutline,
                            contentDescription = "Удалить с диска",
                            size = CompactButtonSize,
                            borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                            contentColor = MaterialTheme.colorScheme.error,
                            onClick = onDelete
                        )
                    }
                }
            }
        }
    }
}
