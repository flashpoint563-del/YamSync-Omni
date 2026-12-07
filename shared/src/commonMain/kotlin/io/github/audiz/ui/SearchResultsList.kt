package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.models.AlbumReleaseType
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.PlaylistInfo
import io.github.audiz.models.TypedResult
import io.github.audiz.models.WaveSearchResultInfo
import io.github.audiz.models.YandexMusicResponse
import io.github.audiz.models.isLocal
import io.github.audiz.models.localizeGenre
import io.github.audiz.models.localizeGenres
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.DejaVuWaveResultRow
import io.github.audiz.ui.dejavu.WinampChassisButton
import io.github.audiz.ui.dejavu.WinampLedDot
import kotlinx.coroutines.launch

@Composable
fun SearchResultsList(
    result: YandexMusicResponse,
    searchSessionId: Long = 0L,
    onArtistClick: (String) -> Unit,
    onPlaylistClick: (PlaylistInfo) -> Unit,
    onAlbumClick: ((albumId: Long, albumTitle: String) -> Unit)? = null,
    isTrackDownloading: Boolean,
    downloadingTrackId: String?,
    onDownloadTrack: (trackId: String, trackTitle: String, artistName: String) -> Unit,
    onPlayTrack: (trackId: String, trackTitle: String, artistName: String) -> Unit,
    onWaveClick: ((WaveSearchResultInfo) -> Unit)? = null,
    playingTrackId: String? = null,
    isPlaying: Boolean = false,
    isPaused: Boolean = false,
    playbackPositionMs: Long = 0L,
    playbackPositionProvider: (() -> Long)? = null,
    playbackDurationMs: Long = 0L,
    onTogglePlayPause: () -> Unit = {},
    onStopPlayback: () -> Unit = {},
    onSeek: (Long) -> Unit = {},
    designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    isTrackDownloaded: (artistName: String, trackTitle: String) -> Boolean = { _, _ -> false },
    isTrackInPlaylist: ((FullTrackInfo) -> Boolean)? = null,
    onDeleteTrack: ((trackId: String, trackTitle: String, artistName: String) -> Unit)? = null,
    onAddToPlaylist: ((FullTrackInfo) -> Unit)? = null,
    bottomPadding: Dp = 100.dp,
    topPadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val dismissKeyboard: () -> Unit = {
        keyboardController?.hide()
        focusManager.clearFocus()
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            dismissKeyboard()
        }
    }

    val validItems = remember(result) { extractValidSearchItems(result) }
    val filterOptions = remember(validItems) { buildSearchFilterOptions(validItems) }

    var selectedFilterName by rememberSaveable(searchSessionId) {
        mutableStateOf(SearchResultFilter.ALL.name)
    }
    val rawSelectedFilter = SearchResultFilter.entries.firstOrNull { it.name == selectedFilterName }
        ?: SearchResultFilter.ALL
    val selectedFilter = if (
        rawSelectedFilter == SearchResultFilter.ALL ||
        filterOptions.any { it.filter == rawSelectedFilter }
    ) {
        rawSelectedFilter
    } else {
        SearchResultFilter.ALL
    }

    val displayRows = remember(result, selectedFilter) {
        buildSearchDisplayRows(result = result, filter = selectedFilter)
    }

    var lastScrolledSessionId by rememberSaveable { mutableStateOf(-1L) }
    LaunchedEffect(searchSessionId, validItems.isNotEmpty()) {
        if (validItems.isNotEmpty() && lastScrolledSessionId != searchSessionId) {
            lastScrolledSessionId = searchSessionId
            listState.scrollToItem(0)
        }
    }

    val isDejaVu = designStyle == AppDesignStyle.DEJA_VU || LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val listResizing = remember { ListRowResizing() }

    CompositionLocalProvider(LocalListRowResizing provides listResizing) {
        Box(modifier = modifier.fillMaxWidth()) {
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
                verticalArrangement = Arrangement.spacedBy(if (isDejaVu) 5.dp else 8.dp)
            ) {
                if (filterOptions.isNotEmpty()) {
                    item(key = "search_filter_bar", contentType = "filter_bar") {
                        SearchFilterBar(
                            options = filterOptions,
                            selectedFilter = selectedFilter,
                            isDejaVu = isDejaVu,
                            onSelect = { filter ->
                                if (filter != selectedFilter) {
                                    selectedFilterName = filter.name
                                    dismissKeyboard()
                                    coroutineScope.launch {
                                        listState.scrollToItem(0)
                                    }
                                }
                            },
                            modifier = Modifier
                                .animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                                .padding(bottom = if (isDejaVu) 2.dp else 4.dp)
                        )
                    }
                }

                items(
                    items = displayRows,
                    key = { it.key },
                    contentType = { it.contentType }
                ) { row ->
                    when (row) {
                        is SearchDisplayRow.SectionHeader -> {
                            SearchSectionHeader(
                                kind = row.kind,
                                count = row.count,
                                isDejaVu = isDejaVu,
                                modifier = Modifier.animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                            )
                        }
                        is SearchDisplayRow.ResultItem -> {
                            ResultCard(
                                item = row.item,
                                isBestResult = row.isBestResult,
                                onArtistClick = {
                                    dismissKeyboard()
                                    onArtistClick(it)
                                },
                                onPlaylistClick = {
                                    dismissKeyboard()
                                    onPlaylistClick(it)
                                },
                                onAlbumClick = onAlbumClick?.let { callback ->
                                    { albumId, albumTitle ->
                                        dismissKeyboard()
                                        callback(albumId, albumTitle)
                                    }
                                },
                                isTrackDownloading = isTrackDownloading,
                                downloadingTrackId = downloadingTrackId,
                                onDownloadTrack = { trackId, trackTitle, artistName ->
                                    dismissKeyboard()
                                    onDownloadTrack(trackId, trackTitle, artistName)
                                },
                                onPlayTrack = { trackId, trackTitle, artistName ->
                                    dismissKeyboard()
                                    onPlayTrack(trackId, trackTitle, artistName)
                                },
                                playingTrackId = playingTrackId,
                                isPlaying = isPlaying,
                                isPaused = isPaused,
                                playbackPositionMs = playbackPositionMs,
                                playbackPositionProvider = playbackPositionProvider,
                                playbackDurationMs = playbackDurationMs,
                                onTogglePlayPause = onTogglePlayPause,
                                onStopPlayback = onStopPlayback,
                                onSeek = onSeek,
                                isTrackDownloaded = isTrackDownloaded,
                                isTrackInPlaylist = isTrackInPlaylist,
                                onDeleteTrack = onDeleteTrack,
                                onWaveClick = onWaveClick?.let { callback ->
                                    { wave ->
                                        dismissKeyboard()
                                        callback(wave)
                                    }
                                },
                                onAddToPlaylist = onAddToPlaylist,
                                designStyle = designStyle,
                                modifier = Modifier.animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                            )
                        }
                    }
                }
            }

            if (displayRows.isNotEmpty()) {
                PlatformScrollbar(
                    state = listState,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                )
            }
        }
    }
}

@Composable
private fun SearchFilterBar(
    options: List<SearchFilterOption>,
    selectedFilter: SearchResultFilter,
    isDejaVu: Boolean,
    onSelect: (SearchResultFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    if (isDejaVu) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEach { option ->
                val selected = option.filter == selectedFilter
                WinampChassisButton(
                    onClick = { onSelect(option.filter) },
                    selected = selected,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    WinampLedDot(
                        active = selected,
                        activeColor = DejaVuColors.LedAmberOn,
                        glowColor = DejaVuColors.LedAmberGlow,
                        size = 5.dp
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "${option.filter.shortLabel} ${option.count}",
                        style = DejaVuTypography.ButtonLabel,
                        color = if (selected) DejaVuColors.LcdAmber else DejaVuColors.TextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        return
    }

    val isDarkTheme = isAppThemeDark()
    val accentPalette = LocalLiquidAccentPalette.current
    val unselectedBg = if (isDarkTheme) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.80f)
    val unselectedBorder = if (isDarkTheme) Color.White.copy(alpha = 0.14f) else Color(0xFF0F172A).copy(alpha = 0.09f)
    val unselectedText = if (isDarkTheme) Color.White.copy(alpha = 0.82f) else Color(0xFF334155)
    val unselectedCountText = if (isDarkTheme) Color.White.copy(alpha = 0.56f) else Color(0xFF64748B)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { option ->
            val selected = option.filter == selectedFilter
            val chipShape = animateCornersAsState(
                if (selected) RoundedCornerShape(50) else RoundedCornerShape(14.dp)
            )
            val bg by animateColorAsState(
                targetValue = if (selected) accentPalette.tintContainer else unselectedBg,
                animationSpec = FluidMotion.defaultTween(160),
                label = "searchFilterBg"
            )
            val border by animateColorAsState(
                targetValue = if (selected) accentPalette.tintBorder else unselectedBorder,
                animationSpec = FluidMotion.defaultTween(160),
                label = "searchFilterBorder"
            )
            val labelColor by animateColorAsState(
                targetValue = if (selected) accentPalette.primary else unselectedText,
                animationSpec = FluidMotion.defaultTween(160),
                label = "searchFilterLabel"
            )
            val countColor by animateColorAsState(
                targetValue = if (selected) accentPalette.primary.copy(alpha = 0.85f) else unselectedCountText,
                animationSpec = FluidMotion.defaultTween(160),
                label = "searchFilterCount"
            )

            Row(
                modifier = Modifier
                    .clip(chipShape)
                    .background(bg, chipShape)
                    .border(if (selected) 1.dp else 0.75.dp, border, chipShape)
                    .clickable(role = Role.Tab, onClick = { onSelect(option.filter) })
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = option.filter.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = option.count.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = countColor,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun SearchSectionHeader(
    kind: SearchSectionKind,
    count: Int,
    isDejaVu: Boolean,
    modifier: Modifier = Modifier
) {
    if (isDejaVu) {
        val (ledColor, ledGlow, textColor) = when (kind) {
            SearchSectionKind.BEST -> Triple(DejaVuColors.LedAmberOn, DejaVuColors.LedAmberGlow, DejaVuColors.LcdAmber)
            SearchSectionKind.TRACKS -> Triple(DejaVuColors.LedGreenOn, DejaVuColors.LedGreenGlow, DejaVuColors.LcdGreenBright)
            SearchSectionKind.ARTISTS -> Triple(DejaVuColors.LedAmberOn, DejaVuColors.LedAmberGlow, DejaVuColors.LcdAmber)
            SearchSectionKind.ALBUMS -> Triple(DejaVuColors.LcdCyan, DejaVuColors.LcdCyan.copy(alpha = 0.35f), DejaVuColors.LcdCyan)
            SearchSectionKind.PLAYLISTS -> Triple(DejaVuColors.LedGreenOn, DejaVuColors.LedGreenGlow, DejaVuColors.LcdGreenBright)
            SearchSectionKind.WAVES -> Triple(DejaVuColors.LedGreenOn, DejaVuColors.LedGreenGlow, DejaVuColors.LcdGreenBright)
        }
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 1.dp, start = 2.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            WinampLedDot(
                active = true,
                activeColor = ledColor,
                glowColor = ledGlow,
                size = 6.dp
            )
            Text(
                text = kind.dejaVuTitle,
                style = DejaVuTypography.SectionHeader,
                color = textColor,
                maxLines = 1,
                softWrap = false
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(DejaVuColors.BevelSoftLight.copy(alpha = 0.6f))
            )
            Text(
                text = "[$count]",
                style = DejaVuTypography.LcdBadge,
                color = DejaVuColors.LcdGreenMuted,
                maxLines = 1,
                softWrap = false
            )
        }
        return
    }

    val isDarkTheme = isAppThemeDark()
    val accentPalette = LocalLiquidAccentPalette.current
    val (icon, sectionAccent) = when (kind) {
        SearchSectionKind.BEST -> Icons.Filled.AutoAwesome to accentPalette.primary
        SearchSectionKind.TRACKS -> Icons.Filled.MusicNote to accentPalette.primary
        SearchSectionKind.ARTISTS -> Icons.Filled.Person to resolveSearchEntityVisualStyle("artist", isDarkTheme, accentPalette).accent
        SearchSectionKind.ALBUMS -> Icons.Filled.Album to resolveSearchEntityVisualStyle("album", isDarkTheme, accentPalette).accent
        SearchSectionKind.PLAYLISTS -> Icons.AutoMirrored.Filled.QueueMusic to resolveSearchEntityVisualStyle("playlist", isDarkTheme, accentPalette).accent
        SearchSectionKind.WAVES -> Icons.Filled.Waves to accentPalette.waveStart
    }
    val titleColor = if (isDarkTheme) Color.White.copy(alpha = 0.78f) else Color(0xFF1E293B)
    val lineColor = if (isDarkTheme) Color.White.copy(alpha = 0.12f) else Color(0xFF0F172A).copy(alpha = 0.10f)
    val countColor = if (isDarkTheme) Color.White.copy(alpha = 0.56f) else Color(0xFF64748B)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 1.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = sectionAccent,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = kind.title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                letterSpacing = 0.75.sp,
                fontWeight = FontWeight.Bold
            ),
            color = titleColor,
            maxLines = 1,
            softWrap = false
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(0.75.dp)
                .background(lineColor)
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.SemiBold
            ),
            color = countColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ResultCard(
    item: TypedResult,
    isBestResult: Boolean,
    onArtistClick: (String) -> Unit,
    onPlaylistClick: (PlaylistInfo) -> Unit,
    onAlbumClick: ((Long, String) -> Unit)? = null,
    isTrackDownloading: Boolean,
    downloadingTrackId: String?,
    onDownloadTrack: (trackId: String, trackTitle: String, artistName: String) -> Unit,
    onPlayTrack: (trackId: String, trackTitle: String, artistName: String) -> Unit,
    onWaveClick: ((WaveSearchResultInfo) -> Unit)? = null,
    playingTrackId: String? = null,
    isPlaying: Boolean = false,
    isPaused: Boolean = false,
    playbackPositionMs: Long = 0L,
    playbackPositionProvider: (() -> Long)? = null,
    playbackDurationMs: Long = 0L,
    onTogglePlayPause: () -> Unit = {},
    onStopPlayback: () -> Unit = {},
    onSeek: (Long) -> Unit = {},
    isTrackDownloaded: (artistName: String, trackTitle: String) -> Boolean = { _, _ -> false },
    isTrackInPlaylist: ((FullTrackInfo) -> Boolean)? = null,
    onDeleteTrack: ((trackId: String, trackTitle: String, artistName: String) -> Unit)? = null,
    onAddToPlaylist: ((FullTrackInfo) -> Unit)? = null,
    designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    modifier: Modifier = Modifier
) {
    val track = item.track
    if (item.type == "track" && track != null) {
        val fullTrack = track.toFullTrackInfo()
        val artistsString = fullTrack.artists.joinToString { it.name }
        val isCurrentTrackDownloading = isTrackDownloading && downloadingTrackId == fullTrack.id
        val isCurrentTrackActive = (
            fullTrack.id == playingTrackId ||
            fullTrack.realId == playingTrackId ||
            (playingTrackId != null && fullTrack.id.removePrefix("local:") == playingTrackId.removePrefix("local:")) ||
            (playingTrackId != null && fullTrack.realId?.removePrefix("local:") == playingTrackId.removePrefix("local:"))
        ) && (isPlaying || isPaused)
        val isCurrentTrackPlaying = isCurrentTrackActive && isPlaying && !isPaused
        val isDownloaded = fullTrack.isLocal || isTrackDownloaded(artistsString, fullTrack.title)
        val isInPlaylist = isTrackInPlaylist?.invoke(fullTrack) ?: false

        CompactTrackRow(
            track = fullTrack,
            state = TrackItemState(
                isDownloading = isCurrentTrackDownloading,
                isActive = isCurrentTrackActive,
                isPlaying = isCurrentTrackPlaying,
                isDownloaded = isDownloaded,
                isInPlaylist = isInPlaylist,
                playbackPositionMs = playbackPositionMs,
                playbackPositionProvider = playbackPositionProvider,
                playbackDurationMs = playbackDurationMs,
                isBestResult = isBestResult,
                designStyle = designStyle
            ),
            actions = TrackItemActions(
                onPlay = { onPlayTrack(track.id, track.title, artistsString) },
                onTogglePlayPause = onTogglePlayPause,
                onSeek = onSeek,
                onDownload = { onDownloadTrack(track.id, track.title, artistsString) },
                onDelete = if (onDeleteTrack != null) {
                    { onDeleteTrack(fullTrack.realId ?: track.id, track.title, artistsString) }
                } else null,
                onAddToPlaylist = if (onAddToPlaylist != null) {
                    { onAddToPlaylist(fullTrack) }
                } else null
            ),
            modifier = modifier
        )
        return
    }

    when (item.type) {
        "artist" -> item.artist?.let { artist ->
            val tracksCount = artist.counts?.tracks?.takeIf { it > 0 }
            val localizedGenres = localizeGenres(artist.genres, limit = 2).joinToString(", ")
            CompactEntityRow(
                title = artist.name,
                typeLabel = "Исполнитель",
                meta = listOf(
                    localizedGenres,
                    tracksCount?.let { "$it треков" } ?: "",
                    artist.likesCount?.takeIf { it > 0 }?.let { "${formatCompactCount(it)} лайков" } ?: ""
                ),
                onClick = { onArtistClick(artist.id) },
                modifier = modifier,
                designStyle = designStyle,
                entityType = "artist",
                coverUri = artist.effectiveCoverUri,
                artistId = artist.id,
                isBestResult = isBestResult
            )
        }
        "playlist" -> item.playlist?.let { playlist ->
            CompactEntityRow(
                title = playlist.title.ifBlank { "Без названия" },
                typeLabel = "Плейлист",
                meta = listOf(if (playlist.trackCount > 0) "${playlist.trackCount} треков" else ""),
                onClick = { onPlaylistClick(playlist) },
                modifier = modifier,
                designStyle = designStyle,
                entityType = "playlist",
                coverUri = playlist.coverUri,
                isBestResult = isBestResult
            )
        }
        "album" -> item.album?.let { album ->
            val releaseTypeLabel = when (album.releaseType) {
                AlbumReleaseType.SINGLE -> "Сингл"
                AlbumReleaseType.COMPILATION -> "Сборник"
                AlbumReleaseType.ALBUM,
                AlbumReleaseType.OTHER -> "Альбом"
            }
            val artistsText = album.artists.joinToString(", ") { it.name }.trim()
            val localizedGenre = album.genre?.let(::localizeGenre).orEmpty()
            CompactEntityRow(
                title = album.title.ifBlank { "Без названия" },
                typeLabel = releaseTypeLabel,
                meta = listOf(
                    artistsText,
                    album.year?.takeIf { it > 0 }?.toString() ?: "",
                    localizedGenre,
                    if (album.trackCount > 0) "${album.trackCount} треков" else ""
                ),
                onClick = { onAlbumClick?.invoke(album.id, album.title) },
                modifier = modifier,
                designStyle = designStyle,
                entityType = "album",
                coverUri = album.effectiveCoverUri,
                isBestResult = isBestResult
            )
        }
    }
    if (item.type != "wave") return

    val wave = item.wave
    if (designStyle == AppDesignStyle.DEJA_VU || LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        DejaVuWaveResultRow(
            title = wave?.title ?: "Моя Волна",
            subtitle = wave?.subTitle,
            onClick = { wave?.let { onWaveClick?.invoke(it) } },
            modifier = modifier,
            isBestResult = isBestResult
        )
        return
    }
    val isDarkTheme = isAppThemeDark()
    val accentPalette = LocalLiquidAccentPalette.current
    val cardContainerColor = if (isBestResult) {
        accentPalette.waveStart.copy(alpha = if (isDarkTheme) 0.14f else 0.09f)
    } else if (isDarkTheme) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.White.copy(alpha = 0.84f)
    }
    val cardBorderColor = if (isBestResult) {
        accentPalette.waveStart.copy(alpha = if (isDarkTheme) 0.45f else 0.36f)
    } else if (isDarkTheme) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.08f)
    }
    val primaryTextColor = if (isDarkTheme) Color.White else Color(0xFF0F172A)
    val secondaryTextColor = if (isDarkTheme) Color.White.copy(alpha = 0.68f) else Color(0xFF475569)
    val waveShape = RoundedCornerShape(18.dp)

    GlassBox(
        modifier = modifier.fillMaxWidth(),
        shape = waveShape,
        style = GlassStyle.ULTRA_THIN,
        tintColor = null,
        useHaze = false,
        interactivePress = true,
        onClick = { wave?.let { onWaveClick?.invoke(it) } }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cardContainerColor)
                .border(if (isBestResult) 1.dp else 0.75.dp, cardBorderColor, waveShape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                accentPalette.waveStart,
                                accentPalette.waveEnd
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Waves,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = wave?.title ?: "Моя Волна",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    ),
                    color = primaryTextColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SearchEntityTypeBadge(
                        label = "Моя волна",
                        icon = Icons.Filled.Waves,
                        accent = accentPalette.waveStart,
                        isDarkTheme = isDarkTheme
                    )
                    val waveSubTitle = wave?.subTitle?.takeIf { it.isNotBlank() }
                    if (waveSubTitle != null) {
                        Text(
                            text = waveSubTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(accentPalette.tintContainer)
                    .border(0.75.dp, accentPalette.tintBorder, CircleShape)
                    .clickable { wave?.let { onWaveClick?.invoke(it) } }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = accentPalette.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Слушать",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accentPalette.primary
                )
            }
        }
    }
}
