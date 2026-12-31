package io.github.audiz

import io.github.audiz.ui.InkFrameRate
import io.github.audiz.ui.InkQuality
import kotlin.concurrent.Volatile
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.audiz.api.YnisonRemote
import io.github.audiz.api.TvCommand
import io.github.audiz.player.TvQueueManager
import io.github.audiz.player.StationQueue
import io.github.audiz.player.StationQueues
import io.github.audiz.player.PlaybackDevices
import io.github.audiz.player.PlaybackDevice
import io.github.audiz.player.PlaybackSession
import io.github.audiz.player.DeviceType
import io.github.audiz.player.DesktopPlayers
import io.github.audiz.player.DesktopRequest
import io.github.audiz.player.DesktopState
import io.github.audiz.player.DESKTOP_QUEUE_LIMIT
import io.github.audiz.player.discoverDesktopPlayers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import io.github.audiz.player.TvQueueWindow
import io.github.audiz.api.YnisonSnapshot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import io.github.audiz.api.MusicRepository
import io.github.audiz.models.YandexMusicResponse
import io.github.audiz.models.SearchResult
import io.github.audiz.models.TypedResult
import io.github.audiz.models.toTrackInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullAlbumInfo
import io.github.audiz.models.PlaylistInfo
import io.github.audiz.models.LocalPlaylist
import io.github.audiz.models.ThematicWavePreset
import io.github.audiz.models.TrackOrigin
import io.github.audiz.models.isLocalTrackId
import io.github.audiz.models.effectiveCoverUri
import io.github.audiz.models.resolvedYandexTrackId
import io.github.audiz.api.generatePlayUuid
import io.github.audiz.download.DownloadManager
import io.github.audiz.player.LocalTrackResolver
import io.github.audiz.player.PlaybackManager
import io.github.audiz.player.PlaybackQueueSource
import io.github.audiz.player.PlaybackQueueManager
import io.github.audiz.player.PlayerUiState
import io.github.audiz.player.RepeatMode3
import io.github.audiz.player.resolvePlayerAlbum
import io.github.audiz.player.resolvePlayerArtists
import io.github.audiz.playlist.PlaylistManager
import io.github.audiz.playlist.PlaylistDownloadProgress
import io.github.audiz.settings.SettingsManager
import io.github.audiz.wave.WaveManager
import io.github.audiz.local.LocalMediaManager
import io.github.audiz.models.CustomMediaSource
import io.github.audiz.models.FolderListing
import io.github.audiz.models.LocalSourceType
import io.github.audiz.models.LastPlaybackSession
import io.github.audiz.models.LastPlaybackType
import io.github.audiz.player.PlaybackSessionManager
import io.github.audiz.tracklist.TrackListCoordinator
import io.github.audiz.tracklist.TrackListNavigation
import io.github.audiz.tracklist.TrackListScrollRequest
import io.github.audiz.util.AppLogger
import io.github.audiz.models.TrackLyrics
import io.github.audiz.search.SearchSuggestion
import io.github.audiz.search.SearchSuggestionType
import io.github.audiz.search.buildSearchSuggestions
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

enum class TrackPlaySource {
    PLAY,
    NEXT,
    PREV
}

enum class TracksListOrigin {
    HOME,
    SEARCH,
    FOLDER_BROWSER,
    MOBILE_PLAYER
}

class SearchViewModel(
    private val repository: MusicRepository = MusicRepository(),
    private val releaseOnCleared: Boolean = true
) : ViewModel() {

    internal val devices = PlaybackDevices()
    internal val desktops = DesktopPlayers()
    private var desktopConnectJob: Job? = null
    val isDesktopSelected get() = devices.selected.type == DeviceType.DESKTOP
    private val stationDirectory = io.github.audiz.api.StationDirectory(repository.context)
    val tvRemote = YnisonRemote(repository, ::currentTimeMillis)
    // Two activity compositions can briefly overlap when Android recreates the window.
    internal var visibleTvPlayers by mutableIntStateOf(0)
    private var tvRefresh by mutableIntStateOf(0)
    fun refreshTvDevices() { tvRefresh++ }
    var tvSnapshot by mutableStateOf<YnisonSnapshot?>(null)
        private set
    var tvMetadata by mutableStateOf<FullTrackInfo?>(null)
        private set
    val selectedTv: YnisonSnapshot?
        get() = devices.selectedTv(tvSnapshot)
    val tvTrack: FullTrackInfo?
        get() {
            val current = selectedTv ?: return null
            val id = current.trackId ?: return null
            return tvMetadata?.takeIf { it.id == id }
                ?: FullTrackInfo(id = id, title = current.title, durationMs = current.duration)
        }
    private var transferJob: Job? = null
    private var timerDevice by mutableStateOf<PlaybackDevice?>(null)
    private var tvSelectionJob: Job? = null

    private fun routeToTv(trackId: String, title: String, info: FullTrackInfo?, albumId: Long? = null): Boolean {
        if (!devices.remote) return false
        if (isDesktopSelected) {
            val id = info?.resolvedYandexTrackId() ?: trackId.substringBefore(':')
            val current = selectedSession
            val index = current.queue.indexOfFirst { it.id == id }
            if (index >= 0) {
                val tracks = current.queue
                launchDesktop(DesktopRequest("play", current.trackId, tracks = tracks, index = index.coerceAtLeast(0)))
            } else {
                val track = info?.copy(id = id) ?: FullTrackInfo(id = id, title = title)
                launchDesktop(DesktopRequest("play", current.trackId, tracks = listOf(desktopTrack(track))))
            }
            return true
        }
        if (devices.station) {
            val id = info?.resolvedYandexTrackId() ?: trackId.substringBefore(':')
            val queue = stationQueue
            val index = queue?.ordered?.indexOfFirst { it.id == id } ?: -1
            if (trackListCoordinator.isTvQueue && index >= 0) {
                stationQueues.select(index)
            } else if ((id.toLongOrNull() ?: 0) > 0) {
                val track = info?.copy(id = id) ?: FullTrackInfo(id, title = title)
                stationQueues.startList("Очередь", listOf(track), 0)
            } else showMessage("Этот трек доступен только на телефоне")
            return true
        }
        val current = selectedTv
        if (current == null || current.active?.id != devices.selected.id) {
            showMessage("Нет связи с телевизором. Выберите устройство в плеере")
            return true
        }
        val id = info?.resolvedYandexTrackId() ?: trackId.substringBefore(':')
        if ((id.toLongOrNull() ?: 0L) <= 0L) {
            showMessage("Этот файл доступен только на телефоне. Выберите «Этот телефон»")
            return true
        }
        tvSelectionJob?.cancel()
        if (tvQueue.selectOutsidePage(current, id)) return true
        tvSelectionJob = launchSafe {
            val track = info?.takeIf { it.durationMs > 0 } ?: tvRemote.metadata(id)
            if (selectedTv?.connection !== current.connection || selectedTv?.active?.id != current.active?.id) return@launchSafe
            tvRemote.send(current, TvCommand.Play(id, track?.title ?: title,
                albumId ?: track?.albums?.firstOrNull()?.id, track?.durationMs ?: 0))
            val confirmed = withTimeoutOrNull(6000) {
                tvRemote.snapshots.first { it?.active?.id == current.active?.id && it?.trackId == id && !it.paused }
            }
            if (confirmed == null && devices.remote) showMessage("Телевизор не подтвердил запуск трека")
        }
        return true
    }

    private val scope: CoroutineScope = if (releaseOnCleared) {
        viewModelScope
    } else {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        AppLogger.e("SearchViewModel", "❌ Uncaught coroutine exception: ${throwable.message}")
    }

    private fun launchSafe(block: suspend CoroutineScope.() -> Unit): Job {
        return scope.launch(Dispatchers.Main.immediate + coroutineExceptionHandler) {
            try {
                block()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppLogger.e("SearchViewModel", "❌ Error in safe coroutine: ${t.message}")
            }
        }
    }

    var searchQuery by mutableStateOf("")
    var isLoading by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
    var searchResult by mutableStateOf<YandexMusicResponse?>(null)
        private set
    var searchSessionId by mutableLongStateOf(0L)
        private set

    // 📊 Список уже загруженных детальных треков (делегирован в TrackListCoordinator)
    val loadedTracks: androidx.compose.runtime.snapshots.SnapshotStateList<FullTrackInfo>
        get() = trackListCoordinator.loadedTracks

    // 📁 Флаг экрана плейлиста загруженной музыки (локальные файлы на диске)
    var isDownloadedTracksScreen: Boolean
        get() = trackListCoordinator.isDownloadedTracksScreen
        set(value) { trackListCoordinator.isDownloadedTracksScreen = value }

    // 📋 Флаг видимости экрана списка треков / активной очереди (Экран Б)
    private var _isTracksListVisible = mutableStateOf(loadAppConfig(AppConfigKeys.TRACKS_LIST_VISIBLE) == "true")
    var isTracksListVisible: Boolean
        get() = _isTracksListVisible.value
        set(value) {
            _isTracksListVisible.value = value
            saveAppConfig(AppConfigKeys.TRACKS_LIST_VISIBLE, value.toString())
        }

    // 📁 Контекст текущего открытого проводника по локальным папкам (для возврата в ту же папку)
    var activeBrowsedFolderSource: CustomMediaSource?
        get() = trackListCoordinator.activeBrowsedFolderSource
        set(value) { trackListCoordinator.activeBrowsedFolderSource = value }
    var activeBrowsedFolderPath: String?
        get() = trackListCoordinator.activeBrowsedFolderPath
        set(value) { trackListCoordinator.activeBrowsedFolderPath = value }
    var tracksListOrigin: TracksListOrigin
        get() = trackListCoordinator.tracksListOrigin
        set(value) { trackListCoordinator.tracksListOrigin = value }

    fun resetBrowsedFolder() = trackListCoordinator.resetBrowsedFolder()

    // 🎵 Источник текущей активной очереди треков
    var activeQueueSource: CustomMediaSource?
        get() = trackListCoordinator.activeQueueSource
        set(value) { trackListCoordinator.activeQueueSource = value }
    var activeQueueFolderPath: String?
        get() = trackListCoordinator.activeQueueFolderPath
        set(value) { trackListCoordinator.activeQueueFolderPath = value }
    var activeQueueFolderName: String?
        get() = trackListCoordinator.activeQueueFolderName
        set(value) { trackListCoordinator.activeQueueFolderName = value }

    // 🎵 Персональные плейлисты (Плейлист дня, Премьера, Дежавю и т.д.)
    val personalPlaylists: androidx.compose.runtime.snapshots.SnapshotStateList<io.github.audiz.models.PersonalPlaylistItemData>
        get() = playlistManager.personalPlaylists
    val isPersonalPlaylistsLoading: Boolean
        get() = playlistManager.isPersonalPlaylistsLoading

    // 📁 Персональные локальные оффлайн-плейлисты (на диске)
    val localPlaylists: androidx.compose.runtime.snapshots.SnapshotStateList<LocalPlaylist>
        get() = playlistManager.localPlaylists
    val isLocalPlaylistsLoading: Boolean
        get() = playlistManager.isLocalPlaylistsLoading

    // ☁️ Пользовательские плейлисты из Яндекс Музыки
    val userPlaylists: androidx.compose.runtime.snapshots.SnapshotStateList<PlaylistInfo>
        get() = playlistManager.userPlaylists
    val isUserPlaylistsLoading: Boolean
        get() = playlistManager.isUserPlaylistsLoading
    var currentOpenUserPlaylist: PlaylistInfo?
        get() = if (trackListNavigation.isPreview) trackListCoordinator.viewedUserPlaylist else playlistManager.currentOpenUserPlaylist
        set(value) { playlistManager.currentOpenUserPlaylist = value }

    // ☁️ Кеш идентификаторов треков пользовательских плейлистов Яндекс (kind -> Set<trackId>)
    val userPlaylistsTrackIds: androidx.compose.runtime.snapshots.SnapshotStateMap<Long, Set<String>>
        get() = playlistManager.userPlaylistsTrackIds

    var currentScreenTitle: String
        get() = trackListCoordinator.currentScreenTitle
        set(value) { trackListCoordinator.currentScreenTitle = value }

    // 🔀 Режим перемешивания (Shuffle) и повтора (Repeat) — делегируется в PlaybackManager
    val isShuffleEnabled: Boolean
        get() = playbackManager.isShuffleEnabled

    fun toggleShuffle() {
        playbackManager.toggleShuffle()
    }

    val playerRepeatMode: RepeatMode3
        get() = playbackManager.repeatMode

    fun toggleRepeatMode(): RepeatMode3 = playbackManager.toggleRepeatMode()

    // 📜 Список всех ID треков, которые нужно загрузить частями
    val allTrackIds: List<String>
        get() = trackListCoordinator.allTrackIds
    val totalTracksCount: Int
        get() = trackListCoordinator.totalTracksCount

    val isLoadingAllPages: Boolean
        get() = trackListCoordinator.isLoadingAllPages

    val canLoadMore: Boolean
        get() = trackListCoordinator.canLoadMore

    // 🔥 СОСТОЯНИЯ ДЛЯ СКАЧИВАНИЯ ТРЕКОВ (Делегированы в DownloadManager):
    val downloadingTrackId: String? get() = downloadManager.downloadingTrackId
    val isTrackDownloading: Boolean get() = downloadManager.isTrackDownloading
    val downloadVersion: Int get() = downloadManager.downloadVersion

    // 🔧 Текущий OAuth access_token (виден из GUI для редактирования)
    val currentAccessToken: String
        get() = settingsManager.currentAccessToken

    var currentSessionCookie: String
        get() = settingsManager.currentSessionCookie
        set(value) { settingsManager.currentSessionCookie = value }

    // 🌊 Свойства Моей Волны (Делегированы в WaveManager):
    val ynisonWaveSessionId: String? get() = waveManager.ynisonWaveSessionId
    val isFetchingYnison: Boolean get() = waveManager.isFetchingYnison
    val ynisonHost: String? get() = waveManager.ynisonHost
    val ynisonError: String? get() = waveManager.ynisonError
    val waveRadioSessionId: String? get() = waveManager.waveRadioSessionId
    val waveBatchId: String? get() = waveManager.waveBatchId
    val waveTracks: androidx.compose.runtime.snapshots.SnapshotStateList<FullTrackInfo> get() = waveManager.waveTracks
    val waveCurrentIndex: Int get() = waveManager.waveCurrentIndex
    val isWaveMode: Boolean get() = waveManager.isWaveMode
    val isWaveLoading: Boolean get() = waveManager.isWaveLoading
    val activeWaveTrack: FullTrackInfo? get() = waveManager.activeWaveTrack
    val currentWaveTrack: FullTrackInfo? get() = waveManager.currentWaveTrack
    internal val playerWaveTrack: FullTrackInfo?
        get() = PlaybackQueueManager.matchingWaveTrack(playerTrackId, currentWaveTrack)
    val wavePastTracks: androidx.compose.runtime.snapshots.SnapshotStateList<FullTrackInfo> get() = waveManager.wavePastTracks
    val waveFutureTracks: androidx.compose.runtime.snapshots.SnapshotStateList<FullTrackInfo> get() = waveManager.waveFutureTracks
    val currentWaveTitle: String? get() = waveManager.currentWaveTitle
    val currentWaveSeeds: List<String> get() = waveManager.currentWaveSeeds
    val recentThematicWaves: List<ThematicWavePreset> get() = waveManager.recentThematicWaves
    val defaultThematicWaves: List<ThematicWavePreset> get() = waveManager.defaultThematicWaves
    val thematicWavePresets: List<ThematicWavePreset> get() = WaveManager.ALL_STYLE_PRESETS

    // 🔑 Сервис авторизации:
    val cookieService: YandexCookieService get() = settingsManager.cookieService
    val isExchangingToken: Boolean get() = settingsManager.isExchangingToken
    var authStatusMessage: String?
        get() = settingsManager.authStatusMessage
        set(value) { settingsManager.authStatusMessage = value }
    private val messageEvents = Channel<String>(Channel.CONFLATED)
    val messages = messageEvents.receiveAsFlow()

    private fun showMessage(message: String) {
        messageEvents.trySend(message)
    }

    var storageStatusMessage: String?
        get() = settingsManager.storageStatusMessage
        set(value) { settingsManager.storageStatusMessage = value }

    // 👑 Статус подписки Яндекс Плюс:
    val hasPlusSubscription: Boolean? get() = settingsManager.hasPlusSubscription
    fun refreshPlusSubscription() {
        launchSafe { settingsManager.checkPlusSubscription() }
    }

    // 🎚️ Качество скачивания ("1" = low, "2" = high)
    val selectedQuality: String
        get() = settingsManager.selectedQuality

    // 🎨 Тема (Dark, Light, System)
    val appTheme: String
        get() = settingsManager.appTheme

    // 🎨 Стиль оформления (Classic, Liquid Glass)
    val appDesignStyle: io.github.audiz.ui.AppDesignStyle
        get() = settingsManager.appDesignStyle

    // 🌊 Стиль живого фона плеера
    val playerSnow get() = settingsManager.playerSnow
    fun savePlayerSnow(enabled: Boolean) = settingsManager.savePlayerSnow(enabled)

    val inkFrameRate get() = settingsManager.inkFrameRate
    fun saveInkFrameRate(value: InkFrameRate) = settingsManager.saveInkFrameRate(value)

    val inkQuality get() = settingsManager.inkQuality
    fun saveInkQuality(value: InkQuality) = settingsManager.saveInkQuality(value)

    val playerBackgroundStyle: io.github.audiz.ui.PlayerBackgroundStyle
        get() = settingsManager.playerBackgroundStyle

    // 🎨 Акцентный цвет интерфейса
    val accentColor: String
        get() = settingsManager.accentColor

    fun saveQuality(quality: String) {
        settingsManager.saveQuality(quality)
    }

    fun saveTheme(theme: String) {
        settingsManager.saveTheme(theme)
    }

    fun saveDesignStyle(style: io.github.audiz.ui.AppDesignStyle) {
        settingsManager.saveDesignStyle(style)
    }

    fun savePlayerBackgroundStyle(style: io.github.audiz.ui.PlayerBackgroundStyle) {
        settingsManager.savePlayerBackgroundStyle(style)
    }

    fun saveAccentColor(color: String) {
        settingsManager.saveAccentColor(color)
    }

    // 📱 Режим интерфейса (Auto, Mobile, Desktop)
    val uiMode: String
        get() = settingsManager.uiMode

    fun saveUiMode(mode: String) {
        settingsManager.saveUiMode(mode)
    }

    val isMobileUi: Boolean
        get() = settingsManager.isMobileUi

    // 💾 Сохранять треки на диск при воспроизведении (Record to disk):
    val isRecordToDiskActive: Boolean get() = downloadManager.isRecordToDiskActive
    fun toggleRecordToDisk(active: Boolean = !isRecordToDiskActive) = downloadManager.toggleRecordToDisk(active)

    // 🐕 Детектор зависаний UI (Watchdog)
    val isUiWatchdogActive: Boolean get() = settingsManager.isUiWatchdogEnabled
    fun toggleUiWatchdog(active: Boolean = !isUiWatchdogActive) = settingsManager.toggleUiWatchdog(active)

    // 🤖 Маркировка ИИ-контента (Slopless)
    val showAiLabels: Boolean get() = settingsManager.showAiLabels
    fun saveShowAiLabels(enabled: Boolean) {
        settingsManager.saveShowAiLabels(enabled)
        aiLabelingManager.updateEnabled(enabled)
    }

    fun toggleAiLabels(enabled: Boolean = !settingsManager.showAiLabels) {
        saveShowAiLabels(enabled)
    }

    val skipAiTracksInWave: Boolean get() = settingsManager.skipAiTracksInWave
    fun saveSkipAiTracksInWave(enabled: Boolean) {
        settingsManager.saveSkipAiTracksInWave(enabled)
        waveManager.onSkipAiTracksSettingChanged(enabled)
        playbackManager.refreshUpNextPreload()
    }

    val skipTrackSilence: Boolean get() = settingsManager.skipTrackSilence
    fun saveSkipTrackSilence(enabled: Boolean) {
        settingsManager.saveSkipTrackSilence(enabled)
        playbackManager.changeSkipTrackSilence(enabled)
    }

    // 📂 Приоритет пользовательских папок и нечёткий поиск локальных совпадений
    val prioritizeCustomLocalSources: Boolean get() = settingsManager.prioritizeCustomLocalSources
    fun savePrioritizeCustomLocalSources(enabled: Boolean) {
        settingsManager.savePrioritizeCustomLocalSources(enabled)
        trackSourceOverrideManager.notifySourcesUpdated()
        playbackManager.refreshUpNextPreload()
    }

    val fuzzyLocalMatching: Boolean get() = settingsManager.fuzzyLocalMatching
    fun saveFuzzyLocalMatching(enabled: Boolean) {
        settingsManager.saveFuzzyLocalMatching(enabled)
        trackSourceOverrideManager.notifySourcesUpdated()
        playbackManager.refreshUpNextPreload()
    }

    // 🛡️ Разблокировка треков и обход цензуры (FckCensor)
    val fckCensorRegistry: io.github.audiz.api.FckCensorRegistry get() = repository.fckCensorRegistry
    val enableCensorBypass: Boolean get() = settingsManager.enableCensorBypass
    val isCensorBypassRefreshing: Boolean get() = censorBypassManager.isRefreshing
    val censorBypassStatus: String get() = censorBypassManager.formatStatusSummary()
    val showSourceBadges: Boolean get() = settingsManager.showSourceBadges

    fun saveEnableCensorBypass(enabled: Boolean) {
        settingsManager.saveEnableCensorBypass(enabled)
        censorBypassManager.updateEnabled(enabled)
        trackSourceOverrideManager.notifySourcesUpdated()
        playbackManager.refreshUpNextPreload()
    }

    fun saveShowSourceBadges(enabled: Boolean) {
        settingsManager.saveShowSourceBadges(enabled)
        trackSourceOverrideManager.updateShowBadges(enabled)
    }

    fun refreshCensorBypass() {
        censorBypassManager.refreshNow(force = true)
    }

    fun setTrackSourceMode(trackId: String, mode: io.github.audiz.censor.TrackSourceMode) {
        if (mode == io.github.audiz.censor.TrackSourceMode.AUTO) {
            trackSourceOverrideManager.clearOverride(trackId)
        } else {
            val prev = trackSourceOverrideManager.getOverride(trackId)
            trackSourceOverrideManager.setOverride(
                trackId,
                io.github.audiz.censor.TrackSourceOverride(
                    mode = mode,
                    customLocalPath = prev?.customLocalPath,
                    customLocalLabel = prev?.customLocalLabel
                )
            )
        }
    }

    fun setTrackCustomLocalFile(trackId: String, rawFilePath: String) {
        val cleanPath = rawFilePath.trim().removePrefix("local:")
        if (cleanPath.isBlank()) return
        val fileName = cleanPath.replace('\\', '/').substringAfterLast('/')
        trackSourceOverrideManager.setOverride(
            trackId,
            io.github.audiz.censor.TrackSourceOverride(
                mode = io.github.audiz.censor.TrackSourceMode.LOCAL_FILE,
                customLocalPath = cleanPath,
                customLocalLabel = fileName.ifBlank { null }
            )
        )
    }

    fun clearTrackSourceOverride(trackId: String) {
        trackSourceOverrideManager.clearOverride(trackId)
    }

    private fun reapplyFckCensorToActiveLists() {
        val registry = repository.fckCensorRegistry
        if (!registry.isActive()) return
        trackListNavigation.allLists().forEach { coordinator ->
            val list = coordinator.loadedTracks
            for (i in list.indices) {
                val orig = list[i]
                val spoofed = registry.spoofFullTrackInfo(orig)
                if (spoofed != orig) {
                    list[i] = spoofed
                }
            }
        }
        val waveList = waveManager.waveTracks
        for (i in waveList.indices) {
            val orig = waveList[i]
            val spoofed = registry.spoofFullTrackInfo(orig)
            if (spoofed != orig) {
                waveList[i] = spoofed
            }
        }
        searchResult?.let { sr ->
            val spoofedSearch = registry.spoofSearchResponse(sr)
            if (spoofedSearch != sr) {
                searchResult = spoofedSearch
            }
        }
        val activeTrackId = playbackManager.trackId
        if (!activeTrackId.isNullOrBlank()) {
            val activeInfo = playbackManager.findTrackInfo(activeTrackId)
            val spoofed = activeInfo?.let { registry.spoofFullTrackInfo(it) }
                ?: registry.synthesizeFullTrackInfo(activeTrackId)
            if (spoofed != null &&
                (spoofed.title != playbackManager.trackTitle ||
                    spoofed.effectiveCoverUri != playbackManager.coverUri)
            ) {
                playbackManager.refreshRestoredTrackMetadata(spoofed)
            }
        }
    }

    /** Проверяет, сохранен ли текущий воспроизводимый трек в библиотеке на диске */
    val isCurrentTrackSavedToDisk: Boolean get() = downloadManager.isCurrentTrackSavedToDisk

    /** Проверяет, идет ли скачивание текущего трека в библиотеку прямо сейчас */
    val isCurrentTrackSavingToDisk: Boolean get() = downloadManager.isCurrentTrackSavingToDisk

    private val pendingDislikeSkipTrackIds = mutableSetOf<String>()
    private val pendingPermanentDeletePaths = mutableSetOf<String>()

    fun resolveTrackOrigin(track: FullTrackInfo): TrackOrigin {
        @Suppress("UNUSED_VARIABLE")
        val v = downloadVersion
        val explicitYandex = track.yandexTrackId?.trim()?.removePrefix("local:")?.substringBefore(":")
            ?.takeIf { it.isNotBlank() && !isLocalTrackId(it) }
        if (explicitYandex != null) return TrackOrigin.YANDEX_DOWNLOADED

        if (!isLocalTrackId(track.id) && (track.realId == null || !isLocalTrackId(track.realId))) {
            val artist = track.artists.joinToString { it.name }
            return if (downloadManager.peekTrackDownloaded(artist, track.title)) {
                TrackOrigin.YANDEX_DOWNLOADED
            } else {
                TrackOrigin.YANDEX_ONLINE
            }
        }

        val rawPath = (track.realId ?: track.id).removePrefix("local:")
        val storagePath = settingsManager.musicStoragePath.trim()
        if (storagePath.isNotBlank() && rawPath.isNotBlank()) {
            if (!localTrackResolver.peekDownloadedYandexId(rawPath).isNullOrBlank()) {
                return TrackOrigin.YANDEX_DOWNLOADED
            }
        }
        return TrackOrigin.LOCAL_FILE
    }

    val currentTrackOrigin: TrackOrigin
        get() {
            @Suppress("UNUSED_VARIABLE")
            val v = downloadVersion
            val info = getCurrentPlayingTrackInfo()
            if (info != null) return resolveTrackOrigin(info)
            val id = playerTrackId ?: currentWaveTrack?.id ?: return TrackOrigin.YANDEX_ONLINE
            return if (isLocalTrackId(id)) TrackOrigin.LOCAL_FILE
            else if (isCurrentTrackSavedToDisk) TrackOrigin.YANDEX_DOWNLOADED
            else TrackOrigin.YANDEX_ONLINE
        }

    val isCurrentTrackLocalFile: Boolean
        get() = currentTrackOrigin == TrackOrigin.LOCAL_FILE

    /** Проверяет, является ли текущий воспроизводимый трек сторонним локальным файлом */
    val isCurrentTrackLocal: Boolean
        get() = currentTrackOrigin == TrackOrigin.LOCAL_FILE

    /** Проверяет, активна ли для текущего трека локальная подмена («ЛОК») из «Моих папок» или вручную */
    val isCurrentTrackLocalSubstituted: Boolean
        get() {
            if (currentTrackOrigin == TrackOrigin.LOCAL_FILE) return false
            val info = getCurrentPlayingTrackInfo() ?: currentWaveTrack
            val tid = info?.resolvedYandexTrackId() ?: playerTrackId ?: currentWaveTrack?.id
            val title = playerTrackTitle.ifBlank { info?.title ?: "" }
            val artist = playerArtistName.ifBlank { info?.artists?.joinToString(", ") { it.name } ?: "" }
            val albumId = playerAlbumId ?: info?.albums?.firstOrNull()?.id
            return trackSourceOverrideManager.resolveTrackStatus(
                trackId = tid,
                title = title,
                artist = artist,
                albumId = albumId,
                activeLocalMatch = playbackManager.currentLocalMatch
            ).isLocalSubstituted
        }

    var requestedTrackSourceDialog by mutableStateOf<FullTrackInfo?>(null)
        private set

    fun dismissRequestedTrackSourceDialog() {
        requestedTrackSourceDialog = null
    }

    /** Скачать текущий онлайн-трек на диск или удалить его скачанную копию. */
    fun toggleCurrentTrackSaveOrDelete() {
        val info = getCurrentPlayingTrackInfo() ?: currentWaveTrack ?: return
        if (currentTrackOrigin == TrackOrigin.LOCAL_FILE) return
        val activeLocalMatch = playbackManager.currentLocalMatch
        val yandexId = info.resolvedYandexTrackId() ?: info.id
        val title = playerTrackTitle.ifBlank { info.title }
        val artist = playerArtistName.ifBlank { info.artists.joinToString { it.name } }
        val cover = info.effectiveCoverUri ?: playerCoverUri
        val knownDownloadPath = (info.realId ?: info.id).takeIf {
            isLocalTrackId(it) && currentTrackOrigin == TrackOrigin.YANDEX_DOWNLOADED
        }?.let { resolveLocalPath(it) }
            ?: currentPlayingFilePath?.takeIf { currentTrackOrigin == TrackOrigin.YANDEX_DOWNLOADED }
        scope.launch {
            val (status, copyPath) = withContext(DispatcherIO) {
                val status = trackSourceOverrideManager.resolveTrackStatus(info, activeLocalMatch, allowIndexLoad = true)
                status to downloadManager.getDownloadedCopyPath(artist, title, status.customLocalPath, knownDownloadPath)
            }
            if (copyPath != null) {
                downloadManager.deleteTrack(yandexId, title, artist, downloadedCopyPath = copyPath)
            } else if (status.isLocalSubstituted) {
                requestedTrackSourceDialog = info
            } else {
                downloadManager.downloadTrack(
                    trackId = yandexId,
                    trackTitle = title,
                    artistName = artist,
                    albumTitle = info.albums.firstOrNull()?.title,
                    year = info.albums.firstOrNull()?.year?.toString(),
                    coverUri = cover
                )
            }
        }
    }

    // 📤 Поделиться треком:
    var isSharingTrack by mutableStateOf(false)
        private set

    /** Поделиться текущим воспроизводимым треком через мессенджер (без скачивания на диск) */
    fun shareCurrentTrack() {
        val trackId = playerTrackId ?: currentWaveTrack?.id ?: return
        val title = playerTrackTitle.ifBlank { playerWaveTrack?.title ?: "" }
        val artist = playerArtistName.ifBlank { playerWaveTrack?.artists?.joinToString { it.name } ?: "" }
        val albumId = playerAlbumId ?: playerWaveTrack?.albums?.firstOrNull()?.id

        // Если файл уже скачан или играет с диска — передаем его путь.
        // Иначе трек НЕ скачиваем на диск, передаем пустую строку (отправляется текстовая ссылка).
        val existingFilePath = currentPlayingFilePath?.takeIf { localFileExists(it) }
            ?: downloadManager.getDownloadedTrackPath(artist, title)

        try {
            shareTrackFile(
                filePath = existingFilePath ?: "",
                title = title,
                artist = artist,
                trackId = trackId,
                albumId = albumId
            )
            showMessage("📋 Ссылка на трек скопирована в буфер обмена")
        } catch (e: Exception) {
            errorMessage = "Ошибка при отправке трека: ${e.message}"
        }
    }

    // 📂 Путь хранения музыки (настраиваемый)
    val musicStoragePath: String
        get() = settingsManager.musicStoragePath

    // ❤️ Список ID лайкнутых треков ("Мне нравится")
    val likedTrackIds: androidx.compose.runtime.snapshots.SnapshotStateSet<String> get() = playlistManager.likedTrackIds

    // 💔 Список ID треков в дизлайках
    val dislikedTrackIds: androidx.compose.runtime.snapshots.SnapshotStateSet<String> get() = playlistManager.dislikedTrackIds

    private fun isTrackFromLocalFile(track: FullTrackInfo): Boolean {
        val explicitYandex = track.yandexTrackId?.trim()?.removePrefix("local:")?.substringBefore(":")
            ?.takeIf { it.isNotBlank() && !isLocalTrackId(it) }
        if (explicitYandex != null) return false

        if (!isLocalTrackId(track.id) && (track.realId == null || !isLocalTrackId(track.realId))) {
            return false
        }

        val rawPath = (track.realId ?: track.id).removePrefix("local:")
        val storagePath = settingsManager.musicStoragePath.trim()
        if (storagePath.isNotBlank() && rawPath.isNotBlank()) {
            val index = loadYandexTrackIndex(storagePath)
            val norm = rawPath.replace('\\', '/')
            val indexedId = index[norm] ?: index[rawPath]
            if (!indexedId.isNullOrBlank()) return false
        }
        return true
    }

    fun isTrackLiked(track: FullTrackInfo): Boolean {
        return if (isTrackFromLocalFile(track)) {
            playlistManager.isLocalTrackLiked(track.realId ?: track.id)
        } else {
            val yandexId = track.resolvedYandexTrackId() ?: track.id
            playlistManager.isTrackLiked(yandexId)
        }
    }

    /** Проверяет, лайкнут ли текущий воспроизводимый трек */
    val isCurrentTrackLiked: Boolean
        get() {
            val info = getCurrentPlayingTrackInfo()
            if (info != null) return isTrackLiked(info)
            val id = playerTrackId ?: currentWaveTrack?.id ?: return false
            return playlistManager.isTrackLiked(id)
        }

    /** Проверяет, дизлайкнут ли текущий воспроизводимый трек */
    val isCurrentTrackDisliked: Boolean
        get() {
            if (currentTrackOrigin == TrackOrigin.LOCAL_FILE) return false
            val info = getCurrentPlayingTrackInfo()
            val yandexId = info?.resolvedYandexTrackId() ?: playerTrackId ?: currentWaveTrack?.id ?: return false
            return playlistManager.isTrackDisliked(yandexId)
        }

    /** 🎵 Проверяет, содержится ли текущий воспроизводимый трек хотя бы в одном плейлисте (локальном или облачном) */
    val isCurrentTrackInPlaylist: Boolean
        get() {
            val track = getCurrentPlayingTrackInfo() ?: return false
            return isTrackInAnyPlaylist(track)
        }

    /** 🔢 Количество плейлистов, в которых содержится текущий воспроизводимый трек */
    val currentTrackPlaylistsCount: Int
        get() {
            val track = getCurrentPlayingTrackInfo() ?: return 0
            return getTrackPlaylistsCount(track)
        }

    /** 🔄 Версия состояния плейлистов (для реактивного обновления UI при добавлении/удалении треков) */
    val playlistsVersion: Long get() = playlistManager.playlistsVersion

    fun likeYandexTrack(
        trackId: String,
        albumId: Long? = null,
        title: String = "",
        artist: String = "",
        coverUri: String? = null
    ) {
        val cleanId = trackId.removePrefix("local:").substringBefore(":")
        if (cleanId.isBlank() || isLocalTrackId(cleanId)) return
        playlistManager.setYandexTrackLiked(cleanId, albumId, liked = true)
        if (isWaveMode && currentWaveTrack?.let { PlaybackQueueManager.isSameTrack(it, cleanId) } == true) {
            waveManager.sendWaveTrackFeedback("like", currentWaveTrack)
        }
        if (playerTrackId?.let { PlaybackQueueManager.isSameTrackId(it, cleanId) } == true) {
            playbackManager.systemMediaControls.updateLikedState(true)
        }
        val info = playbackManager.findTrackInfo(cleanId)
        val effTitle = title.ifBlank { info?.title ?: "" }
        val effArtist = artist.ifBlank { info?.artists?.joinToString { it.name } ?: "" }
        if (downloadManager.isRecordToDiskActive && effTitle.isNotBlank() && !downloadManager.isTrackDownloaded(effArtist, effTitle)) {
            downloadManager.downloadTrack(
                trackId = cleanId,
                trackTitle = effTitle,
                artistName = effArtist,
                albumTitle = info?.albums?.firstOrNull()?.title,
                year = info?.albums?.firstOrNull()?.year?.toString(),
                coverUri = coverUri ?: info?.effectiveCoverUri,
                queueIfBusy = true
            )
        }
    }

    fun unlikeYandexTrack(
        trackId: String,
        albumId: Long? = null,
        title: String = "",
        artist: String = "",
        deleteDownloadedFile: Boolean = false
    ) {
        val cleanId = trackId.removePrefix("local:").substringBefore(":")
        if (cleanId.isBlank() || isLocalTrackId(cleanId)) return
        playlistManager.setYandexTrackLiked(cleanId, albumId, liked = false)
        if (isWaveMode && currentWaveTrack?.let { PlaybackQueueManager.isSameTrack(it, cleanId) } == true) {
            waveManager.sendWaveTrackFeedback("unlike", currentWaveTrack)
        }
        if (playerTrackId?.let { PlaybackQueueManager.isSameTrackId(it, cleanId) } == true) {
            playbackManager.systemMediaControls.updateLikedState(false)
        }
        trackListNavigation.allLists().forEach { list ->
            if (list.isLikesPlaylistScreen) list.removeTrack(cleanId)
        }
        if (deleteDownloadedFile) {
            val info = playbackManager.findTrackInfo(cleanId)
            val effTitle = title.ifBlank { info?.title ?: "" }
            val effArtist = artist.ifBlank { info?.artists?.joinToString { it.name } ?: "" }
            val targetIdForDelete = info?.realId?.takeIf { isLocalTrackId(it) } ?: cleanId
            downloadManager.deleteTrack(targetIdForDelete, effTitle, effArtist)
        }
    }

    fun toggleLocalFileLike(track: FullTrackInfo) {
        val pathKey = (track.realId ?: track.id).removePrefix("local:")
        val newLiked = !playlistManager.isLocalTrackLiked(pathKey)
        playlistManager.setLocalTrackLiked(pathKey, newLiked)
        if (!newLiked) {
            trackListNavigation.allLists().forEach { list ->
                if (list.isLikesPlaylistScreen) list.removeTrack(track.id)
            }
        }
        if (playerTrackId?.let { PlaybackQueueManager.isSameTrackId(it, track.id) } == true) {
            playbackManager.systemMediaControls.updateLikedState(newLiked)
        }
    }

    fun dislikeYandexTrack(
        trackId: String,
        albumId: Long? = null,
        title: String = "",
        artist: String = "",
        deleteIfDownloaded: Boolean = false
    ) {
        val cleanId = trackId.removePrefix("local:").substringBefore(":")
        if (cleanId.isBlank() || isLocalTrackId(cleanId)) return
        val wasLiked = playlistManager.isTrackLiked(cleanId)
        playlistManager.setYandexTrackDisliked(cleanId, albumId, disliked = true, alsoUnlike = true)
        if (wasLiked) {
            trackListNavigation.allLists().forEach { list ->
                if (list.isLikesPlaylistScreen) list.removeTrack(cleanId)
            }
        }
        if (playerTrackId?.let { PlaybackQueueManager.isSameTrackId(it, cleanId) } == true) {
            playbackManager.systemMediaControls.updateLikedState(false)
        }
        val isCurrent = (playerTrackId ?: currentWaveTrack?.id)?.let {
            PlaybackQueueManager.isSameTrackId(it, cleanId) || it == trackId
        } == true
        if (deleteIfDownloaded) {
            val info = playbackManager.findTrackInfo(cleanId)
            val effTitle = title.ifBlank { info?.title ?: "" }
            val effArtist = artist.ifBlank { info?.artists?.joinToString { it.name } ?: "" }
            val targetIdForDelete = info?.realId?.takeIf { isLocalTrackId(it) } ?: cleanId
            pendingDislikeSkipTrackIds.add(cleanId)
            if (isCurrent && isWaveMode) {
                waveManager.sendWaveTrackFeedback("dislike", currentWaveTrack)
            }
            downloadManager.deleteTrack(targetIdForDelete, effTitle, effArtist)
            return
        }
        if (isCurrent) {
            if (isWaveMode) {
                waveManager.dislikeCurrentWaveTrack { stopPlayback() }
            } else {
                val hasAllowed = trackListNavigation.active.loadedTracks.any {
                    !PlaybackQueueManager.isSameTrack(it, cleanId) && !playlistManager.isTrackDisliked(it.id)
                }
                if (hasAllowed) {
                    playNextTrack()
                } else {
                    stopPlayback()
                    showMessage("В очереди не осталось треков без дизлайка")
                }
            }
        }
    }

    fun undislikeYandexTrack(trackId: String, albumId: Long? = null) {
        val cleanId = trackId.removePrefix("local:").substringBefore(":")
        if (cleanId.isBlank() || isLocalTrackId(cleanId)) return
        playlistManager.setYandexTrackDisliked(cleanId, albumId, disliked = false, alsoUnlike = false)
    }

    fun deleteLocalTrackPermanently(track: FullTrackInfo) {
        val rawPath = (track.realId ?: track.id).removePrefix("local:")
        if (rawPath.isNotBlank()) {
            pendingPermanentDeletePaths.add(rawPath.replace('\\', '/'))
        }
        val artist = track.artists.joinToString { it.name }
        downloadManager.deleteTrack(track.id, track.title, artist)
    }

    /** Переключить лайк для текущего воспроизводимого трека (без подтверждения — используется в системной шторке) */
    fun toggleLikeCurrentTrack() {
        val info = getCurrentPlayingTrackInfo()
        if (currentTrackOrigin == TrackOrigin.LOCAL_FILE) {
            if (info != null) toggleLocalFileLike(info)
            return
        }
        val yandexId = info?.resolvedYandexTrackId() ?: playerTrackId ?: currentWaveTrack?.id ?: return
        val albumId = playerAlbumId ?: info?.albums?.firstOrNull()?.id ?: playerWaveTrack?.albums?.firstOrNull()?.id
        val title = playerTrackTitle.ifBlank { info?.title ?: "" }
        val artist = playerArtistName.ifBlank { info?.artists?.joinToString { it.name } ?: "" }
        if (playlistManager.isTrackLiked(yandexId)) {
            unlikeYandexTrack(yandexId, albumId, title, artist, deleteDownloadedFile = false)
        } else {
            likeYandexTrack(yandexId, albumId, title, artist, info?.effectiveCoverUri ?: playerCoverUri)
        }
    }

    /** Всегда поставить дизлайк текущему онлайн-треку и переключить на следующий (из системной шторки) */
    fun dislikeCurrentTrackAndSkip() {
        if (currentTrackOrigin == TrackOrigin.LOCAL_FILE) return
        val info = getCurrentPlayingTrackInfo()
        val yandexId = info?.resolvedYandexTrackId() ?: playerTrackId ?: currentWaveTrack?.id ?: return
        val albumId = playerAlbumId ?: info?.albums?.firstOrNull()?.id ?: playerWaveTrack?.albums?.firstOrNull()?.id
        val title = playerTrackTitle.ifBlank { info?.title ?: "" }
        val artist = playerArtistName.ifBlank { info?.artists?.joinToString { it.name } ?: "" }
        dislikeYandexTrack(yandexId, albumId, title, artist, deleteIfDownloaded = false)
    }

    /** Переключить дизлайк для текущего воспроизводимого трека */
    fun toggleDislikeCurrentTrack() {
        if (currentTrackOrigin == TrackOrigin.LOCAL_FILE) return
        val info = getCurrentPlayingTrackInfo()
        val yandexId = info?.resolvedYandexTrackId() ?: playerTrackId ?: currentWaveTrack?.id ?: return
        val albumId = playerAlbumId ?: info?.albums?.firstOrNull()?.id ?: playerWaveTrack?.albums?.firstOrNull()?.id
        if (playlistManager.isTrackDisliked(yandexId)) {
            undislikeYandexTrack(yandexId, albumId)
        } else {
            val title = playerTrackTitle.ifBlank { info?.title ?: "" }
            val artist = playerArtistName.ifBlank { info?.artists?.joinToString { it.name } ?: "" }
            dislikeYandexTrack(yandexId, albumId, title, artist, deleteIfDownloaded = false)
        }
    }

    /** Загрузить и обновить список всех лайкнутых и дизлайкнутых треков пользователя в фоне */
    fun syncLikedTrackIds() {
        playlistManager.syncLikedTrackIds()
        playlistManager.syncDislikedTrackIds()
    }

    // ⚙️ МЕНЕДЖЕР НАСТРОЕК И ТОКЕНОВ:
    internal val homeOrder by lazy { io.github.audiz.ui.HomeOrder() }

    val settingsManager: SettingsManager = SettingsManager(
        repository = repository,
        onTokenUpdated = { _ ->
            playlistManager.syncLikedTrackIds()
            playlistManager.syncDislikedTrackIds()
            playlistManager.loadPersonalPlaylists()
            playlistManager.loadUserPlaylists()
            loadInitialWave(autoPlay = false)
            refreshPlusSubscription()
        },
        onStoragePathUpdated = { _ ->
            playlistManager.loadPersonalPlaylists()
            playlistManager.loadUserPlaylists()
            playlistManager.loadLocalPlaylistsFromDisk()
            playlistManager.loadLocalLikedPathsFromDisk()
        }
    )

    // 🤖 МЕНЕДЖЕР МАРКИРОВКИ ИИ-КОНТЕНТА (Slopless):
    val aiLabelingManager: io.github.audiz.ai.AiLabelingManager = io.github.audiz.ai.AiLabelingManager(
        scope = scope,
        sloplessClient = repository.sloplessClient,
        initialEnabled = settingsManager.showAiLabels
    )

    // 🛡️ МЕНЕДЖЕР ОБХОДА ЦЕНЗУРЫ (FckCensor):
    val censorBypassManager: io.github.audiz.censor.CensorBypassManager = io.github.audiz.censor.CensorBypassManager(
        scope = scope,
        repository = repository,
        getStoragePath = { settingsManager.musicStoragePath },
        initialEnabled = settingsManager.enableCensorBypass
    ).apply {
        onDatabaseUpdated = {
            reapplyFckCensorToActiveLists()
            trackSourceOverrideManager.notifySourcesUpdated()
        }
    }

    // 🌊 МЕНЕДЖЕР МОЕЙ ВОЛНЫ:
    val waveManager = WaveManager(
        scope = scope,
        repository = repository,
        getAccessToken = { settingsManager.currentAccessToken },
        onTrackLiked = { trackId -> playlistManager.likedTrackIds.add(trackId.removePrefix("local:").substringBefore(":")) },
        onError = { errorMessage = it },
        isTrackDisliked = { trackId -> playlistManager.isTrackDisliked(trackId) },
        isSkipAiTracksEnabled = { settingsManager.skipAiTracksInWave },
        isTrackKnownAi = { track -> aiLabelingManager.getCachedTrackAiDecision(track) },
        checkTrackAi = { track -> aiLabelingManager.isTrackOrArtistAi(track) },
        prefetchWaveTracksAi = { tracks -> aiLabelingManager.prefetchTracksForFilter(tracks) }
    )

    // 📂 МЕНЕДЖЕР ПОЛЬЗОВАТЕЛЬСКИХ МЕДИА (Папки, файлы, M3U):
    private val tvQueue = TvQueueManager(scope, tvRemote, repository, waveManager, { selectedTv }, ::showMessage)
    private val stationQueues = StationQueues(scope, devices, repository, waveManager, ::showMessage)
    internal val stationQueue get() = stationQueues.selected

    internal fun selectStationRow(queue: StationQueue, index: Int) {
        if (queue === stationQueue) stationQueues.select(index)
    }

    internal fun reorderStationRow(queue: StationQueue, from: Int, to: Int?) {
        stationQueues.reorder(queue, from, to)
    }

    internal suspend fun discoverDesktops() {
        discoverDesktopPlayers().collect { desktops.endpoints = it }
    }

    internal suspend fun monitorDesktops() = coroutineScope {
        try {
            while (isActive) {
                coroutineScope {
                    for (device in desktops.connectedDevices) launch {
                        desktops.send(device, DesktopRequest("state"))
                    }
                }
                if (isDesktopSelected && desktops.state(devices.selected) == null &&
                    desktops.pairingDevice == null && devices.destination == null) {
                    selectDevice(PlaybackDevice.local)
                    showMessage("Потеряна связь с Omni на ПК")
                }
                delay(750)
            }
        } finally {
            desktops.close()
        }
    }

    internal fun connectDesktop(device: PlaybackDevice, onConnected: () -> Unit) {
        if (devices.destination != null || desktopConnectJob?.isActive == true) return
        val source = devices.selected
        desktopConnectJob = scope.launch {
            if (!desktops.connect(device)) {
                showMessage("Не удалось подключиться к ${device.name}")
            } else if (devices.selected == source && devices.destination == null) {
                selectDevice(device)
                onConnected()
            }
        }
    }

    internal fun cancelDesktopPairing() {
        val target = desktops.pairingDevice ?: return
        desktops.answerPairing(false)
        if (devices.destination == target) transferJob?.cancel()
        else desktopConnectJob?.cancel()
    }

    private fun launchDesktop(request: DesktopRequest, device: PlaybackDevice = devices.selected) {
        scope.launch {
            if (!desktops.send(device, request)) showMessage("Omni на ПК не выполнил команду")
        }
    }

    internal fun connectDevice(device: PlaybackDevice) {
        if (devices.destination != null) return
        if (!sessionFor(device).connected) {
            showMessage("Устройство больше не доступно")
            return
        }
        selectDevice(device)
    }

    private fun selectDevice(device: PlaybackDevice) {
        tvSelectionJob?.cancel()
        tvQueue.cancelSelection()
        if (trackListCoordinator.isTvQueue) {
            closeAllTrackListPreviews()
            isTracksListVisible = false
        }
        devices.choose(device)
        selectedTv?.let(tvQueue::onSnapshot)
    }

    internal fun handleStationVolume(direction: Int, pressed: Boolean): Boolean {
        val current = remoteSession ?: return false
        val volume = current.volume?.takeIf { current.speaker != null || current.device.type == DeviceType.DESKTOP } ?: return false
        if (pressed) sendRemote(current, TvCommand.Volume((volume + direction * 0.1f).coerceIn(0f, 1f)))
        return true
    }

    internal fun sendRemote(source: PlaybackSession, command: TvCommand) {
        val current = remoteSession ?: return
        if (!source.sameTrack(current)) return
        when (command) {
            is TvCommand.Skip -> {
                if (command.direction > 0 && !current.canNext) return
                if (command.direction < 0 && !current.canPrevious) return
            }
            is TvCommand.Seek -> if (!current.canSeek) return
            is TvCommand.Volume -> if (current.volume == null) return
            else -> Unit
        }
        if (current.device.type == DeviceType.DESKTOP) {
            val request = when (command) {
                is TvCommand.Pause -> DesktopRequest("pause", current.trackId, paused = command.paused)
                is TvCommand.Seek -> DesktopRequest("seek", current.trackId, position = command.ms)
                is TvCommand.Skip -> DesktopRequest("skip", current.trackId, direction = command.direction)
                is TvCommand.Volume -> DesktopRequest("volume", volume = command.value)
                else -> return
            }
            launchDesktop(request, current.device)
            return
        }
        val tv = current.tv
        if (tv != null) {
            if (command is TvCommand.Pause) setTvPlaying(!command.paused)
            else tvRemote.send(tv, command)
            return
        }
        val speaker = current.speaker ?: return
        val id = current.device.id
        val queue = stationQueues.queueFor(id, speaker)
        if (queue != null && command is TvCommand.Skip) {
            stationQueues.select(queue.index + command.direction)
            return
        }
        val accepted = when (command) {
            is TvCommand.Seek -> speaker.seek(command.ms)
            is TvCommand.Pause -> if (speaker.playing == command.paused) speaker.togglePlayback() else return
            is TvCommand.Skip -> if (command.direction > 0) speaker.next() else speaker.previous()
            is TvCommand.Volume -> speaker.setVolume(command.value)
            else -> return
        }
        if (!accepted) {
            showMessage("Нет связи со Станцией")
            return
        }
        if (command is TvCommand.Seek) stationQueues.noteSeek(id, speaker, command.ms)
        stationCommandJob?.cancel()
        stationCommandJob = scope.launch {
            val ack = devices.confirm(id, speaker) { state ->
                when (command) {
                    is TvCommand.Seek -> state.trackId == speaker.trackId &&
                        kotlin.math.abs(state.position() - command.ms.coerceIn(0, speaker.duration)) < 2500
                    is TvCommand.Pause -> state.playing != command.paused
                    is TvCommand.Skip -> state.trackId != speaker.trackId || state.title != speaker.title ||
                        state.position() + 1500 < speaker.position()
                    is TvCommand.Volume -> kotlin.math.abs((state.volume ?: -1f) - command.value) < 0.051f
                    else -> false
                }
            }
            if (ack == null && current.sameTrack(selectedSession)) {
                showMessage("Станция не подтвердила команду")
            }
        }
    }

    private var stationCommandJob: Job? = null

    internal fun transferPlayback(target: PlaybackDevice) {
        if (devices.destination != null || devices.selected == target) return
        val source = selectedSession
        if (!source.canTransfer) {
            showMessage("Для переноса нужен доступный трек Яндекс Музыки")
            return
        }
        devices.destination = target
        transferJob = scope.launch {
            try {
                val paired = target.type != DeviceType.DESKTOP || desktops.connect(target)
                val confirmed = paired && withTimeoutOrNull(20000) {
                    when (target.type) {
                        DeviceType.TV -> transferToTv(source, target)
                        DeviceType.LOCAL -> transferToPhone(source)
                        DeviceType.STATION -> transferToStation(source, target)
                        DeviceType.DESKTOP -> transferToDesktop(source, target)
                    }
                } == true
                val receiver = sessionFor(target, tvRemote.snapshots.value)
                if (!confirmed || devices.selected != source.device || !source.confirmedBy(receiver)) {
                    showMessage("Устройство не подтвердило перенос трека")
                    return@launch
                }
                // Ynison handles a TV-to-TV switch itself. For independent sessions,
                // stop only the original track, and only after the target is playing.
                val live = sessionFor(source.device, tvRemote.snapshots.value)
                if (source.shouldPauseAfterTransfer(live, receiver)) {
                    when (source.device.type) {
                        DeviceType.LOCAL -> playbackManager.togglePlayPause()
                        DeviceType.TV -> live.tv?.let { tvRemote.send(it, TvCommand.Pause(true)) }
                        DeviceType.STATION -> live.speaker?.pause()
                        DeviceType.DESKTOP -> desktops.send(source.device, DesktopRequest("pause", live.trackId, paused = true))
                    }
                }
                selectDevice(target)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showMessage("Не удалось перенести воспроизведение")
            } finally {
                devices.destination = null
            }
        }
    }

    private suspend fun transferToStation(source: PlaybackSession, target: PlaybackDevice): Boolean {
        val speaker = devices.stations[target.id]?.speaker ?: return false
        val id = source.trackId ?: return false
        stationQueues.release(target.id)
        val playing = if (speaker.trackId == id && speaker.playing) speaker else {
            if (!speaker.playTrack(id)) return false
            devices.confirm(target.id, speaker, 10000) { it.playing && it.trackId == id } ?: return false
        }
        val position = source.position().coerceIn(0, playing.duration)
        if (!playing.canSeek || position < 1500) return true
        if (!playing.seek(position)) return false
        return devices.confirm(target.id, playing) {
            it.playing && it.trackId == id && kotlin.math.abs(it.position() - position) < 2500
        } != null
    }

    private suspend fun transferToTv(source: PlaybackSession, target: PlaybackDevice): Boolean {
        var current = tvRemote.snapshots.value ?: return false
        val track = source.track ?: return false
        if (!source.sameTrack(sessionFor(source.device))) return false
        if (source.tv != null && (current.connection !== source.tv.connection ||
                current.active?.id != source.device.id || current.trackId != track.id)) return false
        if (current.active?.id != target.id) {
            if (current.televisions.none { it.id == target.id && it.online }) return false
            if (!tvRemote.trySend(current, TvCommand.Activate(target.id))) return false
            val connection = current.connection
            current = tvRemote.snapshots.first { it?.connection !== connection || it.active?.id == target.id } ?: return false
            if (current.connection !== connection) return false
        }
        if (source.tv != null) {
            if (current.connection !== source.tv.connection || current.trackId != track.id) return false
            if (current.paused) {
                if (!tvRemote.trySend(current, TvCommand.Pause(false))) return false
                current = tvRemote.snapshots.first { it == null || !it.paused } ?: return false
            }
            if (current.connection !== source.tv.connection || current.active?.id != target.id || current.trackId != track.id) return false
            tvQueue.rebind(source.tv, current)
            return true
        }
        if (!source.sameTrack(sessionFor(source.device))) return false
        val tracks = source.queue.ifEmpty { listOf(track) }.toMutableList()
        val index = source.index.coerceAtLeast(0)
        tracks[index] = track.copy(durationMs = source.duration)
        val wave = source.device.type == DeviceType.LOCAL && isWaveMode
        return tvQueue.transfer(current, tracks, index, source.position(),
            if (wave) currentWaveTitle ?: "Моя волна" else "Очередь",
            if (wave) currentWaveSeeds else null, if (wave) waveRadioSessionId else null)
    }

    private fun desktopTrack(track: FullTrackInfo): FullTrackInfo {
        val id = track.resolvedYandexTrackId() ?: track.id.takeIf { it.toLongOrNull() != null }.orEmpty()
        return FullTrackInfo(
            id = id, title = track.title.take(300), durationMs = track.durationMs,
            available = track.available,
            artists = track.artists.take(8).map { it.copy(name = it.name.take(120)) },
            albums = track.albums.take(1).map { it.copy(title = it.title.take(150), coverUri = null) },
            coverUri = track.effectiveCoverUri?.takeIf {
                it.length <= 512 && (it.startsWith("https://") || it.startsWith("avatars.yandex.net/"))
            }
        )
    }

    internal fun desktopPlaybackState(): DesktopState {
        val session = sessionFor(PlaybackDevice.local)
        val index = session.index.coerceAtLeast(0)
        val start = (index - DESKTOP_QUEUE_LIMIT / 2).coerceAtLeast(0)
        return DesktopState(
            track = session.track?.let(::desktopTrack), artist = session.artist,
            playing = session.playing && !isPlayTrackLoading && audioPlayer.isPlaying(),
            duration = session.duration, position = session.position(),
            queue = session.queue.drop(start).take(DESKTOP_QUEUE_LIMIT).map(::desktopTrack),
            index = if (session.queue.isEmpty()) -1 else index - start,
            volume = playerVolume, canNext = session.canNext, canPrevious = session.canPrevious,
            wave = isWaveMode
        )
    }

    internal suspend fun executeDesktopRequest(request: DesktopRequest): Boolean {
        val local = sessionFor(PlaybackDevice.local)
        if (request.action != "volume" && request.trackId != local.track?.let(::desktopTrack)?.id) return false
        when (request.action) {
            "pause" -> {
                if (local.track == null) return false
                if (request.paused == local.playing) playbackManager.togglePlayPause()
            }
            "seek" -> {
                if (!local.canSeek) return false
                playbackManager.seekTo(request.position.coerceIn(0, local.duration))
            }
            "skip" -> when (request.direction) {
                1 -> if (local.canNext) playNextTrack() else return false
                -1 -> if (local.canPrevious) playPrevTrack() else return false
                else -> return false
            }
            "volume" -> {
                if (!request.volume.isFinite()) return false
                playbackManager.changeVolume(request.volume.coerceIn(0f, 1f))
            }
            "play" -> {
                if (currentAccessToken.isBlank() || request.tracks.size > DESKTOP_QUEUE_LIMIT) return false
                val track = request.tracks.getOrNull(request.index) ?: return false
                if (track.id.toLongOrNull()?.let { it > 0 } != true) return false
                val tracks = request.tracks.filter { it.id.toLongOrNull()?.let { id -> id > 0 } == true }
                val info = tvRemote.metadata(track.id) ?: track.copy(coverUri = null, albums = emptyList())
                if (devices.remote) selectDevice(PlaybackDevice.local)
                return playTransferredQueue(info, tracks, request.position.coerceAtLeast(0), "другого устройства")
            }
            "wave" -> {
                if (currentAccessToken.isBlank() || request.seeds.size > 20) return false
                if (devices.remote) selectDevice(PlaybackDevice.local)
                if (request.seeds.isEmpty()) loadInitialWave(autoPlay = true)
                else startThematicWave(request.title?.take(100), request.seeds)
            }
            "enqueue" -> {
                val track = request.tracks.singleOrNull() ?: return false
                if (track.id.toLongOrNull()?.let { it > 0 } != true) return false
                playbackManager.addToUpNext(track, request.first)
            }
            else -> return false
        }
        return true
    }

    private suspend fun transferToDesktop(source: PlaybackSession, target: PlaybackDevice): Boolean {
        val track = source.track ?: return false
        if (!source.sameTrack(sessionFor(source.device))) return false
        val queue = source.queue.ifEmpty { listOf(track) }
        val index = source.index.coerceIn(queue.indices)
        val start = (index - DESKTOP_QUEUE_LIMIT / 2).coerceAtLeast(0)
        val tracks = queue.drop(start).take(DESKTOP_QUEUE_LIMIT).toMutableList()
        tracks[index - start] = track
        val current = desktops.state(target) ?: return false
        return desktops.send(target, DesktopRequest(
            "play", current.track?.id, position = source.position(),
            tracks = tracks.map(::desktopTrack), index = index - start
        ))
    }

    private suspend fun transferToPhone(source: PlaybackSession): Boolean {
        val selected = source.track ?: return false
        val track = tvRemote.metadata(selected.id) ?: selected
        if (!source.sameTrack(sessionFor(source.device))) return false
        val tracks = source.queue.ifEmpty { listOf(track) }.toMutableList()
        tracks[source.index.coerceAtLeast(0)] = track
        return playTransferredQueue(track, tracks, source.position(), source.device.name, source.artist)
    }

    private suspend fun playTransferredQueue(
        track: FullTrackInfo, tracks: List<FullTrackInfo>, position: Long, origin: String, artist: String = ""
    ): Boolean {
        waveManager.resetWaveMode()
        playbackManager.playTrack(
            targetTrackId = track.id,
            targetTrackTitle = track.title,
            targetArtistName = track.artists.joinToString { it.name }.ifBlank { artist },
            targetAlbumId = track.albums.firstOrNull()?.id,
            targetCoverUri = track.effectiveCoverUri,
            startPositionMs = position
        )
        var confirmed = false
        try {
            // The UI can report "playing" before the first audio buffer is ready.
            snapshotFlow { !isPlayTrackLoading && playerIsPlaying && !playerIsPaused &&
                (playerTrackId == track.id || getCurrentPlayingTrackInfo()?.resolvedYandexTrackId() == track.id)
            }.first { it }
            while (!audioPlayer.isPlaying()) {
                if (playerIsPaused || !playerIsPlaying || playerTrackId != track.id) return false
                delay(100)
            }
            confirmed = true
            val visible = isTracksListVisible
            trackListNavigation.active.setExternalCollection("Очередь · ${origin}", tracks)
            isTracksListVisible = visible
            return true
        } finally {
            if (!confirmed && (isPlayTrackLoading || (playerTrackId == track.id && !audioPlayer.isPlaying()))) {
                playbackManager.stopPlayback()
            }
        }
    }

    internal val selectedSession: PlaybackSession by derivedStateOf { sessionFor(devices.selected) }
    internal val remoteSession: PlaybackSession?
        get() = if (devices.remote) selectedSession else null

    private fun sessionFor(device: PlaybackDevice, snapshot: YnisonSnapshot? = tvSnapshot): PlaybackSession {
        when (device.type) {
            DeviceType.DESKTOP -> return desktops.session(device)
            DeviceType.LOCAL -> {
                val info = playerTrackId?.let { getCurrentPlayingTrackInfo() }
                val track = info?.resolvedYandexTrackId()?.let { info.copy(id = it) } ?: info
                val list = trackListNavigation.active
                val tracks = if (isWaveMode) waveTracks.toList() else
                    TvQueueManager.playlist(list.loadedTracks.toList(), list.allTrackIds)
                val index = tracks.indexOfFirst { it.id == track?.id }
                val pending = TvQueueManager.playlist(playbackManager.upNextQueue.state.pending.map { it.track }, emptyList())
                val queue = if (index >= 0) tracks.take(index + 1) + pending + tracks.drop(index + 1)
                    else listOfNotNull(track) + pending
                return PlaybackSession(device, track, playerArtistName, playerIsPlaying && !playerIsPaused,
                    playerDurationMs, ::getLivePlaybackPositionMs, queue, index.coerceAtLeast(0),
                    playerVolume, index.coerceAtLeast(0) + 1 < queue.size || isWaveMode, index > 0)
            }
            DeviceType.TV -> {
                val tv = snapshot?.takeIf { it.active?.id == device.id && it.trackId != null }
                    ?: return PlaybackSession(device, connected = false)
                val info = tvMetadata?.takeIf { it.id == tv.trackId }
                    ?: FullTrackInfo(requireNotNull(tv.trackId), title = tv.title, durationMs = tv.duration)
                return PlaybackSession(device, info, info.artists.joinToString { it.name },
                    !tv.paused && !tv.atQueueEnd() && !(tvEnded && selectedTv === tv), tv.duration, { tv.position() }, tvQueue.tracks(tv),
                    tvQueue.index(tv), tv.active?.volume, tv.canNext, tv.canPrevious, tv = tv)
            }
            DeviceType.STATION -> {
                val speaker = devices.stations[device.id]?.speaker ?: return PlaybackSession(device, connected = false)
                val queue = stationQueues.queueFor(device.id, speaker)
                val track = tvMetadata?.takeIf { it.id == speaker.trackId }
                    ?: FullTrackInfo(speaker.trackId.orEmpty(), title = speaker.title, durationMs = speaker.duration, coverUri = speaker.coverUri)
                val artist = speaker.artist.ifBlank { track.artists.joinToString { it.name } }
                return PlaybackSession(device, track, artist, speaker.playing,
                    speaker.duration.takeIf { it > 0 } ?: track.durationMs, speaker::position,
                    queue = queue?.ordered.orEmpty(), index = queue?.index ?: -1,
                    volume = speaker.volume, canNext = queue?.canNext ?: speaker.canNext,
                    canPrevious = queue?.let { it.index > 0 } ?: speaker.canPrevious, speaker = speaker)
            }
        }
    }

    val tvQueueTracks get() = if (isDesktopSelected) selectedSession.queue
        else if (devices.station) stationQueue?.ordered.orEmpty()
        else selectedTv?.let { tvQueue.tracks(it) }
    var tvEnded by mutableStateOf(false)
        private set

    fun setTvPlaying(play: Boolean) {
        val current = selectedTv ?: return
        if (play && current.atQueueEnd()) {
            if (tvWaveActive) startTvWave(tvQueue.title, tvQueue.seeds.orEmpty())
            else tvRemote.send(current, TvCommand.Play(current.trackId ?: return, current.title,
                tvTrack?.albums?.firstOrNull()?.id, current.duration))
            return
        }
        tvRemote.send(current, TvCommand.Pause(!play))
    }

    val tvWaveActive get() = if (isDesktopSelected) desktops.state(devices.selected)?.wave == true
        else if (devices.station) stationQueue?.seeds != null
        else selectedTv?.let { tvQueue.seeds != null || it.isWave } == true
    val waveTileActive get() = if (devices.remote) tvWaveActive else isWaveMode && (playerIsPlaying || playerIsPaused)
    val waveTilePlaying get() = waveTileActive && (remoteSession?.playing ?: (playerIsPlaying && !playerIsPaused))
    val waveTileTrack get() = if (devices.remote) remoteSession?.track else activeWaveTrack
    val waveTileTitle get() = when {
        devices.station -> stationQueue?.title?.takeIf { tvWaveActive }
        devices.remote -> (tvQueue.title ?: "Моя волна").takeIf { tvWaveActive }
        else -> currentWaveTitle
    }

    val localMediaManager = LocalMediaManager()

    val customMediaSources: androidx.compose.runtime.snapshots.SnapshotStateList<CustomMediaSource>
        get() = localMediaManager.customSources

    val localMediaStatusMessage: String?
        get() = localMediaManager.statusMessage

    // 🔍 Резолвер локальных файлов:
    val localTrackResolver = LocalTrackResolver(
        getMusicStoragePath = { settingsManager.musicStoragePath },
        getCustomSourceEntries = {
            val cacheBase = settingsManager.musicStoragePath.trim()
            val sourcesSnapshot = localMediaManager.customSources.toList()
            val entries = mutableListOf<io.github.audiz.player.CustomSourceTrackEntry>()
            val seenPaths = HashSet<String>()
            sourcesSnapshot.forEachIndexed { order, src ->
                try {
                    val tracks = localMediaManager.getCachedTracksForSource(src, cacheBase)
                    for (t in tracks) {
                        val normPath = (t.realId ?: t.id.removePrefix("local:")).replace('\\', '/')
                        if (normPath.isNotBlank() && seenPaths.add(normPath)) {
                            entries.add(
                                io.github.audiz.player.CustomSourceTrackEntry(
                                    track = t,
                                    sourceName = src.name,
                                    sourceOrder = order
                                )
                            )
                        }
                    }
                } catch (_: Throwable) {}
            }
            entries
        },
        isCustomSourcesPriorityEnabled = { settingsManager.prioritizeCustomLocalSources },
        isFuzzyMatchingEnabled = { settingsManager.fuzzyLocalMatching }
    )

    // 🔀 Менеджер ручных переопределений источника треков и статусов подмен:
    val trackSourceOverrideManager = io.github.audiz.censor.TrackSourceOverrideManager(
        repository = repository,
        localTrackResolver = localTrackResolver,
        initialShowBadges = settingsManager.showSourceBadges
    ).apply {
        onOverridesChanged = { changedTrackId ->
            playbackManager.restartCurrentTrackForSourceChange(changedTrackId)
        }
    }

    init {
        localTrackResolver.onIndexWarmed = {
            trackSourceOverrideManager.notifySourcesUpdated()
        }
    }

    // 💾 МЕНЕДЖЕР СКАЧИВАНИЯ И ФАЙЛОВ:
    val downloadManager = DownloadManager(
        scope = scope,
        repository = repository,
        localTrackResolver = localTrackResolver,
        getSelectedQuality = { settingsManager.selectedQuality },
        getPlayingTrackId = { playerTrackId },
        getPlayingTrackTitle = { playerTrackTitle },
        getPlayingArtistName = { playerArtistName },
        getPlayingFilePath = { currentPlayingFilePath },
        onUpdatePlayingFilePath = { playbackManager.updateCurrentPlayingFilePath(it) },
        onStopPlayback = { playbackManager.stopPlayback() },
        onTrackDeleted = null,
        onAllTracksCleared = {
            trackListNavigation.active.clearAll()
            if (trackListNavigation.isPreview) trackListCoordinator.clearAll()
            stopPlayback()
        },
        onError = { errorMessage = it },
        onStatusMessage = ::showMessage,
        findTrackInfo = { playbackManager.findTrackInfo(it) },
        getPlayingTrackCoverUrl = { playerCoverUri },
        onStorageStatusMessage = { storageStatusMessage = it },
        getFallbackTrackInfo = { getCurrentPlayingTrackInfo() },
        getLivePlaybackPositionMs = { getLivePlaybackPositionMs() },
        onTrackDeletedWithContext = { deletedTrackId, deletedPath, wasPlaying, resumePosMs ->
            val cleanId = deletedTrackId.removePrefix("local:").substringBefore(":")
            val normDeletedPath = deletedPath?.replace('\\', '/')
            val wasDislikeDelete = pendingDislikeSkipTrackIds.remove(cleanId)
            val wasPermanentLocalDelete = normDeletedPath != null && pendingPermanentDeletePaths.remove(normDeletedPath) ||
                pendingPermanentDeletePaths.remove(deletedTrackId.removePrefix("local:").replace('\\', '/'))

            val matchedTrack = trackListNavigation.active.loadedTracks.firstOrNull {
                it.id == deletedTrackId || it.realId == deletedTrackId ||
                it.id.removePrefix("local:") == deletedTrackId.removePrefix("local:") ||
                (normDeletedPath != null && it.realId?.replace('\\', '/') == normDeletedPath)
            } ?: playbackManager.findTrackInfo(deletedTrackId)
            val yandexResumeId = matchedTrack?.resolvedYandexTrackId()
                ?: cleanId.takeIf { it.isNotBlank() && !isLocalTrackId(it) && !it.contains('/') && !it.contains('\\') }

            if (wasPermanentLocalDelete) {
                playlistManager.removeLocalLikeForDeletedFile(deletedPath ?: deletedTrackId)
            }
            if (wasPermanentLocalDelete || isDownloadedTracksScreen || normDeletedPath != null) {
                playlistManager.removeTrackFileFromAllPlaylists(deletedPath ?: deletedTrackId.removePrefix("local:"))
            }

            val shouldRemoveFromList = wasPermanentLocalDelete || wasDislikeDelete || trackListNavigation.active.isDownloadedTracksScreen
            val queueTracks = trackListNavigation.active.loadedTracks
            val removedIndex = if (shouldRemoveFromList) {
                queueTracks.indexOfFirst {
                    it.id == deletedTrackId || it.realId == deletedTrackId ||
                    it.id.removePrefix("local:") == deletedTrackId.removePrefix("local:") ||
                    (yandexResumeId != null && PlaybackQueueManager.isSameTrack(it, yandexResumeId))
                }
            } else -1

            if (shouldRemoveFromList) {
                trackListNavigation.active.removeTrack(deletedTrackId)
                if (yandexResumeId != null) trackListNavigation.active.removeTrack(yandexResumeId)
                if (trackListNavigation.isPreview) {
                    trackListCoordinator.removeTrack(deletedTrackId)
                    if (yandexResumeId != null) trackListCoordinator.removeTrack(yandexResumeId)
                }
            }

            if (wasPlaying) {
                if (!wasDislikeDelete && !wasPermanentLocalDelete && !trackListNavigation.active.isDownloadedTracksScreen && yandexResumeId != null) {
                    if (currentAccessToken.isNotBlank()) {
                        val resumeInfo = matchedTrack ?: getCurrentPlayingTrackInfo()
                        playbackManager.updateCurrentPlayingFilePath(null)
                        playbackManager.playTrack(
                            targetTrackId = yandexResumeId,
                            targetTrackTitle = resumeInfo?.title ?: playerTrackTitle,
                            targetArtistName = resumeInfo?.artists?.joinToString { it.name } ?: playerArtistName,
                            targetAlbumId = resumeInfo?.albums?.firstOrNull()?.id ?: playerAlbumId,
                            targetCoverUri = resumeInfo?.effectiveCoverUri ?: playerCoverUri,
                            isManualSelection = false,
                            isWave = isWaveMode,
                            source = TrackPlaySource.PLAY,
                            startPositionMs = resumePosMs
                        )
                    } else {
                        stopPlayback()
                        showMessage("Файл удалён. Для онлайн-воспроизведения требуется интернет")
                    }
                } else if (queueTracks.isNotEmpty()) {
                    val allowed = queueTracks.filterNot { playlistManager.isTrackDisliked(it.resolvedYandexTrackId() ?: it.id) }
                    val nextTrack = if (allowed.isNotEmpty()) {
                        val idx = if (removedIndex != -1) removedIndex.coerceIn(0, allowed.size - 1) else 0
                        allowed[idx]
                    } else null
                    if (nextTrack != null) {
                        playTrack(
                            trackId = nextTrack.id,
                            trackTitle = nextTrack.title,
                            artistName = nextTrack.artists.joinToString { it.name },
                            albumId = nextTrack.albums.firstOrNull()?.id,
                            isManualSelection = false
                        )
                    } else {
                        stopPlayback()
                    }
                } else if (isWaveMode) {
                    if (wasDislikeDelete) {
                        waveManager.dislikeCurrentWaveTrack { stopPlayback() }
                    } else {
                        playNextTrack()
                    }
                } else {
                    stopPlayback()
                }
            }
        }
    )

    // 💾 МЕНЕДЖЕР СЕССИИ ВОСПРОИЗВЕДЕНИЯ (Восстановление плейлиста или Волны при рестарте)
    val playbackSessionManager = PlaybackSessionManager(scope)

    // 🎵 АУДИОПЛЕЕР (Делегирован в PlaybackManager):
    val playbackManager: PlaybackManager = PlaybackManager(
        scope = scope,
        repository = repository,
        localTrackResolver = localTrackResolver,
        queueSource = object : PlaybackQueueSource {
            override fun getLoadedTracks(): List<FullTrackInfo> = trackListNavigation.active.loadedTracks
            override fun getSearchTracks(): List<FullTrackInfo> =
                searchResult?.result?.results?.filter { it.type == "track" }?.mapNotNull { it.track?.toFullTrackInfo() } ?: emptyList()
            override suspend fun loadMoreTracks(): Boolean = trackListNavigation.active.loadNextPageChunk()
        },
        waveBridge = waveManager,
        getSelectedQuality = { settingsManager.selectedQuality },
        isRecordToDisk = { false },
        onTrackSavedToDisk = { downloadManager.incrementDownloadVersion() },
        onTrackStarted = { trackId, title, artist, cover, isWave ->
            val playingInfo = playbackManager.findTrackInfo(trackId)
            if (artist.isBlank() && trackId.toLongOrNull() != null) {
                scope.launch {
                    val details = try {
                        repository.getTracksDetails(listOf(trackId)).result.firstOrNull { it.id == trackId }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (details != null && details.artists.any { it.name.isNotBlank() } &&
                        playerTrackId == trackId && playerArtistName.isBlank()
                    ) {
                        playbackManager.refreshRestoredTrackMetadata(
                            details.copy(coverUri = details.effectiveCoverUri ?: playerCoverUri)
                        )
                    }
                }
            }
            if (playingInfo != null) {
                aiLabelingManager.prefetchTrack(
                    playingInfo.resolvedYandexTrackId() ?: playingInfo.id,
                    playingInfo.artists.map { it.id }
                )
                if (isWave && settingsManager.skipAiTracksInWave) {
                    aiLabelingManager.prefetchTracksForFilter(listOf(playingInfo))
                }
            } else {
                aiLabelingManager.ensureTrackChecked(trackId)
            }
            if (playbackManager.upNextQueue.state.current?.inserted != true) {
                if (isWave) {
                    playbackSessionManager.recordWave(waveManager.currentWaveTitle, waveManager.currentWaveSeeds)
                }
                playbackSessionManager.updateLastTrack(
                    trackId = trackId,
                    trackTitle = title,
                    artistName = artist,
                    coverUri = cover,
                    durationMs = playbackManager.durationMs,
                    trackInfo = playingInfo
                )
            }
        },
        onError = { errorMessage = it },
        onTrackMetadataChanged = { track ->
            if (playbackManager.upNextQueue.state.current?.inserted != true) {
                playbackSessionManager.updateTrackMetadata(track)
            }
        },
        trackSourceOverrideManager = trackSourceOverrideManager
    )

    // 📂 МЕНЕДЖЕР ПЛЕЙЛИСТОВ:
    val playlistManager: PlaylistManager = PlaylistManager(
        scope = scope,
        repository = repository,
        getMusicStoragePath = { settingsManager.musicStoragePath },
        getAccessToken = { settingsManager.currentAccessToken },
        downloadManager = downloadManager,
        onStatusMessage = ::showMessage,
        onError = { errorMessage = it },
        trackSourceOverrideManager = trackSourceOverrideManager
    )

    // 📋 КООРДИНАТОР СПИСКА ТРЕКОВ, ОЧЕРЕДЕЙ И ПАГИНАЦИИ:
    private val trackListNavigation = TrackListNavigation(createTrackListCoordinator())

    val trackListCoordinator: TrackListCoordinator
        get() = trackListNavigation.displayed

    private fun createTrackListCoordinator(): TrackListCoordinator {
        lateinit var coordinator: TrackListCoordinator
        coordinator = TrackListCoordinator(
            scope = scope,
            repository = repository,
            playbackManager = playbackManager,
            playbackSessionManager = playbackSessionManager,
            playlistManager = playlistManager,
            localMediaManager = localMediaManager,
            getMusicStoragePath = { settingsManager.musicStoragePath },
            getSearchResult = { searchResult },
            onPlayTrack = { trackId, trackTitle, artistName, albumId, isManual, isWave, source ->
                if (!isWave) nonPlaylistPlaySourceTitle = null
                playTrack(trackId, trackTitle, artistName, albumId, isManual, isWave, source)
            },
            onSetTracksListVisible = { if (trackListCoordinator === coordinator) isTracksListVisible = it },
            onLoadingChanged = { if (trackListCoordinator === coordinator) isLoading = it },
            onError = {
                if (trackListCoordinator === coordinator) {
                    errorMessage = it
                    if (it != null) queueScrollRequest = null
                }
            }
        )
        return coordinator
    }

    private val retiredTrackListKeys = mutableListOf<Long>()
    var retiredTrackListKeysVersion by mutableIntStateOf(0)
        private set

    private fun retireTrackListKeys(keys: List<Long>) {
        if (keys.isEmpty()) return
        retiredTrackListKeys.addAll(keys)
        retiredTrackListKeysVersion++
    }

    fun consumeRetiredTrackListKeys(): List<Long> {
        if (retiredTrackListKeys.isEmpty()) return emptyList()
        val copy = retiredTrackListKeys.toList()
        retiredTrackListKeys.clear()
        return copy
    }

    private fun closeAllTrackListPreviews() {
        val closed = trackListNavigation.clearPreviewsWithKeys()
        if (closed.isEmpty()) return
        closed.forEach { it.list.dispose() }
        retireTrackListKeys(closed.map { it.key })
        isLoading = trackListNavigation.active.isCoordinatorLoading
    }

    private fun playbackListForNavigation(): TrackListCoordinator {
        queueScrollRequest = null
        closeAllTrackListPreviews()
        return trackListNavigation.active
    }

    var queueScrollRequest by mutableStateOf<TrackListScrollRequest?>(null)
        private set
    private var queueScrollRequestId = 0L

    fun requestScrollToTrack(trackId: String, fallbackTitle: String? = null) {
        queueScrollRequest = TrackListScrollRequest(++queueScrollRequestId, trackId, fallbackTitle)
    }

    private fun requestScrollToPlayingTrack() {
        val trackId = playerTrackId ?: currentWaveTrack?.id ?: return
        val queue = trackListNavigation.active
        val isInQueue = queue.loadedTracks.any { PlaybackQueueManager.isSameTrack(it, trackId) } ||
            queue.allTrackIds.any { PlaybackQueueManager.isSameTrackId(it, trackId) }
        if (isInQueue) {
            queueScrollRequest = TrackListScrollRequest(++queueScrollRequestId, trackId)
        }
    }

    fun consumeQueueScrollRequest(request: TrackListScrollRequest) {
        if (queueScrollRequest == request) queueScrollRequest = null
    }

    val isPreviewingTrackList: Boolean
        get() = trackListNavigation.isPreview

    val hasParentTrackList: Boolean
        get() = trackListNavigation.hasParent

    val currentTrackListKey: Long
        get() = trackListNavigation.displayedKey

    val previousTrackListCoordinator: TrackListCoordinator?
        get() = trackListNavigation.previous

    val previousTrackListKey: Long?
        get() = trackListNavigation.previousKey

    private fun browseTrackList(
        session: LastPlaybackSession,
        addToBackStack: Boolean = false,
        load: (TrackListCoordinator) -> Unit
    ) {
        queueScrollRequest = null
        if (!addToBackStack) {
            closeAllTrackListPreviews()
        }
        val coordinator = createTrackListCoordinator().apply { isBrowsingPreview = true }
        if (addToBackStack) {
            trackListNavigation.push(coordinator, session)
        } else {
            trackListNavigation.browse(coordinator, session)
        }
        load(coordinator)
    }

    val hasPlaybackQueue: Boolean
        get() = trackListNavigation.active.loadedTracks.isNotEmpty() || (isWaveMode && waveTracks.isNotEmpty())

    // ⚡ МЕНЕДЖЕР P2P СИНХРОНИЗАЦИИ YAMSYNC:
    val yamSyncManager: io.github.audiz.sync.YamSyncManager = io.github.audiz.sync.YamSyncManager(
        scope = scope,
        getMusicStoragePath = { settingsManager.musicStoragePath },
        onPlaylistsUpdated = { playlistManager.loadLocalPlaylistsFromDisk() }
    ).apply {
        playlistManager.onLocalPlaylistsChanged = {
            invalidateLocalManifestAndRefresh()
        }
    }

    val audioPlayer: AudioPlayer get() = playbackManager.audioPlayer
    val systemMediaControls: SystemMediaControls get() = playbackManager.systemMediaControls

    val playerVolume: Float get() = playbackManager.volume
    fun changeVolume(volume: Float) = playbackManager.changeVolume(volume)

    val playerCrossfadeSeconds: Int get() = playbackManager.crossfadeSeconds
    fun changeCrossfade(seconds: Int) = playbackManager.changeCrossfade(seconds)

    val sleepTimerState: io.github.audiz.player.SleepTimerState get() = playbackManager.sleepTimerState
    fun startSleepTimer(minutes: Int, finishAtEndOfTrack: Boolean) {
        val target = devices.selected
        if (remoteSession?.connected == false) {
            showMessage("Нет связи с выбранным устройством")
            return
        }
        timerDevice = target.takeIf { devices.remote }
        if (!devices.remote) {
            playbackManager.startSleepTimer(minutes, finishAtEndOfTrack)
        } else {
            playbackManager.startSleepTimer(minutes, finishAtEndOfTrack) { finish ->
                when (target.type) {
                    DeviceType.DESKTOP -> pauseDesktopForTimer(target, finish)
                    DeviceType.STATION -> devices.pauseForTimer(target.id, finish)
                    else -> tvRemote.pauseForTimer(target.id, finish)
                }
            }
        }
    }
    private suspend fun pauseDesktopForTimer(device: PlaybackDevice, finish: Boolean): Boolean {
        val original = desktops.session(device)
        if (!original.connected) return false
        var live = original
        while (finish && live.playing && live.duration > 0) {
            val remaining = live.duration - live.position()
            if (remaining <= 850) break
            delay(minOf(1000L, remaining - 850))
            live = desktops.session(device)
            if (!original.sameTrack(live)) return false
        }
        return !live.playing || desktops.send(device, DesktopRequest("pause", live.trackId, paused = true))
    }

    fun rememberSleepDuration(minutes: Int) = playbackManager.rememberSleepDuration(minutes)
    fun setSleepTimerFinishTrack(enabled: Boolean) = playbackManager.setSleepTimerFinishTrack(enabled)
    fun extendSleepTimer(minutes: Int) = playbackManager.extendSleepTimer(minutes)
    fun cancelSleepTimer() = playbackManager.cancelSleepTimer()

    val lastTrackChange get() = playbackManager.lastTrackChange
    val playerTrackId: String? get() = playbackManager.trackId
    val playerAlbumId: Long? get() = playbackManager.albumId
    val playerIsPlaying: Boolean get() = playbackManager.isPlaying
    val playerIsPaused: Boolean get() = playbackManager.isPaused
    val playerTrackTitle: String get() = playbackManager.trackTitle
    val playerArtistName: String get() = playbackManager.artistName
    val playerDurationMs: Long get() = playbackManager.durationMs
    val playerPositionMs: Long get() = playbackManager.positionMs
    val playerBitrate: Int? get() = playbackManager.bitrate
    val playerAudioFormat: String? get() = playbackManager.audioFormat
    val playerSampleRateHz: Int? get() = playbackManager.sampleRateHz
    val playerChannelCount: Int? get() = playbackManager.channelCount
    val currentPlayingFilePath: String? get() = playbackManager.currentPlayingFilePath
    val currentLocalMatch: io.github.audiz.player.LocalTrackResolution? get() = playbackManager.currentLocalMatch
    val isCurrentTrackHQ: Boolean get() = playbackManager.isCurrentTrackHQ
    val playerCoverUri: String?
        get() {
            val id = playerTrackId
            val isLocal = isLocalTrackId(id)
            if (isLocal) {
                return playbackManager.coverUri ?: loadedTracks.firstOrNull { it.id == id }?.effectiveCoverUri
            }
            return playbackManager.coverUri
                ?: getCurrentPlayingTrackInfo()?.effectiveCoverUri
                ?: if (isWaveMode) playerWaveTrack?.effectiveCoverUri else null
        }

    val isNextTrackLoading: Boolean get() = playbackManager.isNextLoading
    val isPrevTrackLoading: Boolean get() = playbackManager.isPrevLoading
    val isPlayTrackLoading: Boolean get() = playbackManager.isPlayLoading
    val plannedNextTrack: FullTrackInfo? get() = playbackManager.plannedNextTrack

    // 🎤 Текст текущей песни (синхронизированный LRC / обычный текст)
    var isLyricsVisible by mutableStateOf(false)
        private set
    var currentLyrics by mutableStateOf<TrackLyrics?>(null)
        private set
    var isLyricsLoading by mutableStateOf(false)
        private set
    var lyricsError by mutableStateOf<String?>(null)
        private set
    private val lyricsCache = mutableMapOf<String, TrackLyrics?>()
    private var lyricsFetchJob: Job? = null

    fun getLivePlaybackPositionMs(): Long = playbackManager.getLivePositionMs()

    fun toggleLyrics() {
        isLyricsVisible = !isLyricsVisible
        if (isLyricsVisible) {
            loadLyricsForCurrentTrack(forceRefresh = false)
        }
    }

    fun retryLoadLyrics() {
        loadLyricsForCurrentTrack(forceRefresh = true)
    }

    private fun buildCurrentLyricsKey(): String {
        remoteSession?.let { session ->
            val track = session.track ?: return "offline"
            return "remote|${track.id}|${track.title}|${session.artist}"
        }
        val info = getCurrentPlayingTrackInfo()
        val id = (playerTrackId ?: info?.id).orEmpty()
        val title = playerTrackTitle.ifBlank { info?.title.orEmpty() }
        val artist = playerArtistName.ifBlank { info?.artists?.joinToString { it.name }.orEmpty() }
        return "$id|$title|$artist"
    }

    private fun loadLyricsForCurrentTrack(forceRefresh: Boolean) {
        val session = remoteSession
        val remote = session?.track
        if (session != null && remote == null) {
            lyricsFetchJob?.cancel()
            currentLyrics = null
            isLyricsLoading = false
            lyricsError = null
            return
        }
        val info = remote ?: getCurrentPlayingTrackInfo()
        val targetTrackId = remote?.id ?: playerTrackId ?: info?.id
        val targetTitle = (remote?.title ?: playerTrackTitle.ifBlank { info?.title.orEmpty() }).trim()
        val artists = info?.artists?.joinToString { it.name }.orEmpty()
        val targetArtist = (session?.artist?.ifBlank { artists } ?: playerArtistName.ifBlank { artists }).trim()
        val targetAlbum = info?.albums?.firstOrNull()?.title?.takeIf { it.isNotBlank() }
        val targetDurationMs = if (remote != null) {
            session.duration.takeIf { it > 0 } ?: remote.durationMs
        } else playerDurationMs.takeIf { it > 0L } ?: info?.durationMs ?: 0L
        val key = buildCurrentLyricsKey()
        lyricsFetchJob?.cancel()

        if (targetTitle.isBlank()) {
            currentLyrics = null
            isLyricsLoading = false
            lyricsError = null
            return
        }

        if (!forceRefresh && lyricsCache.containsKey(key)) {
            currentLyrics = lyricsCache[key]
            isLyricsLoading = false
            lyricsError = null
            return
        }

        isLyricsLoading = true
        lyricsError = null
        if (currentLyrics?.trackKey != key) {
            currentLyrics = null
        }

        val localPath = if (remote != null) null else currentPlayingFilePath
            ?: info?.realId?.takeIf { isLocalTrackId(info.id) }
            ?: targetTrackId?.takeIf { isLocalTrackId(it) }?.removePrefix("local:")

        lyricsFetchJob = scope.launch {
            try {
                val result = withContext(DispatcherIO) {
                    val sidecarLrc = localPath
                        ?.takeIf { it.contains('.') }
                        ?.let { path ->
                            val lrcPath = path.substringBeforeLast('.') + ".lrc"
                            readTextFile(lrcPath)
                        }
                    repository.fetchLyrics(
                        trackKey = key,
                        trackId = targetTrackId,
                        title = targetTitle,
                        artist = targetArtist,
                        album = targetAlbum,
                        durationMs = targetDurationMs,
                        localLrcText = sidecarLrc
                    )
                }
                if (lyricsCache.size >= 64) {
                    lyricsCache.keys.firstOrNull()?.let { lyricsCache.remove(it) }
                }
                lyricsCache[key] = result
                if (buildCurrentLyricsKey() == key) {
                    currentLyrics = result
                    isLyricsLoading = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (buildCurrentLyricsKey() == key) {
                    isLyricsLoading = false
                    lyricsError = e.message ?: "Не удалось загрузить текст"
                }
            }
        }
    }

    /**
     * 🎵 Получить FullTrackInfo текущего воспроизводимого трека
     */
    fun getCurrentPlayingTrackInfo(): FullTrackInfo? {
        val id = playerTrackId
        if (id != null) {
            val loaded = playbackManager.findTrackInfo(id)
                ?: loadedTracks.firstOrNull { it.id == id || it.realId == id }
            if (loaded != null) return loaded
            if (currentWaveTrack?.id == id) return currentWaveTrack
            val cleanArtist = playerArtistName.ifBlank { "Unknown Artist" }
            val cleanTitle = playerTrackTitle.ifBlank { "Unknown Track" }
            val filePath = currentPlayingFilePath
            val isLocal = isLocalTrackId(id)
            return FullTrackInfo(
                id = id,
                realId = if (isLocal) (filePath ?: id.removePrefix("local:")) else null,
                title = cleanTitle,
                available = true,
                durationMs = playerDurationMs,
                artists = listOf(FullArtistInfo(id = 0L, name = cleanArtist)),
                albums = listOf(FullAlbumInfo(id = playerAlbumId ?: 0L, title = ""))
            )
        }
        if (isWaveMode) {
            return currentWaveTrack ?: plannedNextTrack
        }
        return plannedNextTrack
    }

    val playerUiState: PlayerUiState
        get() = PlayerUiState(
            trackId = playerTrackId,
            albumId = playerAlbumId,
            title = playerTrackTitle,
            artist = playerArtistName,
            coverUri = playerCoverUri,
            isPlaying = playerIsPlaying,
            isPaused = playerIsPaused,
            durationMs = playerDurationMs,
            positionMs = playerPositionMs,
            volume = playerVolume,
            crossfadeSeconds = playerCrossfadeSeconds,
            bitrate = playerBitrate,
            audioFormat = playerAudioFormat,
            sampleRateHz = playerSampleRateHz,
            channelCount = playerChannelCount,
            isHQ = isCurrentTrackHQ,
            isShuffle = isShuffleEnabled,
            repeatMode = playerRepeatMode,
            trackOrigin = currentTrackOrigin,
            isNextLoading = isNextTrackLoading,
            isPrevLoading = isPrevTrackLoading,
            isPlayLoading = isPlayTrackLoading,
            isLiked = isCurrentTrackLiked,
            isDisliked = isCurrentTrackDisliked,
            isSavedToDisk = isCurrentTrackSavedToDisk,
            isSavingToDisk = isCurrentTrackSavingToDisk,
            isWaveMode = isWaveMode,
            currentWaveTitle = currentWaveTitle,
            sleepTimer = sleepTimerState
        )

    init {
        playbackManager.onSleepTimerStatusMessage = ::showMessage
        playbackManager.changeSkipTrackSilence(settingsManager.skipTrackSilence)
        scope.launch {
            snapshotFlow { currentAccessToken }.collectLatest { token ->
                if (timerDevice != null && sleepTimerState.isActive) {
                    playbackManager.cancelSleepTimer(notify = false)
                    timerDevice = null
                }
                stationCommandJob?.cancel()
                transferJob?.cancel()
                stationQueues.reset()
                devices.reset()
                tvSnapshot = null
                tvQueue.reset()
                tvSelectionJob?.cancel()
                if (token.isNotBlank()) kotlinx.coroutines.coroutineScope {
                    launch {
                        while (true) {
                            val uid = try {
                                repository.getUserId()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) { null }
                            if (!uid.isNullOrBlank()) {
                                devices.restore(uid, stationDirectory.supported)
                                break
                            }
                            delay(5000)
                        }
                        devices.observeStations(stationDirectory) {
                            stationQueues.retainedIds + setOfNotNull(timerDevice?.takeIf {
                                it.type == DeviceType.STATION && sleepTimerState.isActive
                            }?.id)
                        }
                    }
                    snapshotFlow {
                        val needed = visibleTvPlayers > 0 || devices.selected.type == DeviceType.TV ||
                            devices.destination != null || tvQueue.needsConnection ||
                            (timerDevice?.type == DeviceType.TV && sleepTimerState.isActive)
                        if (needed) tvRefresh else null
                    }.collectLatest { generation ->
                        if (generation != null) tvRemote.observe()
                    }
                }
            }
        }
        scope.launch {
            tvRemote.snapshots.collectLatest { snapshot ->
                tvSnapshot = snapshot
                if (snapshot != null) {
                    devices.discover(snapshot, playerIsPlaying && !playerIsPaused)
                    tvQueue.onSnapshot(snapshot)
                }
            }
        }
        scope.launch {
            var refreshed: Pair<String?, String?>? = null
            snapshotFlow { selectedTv }.collectLatest { current ->
                tvEnded = current?.atQueueEnd() == true
                if (current == null) return@collectLatest
                val key = current.active?.id to current.trackId
                if (!tvEnded) refreshed = null
                val remaining = current.remainingToQueueEnd() ?: return@collectLatest
                delay(remaining)
                if (selectedTv !== current) return@collectLatest
                tvEnded = true
                if (refreshed == key) return@collectLatest
                delay(2000)
                if (selectedTv === current) {
                    refreshed = key
                    AppLogger.i("TvQueue", "end refresh index=${current.queueIndex}")
                    refreshTvDevices()
                }
            }
        }
        scope.launch {
            snapshotFlow { remoteSession?.trackId?.takeIf(String::isNotBlank) }.collectLatest { id ->
                tvMetadata = null
                if (id != null) {
                    for (attempt in 0..2) {
                        if (attempt > 0) delay(attempt * 1500L)
                        val info = tvRemote.metadata(id) ?: continue
                        tvMetadata = info
                        if (selectedTv != null) tvRemote.rememberDuration(id, info.durationMs)
                        if (info.durationMs > 0 || selectedTv?.duration != 0L) break
                    }
                }
            }
        }
        scope.launch {
            snapshotFlow {
                val list = trackListCoordinator
                if (list.isTvQueue && isTracksListVisible) tvQueueTracks?.let { list to it } else null
            }.collectLatest { target ->
                if (target == null) return@collectLatest
                val session = remoteSession ?: return@collectLatest
                val list = target.first
                tvQueue.enrich(target.second, session.index) { tracks ->
                    if (list === trackListCoordinator && tvQueueTracks == target.second) {
                        list.updateTvQueue(tracks)
                    }
                }
            }
        }
        aiLabelingManager.onAiStateChanged = { waveManager.checkActiveWaveTrackAi() }
        io.github.audiz.ui.CoverImageLoader.repository = repository
        waveManager.attachPlayback(playbackManager)
        playbackManager.isTrackLiked = { id ->
            val info = id?.let { playbackManager.findTrackInfo(it) }
            if (info != null) {
                isTrackLiked(info)
            } else if (id != null) {
                playlistManager.isTrackLiked(id)
            } else false
        }
        playbackManager.isTrackDislikedInfo = { info ->
            if (playlistManager.dislikedTrackIds.isEmpty()) {
                false
            } else {
                val explicitYandex = info.yandexTrackId?.trim()?.removePrefix("local:")?.substringBefore(":")
                    ?.takeIf { it.isNotBlank() && !isLocalTrackId(it) }
                if (explicitYandex != null) {
                    playlistManager.isTrackDisliked(explicitYandex)
                } else if (!isLocalTrackId(info.id) && (info.realId == null || !isLocalTrackId(info.realId))) {
                    playlistManager.isTrackDisliked(info.id)
                } else {
                    val rawPath = (info.realId ?: info.id).removePrefix("local:")
                    val storagePath = settingsManager.musicStoragePath.trim()
                    val indexedId = if (storagePath.isNotBlank() && rawPath.isNotBlank()) {
                        val index = loadYandexTrackIndex(storagePath)
                        index[rawPath.replace('\\', '/')] ?: index[rawPath]
                    } else null
                    !indexedId.isNullOrBlank() && playlistManager.isTrackDisliked(indexedId)
                }
            }
        }
        playbackManager.isTrackDisliked = { id ->
            if (playlistManager.dislikedTrackIds.isEmpty()) {
                false
            } else {
                val info = playbackManager.findTrackInfo(id)
                if (info != null) {
                    playbackManager.isTrackDislikedInfo?.invoke(info) ?: false
                } else {
                    playlistManager.isTrackDisliked(id)
                }
            }
        }
        playlistManager.onLikeSyncRollback = { id, isLiked ->
            if (playerTrackId?.let { PlaybackQueueManager.isSameTrackId(it, id) } == true) {
                playbackManager.systemMediaControls.updateLikedState(isLiked)
            }
        }
        playbackManager.systemMediaControls.setCustomActions(
            onToggleLike = { toggleLikeCurrentTrack() },
            onDislike = { dislikeCurrentTrackAndSkip() }
        )

        // 🌊 При старте запрашиваем сессию Моей волны, персональные плейлисты и список лайков
        censorBypassManager.startupLoad()
        loadLocalPlaylistsFromDisk()
        playlistManager.loadLocalLikedPathsFromDisk()
        playlistManager.loadDislikedTrackIdsFromCache()
        if (currentAccessToken.isNotBlank()) {
            syncLikedTrackIds()
            loadPersonalPlaylists()
            loadUserPlaylists()
            launchSafe { settingsManager.checkPlusSubscription() }
        } else {
            loadPersonalPlaylists()
            loadUserPlaylists()
        }
        scope.launch {
            launch(DispatcherIO) {
                localTrackResolver.warmUp()
                val storagePath = settingsManager.musicStoragePath.trim()
                if (storagePath.isNotBlank()) {
                    loadYandexTrackIndex(storagePath)
                }
                withContext(Dispatchers.Main.immediate) {
                    trackSourceOverrideManager.notifySourcesUpdated()
                }
            }
            playbackManager.restoreUpNextQueue()
            restoreLastPlaybackSession()
        }
        scope.launch {
            snapshotFlow {
                if (!isLyricsVisible) null else buildCurrentLyricsKey()
            }
                .distinctUntilChanged()
                .collectLatest { key ->
                    if (key != null) {
                        loadLyricsForCurrentTrack(forceRefresh = false)
                    }
                }
        }
    }

    /**
     * 🔄 Восстановить последнюю сессию воспроизведения (плейлист или Мою волну)
     */
    private suspend fun restoreLastPlaybackSession() {
        try {
            val (session, wasTracksListVisible, savedWaveStyle) = withContext(DispatcherIO) {
                Triple(
                    playbackSessionManager.loadSession(),
                    loadAppConfig(AppConfigKeys.TRACKS_LIST_VISIBLE) == "true",
                    waveManager.loadSavedWaveStyle()
                )
            }

            if (session == null || session.type == LastPlaybackType.WAVE) {
                isTracksListVisible = false
                if (currentAccessToken.isNotBlank() || !session?.lastTrackId.isNullOrBlank()) {
                    val seeds = session?.waveSeeds?.takeIf { it.isNotEmpty() } ?: savedWaveStyle?.seeds ?: emptyList()
                    val title = session?.waveTitle ?: savedWaveStyle?.title
                    waveManager.restoreSession(
                        (session ?: LastPlaybackSession(type = LastPlaybackType.WAVE)).copy(
                            waveTitle = title,
                            waveSeeds = seeds
                        )
                    )
                }
                return
            }

            // Если перед закрытием играл плейлист/диск, но у пользователя сохранен стиль Волны,
            // фоном инициализируем этот стиль (без автоплея), чтобы на Главном экране чип и карточка Волны
            // показывали выбранный стиль, а не сбрасывались на «Главное»
            if (currentAccessToken.isNotBlank() && savedWaveStyle != null && savedWaveStyle.seeds.isNotEmpty()) {
                startThematicWave(savedWaveStyle.title, savedWaveStyle.seeds, autoPlay = false)
            }

            restorePlaylistSession(session, wasTracksListVisible)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            println("SearchViewModel: ⚠️ Ошибка восстановления последней сессии: ${e.message}")
            isTracksListVisible = false
        }
    }

    fun resumeLastSession(session: LastPlaybackSession) {
        if (session.type == LastPlaybackType.WAVE) {
            if (waveManager.waveTracks.isNotEmpty()) {
                playWaveTrack(waveManager.waveCurrentIndex)
            } else if (session.waveSeeds.isNotEmpty()) {
                startThematicWave(session.waveTitle, session.waveSeeds, autoPlay = true)
            } else {
                loadInitialWave(autoPlay = true)
            }
        } else {
            playbackListForNavigation().restorePlaylistSession(session, wasTracksListVisible = true)
        }
    }

    private fun restorePlaylistSession(session: LastPlaybackSession, wasTracksListVisible: Boolean = true) {
        if (session.type == LastPlaybackType.WAVE) {
            resumeLastSession(session)
        } else {
            playbackListForNavigation().restorePlaylistSession(session, wasTracksListVisible)
        }
    }

    fun fetchYnisonSession() {
        waveManager.loadInitialWave(autoPlay = false)
    }

    private fun startTvWave(title: String?, seeds: List<String>): Boolean {
        if (!devices.remote) return false
        if (isDesktopSelected) {
            launchDesktop(DesktopRequest("wave", selectedSession.trackId, seeds = seeds, title = title))
            return true
        }
        if (devices.station) {
            stationQueues.startWave(title, seeds)
            return true
        }
        val tv = selectedTv
        if (tv == null) showMessage("Нет связи с телевизором")
        else {
            tvSelectionJob?.cancel()
            tvQueue.startWave(tv, title, seeds)
        }
        return true
    }

    fun loadInitialWave(autoPlay: Boolean = false, source: TrackPlaySource = TrackPlaySource.PLAY) {
        if (autoPlay && startTvWave(null, emptyList())) return
        if (autoPlay) playbackManager.clearUpNextForSelection()
        waveManager.loadInitialWave(autoPlay, source)
    }

    fun playWaveTrack(index: Int = waveCurrentIndex, source: TrackPlaySource = TrackPlaySource.PLAY) {
        if (devices.station) {
            stationQueues.startList(currentWaveTitle ?: "Моя волна", waveTracks.toList(), index,
                seeds = currentWaveSeeds, radioId = waveRadioSessionId)
            return
        }
        if (devices.remote && selectedTv == null) {
            waveTracks.getOrNull(index)?.let { routeToTv(it.id, it.title, it) }
            return
        }
        selectedTv?.let {
            tvQueue.resumeWave(it, index)
            return
        }
        val track = waveTracks.getOrNull(index)
        if (track != null && routeToTv(track.id, track.title, track)) return
        nonPlaylistPlaySourceTitle = null
        playbackManager.clearUpNextForSelection()
        playbackSessionManager.recordWave(waveManager.currentWaveTitle, waveManager.currentWaveSeeds)
        waveManager.playWaveTrack(index, source)
    }

    fun playPrevWaveTrack(allowRestart: Boolean = true) {
        remoteSession?.let { sendRemote(it, TvCommand.Skip(-1)); return }
        playbackSessionManager.recordWave(waveManager.currentWaveTitle, waveManager.currentWaveSeeds)
        waveManager.playPrevWaveTrack(allowRestart = allowRestart)
    }

    fun playNextWaveTrack() {
        remoteSession?.let { sendRemote(it, TvCommand.Skip(1)); return }
        playbackSessionManager.recordWave(waveManager.currentWaveTitle, waveManager.currentWaveSeeds)
        waveManager.playNextWaveTrack()
    }

    fun togglePlayPauseWave() {
        if ((devices.station || isDesktopSelected) && tvWaveActive) {
            remoteSession?.let { sendRemote(it, TvCommand.Pause(it.playing)) }
            return
        }
        selectedTv?.let {
            if (tvWaveActive) setTvPlaying(it.paused || tvEnded)
            else startTvWave(null, emptyList())
            return
        }
        if (devices.remote) {
            startTvWave(null, emptyList())
            return
        }
        waveManager.togglePlayPauseWave()
    }

    fun skipWaveTrack() {
        remoteSession?.let { sendRemote(it, TvCommand.Skip(1)); return }
        waveManager.skipWaveTrack()
    }

    fun startThematicWave(title: String?, seeds: List<String>, autoPlay: Boolean = true) {
        if (autoPlay && startTvWave(title, seeds)) return
        if (autoPlay) playbackManager.clearUpNextForSelection()
        playbackSessionManager.recordWave(title, seeds)
        waveManager.startThematicWave(title, seeds, autoPlay = autoPlay)
    }

    fun selectWaveTheme(theme: ThematicWavePreset? = null) {
        if (devices.remote) {
            val seeds = if (devices.station) stationQueue?.seeds else tvQueue.seeds
            if (tvWaveActive && seeds == theme?.seeds.orEmpty()) togglePlayPauseWave()
            else startTvWave(theme?.title, theme?.seeds.orEmpty())
            return
        }
        if (isWaveLoading) return
        if (isWaveMode && currentWaveSeeds == theme?.seeds.orEmpty()) {
            togglePlayPauseWave()
            return
        }
        if (theme == null) resetToDefaultWave() else startThematicWave(theme.title, theme.seeds)
    }

    fun refreshDefaultThematicWaves() {
        waveManager.refreshDefaultThematicWaves()
    }

    fun resetToDefaultWave() {
        if (startTvWave(null, emptyList())) return
        playbackManager.clearUpNextForSelection()
        playbackSessionManager.recordWave(null, emptyList())
        waveManager.resetToDefaultWave()
    }

    fun saveNewToken(tokenOrUrl: String, onComplete: ((Boolean) -> Unit)? = null) {
        settingsManager.saveNewToken(tokenOrUrl, onComplete)
    }

    fun saveNewSession(tokenOrCookie: String) {
        settingsManager.saveNewSession(tokenOrCookie)
    }

    fun exchangeTokenForSession(tokenOrUrl: String, onComplete: ((Boolean) -> Unit)? = null) {
        settingsManager.exchangeTokenForSession(tokenOrUrl, onComplete)
    }

    fun saveMusicPath(newPath: String) {
        settingsManager.saveMusicPath(newPath)
    }

    var highlightedTrackId by mutableStateOf<String?>(null)
        private set
    var highlightedTrackTitle by mutableStateOf<String?>(null)
        private set

    fun highlightTrack(trackId: String, fallbackTitle: String? = null) {
        highlightedTrackId = trackId
        highlightedTrackTitle = fallbackTitle
        scope.launch {
            delay(4000)
            if (highlightedTrackId == trackId) {
                highlightedTrackId = null
                highlightedTrackTitle = null
            }
        }
    }

    private var cachedLocalTracks: List<FullTrackInfo> = emptyList()
    private var cachedLocalTracksKey: String = ""
    private var cachedLocalTracksVersion: Long = -1L
    private val localTracksLock = Any()

    fun getCachedLocalTracks(): List<FullTrackInfo> {
        val storagePath = settingsManager.musicStoragePath.trim()
        val sourcesSnapshot = localMediaManager.customSources.toList()
        val currentVersion = LocalTrackResolver.globalCacheVersion
        val currentKey = buildString {
            append(storagePath).append(";")
            for (src in sourcesSnapshot) {
                append(src.id).append(":").append(src.path).append(";")
            }
        }

        synchronized(localTracksLock) {
            if (cachedLocalTracksVersion == currentVersion && cachedLocalTracksKey == currentKey && cachedLocalTracks.isNotEmpty()) {
                return cachedLocalTracks
            }

            val allTracks = mutableListOf<FullTrackInfo>()
            val scannedFolders = mutableSetOf<String>()

            // 1. Сканируем пользовательские источники (папки, одиночные файлы, плейлисты)
            for (src in sourcesSnapshot) {
                try {
                    when (src.type) {
                        LocalSourceType.FOLDER -> {
                            val cleanPath = src.path.trim().replace('\\', '/')
                            if (cleanPath.isNotBlank() && scannedFolders.add(cleanPath)) {
                                allTracks.addAll(scanDownloadedTracks(cleanPath))
                            }
                        }
                        LocalSourceType.SINGLE_FILE,
                        LocalSourceType.PLAYLIST_FILE -> {
                            allTracks.addAll(localMediaManager.getTracksForSource(src))
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.e("SearchViewModel", "Ошибка сканирования источника '${src.name}': ${e.message}")
                }
            }

            // 2. Сканируем стандартную папку хранилища, если она ещё не была охвачена
            val cleanStorage = storagePath.replace('\\', '/')
            if (cleanStorage.isNotBlank()) {
                val alreadyCovered = scannedFolders.any { folder ->
                    cleanStorage == folder || cleanStorage.startsWith(folder.trimEnd('/') + "/")
                }
                if (!alreadyCovered && scannedFolders.add(cleanStorage)) {
                    try {
                        allTracks.addAll(scanDownloadedTracks(cleanStorage))
                    } catch (e: Exception) {
                        AppLogger.e("SearchViewModel", "Ошибка сканирования storagePath: ${e.message}")
                    }
                }
            }

            val deduplicated = allTracks.distinctBy { it.realId ?: it.id }
            cachedLocalTracks = deduplicated
            cachedLocalTracksKey = currentKey
            cachedLocalTracksVersion = currentVersion
            return deduplicated
        }
    }

    suspend fun getSearchSuggestions(query: String): List<SearchSuggestion> {
        val text = query.trim()
        if (text.isEmpty() || DeepLinkHandler.extractTrackId(text) != null) return emptyList()
        return withContext(DispatcherIO) {
            val localTracks = getCachedLocalTracks()
            val results = if (currentAccessToken.isBlank()) emptyList() else try {
                repository.searchSuggestions(text).result?.results.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            buildSearchSuggestions(text, results, localTracks)
        }
    }

    fun selectSearchSuggestion(suggestion: SearchSuggestion) {
        searchQuery = suggestion.title
        when (suggestion.type) {
            SearchSuggestionType.LOCAL_TRACK -> suggestion.localTrack?.let {
                openLocalTrackInDownloadedList(it)
            } ?: performSearch()
            SearchSuggestionType.ARTIST -> suggestion.artist?.let {
                loadArtistProfile(it.id, it.name)
            } ?: performSearch()
            SearchSuggestionType.TRACK,
            SearchSuggestionType.QUERY -> performSearch()
        }
    }

    fun openLocalTrackInDownloadedList(track: FullTrackInfo) {
        searchQuery = track.title
        clearSearch()
        closeArtistTracks()

        val filePath = (track.realId ?: track.id.removePrefix("local:")).replace('\\', '/')
        val storagePath = settingsManager.musicStoragePath.trim().replace('\\', '/')

        val matchingCustomSource = localMediaManager.customSources.firstOrNull { src ->
            val srcPath = src.path.trim().replace('\\', '/')
            when (src.type) {
                LocalSourceType.FOLDER -> filePath == srcPath || filePath.startsWith(srcPath.trimEnd('/') + "/")
                LocalSourceType.SINGLE_FILE -> filePath.equals(srcPath, ignoreCase = true)
                LocalSourceType.PLAYLIST_FILE -> {
                    localMediaManager.parseM3uFile(src.path).any { it.replace('\\', '/').equals(filePath, ignoreCase = true) }
                }
            }
        }

        val inStoragePath = storagePath.isNotBlank() && (
            filePath == storagePath || filePath.startsWith(storagePath.trimEnd('/') + "/")
        )

        if (matchingCustomSource != null && (!inStoragePath || matchingCustomSource.path.length >= storagePath.length)) {
            when (matchingCustomSource.type) {
                LocalSourceType.FOLDER -> {
                    openFolderPlaylist(
                        folderPath = matchingCustomSource.path,
                        folderName = matchingCustomSource.name,
                        source = matchingCustomSource,
                        restoreTrackId = null,
                        isRecursive = true,
                        origin = TracksListOrigin.HOME
                    )
                }
                else -> {
                    openCustomSource(matchingCustomSource)
                }
            }
        } else {
            loadDownloadedTracksPlaylist()
        }

        requestScrollToTrack(track.id)
        highlightTrack(track.id)
    }

    fun performSearch() {
        val query = searchQuery.trim()
        if (query.isBlank() || isLoading) return

        // 🔗 Если в поиск вставлена ссылка или ID трека из YamSync / Яндекс Музыки
        val linkTrackId = DeepLinkHandler.extractTrackId(query)
        if (linkTrackId != null) {
            playTrackByExternalId(linkTrackId)
            return
        }

        if (currentAccessToken.isBlank()) {
            val local = findMatchingLocalTracks(query)
            if (local.isNotEmpty()) {
                val typedResults = local.map { TypedResult("track", track = it.toTrackInfo()) }
                searchSessionId++
                searchResult = YandexMusicResponse(result = SearchResult(text = query, results = typedResults))
                return
            }
            errorMessage = "⚠️ Требуется авторизация. Пожалуйста, откройте настройки (шестерёнка вверху) и сохраните OAuth токен Яндекс Музыки."
            return
        }

        isDownloadedTracksScreen = false
        launchSafe {
            isLoading = true
            errorMessage = null
            resetPagination()
            try {
                val localMatches = withContext(DispatcherIO) {
                    findMatchingLocalTracks(query)
                }
                val onlineResult = withContext(DispatcherIO) {
                    try {
                        repository.searchInstant(query)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
                if (localMatches.isNotEmpty()) {
                    val localTypedResults = localMatches.map { TypedResult("track", track = it.toTrackInfo()) }
                    val onlineList = onlineResult?.result?.results.orEmpty()
                    val merged = localTypedResults + onlineList
                    val baseResult = onlineResult?.result ?: SearchResult(text = query)
                    searchSessionId++
                    searchResult = (onlineResult ?: YandexMusicResponse()).copy(
                        result = baseResult.copy(results = merged)
                    )
                } else if (onlineResult != null) {
                    searchSessionId++
                    searchResult = onlineResult
                } else {
                    errorMessage = "Не удалось выполнить поиск"
                }
                searchResult?.result?.results?.let { items ->
                    val searchTracks = items.mapNotNull { it.track?.toFullTrackInfo() }
                    aiLabelingManager.prefetchTracks(searchTracks, limit = 25)
                    items.take(25).forEach { item ->
                        item.artist?.id?.let { aiLabelingManager.ensureArtistChecked(it) }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                errorMessage = e.message ?: e.toString()
                AppLogger.e("SearchViewModel", "Ошибка поиска: ${e.message}")
            } finally {
                isLoading = false
            }
        }
    }

    private fun findMatchingLocalTracks(query: String): List<FullTrackInfo> {
        val text = query.trim()
        if (text.isBlank()) return emptyList()
        val queryWords = text.lowercase().split(" ", "-", "_").filter { it.isNotBlank() }
        return getCachedLocalTracks().filter { t ->
            val title = t.title.lowercase()
            val artists = t.artists.joinToString(" ") { it.name }.lowercase()
            val albums = t.albums.joinToString(" ") { it.title }.lowercase()
            val fileName = (t.realId?.substringAfterLast('/') ?: "").lowercase()

            title.contains(text, ignoreCase = true) ||
            artists.contains(text, ignoreCase = true) ||
            albums.contains(text, ignoreCase = true) ||
            fileName.contains(text, ignoreCase = true) ||
            (queryWords.size > 1 && queryWords.all { w ->
                title.contains(w) || artists.contains(w) || fileName.contains(w) || albums.contains(w)
            })
        }
    }

    /**
     * 🔍 Сброс поискового запроса и скрытие результатов поиска
     */
    fun clearSearch() {
        searchQuery = ""
        searchResult = null
        errorMessage = null
        if (!trackListNavigation.isPreview) currentOpenUserPlaylist = null
    }

    fun loadDownloadedTracksPlaylist(restoreTrackId: String? = null, forceRefresh: Boolean = false) {
        if (restoreTrackId == null) {
            browseTrackList(LastPlaybackSession(type = LastPlaybackType.DOWNLOADED, title = "Загруженная музыка")) {
                it.loadDownloadedTracksPlaylist(previewOnly = true, forceRefresh = forceRefresh)
            }
        } else {
            playbackListForNavigation().loadDownloadedTracksPlaylist(restoreTrackId, forceRefresh = forceRefresh)
        }
    }

    fun loadArtistProfile(
        artistId: String,
        artistName: String? = null,
        addToBackStack: Boolean = false
    ) {
        queueScrollRequest = null
        val origin = tracksListOrigin
        if (!addToBackStack) {
            closeAllTrackListPreviews()
        }
        val coordinator = createTrackListCoordinator().apply { isBrowsingPreview = true }
        val session = LastPlaybackSession(
            type = LastPlaybackType.ARTIST_PROFILE,
            artistId = artistId,
            artistName = artistName,
            title = artistName?.takeIf { it.isNotBlank() } ?: "Исполнитель"
        )
        if (addToBackStack) {
            trackListNavigation.push(coordinator, session)
        } else {
            trackListNavigation.browse(coordinator, session)
        }
        coordinator.loadArtistProfile(artistId, artistName)
        coordinator.tracksListOrigin = if (addToBackStack) {
            if (origin == TracksListOrigin.SEARCH && searchResult != null) TracksListOrigin.SEARCH else TracksListOrigin.HOME
        } else {
            if (searchResult != null) TracksListOrigin.SEARCH else origin
        }
    }

    fun loadArtistPopularTracks(
        artistId: String,
        artistName: String? = null,
        restoreTrackId: String? = null,
        addToBackStack: Boolean = false
    ) {
        queueScrollRequest = null
        val origin = tracksListOrigin
        if (restoreTrackId != null) {
            playbackListForNavigation().loadArtistPopularTracks(artistId, artistName, restoreTrackId)
            return
        }
        if (!addToBackStack) {
            closeAllTrackListPreviews()
        }
        val coordinator = createTrackListCoordinator().apply { isBrowsingPreview = true }
        val session = LastPlaybackSession(
            type = LastPlaybackType.ARTIST,
            artistId = artistId,
            artistName = artistName,
            title = if (!artistName.isNullOrBlank()) "Популярные: $artistName" else "Популярные треки"
        )
        if (addToBackStack) {
            trackListNavigation.push(coordinator, session)
        } else {
            trackListNavigation.browse(coordinator, session)
        }
        coordinator.loadArtistPopularTracks(artistId, artistName, recordPlaybackSession = false)
        coordinator.tracksListOrigin = if (addToBackStack) {
            if (origin == TracksListOrigin.SEARCH && searchResult != null) TracksListOrigin.SEARCH else TracksListOrigin.HOME
        } else {
            if (searchResult != null) TracksListOrigin.SEARCH else origin
        }
    }

    fun loadArtistTracks(
        artistId: String,
        artistName: String? = null,
        restoreTrackId: String? = null,
        addToBackStack: Boolean = false
    ) {
        if (restoreTrackId != null) {
            playbackListForNavigation().loadArtistPopularTracks(artistId, artistName, restoreTrackId)
            return
        }
        loadArtistProfile(artistId, artistName, addToBackStack = addToBackStack)
    }

    private fun startTvList(trackId: String, shuffle: Boolean = false): Boolean {
        if (trackListCoordinator.isTvQueue && !shuffle) return false
        if (isDesktopSelected) {
            val info = loadedTracks.firstOrNull { it.id == trackId || it.realId == trackId }
            val id = info?.resolvedYandexTrackId() ?: trackId.substringBefore(':')
            val list = TvQueueManager.playlist(loadedTracks.toList(), trackListCoordinator.allTrackIds)
            val index = list.indexOfFirst { it.id == id }
            if (index < 0) return routeToTv(trackId, info?.title.orEmpty(), info)
            val start = if (shuffle) 0 else (index - DESKTOP_QUEUE_LIMIT / 2).coerceAtLeast(0)
            val tracks = if (shuffle) listOf(list[index]) + list.filterIndexed { i, _ -> i != index }.shuffled()
                else list.drop(start)
            launchDesktop(DesktopRequest("play", selectedSession.trackId,
                tracks = tracks.take(DESKTOP_QUEUE_LIMIT).map(::desktopTrack),
                index = if (shuffle) 0 else index - start))
            return true
        }
        if (devices.station) {
            val info = loadedTracks.firstOrNull { it.id == trackId || it.realId == trackId }
            val id = info?.resolvedYandexTrackId() ?: trackId.substringBefore(':')
            val list = TvQueueManager.playlist(loadedTracks.toList(), trackListCoordinator.allTrackIds)
            val skipped = maxOf(loadedTracks.size, trackListCoordinator.allTrackIds.size) - list.size
            if (skipped > 0) showMessage("Без идентификатора Яндекс Музыки пропущено треков: $skipped")
            stationQueues.startList(trackListCoordinator.currentScreenTitle, list, list.indexOfFirst { it.id == id }, shuffle)
            return true
        }
        val current = selectedTv ?: return false
        val track = loadedTracks.firstOrNull { it.id == trackId || it.realId == trackId } ?: return false
        tvSelectionJob?.cancel()
        tvQueue.startPlaylist(current, trackListCoordinator.currentScreenTitle, loadedTracks.toList(),
            trackListCoordinator.allTrackIds, track.resolvedYandexTrackId() ?: trackId, shuffle)
        return true
    }

    fun playTrackFromDisplayedList(trackId: String, trackTitle: String, artistName: String) {
        if (startTvList(trackId)) return
        if (devices.remote) {
            val info = loadedTracks.firstOrNull { it.id == trackId || it.realId == trackId }
            if (routeToTv(trackId, trackTitle, info)) return
        }
        nonPlaylistPlaySourceTitle = null
        if (trackListNavigation.isPreview) {
            val selected = trackListNavigation.selectTrackWithDiscarded()
            selected?.discarded?.forEach { it.dispose() }
            if (selected != null) {
                retireTrackListKeys(selected.discardedKeys)
                playbackSessionManager.recordSession(selected.session)
            }
            trackListCoordinator.isBrowsingPreview = false
            playlistManager.currentOpenUserPlaylist = trackListCoordinator.viewedUserPlaylist
            playTrack(trackId, trackTitle, artistName)
        } else {
            val waveIndex = if (isWaveMode) waveTracks.indexOfFirst { it.id == trackId } else -1
            if (waveIndex >= 0) playWaveTrack(waveIndex)
            else playTrack(trackId, trackTitle, artistName)
        }
    }

    fun startPlaylistShuffle() {
        val tracks = trackListCoordinator.loadedTracks.toList()
        if (tracks.isEmpty()) return

        val candidates = if (playlistManager.dislikedTrackIds.isEmpty()) {
            tracks
        } else {
            tracks.filterNot {
                !isTrackFromLocalFile(it) &&
                    playlistManager.isTrackDisliked(it.resolvedYandexTrackId() ?: it.id)
            }
        }
        val picked = (if (candidates.isNotEmpty()) candidates else tracks).random()
        if (startTvList(picked.id, shuffle = true)) return
        if (devices.remote) {
            routeToTv(picked.id, picked.title, picked)
            return
        }
        playbackManager.queueManager.setShuffle(true)
        playbackManager.queueManager.resetShuffleCycle()
        playTrackFromDisplayedList(
            trackId = picked.id,
            trackTitle = picked.title,
            artistName = picked.artists.joinToString { it.name }
        )
    }

    data class ArtistPickerPrompt(
        val trackTitle: String,
        val artists: List<FullArtistInfo>,
        val targetOrigin: TracksListOrigin? = null,
        val addToBackStack: Boolean = false
    )

    var pendingArtistPicker by mutableStateOf<ArtistPickerPrompt?>(null)
        private set

    fun dismissArtistPicker() {
        pendingArtistPicker = null
    }

    fun selectArtistFromPicker(artist: FullArtistInfo, onOpened: () -> Unit = {}) {
        val prompt = pendingArtistPicker ?: return
        pendingArtistPicker = null
        loadArtistProfile(
            artistId = artist.id.toString(),
            artistName = artist.name,
            addToBackStack = prompt.addToBackStack
        )
        if (prompt.targetOrigin != null) {
            tracksListOrigin = prompt.targetOrigin
        }
        onOpened()
    }

    private var artistLookupJob: Job? = null
    private var albumLookupJob: Job? = null

    fun openCurrentTrackArtist(
        origin: TracksListOrigin = TracksListOrigin.MOBILE_PLAYER,
        onOpened: () -> Unit = {}
    ) {
        val track = getCurrentPlayingTrackInfo() ?: return
        openTrackArtist(
            track = track,
            fallbackName = playerArtistName,
            targetOrigin = origin,
            onOpened = onOpened
        )
    }

    fun openTrackArtist(
        track: FullTrackInfo,
        fallbackName: String = track.artists.joinToString { it.name },
        targetOrigin: TracksListOrigin? = null,
        onOpened: () -> Unit = {}
    ) {
        val artistName = fallbackName.ifBlank { track.artists.joinToString { it.name } }
        artistLookupJob?.cancel()
        artistLookupJob = launchSafe {
            try {
                val artists = withContext(DispatcherIO) {
                    resolvePlayerArtists(
                        track = track,
                        fallbackName = artistName,
                        getTrackDetails = { repository.getTracksDetails(listOf(it)).result.firstOrNull() },
                        searchArtists = { name ->
                            repository.searchInstant(name).result?.results?.mapNotNull { it.artist }.orEmpty()
                        }
                    )
                }
                if (artists.isEmpty()) {
                    val label = artistName.ifBlank { track.title }
                    showMessage("Не удалось найти исполнителя «$label»")
                    return@launchSafe
                }
                val shouldAddToBackStack = targetOrigin == null && isTracksListVisible
                if (artists.size == 1) {
                    val artist = artists.first()
                    val resolvedOrigin = targetOrigin ?: tracksListOrigin
                    loadArtistProfile(artist.id.toString(), artist.name, addToBackStack = shouldAddToBackStack)
                    if (targetOrigin != null) {
                        tracksListOrigin = resolvedOrigin
                    }
                    onOpened()
                } else {
                    pendingArtistPicker = ArtistPickerPrompt(
                        trackTitle = track.title,
                        artists = artists,
                        targetOrigin = targetOrigin,
                        addToBackStack = shouldAddToBackStack
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage("Не удалось открыть исполнителя: ${e.message ?: "ошибка сети"}")
            }
        }
    }

    fun openCurrentTrackAlbum(
        origin: TracksListOrigin = TracksListOrigin.MOBILE_PLAYER,
        onOpened: () -> Unit = {}
    ) {
        val track = getCurrentPlayingTrackInfo() ?: return
        openTrackAlbum(
            track = track,
            fallbackAlbumId = playerAlbumId,
            targetOrigin = origin,
            onOpened = onOpened
        )
    }

    fun openTrackAlbum(
        track: FullTrackInfo,
        fallbackAlbumId: Long? = null,
        targetOrigin: TracksListOrigin? = null,
        onOpened: () -> Unit = {}
    ) {
        albumLookupJob?.cancel()
        albumLookupJob = launchSafe {
            try {
                val (album, artists) = withContext(DispatcherIO) {
                    val resolvedAlbum = resolvePlayerAlbum(
                        track = track,
                        fallbackAlbumId = fallbackAlbumId,
                        getTrackDetails = { repository.getTracksDetails(listOf(it)).result.firstOrNull() },
                        searchAlbumsAndTracks = { query ->
                            repository.searchInstant(query).result?.results.orEmpty()
                        }
                    )
                    val resolvedArtists = resolvePlayerArtists(
                        track = track,
                        fallbackName = track.artists.joinToString { it.name },
                        getTrackDetails = { repository.getTracksDetails(listOf(it)).result.firstOrNull() },
                        searchArtists = { name ->
                            repository.searchInstant(name).result?.results?.mapNotNull { it.artist }.orEmpty()
                        }
                    )
                    resolvedAlbum to resolvedArtists
                }
                if (album == null || album.id <= 0L) {
                    showMessage("Не удалось найти альбом для «${track.title}»")
                    return@launchSafe
                }
                val shouldAddToBackStack = targetOrigin == null && isTracksListVisible
                val resolvedOrigin = targetOrigin ?: tracksListOrigin
                loadAlbumTracks(
                    albumId = album.id,
                    albumTitle = album.title,
                    contextArtists = artists,
                    addToBackStack = shouldAddToBackStack
                )
                if (targetOrigin != null) {
                    tracksListOrigin = resolvedOrigin
                } else if (shouldAddToBackStack) {
                    tracksListOrigin = if (resolvedOrigin == TracksListOrigin.SEARCH && searchResult != null) {
                        TracksListOrigin.SEARCH
                    } else {
                        TracksListOrigin.HOME
                    }
                } else if (resolvedOrigin != TracksListOrigin.FOLDER_BROWSER) {
                    tracksListOrigin = if (searchResult != null) TracksListOrigin.SEARCH else resolvedOrigin
                }
                val targetTrackId = track.resolvedYandexTrackId() ?: track.id
                requestScrollToTrack(targetTrackId, fallbackTitle = track.title)
                highlightTrack(targetTrackId, fallbackTitle = track.title)
                onOpened()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage("Не удалось открыть альбом: ${e.message ?: "ошибка сети"}")
            }
        }
    }

    private fun browseOrRestore(
        session: LastPlaybackSession,
        restoreTrackId: String?,
        addToBackStack: Boolean = false,
        load: (TrackListCoordinator) -> Unit
    ) {
        if (restoreTrackId == null) browseTrackList(session, addToBackStack = addToBackStack, load = load)
        else load(playbackListForNavigation())
    }

    fun loadPlaylist(playlist: PlaylistInfo, restoreTrackId: String? = null) = browseOrRestore(
        LastPlaybackSession(type = LastPlaybackType.YANDEX_USER_PLAYLIST, uid = playlist.uid,
            kind = playlist.kind, uuid = playlist.playlistUuid, title = playlist.title), restoreTrackId
    ) { it.loadPlaylist(playlist, restoreTrackId) }

    fun loadAlbumTracks(
        albumId: Long,
        albumTitle: String,
        contextArtists: List<FullArtistInfo> = emptyList(),
        restoreTrackId: String? = null,
        addToBackStack: Boolean = false
    ) = browseOrRestore(
        LastPlaybackSession(type = LastPlaybackType.ALBUM, albumId = albumId, title = albumTitle),
        restoreTrackId,
        addToBackStack = addToBackStack
    ) { it.loadAlbumTracks(albumId, albumTitle, contextArtists, restoreTrackId) }

    fun loadPlaylistTracks(uid: Long, kind: Long, playlistTitle: String? = null, restoreTrackId: String? = null) = browseOrRestore(
        LastPlaybackSession(type = LastPlaybackType.YANDEX_USER_PLAYLIST, uid = uid, kind = kind, title = playlistTitle), restoreTrackId
    ) { it.loadPlaylistTracks(uid, kind, playlistTitle, restoreTrackId) }

    fun loadPlaylistByUuid(uuid: String, playlistTitle: String? = null, restoreTrackId: String? = null) = browseOrRestore(
        LastPlaybackSession(type = LastPlaybackType.YANDEX_UUID, uuid = uuid, title = playlistTitle), restoreTrackId
    ) { it.loadPlaylistByUuid(uuid, playlistTitle, restoreTrackId) }

    fun loadLikesPlaylist(restoreTrackId: String? = null) = browseOrRestore(
        LastPlaybackSession(type = LastPlaybackType.YANDEX_LIKES, title = "Мне нравится"), restoreTrackId
    ) { it.loadLikesPlaylist(restoreTrackId) }

    fun loadHistory(restoreTrackId: String? = null) = browseOrRestore(
        LastPlaybackSession(type = LastPlaybackType.YANDEX_HISTORY, title = "История прослушиваний"), restoreTrackId
    ) { it.loadHistory(restoreTrackId) }

    /**
     * 🎵 Загрузка персональных плейлистов (Плейлист дня, Премьера, Дежавю и др.)
     */
    fun loadPersonalPlaylists() {
        playlistManager.loadPersonalPlaylists()
    }

    /**
     * ☁️ Загрузка пользовательских плейлистов из Яндекс Музыки
     */
    fun loadUserPlaylists() {
        playlistManager.loadUserPlaylists()
    }

    /**
     * 💾 Загрузка локальных плейлистов с диска
     */
    fun loadLocalPlaylistsFromDisk() {
        playlistManager.loadLocalPlaylistsFromDisk()
    }

    /**
     * ➕ Создать новый локальный плейлист
     */
    fun createLocalPlaylist(title: String, description: String = ""): LocalPlaylist {
        return playlistManager.createLocalPlaylist(title, description)
    }

    /**
     * ✏️ Переименовать локальный плейлист
     */
    fun renameLocalPlaylist(playlistId: String, newTitle: String) {
        playlistManager.renameLocalPlaylist(playlistId, newTitle)
    }

    /**
     * 🗑️ Удалить локальный плейлист
     */
    fun deleteLocalPlaylist(playlistId: String, deleteDownloadedTracks: Boolean = true) {
        playlistManager.deleteLocalPlaylist(playlistId, deleteDownloadedTracks)
    }

    /**
     * 🎵 Добавить трек в локальный плейлист.
     * ⚡ Если трек еще не скачан на диск — автоматически скачивает его!
     */
    fun addTrackToLocalPlaylist(playlistId: String, track: FullTrackInfo, onComplete: ((Boolean) -> Unit)? = null) {
        playlistManager.addTrackToLocalPlaylist(playlistId, track, onComplete)
    }

    /**
     * ☁️ Добавить трек в персональный плейлист Яндекс Музыки
     */
    fun addTrackToYandexPlaylist(playlist: PlaylistInfo, track: FullTrackInfo, onComplete: ((Boolean) -> Unit)? = null) {
        playlistManager.addTrackToYandexPlaylist(playlist, track, onComplete)
    }

    /**
     * 🗑️ Удалить трек из персонального плейлиста Яндекс Музыки
     */
    fun removeTrackFromYandexPlaylist(playlist: PlaylistInfo, track: FullTrackInfo, onComplete: ((Boolean) -> Unit)? = null) {
        playlistManager.removeTrackFromYandexPlaylist(
            playlist = playlist,
            track = track,
            onTrackRemoved = { cleanTrackId ->
                if (currentOpenUserPlaylist?.kind == playlist.kind) {
                    trackListCoordinator.removeTrack(cleanTrackId)
                    trackListCoordinator.removeTrack(track.id)
                }
            },
            onComplete = onComplete
        )
    }

    /**
     * 📋 Загрузить детали плейлиста Яндекс Музыки (с треками) для отображения в диалоге
     */
    suspend fun loadYandexPlaylistDetails(playlist: PlaylistInfo): io.github.audiz.models.YandexPlaylistDetails? {
        return playlistManager.loadYandexPlaylistDetails(playlist)
    }

    /**
     * 🔍 Проверить, содержится ли трек в локальном плейлисте
     */
    fun isTrackInLocalPlaylist(playlist: LocalPlaylist, track: FullTrackInfo): Boolean {
        return playlistManager.isTrackInLocalPlaylist(playlist, track)
    }

    /**
     * 🔍 Проверить, содержится ли трек хотя бы в одном плейлисте (локальном или облачном Яндекс)
     */
    fun isTrackInAnyPlaylist(track: FullTrackInfo): Boolean {
        return playlistManager.isTrackInAnyPlaylist(track)
    }

    /**
     * 🔢 Подсчитать количество плейлистов, в которых содержится трек
     */
    fun getTrackPlaylistsCount(track: FullTrackInfo): Int {
        return playlistManager.getTrackPlaylistsCount(track)
    }

    /**
     * ➖ Удалить трек из локального плейлиста по объекту трека
     */
    fun removeTrackFromLocalPlaylist(playlistId: String, track: FullTrackInfo) {
        playlistManager.removeTrackFromLocalPlaylist(
            playlistId = playlistId,
            track = track,
            onTrackRemoved = { cleanPath ->
                val playlist = localPlaylists.firstOrNull { it.id == playlistId }
                if (isDownloadedTracksScreen && currentScreenTitle == playlist?.title) {
                    trackListCoordinator.removeTrackFromLoaded { it.realId == cleanPath || it.id == track.id }
                }
            }
        )
    }

    /**
     * ☁️ Создать новый плейлист в аккаунте Яндекс Музыки
     */
    fun createYandexPlaylist(title: String, onComplete: ((PlaylistInfo?) -> Unit)? = null) {
        playlistManager.createYandexPlaylist(title, onComplete)
    }

    /**
     * ✏️ Переименовать плейлист в аккаунте Яндекс Музыки
     */
    fun renameYandexPlaylist(playlist: PlaylistInfo, newTitle: String, onComplete: ((Boolean) -> Unit)? = null) {
        val oldTitle = playlist.title
        val cleanTitle = newTitle.trim().ifBlank { oldTitle }
        playlistManager.renameYandexPlaylist(playlist, newTitle) { success ->
            if (success) {
                if (currentOpenUserPlaylist?.kind == playlist.kind) {
                    val isOffline = currentScreenTitle.contains("[Офлайн-кеш]")
                    currentScreenTitle = if (isOffline) "$cleanTitle [Офлайн-кеш]" else cleanTitle
                }
            }
            onComplete?.invoke(success)
        }
    }

    /**
     * ➖ Удалить трек из локального плейлиста
     */
    fun removeTrackFromLocalPlaylist(playlistId: String, trackPathOrId: String) {
        playlistManager.removeTrackFromLocalPlaylist(
            playlistId = playlistId,
            trackPathOrId = trackPathOrId,
            onTrackRemoved = { cleanPath ->
                val playlist = localPlaylists.firstOrNull { it.id == playlistId }
                if (isDownloadedTracksScreen && currentScreenTitle == playlist?.title) {
                    trackListCoordinator.removeTrackFromLoaded { it.realId == cleanPath || it.id == trackPathOrId }
                }
            }
        )
    }

    /**
     * 📂 Открыть локальный плейлист для просмотра; явный запуск задаётся через autoPlayFirst.
     */
    fun openLocalPlaylist(
        playlist: LocalPlaylist,
        restoreTrackId: String? = null,
        autoPlayFirst: Boolean = false
    ) {
        if (!autoPlayFirst && restoreTrackId == null) {
            browseTrackList(
                LastPlaybackSession(type = LastPlaybackType.LOCAL_PLAYLIST, id = playlist.id, title = playlist.title)
            ) { it.openLocalPlaylist(playlist, previewOnly = true) }
        } else {
            playbackListForNavigation().openLocalPlaylist(playlist, restoreTrackId, autoPlayFirst)
        }
    }

    // 📥 Активное состояние скачивания плейлиста в оффлайн
    val activePlaylistDownloadProgress: PlaylistDownloadProgress?
        get() = playlistManager.activeDownloadProgress

    /**
     * 💾 Скачать весь плейлист из Яндекс Музыки в локальный оффлайн-плейлист
     */
    var pendingBatchDownload by mutableStateOf<((String) -> Unit)?>(null)
        private set

    private fun requestBatchDownload(download: (String) -> Unit) {
        pendingBatchDownload = download
    }

    fun dismissBatchDownload() {
        pendingBatchDownload = null
    }

    fun confirmBatchDownload(quality: String) {
        val download = pendingBatchDownload
        dismissBatchDownload()
        download?.invoke(quality)
    }

    fun downloadYandexPlaylistToLocal(playlist: PlaylistInfo) = requestBatchDownload { quality ->
        playlistManager.downloadYandexPlaylistToLocal(playlist, quality)
    }

    /**
     * 💿 Скачать весь текущий альбом напрямую в библиотеку на диске
     */
    fun downloadCurrentAlbum() = requestBatchDownload { quality ->
        val details = trackListCoordinator.currentAlbumDetails
        val loaded = trackListCoordinator.loadedTracks.toList()
        val allIds = trackListCoordinator.allTrackIds.ifEmpty {
            details?.allIds.orEmpty()
        }
        val albumTitle = details?.album?.title?.takeIf { it.isNotBlank() }
            ?: currentScreenTitle.removeSuffix(" [Офлайн-кеш]").trim().ifBlank { "Альбом" }
        val albumId = details?.album?.id?.toString() ?: "album_${albumTitle.hashCode()}"
        val preloaded = if (loaded.isNotEmpty()) loaded else details?.flatTracks.orEmpty()
        playlistManager.downloadTracksCollectionToLibrary(
            collectionId = "album:$albumId",
            collectionTitle = albumTitle,
            rawTrackIds = allIds,
            quality = quality,
            preloadedTracks = preloaded
        )
    }

    /**
     * ❤️ Скачать весь плейлист «Мне нравится» напрямую в библиотеку на диске
     */
    fun downloadLikesPlaylist() = requestBatchDownload { quality ->
        val loaded = trackListCoordinator.loadedTracks.toList()
        val allIds = trackListCoordinator.allTrackIds
        playlistManager.downloadTracksCollectionToLibrary(
            collectionId = "likes",
            collectionTitle = "Мне нравится",
            rawTrackIds = allIds,
            quality = quality,
            preloadedTracks = loaded,
            resolveTrackIdsIfEmpty = {
                withContext(DispatcherIO) {
                    val uuid = repository.getLikesPlaylistUuid()
                    repository.getPlaylistWithTracksByUuid(uuid).first
                }
            }
        )
    }

    /**
     * ⏹️ Отменить текущее скачивание плейлиста
     */
    fun togglePlaylistDownloadPause() = playlistManager.togglePlaylistDownloadPause()

    fun cancelPlaylistDownload() {
        playlistManager.cancelPlaylistDownload()
    }

    /**
     * 📋 Экспорт локального плейлиста в файл .m3u8
     */
    fun exportLocalPlaylist(playlistId: String): String {
        return playlistManager.exportLocalPlaylist(playlistId)
    }

    /**
     * ➕ Добавить пользовательский источник (директорию, отдельный файл или M3U)
     */
    fun addCustomSource(path: String, customName: String? = null): CustomMediaSource? {
        return localMediaManager.addSource(path, customName)?.also {
            trackSourceOverrideManager.notifySourcesUpdated()
            playbackManager.refreshUpNextPreload()
        }
    }

    /**
     * 🗑️ Удалить пользовательский источник из сохраненных
     */
    fun removeCustomSource(id: String) {
        localMediaManager.removeSource(id)
        trackSourceOverrideManager.notifySourcesUpdated()
        playbackManager.refreshUpNextPreload()
    }

    /**
     * 📂 Открыть пользовательский источник (папку, отдельный аудиофайл или M3U-плейлист)
     */
    fun openCustomSource(source: CustomMediaSource, restoreTrackId: String? = null, forceRefresh: Boolean = false) {
        if (restoreTrackId == null) {
            browseTrackList(LastPlaybackSession(
                type = LastPlaybackType.CUSTOM_SOURCE, sourceId = source.id, path = source.path, title = source.name
            )) { it.openCustomSource(source, previewOnly = true, forceRefresh = forceRefresh) }
        } else {
            playbackListForNavigation().openCustomSource(source, restoreTrackId, forceRefresh = forceRefresh)
        }
    }

    /**
     * 🔍 Получить листинг содержимого директории для проводника
     */
    fun browseFolder(folderPath: String, rootPath: String? = null): FolderListing {
        return trackListCoordinator.browseFolder(folderPath, rootPath)
    }

    /**
     * 📁 Воспроизвести выбранную папку или подпапку (рекурсивно или только файлы текущей папки)
     */
    fun playFolder(
        folderPath: String,
        folderName: String,
        source: CustomMediaSource? = null,
        isRecursive: Boolean = true
    ) = playbackListForNavigation().playFolder(folderPath, folderName, source, isRecursive)

    /**
     * 📁 Просмотреть треки папки или восстановить её сессию по restoreTrackId.
     */
    fun openFolderPlaylist(
        folderPath: String,
        folderName: String,
        source: CustomMediaSource? = null,
        restoreTrackId: String? = null,
        isRecursive: Boolean = true,
        origin: TracksListOrigin = if (source != null) TracksListOrigin.FOLDER_BROWSER else TracksListOrigin.HOME,
        forceRefresh: Boolean = false
    ) {
        if (restoreTrackId == null) {
            browseTrackList(
                LastPlaybackSession(
                    type = LastPlaybackType.CUSTOM_FOLDER,
                    sourceId = source?.id,
                    path = folderPath,
                    title = folderName,
                    isRecursive = isRecursive
                )
            ) { it.openFolderPlaylist(folderPath, folderName, source, isRecursive = isRecursive, previewOnly = true, origin = origin, forceRefresh = forceRefresh) }
        } else {
            playbackListForNavigation().openFolderPlaylist(folderPath, folderName, source, restoreTrackId, isRecursive, origin = origin, forceRefresh = forceRefresh)
        }
    }

    /**
     * 🎵 Воспроизвести отдельный локальный трек и сформировать очередь из треков папки
     */
    fun playSingleLocalTrack(
        track: FullTrackInfo,
        folderTracks: List<FullTrackInfo> = listOf(track),
        folderName: String? = null,
        folderPath: String? = null,
        source: CustomMediaSource? = null
    ) = playbackListForNavigation().playSingleLocalTrack(track, folderTracks, folderName, folderPath, source)

    /**
     * Догружает следующую пачку треков (вызывается при скролле)
     */
    fun loadNextPage() = trackListCoordinator.loadNextPage()

    /**
     * 📥 Постепенно загружает все оставшиеся страницы (как непрерывный скролл)
     */
    fun loadAllRemainingPages() = trackListCoordinator.loadAllRemainingPages()

    /**
     * 🔥 ФУНКЦИЯ СКАЧИВАНИЯ ТРЕКА ПО КЛИКУ (ОБНОВЛЕНО: принимает artistName)
     */
    fun downloadTrack(trackId: String, trackTitle: String, artistName: String) {
        if (isLocalTrackId(trackId)) {
            downloadManager.downloadTrack(trackId, trackTitle, artistName)
            return
        }
        val track = findTrackForDiskAction(trackId, trackTitle, artistName)
        scope.launch {
            val localPath = withContext(DispatcherIO) {
                trackSourceOverrideManager.resolveLocalSubstitutionPath(track)
            }
            if (localPath != null) {
                requestedTrackSourceDialog = track
            } else {
                downloadManager.downloadTrack(trackId, trackTitle, artistName)
            }
        }
    }

    private fun findTrackForDiskAction(trackId: String, title: String, artist: String): FullTrackInfo =
        playbackManager.findTrackInfo(trackId)
            ?: loadedTracks.firstOrNull { it.id == trackId }
            ?: currentWaveTrack?.takeIf { it.id == trackId }
            ?: FullTrackInfo(id = trackId, title = title, artists = listOf(FullArtistInfo(id = 0L, name = artist)))

    /**
     * 📁 Экспортировать / сохранить трек в произвольную директорию на устройстве
     */
    fun saveTrackToCustomFolder(
        track: FullTrackInfo,
        targetDirectory: String,
        customFileName: String? = null,
        onComplete: ((String?) -> Unit)? = null
    ) = downloadManager.saveTrackToCustomFolder(track, targetDirectory, customFileName, onComplete)

    /**
     * 💾 Сохранить трек по конкретному выбранному пути файла (из системного Save As диалога)
     */
    fun saveTrackToFilePath(
        track: FullTrackInfo,
        targetFilePath: String,
        onComplete: ((String?) -> Unit)? = null
    ) = downloadManager.saveTrackToFilePath(track, targetFilePath, onComplete)

    /**
     * 🗑️ Удалить трек с диска
     */
    fun deleteTrack(trackId: String, trackTitle: String, artistName: String) {
        val track = findTrackForDiskAction(trackId, trackTitle, artistName)
        val title = trackTitle.ifBlank { track.title }
        val artist = artistName.ifBlank { track.artists.joinToString { it.name } }
        if (isLocalTrackId(trackId) && resolveTrackOrigin(track) == TrackOrigin.LOCAL_FILE) {
            downloadManager.deleteTrack(trackId, title, artist)
            return
        }
        scope.launch {
            val copyPath = withContext(DispatcherIO) {
                val linkedPath = trackSourceOverrideManager.resolveLocalSubstitutionPath(track)
                val knownPath = sequenceOf(trackId, track.realId, track.id)
                    .filterNotNull().firstOrNull(::isLocalTrackId)?.let { resolveLocalPath(it) }
                downloadManager.getDownloadedCopyPath(artist, title, linkedPath, knownPath)
            }
            if (copyPath != null) {
                downloadManager.deleteTrack(trackId, title, artist, downloadedCopyPath = copyPath)
            }
        }
    }

    /**
     * 🧹 Очистить кеш плейлистов
     */
    fun clearPlaylistsCache() = downloadManager.clearPlaylistsCache()

    /**
     * 💣 Удалить все скачанные треки с диска
     */
    fun clearAllDownloadedMusic() = downloadManager.clearAllDownloadedMusic()

    fun sanitizeKeepSpaces(input: String): String = downloadManager.sanitizeKeepSpaces(input)

    /**
     * Проверка, скачан ли трек на диск (в HQ или LQ или в корневую папку)
     */
    fun isTrackDownloaded(artistName: String, trackTitle: String): Boolean =
        downloadManager.peekTrackDownloaded(artistName, trackTitle)


    private fun resetPagination() = trackListCoordinator.resetPagination()

    fun closeArtistTracks(forceCloseToRoot: Boolean = false) {
        queueScrollRequest = null
        if (forceCloseToRoot) {
            val hadPreview = trackListNavigation.isPreview
            closeAllTrackListPreviews()
            isTracksListVisible = false
            if (!hadPreview) {
                isDownloadedTracksScreen = false
                tracksListOrigin = TracksListOrigin.HOME
                resetBrowsedFolder()
            }
            return
        }
        val popped = trackListNavigation.popPreview()
        if (popped != null) {
            popped.closed.dispose()
            if (popped.key >= 0L) retireTrackListKeys(listOf(popped.key))
            isLoading = trackListCoordinator.isCoordinatorLoading
            isTracksListVisible = popped.returnToParent
            return
        }
        isTracksListVisible = false
        isDownloadedTracksScreen = false
        tracksListOrigin = TracksListOrigin.HOME
        resetBrowsedFolder()
    }

    /**
     * 🎶 Переключить отображение экрана очереди воспроизведения
     */
    fun toggleQueueView() {
        if (devices.remote) {
            if (trackListCoordinator.isTvQueue && isTracksListVisible) closeArtistTracks()
            else openQueueView()
            return
        }
        queueScrollRequest = null
        val wasPreview = trackListNavigation.isPreview
        closeAllTrackListPreviews()
        if (wasPreview) isTracksListVisible = false
        trackListCoordinator.toggleQueueView(
            isWaveMode = isWaveMode,
            waveTracks = waveTracks,
            waveTitle = waveManager.currentWaveTitle,
            isTracksListVisible = isTracksListVisible,
            setTracksListVisible = { isTracksListVisible = it }
        )
        if (isTracksListVisible) requestScrollToPlayingTrack()
    }

    /**
     * 🎶 Открыть экран очереди воспроизведения
     */
    fun openQueueView(origin: TracksListOrigin = TracksListOrigin.HOME) {
        queueScrollRequest = null
        closeAllTrackListPreviews()
        remoteSession?.let { session ->
            if (session.queue.isEmpty()) return
            val list = createTrackListCoordinator().apply {
                isBrowsingPreview = true
                isTvQueue = true
            }
            trackListNavigation.browse(list, null)
            val name = when {
                isDesktopSelected -> null
                devices.station -> stationQueue?.title
                else -> tvQueue.title
            }
            list.setExternalCollection(name ?: "Очередь · ${session.device.name}", session.queue)
            list.tracksListOrigin = origin
            session.trackId?.let { requestScrollToTrack(it) }
            return
        }
        trackListCoordinator.openQueueView(
            origin = origin,
            isWaveMode = isWaveMode,
            waveTracks = waveTracks,
            waveTitle = waveManager.currentWaveTitle
        )
        if (isTracksListVisible) requestScrollToPlayingTrack()
    }

    // ==========================================
    // 🎵 УПРАВЛЕНИЕ АУДИОПЛЕЕРОМ
    // ==========================================

    // ==========================================
    // 🎵 УПРАВЛЕНИЕ АУДИОПЛЕЕРОМ (Делегировано в PlaybackManager)
    // ==========================================

    fun playTrack(
        trackId: String,
        trackTitle: String,
        artistName: String,
        albumId: Long? = null,
        isManualSelection: Boolean = true,
        isWave: Boolean = false,
        source: TrackPlaySource = TrackPlaySource.PLAY
    ) {
        if (isManualSelection && devices.remote) {
            val info = loadedTracks.firstOrNull { it.id == trackId || it.realId == trackId }
            if (routeToTv(trackId, trackTitle, info, albumId)) return
        }
        if (trackListNavigation.isPreview && trackListCoordinator.loadedTracks.any { it.id == trackId || it.realId == trackId }) {
            val selected = trackListNavigation.selectTrackWithDiscarded()
            selected?.discarded?.forEach { it.dispose() }
            if (selected != null) {
                retireTrackListKeys(selected.discardedKeys)
                playbackSessionManager.recordSession(selected.session)
            }
            trackListCoordinator.isBrowsingPreview = false
            playlistManager.currentOpenUserPlaylist = trackListCoordinator.viewedUserPlaylist
        }

        val cleanId = trackId.removePrefix("local:")
        val targetCoverUri = loadedTracks.firstOrNull {
            it.id == trackId || it.realId == trackId ||
            it.id.removePrefix("local:") == cleanId ||
            it.realId?.removePrefix("local:") == cleanId
        }?.effectiveCoverUri
            ?: searchResult?.result?.results?.firstOrNull {
                it.track?.id == trackId || it.track?.id?.removePrefix("local:") == cleanId
            }?.track?.coverUri
            ?: waveManager.currentWaveTrack?.takeIf {
                it.id == trackId || it.id.removePrefix("local:") == cleanId
            }?.effectiveCoverUri

        if (!isWave) {
            waveManager.resetWaveMode()
            playbackSessionManager.updateLastTrack(
                trackId = trackId,
                trackTitle = trackTitle,
                artistName = artistName,
                coverUri = targetCoverUri
            )
        }

        playbackManager.playTrack(
            targetTrackId = trackId,
            targetTrackTitle = trackTitle,
            targetArtistName = artistName,
            targetAlbumId = albumId,
            targetCoverUri = targetCoverUri,
            isManualSelection = isManualSelection,
            isWave = isWave,
            source = source
        )
    }

    /** Запуск трека по внешнему ID (например, из Deep Link) */
    fun playTrackByExternalId(trackId: String) =
        playbackListForNavigation().playTrackByExternalId(trackId)

    fun playTrackForceLQ(
        trackId: String,
        trackTitle: String,
        artistName: String,
        source: TrackPlaySource = TrackPlaySource.PLAY
    ) {
        playbackManager.playTrackForceLQ(
            targetTrackId = trackId,
            targetTrackTitle = trackTitle,
            targetArtistName = artistName,
            source = source
        )
    }

    fun togglePlayPause() {
        if (playbackManager.trackId == null && waveManager.currentWaveTrack != null) {
            waveManager.playWaveTrack(waveManager.waveCurrentIndex)
        } else {
            playbackManager.togglePlayPause()
        }
    }

    fun stopPlayback() = playbackManager.stopPlayback()

    fun seekPlayer(positionMs: Long) = playbackManager.seekTo(positionMs)

    private var nonPlaylistPlaySourceTitle by mutableStateOf<String?>(null)

    val activePlaylistTitle: String?
        get() {
            if (isWaveMode) return null
            nonPlaylistPlaySourceTitle?.takeIf { it.isNotBlank() }?.let { return it }
            val active = trackListNavigation.active
            val folderName = active.activeQueueFolderName?.takeIf { it.isNotBlank() }
            if (folderName != null) return folderName
            val screenTitle = active.currentScreenTitle
                .removeSuffix(" [Офлайн-кеш]")
                .trim()
                .takeIf { it.isNotBlank() && it != "Загружено треков" }
            if (screenTitle != null) return screenTitle
            return playbackSessionManager.currentSession
                ?.takeIf { it.type != LastPlaybackType.WAVE }
                ?.title
                ?.takeIf { it.isNotBlank() }
        }

    fun playTrackFromSearch(trackId: String, trackTitle: String, artistName: String) {
        nonPlaylistPlaySourceTitle = "Поиск"
        playTrack(trackId, trackTitle, artistName)
    }

    val activeQueueTracks: List<FullTrackInfo>
        get() = if (isWaveMode && waveTracks.isNotEmpty()) waveTracks else trackListNavigation.active.loadedTracks

    fun playTrackFromActiveQueue(track: FullTrackInfo) {
        if (routeToTv(track.id, track.title, track)) return
        val waveIndex = if (isWaveMode) waveTracks.indexOfFirst { it.id == track.id } else -1
        if (waveIndex >= 0) {
            playWaveTrack(waveIndex)
        } else {
            playTrack(track.id, track.title, track.artists.joinToString { it.name })
        }
    }

    val upNextState get() = when {
        devices.station -> stationQueue?.inserts ?: io.github.audiz.player.UpNextState()
        devices.remote -> tvQueue.upNext.state
        else -> playbackManager.upNextQueue.state
    }
    val upNextContinuationTitle get() = if (devices.station) stationQueue?.title ?: "Станция"
        else if (selectedTv != null) tvQueue.title ?: "Очередь ТВ" else if (isWaveMode) currentWaveTitle ?: "Моя Волна"
        else trackListNavigation.active.currentScreenTitle

    fun addToUpNext(track: FullTrackInfo, first: Boolean = false) {
        if (isDesktopSelected) {
            launchDesktop(DesktopRequest("enqueue", selectedSession.trackId, tracks = listOf(desktopTrack(track)), first = first))
            return
        }
        if (devices.station) {
            val id = track.resolvedYandexTrackId() ?: track.id.substringBefore(':')
            if ((id.toLongOrNull() ?: 0L) <= 0L) return showMessage("Локальный файл недоступен на Станции")
            stationQueues.edit { add(track.copy(id = id), first) }
            return
        }
        if (devices.remote && selectedTv == null) {
            showMessage("Очередь выбранного устройства недоступна")
            return
        }
        if (selectedTv != null) {
            tvQueue.changePending { add(track.copy(id = track.resolvedYandexTrackId() ?: track.id), first) }
            return
        }
        playbackManager.addToUpNext(track, first)
        showMessage(if (first) "Трек будет играть следующим" else "Трек добавлен в очередь «Далее»")
    }

    fun removeFromUpNext(key: Long) {
        if (isDesktopSelected) return
        if (devices.station) return stationQueues.edit { remove(key) }
        if (selectedTv != null) return tvQueue.changePending { remove(key) }
        playbackManager.upNextQueue.remove(key)
        playbackManager.refreshUpNextPreload()
    }

    fun moveUpNext(key: Long, offset: Int) {
        if (isDesktopSelected) return
        if (devices.station) return stationQueues.edit { move(key, offset) }
        if (selectedTv != null) return tvQueue.changePending { move(key, offset) }
        playbackManager.upNextQueue.move(key, offset)
        playbackManager.refreshUpNextPreload()
    }

    fun clearUpNext() {
        if (isDesktopSelected) return
        if (devices.station) return stationQueues.edit { clearPending() }
        if (selectedTv != null) return tvQueue.changePending { clearPending() }
        playbackManager.upNextQueue.clearPending()
        playbackManager.refreshUpNextPreload()
    }

    fun playNextTrack(currentId: String? = playerTrackId, source: TrackPlaySource = TrackPlaySource.NEXT) {
        try {
            playbackManager.playNextTrack(currentId, source)
        } catch (t: Throwable) {
            AppLogger.e("SearchViewModel", "Ошибка playNextTrack: ${t.message}")
        }
    }

    fun playPrevTrack(
        currentId: String? = playerTrackId,
        source: TrackPlaySource = TrackPlaySource.PREV,
        allowRestartCurrent: Boolean = true
    ) {
        try {
            playbackManager.playPrevTrack(currentId, source, allowRestartCurrent = allowRestartCurrent)
        } catch (t: Throwable) {
            AppLogger.e("SearchViewModel", "Ошибка playPrevTrack: ${t.message}")
        }
    }

    internal fun repositoryForAuto(): MusicRepository = repository

    fun playExternalCollection(
        tracks: List<FullTrackInfo>,
        startTrackId: String,
        collectionTitle: String,
        isDownloaded: Boolean = false,
        userPlaylist: PlaylistInfo? = null,
        session: LastPlaybackSession? = null,
        allIds: List<String> = tracks.map { it.id }
    ) {
        if (devices.station) {
            val list = TvQueueManager.playlist(tracks, allIds)
            val id = tracks.firstOrNull { it.id == startTrackId || it.realId == startTrackId }
                ?.resolvedYandexTrackId() ?: startTrackId.substringBefore(':')
            stationQueues.startList(collectionTitle, list, list.indexOfFirst { it.id == id })
            return
        }
        nonPlaylistPlaySourceTitle = null
        val queue = playbackListForNavigation()
        queue.setExternalCollection(
            title = collectionTitle,
            tracks = tracks,
            allIds = allIds,
            isDownloaded = isDownloaded,
            userPlaylist = userPlaylist,
            session = session
        )
        val cleanStartId = startTrackId.removePrefix("local:")
        val target = tracks.firstOrNull {
            it.id == startTrackId || it.realId == startTrackId ||
                it.id.removePrefix("local:") == cleanStartId ||
                it.realId?.removePrefix("local:") == cleanStartId
        } ?: tracks.firstOrNull() ?: return

        playTrack(
            trackId = target.id,
            trackTitle = target.title,
            artistName = target.artists.joinToString { it.name }.ifBlank { "Unknown Artist" },
            albumId = target.albums.firstOrNull()?.id,
            isManualSelection = true,
            isWave = false
        )
    }

    override fun onCleared() {
        super.onCleared()
        desktops.close()
        if (releaseOnCleared) {
            playbackManager.release()
        }
    }
}
