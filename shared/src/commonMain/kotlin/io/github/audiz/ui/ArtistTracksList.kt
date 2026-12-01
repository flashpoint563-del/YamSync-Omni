package io.github.audiz.ui

//import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
//import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.TrackOrigin
import io.github.audiz.models.isLocal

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
    isPlaybackQueue: Boolean = true,
    emptyText: String = "Треков не найдено",
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    listState.OnBottomReached { if (canLoadMore) onLoadMore() }

    var isShuffleFabVisible by remember(title) { mutableStateOf(true) }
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

    val commonArtist = remember(tracks, title) {
        if (tracks.isNotEmpty() && !title.startsWith("Треки:")) {
            val firstArtist = tracks.firstOrNull()?.artists?.firstOrNull()
            if (firstArtist != null && tracks.all { t -> t.artists.any { it.name.equals(firstArtist.name, ignoreCase = true) } }) {
                firstArtist
            } else null
        } else null
    }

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
                modifier = Modifier.fillMaxWidth()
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
                val fabHazeState = remember { HazeState() }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (onShufflePlayClick != null) Modifier.hazeSource(state = fabHazeState) else Modifier),
                    contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(tracks, key = { index, track -> "${track.id}_$index" }) { index, track ->
                        val artistsString = remember(track.id, track.artists) {
                            track.artists.joinToString { it.name }
                        }
                        val isCurrentTrackDownloading = isTrackDownloading && downloadingTrackId == track.id
                        val isCurrentTrackActive = (
                            track.id == playingTrackId ||
                            track.realId == playingTrackId ||
                            (playingTrackId != null && track.id.removePrefix("local:") == playingTrackId.removePrefix("local:")) ||
                            (playingTrackId != null && track.realId?.removePrefix("local:") == playingTrackId.removePrefix("local:"))
                        ) && (isPlaying || isPaused)
                        val isCurrentTrackPlaying = isCurrentTrackActive && isPlaying && !isPaused
                        val origin = trackOriginResolver(track)
                        val isDownloaded = origin == TrackOrigin.YANDEX_DOWNLOADED ||
                            (origin != TrackOrigin.LOCAL_FILE && isTrackDownloaded(artistsString, track.title))
                        val isInPlaylist = isTrackInPlaylist?.invoke(track) ?: false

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
                            showAlbum = true
                        )
                    }
                    if (canLoadMore) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }

                PlatformScrollbar(
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    state = listState
                )

                // 🔀 Плавающая стеклянная кнопка перемешивания в правом нижнем углу
                androidx.compose.animation.AnimatedVisibility(
                    visible = onShufflePlayClick != null && isShuffleFabVisible,
                    enter = fadeIn() + scaleIn(initialScale = 0.85f),
                    exit = fadeOut() + scaleOut(targetScale = 0.85f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 4.dp, bottom = bottomPadding + 6.dp)
                ) {
                    val isDarkTheme = isAppThemeDark()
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
                            tint = LiquidGlassTokens.LiquidAccentPink,
                            modifier = Modifier.size(25.dp)
                        )
                    }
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
    @Suppress("UNUSED_PARAMETER")
    designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    artistId: String? = null,
    modifier: Modifier = Modifier
) {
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
        val total = if (totalTracksCount > tracksCount) totalTracksCount else tracksCount
        val isArtistAi = io.github.audiz.ai.rememberArtistAiStatus(artistId ?: commonArtistId)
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
                text = when {
                    isLoading && tracksCount == 0 -> "Загрузка треков..."
                    isLoading && tracksCount > 0 -> "Показано: $tracksCount (обновление...)"
                    tracksCount == 0 -> "Нет треков"
                    total > tracksCount -> "Показано: $tracksCount из $total"
                    else -> "Показано: $tracksCount"
                },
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
                contentDescription = "Все треки: $commonArtistName",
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

        if (canLoadMore && total > tracksCount) {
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

