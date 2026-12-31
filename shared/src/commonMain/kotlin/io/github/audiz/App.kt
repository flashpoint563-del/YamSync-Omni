package io.github.audiz

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import io.github.audiz.ui.downloadQualityOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Waves
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.TrackOrigin
import io.github.audiz.models.resolvedYandexTrackId
import io.github.audiz.tracklist.TrackListCoordinator
import io.github.audiz.tracklist.TrackListScrollRequest
import io.github.audiz.ui.SearchInputField
import io.github.audiz.ui.SearchResultsList
import io.github.audiz.ui.ArtistProfileView
import io.github.audiz.ui.ArtistTracksList
import io.github.audiz.ui.resolveCommonArtist
import io.github.audiz.ui.HomeHub
import io.github.audiz.ui.PlaylistsDialog
import io.github.audiz.ui.AddToPlaylistDialog
import io.github.audiz.ui.LogsDialog
import io.github.audiz.api.TvCommand
import io.github.audiz.ui.PlayerBar
import io.github.audiz.ui.PlayerBarState
import io.github.audiz.ui.PlayerBarActions
import io.github.audiz.ui.SettingsDialog
import io.github.audiz.ui.SettingsState
import io.github.audiz.ui.SettingsActions
import io.github.audiz.ui.AppAccentColor
import io.github.audiz.ui.LocalBackdropObscured
import io.github.audiz.ui.LocalLiquidAccentPalette
import io.github.audiz.ui.buildAppColorScheme
import io.github.audiz.ui.buildLiquidAccentPalette
import io.github.audiz.ui.EqualizerDialog
import io.github.audiz.ui.LiquidGlassFullPlayerSheet
import io.github.audiz.ui.LiquidGlassTokens
import io.github.audiz.ui.AppDesignStyle
import io.github.audiz.ui.AppAlertDialog
import io.github.audiz.ui.GlassDangerButton
import io.github.audiz.ui.GlassPrimaryButton
import io.github.audiz.ui.GlassSecondaryButton
import io.github.audiz.ui.ArtistTracksListHeader
import io.github.audiz.ui.CollectionDownloadPanel
import io.github.audiz.ui.isAppThemeDark
import io.github.audiz.ui.trackListHeaderGlass
import io.github.audiz.ui.BackHandler
import io.github.audiz.ui.LyricsDialog
import io.github.audiz.ui.SleepTimerDialog
import io.github.audiz.ui.PredictiveBackGestureState
import io.github.audiz.ui.PredictiveBackHandler
import io.github.audiz.ui.WaveThemesDialog
import io.github.audiz.ui.LocalAppDesignStyle
import io.github.audiz.ui.LocalHazeState
import io.github.audiz.ui.FloatingBarsLayout
import io.github.audiz.ui.sharedAxisZEnter
import io.github.audiz.ui.sharedAxisZExit
import io.github.audiz.models.YandexMusicResponse
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuFullPlayerSheet
import io.github.audiz.ui.dejavu.DejaVuPlayerTransition
import io.github.audiz.ui.dejavu.LocalDejaVuPlayerTransition
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.WinampLedDot
import io.github.audiz.ui.dejavu.WinampPanel
import io.github.audiz.ui.dejavu.WinampTitleBar
import io.github.audiz.ui.GlassBox
import io.github.audiz.ui.GlassStyle
import io.github.audiz.dsp.EqualizerEngine
import androidx.compose.ui.layout.onSizeChanged
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

private data class TrackDeleteConfirmInfo(
    val trackId: String,
    val title: String,
    val artist: String
)

private sealed interface PlayerConfirmDialogState {
    data class UnlikeDownloadedTrack(
        val trackId: String,
        val albumId: Long?,
        val title: String,
        val artist: String
    ) : PlayerConfirmDialogState

    data class DislikeUnlikedTrack(
        val trackId: String,
        val albumId: Long?,
        val title: String,
        val artist: String
    ) : PlayerConfirmDialogState

    data class DislikeLikedTrack(
        val trackId: String,
        val albumId: Long?,
        val title: String,
        val artist: String,
        val isDownloaded: Boolean
    ) : PlayerConfirmDialogState

    data class UndislikeTrack(
        val trackId: String,
        val albumId: Long?,
        val title: String
    ) : PlayerConfirmDialogState

    data class PermanentDeleteLocalFile(
        val track: FullTrackInfo
    ) : PlayerConfirmDialogState
}

internal fun shouldShowTracksScreen(
    isTracksListVisible: Boolean,
    hasLoadedTracks: Boolean,
    isLoading: Boolean,
    isDownloadedTracksScreen: Boolean,
    isArtistProfileScreen: Boolean = false,
    isAlbumScreen: Boolean = false,
    hasArtistProfileError: Boolean = false
): Boolean = isTracksListVisible && (
    hasLoadedTracks ||
        isLoading ||
        isDownloadedTracksScreen ||
        isArtistProfileScreen ||
        isAlbumScreen ||
        hasArtistProfileError
)

@Composable
fun App() {
    // Инициализируем вьюмодель реактивного состояния приложения (на Android — общий headless-синглтон для Android Auto,
    // не привязанный к ViewModelStore конкретной Activity, чтобы его scope не отменялся при пересоздании/закрытии Activity)
    val sharedViewModel = remember { obtainSharedSearchViewModel() }
    val searchViewModel: SearchViewModel = sharedViewModel ?: viewModel { SearchViewModel() }

    // 🔄 Фоновая проверка новой версии (ошибки сети игнорируются)
    val updateManager = remember { io.github.audiz.update.UpdateManager() }
    LaunchedEffect(Unit) { updateManager.checkForUpdates() }

    // 🔗 Обработка входящих Deep Link ссылок
    LaunchedEffect(Unit) {
        DeepLinkHandler.pendingTrackId.collect { trackId ->
            if (trackId != null) {
                DeepLinkHandler.consumeTrackId()
                searchViewModel.playTrackByExternalId(trackId)
            }
        }
    }
    
    val isDarkTheme = when (searchViewModel.appTheme.trim().lowercase()) {
        "light" -> false
        "dark" -> true
        else -> androidx.compose.foundation.isSystemInDarkTheme() // fallback to system
    }
    
    val selectedAccent = remember(searchViewModel.accentColor) {
        AppAccentColor.fromKey(searchViewModel.accentColor)
    }

    val colors = remember(isDarkTheme, selectedAccent) {
        buildAppColorScheme(isDarkTheme, selectedAccent)
    }
    val accentPalette = remember(isDarkTheme, selectedAccent) {
        buildLiquidAccentPalette(isDarkTheme, selectedAccent)
    }

    val isDejaVu = searchViewModel.appDesignStyle == AppDesignStyle.DEJA_VU

    // 🎨 Настройка белого/темного текста системного статус-бара
    val themeDarkIcons = !isDarkTheme && !isDejaVu
    var playerStatusIcons by remember { mutableStateOf<Boolean?>(null) }
    io.github.audiz.ui.SetStatusBarDarkContent(
        darkContent = playerStatusIcons ?: themeDarkIcons,
        darkNavigation = themeDarkIcons
    )

    MaterialTheme(colorScheme = colors) {
        val screenBgColor = if (isDejaVu) DejaVuColors.ChassisDeep else MaterialTheme.colorScheme.background
        val hazeState = remember { HazeState() }
        var selectedTrackForSourceDialog by remember { mutableStateOf<FullTrackInfo?>(null) }
        val trackForSourceDialog = searchViewModel.requestedTrackSourceDialog ?: selectedTrackForSourceDialog
        val inkLimits = io.github.audiz.ui.rememberInkLimits()
        val displayDecor = inkLimits.frameRate(searchViewModel.inkFrameRate) == io.github.audiz.ui.InkFrameRate.DISPLAY
        var settingsExpanded by rememberSaveable { mutableStateOf(false) }
        val playerObscured = settingsExpanded || !inkLimits.visible
        CompositionLocalProvider(
            LocalBackdropObscured provides playerObscured,
            io.github.audiz.ui.LocalInkLimits provides inkLimits,
            io.github.audiz.ui.LocalDisplayDecor provides displayDecor,
            LocalHazeState provides hazeState,
            LocalAppDesignStyle provides searchViewModel.appDesignStyle,
            LocalLiquidAccentPalette provides accentPalette,
            io.github.audiz.ai.LocalAiLabelingManager provides searchViewModel.aiLabelingManager,
            io.github.audiz.censor.LocalTrackSourceManager provides searchViewModel.trackSourceOverrideManager,
            io.github.audiz.censor.LocalOnSelectTrackSource provides { track -> selectedTrackForSourceDialog = track }
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = screenBgColor
            ) {


            // Навигация: если список загруженных треков активен и (не пуст, грузится или открыт экран скачанных треков) — переключаемся на Экран Б
            val showTracksScreen = shouldShowTracksScreen(
                isTracksListVisible = searchViewModel.isTracksListVisible,
                hasLoadedTracks = searchViewModel.loadedTracks.isNotEmpty(),
                isLoading = searchViewModel.isLoading,
                isDownloadedTracksScreen = searchViewModel.isDownloadedTracksScreen,
                isArtistProfileScreen = searchViewModel.trackListCoordinator.isArtistProfileScreen,
                isAlbumScreen = searchViewModel.trackListCoordinator.currentAlbumDetails != null,
                hasArtistProfileError = searchViewModel.trackListCoordinator.artistProfileError != null
            )
            var isMobilePlayerExpanded by remember {
                mutableStateOf(loadAppConfig(AppConfigKeys.MOBILE_PLAYER_EXPANDED) == "true")
            }
            var isDraggingSheet by remember { mutableStateOf(false) }
            var totalDragOffsetPx by remember { mutableFloatStateOf(0f) }
            var directionalDragPx by remember { mutableFloatStateOf(0f) }
            var pendingInitialVelocityY by remember { mutableFloatStateOf(0f) }
            var dragAnimationSeq by remember { mutableIntStateOf(0) }
            var hasReachedExpandedTop by remember { mutableStateOf(isMobilePlayerExpanded) }
            var currentCollapsedY by remember { mutableFloatStateOf(0f) }
            var currentScreenHeightPx by remember { mutableFloatStateOf(0f) }
            var snapSheetHandler by remember { mutableStateOf<((Float) -> Unit)?>(null) }

            fun updateMobilePlayerExpanded(expanded: Boolean) {
                isMobilePlayerExpanded = expanded
                isDraggingSheet = false
                totalDragOffsetPx = 0f
                directionalDragPx = 0f
                dragAnimationSeq++
                saveAppConfig(AppConfigKeys.MOBILE_PLAYER_EXPANDED, expanded.toString())
            }

            fun finishDragExpand(velocityY: Float) {
                val expandThresholdPx = (currentCollapsedY * 0.16f).coerceAtLeast(180f)
                val collapseThresholdPx = (currentCollapsedY * 0.20f).coerceAtLeast(200f)
                val clampedVel = velocityY.coerceIn(-9000f, 9000f)
                pendingInitialVelocityY = clampedVel
                isDraggingSheet = false
                if (!isMobilePlayerExpanded && (clampedVel <= -550f || directionalDragPx <= -90f || totalDragOffsetPx <= -expandThresholdPx)) {
                    updateMobilePlayerExpanded(true)
                } else if (isMobilePlayerExpanded && (clampedVel >= 550f || directionalDragPx >= 90f || totalDragOffsetPx >= collapseThresholdPx)) {
                    updateMobilePlayerExpanded(false)
                } else {
                    totalDragOffsetPx = 0f
                    directionalDragPx = 0f
                    dragAnimationSeq++
                }
            }

            var showEqualizerDialog by rememberSaveable { mutableStateOf(false) }
            var equalizerInitialTab by rememberSaveable { mutableStateOf(0) }
            var showPlaylistsDialog by remember { mutableStateOf(false) }
            fun updateShowPlaylistsDialog(show: Boolean) {
                showPlaylistsDialog = show
            }
            var showYamSyncDialog by remember { mutableStateOf(false) }
            val playbackToken = searchViewModel.currentAccessToken
            var showPlaybackDevices by remember(playbackToken) { mutableStateOf(false) }
            val playbackDevicesVisible = showPlaybackDevices && inkLimits.visible
            var showWaveThemesDialog by remember { mutableStateOf(false) }
            var showSleepTimerDialog by remember { mutableStateOf(false) }

            // 🔗 Обработка глубоких ссылок синхронизации YamSync (сканирование QR-кода камерой)
            LaunchedEffect(Unit) {
                DeepLinkHandler.pendingYamSyncUri.collect { uri ->
                    if (uri != null) {
                        DeepLinkHandler.consumeYamSyncUri()
                        searchViewModel.yamSyncManager.connectToPeer(uri)
                        showYamSyncDialog = true
                    }
                }
            }
            var trackForPlaylistDialog by remember { mutableStateOf<FullTrackInfo?>(null) }
            var showLogsDialog by remember { mutableStateOf(false) }
            var trackToDelete by remember { mutableStateOf<TrackDeleteConfirmInfo?>(null) }
            var playerConfirmDialog by remember { mutableStateOf<PlayerConfirmDialogState?>(null) }
            var statusToastMessage by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                searchViewModel.messages.collect { msg ->
                    statusToastMessage = msg
                }
            }
            LaunchedEffect(statusToastMessage) {
                if (statusToastMessage != null) {
                    delay(2500.milliseconds)
                    statusToastMessage = null
                }
            }
            val eqState by EqualizerEngine.state.collectAsState()
            val isMobileUi = searchViewModel.isMobileUi
            val isAnyDialogOverlayOpen = settingsExpanded ||
                showEqualizerDialog ||
                showPlaylistsDialog ||
                showYamSyncDialog ||
                showWaveThemesDialog ||
                playbackDevicesVisible ||
                showLogsDialog ||
                trackForPlaylistDialog != null ||
                trackForSourceDialog != null ||
                showSleepTimerDialog ||
                statusToastMessage != null ||
                playerConfirmDialog != null ||
                trackToDelete != null ||
                searchViewModel.pendingArtistPicker != null ||
                (!isMobileUi && searchViewModel.isLyricsVisible)
            var playlistsDialogTab by rememberSaveable { mutableIntStateOf(0) }
            val playlistsTabSaveableHolder = rememberSaveableStateHolder()
            val playlistsFolderScrollPositions = remember { mutableStateMapOf<String, Pair<Int, Int>>() }
            val homeSaveableStateHolder = rememberSaveableStateHolder()
            val dejaVuPlayerStateHolder = rememberSaveableStateHolder()
            val tracksSaveableStateHolder = rememberSaveableStateHolder()
            LaunchedEffect(searchViewModel.retiredTrackListKeysVersion) {
                searchViewModel.consumeRetiredTrackListKeys().forEach { retiredKey ->
                    tracksSaveableStateHolder.removeState(retiredKey)
                }
            }

            val isFirstPage = !showTracksScreen
            val currentWave = searchViewModel.playerWaveTrack
            val hasTrackCandidate = searchViewModel.playerTrackId != null || currentWave != null || searchViewModel.plannedNextTrack != null
            val isWaveActiveOrPreloaded = searchViewModel.isWaveMode || (isFirstPage && searchViewModel.playerTrackId == null && currentWave != null)

            val displayTitle = when {
                searchViewModel.playerTrackTitle.isNotEmpty() -> searchViewModel.playerTrackTitle
                isFirstPage && currentWave != null -> currentWave.title
                else -> "Выберите трек"
            }

            val displayArtist = when {
                searchViewModel.playerArtistName.isNotEmpty() -> searchViewModel.playerArtistName
                isFirstPage && currentWave != null -> currentWave.artists.joinToString { it.name }
                else -> ""
            }

            val currentOrigin by remember(searchViewModel) {
                derivedStateOf { searchViewModel.currentTrackOrigin }
            }
            val isLocalFile = currentOrigin == TrackOrigin.LOCAL_FILE
            val isLocalSubstituted by remember(searchViewModel) {
                derivedStateOf { searchViewModel.isCurrentTrackLocalSubstituted }
            }
            val isCurrentTrackDownloaded = remember(
                currentOrigin,
                displayArtist,
                displayTitle,
                searchViewModel.isCurrentTrackSavedToDisk,
                searchViewModel.downloadVersion
            ) {
                currentOrigin == TrackOrigin.YANDEX_DOWNLOADED ||
                    searchViewModel.isCurrentTrackSavedToDisk ||
                    (currentOrigin != TrackOrigin.LOCAL_FILE && displayTitle.isNotBlank() && searchViewModel.isTrackDownloaded(displayArtist, displayTitle))
            }
            val isCurrentTrackDownloadedOrLocal = isLocalFile || isLocalSubstituted || isCurrentTrackDownloaded

            val isCurrentTrackLiked by remember(searchViewModel) {
                derivedStateOf { searchViewModel.isCurrentTrackLiked }
            }
            val isCurrentTrackDisliked by remember(searchViewModel) {
                derivedStateOf { if (currentOrigin == TrackOrigin.LOCAL_FILE) false else searchViewModel.isCurrentTrackDisliked }
            }
            val resolvedCoverUri by remember(searchViewModel, isWaveActiveOrPreloaded, currentWave?.coverUri) {
                derivedStateOf {
                    searchViewModel.playerCoverUri ?: if (isWaveActiveOrPreloaded) currentWave?.coverUri else null
                }
            }

            val currentTrackKey = searchViewModel.playerTrackId ?: currentWave?.id ?: "$displayArtist::$displayTitle"
            val playlistsVersion = searchViewModel.playlistsVersion
            val isCurrentTrackInPlaylist = remember(currentTrackKey, playlistsVersion) {
                searchViewModel.isCurrentTrackInPlaylist
            }
            val currentTrackPlaylistsCount = remember(currentTrackKey, playlistsVersion) {
                searchViewModel.currentTrackPlaylistsCount
            }

            val currentTrackInfo = searchViewModel.getCurrentPlayingTrackInfo() ?: currentWave
            val activeTrackIdForAi = currentTrackInfo?.resolvedYandexTrackId()
                ?: searchViewModel.playerTrackId
                ?: currentWave?.id
            val activeArtistIdsForAi = remember(currentTrackInfo, currentWave) {
                (currentTrackInfo?.artists?.map { it.id }?.takeIf { it.any { id -> id > 0L } }
                    ?: currentWave?.artists?.map { it.id }
                    ?: emptyList())
            }

            // Stop observing playback ticks behind opaque settings or a hidden window.
            // On reveal all progress indicators read the current position immediately.
            val hiddenPositionMs = if (playerObscured) {
                remember(searchViewModel) { searchViewModel.playerPositionMs }
            } else null
            val uiPosition = { hiddenPositionMs ?: searchViewModel.playerPositionMs }

            val localPlayerState = PlayerBarState(
                trackTitle = displayTitle,
                artistName = if (displayArtist.isBlank() && searchViewModel.playerTrackId != null) {
                    "Неизвестный исполнитель"
                } else displayArtist,
                trackId = activeTrackIdForAi,
                artistIds = activeArtistIdsForAi,
                isPlaying = searchViewModel.playerIsPlaying,
                isPaused = searchViewModel.playerIsPaused,
                currentPositionMs = if (isMobileUi) 0L else uiPosition(),
                durationMs = searchViewModel.playerDurationMs,
                bitrate = searchViewModel.playerBitrate,
                audioFormat = searchViewModel.playerAudioFormat,
                sampleRateHz = searchViewModel.playerSampleRateHz,
                channelCount = searchViewModel.playerChannelCount,
                volume = searchViewModel.playerVolume,
                isShuffle = searchViewModel.isShuffleEnabled,
                repeatMode = searchViewModel.playerRepeatMode,
                trackOrigin = currentOrigin,
                isNextLoading = searchViewModel.isNextTrackLoading,
                isPrevLoading = searchViewModel.isPrevTrackLoading,
                isPlayLoading = searchViewModel.isPlayTrackLoading,
                isRecordToDisk = if (isLocalFile || isLocalSubstituted) true else searchViewModel.isCurrentTrackSavedToDisk,
                isSavingToDisk = if (isLocalFile) false else searchViewModel.isCurrentTrackSavingToDisk,
                isSharing = searchViewModel.isSharingTrack,
                isFavorite = isCurrentTrackLiked,
                isDisliked = isCurrentTrackDisliked,
                isInPlaylist = isCurrentTrackInPlaylist,
                playlistCount = currentTrackPlaylistsCount,
                isConfigActive = settingsExpanded,
                isEqualizerActive = eqState.isEnabled,
                hasTrackCandidate = hasTrackCandidate,
                isWave = isWaveActiveOrPreloaded,
                waveTitle = if (isWaveActiveOrPreloaded) {
                    searchViewModel.currentWaveTitle?.takeIf { it.isNotBlank() && !it.equals("Моя Волна", ignoreCase = true) }
                } else null,
                playlistTitle = if (!isWaveActiveOrPreloaded) searchViewModel.activePlaylistTitle else null,
                coverUri = resolvedCoverUri,
                isMobile = isMobileUi,
                isQueueOpen = showTracksScreen,
                isDownloadedOrLocal = isCurrentTrackDownloadedOrLocal,
                designStyle = searchViewModel.appDesignStyle,
                lastTrackChange = searchViewModel.lastTrackChange,
                playerSnow = searchViewModel.playerSnow,
                inkFrameRate = searchViewModel.inkFrameRate,
                inkQuality = searchViewModel.inkQuality,
                playerBackgroundStyle = searchViewModel.playerBackgroundStyle,
                isLyricsVisible = searchViewModel.isLyricsVisible,
                lyrics = searchViewModel.currentLyrics,
                isLyricsLoading = searchViewModel.isLyricsLoading,
                lyricsError = searchViewModel.lyricsError,
                isSleepTimerActive = searchViewModel.sleepTimerState.isActive,
                sleepTimerRemainingSeconds = searchViewModel.sleepTimerState.remainingSeconds,
                sleepTimerWaitingForTrackEnd = searchViewModel.sleepTimerState.waitingForTrackEnd,
                activeLocalMatch = searchViewModel.currentLocalMatch,
                isLocalSubstituted = isLocalSubstituted
            )

            val localPlayerActions = PlayerBarActions(
                onVolumeChange = { searchViewModel.changeVolume(it) },
                onPlayPause = { searchViewModel.togglePlayPause() },
                onStop = { searchViewModel.stopPlayback() },
                onSeek = { searchViewModel.seekPlayer(it) },
                onToggleShuffle = { searchViewModel.toggleShuffle() },
                onToggleRepeat = { searchViewModel.toggleRepeatMode() },
                onNext = { searchViewModel.playNextTrack() },
                onPrev = { searchViewModel.playPrevTrack() },
                onSwipePrev = { searchViewModel.playPrevTrack(allowRestartCurrent = false) },
                onConfigClick = { settingsExpanded = !settingsExpanded },
                onToggleRecordToDisk = {
                    if (!hasTrackCandidate) return@PlayerBarActions
                    val activeTrack = searchViewModel.getCurrentPlayingTrackInfo() ?: currentWave
                    if (isLocalFile) {
                        val targetTrack = activeTrack ?: searchViewModel.currentPlayingFilePath?.let { path ->
                            FullTrackInfo(
                                id = "local:$path",
                                realId = "local:$path",
                                title = displayTitle,
                                artists = if (displayArtist.isNotBlank()) listOf(FullArtistInfo(id = 0L, name = displayArtist)) else emptyList()
                            )
                        }
                        if (targetTrack != null) {
                            playerConfirmDialog = PlayerConfirmDialogState.PermanentDeleteLocalFile(targetTrack)
                        }
                    } else {
                        searchViewModel.toggleCurrentTrackSaveOrDelete()
                    }
                },
                onShareTrack = { searchViewModel.shareCurrentTrack() },
                onAddToPlaylist = {
                    val track = searchViewModel.getCurrentPlayingTrackInfo()
                        ?: currentWave
                        ?: searchViewModel.plannedNextTrack
                    if (track != null) {
                        trackForPlaylistDialog = track
                    }
                },
                onToggleFavorite = {
                    if (!hasTrackCandidate) return@PlayerBarActions
                    val activeTrack = searchViewModel.getCurrentPlayingTrackInfo() ?: currentWave
                    if (isLocalFile) {
                        if (activeTrack != null) {
                            searchViewModel.toggleLocalFileLike(activeTrack)
                        }
                    } else {
                        val yandexId = activeTrack?.resolvedYandexTrackId() ?: searchViewModel.playerTrackId ?: currentWave?.id
                        if (yandexId != null) {
                            val albumId = searchViewModel.playerAlbumId
                                ?: activeTrack?.albums?.firstOrNull()?.id
                                ?: currentWave?.albums?.firstOrNull()?.id
                            if (searchViewModel.isCurrentTrackLiked) {
                                if (isCurrentTrackDownloaded) {
                                    playerConfirmDialog = PlayerConfirmDialogState.UnlikeDownloadedTrack(
                                        trackId = yandexId,
                                        albumId = albumId,
                                        title = displayTitle,
                                        artist = displayArtist
                                    )
                                } else {
                                    searchViewModel.unlikeYandexTrack(
                                        trackId = yandexId,
                                        albumId = albumId,
                                        title = displayTitle,
                                        artist = displayArtist,
                                        deleteDownloadedFile = false
                                    )
                                }
                            } else {
                                searchViewModel.likeYandexTrack(
                                    trackId = yandexId,
                                    albumId = albumId,
                                    title = displayTitle,
                                    artist = displayArtist,
                                    coverUri = localPlayerState.coverUri
                                )
                            }
                        }
                    }
                },
                onToggleDislike = if (isLocalFile) null else {
                    {
                        if (!hasTrackCandidate) return@PlayerBarActions
                        val activeTrack = searchViewModel.getCurrentPlayingTrackInfo() ?: currentWave
                        val yandexId = activeTrack?.resolvedYandexTrackId() ?: searchViewModel.playerTrackId ?: currentWave?.id
                        if (yandexId != null) {
                            val albumId = searchViewModel.playerAlbumId
                                ?: activeTrack?.albums?.firstOrNull()?.id
                                ?: currentWave?.albums?.firstOrNull()?.id
                            if (searchViewModel.isCurrentTrackDisliked) {
                                playerConfirmDialog = PlayerConfirmDialogState.UndislikeTrack(
                                    trackId = yandexId,
                                    albumId = albumId,
                                    title = displayTitle
                                )
                            } else if (searchViewModel.isCurrentTrackLiked) {
                                playerConfirmDialog = PlayerConfirmDialogState.DislikeLikedTrack(
                                    trackId = yandexId,
                                    albumId = albumId,
                                    title = displayTitle,
                                    artist = displayArtist,
                                    isDownloaded = isCurrentTrackDownloaded
                                )
                            } else {
                                playerConfirmDialog = PlayerConfirmDialogState.DislikeUnlikedTrack(
                                    trackId = yandexId,
                                    albumId = albumId,
                                    title = displayTitle,
                                    artist = displayArtist
                                )
                            }
                        }
                    }
                },
                onOpenEqualizer = {
                    equalizerInitialTab = 0
                    showEqualizerDialog = true
                },
                onOpenQueue = if (searchViewModel.remoteSession != null || searchViewModel.loadedTracks.isNotEmpty() || (searchViewModel.isWaveMode && searchViewModel.waveTracks.isNotEmpty())) {
                    {
                        if (isMobileUi) {
                            searchViewModel.openQueueView(TracksListOrigin.MOBILE_PLAYER)
                            updateMobilePlayerExpanded(false)
                        } else {
                            searchViewModel.toggleQueueView()
                        }
                    }
                } else null,
                onExpandMobilePlayer = {
                    pendingInitialVelocityY = 0f
                    updateMobilePlayerExpanded(true)
                },
                onDragExpandMobilePlayer = { deltaY ->
                    hasReachedExpandedTop = false
                    snapSheetHandler?.invoke(deltaY)
                },
                onDragExpandEnd = { finishDragExpand(0f) },
                onDragExpandEndWithVelocity = { velocityY -> finishDragExpand(velocityY) },
                onResetWave = { searchViewModel.resetToDefaultWave() },
                onOpenWaveThemes = { showWaveThemesDialog = true },
                onOpenArtist = {
                    if (hasTrackCandidate) {
                        searchViewModel.openCurrentTrackArtist(
                            origin = if (isMobileUi) TracksListOrigin.MOBILE_PLAYER else TracksListOrigin.HOME,
                            onOpened = {
                                if (isMobileUi) updateMobilePlayerExpanded(false)
                            }
                        )
                    }
                },
                onOpenAlbum = {
                    if (hasTrackCandidate) {
                        searchViewModel.openCurrentTrackAlbum(
                            origin = if (isMobileUi) TracksListOrigin.MOBILE_PLAYER else TracksListOrigin.HOME,
                            onOpened = {
                                if (isMobileUi) updateMobilePlayerExpanded(false)
                            }
                        )
                    }
                },
                onToggleLyrics = { searchViewModel.toggleLyrics() },
                onRetryLyrics = { searchViewModel.retryLoadLyrics() },
                onOpenSleepTimer = { showSleepTimerDialog = true },
                onSelectTrackSource = if (!hasTrackCandidate || isLocalFile) null else {
                    {
                        val targetTrack = searchViewModel.getCurrentPlayingTrackInfo()
                            ?: currentWave
                            ?: searchViewModel.plannedNextTrack
                            ?: searchViewModel.playerTrackId?.let { tid ->
                                FullTrackInfo(
                                    id = tid,
                                    realId = tid,
                                    title = displayTitle,
                                    artists = if (displayArtist.isNotBlank()) listOf(FullArtistInfo(id = 0L, name = displayArtist)) else emptyList(),
                                    coverUri = resolvedCoverUri
                                )
                            }
                        if (targetTrack != null) {
                            selectedTrackForSourceDialog = targetTrack
                        }
                    }
                },
                livePositionProvider = { searchViewModel.getLivePlaybackPositionMs() },
                positionStateProvider = uiPosition
            )
            val (playerBarState, playerBarActions) = io.github.audiz.ui.tvPlayer(
                searchViewModel, inkLimits.visible, playbackToken,
                localPlayerState, localPlayerActions,
                onDevices = { showPlaybackDevices = true }
            ) { trackForPlaylistDialog = it }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val density = androidx.compose.ui.platform.LocalDensity.current
                val screenHeightPx = constraints.maxHeight.toFloat()
                currentScreenHeightPx = screenHeightPx

                // 📐 Адаптивные процентные отступы от высоты экрана (1.0% сверху и снизу для изоляции от статус-бара и закруглений экрана)
                val topPercentDp = with(density) { (screenHeightPx * 0.010f).toDp() }
                val bottomPercentDp = with(density) { (screenHeightPx * 0.010f).toDp() }

                val systemStatusTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val systemNavBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

                val totalTopMargin = systemStatusTopDp + topPercentDp + 8.dp
                val totalBottomMargin = if (isMobileUi) systemNavBottomDp + bottomPercentDp + 8.dp else 16.dp

                val miniIslandHeightDp = if (isDejaVu) 64.dp else 68.5.dp
                val miniIslandBottomMarginDp = totalBottomMargin + (if (isDejaVu) 0.dp else 8.dp)
                val miniPlayerAreaHeightDp = if (isMobileUi) {
                    miniIslandHeightDp + miniIslandBottomMarginDp
                } else {
                    68.dp + totalBottomMargin
                }
                val miniPlayerHeightPx = with(density) { miniPlayerAreaHeightDp.toPx() }
                val collapsedY = (screenHeightPx - miniPlayerHeightPx).coerceAtLeast(0f)
                currentCollapsedY = collapsedY

                val sheetAnimatableY = remember {
                    androidx.compose.animation.core.Animatable(if (isMobilePlayerExpanded) 0f else collapsedY)
                }
                val sheetDragScope = rememberCoroutineScope()
                DisposableEffect(sheetAnimatableY) {
                    snapSheetHandler = { deltaY ->
                        val base = if (isMobilePlayerExpanded) 0f else currentCollapsedY
                        if (!isDraggingSheet) {
                            totalDragOffsetPx = (sheetAnimatableY.value - base) + deltaY
                            directionalDragPx = deltaY
                            isDraggingSheet = true
                        } else {
                            totalDragOffsetPx += deltaY
                            if (deltaY < 0f) {
                                if (directionalDragPx > 0f) directionalDragPx = 0f
                                directionalDragPx += deltaY
                            } else if (deltaY > 0f) {
                                if (directionalDragPx < 0f) directionalDragPx = 0f
                                directionalDragPx += deltaY
                            }
                        }
                        val maxY = currentCollapsedY.coerceAtLeast(0f)
                        val nextY = (base + totalDragOffsetPx).coerceIn(0f, maxY)
                        totalDragOffsetPx = nextY - base
                        sheetDragScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            sheetAnimatableY.snapTo(nextY)
                        }
                    }
                    onDispose {
                        snapSheetHandler = null
                    }
                }

                LaunchedEffect(isDraggingSheet, isMobilePlayerExpanded, dragAnimationSeq, collapsedY) {
                    if (!isDraggingSheet) {
                        val targetY = if (isMobilePlayerExpanded) 0f else collapsedY
                        if (!isMobilePlayerExpanded) {
                            hasReachedExpandedTop = false
                        }
                        val launchVelocity = pendingInitialVelocityY
                        pendingInitialVelocityY = 0f

                        if (kotlin.math.abs(sheetAnimatableY.value - targetY) < 0.5f && kotlin.math.abs(launchVelocity) < 10f) {
                            sheetAnimatableY.snapTo(targetY)
                        } else {
                            sheetAnimatableY.animateTo(
                                targetValue = targetY,
                                initialVelocity = launchVelocity,
                                animationSpec = androidx.compose.animation.core.spring(
                                    dampingRatio = if (isMobilePlayerExpanded) 0.76f else 0.88f,
                                    stiffness = if (isMobilePlayerExpanded) 440f else 560f
                                )
                            ) {
                                if (isMobilePlayerExpanded && !hasReachedExpandedTop && value <= 0.5f) {
                                    hasReachedExpandedTop = true
                                }
                            }
                        }
                        if (isMobilePlayerExpanded) {
                            hasReachedExpandedTop = true
                        }
                    }
                }

                val isSheetActive by remember(isMobileUi) {
                    derivedStateOf {
                        isMobileUi && (isMobilePlayerExpanded || isDraggingSheet || sheetAnimatableY.value < currentCollapsedY - 1f)
                    }
                }
                val liquidMorphProgressProvider = remember(isMobileUi) {
                    {
                        if (isMobileUi && isSheetActive) {
                            if (hasReachedExpandedTop && isMobilePlayerExpanded && !isDraggingSheet) {
                                1f
                            } else {
                                val cy = currentCollapsedY.coerceAtLeast(1f)
                                ((cy - sheetAnimatableY.value) / cy).coerceIn(0f, 1f)
                            }
                        } else 0f
                    }
                }
                val liquidExpandBounceRatioProvider = remember(isMobileUi) {
                    {
                        if (isMobileUi && hasReachedExpandedTop && isMobilePlayerExpanded && !isDraggingSheet) {
                            val cy = currentCollapsedY.coerceAtLeast(1f)
                            (sheetAnimatableY.value / cy).coerceIn(-0.22f, 0.08f)
                        } else 0f
                    }
                }

            val homeHazeState = remember { HazeState() }
            val tracksHazeState = remember { HazeState() }
            val fullPlayerHazeState = remember { HazeState() }
            var bottomOverlayHeightPx by remember { mutableIntStateOf(0) }
            val fallbackBottomOverlayDp = miniPlayerAreaHeightDp + (if (playerBarState.isWave || playerBarState.isTv) 36.dp else 0.dp)
            val measuredBottomOverlayDp = if (bottomOverlayHeightPx > 0) {
                with(density) { bottomOverlayHeightPx.toDp() }
            } else fallbackBottomOverlayDp
            val floatingBottomContentPadding = measuredBottomOverlayDp + 14.dp
            val dejaVuCollapsedTravelPx = (screenHeightPx - bottomOverlayHeightPx)
                .coerceAtLeast(0f)
                .takeIf { bottomOverlayHeightPx > 0 } ?: collapsedY

            val hasParentTrackList = searchViewModel.hasParentTrackList
            val isBackGoingToFolderBrowser = !hasParentTrackList && searchViewModel.tracksListOrigin == TracksListOrigin.FOLDER_BROWSER && searchViewModel.activeBrowsedFolderSource != null
            val isBackGoingToMobilePlayer = !hasParentTrackList && isMobileUi && searchViewModel.tracksListOrigin == TracksListOrigin.MOBILE_PLAYER
            val isBackGoingToScreenA = !hasParentTrackList && !isBackGoingToMobilePlayer

            val tracksHomeClick: (() -> Unit)? = if (hasParentTrackList || isBackGoingToFolderBrowser || isBackGoingToMobilePlayer || searchViewModel.tracksListOrigin == TracksListOrigin.SEARCH) {
                {
                    searchViewModel.clearSearch()
                    searchViewModel.closeArtistTracks(forceCloseToRoot = true)
                }
            } else null

            val tracksBackClick: () -> Unit = {
                if (isBackGoingToFolderBrowser) {
                    val targetSource = searchViewModel.activeBrowsedFolderSource
                    val targetPath = searchViewModel.activeBrowsedFolderPath
                    searchViewModel.closeArtistTracks()
                    searchViewModel.activeBrowsedFolderSource = targetSource
                    searchViewModel.activeBrowsedFolderPath = targetPath
                    updateShowPlaylistsDialog(true)
                } else if (isBackGoingToMobilePlayer) {
                    if (searchViewModel.trackListCoordinator.isTvQueue) {
                        searchViewModel.closeArtistTracks()
                    } else {
                        searchViewModel.isTracksListVisible = false
                        searchViewModel.tracksListOrigin = TracksListOrigin.HOME
                    }
                    updateMobilePlayerExpanded(true)
                } else {
                    searchViewModel.closeArtistTracks()
                }
            }

            val currentTrackListKey = searchViewModel.currentTrackListKey
            val backExitScope = rememberCoroutineScope()
            var isBackGestureActive by remember(currentTrackListKey) { mutableStateOf(false) }
            var rawBackProgress by remember(currentTrackListKey) { mutableStateOf(0f) }
            var gestureFromLeft by remember(currentTrackListKey) { mutableStateOf(true) }
            var isBackExiting by remember(currentTrackListKey) { mutableStateOf(false) }
            val backExitProgress = remember(currentTrackListKey) { Animatable(0f) }

            LaunchedEffect(showTracksScreen) {
                if (!showTracksScreen) {
                    isBackGestureActive = false
                    isBackExiting = false
                    rawBackProgress = 0f
                    backExitProgress.snapTo(0f)
                }
            }

            val animatedBackProgress by key(currentTrackListKey) {
                animateFloatAsState(
                    targetValue = if (isBackGestureActive || isBackExiting) rawBackProgress else 0f,
                    animationSpec = if (isBackGestureActive || isBackExiting) {
                        snap()
                    } else {
                        spring(
                            dampingRatio = 0.85f,
                            stiffness = Spring.StiffnessMedium
                        )
                    }
                )
            }
            val activeBackProgress = if (showTracksScreen) animatedBackProgress else 0f
            val exitSlideProgress = if (showTracksScreen && isBackExiting) backExitProgress.value else 0f
            val revealProgress = (activeBackProgress + (1f - activeBackProgress) * exitSlideProgress).coerceIn(0f, 1f)
            val isShowingPreviousScreen = showTracksScreen && (isBackGestureActive || isBackExiting || activeBackProgress > 0.005f)
            val previousCoordinator = searchViewModel.previousTrackListCoordinator
            val previousCoordinatorKey = searchViewModel.previousTrackListKey

            // Shared Z-Axis вход при открытии нового экрана списка треков (не дублируется при возврате назад)
            var lastWasTracksShown by remember { mutableStateOf(false) }
            var lastPrevTracksKey by remember { mutableStateOf<Long?>(null) }
            val tracksEnterProgress = remember { Animatable(1f) }
            LaunchedEffect(showTracksScreen, currentTrackListKey, isDejaVu) {
                val isBackPopToParent = lastWasTracksShown && showTracksScreen && lastPrevTracksKey == currentTrackListKey
                lastWasTracksShown = showTracksScreen
                lastPrevTracksKey = previousCoordinatorKey
                if (!showTracksScreen || isDejaVu || isBackPopToParent) {
                    tracksEnterProgress.snapTo(1f)
                } else {
                    tracksEnterProgress.snapTo(0f)
                    tracksEnterProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween<Float>(
                            durationMillis = 240,
                            easing = FastOutSlowInEasing
                        )
                    )
                }
            }

            val isFullPlayerCovering by remember(isMobileUi) {
                derivedStateOf {
                    isMobileUi &&
                        isSheetActive &&
                        hasReachedExpandedTop &&
                        isMobilePlayerExpanded &&
                        !isDraggingSheet &&
                        sheetAnimatableY.value <= 1f
                }
            }

            val dejaVuPlayerTransition = remember(liquidMorphProgressProvider) {
                DejaVuPlayerTransition(liquidMorphProgressProvider)
            }
            CompositionLocalProvider(LocalBackdropObscured provides (playerObscured || isFullPlayerCovering)) {
            val renderBottomOverlay: @Composable (Modifier) -> Unit = { overlayModifier ->
                Column(
                    modifier = overlayModifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationY = (sheetAnimatableY.value - currentCollapsedY).coerceAtLeast(0f)
                        }
                        .padding(horizontal = if (isDejaVu && isMobileUi) 6.dp else if (isMobileUi) 14.dp else 16.dp)
                        .padding(bottom = totalBottomMargin + (if (isMobileUi && !isDejaVu) 8.dp else 0.dp))
                ) {
                    // 🌊 Надпись над плеером: Моя Волна (на десктопе сохраняем прежнее поведение, на мобильных название уже внутри мини-плеера)
                    if (!isMobileUi && (searchViewModel.isWaveMode || (isFirstPage && searchViewModel.playerTrackId == null))) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp, end = 4.dp, bottom = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Waves,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            val thematicWaveTitle = searchViewModel.currentWaveTitle?.takeIf {
                                it.isNotBlank() && !it.equals("Моя Волна", ignoreCase = true)
                            }
                            Text(
                                text = if (thematicWaveTitle != null) {
                                    "Моя Волна • $thematicWaveTitle"
                                } else {
                                    "Моя Волна"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (thematicWaveTitle != null) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = { searchViewModel.resetToDefaultWave() }
                                        )
                                        .pointerHoverIcon(PointerIcon.Hand),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Сбросить к персональной Волне",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }

                    CompositionLocalProvider(LocalDejaVuPlayerTransition provides dejaVuPlayerTransition) {
                        PlayerBar(
                            state = playerBarState,
                            actions = playerBarActions,
                            morphProgressProvider = liquidMorphProgressProvider,
                            collapsedTravelPx = if (isDejaVu) dejaVuCollapsedTravelPx else collapsedY
                        )
                    }
                }
            }

            val renderMainLayer: @Composable (Dp) -> Unit = { effectiveBottomContentPadding ->
                // 1. 📜 ОСНОВНОЙ КОНТЕНТ (Многослойный контейнер для поддержки Predictive Back)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .hazeSource(state = hazeState)
                        .background(screenBgColor)
                ) {
                    BackHandler(
                        enabled = !showTracksScreen &&
                            !isAnyDialogOverlayOpen &&
                            !isMobilePlayerExpanded &&
                            searchViewModel.searchResult != null
                    ) {
                        searchViewModel.clearSearch()
                    }

                    // ==================================================
                    // 👤 ЭКРАН А: ГЛАВНАЯ / ПОИСК (Сохраняется под плейлистом для предпросмотра при свайпе Назад)
                    // ==================================================
                    val screenAModifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (isShowingPreviousScreen && isBackGoingToScreenA) {
                                val s = 0.96f + 0.04f * revealProgress
                                scaleX = s
                                scaleY = s
                            }
                        }
                        .background(screenBgColor)
                        .then(
                            if (showTracksScreen && (!isShowingPreviousScreen || !isBackGoingToScreenA)) {
                                Modifier.clearAndSetSemantics { }
                            } else {
                                Modifier
                            }
                        )

                    Box(modifier = screenAModifier) {
                        val renderScreenAContent: @Composable (Dp) -> Unit = { contentTopPadding ->
                            Column(modifier = Modifier.fillMaxSize()) {
                                val hasErrorBanner = searchViewModel.errorMessage != null

                                // Вывод лога ошибки на экран в случае сбоя сети (всегда ПОД строкой поиска, не сдвигая HomeHub на y=0)
                                searchViewModel.errorMessage?.let { error ->
                                    val displayText = if (error.startsWith("⚠️")) error else "⚠️ Ошибка: $error"
                                    val isMissingFilesError = error.contains("YamSync", ignoreCase = true) ||
                                        error.contains("не найдены на устройстве", ignoreCase = true) ||
                                        error.contains("не скачаны", ignoreCase = true)
                                    val errorBody: @Composable () -> Unit = {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                Text(
                                                    text = displayText,
                                                    color = MaterialTheme.colorScheme.error,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    modifier = Modifier.weight(1f).clickable { showLogsDialog = true }
                                                )
                                                IconButton(
                                                    onClick = { searchViewModel.errorMessage = null },
                                                    modifier = Modifier.size(24.dp).padding(start = 4.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Close,
                                                        contentDescription = "Закрыть",
                                                        modifier = Modifier.size(16.dp),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "📋 Нажмите на текст, чтобы открыть логи",
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.clickable { showLogsDialog = true }
                                                )
                                                if (isMissingFilesError) {
                                                    TextButton(
                                                        onClick = {
                                                            searchViewModel.errorMessage = null
                                                            showYamSyncDialog = true
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                        modifier = Modifier.height(28.dp)
                                                    ) {
                                                        Text("🔄 Открыть YamSync", fontSize = 11.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (isDejaVu) {
                                        WinampPanel(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = contentTopPadding),
                                            bevelWidth = 1.5.dp
                                        ) {
                                            errorBody()
                                        }
                                    } else {
                                        GlassBox(
                                            shape = RoundedCornerShape(16.dp),
                                            style = GlassStyle.ULTRA_THIN,
                                            tintColor = MaterialTheme.colorScheme.error,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = contentTopPadding)
                                        ) {
                                            errorBody()
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                }

                                val isHomeVisible = searchViewModel.searchResult == null && !searchViewModel.isLoading
                                var cachedSearchResult by remember { mutableStateOf<YandexMusicResponse?>(null) }
                                if (searchViewModel.searchResult != null) {
                                    cachedSearchResult = searchViewModel.searchResult
                                }
                                val searchTransitionState = remember { MutableTransitionState(searchViewModel.searchResult != null) }
                                searchTransitionState.targetState = searchViewModel.searchResult != null
                                LaunchedEffect(searchTransitionState.isIdle, searchTransitionState.currentState) {
                                    if (searchTransitionState.isIdle && !searchTransitionState.currentState) {
                                        cachedSearchResult = null
                                    }
                                }

                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    // 🏠 МУЗЫКАЛЬНЫЙ ХАБ (Скрывается при активном поиске, позиция скролла сохраняется в SaveableStateHolder)
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = isHomeVisible,
                                        enter = if (isDejaVu) EnterTransition.None else sharedAxisZEnter(forward = false),
                                        exit = if (isDejaVu) ExitTransition.None else sharedAxisZExit(forward = true)
                                    ) {
                                        homeSaveableStateHolder.SaveableStateProvider("home_hub") {
                                            val availableUpdate = updateManager.availableUpdate
                                            if (availableUpdate != null) {
                                                Column(modifier = Modifier.fillMaxSize()) {
                                                    io.github.audiz.ui.UpdateBanner(
                                                        update = availableUpdate,
                                                        onDismiss = { updateManager.dismiss() },
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(top = if (!hasErrorBanner) contentTopPadding else 0.dp)
                                                    )
                                                    Spacer(modifier = Modifier.height(12.dp))
                                                    HomeHub(
                                                        viewModel = searchViewModel,
                                                        onOpenMediaLibrary = {
                                                            searchViewModel.resetBrowsedFolder()
                                                            updateShowPlaylistsDialog(true)
                                                        },
                                                        onOpenDevices = { showYamSyncDialog = true },
                                                        topPadding = 0.dp,
                                                        bottomPadding = effectiveBottomContentPadding,
                                                        modifier = Modifier.fillMaxWidth().weight(1f)
                                                    )
                                                }
                                            } else {
                                                HomeHub(
                                                    viewModel = searchViewModel,
                                                    onOpenMediaLibrary = {
                                                        searchViewModel.resetBrowsedFolder()
                                                        updateShowPlaylistsDialog(true)
                                                    },
                                                    onOpenDevices = { showYamSyncDialog = true },
                                                    topPadding = if (!hasErrorBanner) contentTopPadding else 0.dp,
                                                    bottomPadding = effectiveBottomContentPadding,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }
                                    }

                                    // Сетка результатов поиска
                                    androidx.compose.animation.AnimatedVisibility(
                                        visibleState = searchTransitionState,
                                        enter = if (isDejaVu) EnterTransition.None else sharedAxisZEnter(forward = true),
                                        exit = if (isDejaVu) ExitTransition.None else sharedAxisZExit(forward = false)
                                    ) {
                                        val response = searchViewModel.searchResult ?: cachedSearchResult
                                        if (response != null) {
                                            SearchResultsList(
                                                result = response,
                                                searchSessionId = searchViewModel.searchSessionId,
                                                onArtistClick = { artistId ->
                                                    val artistName = response.result?.results?.firstOrNull { it.artist?.id == artistId }?.artist?.name
                                                    searchViewModel.loadArtistProfile(artistId, artistName)
                                                },
                                                onPlaylistClick = { playlist ->
                                                    searchViewModel.loadPlaylist(playlist)
                                                },
                                                onAlbumClick = { albumId, albumTitle ->
                                                    searchViewModel.loadAlbumTracks(albumId, albumTitle)
                                                },
                                                isTrackDownloading = searchViewModel.isTrackDownloading,
                                                downloadingTrackId = searchViewModel.downloadingTrackId,
                                                onDownloadTrack = { trackId, trackTitle, artistName ->
                                                    searchViewModel.downloadTrack(trackId, trackTitle, artistName)
                                                },
                                                onPlayTrack = { trackId, trackTitle, artistName ->
                                                    searchViewModel.playTrackFromSearch(trackId, trackTitle, artistName)
                                                },
                                                onWaveClick = { wave ->
                                                    searchViewModel.startThematicWave(wave.title, wave.seeds)
                                                },
                                                playingTrackId = playerBarState.trackId,
                                                isPlaying = playerBarState.isPlaying,
                                                isPaused = playerBarState.isPaused,
                                                playbackPositionMs = 0L,
                                                playbackPositionProvider = playerBarActions.positionStateProvider ?: uiPosition,
                                                playbackDurationMs = playerBarState.durationMs,
                                                onTogglePlayPause = playerBarActions.onPlayPause,
                                                onStopPlayback = playerBarActions.onStop,
                                                onSeek = playerBarActions.onSeek,
                                                isTrackDownloaded = { artist, title -> searchViewModel.isTrackDownloaded(artist, title) },
                                                isTrackInPlaylist = { searchViewModel.isTrackInAnyPlaylist(it) },
                                                onDeleteTrack = { trackId, trackTitle, artistName ->
                                                    trackToDelete = TrackDeleteConfirmInfo(trackId, trackTitle, artistName)
                                                },
                                                onAddToPlaylist = { track -> trackForPlaylistDialog = track },
                                                designStyle = searchViewModel.appDesignStyle,
                                                bottomPadding = effectiveBottomContentPadding,
                                                topPadding = if (!hasErrorBanner) contentTopPadding else 0.dp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (isDejaVu) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .hazeSource(state = homeHazeState)
                            ) {
                                // Пристыкованная верхняя панель-стойка Экрана А (без щели над контентом)
                                WinampPanel(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = totalTopMargin, start = 6.dp, end = 6.dp),
                                    bevelWidth = 1.5.dp
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        WinampTitleBar(
                                            title = if (searchViewModel.searchResult != null) "OMNI SEARCH" else "OMNI HOME",
                                            leadingContent = {
                                                WinampLedDot(
                                                    active = searchViewModel.playerIsPlaying && !searchViewModel.playerIsPaused,
                                                    size = 7.dp
                                                )
                                            },
                                            trailingContent = {
                                                Text(
                                                    text = if (searchViewModel.isWaveMode) "WAVE MODE" else "READY",
                                                    style = DejaVuTypography.LcdBadge,
                                                    color = if (searchViewModel.isWaveMode) DejaVuColors.LcdGreenBright else DejaVuColors.LcdAmber
                                                )
                                            }
                                        )
                                        if (searchViewModel.homeOrder.draft != null) {
                                            io.github.audiz.ui.HomeOrderActions(searchViewModel.homeOrder)
                                        } else Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(modifier = Modifier.weight(1f)) {
                                                SearchInputField(
                                                    query = searchViewModel.searchQuery,
                                                    onQueryChange = {
                                                        searchViewModel.searchQuery = it
                                                        if (it.isBlank() && searchViewModel.searchResult != null) {
                                                            searchViewModel.clearSearch()
                                                        }
                                                    },
                                                    onSearchClick = { searchViewModel.performSearch() },
                                                    onClear = { searchViewModel.clearSearch() },
                                                    isLoading = searchViewModel.isLoading,
                                                    onSettingsClick = { settingsExpanded = true },
                                                    designStyle = searchViewModel.appDesignStyle,
                                                    dockedInPanel = true,
                                                    loadSuggestions = { q -> searchViewModel.getSearchSuggestions(q) },
                                                    onSuggestionClick = { s -> searchViewModel.selectSearchSuggestion(s) },
                                                    enableBackToDismiss = !showTracksScreen && !isAnyDialogOverlayOpen && !isMobilePlayerExpanded
                                                )
                                            }

                                            io.github.audiz.ui.sync.YamSyncPill(
                                                syncManager = searchViewModel.yamSyncManager,
                                                isCompact = isMobileUi,
                                                onOpenSyncDialog = { showYamSyncDialog = true }
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp)
                                ) {
                                    renderScreenAContent(6.dp)
                                }
                            }
                        } else {
                            // Однопроходный FloatingBarsLayout для шапки Экрана А (внутри Экрана А, чтобы при свайпе Назад оставаться позади плейлиста)
                            FloatingBarsLayout(
                                modifier = Modifier.fillMaxSize(),
                                topBar = {
                                    CompositionLocalProvider(LocalHazeState provides homeHazeState) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = totalTopMargin, start = 16.dp, end = 16.dp)
                                        ) {
                                            if (searchViewModel.homeOrder.draft != null) {
                                                io.github.audiz.ui.HomeOrderActions(searchViewModel.homeOrder)
                                            } else Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Box(modifier = Modifier.weight(1f)) {
                                                    SearchInputField(
                                                        query = searchViewModel.searchQuery,
                                                        onQueryChange = {
                                                            searchViewModel.searchQuery = it
                                                            if (it.isBlank() && searchViewModel.searchResult != null) {
                                                                searchViewModel.clearSearch()
                                                            }
                                                        },
                                                        onSearchClick = { searchViewModel.performSearch() },
                                                        onClear = { searchViewModel.clearSearch() },
                                                        isLoading = searchViewModel.isLoading,
                                                        onSettingsClick = { settingsExpanded = true },
                                                        designStyle = searchViewModel.appDesignStyle,
                                                        loadSuggestions = { q -> searchViewModel.getSearchSuggestions(q) },
                                                        onSuggestionClick = { s -> searchViewModel.selectSearchSuggestion(s) },
                                                        enableBackToDismiss = !showTracksScreen && !isAnyDialogOverlayOpen && !isMobilePlayerExpanded
                                                    )
                                                }

                                                io.github.audiz.ui.sync.YamSyncPill(
                                                    syncManager = searchViewModel.yamSyncManager,
                                                    isCompact = isMobileUi,
                                                    onOpenSyncDialog = { showYamSyncDialog = true }
                                                )
                                            }
                                        }
                                    }
                                }
                            ) { topBarHeight, _ ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .hazeSource(state = homeHazeState)
                                        .padding(horizontal = 16.dp)
                                ) {
                                    renderScreenAContent(topBarHeight + 10.dp)
                                }
                            }
                        }
                    }

                    // Если очередь открыта из полноэкранного плеера — при свайпе назад показываем под ней полноэкранный плеер
                    if (isShowingPreviousScreen && isBackGoingToMobilePlayer) {
                        val previewModifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val s = 0.96f + 0.04f * revealProgress
                                scaleX = s
                                scaleY = s
                            }
                        if (searchViewModel.appDesignStyle == AppDesignStyle.DEJA_VU) {
                            DejaVuFullPlayerSheet(
                                state = playerBarState,
                                actions = playerBarActions,
                                onDismiss = {},
                                enableBackHandler = false,
                                queueTracks = searchViewModel.tvQueueTracks ?: searchViewModel.activeQueueTracks,
                                modifier = previewModifier
                            )
                        } else {
                            LiquidGlassFullPlayerSheet(
                                state = playerBarState,
                                actions = playerBarActions,
                                onDismiss = {},
                                enableBackHandler = false,
                                modifier = previewModifier
                            )
                        }
                    } else if (isShowingPreviousScreen && hasParentTrackList && previousCoordinator != null && previousCoordinatorKey != null) {
                        val prevHazeState = remember(previousCoordinatorKey) { HazeState() }
                        val prevCoordinator = previousCoordinator
                        val prevKey = previousCoordinatorKey
                        val prevIsBackGoingToFolderBrowser = prevCoordinator.tracksListOrigin == TracksListOrigin.FOLDER_BROWSER && prevCoordinator.activeBrowsedFolderSource != null
                        val prevIsBackGoingToMobilePlayer = isMobileUi && prevCoordinator.tracksListOrigin == TracksListOrigin.MOBILE_PLAYER
                        val prevHomeClick: (() -> Unit)? = if (prevIsBackGoingToFolderBrowser || prevIsBackGoingToMobilePlayer || prevCoordinator.tracksListOrigin == TracksListOrigin.SEARCH) {
                            {}
                        } else null
                        TracksScreenLayer(
                            coordinator = prevCoordinator,
                            coordinatorKey = prevKey,
                            tracksSaveableStateHolder = tracksSaveableStateHolder,
                            searchViewModel = searchViewModel,
                            tracksHazeState = prevHazeState,
                            totalTopMargin = totalTopMargin,
                            floatingBottomContentPadding = effectiveBottomContentPadding,
                            isInteractiveLayer = false,
                            onBackClick = {},
                            onHomeClick = prevHomeClick,
                            onOpenAddToPlaylist = {},
                            onOpenDeleteTrack = {},
                            onOpenDeleteLocalTrack = {},
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val s = 0.96f + 0.04f * revealProgress
                                    scaleX = s
                                    scaleY = s
                                }
                                .background(screenBgColor)
                        )
                    }

                    // Затемняющая подложка между предыдущим экраном и сдвигаемым плейлистом
                    if (isShowingPreviousScreen) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = (1f - revealProgress) * 0.22f))
                        )
                    }

                    // ==================================================
                    // 🎵 ЭКРАН Б: ПЛЕЙЛИСТ / СПИСОК ТРЕКОВ (с Predictive Back жестом на всех уровнях)
                    // ==================================================
                    if (showTracksScreen) {
                        PredictiveBackHandler(
                            enabled = showTracksScreen && !isAnyDialogOverlayOpen && !isBackExiting,
                            onProgressChange = { state ->
                                if (!isBackExiting) {
                                    isBackGestureActive = state.inProgress
                                    rawBackProgress = state.progress
                                    if (state.inProgress) {
                                        gestureFromLeft = state.isFromLeftEdge
                                    }
                                }
                            },
                            onBack = {
                                if (!isBackExiting) {
                                    isBackGestureActive = false
                                    isBackExiting = true
                                    val returningToMobilePlayer = isBackGoingToMobilePlayer
                                    backExitScope.launch {
                                        try {
                                            backExitProgress.snapTo(0f)
                                            backExitProgress.animateTo(
                                                targetValue = 1f,
                                                animationSpec = tween(
                                                    durationMillis = 220,
                                                    easing = CubicBezierEasing(0.18f, 0.85f, 0.35f, 1f)
                                                )
                                            )
                                            if (returningToMobilePlayer) {
                                                sheetAnimatableY.snapTo(0f)
                                                hasReachedExpandedTop = true
                                            }
                                            tracksBackClick()
                                        } finally {
                                            isBackExiting = false
                                            rawBackProgress = 0f
                                            backExitProgress.snapTo(0f)
                                        }
                                    }
                                }
                            }
                        )

                        val tracksCardShape = if (activeBackProgress > 0.005f || isBackExiting) {
                            val cornerFraction = (activeBackProgress + (1f - activeBackProgress) * exitSlideProgress * 0.35f).coerceIn(0f, 1f)
                            RoundedCornerShape((cornerFraction * 28f).coerceAtLeast(12f).dp)
                        } else {
                            RectangleShape
                        }

                        TracksScreenLayer(
                            coordinator = searchViewModel.trackListCoordinator,
                            coordinatorKey = currentTrackListKey,
                            tracksSaveableStateHolder = tracksSaveableStateHolder,
                            searchViewModel = searchViewModel,
                            tracksHazeState = tracksHazeState,
                            totalTopMargin = totalTopMargin,
                            floatingBottomContentPadding = effectiveBottomContentPadding,
                            isInteractiveLayer = true,
                            onBackClick = tracksBackClick,
                            onHomeClick = tracksHomeClick,
                            onOpenAddToPlaylist = { track -> trackForPlaylistDialog = track },
                            onOpenDeleteTrack = { info -> trackToDelete = info },
                            onOpenDeleteLocalTrack = { track ->
                                playerConfirmDialog = PlayerConfirmDialogState.PermanentDeleteLocalFile(track)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    if (activeBackProgress > 0.005f || isBackExiting) {
                                        val baseScale = 1f - 0.14f * activeBackProgress
                                        val s = baseScale * (1f - 0.04f * exitSlideProgress)
                                        scaleX = s
                                        scaleY = s
                                        val baseShiftPx = size.width * 0.16f * activeBackProgress
                                        val targetOffscreenPx = size.width * 1.06f
                                        val shiftPx = baseShiftPx + (targetOffscreenPx - baseShiftPx) * exitSlideProgress
                                        translationX = if (gestureFromLeft) shiftPx else -shiftPx
                                        shadowElevation = 18.dp.toPx() * (activeBackProgress * (1f - exitSlideProgress * 0.4f))
                                        shape = tracksCardShape
                                        clip = true
                                    } else {
                                        val enterP = tracksEnterProgress.value
                                        if (enterP < 0.999f) {
                                            val enterScale = 0.94f + 0.06f * enterP
                                            scaleX = enterScale
                                            scaleY = enterScale
                                            alpha = enterP
                                        }
                                    }
                                }
                                .background(screenBgColor)
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            awaitPointerEvent()
                                        }
                                    }
                                }
                        )
                    }
                }
            } // closes renderMainLayer

            if (isDejaVu) {
                Box(modifier = Modifier.fillMaxSize()) {
                    renderMainLayer(floatingBottomContentPadding)
                    renderBottomOverlay(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .onSizeChanged { bottomOverlayHeightPx = it.height }
                    )
                }
            } else {
                FloatingBarsLayout(
                    modifier = Modifier.fillMaxSize().drawWithContent {
                        // LiquidMorphShell paints an opaque full-screen rect only when expanded.
                        // Keep layout and scroll state alive, and reveal them on the first drag.
                        if (!isFullPlayerCovering) drawContent()
                    },
                    bottomBar = {
                        renderBottomOverlay(Modifier)
                    }
                ) { _, bottomBarHeight ->
                    renderMainLayer(bottomBarHeight + 14.dp)
                }
            }
            } // closes CompositionLocalProvider(LocalBackdropObscured)

            val activeDialogHazeState = if (isMobileUi && isSheetActive) {
                fullPlayerHazeState
            } else {
                hazeState
            }

            // ==================================================
            // 📲 ПОЛНОЭКРАННЫЙ ПЛЕЕР ДЛЯ МОБИЛЬНЫХ (iOS / Android)
            // ==================================================
            if (isMobileUi && isSheetActive) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (isAnyDialogOverlayOpen) Modifier.hazeSource(state = fullPlayerHazeState)
                            else Modifier
                        )
                ) {
                    if (searchViewModel.appDesignStyle == AppDesignStyle.DEJA_VU) {
                        dejaVuPlayerStateHolder.SaveableStateProvider("fullPlayer") {
                            CompositionLocalProvider(LocalDejaVuPlayerTransition provides dejaVuPlayerTransition) {
                                DejaVuFullPlayerSheet(
                                    enableBackHandler = !isAnyDialogOverlayOpen,
                                    state = playerBarState,
                                    actions = playerBarActions,
                                    onDismiss = {
                                        pendingInitialVelocityY = 0f
                                        updateMobilePlayerExpanded(false)
                                    },
                                    morphProgressProvider = liquidMorphProgressProvider,
                                    collapsedTravelPx = dejaVuCollapsedTravelPx,
                                    queueTracks = searchViewModel.tvQueueTracks ?: searchViewModel.activeQueueTracks,
                                    onSelectQueueTrack = { track ->
                                        searchViewModel.playTrackFromActiveQueue(track)
                                    }
                                )
                            }
                        }
                    } else {
                        LiquidGlassFullPlayerSheet(
                            enableBackHandler = !isAnyDialogOverlayOpen,
                            state = playerBarState,
                            actions = playerBarActions,
                            onDismiss = {
                                pendingInitialVelocityY = 0f
                                updateMobilePlayerExpanded(false)
                            },
                            morphProgressProvider = liquidMorphProgressProvider,
                            expandBounceRatioProvider = liquidExpandBounceRatioProvider,
                            collapsedBottomMarginPx = with(density) { miniIslandBottomMarginDp.toPx() },
                            collapsedHorizontalInsetPx = with(density) { 14.dp.toPx() },
                            collapsedHeightPx = with(density) { miniIslandHeightDp.toPx() },
                            dialogHazeState = fullPlayerHazeState,
                            onStatusBarIconsChange = { playerStatusIcons = it }
                        )
                    }
                }
            }

            // ==================================================
            // ⚙️ НАСТРОЙКИ И ДИАЛОГИ (Оверлей поверх Scaffold и полноэкранного плеера)
            // ==================================================
            if (isMobileUi && isSheetActive && isDejaVu) {
                dejaVuPlayerTransition.Overlay(playerBarState, playerBarActions)
            }

            CompositionLocalProvider(LocalHazeState provides activeDialogHazeState) {
            SettingsDialog(
                visible = settingsExpanded,
                state = SettingsState(
                    isRecordToDiskActive = searchViewModel.isRecordToDiskActive,
                    selectedQuality = searchViewModel.selectedQuality,
                    appTheme = searchViewModel.appTheme,
                    appDesignStyle = searchViewModel.appDesignStyle,
                    playerSnow = searchViewModel.playerSnow,
                    inkFrameRate = searchViewModel.inkFrameRate,
                    inkQuality = searchViewModel.inkQuality,
                    playerBackgroundStyle = searchViewModel.playerBackgroundStyle,
                    accentColor = searchViewModel.accentColor,
                    musicStoragePath = searchViewModel.musicStoragePath,
                    currentAccessToken = searchViewModel.currentAccessToken,
                    authStatusMessage = searchViewModel.authStatusMessage,
                    isFetchingYnison = searchViewModel.isFetchingYnison,
                    ynisonWaveSessionId = searchViewModel.ynisonWaveSessionId,
                    ynisonHost = searchViewModel.ynisonHost,
                    ynisonError = searchViewModel.ynisonError,
                    storageStatusMessage = searchViewModel.storageStatusMessage,
                    uiMode = searchViewModel.uiMode,
                    crossfadeSeconds = searchViewModel.playerCrossfadeSeconds,
                    skipTrackSilence = searchViewModel.skipTrackSilence,
                    isUiWatchdogActive = searchViewModel.isUiWatchdogActive,
                    hasPlusSubscription = searchViewModel.hasPlusSubscription,
                    showAiLabels = searchViewModel.showAiLabels,
                    skipAiTracksInWave = searchViewModel.skipAiTracksInWave,
                    prioritizeCustomLocalSources = searchViewModel.prioritizeCustomLocalSources,
                    fuzzyLocalMatching = searchViewModel.fuzzyLocalMatching,
                    enableCensorBypass = searchViewModel.enableCensorBypass,
                    isCensorBypassRefreshing = searchViewModel.isCensorBypassRefreshing,
                    censorBypassStatus = searchViewModel.censorBypassStatus,
                    showSourceBadges = searchViewModel.showSourceBadges,
                    availableUpdate = updateManager.availableUpdate,
                ),
                actions = SettingsActions(
                    onClose = { settingsExpanded = false },
                    onToggleRecordToDisk = { searchViewModel.toggleRecordToDisk(it) },
                    onSaveQuality = { searchViewModel.saveQuality(it) },
                    onSaveTheme = { searchViewModel.saveTheme(it) },
                    onSaveDesignStyle = { searchViewModel.saveDesignStyle(it) },
                    onSavePlayerSnow = searchViewModel::savePlayerSnow,
                    onSaveInkFrameRate = searchViewModel::saveInkFrameRate,
                    onSaveInkQuality = searchViewModel::saveInkQuality,
                    onSavePlayerBackgroundStyle = { searchViewModel.savePlayerBackgroundStyle(it) },
                    onSaveAccentColor = { searchViewModel.saveAccentColor(it) },
                    onSaveMusicPath = { searchViewModel.saveMusicPath(it) },
                    onSaveToken = { token, onComplete -> searchViewModel.saveNewToken(token, onComplete) },
                    onClearAuthStatus = { searchViewModel.authStatusMessage = null },
                    onFetchYnisonSession = { searchViewModel.fetchYnisonSession() },
                    onClearPlaylistsCache = { searchViewModel.clearPlaylistsCache() },
                    onClearAllDownloadedMusic = { searchViewModel.clearAllDownloadedMusic() },
                    onOpenEqualizer = { tab ->
                        equalizerInitialTab = tab
                        showEqualizerDialog = true
                    },
                    onOpenLogs = {
                        settingsExpanded = false
                        showLogsDialog = true
                    },
                    onSaveUiMode = { searchViewModel.saveUiMode(it) },
                    onSaveCrossfade = { searchViewModel.changeCrossfade(it) },
                    onSaveSkipTrackSilence = { searchViewModel.saveSkipTrackSilence(it) },
                    onToggleUiWatchdog = { searchViewModel.toggleUiWatchdog(it) },
                    onRefreshPlusSubscription = { searchViewModel.refreshPlusSubscription() },
                    onSaveShowAiLabels = { searchViewModel.saveShowAiLabels(it) },
                    onSaveSkipAiTracksInWave = { searchViewModel.saveSkipAiTracksInWave(it) },
                    onSavePrioritizeCustomLocalSources = { searchViewModel.savePrioritizeCustomLocalSources(it) },
                    onSaveFuzzyLocalMatching = { searchViewModel.saveFuzzyLocalMatching(it) },
                    onSaveEnableCensorBypass = { searchViewModel.saveEnableCensorBypass(it) },
                    onRefreshCensorBypass = { searchViewModel.refreshCensorBypass() },
                    onSaveShowSourceBadges = { searchViewModel.saveShowSourceBadges(it) }
                )
            )

            if (showEqualizerDialog) {
                EqualizerDialog(
                    initialTab = equalizerInitialTab,
                    accent = searchViewModel.accentColor,
                    designStyle = searchViewModel.appDesignStyle,
                    onDismissRequest = { showEqualizerDialog = false }
                )
            }

            if (showPlaylistsDialog) {
                PlaylistsDialog(
                    viewModel = searchViewModel,
                    onDismiss = { updateShowPlaylistsDialog(false) },
                    onOpenSync = {
                        updateShowPlaylistsDialog(false)
                        showYamSyncDialog = true
                    },
                    selectedTab = playlistsDialogTab,
                    onSelectTab = { playlistsDialogTab = it },
                    tabSaveableStateHolder = playlistsTabSaveableHolder,
                    folderScrollPositions = playlistsFolderScrollPositions
                )
            }

            if (showYamSyncDialog) {
                io.github.audiz.ui.sync.YamSyncDialog(
                    syncManager = searchViewModel.yamSyncManager,
                    designStyle = searchViewModel.appDesignStyle,
                    onDismiss = { showYamSyncDialog = false }
                )
            }

            io.github.audiz.ui.DesktopControlEffects(searchViewModel, playbackDevicesVisible)
            if (playbackDevicesVisible) {
                io.github.audiz.ui.PlaybackDevicesDialog(searchViewModel, localPlayerState) {
                    showPlaybackDevices = false
                }
            }

            if (showWaveThemesDialog) {
                WaveThemesDialog(
                    viewModel = searchViewModel,
                    onDismiss = { showWaveThemesDialog = false }
                )
            }

            if (showLogsDialog) {
                LogsDialog(
                    onDismiss = { showLogsDialog = false }
                )
            }

            if (!isMobileUi && searchViewModel.isLyricsVisible) {
                LyricsDialog(
                    viewModel = searchViewModel,
                    onDismiss = { searchViewModel.toggleLyrics() }
                )
            }

            trackForPlaylistDialog?.let { track ->
                AddToPlaylistDialog(
                    track = track,
                    viewModel = searchViewModel,
                    onDismiss = { trackForPlaylistDialog = null }
                )
            }

            trackForSourceDialog?.let { track ->
                io.github.audiz.ui.TrackSourceDialog(
                    track = track,
                    viewModel = searchViewModel,
                    onDismiss = {
                        selectedTrackForSourceDialog = null
                        searchViewModel.dismissRequestedTrackSourceDialog()
                    }
                )
            }

            searchViewModel.pendingBatchDownload?.let { request ->
                var quality by remember(request) { mutableStateOf(searchViewModel.selectedQuality) }
                AppAlertDialog(
                    onDismissRequest = searchViewModel::dismissBatchDownload,
                    title = { Text("Качество скачивания") },
                    text = {
                        Column(Modifier.selectableGroup()) {
                            downloadQualityOptions.forEach { option ->
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .selectable(
                                            selected = quality == option.id,
                                            role = Role.RadioButton,
                                            onClick = { quality = option.id }
                                        )
                                        .heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = quality == option.id, onClick = null)
                                    Column(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
                                        Text(option.title)
                                        option.description?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { searchViewModel.confirmBatchDownload(quality) }) {
                            Text("Скачать")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = searchViewModel::dismissBatchDownload) { Text("Отмена") }
                    }
                )
            }
            if (showSleepTimerDialog) {
                SleepTimerDialog(
                    state = searchViewModel.sleepTimerState,
                    coverUri = playerBarState.coverUri,
                    onRememberDuration = searchViewModel::rememberSleepDuration,
                    onExtend = searchViewModel::extendSleepTimer,
                    onFinishTrackChange = searchViewModel::setSleepTimerFinishTrack,
                    onStartTimer = { minutes, finishAtEnd ->
                        searchViewModel.startSleepTimer(minutes, finishAtEnd)
                    },
                    onCancelTimer = {
                        searchViewModel.cancelSleepTimer()
                    },
                    onDismiss = { showSleepTimerDialog = false }
                )
            }

            // ==================================================
            // 🔔 ВСПЛЫВАЮЩЕЕ УВЕДОМЛЕНИЕ О СТАТУСЕ (без ошибки)
            // ==================================================
            AnimatedVisibility(
                visible = statusToastMessage != null,
                enter = fadeIn() + slideInVertically { -it / 2 },
                exit = fadeOut() + slideOutVertically { -it / 2 },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(
                        top = totalTopMargin + if (isMobileUi && isSheetActive) 60.dp else 6.dp,
                        start = 20.dp,
                        end = 20.dp
                    )
            ) {
                val msg = statusToastMessage.orEmpty()
                if (isDejaVu) {
                    io.github.audiz.ui.dejavu.WinampPanel(
                        modifier = Modifier.clickable { statusToastMessage = null },
                        elevated = true
                    ) {
                        io.github.audiz.ui.dejavu.WinampLcdBox(
                            modifier = Modifier.padding(4.dp),
                            showDotGrid = false
                        ) {
                            Text(
                                text = msg,
                                style = io.github.audiz.ui.dejavu.DejaVuTypography.LcdTicker,
                                color = io.github.audiz.ui.dejavu.DejaVuColors.LcdGreenBright,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                } else {
                    GlassBox(
                        shape = LiquidGlassTokens.PillShape,
                        style = GlassStyle.REGULAR,
                        useHaze = true,
                        customHazeState = activeDialogHazeState,
                        onClick = { statusToastMessage = null }
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            // ==================================================
            // 💔 / 🗑️ ПОДТВЕРЖДЕНИЕ ЛАЙКА / ДИЗЛАЙКА / УДАЛЕНИЯ ИЗ ПЛЕЕРА
            // ==================================================
            playerConfirmDialog?.let { dialog ->
                when (dialog) {
                    is PlayerConfirmDialogState.UnlikeDownloadedTrack -> {
                        AppAlertDialog(
                            onDismissRequest = { playerConfirmDialog = null },
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            title = {
                                Text(
                                    text = "Удалить из «Мне нравится»?",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            text = {
                                Text(
                                    text = "Трек будет удален с устройства",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            confirmButton = {
                                GlassDangerButton(
                                    solid = true,
                                    onClick = {
                                        val target = dialog
                                        playerConfirmDialog = null
                                        searchViewModel.unlikeYandexTrack(
                                            trackId = target.trackId,
                                            albumId = target.albumId,
                                            title = target.title,
                                            artist = target.artist,
                                            deleteDownloadedFile = true
                                        )
                                    }
                                ) {
                                    Text("Удалить")
                                }
                            },
                            dismissButton = {
                                GlassSecondaryButton(onClick = { playerConfirmDialog = null }) {
                                    Text("Отмена")
                                }
                            }
                        )
                    }
                    is PlayerConfirmDialogState.DislikeUnlikedTrack -> {
                        AppAlertDialog(
                            onDismissRequest = { playerConfirmDialog = null },
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.HeartBroken,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            title = {
                                Text(
                                    text = "Поставить дизлайк?",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            text = {
                                Text(
                                    text = "Трек не будет больше попадаться в рекомендациях",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            confirmButton = {
                                GlassDangerButton(
                                    solid = true,
                                    onClick = {
                                        val target = dialog
                                        playerConfirmDialog = null
                                        searchViewModel.dislikeYandexTrack(
                                            trackId = target.trackId,
                                            albumId = target.albumId,
                                            title = target.title,
                                            artist = target.artist,
                                            deleteIfDownloaded = false
                                        )
                                    }
                                ) {
                                    Text("Дизлайк")
                                }
                            },
                            dismissButton = {
                                GlassSecondaryButton(onClick = { playerConfirmDialog = null }) {
                                    Text("Отмена")
                                }
                            }
                        )
                    }
                    is PlayerConfirmDialogState.DislikeLikedTrack -> {
                        AppAlertDialog(
                            onDismissRequest = { playerConfirmDialog = null },
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.HeartBroken,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            title = {
                                Text(
                                    text = "Поставить дизлайк?",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            text = {
                                Text(
                                    text = "Трек будет удален и не будет больше попадаться в рекомендациях",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            confirmButton = {
                                GlassDangerButton(
                                    solid = true,
                                    onClick = {
                                        val target = dialog
                                        playerConfirmDialog = null
                                        searchViewModel.dislikeYandexTrack(
                                            trackId = target.trackId,
                                            albumId = target.albumId,
                                            title = target.title,
                                            artist = target.artist,
                                            deleteIfDownloaded = target.isDownloaded
                                        )
                                    }
                                ) {
                                    Text("Удалить")
                                }
                            },
                            dismissButton = {
                                GlassSecondaryButton(onClick = { playerConfirmDialog = null }) {
                                    Text("Отмена")
                                }
                            }
                        )
                    }
                    is PlayerConfirmDialogState.UndislikeTrack -> {
                        AppAlertDialog(
                            onDismissRequest = { playerConfirmDialog = null },
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.HeartBroken,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            title = {
                                Text(
                                    text = "Убрать дизлайк?",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            text = {
                                Text(
                                    text = "Трек «${dialog.title.ifBlank { "Без названия" }}» снова сможет попадаться в рекомендациях.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            confirmButton = {
                                GlassPrimaryButton(
                                    onClick = {
                                        val target = dialog
                                        playerConfirmDialog = null
                                        searchViewModel.undislikeYandexTrack(
                                            trackId = target.trackId,
                                            albumId = target.albumId
                                        )
                                    }
                                ) {
                                    Text("Убрать")
                                }
                            },
                            dismissButton = {
                                GlassSecondaryButton(onClick = { playerConfirmDialog = null }) {
                                    Text("Отмена")
                                }
                            }
                        )
                    }
                    is PlayerConfirmDialogState.PermanentDeleteLocalFile -> {
                        AppAlertDialog(
                            onDismissRequest = { playerConfirmDialog = null },
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            title = {
                                Text(
                                    text = "Удаление файла",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            text = {
                                Text(
                                    text = buildAnnotatedString {
                                        append("Трек будет ")
                                        withStyle(
                                            SpanStyle(
                                                color = MaterialTheme.colorScheme.error,
                                                fontWeight = FontWeight.Bold
                                            )
                                        ) {
                                            append("безвозвратно")
                                        }
                                        append(" удален с устройства")
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            confirmButton = {
                                GlassDangerButton(
                                    solid = true,
                                    onClick = {
                                        val target = dialog
                                        playerConfirmDialog = null
                                        searchViewModel.deleteLocalTrackPermanently(target.track)
                                    }
                                ) {
                                    Text("Удалить")
                                }
                            },
                            dismissButton = {
                                GlassSecondaryButton(onClick = { playerConfirmDialog = null }) {
                                    Text("Отмена")
                                }
                            }
                        )
                    }
                }
            }

            // ==================================================
            // 🗑️ ПОДТВЕРЖДЕНИЕ УДАЛЕНИЯ ФАЙЛА С ДИСКА
            // ==================================================
            trackToDelete?.let { target ->
                val trackDesc = buildString {
                    append("«${target.title.ifBlank { "Без названия" }}»")
                    if (target.artist.isNotBlank()) {
                        append(" (${target.artist})")
                    }
                }
                AppAlertDialog(
                    onDismissRequest = { trackToDelete = null },
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    title = {
                        Text(
                            text = "Удаление файла с диска",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Text(
                            text = "Вы действительно хотите удалить аудиофайл $trackDesc из памяти устройства? Это действие нельзя отменить.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        GlassDangerButton(
                            solid = true,
                            onClick = {
                                val toDelete = target
                                trackToDelete = null
                                searchViewModel.deleteTrack(
                                    trackId = toDelete.trackId,
                                    trackTitle = toDelete.title,
                                    artistName = toDelete.artist
                                )
                            }
                        ) {
                            Text("Удалить")
                        }
                    },
                    dismissButton = {
                        GlassSecondaryButton(
                            onClick = { trackToDelete = null }
                        ) {
                            Text("Отмена")
                        }
                    }
                )
            }

            // ==================================================
            // 🧑‍🎤 ВЫБОР ИСПОЛНИТЕЛЯ (Если у трека > 1 исполнителя)
            // ==================================================
            searchViewModel.pendingArtistPicker?.let { prompt ->
                AppAlertDialog(
                    onDismissRequest = { searchViewModel.dismissArtistPicker() },
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    title = {
                        Text(
                            text = "Выберите исполнителя",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (prompt.trackTitle.isNotBlank()) {
                                Text(
                                    text = "Трек «${prompt.trackTitle}»",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.68f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            prompt.artists.forEach { artist ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.White.copy(alpha = 0.10f))
                                        .border(0.75.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                        .clickable {
                                            searchViewModel.selectArtistFromPicker(artist) {
                                                if (isMobileUi && prompt.targetOrigin == TracksListOrigin.MOBILE_PLAYER) {
                                                    updateMobilePlayerExpanded(false)
                                                }
                                            }
                                        }
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Person,
                                        contentDescription = null,
                                        tint = LocalLiquidAccentPalette.current.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = artist.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.60f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        GlassSecondaryButton(
                            onClick = { searchViewModel.dismissArtistPicker() }
                        ) {
                            Text("Закрыть")
                        }
                    }
                )
            }
            } // closes CompositionLocalProvider(LocalHazeState provides activeDialogHazeState)
            } // closes BoxWithConstraints
        } // closes Surface
    } // closes CompositionLocalProvider
} // closes MaterialTheme
} // closes App

@Composable
private fun TracksScreenLayer(
    coordinator: TrackListCoordinator,
    coordinatorKey: Long,
    tracksSaveableStateHolder: SaveableStateHolder,
    searchViewModel: SearchViewModel,
    tracksHazeState: HazeState,
    totalTopMargin: Dp,
    floatingBottomContentPadding: Dp,
    isInteractiveLayer: Boolean,
    onBackClick: () -> Unit,
    onHomeClick: (() -> Unit)?,
    onOpenAddToPlaylist: (FullTrackInfo) -> Unit,
    onOpenDeleteTrack: (TrackDeleteConfirmInfo) -> Unit,
    onOpenDeleteLocalTrack: (FullTrackInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val tracks = coordinator.loadedTracks
    val title = coordinator.currentScreenTitle
    val isCoordLoading = if (coordinator.isArtistProfileScreen) {
        coordinator.isArtistProfileLoading || coordinator.isCoordinatorLoading
    } else {
        coordinator.isCoordinatorLoading
    }
    val refreshClick: (() -> Unit)? = if (coordinator.isDownloadedTracksScreen) {
        {
            val currentLocal = searchViewModel.localPlaylists.firstOrNull { it.title == title }
            if (currentLocal != null) {
                searchViewModel.openLocalPlaylist(currentLocal)
            } else if (coordinator.activeQueueFolderPath != null) {
                val session = searchViewModel.playbackSessionManager.currentSession
                val isRec = session?.isRecursive ?: true
                searchViewModel.openFolderPlaylist(
                    folderPath = coordinator.activeQueueFolderPath!!,
                    folderName = coordinator.activeQueueFolderName ?: title,
                    source = coordinator.activeQueueSource,
                    isRecursive = isRec,
                    forceRefresh = true
                )
            } else {
                searchViewModel.loadDownloadedTracksPlaylist(forceRefresh = true)
            }
        }
    } else if (coordinator.isArtistProfileScreen) {
        {
            coordinator.currentArtistId?.let { id ->
                coordinator.loadArtistProfile(
                    artistId = id,
                    artistName = coordinator.artistProfileInfo?.name ?: title
                )
            }
        }
    } else null

    val isViewingWaveQueue = searchViewModel.isWaveMode &&
        !coordinator.isBrowsingPreview &&
        (title == "Очередь Моей Волны" || title.startsWith("Моя Волна"))

    val isDejaVu = searchViewModel.appDesignStyle == AppDesignStyle.DEJA_VU
    val suppressCommonArtistButton = coordinator.isArtistProfileScreen ||
        coordinator.currentAlbumDetails != null ||
        coordinator.isPopularArtistTracksScreen ||
        title.startsWith("Треки:") ||
        title.startsWith("Популярные:")
    val commonArtist by remember(tracks, suppressCommonArtistButton) {
        derivedStateOf {
            resolveCommonArtist(tracks, suppressCommonArtistButton)
        }
    }
    val viewedArtistId = coordinator.currentArtistId

    val renderArtistProfile: @Composable (Dp, Dp) -> Unit = { topPad, bottomPad ->
        ArtistProfileView(
            artistId = coordinator.currentArtistId,
            artistName = title,
            artistInfo = coordinator.artistProfileInfo,
            albums = coordinator.artistProfileAlbums,
            isLoading = isCoordLoading,
            errorMessage = coordinator.artistProfileError,
            onOpenPopularTracks = {
                coordinator.currentArtistId?.let { id ->
                    searchViewModel.loadArtistPopularTracks(
                        artistId = id,
                        artistName = coordinator.artistProfileInfo?.name ?: title,
                        addToBackStack = true
                    )
                }
            },
            onOpenAlbum = { album ->
                searchViewModel.loadAlbumTracks(
                    albumId = album.id,
                    albumTitle = album.title,
                    contextArtists = album.artists,
                    addToBackStack = true
                )
            },
            onStartArtistWave = { id, name ->
                searchViewModel.startThematicWave(name, listOf("artist:$id"))
            },
            onRetry = {
                coordinator.currentArtistId?.let { id ->
                    coordinator.loadArtistProfile(id, title)
                }
            },
            topPadding = topPad,
            bottomPadding = bottomPad
        )
    }

    val renderTracksList: @Composable (Dp, Dp, Modifier) -> Unit = { topPad, bottomPad, listModifier ->
        val tv = searchViewModel.remoteSession
        val queue = searchViewModel.stationQueue?.takeIf {
            coordinator.isTvQueue && it.ordered.map { track -> track.id } == tracks.map { track -> track.id }
        }
        ArtistTracksList(
            queueIndex = queue?.index,
            onSelectQueueRow = queue?.let { { index -> searchViewModel.selectStationRow(it, index) } },
            onEditQueueRow = queue?.let { { from, to -> searchViewModel.reorderStationRow(it, from, to) } },
            tracks = tracks,
            canLoadMore = coordinator.canLoadMore,
            onLoadMore = { coordinator.loadNextPage() },
            onHomeClick = onHomeClick,
            onBackClick = onBackClick,
            isTrackDownloading = searchViewModel.isTrackDownloading,
            downloadingTrackId = searchViewModel.downloadingTrackId,
            onDownloadTrack = { trackId, trackTitle, artistName ->
                searchViewModel.downloadTrack(trackId, trackTitle, artistName)
            },
            onPlayTrack = { trackId, trackTitle, artistName ->
                searchViewModel.playTrackFromDisplayedList(trackId, trackTitle, artistName)
            },
            playingTrackId = if (tv != null) tv.trackId else searchViewModel.playerTrackId,
            isPlaying = tv?.paused?.not() ?: searchViewModel.playerIsPlaying,
            isPaused = tv?.paused ?: searchViewModel.playerIsPaused,
            playbackPositionMs = 0L,
            playbackDurationMs = tv?.duration ?: searchViewModel.playerDurationMs,
            onTogglePlayPause = {
                if (tv == null) searchViewModel.togglePlayPause()
                else searchViewModel.sendRemote(tv, TvCommand.Pause(!tv.paused))
            },
            onStopPlayback = {
                if (tv == null) searchViewModel.stopPlayback()
                else searchViewModel.sendRemote(tv, TvCommand.Pause(true))
            },
            onSeek = { pos ->
                if (tv == null) searchViewModel.seekPlayer(pos)
                else searchViewModel.sendRemote(tv, TvCommand.Seek(pos))
            },
            totalTracksCount = coordinator.totalTracksCount,
            isLoading = isCoordLoading,
            isLoadingAllPages = coordinator.isLoadingAllPages,
            onLoadAllClick = { coordinator.loadAllRemainingPages() },
            isTrackDownloaded = { artist, trackTitle -> searchViewModel.isTrackDownloaded(artist, trackTitle) },
            trackOriginResolver = { track -> searchViewModel.resolveTrackOrigin(track) },
            onShufflePlayClick = if (!isViewingWaveQueue) {
                { searchViewModel.startPlaylistShuffle() }
            } else null,
            isTrackInPlaylist = { track -> searchViewModel.isTrackInAnyPlaylist(track) },
            title = title,
            onRefresh = refreshClick,
            onPullRefresh = coordinator.refreshPlaylist
                ?: refreshClick?.takeIf { coordinator.isDownloadedTracksScreen && !isViewingWaveQueue },
            onDeleteTrack = { trackId, trackTitle, artistName ->
                val matched = tracks.firstOrNull {
                    it.realId == trackId || it.id == trackId
                }
                if (matched != null && searchViewModel.resolveTrackOrigin(matched) == TrackOrigin.LOCAL_FILE) {
                    onOpenDeleteLocalTrack(matched)
                } else {
                    onOpenDeleteTrack(TrackDeleteConfirmInfo(trackId, trackTitle, artistName))
                }
            },
            onAddToPlaylist = onOpenAddToPlaylist,
            onPlayNext = { track -> searchViewModel.addToUpNext(track, first = true) },
            onAddToQueue = { track -> searchViewModel.addToUpNext(track) },
            onOpenTrackArtist = { track -> searchViewModel.openTrackArtist(track) },
            onOpenTrackAlbum = { track -> searchViewModel.openTrackAlbum(track) },
            onRemoveFromPlaylist = if (coordinator.isDownloadedTracksScreen) {
                val currentLocal = searchViewModel.localPlaylists.firstOrNull { it.title == title }
                if (currentLocal != null) {
                    { track ->
                        searchViewModel.removeTrackFromLocalPlaylist(currentLocal.id, track.realId ?: track.id)
                    }
                } else null
            } else if (coordinator.viewedUserPlaylist != null) {
                val currentYandex = coordinator.viewedUserPlaylist
                if (currentYandex != null) {
                    { track ->
                        searchViewModel.removeTrackFromYandexPlaylist(currentYandex, track)
                    }
                } else null
            } else null,
            onArtistClick = { artistId, artistName ->
                searchViewModel.loadArtistProfile(artistId, artistName, addToBackStack = true)
            },
            designStyle = searchViewModel.appDesignStyle,
            bottomPadding = bottomPad,
            topPadding = topPad,
            showHeader = false,
            scrollToTrackRequest = if (isInteractiveLayer) searchViewModel.queueScrollRequest else null,
            onScrollToTrackHandled = { req ->
                if (isInteractiveLayer) {
                    (req as? TrackListScrollRequest)?.let { searchViewModel.consumeQueueScrollRequest(it) }
                }
            },
            highlightedTrackId = searchViewModel.highlightedTrackId,
            highlightedTrackTitle = searchViewModel.highlightedTrackTitle,
            albumDetails = coordinator.currentAlbumDetails,
            contextArtists = coordinator.contextTrackArtists,
            isLikesPlaylist = coordinator.isLikesPlaylistScreen,
            playlistDownloadProgress = searchViewModel.activePlaylistDownloadProgress,
            onDownloadAlbum = { searchViewModel.downloadCurrentAlbum() },
            onDownloadLikes = { searchViewModel.downloadLikesPlaylist() },
            onCancelPlaylistDownload = { searchViewModel.cancelPlaylistDownload() },
            onTogglePlaylistDownloadPause = { searchViewModel.togglePlaylistDownloadPause() },
            onArtistPillClick = { artist ->
                if (artist.id > 0L) {
                    searchViewModel.loadArtistProfile(
                        artistId = artist.id.toString(),
                        artistName = artist.name,
                        addToBackStack = true
                    )
                }
            },
            emptyText = if (coordinator.isDownloadedTracksScreen && title == "Загруженная музыка") {
                "Пока нет скачанных треков\n${searchViewModel.musicStoragePath}"
            } else {
                "Треков не найдено"
            },
            modifier = listModifier
        )
    }

    val renderHeader: @Composable (Boolean, Modifier) -> Unit = { dockedInWindow, headerModifier ->
        ArtistTracksListHeader(
            title = title,
            tracksCount = tracks.size,
            totalTracksCount = coordinator.totalTracksCount,
            isLoading = isCoordLoading,
            canLoadMore = coordinator.canLoadMore,
            isLoadingAllPages = coordinator.isLoadingAllPages,
            commonArtistId = commonArtist?.id?.toString(),
            commonArtistName = commonArtist?.name,
            artistId = viewedArtistId ?: commonArtist?.id?.toString(),
            isArtistProfileScreen = coordinator.isArtistProfileScreen,
            onBackClick = onBackClick,
            onHomeClick = onHomeClick,
            onArtistClick = { artistId, artistName ->
                searchViewModel.loadArtistProfile(artistId, artistName, addToBackStack = true)
            },
            onRefresh = refreshClick,
            onLoadAllClick = { coordinator.loadAllRemainingPages() },
            designStyle = searchViewModel.appDesignStyle,
            isDockedInWindow = dockedInWindow,
            modifier = headerModifier
        )
    }

    if (isDejaVu) {
        if (coordinator.isArtistProfileScreen) {
            Column(modifier = modifier) {
                renderHeader(
                    false,
                    Modifier
                        .fillMaxWidth()
                        .padding(top = totalTopMargin, start = 6.dp, end = 6.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                ) {
                    tracksSaveableStateHolder.SaveableStateProvider(coordinatorKey) {
                        renderArtistProfile(8.dp, floatingBottomContentPadding)
                    }
                }
            }
        } else {
            val dockedBottomMargin = (floatingBottomContentPadding - 8.dp).coerceAtLeast(0.dp)
            Box(modifier = modifier) {
                WinampPanel(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = totalTopMargin,
                            start = 6.dp,
                            end = 6.dp,
                            bottom = dockedBottomMargin
                        ),
                    bevelWidth = 1.5.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(1.5.dp)
                    ) {
                        renderHeader(
                            true,
                            Modifier.fillMaxWidth()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(DejaVuColors.BevelDeepShadow)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(DejaVuColors.BevelSoftLight)
                        )
                        tracksSaveableStateHolder.SaveableStateProvider(coordinatorKey) {
                            renderTracksList(
                                0.dp,
                                0.dp,
                                Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        }
                    }
                }
            }
        }
    } else {
        FloatingBarsLayout(
            modifier = modifier,
            topBar = {
                // Плавающая шапка Экрана Б (двигается и сжимается вместе с карточкой плейлиста)
                CompositionLocalProvider(LocalHazeState provides tracksHazeState) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = totalTopMargin, start = 16.dp, end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        renderHeader(false, Modifier)
                        if (!coordinator.isArtistProfileScreen) {
                            searchViewModel.activePlaylistDownloadProgress?.let { progress ->
                                CollectionDownloadPanel(
                                    progress = progress,
                                    onTogglePause = searchViewModel::togglePlaylistDownloadPause,
                                    onCancel = searchViewModel::cancelPlaylistDownload,
                                    modifier = Modifier.trackListHeaderGlass(isAppThemeDark()),
                                    containerColor = Color.Transparent
                                )
                            }
                        }
                    }
                }
            }
        ) { topBarHeight, _ ->
            val effectiveTopPadding = topBarHeight + 10.dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = tracksHazeState)
                    .padding(horizontal = 16.dp)
            ) {
                tracksSaveableStateHolder.SaveableStateProvider(coordinatorKey) {
                    if (coordinator.isArtistProfileScreen) {
                        renderArtistProfile(effectiveTopPadding, floatingBottomContentPadding)
                    } else {
                        renderTracksList(
                            effectiveTopPadding,
                            floatingBottomContentPadding,
                            Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}
