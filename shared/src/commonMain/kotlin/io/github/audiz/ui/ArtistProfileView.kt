package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.models.AlbumReleaseType
import io.github.audiz.models.ArtistAlbumItem
import io.github.audiz.models.ArtistBriefInfo
import io.github.audiz.models.localizeGenres
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.WinampChassisButton
import io.github.audiz.ui.dejavu.WinampLcdBox
import io.github.audiz.ui.dejavu.WinampLedDot
import io.github.audiz.ui.dejavu.WinampSilverButton
import io.github.audiz.ui.dejavu.winampInsetLcd
import io.github.audiz.ui.dejavu.winampOutsetBevel

private enum class ArtistDiscographyFilter(val label: String) {
    ALL("Все"),
    ALBUMS("Альбомы"),
    SINGLES("Синглы")
}

@Composable
fun ArtistProfileView(
    artistId: String?,
    artistName: String,
    artistInfo: ArtistBriefInfo?,
    albums: List<ArtistAlbumItem>,
    isLoading: Boolean,
    errorMessage: String?,
    onOpenPopularTracks: () -> Unit,
    onOpenAlbum: (ArtistAlbumItem) -> Unit,
    onStartArtistWave: ((artistId: String, artistName: String) -> Unit)? = null,
    onRetry: () -> Unit,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 100.dp,
    modifier: Modifier = Modifier
) {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val isDarkTheme = isAppThemeDark()
    val accentPalette = LocalLiquidAccentPalette.current
    val cardContainerColor = when {
        isDejaVu -> DejaVuColors.ChassisSurface
        isDarkTheme -> Color.White.copy(alpha = 0.08f)
        else -> Color.White.copy(alpha = 0.82f)
    }
    val cardBorderColor = when {
        isDejaVu -> DejaVuColors.BevelLight
        isDarkTheme -> Color.White.copy(alpha = 0.14f)
        else -> Color(0xFFCBD5E1).copy(alpha = 0.75f)
    }
    val primaryTextColor = when {
        isDejaVu -> DejaVuColors.TextPrimary
        isDarkTheme -> Color.White
        else -> Color(0xFF0F172A)
    }
    val secondaryTextColor = when {
        isDejaVu -> DejaVuColors.TextSecondary
        isDarkTheme -> Color.White.copy(alpha = 0.68f)
        else -> Color(0xFF475569)
    }

    val listState = rememberLazyListState()
    var selectedFilter by rememberSaveable(artistId) { mutableStateOf(ArtistDiscographyFilter.ALL) }

    val hasAlbums = remember(albums) { albums.any { it.releaseType == AlbumReleaseType.ALBUM } }
    val hasSingles = remember(albums) { albums.any { it.releaseType == AlbumReleaseType.SINGLE } }
    val filteredAlbums = remember(albums, selectedFilter) {
        when (selectedFilter) {
            ArtistDiscographyFilter.ALL -> albums
            ArtistDiscographyFilter.ALBUMS -> albums.filter { it.releaseType == AlbumReleaseType.ALBUM }
            ArtistDiscographyFilter.SINGLES -> albums.filter { it.releaseType == AlbumReleaseType.SINGLE }
        }
    }

    val resolvedName = artistInfo?.name?.takeIf { it.isNotBlank() } ?: artistName.ifBlank { "Исполнитель" }
    val resolvedId = artistInfo?.id?.takeIf { it.isNotBlank() } ?: artistId
    val isArtistAi = io.github.audiz.ai.rememberArtistAiStatus(resolvedId)

    Box(modifier = modifier.fillMaxSize()) {
        when {
            isLoading && artistInfo == null && albums.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = topPadding, bottom = bottomPadding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(36.dp),
                            color = accentPalette.primary
                        )
                        Text(
                            text = "Загрузка профиля исполнителя...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = secondaryTextColor
                        )
                    }
                }
            }

            errorMessage != null && artistInfo == null && albums.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = topPadding, bottom = bottomPadding, start = 16.dp, end = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onRetry,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Повторить")
                        }
                    }
                }
            }

            else -> {
                val listResizing = remember { ListRowResizing() }
                CompositionLocalProvider(LocalListRowResizing provides listResizing) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxHeight()
                            .then(
                                if (!isDejaVu) {
                                    Modifier
                                        .contentColumn(LiquidGlassTokens.WideContentMaxWidth)
                                        .align(Alignment.TopCenter)
                                } else {
                                    Modifier.fillMaxWidth()
                                }
                            ),
                        contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(if (isDejaVu) 12.dp else LiquidGlassTokens.SegmentGap)
                    ) {
                        // 1. 🧑‍🎤 Hero-карточка исполнителя
                        item(key = "artist_hero") {
                            val coverBitmap = rememberCoverBitmap(artistInfo?.coverUri, 400)
                            val heroModifier = if (isDejaVu) {
                                Modifier
                                    .fillMaxWidth()
                                    .clip(DejaVuShapes.WindowShape)
                                    .winampOutsetBevel(surfaceColor = DejaVuColors.ChassisSurface)
                                    .padding(14.dp)
                            } else {
                                Modifier
                                    .animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                                    .padding(bottom = 10.dp)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(cardContainerColor)
                                    .border(0.85.dp, cardBorderColor, RoundedCornerShape(22.dp))
                                    .padding(16.dp)
                            }
                        Box(modifier = heroModifier) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = if (isDejaVu) {
                                            Modifier
                                                .size(72.dp)
                                                .winampInsetLcd(bevelWidth = 1.5.dp, showDotGrid = false)
                                                .padding(2.dp)
                                        } else {
                                            Modifier
                                                .size(72.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.linearGradient(
                                                        listOf(
                                                            accentPalette.badgeGradientStart,
                                                            accentPalette.badgeGradientEnd
                                                        )
                                                    )
                                                )
                                                .border(1.dp, cardBorderColor, CircleShape)
                                        },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (coverBitmap != null) {
                                            Image(
                                                bitmap = coverBitmap,
                                                contentDescription = resolvedName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.Person,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(34.dp)
                                            )
                                        }
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = resolvedName,
                                                style = MaterialTheme.typography.titleLarge.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 21.sp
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

                                        val statsParts = buildList {
                                            val genres = localizeGenres(artistInfo?.genres.orEmpty(), limit = 2)
                                            if (genres.isNotEmpty()) add(genres.joinToString(" • "))
                                            val tracksCount = artistInfo?.trackCount ?: 0
                                            if (tracksCount > 0) add("$tracksCount треков")
                                            val albumsCount = maxOf(artistInfo?.directAlbumsCount ?: 0, albums.size)
                                            if (albumsCount > 0) add("$albumsCount релизов")
                                        }
                                        if (statsParts.isNotEmpty()) {
                                            Text(
                                                text = statsParts.joinToString(" • "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = secondaryTextColor,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                if (onStartArtistWave != null && !resolvedId.isNullOrBlank()) {
                                    if (isDejaVu) {
                                        WinampSilverButton(
                                            onClick = { onStartArtistWave(resolvedId, resolvedName) },
                                            modifier = Modifier.fillMaxWidth(),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Waves,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("МОЯ ВОЛНА ПО ИСПОЛНИТЕЛЮ")
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(accentPalette.tintContainer)
                                                .border(
                                                    0.75.dp,
                                                    accentPalette.tintBorder,
                                                    RoundedCornerShape(14.dp)
                                                )
                                                .clickable { onStartArtistWave(resolvedId, resolvedName) }
                                                .pointerHoverIcon(PointerIcon.Hand)
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Waves,
                                                contentDescription = null,
                                                tint = accentPalette.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "Моя волна по исполнителю",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = accentPalette.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. 🔥 Кнопка «Популярные треки» (без подзаголовка, со счётчиком треков справа)
                    item(key = "popular_tracks_button") {
                        val totalTracks = artistInfo?.trackCount ?: 0
                        val popModifier = if (isDejaVu) {
                            Modifier
                                .fillMaxWidth()
                                .clip(DejaVuShapes.WindowShape)
                                .winampOutsetBevel(surfaceColor = DejaVuColors.ChassisSurface)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onOpenPopularTracks
                                )
                                .pointerHoverIcon(PointerIcon.Hand)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        } else {
                            Modifier
                                .animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                                .padding(bottom = 10.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(cardContainerColor)
                                .border(0.85.dp, cardBorderColor, RoundedCornerShape(20.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onOpenPopularTracks
                                )
                                .pointerHoverIcon(PointerIcon.Hand)
                                .padding(horizontal = 14.dp, vertical = 13.dp)
                        }
                        Box(modifier = popModifier) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (isDejaVu) {
                                    WinampLcdBox(modifier = Modifier.size(44.dp), showDotGrid = false) {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Filled.LocalFireDepartment,
                                                contentDescription = null,
                                                tint = DejaVuColors.LcdAmber,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(accentPalette.popularStart, accentPalette.popularEnd)
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.LocalFireDepartment,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }

                                Text(
                                    text = "Популярные треки",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp
                                    ),
                                    color = primaryTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (totalTracks > 0) {
                                        Text(
                                            text = "$totalTracks",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = secondaryTextColor
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "Открыть популярные треки",
                                        tint = secondaryTextColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 3. 💿 Заголовок дискографии + фильтры типов релизов
                    item(key = "discography_header") {
                        Column(
                            modifier = Modifier
                                .animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = if (isDejaVu) 0.dp else 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Альбомы и релизы",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp
                                    ),
                                    color = primaryTextColor
                                )
                                if (isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = accentPalette.primary
                                    )
                                } else if (filteredAlbums.isNotEmpty()) {
                                    Text(
                                        text = "${filteredAlbums.size}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = secondaryTextColor
                                    )
                                }
                            }

                            if (hasAlbums && hasSingles) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(ArtistDiscographyFilter.entries) { filter ->
                                        val selected = selectedFilter == filter
                                        if (isDejaVu) {
                                            WinampChassisButton(
                                                onClick = { selectedFilter = filter },
                                                selected = selected,
                                                minHeight = 34.dp,
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                WinampLedDot(active = selected, size = 5.dp)
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = filter.label.uppercase(),
                                                    style = DejaVuTypography.ButtonLabel,
                                                    color = if (selected) DejaVuColors.LcdAmber else DejaVuColors.TextPrimary
                                                )
                                            }
                                        } else {
                                            val pillShape = animateCornersAsState(
                                                if (selected) RoundedCornerShape(50) else RoundedCornerShape(14.dp)
                                            )
                                            val pillBg by animateColorAsState(
                                                targetValue = if (selected) accentPalette.tintContainer else cardContainerColor,
                                                animationSpec = FluidMotion.defaultTween(160),
                                                label = "discogFilterBg"
                                            )
                                            val pillBorder by animateColorAsState(
                                                targetValue = if (selected) accentPalette.tintBorder else cardBorderColor,
                                                animationSpec = FluidMotion.defaultTween(160),
                                                label = "discogFilterBorder"
                                            )
                                            val pillText by animateColorAsState(
                                                targetValue = if (selected) accentPalette.primary else primaryTextColor,
                                                animationSpec = FluidMotion.defaultTween(160),
                                                label = "discogFilterText"
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(pillShape)
                                                    .background(pillBg)
                                                    .border(0.75.dp, pillBorder, pillShape)
                                                    .clickable { selectedFilter = filter }
                                                    .pointerHoverIcon(PointerIcon.Hand)
                                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                                            ) {
                                                Text(
                                                    text = filter.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = pillText
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Список альбомов
                    if (filteredAlbums.isEmpty() && !isLoading) {
                        item(key = "albums_empty") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(cardContainerColor)
                                    .border(0.75.dp, cardBorderColor, RoundedCornerShape(18.dp))
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Альбомы не найдены",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = secondaryTextColor
                                )
                            }
                        }
                    } else {
                        itemsIndexed(filteredAlbums, key = { _, it -> "album_${it.id}" }) { index, album ->
                            val rowShape = animateCornersAsState(
                                ConnectedShapes.Card.inColumn(index, filteredAlbums.size)
                            )
                            ArtistAlbumRow(
                                album = album,
                                containerColor = cardContainerColor,
                                borderColor = cardBorderColor,
                                primaryTextColor = primaryTextColor,
                                secondaryTextColor = secondaryTextColor,
                                shape = rowShape,
                                modifier = Modifier.animatedListItem(this, allowPlacement = !listState.isScrollInProgress),
                                onClick = { onOpenAlbum(album) }
                            )
                        }
                    }
                    }
                }

                PlatformScrollbar(
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    state = listState
                )
            }
        }
    }
}

@Composable
private fun ArtistAlbumRow(
    album: ArtistAlbumItem,
    containerColor: Color,
    borderColor: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(18.dp),
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val coverBitmap = rememberCoverBitmap(album.coverUri, 240)
    val typeLabel = when (album.releaseType) {
        AlbumReleaseType.SINGLE -> "Сингл"
        AlbumReleaseType.COMPILATION -> "Сборник"
        AlbumReleaseType.ALBUM,
        AlbumReleaseType.OTHER -> "Альбом"
    }
    val metaText = buildList {
        album.year?.takeIf { it > 0 }?.let { add(it.toString()) }
        add(typeLabel)
        if (album.trackCount > 0) add("${album.trackCount} треков")
    }.joinToString(" • ")

    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val rowModifier = if (isDejaVu) {
        modifier
            .fillMaxWidth()
            .clip(DejaVuShapes.ControlShape)
            .winampOutsetBevel(bevelWidth = 1.5.dp, surfaceColor = DejaVuColors.ChassisSurface)
            .clickable(onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    } else {
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            .border(0.75.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val accentPalette = LocalLiquidAccentPalette.current
        Box(
            modifier = if (isDejaVu) {
                Modifier
                    .size(56.dp)
                    .winampInsetLcd(bevelWidth = 1.dp, showDotGrid = false)
                    .padding(1.5.dp)
            } else {
                Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                accentPalette.badgeGradientStart,
                                accentPalette.badgeGradientEnd
                            )
                        )
                    )
            },
            contentAlignment = Alignment.Center
        ) {
            if (coverBitmap != null) {
                Image(
                    bitmap = coverBitmap,
                    contentDescription = album.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Album,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = album.title.ifBlank { "Альбом" },
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                ),
                color = primaryTextColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (metaText.isNotBlank()) {
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Открыть альбом",
            tint = secondaryTextColor,
            modifier = Modifier.size(20.dp)
        )
    }
}
