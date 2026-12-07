package io.github.audiz.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import io.github.audiz.models.AlbumDetailsWithTracks
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.TrackOrigin
import io.github.audiz.models.isLocal
import io.github.audiz.models.isLocalTrackId
import io.github.audiz.models.localizeGenre
import io.github.audiz.models.resolvedYandexTrackId
import io.github.audiz.playlist.PlaylistDownloadProgress
import io.github.audiz.tracklist.TrackListScrollRequest
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.WinampChassisButton
import io.github.audiz.ui.dejavu.WinampLcdBox
import io.github.audiz.ui.dejavu.WinampLedToggleButton
import io.github.audiz.ui.dejavu.WinampPanel
import io.github.audiz.ui.dejavu.WinampScrollbar
import io.github.audiz.ui.dejavu.WinampSilverButton
import io.github.audiz.ui.dejavu.WinampTitleBar
import io.github.audiz.ui.dejavu.formatWinampTime
import io.github.audiz.ui.dejavu.winampInsetLcd
import io.github.audiz.ui.dejavu.winampOutsetBevel

internal sealed interface AlbumDisplayRow {
    data class DiscHeader(val discNumber: Int) : AlbumDisplayRow
    data class TrackRow(
        val track: FullTrackInfo,
        val trackNumber: Int?,
        val lazyKey: String
    ) : AlbumDisplayRow
}

internal fun resolveCommonArtist(
    tracks: List<FullTrackInfo>,
    suppress: Boolean = false
): FullArtistInfo? {
    if (suppress || tracks.isEmpty()) return null
    val firstArtist = tracks.firstOrNull()?.artists?.firstOrNull() ?: return null
    return if (tracks.all { t -> t.artists.any { it.name.equals(firstArtist.name, ignoreCase = true) } }) {
        firstArtist
    } else null
}

internal fun buildAlbumDisplayRows(
    tracks: List<FullTrackInfo>,
    albumDetails: AlbumDetailsWithTracks?
): List<AlbumDisplayRow> {
    return if (albumDetails != null && albumDetails.volumes.size > 1 && albumDetails.flatTracks.isNotEmpty()) {
        val loadedById = tracks.associateBy { it.resolvedYandexTrackId() ?: it.id }
        val result = mutableListOf<AlbumDisplayRow>()
        val usedKeys = mutableSetOf<String>()
        albumDetails.volumes.forEachIndexed { discIdx, discTracks ->
            result += AlbumDisplayRow.DiscHeader(discIdx + 1)
            discTracks.forEachIndexed { trackIdx, volTrack ->
                val resolved = loadedById[volTrack.resolvedYandexTrackId() ?: volTrack.id] ?: volTrack
                val key = "${resolved.id}_d${discIdx}_$trackIdx"
                usedKeys.add(resolved.id)
                result += AlbumDisplayRow.TrackRow(
                    track = resolved,
                    trackNumber = trackIdx + 1,
                    lazyKey = key
                )
            }
        }
        tracks.forEachIndexed { idx, track ->
            if (track.id !in usedKeys) {
                result += AlbumDisplayRow.TrackRow(
                    track = track,
                    trackNumber = idx + 1,
                    lazyKey = "${track.id}_extra_$idx"
                )
            }
        }
        result
    } else if (albumDetails != null) {
        tracks.mapIndexed { idx, track ->
            AlbumDisplayRow.TrackRow(
                track = track,
                trackNumber = idx + 1,
                lazyKey = "${track.id}_$idx"
            )
        }
    } else {
        tracks.mapIndexed { idx, track ->
            AlbumDisplayRow.TrackRow(
                track = track,
                trackNumber = null,
                lazyKey = "${track.id}_$idx"
            )
        }
    }
}

private fun matchesTrackTarget(
    track: FullTrackInfo,
    targetId: String,
    fallbackTitle: String? = null
): Boolean {
    if (track.id == targetId || track.realId == targetId) return true
    val cleanTarget = targetId.removePrefix("local:").substringBefore(":")
    val trackBase = track.id.removePrefix("local:").substringBefore(":")
    val trackRealBase = track.realId?.removePrefix("local:")?.substringBefore(":")
    val trackYandex = track.resolvedYandexTrackId()?.substringBefore(":")
    if (cleanTarget.isNotBlank() && (
            trackBase == cleanTarget ||
            trackRealBase == cleanTarget ||
            trackYandex == cleanTarget
        )
    ) {
        return true
    }
    val cleanFallbackTitle = fallbackTitle?.trim()
    if (!cleanFallbackTitle.isNullOrBlank() && isLocalTrackId(targetId)) {
        return track.title.trim().equals(cleanFallbackTitle, ignoreCase = true)
    }
    return false
}

@Composable
private fun LazyListState.OnBottomReached(buffer: Int = 2, onLoadMore: () -> Unit) {
    val shouldLoadMore = remember {
        derivedStateOf {
            val layoutInfo = layoutInfo
            val totalItemsNumber = layoutInfo.totalItemsCount
            val lastVisibleItemIndex = (layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) + 1
            totalItemsNumber > 1 && lastVisibleItemIndex >= (totalItemsNumber - buffer)
        }
    }
    LaunchedEffect(shouldLoadMore.value) {
        if (shouldLoadMore.value) onLoadMore()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtistTracksList(
    tracks: List<FullTrackInfo>,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
    onBackClick: () -> Unit,
    onHomeClick: (() -> Unit)? = null,
    isTrackDownloading: Boolean,
    downloadingTrackId: String?,
    onDownloadTrack: (trackId: String, trackTitle: String, artistName: String) -> Unit,
    onPlayTrack: (trackId: String, trackTitle: String, artistName: String) -> Unit,
    playingTrackId: String? = null,
    isPlaying: Boolean = false,
    isPaused: Boolean = false,
    playbackPositionMs: Long = 0L,
    playbackDurationMs: Long = 0L,
    onTogglePlayPause: () -> Unit = {},
    onStopPlayback: () -> Unit = {},
    onSeek: (Long) -> Unit = {},
    totalTracksCount: Int = tracks.size,
    isLoading: Boolean = false,
    isLoadingAllPages: Boolean = false,
    onLoadAllClick: () -> Unit = {},
    designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    isTrackDownloaded: (artistName: String, trackTitle: String) -> Boolean = { _, _ -> false },
    trackOriginResolver: (FullTrackInfo) -> TrackOrigin = { track ->
        if (track.isLocal && track.yandexTrackId == null) TrackOrigin.LOCAL_FILE
        else if (track.isLocal) TrackOrigin.YANDEX_DOWNLOADED
        else TrackOrigin.YANDEX_ONLINE
    },
    onShufflePlayClick: (() -> Unit)? = null,
    title: String = "Загружено треков",
    onRefresh: (() -> Unit)? = null,
    onDeleteTrack: ((trackId: String, trackTitle: String, artistName: String) -> Unit)? = null,
    onAddToPlaylist: ((FullTrackInfo) -> Unit)? = null,
    onRemoveFromPlaylist: ((FullTrackInfo) -> Unit)? = null,
    onPlayNext: ((FullTrackInfo) -> Unit)? = null,
    onAddToQueue: ((FullTrackInfo) -> Unit)? = null,
    onOpenTrackArtist: ((FullTrackInfo) -> Unit)? = null,
    onOpenTrackAlbum: ((FullTrackInfo) -> Unit)? = null,
    onArtistClick: ((artistId: String, artistName: String) -> Unit)? = null,
    isTrackInPlaylist: ((FullTrackInfo) -> Boolean)? = null,
    bottomPadding: Dp = 100.dp,
    topPadding: Dp = 0.dp,
    showHeader: Boolean = true,
    scrollToTrackRequest: Any? = null,
    onScrollToTrackHandled: (Any) -> Unit = {},
    highlightedTrackId: String? = null,
    highlightedTrackTitle: String? = null,
    albumDetails: AlbumDetailsWithTracks? = null,
    contextArtists: List<FullArtistInfo> = emptyList(),
    isLikesPlaylist: Boolean = false,
    playlistDownloadProgress: PlaylistDownloadProgress? = null,
    onDownloadAlbum: (() -> Unit)? = null,
    onDownloadLikes: (() -> Unit)? = null,
    onCancelPlaylistDownload: (() -> Unit)? = null,
    onArtistPillClick: ((FullArtistInfo) -> Unit)? = null,
    isPlaybackQueue: Boolean = true,
    emptyText: String = "Треков не найдено",
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    listState.OnBottomReached { if (canLoadMore) onLoadMore() }

    val isDejaVu = designStyle == AppDesignStyle.DEJA_VU || LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val showDejaVuScrollbar by remember {
        derivedStateOf { listState.canScrollBackward || listState.canScrollForward }
    }
    val isDarkTheme = isAppThemeDark()
    val cardContainerColor = when {
        isDejaVu -> DejaVuColors.ChassisSurface
        isDarkTheme -> Color.White.copy(alpha = 0.08f)
        else -> Color.White.copy(alpha = 0.84f)
    }
    val cardBorderColor = when {
        isDejaVu -> DejaVuColors.BevelLight
        isDarkTheme -> Color.White.copy(alpha = 0.14f)
        else -> Color(0xFFCBD5E1).copy(alpha = 0.78f)
    }
    val primaryTextColor = when {
        isDejaVu -> DejaVuColors.TextPrimary
        isDarkTheme -> Color.White
        else -> Color(0xFF0F172A)
    }
    val secondaryTextColor = when {
        isDejaVu -> DejaVuColors.LcdGreenMuted
        isDarkTheme -> Color.White.copy(alpha = 0.70f)
        else -> Color(0xFF475569)
    }

    var isShuffleFabVisible by rememberSaveable(title) { mutableStateOf(true) }
    val accentPalette = LocalLiquidAccentPalette.current
    LaunchedEffect(title, tracks.isEmpty()) {
        if (tracks.isNotEmpty()) {
            isShuffleFabVisible = true
        }
    }
    LaunchedEffect(listState) {
        var previousIndex = listState.firstVisibleItemIndex
        var previousOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.isScrollInProgress
            )
        }.collect { (index, offset, isScrolling) ->
            if (index == 0 && offset <= 16) {
                isShuffleFabVisible = true
            } else if (isScrolling) {
                if (index > previousIndex || (index == previousIndex && offset > previousOffset + 12)) {
                    isShuffleFabVisible = false
                } else if (index < previousIndex || (index == previousIndex && offset < previousOffset - 12)) {
                    isShuffleFabVisible = true
                }
            }
            previousIndex = index
            previousOffset = offset
        }
    }

    val commonArtist by remember(tracks, title) {
        derivedStateOf {
            resolveCommonArtist(
                tracks = tracks,
                suppress = title.startsWith("Треки:") || title.startsWith("Популярные:")
            )
        }
    }

    val displayRows by remember(tracks, albumDetails) {
        derivedStateOf {
            buildAlbumDisplayRows(tracks, albumDetails)
        }
    }

    val resolvedContextArtists = remember(contextArtists, albumDetails) {
        val raw = when {
            contextArtists.isNotEmpty() -> contextArtists
            albumDetails != null && albumDetails.artists.isNotEmpty() -> albumDetails.artists
            else -> emptyList()
        }
        raw.filter { it.id > 0L || it.name.isNotBlank() }
            .distinctBy { if (it.id > 0L) "id:${it.id}" else "name:${it.name.lowercase()}" }
    }

    val showAlbumContextCard = albumDetails != null || resolvedContextArtists.isNotEmpty()
    val showLikesBanner = isLikesPlaylist && albumDetails == null && tracks.isNotEmpty() && !isDejaVu
    val headerItemsCount = (if (showAlbumContextCard) 1 else 0) + (if (showLikesBanner) 1 else 0)

    LaunchedEffect(scrollToTrackRequest, displayRows, isLoading, canLoadMore) {
        val request = scrollToTrackRequest ?: return@LaunchedEffect
        if (displayRows.isEmpty()) return@LaunchedEffect
        val targetId: String
        val fallbackTitle: String?
        when (request) {
            is TrackListScrollRequest -> {
                targetId = request.trackId
                fallbackTitle = request.fallbackTitle
            }
            is String -> {
                targetId = request
                fallbackTitle = null
            }
            else -> {
                onScrollToTrackHandled(request)
                return@LaunchedEffect
            }
        }
        val rowIdx = displayRows.indexOfFirst { row ->
            row is AlbumDisplayRow.TrackRow && matchesTrackTarget(row.track, targetId, fallbackTitle)
        }
        if (rowIdx >= 0) {
            val lazyIndex = (headerItemsCount + rowIdx).coerceAtLeast(0)
            listState.animateScrollToItem(lazyIndex)
            onScrollToTrackHandled(request)
        } else if (!isLoading && !canLoadMore) {
            onScrollToTrackHandled(request)
        }
    }

    val renderListContent: @Composable (PaddingValues) -> Unit = { listContentPadding ->
        val fabHazeState = remember { HazeState() }
        val listResizing = remember { ListRowResizing() }
        CompositionLocalProvider(LocalListRowResizing provides listResizing) {
            Box(modifier = Modifier.fillMaxSize()) {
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
                        )
                        .then(if (!isDejaVu && onShufflePlayClick != null) Modifier.hazeSource(state = fabHazeState) else Modifier),
                    contentPadding = listContentPadding,
                    verticalArrangement = Arrangement.spacedBy(if (isDejaVu) 0.dp else 8.dp)
                ) {
                    if (showAlbumContextCard) {
                        item(key = "album_context_header") {
                            AlbumContextHeaderCard(
                                albumDetails = albumDetails,
                                contextArtists = resolvedContextArtists,
                                tracks = tracks,
                                totalTracksCount = totalTracksCount,
                                isTrackDownloaded = isTrackDownloaded,
                                trackOriginResolver = trackOriginResolver,
                                playlistDownloadProgress = playlistDownloadProgress,
                                onPlayAlbum = {
                                    val first = tracks.firstOrNull()
                                    if (first != null) {
                                        onPlayTrack(first.id, first.title, first.artists.joinToString { it.name })
                                    }
                                },
                                onDownloadAlbum = onDownloadAlbum,
                                onCancelDownload = onCancelPlaylistDownload,
                                onArtistPillClick = onArtistPillClick,
                                containerColor = cardContainerColor,
                                borderColor = cardBorderColor,
                                primaryTextColor = primaryTextColor,
                                secondaryTextColor = secondaryTextColor,
                                isDarkTheme = isDarkTheme,
                                isDejaVu = isDejaVu,
                                modifier = Modifier.animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                            )
                        }
                    }

                    if (showLikesBanner) {
                        item(key = "likes_download_banner") {
                            LikesDownloadBannerCard(
                                tracksCount = maxOf(totalTracksCount, tracks.size),
                                playlistDownloadProgress = playlistDownloadProgress,
                                onDownloadLikes = onDownloadLikes,
                                onCancelDownload = onCancelPlaylistDownload,
                                containerColor = cardContainerColor,
                                borderColor = cardBorderColor,
                                primaryTextColor = primaryTextColor,
                                secondaryTextColor = secondaryTextColor,
                                modifier = Modifier.animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                            )
                        }
                    }

                    itemsIndexed(
                        items = displayRows,
                        key = { _, row ->
                            when (row) {
                                is AlbumDisplayRow.DiscHeader -> "disc_${row.discNumber}"
                                is AlbumDisplayRow.TrackRow -> row.lazyKey
                            }
                        }
                    ) { _, row ->
                        when (row) {
                            is AlbumDisplayRow.DiscHeader -> {
                                if (isDejaVu) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .winampOutsetBevel(
                                                bevelWidth = 1.dp,
                                                surfaceColor = DejaVuColors.ChassisElevated
                                            )
                                            .padding(horizontal = 8.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = "DISC ${row.discNumber}",
                                            style = DejaVuTypography.TitleBar,
                                            color = DejaVuColors.LcdAmber
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "Диск ${row.discNumber}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = secondaryTextColor,
                                        modifier = Modifier
                                            .animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            is AlbumDisplayRow.TrackRow -> {
                                val track = row.track
                                val artistsString = remember(track.id, track.artists) {
                                    track.artists.joinToString { it.name }
                                }
                                val isCurrentTrackDownloading = isTrackDownloading && downloadingTrackId == track.id
                                val isCurrentTrackActive = playingTrackId != null &&
                                    matchesTrackTarget(track, playingTrackId) &&
                                    (isPlaying || isPaused)
                                val isCurrentTrackPlaying = isCurrentTrackActive && isPlaying && !isPaused
                                val origin = trackOriginResolver(track)
                                val isDownloaded = origin == TrackOrigin.YANDEX_DOWNLOADED ||
                                    (origin != TrackOrigin.LOCAL_FILE && isTrackDownloaded(artistsString, track.title))
                                val isInPlaylist = isTrackInPlaylist?.invoke(track) ?: false
                                val isExplicitlyHighlighted = highlightedTrackId != null &&
                                    matchesTrackTarget(track, highlightedTrackId, highlightedTrackTitle)
                                val isRowHighlighted = isExplicitlyHighlighted ||
                                    (albumDetails != null && isCurrentTrackActive)

                                TrackItemCard(
                                    track = track,
                                    state = TrackItemState(
                                        isDownloading = isCurrentTrackDownloading,
                                        isActive = isCurrentTrackActive,
                                        isPlaying = isCurrentTrackPlaying,
                                        isDownloaded = isDownloaded,
                                        trackOrigin = origin,
                                        isInPlaylist = isInPlaylist,
                                        playbackPositionMs = if (isCurrentTrackActive) playbackPositionMs else 0L,
                                        playbackDurationMs = if (isCurrentTrackActive) playbackDurationMs else 0L,
                                        isHighlighted = isRowHighlighted,
                                        trackNumber = row.trackNumber,
                                        designStyle = designStyle
                                    ),
                                    actions = TrackItemActions(
                                        onPlay = { onPlayTrack(track.id, track.title, artistsString) },
                                        onTogglePlayPause = onTogglePlayPause,
                                        onSeek = onSeek,
                                        onDownload = { onDownloadTrack(track.id, track.title, artistsString) },
                                        onDelete = if (onDeleteTrack != null) {
                                            { onDeleteTrack(track.realId ?: track.id, track.title, artistsString) }
                                        } else null,
                                        onAddToPlaylist = if (onAddToPlaylist != null) {
                                            { onAddToPlaylist(track) }
                                        } else null,
                                        onRemoveFromPlaylist = if (onRemoveFromPlaylist != null) {
                                            { onRemoveFromPlaylist(track) }
                                        } else null,
                                        onPlayNext = if (onPlayNext != null) {
                                            { onPlayNext(track) }
                                        } else null,
                                        onAddToQueue = if (onAddToQueue != null) {
                                            { onAddToQueue(track) }
                                        } else null,
                                        onOpenArtist = if (onOpenTrackArtist != null) {
                                            { onOpenTrackArtist(track) }
                                        } else null,
                                        onOpenAlbum = if (onOpenTrackAlbum != null) {
                                            { onOpenTrackAlbum(track) }
                                        } else null
                                    ),
                                    modifier = Modifier.animatedListItem(this, allowPlacement = !listState.isScrollInProgress),
                                    showAlbum = albumDetails == null
                                )
                            }
                        }
                    }

                    if (canLoadMore) {
                        item(key = "load_more_indicator") {
                            Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    color = if (isDejaVu) DejaVuColors.LcdGreen else MaterialTheme.colorScheme.primary,
                                    strokeWidth = if (isDejaVu) 2.dp else 3.dp
                                )
                            }
                        }
                    }
                }

                if (isDejaVu) {
                    WinampScrollbar(
                        state = listState,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(2.dp)
                    )
                } else {
                    PlatformScrollbar(
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                        state = listState
                    )
                }

                // 🔀 Плавающая кнопка перемешивания в правом нижнем углу (только для Liquid Glass; в Deja Vu — нижняя панель окна)
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isDejaVu && onShufflePlayClick != null && isShuffleFabVisible,
                    enter = FluidMotion.fabEnter,
                    exit = FluidMotion.fabExit,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 4.dp, bottom = bottomPadding + 6.dp)
                ) {
                    val interactionSource = remember { MutableInteractionSource() }
                    val isPressed by interactionSource.collectIsPressedAsState()
                    val pressScale by animateFloatAsState(
                        targetValue = if (isPressed) 0.92f else 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        label = "shuffleFabScale"
                    )
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .graphicsLayer {
                                scaleX = pressScale
                                scaleY = pressScale
                            }
                            .liquidGlassOpticalSurface(
                                cornerRadius = 100.dp,
                                variant = LiquidGlassVariant.CLEAR_GLASS,
                                isDarkTheme = isDarkTheme,
                                hazeState = fabHazeState,
                                captureScale = 0.55f
                            )
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = { onShufflePlayClick?.invoke() }
                            )
                            .pointerHoverIcon(PointerIcon.Hand),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shuffle,
                            contentDescription = "Перемешать и воспроизвести плейлист",
                            tint = accentPalette.primary,
                            modifier = Modifier.size(25.dp)
                        )
                    }
                }
            }
        }
    }

    if (isDejaVu) {
        val renderDejaVuBody: @Composable (Modifier) -> Unit = { bodyModifier ->
            Column(modifier = bodyModifier) {
                WinampLcdBox(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                    backgroundColor = DejaVuColors.LcdPlaylistBackground,
                    showDotGrid = false
                ) {
                    if (tracks.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isLoading) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(32.dp),
                                        color = DejaVuColors.LcdGreen,
                                        strokeWidth = 2.5.dp
                                    )
                                    Text(
                                        text = "ЗАГРУЗКА ТРЕКОВ...",
                                        style = DejaVuTypography.LcdBadge,
                                        color = DejaVuColors.LcdGreen
                                    )
                                }
                            } else {
                                Text(
                                    text = emptyText,
                                    style = DejaVuTypography.LcdBadge,
                                    color = DejaVuColors.LcdGreenMuted,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        renderListContent(
                            PaddingValues(
                                start = 2.dp,
                                top = 2.dp,
                                bottom = 2.dp,
                                end = if (showDejaVuScrollbar) 14.dp else 2.dp
                            )
                        )
                    }
                }

                DejaVuPlaylistBottomBar(
                    tracks = tracks,
                    totalTracksCount = totalTracksCount,
                    isLikesPlaylist = isLikesPlaylist,
                    albumDetails = albumDetails,
                    playlistDownloadProgress = playlistDownloadProgress,
                    onShufflePlayClick = onShufflePlayClick,
                    onDownloadLikes = onDownloadLikes,
                    onCancelDownload = onCancelPlaylistDownload
                )
            }
        }

        if (showHeader) {
            WinampPanel(modifier = modifier, bevelWidth = 1.5.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(1.5.dp)
                ) {
                    ArtistTracksListHeader(
                        title = title,
                        tracksCount = tracks.size,
                        totalTracksCount = totalTracksCount,
                        isLoading = isLoading,
                        canLoadMore = canLoadMore,
                        isLoadingAllPages = isLoadingAllPages,
                        commonArtistId = commonArtist?.id?.toString(),
                        commonArtistName = commonArtist?.name,
                        onBackClick = onBackClick,
                        onHomeClick = onHomeClick,
                        onArtistClick = onArtistClick,
                        onRefresh = onRefresh,
                        onLoadAllClick = onLoadAllClick,
                        designStyle = designStyle,
                        isDockedInWindow = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DejaVuColors.BevelDeepShadow))
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DejaVuColors.BevelSoftLight))
                    renderDejaVuBody(Modifier.fillMaxWidth().weight(1f))
                }
            }
        } else {
            renderDejaVuBody(modifier)
        }
    } else {
        Column(modifier = modifier) {
            if (showHeader) {
                ArtistTracksListHeader(
                    title = title,
                    tracksCount = tracks.size,
                    totalTracksCount = totalTracksCount,
                    isLoading = isLoading,
                    canLoadMore = canLoadMore,
                    isLoadingAllPages = isLoadingAllPages,
                    commonArtistId = commonArtist?.id?.toString(),
                    commonArtistName = commonArtist?.name,
                    onBackClick = onBackClick,
                    onHomeClick = onHomeClick,
                    onArtistClick = onArtistClick,
                    onRefresh = onRefresh,
                    onLoadAllClick = onLoadAllClick,
                    designStyle = designStyle,
                    modifier = Modifier
                        .contentColumn(LiquidGlassTokens.WideContentMaxWidth)
                        .align(Alignment.CenterHorizontally)
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                if (tracks.isEmpty()) {
                    if (isLoading) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(top = topPadding, bottom = bottomPadding),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(36.dp),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Загрузка треков...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(top = topPadding, bottom = bottomPadding),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = emptyText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    renderListContent(PaddingValues(top = topPadding, bottom = bottomPadding))
                }
            }
        }
    }
}

@Composable
private fun DejaVuPlaylistBottomBar(
    tracks: List<FullTrackInfo>,
    totalTracksCount: Int,
    isLikesPlaylist: Boolean,
    albumDetails: AlbumDetailsWithTracks?,
    playlistDownloadProgress: PlaylistDownloadProgress?,
    onShufflePlayClick: (() -> Unit)?,
    onDownloadLikes: (() -> Unit)?,
    onCancelDownload: (() -> Unit)?
) {
    val isLikesContext = isLikesPlaylist && albumDetails == null
    val likesProgress = playlistDownloadProgress?.takeIf { isLikesContext && it.playlistId == "likes" }
    val isLikesDownloading = likesProgress != null
    val isThisAlbumDownloading = albumDetails != null && playlistDownloadProgress?.playlistId == "album:${albumDetails.album.id}"
    val showLikesDownloadBtn = isLikesContext && onDownloadLikes != null && !isLikesDownloading
    val isOtherDownloadActive = playlistDownloadProgress != null && !isLikesDownloading

    val totalCount = maxOf(totalTracksCount, tracks.size)
    val tracksLabel = if (totalCount > tracks.size) "TRACKS: ${tracks.size}/$totalCount" else "TRACKS: $totalCount"
    val totalMs = remember(tracks) { tracks.sumOf { it.durationMs.coerceAtLeast(0L) } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 5.dp, end = 5.dp, bottom = 5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (likesProgress != null) {
            DejaVuCollectionDownloadProgressBar(
                progress = likesProgress,
                onCancel = onCancelDownload
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (onShufflePlayClick != null) {
                WinampSilverButton(
                    onClick = onShufflePlayClick,
                    enabled = tracks.isNotEmpty(),
                    minWidth = 44.dp,
                    minHeight = 40.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shuffle,
                        contentDescription = "Перемешать и воспроизвести плейлист",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("SHUFFLE", maxLines = 1)
                }
            }

            if (showLikesDownloadBtn && onDownloadLikes != null) {
                WinampSilverButton(
                    onClick = onDownloadLikes,
                    enabled = !isOtherDownloadActive && tracks.isNotEmpty(),
                    minWidth = 44.dp,
                    minHeight = 40.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudDownload,
                        contentDescription = "Скачать все треки Мне нравится",
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isOtherDownloadActive) "ЗАНЯТ..." else "СКАЧАТЬ ВСЁ",
                        maxLines = 1
                    )
                }
            }

            WinampLcdBox(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp),
                showDotGrid = false
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = tracksLabel,
                        style = DejaVuTypography.LcdBadge,
                        color = DejaVuColors.LcdGreen,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isThisAlbumDownloading && playlistDownloadProgress != null) {
                        Text(
                            text = "DL ${playlistDownloadProgress.downloadedCount}/${playlistDownloadProgress.totalCount}",
                            style = DejaVuTypography.LcdBadge,
                            color = DejaVuColors.LcdAmber,
                            maxLines = 1
                        )
                    } else if (!showLikesDownloadBtn && totalMs > 0L && totalCount <= tracks.size) {
                        Text(
                            text = formatWinampTime(totalMs),
                            style = DejaVuTypography.LcdBadge,
                            color = DejaVuColors.LcdAmber,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlbumContextHeaderCard(
    albumDetails: AlbumDetailsWithTracks?,
    contextArtists: List<FullArtistInfo>,
    tracks: List<FullTrackInfo>,
    totalTracksCount: Int,
    isTrackDownloaded: (artistName: String, trackTitle: String) -> Boolean,
    trackOriginResolver: (FullTrackInfo) -> TrackOrigin,
    playlistDownloadProgress: PlaylistDownloadProgress?,
    onPlayAlbum: () -> Unit,
    onDownloadAlbum: (() -> Unit)?,
    onCancelDownload: (() -> Unit)?,
    onArtistPillClick: ((FullArtistInfo) -> Unit)?,
    containerColor: Color,
    borderColor: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    isDarkTheme: Boolean,
    isDejaVu: Boolean = false,
    modifier: Modifier = Modifier
) {
    val album = albumDetails?.album
    val albumCollectionId = album?.id?.let { "album:$it" }
    val isThisAlbumDownloading = playlistDownloadProgress != null &&
        albumCollectionId != null &&
        playlistDownloadProgress.playlistId == albumCollectionId
    val isOtherDownloadActive = playlistDownloadProgress != null && !isThisAlbumDownloading

    val trackSourceManager = io.github.audiz.censor.LocalTrackSourceManager.current
    val overrideVersion = trackSourceManager?.overrideVersion ?: 0
    val onlineTracks by remember(tracks, trackOriginResolver) {
        derivedStateOf {
            tracks.filter { trackOriginResolver(it) != TrackOrigin.LOCAL_FILE }
        }
    }
    val allAlbumDownloaded by remember(tracks, trackOriginResolver, isTrackDownloaded, trackSourceManager, overrideVersion) {
        derivedStateOf {
            val currentOnline = onlineTracks
            currentOnline.isNotEmpty() && currentOnline.all { track ->
                val origin = trackOriginResolver(track)
                origin == TrackOrigin.YANDEX_DOWNLOADED ||
                    isTrackDownloaded(track.artists.joinToString { it.name }, track.title) ||
                    trackSourceManager?.resolveTrackStatus(track)?.isLocalSubstituted == true
            }
        }
    }

    if (isDejaVu) {
        WinampPanel(
            modifier = modifier
                .fillMaxWidth()
                .padding(4.dp),
            elevated = false,
            bevelWidth = 1.5.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (contextArtists.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (contextArtists.size > 1) "ИСПОЛНИТЕЛИ" else "ИСПОЛНИТЕЛЬ",
                            style = DejaVuTypography.LcdBadge,
                            color = DejaVuColors.TextSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            contextArtists.forEach { artist ->
                                val canOpen = artist.id > 0L && onArtistPillClick != null
                                val isArtistAi = io.github.audiz.ai.rememberArtistAiStatus(
                                    artist.id.takeIf { it > 0L }?.toString()
                                )
                                val chipContent: @Composable RowScope.() -> Unit = {
                                    Icon(
                                        imageVector = Icons.Filled.Person,
                                        contentDescription = null,
                                        tint = DejaVuColors.LcdAmber,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = artist.name.ifBlank { "Исполнитель" },
                                        style = DejaVuTypography.ButtonLabel,
                                        color = DejaVuColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isArtistAi) {
                                        Spacer(modifier = Modifier.width(5.dp))
                                        AiContentBadge(
                                            description = "ИИ-исполнитель (Slopless)",
                                            compact = true
                                        )
                                    }
                                    if (canOpen) {
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = "Открыть исполнителя",
                                            tint = DejaVuColors.LcdAmber,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                                if (canOpen && onArtistPillClick != null) {
                                    WinampChassisButton(
                                        onClick = { onArtistPillClick(artist) },
                                        minHeight = 34.dp,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        content = chipContent
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 34.dp)
                                            .clip(DejaVuShapes.ControlShape)
                                            .winampOutsetBevel(
                                                bevelWidth = 1.5.dp,
                                                surfaceColor = DejaVuColors.ChassisElevated
                                            )
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        content = chipContent
                                    )
                                }
                            }
                        }
                    }
                }

                if (album != null) {
                    val coverUri = album.coverUri ?: tracks.firstOrNull()?.coverUri
                    val coverBitmap = rememberCoverBitmap(coverUri, 400)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        WinampLcdBox(
                            modifier = Modifier.size(72.dp),
                            showDotGrid = false,
                            bevelWidth = 1.5.dp
                        ) {
                            if (coverBitmap != null) {
                                Image(
                                    bitmap = coverBitmap,
                                    contentDescription = album.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(2.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Album,
                                        contentDescription = null,
                                        tint = DejaVuColors.LcdGreen,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val trackSourceManager = io.github.audiz.censor.LocalTrackSourceManager.current
                            val isAlbumSpoofed = trackSourceManager?.isAlbumSpoofed(album.id) == true
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = album.title.ifBlank { "Альбом" },
                                    style = DejaVuTypography.PlaylistRow.copy(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = DejaVuColors.LcdGreenBright,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isAlbumSpoofed) {
                                    TrackSourceBadge(
                                        status = io.github.audiz.censor.TrackSourceStatus(
                                            kind = io.github.audiz.censor.TrackSubstitutionKind.FCK_CENSOR_META,
                                            badgeLabel = "FCK",
                                            badgeDescription = "Название и обложка альбома восстановлены по базе FckCensor",
                                            isFckCensorMetaSpoofed = true
                                        ),
                                        compact = true
                                    )
                                }
                            }
                            val meta = buildList {
                                album.year?.takeIf { it > 0 }?.let { add(it.toString()) }
                                album.genre?.takeIf { it.isNotBlank() }?.let { add(localizeGenre(it)) }
                                val count = maxOf(album.trackCount, totalTracksCount, tracks.size)
                                if (count > 0) add("$count треков")
                            }.joinToString(" • ")
                            if (meta.isNotBlank()) {
                                Text(
                                    text = meta,
                                    style = DejaVuTypography.LcdBadge.copy(fontWeight = FontWeight.Normal),
                                    color = DejaVuColors.LcdAmber,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (isThisAlbumDownloading && playlistDownloadProgress != null) {
                        DejaVuCollectionDownloadProgressBar(
                            progress = playlistDownloadProgress,
                            onCancel = onCancelDownload
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WinampSilverButton(
                                onClick = onPlayAlbum,
                                enabled = tracks.isNotEmpty(),
                                minHeight = 40.dp,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("СЛУШАТЬ", maxLines = 1)
                            }

                            if (onDownloadAlbum != null) {
                                WinampLedToggleButton(
                                    label = when {
                                        isOtherDownloadActive -> "ЗАНЯТ..."
                                        allAlbumDownloaded -> "СКАЧАНО"
                                        else -> "СКАЧАТЬ"
                                    },
                                    checked = allAlbumDownloaded,
                                    onClick = onDownloadAlbum,
                                    enabled = !isOtherDownloadActive && onlineTracks.isNotEmpty(),
                                    icon = if (allAlbumDownloaded) Icons.Filled.Check else Icons.Filled.CloudDownload,
                                    minHeight = 40.dp,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val accentPalette = LocalLiquidAccentPalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(containerColor)
            .border(0.85.dp, borderColor, RoundedCornerShape(22.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (contextArtists.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (contextArtists.size > 1) "Исполнители" else "Исполнитель",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = secondaryTextColor
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        contextArtists.forEach { artist ->
                            val canOpen = artist.id > 0L && onArtistPillClick != null
                            val isArtistAi = io.github.audiz.ai.rememberArtistAiStatus(
                                artist.id.takeIf { it > 0L }?.toString()
                            )
                            Row(
                                modifier = Modifier
                                    .clip(LiquidGlassTokens.PillShape)
                                    .background(
                                        if (isDarkTheme) Color.White.copy(alpha = 0.09f)
                                        else Color(0xFFF1F5F9)
                                    )
                                    .border(0.75.dp, borderColor, LiquidGlassTokens.PillShape)
                                    .then(
                                        if (canOpen) {
                                            Modifier
                                                .clickable { onArtistPillClick?.invoke(artist) }
                                                .pointerHoverIcon(PointerIcon.Hand)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Person,
                                    contentDescription = null,
                                    tint = accentPalette.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = artist.name.ifBlank { "Исполнитель" },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = primaryTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isArtistAi) {
                                    AiContentBadge(
                                        description = "ИИ-исполнитель (Slopless)",
                                        compact = true
                                    )
                                }
                                if (canOpen) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "Открыть исполнителя",
                                        tint = secondaryTextColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (album != null) {
                val coverUri = album.coverUri ?: tracks.firstOrNull()?.coverUri
                val coverBitmap = rememberCoverBitmap(coverUri, 400)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(RoundedCornerShape(14.dp))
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
                                contentDescription = album.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Album,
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
                        val trackSourceManager = io.github.audiz.censor.LocalTrackSourceManager.current
                        val isAlbumSpoofed = trackSourceManager?.isAlbumSpoofed(album.id) == true
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = album.title.ifBlank { "Альбом" },
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp
                                ),
                                color = primaryTextColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isAlbumSpoofed) {
                                TrackSourceBadge(
                                    status = io.github.audiz.censor.TrackSourceStatus(
                                        kind = io.github.audiz.censor.TrackSubstitutionKind.FCK_CENSOR_META,
                                        badgeLabel = "FCK",
                                        badgeDescription = "Название и обложка альбома восстановлены по базе FckCensor",
                                        isFckCensorMetaSpoofed = true
                                    ),
                                    compact = true
                                )
                            }
                        }
                        val meta = buildList {
                            album.year?.takeIf { it > 0 }?.let { add(it.toString()) }
                            album.genre?.takeIf { it.isNotBlank() }?.let { add(localizeGenre(it)) }
                            val count = maxOf(album.trackCount, totalTracksCount, tracks.size)
                            if (count > 0) add("$count треков")
                        }.joinToString(" • ")
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryTextColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (isThisAlbumDownloading && playlistDownloadProgress != null) {
                    CollectionDownloadProgressBar(
                        progress = playlistDownloadProgress,
                        onCancel = onCancelDownload,
                        primaryTextColor = primaryTextColor,
                        secondaryTextColor = secondaryTextColor
                    )
                } else {
                    val count = if (onDownloadAlbum != null) 2 else 1
                    ButtonGroupRow(
                        modifier = Modifier.fillMaxWidth(),
                        spacing = 8.dp
                    ) {
                        val playInteraction = remember { MutableInteractionSource() }
                        val playShape = animateCornersAsState(ConnectedShapes.Pill.inRow(0, count))
                        Row(
                            modifier = Modifier
                                .buttonGroupItem(playInteraction, enabled = tracks.isNotEmpty())
                                .clip(playShape)
                                .background(accentPalette.primary)
                                .clickable(
                                    interactionSource = playInteraction,
                                    indication = LocalIndication.current,
                                    enabled = tracks.isNotEmpty(),
                                    onClick = onPlayAlbum
                                )
                                .pointerHoverIcon(PointerIcon.Hand)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = accentPalette.onSolid,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Слушать",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = accentPalette.onSolid,
                                maxLines = 1
                            )
                        }

                        if (onDownloadAlbum != null) {
                            val downloadBg = if (allAlbumDownloaded) {
                                accentPalette.offlineAccent.copy(alpha = if (isDarkTheme) 0.22f else 0.14f)
                            } else {
                                accentPalette.tintContainer
                            }
                            val downloadFg = if (allAlbumDownloaded) accentPalette.offlineAccent else accentPalette.primary
                            val downloadBorder = if (allAlbumDownloaded) {
                                accentPalette.offlineAccent.copy(alpha = 0.36f)
                            } else {
                                accentPalette.tintBorder
                            }
                            val dlInteraction = remember { MutableInteractionSource() }
                            val dlShape = animateCornersAsState(ConnectedShapes.Pill.inRow(1, 2))
                            val dlEnabled = !isOtherDownloadActive && onlineTracks.isNotEmpty()
                            Row(
                                modifier = Modifier
                                    .buttonGroupItem(dlInteraction, enabled = dlEnabled)
                                    .clip(dlShape)
                                    .background(downloadBg)
                                    .border(0.75.dp, downloadBorder, dlShape)
                                    .clickable(
                                        interactionSource = dlInteraction,
                                        indication = LocalIndication.current,
                                        enabled = dlEnabled,
                                        onClick = onDownloadAlbum
                                    )
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (allAlbumDownloaded) Icons.Filled.Check else Icons.Filled.CloudDownload,
                                    contentDescription = null,
                                    tint = downloadFg,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        isOtherDownloadActive -> "Занят..."
                                        allAlbumDownloaded -> "Скачано"
                                        else -> "Скачать альбом"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = downloadFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LikesDownloadBannerCard(
    tracksCount: Int,
    playlistDownloadProgress: PlaylistDownloadProgress?,
    onDownloadLikes: (() -> Unit)?,
    onCancelDownload: (() -> Unit)?,
    containerColor: Color,
    borderColor: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    modifier: Modifier = Modifier
) {
    val accentPalette = LocalLiquidAccentPalette.current
    val isLikesDownloading = playlistDownloadProgress?.playlistId == "likes"
    val isOtherDownloadActive = playlistDownloadProgress != null && !isLikesDownloading

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(containerColor)
            .border(0.85.dp, borderColor, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (isLikesDownloading && playlistDownloadProgress != null) {
            CollectionDownloadProgressBar(
                progress = playlistDownloadProgress,
                onCancel = onCancelDownload,
                primaryTextColor = primaryTextColor,
                secondaryTextColor = secondaryTextColor
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accentPalette.favoriteAccent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = accentPalette.favoriteAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Мне нравится",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = primaryTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$tracksCount трек(ов) • сохранить на устройство",
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (onDownloadLikes != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(accentPalette.favoriteAccent.copy(alpha = 0.15f))
                            .border(
                                0.75.dp,
                                accentPalette.favoriteAccent.copy(alpha = 0.38f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable(
                                enabled = !isOtherDownloadActive,
                                onClick = onDownloadLikes
                            )
                            .pointerHoverIcon(PointerIcon.Hand)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudDownload,
                            contentDescription = null,
                            tint = accentPalette.favoriteAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isOtherDownloadActive) "Занят..." else "Скачать всё",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = accentPalette.favoriteAccent,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionDownloadProgressBar(
    progress: PlaylistDownloadProgress,
    onCancel: (() -> Unit)?,
    primaryTextColor: Color,
    secondaryTextColor: Color
) {
    val accentPalette = LocalLiquidAccentPalette.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (progress.isIndeterminate) {
                        "Подготовка скачивания..."
                    } else {
                        "Скачано ${progress.downloadedCount} из ${progress.totalCount}"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = primaryTextColor
                )
                if (progress.currentTrackTitle.isNotBlank()) {
                    Text(
                        text = progress.currentTrackTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (onCancel != null) {
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Отменить скачивание",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (progress.isIndeterminate) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                color = accentPalette.primary
            )
        } else {
            val fraction = if (progress.totalCount > 0) {
                (progress.downloadedCount.toFloat() / progress.totalCount.toFloat()).coerceIn(0f, 1f)
            } else 0f
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                color = accentPalette.primary
            )
        }
    }
}

@Composable
private fun DejaVuCollectionDownloadProgressBar(
    progress: PlaylistDownloadProgress,
    onCancel: (() -> Unit)?
) {
    WinampLcdBox(
        modifier = Modifier.fillMaxWidth(),
        showDotGrid = false
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (progress.isIndeterminate) {
                            "ПОДГОТОВКА СКАЧИВАНИЯ..."
                        } else {
                            "СКАЧАНО ${progress.downloadedCount} / ${progress.totalCount}"
                        },
                        style = DejaVuTypography.LcdBadge,
                        color = DejaVuColors.LcdGreenBright,
                        maxLines = 1
                    )
                    if (progress.currentTrackTitle.isNotBlank()) {
                        Text(
                            text = progress.currentTrackTitle,
                            style = DejaVuTypography.LcdTicker.copy(fontSize = 11.5.sp),
                            color = DejaVuColors.LcdAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (onCancel != null) {
                    WinampSilverButton(
                        onClick = onCancel,
                        minWidth = 34.dp,
                        minHeight = 34.dp,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Отменить скачивание",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (progress.isIndeterminate) {
                val infiniteTransition = rememberInfiniteTransition(label = "dejaVuDlIndeterminate")
                val slide by infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1100, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "dejaVuDlSlide"
                )
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .winampInsetLcd(
                            bevelWidth = 1.dp,
                            backgroundColor = DejaVuColors.LcdPlaylistBackground,
                            showDotGrid = false
                        )
                        .padding(1.dp)
                ) {
                    val segWidth = (maxWidth * 0.28f).coerceAtLeast(20.dp)
                    val travel = (maxWidth - segWidth).coerceAtLeast(0.dp)
                    Box(
                        modifier = Modifier
                            .offset(x = travel * slide)
                            .width(segWidth)
                            .fillMaxHeight()
                            .background(DejaVuColors.LcdGreen)
                    )
                }
            } else {
                val fraction = if (progress.totalCount > 0) {
                    (progress.downloadedCount.toFloat() / progress.totalCount.toFloat()).coerceIn(0f, 1f)
                } else 0f
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .winampInsetLcd(
                            bevelWidth = 1.dp,
                            backgroundColor = DejaVuColors.LcdPlaylistBackground,
                            showDotGrid = false
                        )
                        .padding(1.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .background(DejaVuColors.LcdGreen)
                    )
                }
            }
        }
    }
}

@Composable
fun ArtistTracksListHeader(
    title: String,
    tracksCount: Int,
    totalTracksCount: Int,
    isLoading: Boolean,
    canLoadMore: Boolean,
    isLoadingAllPages: Boolean,
    commonArtistId: String?,
    commonArtistName: String?,
    onBackClick: () -> Unit,
    onHomeClick: (() -> Unit)? = null,
    onArtistClick: ((artistId: String, artistName: String) -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    onLoadAllClick: () -> Unit = {},
    designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    artistId: String? = null,
    isArtistProfileScreen: Boolean = false,
    subtitleOverride: String? = null,
    isDockedInWindow: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isDejaVu = designStyle == AppDesignStyle.DEJA_VU || LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val total = if (totalTracksCount > tracksCount) totalTracksCount else tracksCount
    val isArtistAi = io.github.audiz.ai.rememberArtistAiStatus(artistId ?: commonArtistId)
    val subtitleText = subtitleOverride ?: when {
        isArtistProfileScreen -> if (isLoading) "Загрузка профиля..." else "Профиль исполнителя"
        isLoading && tracksCount == 0 -> "Загрузка треков..."
        isLoading && tracksCount > 0 -> "Показано: $tracksCount (обновление...)"
        tracksCount == 0 -> "Нет треков"
        total > tracksCount -> "Показано: $tracksCount из $total"
        else -> "Показано: $tracksCount"
    }

    if (isDejaVu) {
        val headerBody: @Composable (Modifier) -> Unit = { bodyModifier ->
            Column(modifier = bodyModifier.fillMaxWidth()) {
                WinampTitleBar(
                    title = if (isArtistProfileScreen) "ARTIST PROFILE" else "WINAMP PLAYLIST"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (onHomeClick != null) {
                        WinampSilverButton(
                            onClick = onHomeClick,
                            minHeight = 40.dp,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Home,
                                contentDescription = "Главная страница",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    WinampSilverButton(
                        onClick = onBackClick,
                        minHeight = 40.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.height(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад",
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("BACK")
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = title,
                                style = DejaVuTypography.PlaylistRow.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = DejaVuColors.LcdGreenBright,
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
                        Text(
                            text = subtitleText,
                            style = DejaVuTypography.LcdBadge.copy(fontWeight = FontWeight.Normal),
                            color = DejaVuColors.LcdAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (commonArtistId != null && commonArtistName != null && onArtistClick != null) {
                        WinampSilverButton(
                            onClick = { onArtistClick(commonArtistId, commonArtistName) },
                            minHeight = 40.dp,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = "Исполнитель: $commonArtistName",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (onRefresh != null) {
                        WinampSilverButton(
                            onClick = onRefresh,
                            minHeight = 40.dp,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Обновить список",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (!isArtistProfileScreen && canLoadMore && total > tracksCount) {
                        WinampSilverButton(
                            onClick = onLoadAllClick,
                            enabled = !isLoadingAllPages,
                            minHeight = 40.dp,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(40.dp)
                        ) {
                            if (isLoadingAllPages) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = DejaVuColors.SilverGlyph
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.UnfoldMore,
                                    contentDescription = "Прогрузить весь список треков",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        if (isDockedInWindow) {
            headerBody(modifier)
        } else {
            WinampPanel(modifier = modifier.fillMaxWidth(), bevelWidth = 1.5.dp) {
                headerBody(Modifier)
            }
        }
        return
    }

    val isDarkTheme = isAppThemeDark()
    val primaryTextColor = if (isDarkTheme) Color.White else Color(0xFF0F172A)
    val secondaryTextColor = if (isDarkTheme) Color.White.copy(alpha = 0.72f) else Color(0xFF334155)
    val buttonBorderColor = primaryTextColor.copy(alpha = 0.28f)
    val buttonContentColor = primaryTextColor

    val containerModifier = modifier
        .fillMaxWidth()
        .liquidGlassOpticalSurface(
            cornerRadius = 22.dp,
            variant = LiquidGlassVariant.OPTICAL_GLASS,
            isDarkTheme = isDarkTheme
        )
        .padding(horizontal = 12.dp, vertical = 8.dp)

    Row(
        modifier = containerModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onHomeClick != null) {
            TopBarIconButton(
                icon = Icons.Filled.Home,
                contentDescription = "Главная страница",
                outlined = true,
                borderColor = buttonBorderColor,
                contentColor = buttonContentColor,
                onClick = onHomeClick
            )
            Spacer(modifier = Modifier.width(8.dp))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onBackClick
                )
                .pointerHoverIcon(PointerIcon.Hand)
        ) {
            TopBarIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Назад",
                outlined = true,
                borderColor = buttonBorderColor,
                contentColor = buttonContentColor,
                onClick = onBackClick
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Назад",
                style = MaterialTheme.typography.titleSmall,
                color = primaryTextColor
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = primaryTextColor,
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
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodySmall,
                color = secondaryTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (commonArtistId != null && commonArtistName != null && onArtistClick != null) {
            Spacer(modifier = Modifier.width(8.dp))
            TopBarIconButton(
                icon = Icons.Filled.Person,
                contentDescription = "Исполнитель: $commonArtistName",
                outlined = true,
                borderColor = buttonBorderColor,
                contentColor = buttonContentColor,
                onClick = { onArtistClick(commonArtistId, commonArtistName) }
            )
        }

        if (onRefresh != null) {
            Spacer(modifier = Modifier.width(8.dp))
            TopBarIconButton(
                icon = Icons.Filled.Refresh,
                contentDescription = "Обновить список",
                outlined = true,
                borderColor = buttonBorderColor,
                contentColor = buttonContentColor,
                onClick = onRefresh
            )
        }

        if (!isArtistProfileScreen && canLoadMore && total > tracksCount) {
            Spacer(modifier = Modifier.width(8.dp))
            TopBarIconButton(
                icon = Icons.Filled.UnfoldMore,
                contentDescription = "Прогрузить весь список треков",
                outlined = true,
                isLoading = isLoadingAllPages,
                borderColor = buttonBorderColor,
                contentColor = buttonContentColor,
                onClick = onLoadAllClick
            )
        }
    }
}
