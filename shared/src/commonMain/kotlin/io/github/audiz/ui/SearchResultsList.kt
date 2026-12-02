package io.github.audiz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import io.github.audiz.ui.dejavu.DejaVuWaveResultRow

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

    val searchItems = remember(result) {
        result.result?.results?.filter { item ->
            when (item.type) {
                "track" -> item.track != null
                "artist" -> item.artist != null
                "playlist" -> item.playlist != null
                "album" -> item.album != null
                "wave" -> item.wave != null
                else -> false
            }
        } ?: emptyList()
    }

    var lastScrolledSessionId by rememberSaveable { mutableStateOf(-1L) }
    LaunchedEffect(searchSessionId, searchItems.isNotEmpty()) {
        if (searchItems.isNotEmpty() && lastScrolledSessionId != searchSessionId) {
            lastScrolledSessionId = searchSessionId
            listState.scrollToItem(0)
        }
    }

    val isDejaVu = designStyle == AppDesignStyle.DEJA_VU || LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU

    Box(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(if (isDejaVu) 4.dp else 8.dp)
        ) {
            items(searchItems) { item ->
                Column {
                    ResultCard(
                        item = item,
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
                        designStyle = designStyle
                    )
                }
            }
        }

        if (searchItems.isNotEmpty()) {
            PlatformScrollbar(
                state = listState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
            )
        }
    }
}

@Composable
private fun ResultCard(
    item: TypedResult,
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
    designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS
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
            )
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
                designStyle = designStyle,
                entityType = "artist",
                coverUri = artist.effectiveCoverUri,
                artistId = artist.id
            )
        }
        "playlist" -> item.playlist?.let { playlist ->
            CompactEntityRow(
                title = playlist.title.ifBlank { "Без названия" },
                typeLabel = "Плейлист",
                meta = listOf(if (playlist.trackCount > 0) "${playlist.trackCount} треков" else ""),
                onClick = { onPlaylistClick(playlist) },
                designStyle = designStyle,
                entityType = "playlist",
                coverUri = playlist.coverUri
            )
        }
        "album" -> item.album?.let { album ->
            val typeLabel = when (album.releaseType) {
                AlbumReleaseType.SINGLE -> "Сингл"
                AlbumReleaseType.COMPILATION -> "Сборник"
                AlbumReleaseType.ALBUM,
                AlbumReleaseType.OTHER -> "Альбом"
            }
            val artistsText = album.artists.joinToString(", ") { it.name }.trim()
            val localizedGenre = album.genre?.let(::localizeGenre).orEmpty()
            CompactEntityRow(
                title = album.title.ifBlank { "Без названия" },
                typeLabel = "",
                meta = listOf(
                    artistsText,
                    album.year?.takeIf { it > 0 }?.toString() ?: "",
                    typeLabel,
                    localizedGenre,
                    if (album.trackCount > 0) "${album.trackCount} треков" else ""
                ),
                onClick = { onAlbumClick?.invoke(album.id, album.title) },
                designStyle = designStyle,
                entityType = "album",
                coverUri = album.effectiveCoverUri
            )
        }
    }
    if (item.type != "wave") return

    val wave = item.wave
    if (designStyle == AppDesignStyle.DEJA_VU || LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        DejaVuWaveResultRow(
            title = wave?.title ?: "Моя Волна",
            subtitle = wave?.subTitle,
            onClick = { wave?.let { onWaveClick?.invoke(it) } }
        )
        return
    }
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
    val waveShape = RoundedCornerShape(18.dp)

    GlassBox(
        modifier = Modifier.fillMaxWidth(),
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
                .border(0.75.dp, cardBorderColor, waveShape)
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
                                accentPalette.badgeGradientStart,
                                accentPalette.badgeGradientEnd
                            )
                        )
                    )
                    .then(
                        if (!accentPalette.isAccentEnabled) {
                            Modifier.border(0.75.dp, cardBorderColor, CircleShape)
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Waves,
                    contentDescription = null,
                    tint = if (accentPalette.isAccentEnabled) Color.White else primaryTextColor,
                    modifier = Modifier.size(26.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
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
                Text(
                    text = listOfNotNull(
                        "Моя волна",
                        wave?.subTitle?.takeIf { it.isNotBlank() }
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
