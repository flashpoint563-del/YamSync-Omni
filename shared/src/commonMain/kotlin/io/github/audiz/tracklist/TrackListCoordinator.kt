package io.github.audiz.tracklist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import io.github.audiz.DispatcherIO
import io.github.audiz.TrackPlaySource
import io.github.audiz.TracksListOrigin
import io.github.audiz.api.MusicRepository
import io.github.audiz.getTracksFromLocalPaths
import io.github.audiz.isFolderScanRecentlyVerified
import io.github.audiz.loadFolderScanCache
import io.github.audiz.loadPlaylistTracksCache
import io.github.audiz.models.*
import io.github.audiz.player.PlaybackManager
import io.github.audiz.player.PlaybackSessionManager
import io.github.audiz.playlist.PlaylistManager
import io.github.audiz.local.LocalMediaManager
import io.github.audiz.saveFolderScanCache
import io.github.audiz.savePlaylistTracksCache
import io.github.audiz.scanDownloadedTracks
import io.github.audiz.util.AppLogger
import kotlinx.coroutines.*

/**
 * 📋 Координатор списка треков, очередей, пагинации и локального кэша плейлистов.
 * Инкапсулирует:
 * - Загрузку треков исполнителя, альбомов, плейлистов (включая UUID/UID/Kind), лайков и истории.
 * - Локальный дисковый кэш треков для мгновенного отклика и оффлайн-доступа.
 * - Пагинацию (порционная подгрузка чанками по 100 треков при скролле).
 * - Воспроизведение и открытие локальных папок, источников и отдельных аудиофайлов.
 * - Восстановление предыдущей сессии плейлиста.
 */
class TrackListCoordinator(
    private val scope: CoroutineScope,
    private val repository: MusicRepository,
    private val playbackManager: PlaybackManager,
    private val playbackSessionManager: PlaybackSessionManager,
    private val playlistManager: PlaylistManager,
    private val localMediaManager: LocalMediaManager,
    private val getMusicStoragePath: () -> String,
    private val getSearchResult: () -> YandexMusicResponse?,
    private val onPlayTrack: (
        trackId: String,
        trackTitle: String,
        artistName: String,
        albumId: Long?,
        isManualSelection: Boolean,
        isWave: Boolean,
        source: TrackPlaySource
    ) -> Unit,
    private val onSetTracksListVisible: (Boolean) -> Unit,
    private val onLoadingChanged: (Boolean) -> Unit,
    private val onError: (String?) -> Unit
) {
    private val coordinatorScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    fun dispose() {
        coordinatorScope.cancel()
    }

    // 📊 Список уже загруженных детальных треков
    val loadedTracks = mutableStateListOf<FullTrackInfo>()

    // 📜 Список всех ID треков, которые нужно загрузить частями
    var allTrackIds by mutableStateOf(listOf<String>())
        private set

    private var popularTotalTracksCount by mutableStateOf<Int?>(null)

    val totalTracksCount: Int
        get() = maxOf(popularTotalTracksCount ?: 0, allTrackIds.size, loadedTracks.size)

    var canLoadMore by mutableStateOf(false)
        private set

    var isLoadingAllPages by mutableStateOf(false)
        private set

    // 📁 Флаг экрана плейлиста загруженной музыки (локальные файлы на диске)
    var isDownloadedTracksScreen by mutableStateOf(false)

    // ❤️ Флаг экрана плейлиста «Мне нравится»
    var isLikesPlaylistScreen by mutableStateOf(false)

    // 🧑‍🎤 ID открытого исполнителя (если экран открыт через профиль или популярные треки)
    var currentArtistId by mutableStateOf<String?>(null)
        private set

    // 🧑‍🎤 Профиль исполнителя (популярные треки + альбомы)
    var isArtistProfileScreen by mutableStateOf(false)
        private set
    var artistProfileInfo by mutableStateOf<ArtistBriefInfo?>(null)
        private set
    var artistProfileAlbums by mutableStateOf<List<ArtistAlbumItem>>(emptyList())
        private set
    var isArtistProfileLoading by mutableStateOf(false)
        private set
    var artistProfileError by mutableStateOf<String?>(null)
        private set

    // 💿 Контекст открытого альбома и список исполнителей трека/альбома
    var currentAlbumDetails by mutableStateOf<AlbumDetailsWithTracks?>(null)
        private set
    var contextTrackArtists by mutableStateOf<List<FullArtistInfo>>(emptyList())
        private set
    var isPopularArtistTracksScreen by mutableStateOf(false)
        private set

    private var currentPopularArtistId: String? = null
    private var popularNextPage: Int = 0
    private val popularPageSize: Int = 50

    var isTvQueue = false
    var isBrowsingPreview = false
    var viewedUserPlaylist by mutableStateOf<PlaylistInfo?>(null)
        private set

    private fun recordSession(session: LastPlaybackSession) {
        if (!isBrowsingPreview) playbackSessionManager.recordSession(session)
    }

    var currentScreenTitle by mutableStateOf("Загружено треков")

    var tracksListOrigin by mutableStateOf(TracksListOrigin.HOME)

    // 📁 Контекст текущего открытого проводника по локальным папкам (для возврата в ту же папку)
    var activeBrowsedFolderSource by mutableStateOf<CustomMediaSource?>(null)
    var activeBrowsedFolderPath by mutableStateOf<String?>(null)

    // 🎵 Источник текущей активной очереди треков
    var activeQueueSource by mutableStateOf<CustomMediaSource?>(null)
    var activeQueueFolderPath by mutableStateOf<String?>(null)
    var activeQueueFolderName by mutableStateOf<String?>(null)

    private val pageSize = 100
    private var currentOffset = 0
    private var isChunkLoading = false
    private var currentCacheKey: String? = null
    private var paginationJob: Job? = null
    private var artistProfileJob: Job? = null
    private var localFolderBgVerifyJob: Job? = null
    var refreshPlaylist by mutableStateOf<(() -> Unit)?>(null)
        private set
    var isCoordinatorLoading by mutableStateOf(false)
        private set

    private fun clearNavigationContextState() {
        refreshPlaylist = null
        isArtistProfileScreen = false
        artistProfileInfo = null
        artistProfileAlbums = emptyList()
        isArtistProfileLoading = false
        artistProfileError = null
        currentAlbumDetails = null
        contextTrackArtists = emptyList()
        isPopularArtistTracksScreen = false
        currentPopularArtistId = null
        popularNextPage = 0
        popularTotalTracksCount = null
    }

    private fun haveFolderTracksChanged(cached: List<FullTrackInfo>, fresh: List<FullTrackInfo>): Boolean {
        if (cached.size != fresh.size) return true
        for (i in cached.indices) {
            val a = cached[i]
            val b = fresh[i]
            if (a.id != b.id || a.title != b.title || a.durationMs != b.durationMs) return true
        }
        return false
    }

    fun resetBrowsedFolder() {
        activeBrowsedFolderSource = null
        activeBrowsedFolderPath = null
        tracksListOrigin = TracksListOrigin.HOME
    }

    fun resetPagination() {
        loadedTracks.clear()
        allTrackIds = emptyList()
        currentOffset = 0
        canLoadMore = false
        isLoadingAllPages = false
    }

    fun clearAll() {
        loadedTracks.clear()
        allTrackIds = emptyList()
    }

    fun setExternalCollection(
        title: String,
        tracks: List<FullTrackInfo>,
        allIds: List<String> = tracks.map { it.id },
        isDownloaded: Boolean = false,
        userPlaylist: PlaylistInfo? = null,
        session: LastPlaybackSession? = null
    ) {
        paginationJob?.cancel()
        artistProfileJob?.cancel()
        localFolderBgVerifyJob?.cancel()
        clearNavigationContextState()
        if (session != null) recordSession(session)
        currentScreenTitle = title
        isDownloadedTracksScreen = isDownloaded
        isLikesPlaylistScreen = false
        currentArtistId = null
        onSetTracksListVisible(true)
        tracksListOrigin = TracksListOrigin.HOME
        viewedUserPlaylist = userPlaylist
        if (!isBrowsingPreview) playlistManager.currentOpenUserPlaylist = userPlaylist
        activeBrowsedFolderSource = null
        activeBrowsedFolderPath = null
        activeQueueSource = null
        activeQueueFolderPath = null
        activeQueueFolderName = title
        resetPagination()
        loadedTracks.addAll(tracks)
        allTrackIds = allIds.ifEmpty { tracks.map { it.id } }
        currentOffset = loadedTracks.size
        canLoadMore = currentOffset < allTrackIds.size
    }

    fun updateTvQueue(tracks: List<FullTrackInfo>) {
        if (!isTvQueue) return
        loadedTracks.clear()
        loadedTracks.addAll(tracks)
        allTrackIds = tracks.map { it.id }
        currentOffset = tracks.size
    }

    fun removeTrack(trackId: String) {
        val cleanId = trackId.removePrefix("local:")
        loadedTracks.removeAll {
            it.id == trackId || it.realId == trackId ||
            it.id.removePrefix("local:") == cleanId ||
            it.realId?.removePrefix("local:") == cleanId
        }
        allTrackIds = allTrackIds.filter {
            it != trackId && it.removePrefix("local:") != cleanId
        }
    }

    fun removeTrackFromLoaded(predicate: (FullTrackInfo) -> Boolean) {
        loadedTracks.removeAll(predicate)
        allTrackIds = loadedTracks.map { it.id }
    }

    private fun launchSafe(block: suspend CoroutineScope.() -> Unit): Job {
        return coordinatorScope.launch(Dispatchers.Main.immediate) {
            try {
                block()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppLogger.e("TrackListCoordinator", "❌ Ошибка в корутине: ${t.message}")
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        isCoordinatorLoading = loading
        onLoadingChanged(loading)
    }

    /**
     * Загружает один чанк треков (для пагинации)
     */
    suspend fun loadNextPageChunk(): Boolean {
        if (isChunkLoading) return false
        isChunkLoading = true
        return try {
            val popularArtistId = currentPopularArtistId
            if (popularArtistId != null) {
                val pageResult = withContext(DispatcherIO) {
                    repository.getArtistPopularTracks(
                        artistId = popularArtistId,
                        page = popularNextPage,
                        pageSize = popularPageSize
                    )
                }
                val existingIds = loadedTracks.map { it.id }.toSet()
                val uniqueNewTracks = pageResult.tracks.filter { it.id !in existingIds }
                loadedTracks.addAll(uniqueNewTracks)
                if (uniqueNewTracks.isNotEmpty()) {
                    allTrackIds = (allTrackIds + uniqueNewTracks.map { it.id }).distinct()
                }
                popularTotalTracksCount = pageResult.total ?: popularTotalTracksCount
                popularNextPage = pageResult.page + 1
                currentOffset = loadedTracks.size

                val cleanTitle = currentScreenTitle.removeSuffix(" [Офлайн-кеш]").trim()
                val resolvedCacheKey = currentCacheKey ?: cleanTitle
                if (!isDownloadedTracksScreen && resolvedCacheKey.isNotBlank() && resolvedCacheKey != "Поиск" && resolvedCacheKey != "Результаты поиска") {
                    withContext(DispatcherIO) {
                        savePlaylistTracksCache(getMusicStoragePath(), resolvedCacheKey, loadedTracks.toList())
                    }
                }
                canLoadMore = pageResult.hasMore && uniqueNewTracks.isNotEmpty()
                uniqueNewTracks.isNotEmpty()
            } else {
                val nextChunk = allTrackIds.drop(currentOffset).take(pageSize)
                if (nextChunk.isNotEmpty()) {
                    val details = withContext(DispatcherIO) {
                        repository.getTracksDetails(nextChunk)
                    }
                    val existingIds = loadedTracks.map { it.id }.toSet()
                    val uniqueNewTracks = details.result.filter { it.id !in existingIds }
                    loadedTracks.addAll(uniqueNewTracks)
                    currentOffset += nextChunk.size

                    val cleanTitle = currentScreenTitle.removeSuffix(" [Офлайн-кеш]").trim()
                    val resolvedCacheKey = currentCacheKey ?: cleanTitle
                    if (!isDownloadedTracksScreen && resolvedCacheKey.isNotBlank() && resolvedCacheKey != "Поиск" && resolvedCacheKey != "Результаты поиска") {
                        withContext(DispatcherIO) {
                            savePlaylistTracksCache(getMusicStoragePath(), resolvedCacheKey, loadedTracks.toList())
                        }
                    }
                    canLoadMore = currentOffset < allTrackIds.size
                    true
                } else {
                    canLoadMore = false
                    false
                }
            }
        } finally {
            isChunkLoading = false
        }
    }

    /**
     * Инициализирует пагинацию для нового списка ID или списка с полными метаданными треков
     */
    fun startPagination(
        title: String = "Загружено треков",
        userPlaylist: PlaylistInfo? = null,
        artistId: String? = null,
        restoreTrackId: String? = null,
        origin: TracksListOrigin? = null,
        cacheKey: String? = null,
        updatePlaylistContext: Boolean = true,
        showScreen: Boolean = true,
        isPopularArtistTracks: Boolean = false,
        initialContextArtists: List<FullArtistInfo> = emptyList(),
        fetchIdsAndTracksBlock: (suspend () -> Pair<List<String>, List<FullTrackInfo>>)? = null,
        fetchIdsBlock: (suspend () -> List<String>)? = null
    ) {
        paginationJob?.cancel()
        artistProfileJob?.cancel()
        localFolderBgVerifyJob?.cancel()
        clearNavigationContextState()
        isPopularArtistTracksScreen = isPopularArtistTracks
        contextTrackArtists = initialContextArtists
        isDownloadedTracksScreen = false
        isLikesPlaylistScreen = (title == "Мне нравится")
        currentArtistId = artistId
        if (showScreen) onSetTracksListVisible(true)
        tracksListOrigin = origin ?: if (getSearchResult() != null) TracksListOrigin.SEARCH else TracksListOrigin.HOME
        viewedUserPlaylist = userPlaylist
        if (updatePlaylistContext && !isBrowsingPreview) playlistManager.currentOpenUserPlaylist = userPlaylist
        currentScreenTitle = title
        val cleanTitle = title.removeSuffix(" [Офлайн-кеш]").trim()
        val resolvedCacheKey = cacheKey ?: cleanTitle
        currentCacheKey = resolvedCacheKey
        activeBrowsedFolderSource = null
        activeBrowsedFolderPath = null
        activeQueueSource = null
        activeQueueFolderPath = null
        activeQueueFolderName = title

        resetPagination()
        if (cacheKey == "likes" || cacheKey?.startsWith("playlist_") == true) {
            refreshPlaylist = {
                if (!isCoordinatorLoading && !isLoadingAllPages && !isChunkLoading) {
                    loadCollection(title, cleanTitle, resolvedCacheKey, null, fetchIdsAndTracksBlock, fetchIdsBlock)
                }
            }
        }
        loadCollection(title, cleanTitle, resolvedCacheKey, restoreTrackId, fetchIdsAndTracksBlock, fetchIdsBlock)
    }

    private fun loadCollection(
        title: String,
        cleanTitle: String,
        resolvedCacheKey: String,
        restoreTrackId: String?,
        fetchIdsAndTracksBlock: (suspend () -> Pair<List<String>, List<FullTrackInfo>>)?,
        fetchIdsBlock: (suspend () -> List<String>)?
    ) {
        setLoading(true)
        paginationJob = launchSafe {
            onError(null)
            yield()
            try {
                if (fetchIdsAndTracksBlock != null) {
                    if (refreshPlaylist != null) currentScreenTitle = cleanTitle
                    val (ids, richTracks) = fetchIdsAndTracksBlock()
                    if (ids.isEmpty() && richTracks.isEmpty()) resetPagination()
                    allTrackIds = ids
                    if (title == "Мне нравится") {
                        playlistManager.likedTrackIds.addAll(
                            ids.filterNot { isLocalTrackId(it) }
                                .map { it.removePrefix("local:").substringBefore(":") }
                        )
                    }
                    if (richTracks.isNotEmpty()) {
                        loadedTracks.clear()
                        loadedTracks.addAll(richTracks)
                        currentOffset = richTracks.size
                        canLoadMore = currentOffset < allTrackIds.size
                        if (resolvedCacheKey.isNotBlank() && resolvedCacheKey != "Поиск" && resolvedCacheKey != "Результаты поиска") {
                            withContext(DispatcherIO) {
                                savePlaylistTracksCache(getMusicStoragePath(), resolvedCacheKey, loadedTracks.toList())
                            }
                        }
                    } else if (allTrackIds.isNotEmpty()) {
                        loadedTracks.clear()
                        currentOffset = 0
                        loadNextPageChunk()
                        canLoadMore = currentOffset < allTrackIds.size
                    } else {
                        if (loadedTracks.isEmpty()) {
                            onError("Треков не найдено.")
                        }
                    }
                } else if (fetchIdsBlock != null) {
                    allTrackIds = fetchIdsBlock()
                    if (allTrackIds.isNotEmpty()) {
                        loadedTracks.clear()
                        currentOffset = 0
                        loadNextPageChunk()
                        canLoadMore = currentOffset < allTrackIds.size
                    } else {
                        if (loadedTracks.isEmpty()) {
                            onError("Треков не найдено.")
                        }
                    }
                }

                if (restoreTrackId != null && loadedTracks.isNotEmpty()) {
                    val target = loadedTracks.firstOrNull { it.id == restoreTrackId || it.realId == restoreTrackId }
                    if (target != null) {
                        playbackManager.setInitialTrack(target)
                    } else {
                        try {
                            val detail = withContext(DispatcherIO) {
                                repository.getTracksDetails(listOf(restoreTrackId)).result.firstOrNull()
                            }
                            if (detail != null) {
                                playbackManager.setInitialTrack(detail)
                            }
                        } catch (_: Exception) {}
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                println("TrackListCoordinator: Ошибка загрузки плейлиста '$cleanTitle': ${e.message}")
                if (loadedTracks.isEmpty()) {
                    val fallbackCached = withContext(DispatcherIO) {
                        try {
                            loadPlaylistTracksCache(getMusicStoragePath(), resolvedCacheKey)
                        } catch (_: Throwable) {
                            emptyList()
                        }
                    }
                    if (fallbackCached.isNotEmpty()) {
                        loadedTracks.clear()
                        loadedTracks.addAll(fallbackCached)
                        allTrackIds = fallbackCached.map { it.id }
                        currentOffset = fallbackCached.size
                        canLoadMore = false
                        currentScreenTitle = "$cleanTitle [Офлайн-кеш]"
                        onError(null)
                        if (restoreTrackId != null) {
                            val target = fallbackCached.firstOrNull { it.id == restoreTrackId || it.realId == restoreTrackId } ?: fallbackCached.firstOrNull()
                            if (target != null) {
                                playbackManager.setInitialTrack(target)
                            }
                        }
                    } else {
                        onError("Не удалось подключиться к интернету и нет сохранённого кеша для '$cleanTitle'")
                    }
                }
            } finally {
                setLoading(false)
            }
        }
    }

    /**
     * Догружает следующую пачку треков (вызывается при скролле)
     */
    fun loadNextPage() {
        if (!canLoadMore || isCoordinatorLoading || isChunkLoading) return

        launchSafe {
            setLoading(true)
            try {
                loadNextPageChunk()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val cleanTitle = currentScreenTitle.removeSuffix(" [Офлайн-кеш]").trim()
                val resolvedCacheKey = currentCacheKey ?: cleanTitle
                if (loadedTracks.isEmpty()) {
                    val cached = withContext(DispatcherIO) {
                        loadPlaylistTracksCache(getMusicStoragePath(), resolvedCacheKey)
                    }
                    if (cached.isNotEmpty()) {
                        loadedTracks.clear()
                        loadedTracks.addAll(cached)
                        allTrackIds = cached.map { it.id }
                        currentOffset = cached.size
                        canLoadMore = false
                        currentScreenTitle = "$cleanTitle [Офлайн-кеш]"
                        onError(null)
                        return@launchSafe
                    }
                }
                onError(e.message ?: e.toString())
            } finally {
                setLoading(false)
            }
        }
    }

    /**
     * 📥 Постепенно загружает все оставшиеся страницы (как непрерывный скролл)
     */
    fun loadAllRemainingPages() {
        if (isLoadingAllPages || !canLoadMore) return

        launchSafe {
            isLoadingAllPages = true
            try {
                while (canLoadMore) {
                    loadNextPage()
                    while (isCoordinatorLoading) {
                        delay(60)
                    }
                    delay(50)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                onError("Ошибка при загрузке треков: ${e.message}")
            } finally {
                isLoadingAllPages = false
            }
        }
    }

    fun loadDownloadedTracksPlaylist(
        restoreTrackId: String? = null,
        previewOnly: Boolean = false,
        showScreen: Boolean = true,
        forceRefresh: Boolean = false
    ) {
        if (isCoordinatorLoading) return
        localFolderBgVerifyJob?.cancel()
        artistProfileJob?.cancel()
        clearNavigationContextState()
        currentScreenTitle = "Загруженная музыка"
        isDownloadedTracksScreen = true
        isLikesPlaylistScreen = false
        currentArtistId = null
        if (showScreen) onSetTracksListVisible(true)
        tracksListOrigin = TracksListOrigin.HOME
        if (!previewOnly) playlistManager.currentOpenUserPlaylist = null
        activeBrowsedFolderSource = null
        activeBrowsedFolderPath = null
        activeQueueSource = null
        activeQueueFolderPath = null
        activeQueueFolderName = "Загруженная музыка"
        if (!previewOnly) recordSession(
            LastPlaybackSession(
                type = LastPlaybackType.DOWNLOADED,
                title = "Загруженная музыка",
                lastTrackId = restoreTrackId
            )
        )
        launchSafe {
            setLoading(true)
            onError(null)
            resetPagination()
            var loadingClearedEarly = false
            try {
                val storagePath = getMusicStoragePath()
                val cached = if (!forceRefresh) {
                    withContext(DispatcherIO) { loadFolderScanCache(storagePath, storagePath) }
                } else emptyList()

                if (cached.isNotEmpty()) {
                    loadedTracks.addAll(cached)
                    allTrackIds = cached.map { it.id }
                    canLoadMore = false
                    setLoading(false)
                    loadingClearedEarly = true
                    if (!previewOnly && restoreTrackId != null) {
                        val target = cached.firstOrNull { it.id == restoreTrackId } ?: cached.firstOrNull()
                        if (target != null) {
                            playbackManager.setInitialTrack(target)
                        }
                    }
                    if (!isFolderScanRecentlyVerified(storagePath)) {
                        localFolderBgVerifyJob = coordinatorScope.launch(Dispatchers.Main.immediate) {
                            val fresh = withContext(DispatcherIO) {
                                scanDownloadedTracks(storagePath).also {
                                    saveFolderScanCache(storagePath, storagePath, it)
                                }
                            }
                            if (isActive && isDownloadedTracksScreen && activeQueueFolderPath == null &&
                                currentScreenTitle == "Загруженная музыка" && haveFolderTracksChanged(cached, fresh)
                            ) {
                                loadedTracks.clear()
                                loadedTracks.addAll(fresh)
                                allTrackIds = fresh.map { it.id }
                            }
                        }
                    }
                } else {
                    val tracks = withContext(DispatcherIO) {
                        scanDownloadedTracks(storagePath).also {
                            if (it.isNotEmpty()) saveFolderScanCache(storagePath, storagePath, it)
                        }
                    }
                    if (tracks.isNotEmpty()) {
                        loadedTracks.addAll(tracks)
                        allTrackIds = tracks.map { it.id }
                        canLoadMore = false
                        println("TrackListCoordinator: Загружено с диска ${tracks.size} треков без сетевых запросов")
                        if (!previewOnly && restoreTrackId != null) {
                            val target = tracks.firstOrNull { it.id == restoreTrackId } ?: tracks.firstOrNull()
                            if (target != null) {
                                playbackManager.setInitialTrack(target)
                            }
                        }
                    } else {
                        canLoadMore = false
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError("Ошибка чтения файлов с диска: ${e.message}")
                AppLogger.e("TrackListCoordinator", "Ошибка чтения файлов с диска: ${e.message}")
            } finally {
                if (!loadingClearedEarly) {
                    setLoading(false)
                }
            }
        }
    }

    fun loadArtistProfile(
        artistId: String,
        artistName: String? = null,
        showScreen: Boolean = true
    ) {
        paginationJob?.cancel()
        artistProfileJob?.cancel()
        localFolderBgVerifyJob?.cancel()
        clearNavigationContextState()
        resetPagination()
        isDownloadedTracksScreen = false
        isLikesPlaylistScreen = false
        isArtistProfileScreen = true
        currentArtistId = artistId
        currentScreenTitle = artistName?.takeIf { it.isNotBlank() } ?: "Исполнитель"
        tracksListOrigin = if (getSearchResult() != null) TracksListOrigin.SEARCH else TracksListOrigin.HOME
        viewedUserPlaylist = null
        activeBrowsedFolderSource = null
        activeBrowsedFolderPath = null
        activeQueueSource = null
        activeQueueFolderPath = null
        activeQueueFolderName = currentScreenTitle
        if (showScreen) onSetTracksListVisible(true)

        artistProfileJob = launchSafe {
            onError(null)
            artistProfileError = null
            isArtistProfileLoading = true
            setLoading(true)
            yield()
            try {
                coroutineScope {
                    val briefDeferred = async(DispatcherIO) {
                        runCatching { repository.getArtistBriefInfo(artistId) }
                    }
                    val albumsDeferred = async(DispatcherIO) {
                        runCatching { repository.getArtistAlbums(artistId, page = 0, pageSize = 50) }
                    }
                    val briefResult = briefDeferred.await()
                    val albumsResult = albumsDeferred.await()
                    val brief = briefResult.getOrNull()
                    val albumsFromApi = albumsResult.getOrNull().orEmpty()

                    if (brief == null && albumsFromApi.isEmpty()) {
                        val err = briefResult.exceptionOrNull() ?: albumsResult.exceptionOrNull()
                        if (err is CancellationException) throw err
                        artistProfileError = err?.message ?: "Не удалось загрузить профиль исполнителя"
                    } else {
                        val mergedAlbums = (albumsFromApi + brief?.albums.orEmpty())
                            .distinctBy { it.id }
                            .sortedByDescending { it.year ?: 0 }
                        artistProfileInfo = brief ?: ArtistBriefInfo(
                            id = artistId,
                            name = artistName?.takeIf { it.isNotBlank() } ?: "Исполнитель",
                            albums = mergedAlbums
                        )
                        artistProfileAlbums = mergedAlbums
                        val resolvedName = brief?.name?.takeIf { it.isNotBlank() }
                        if (resolvedName != null) {
                            currentScreenTitle = resolvedName
                            activeQueueFolderName = resolvedName
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                artistProfileError = e.message ?: "Не удалось загрузить профиль исполнителя"
            } finally {
                isArtistProfileLoading = false
                setLoading(false)
            }
        }
    }

    fun loadArtistPopularTracks(
        artistId: String,
        artistName: String? = null,
        restoreTrackId: String? = null,
        recordPlaybackSession: Boolean = true,
        showScreen: Boolean = true
    ) {
        val cleanName = artistName?.takeIf { it.isNotBlank() }
        val title = if (cleanName != null) "Популярные: $cleanName" else "Популярные треки"
        val cacheKey = "artist_popular_$artistId"
        if (recordPlaybackSession) {
            recordSession(
                LastPlaybackSession(
                    type = LastPlaybackType.ARTIST,
                    artistId = artistId,
                    artistName = cleanName,
                    title = title,
                    lastTrackId = restoreTrackId
                )
            )
        }
        paginationJob?.cancel()
        artistProfileJob?.cancel()
        localFolderBgVerifyJob?.cancel()
        clearNavigationContextState()
        isPopularArtistTracksScreen = true
        isDownloadedTracksScreen = false
        isLikesPlaylistScreen = false
        currentArtistId = artistId
        currentPopularArtistId = artistId
        popularNextPage = 0
        if (showScreen) onSetTracksListVisible(true)
        tracksListOrigin = if (getSearchResult() != null) TracksListOrigin.SEARCH else TracksListOrigin.HOME
        viewedUserPlaylist = null
        if (recordPlaybackSession && !isBrowsingPreview) playlistManager.currentOpenUserPlaylist = null
        currentScreenTitle = title
        currentCacheKey = cacheKey
        activeBrowsedFolderSource = null
        activeBrowsedFolderPath = null
        activeQueueSource = null
        activeQueueFolderPath = null
        activeQueueFolderName = title

        resetPagination()
        setLoading(true)

        paginationJob = launchSafe {
            onError(null)
            yield()
            try {
                val pageResult = withContext(DispatcherIO) {
                    repository.getArtistPopularTracks(
                        artistId = artistId,
                        page = 0,
                        pageSize = popularPageSize
                    )
                }
                loadedTracks.clear()
                loadedTracks.addAll(pageResult.tracks)
                allTrackIds = pageResult.tracks.map { it.id }
                popularTotalTracksCount = pageResult.total
                popularNextPage = pageResult.page + 1
                currentOffset = loadedTracks.size
                canLoadMore = pageResult.hasMore

                if (loadedTracks.isNotEmpty()) {
                    withContext(DispatcherIO) {
                        savePlaylistTracksCache(getMusicStoragePath(), cacheKey, loadedTracks.toList())
                    }
                } else {
                    onError("У исполнителя не найдено популярных треков.")
                }

                if (restoreTrackId != null && loadedTracks.isNotEmpty()) {
                    val target = loadedTracks.firstOrNull { it.id == restoreTrackId || it.realId == restoreTrackId }
                    if (target != null) {
                        playbackManager.setInitialTrack(target)
                    } else {
                        try {
                            val detail = withContext(DispatcherIO) {
                                repository.getTracksDetails(listOf(restoreTrackId)).result.firstOrNull()
                            }
                            if (detail != null) {
                                playbackManager.setInitialTrack(detail)
                            }
                        } catch (_: Exception) {}
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val fallbackCached = withContext(DispatcherIO) {
                    try {
                        loadPlaylistTracksCache(getMusicStoragePath(), cacheKey)
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
                if (fallbackCached.isNotEmpty()) {
                    loadedTracks.clear()
                    loadedTracks.addAll(fallbackCached)
                    allTrackIds = fallbackCached.map { it.id }
                    currentOffset = fallbackCached.size
                    canLoadMore = false
                    currentScreenTitle = "$title [Офлайн-кеш]"
                    onError(null)
                } else {
                    onError("Не удалось загрузить популярные треки: ${e.message ?: "ошибка сети"}")
                }
            } finally {
                setLoading(false)
            }
        }
    }

    fun loadArtistTracks(
        artistId: String,
        artistName: String? = null,
        restoreTrackId: String? = null,
        recordPlaybackSession: Boolean = true,
        showScreen: Boolean = true
    ) {
        loadArtistPopularTracks(
            artistId = artistId,
            artistName = artistName,
            restoreTrackId = restoreTrackId,
            recordPlaybackSession = recordPlaybackSession,
            showScreen = showScreen
        )
    }

    /**
     * 🎵 Загрузка треков плейлиста из поиска или каталога
     */
    fun loadPlaylist(playlist: PlaylistInfo, restoreTrackId: String? = null) {
        val title = playlist.title.ifBlank { "Плейлист" }
        val isUserPlaylist = playlistManager.userPlaylists.any { it.kind == playlist.kind }
        val kind = playlist.kind
        val uuid = playlist.playlistUuid
        val cacheKey = when {
            kind != null && kind > 0L && playlist.uid > 0L -> "playlist_${playlist.uid}_${kind}"
            !uuid.isNullOrBlank() -> "playlist_$uuid"
            else -> "playlist_${playlist.title}"
        }
        recordSession(
            LastPlaybackSession(
                type = LastPlaybackType.YANDEX_USER_PLAYLIST,
                uid = playlist.uid,
                kind = playlist.kind,
                title = title,
                uuid = playlist.playlistUuid,
                lastTrackId = restoreTrackId
            )
        )
        if (kind != null && kind > 0L && playlist.uid > 0L) {
            startPagination(
                title = title,
                cacheKey = cacheKey,
                userPlaylist = if (isUserPlaylist) playlist else null,
                restoreTrackId = restoreTrackId,
                fetchIdsAndTracksBlock = {
                    withContext(DispatcherIO) {
                        repository.getPlaylistWithTracksByUidKind(playlist.uid, kind)
                    }
                }
            )
        } else if (!uuid.isNullOrBlank()) {
            startPagination(
                title = title,
                cacheKey = cacheKey,
                userPlaylist = if (isUserPlaylist) playlist else null,
                restoreTrackId = restoreTrackId,
                fetchIdsAndTracksBlock = {
                    withContext(DispatcherIO) {
                        try {
                            repository.getPlaylistWithTracksByUuid(uuid)
                        } catch (e: Throwable) {
                            if (e is CancellationException) throw e
                            val fallbackKind = playlist.kind ?: 0L
                            repository.getPlaylistWithTracksByUidKind(playlist.uid, fallbackKind)
                        }
                    }
                }
            )
        } else {
            val fallbackKind = kind ?: 0L
            startPagination(
                title = title,
                cacheKey = cacheKey,
                userPlaylist = if (isUserPlaylist) playlist else null,
                restoreTrackId = restoreTrackId,
                fetchIdsAndTracksBlock = {
                    withContext(DispatcherIO) {
                        repository.getPlaylistWithTracksByUidKind(playlist.uid, fallbackKind)
                    }
                }
            )
        }
    }

    /**
     * 💿 Загрузка треков альбома с сохранением структуры дисков и списка исполнителей
     */
    fun loadAlbumTracks(
        albumId: Long,
        albumTitle: String,
        contextArtists: List<FullArtistInfo> = emptyList(),
        restoreTrackId: String? = null,
        showScreen: Boolean = true
    ) {
        val title = albumTitle.ifBlank { "Альбом" }
        val cacheKey = "album_$albumId"
        recordSession(LastPlaybackSession(type = LastPlaybackType.ALBUM, albumId = albumId, title = albumTitle, lastTrackId = restoreTrackId))
        startPagination(
            title = title,
            cacheKey = cacheKey,
            restoreTrackId = restoreTrackId,
            origin = if (getSearchResult() != null) TracksListOrigin.SEARCH else TracksListOrigin.HOME,
            showScreen = showScreen,
            initialContextArtists = contextArtists.filter { it.id > 0L }.distinctBy { it.id },
            fetchIdsAndTracksBlock = {
                val details = withContext(DispatcherIO) {
                    repository.getAlbumDetailsWithTracks(albumId)
                }
                currentAlbumDetails = details
                val resolvedTitle = details.album.title.ifBlank { albumTitle }.ifBlank { "Альбом" }
                currentScreenTitle = resolvedTitle
                activeQueueFolderName = resolvedTitle
                val validContextArtists = contextArtists.filter { it.id > 0L }.distinctBy { it.id }
                val resolvedArtists = when {
                    validContextArtists.isNotEmpty() -> validContextArtists
                    details.artists.any { it.id > 0L } -> details.artists.filter { it.id > 0L }.distinctBy { it.id }
                    else -> details.flatTracks.firstOrNull()?.artists?.filter { it.id > 0L }?.distinctBy { it.id }.orEmpty()
                }
                contextTrackArtists = resolvedArtists
                Pair(details.allIds, details.flatTracks)
            }
        )
    }

    fun loadPlaylistTracks(
        uid: Long,
        kind: Long,
        playlistTitle: String? = null,
        restoreTrackId: String? = null,
        showScreen: Boolean = true
    ) {
        val title = if (!playlistTitle.isNullOrBlank()) playlistTitle else "Треки плейлиста"
        val cacheKey = "playlist_${uid}_${kind}"
        recordSession(
            LastPlaybackSession(
                type = LastPlaybackType.YANDEX_USER_PLAYLIST,
                uid = uid,
                kind = kind,
                title = title,
                lastTrackId = restoreTrackId
            )
        )
        startPagination(
            title = title,
            cacheKey = cacheKey,
            restoreTrackId = restoreTrackId,
            showScreen = showScreen,
            fetchIdsAndTracksBlock = {
                withContext(DispatcherIO) {
                    repository.getPlaylistWithTracksByUidKind(uid, kind)
                }
            }
        )
    }

    /**
     * 🔥 Быстрая загрузка плейлиста по UUID (для персональных подборок Яндекса)
     */
    fun loadPlaylistByUuid(
        uuid: String,
        playlistTitle: String? = null,
        restoreTrackId: String? = null,
        showScreen: Boolean = true
    ) {
        val title = playlistTitle ?: "Плейлист"
        val cacheKey = "playlist_$uuid"
        recordSession(
            LastPlaybackSession(
                type = LastPlaybackType.YANDEX_UUID,
                uuid = uuid,
                title = title,
                lastTrackId = restoreTrackId
            )
        )
        startPagination(
            title = title,
            cacheKey = cacheKey,
            restoreTrackId = restoreTrackId,
            showScreen = showScreen,
            fetchIdsAndTracksBlock = {
                withContext(DispatcherIO) {
                    repository.getPlaylistWithTracksByUuid(uuid)
                }
            }
        )
    }

    /**
     * 🔥 Загрузка плейлиста "Мне нравится" (Яндекс + локально лайкнутые файлы)
     */
    fun loadLikesPlaylist(restoreTrackId: String? = null, showScreen: Boolean = true) {
        recordSession(
            LastPlaybackSession(
                type = LastPlaybackType.YANDEX_LIKES,
                title = "Мне нравится",
                lastTrackId = restoreTrackId
            )
        )
        startPagination(
            title = "Мне нравится",
            cacheKey = "likes",
            restoreTrackId = restoreTrackId,
            showScreen = showScreen,
            fetchIdsAndTracksBlock = {
                withContext(DispatcherIO) {
                    val localTracks = if (playlistManager.localLikedPaths.isNotEmpty()) {
                        getTracksFromLocalPaths(playlistManager.localLikedPaths.toList())
                    } else emptyList()

                    var fromOfflineCache = false
                    val (yandexIds, yandexTracks) = try {
                        val uuid = repository.getLikesPlaylistUuid()
                        repository.getPlaylistWithTracksByUuid(uuid)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        fromOfflineCache = true
                        val cached = loadPlaylistTracksCache(getMusicStoragePath(), "likes")
                        cached.map { it.id } to cached
                    }

                    if (fromOfflineCache && yandexTracks.isNotEmpty()) {
                        currentScreenTitle = "Мне нравится [Офлайн-кеш]"
                    }
                    val mergedTracks = (localTracks + yandexTracks).distinctBy { it.realId ?: it.id }
                    val mergedIds = (localTracks.map { it.id } + yandexIds).distinct()
                    mergedIds to mergedTracks
                }
            }
        )
    }

    /**
     * 🔥 Загрузка истории прослушивания
     */
    fun loadHistory(restoreTrackId: String? = null, showScreen: Boolean = true) {
        recordSession(
            LastPlaybackSession(
                type = LastPlaybackType.YANDEX_HISTORY,
                title = "История прослушиваний",
                lastTrackId = restoreTrackId
            )
        )
        startPagination(
            title = "История прослушиваний",
            cacheKey = "history",
            restoreTrackId = restoreTrackId,
            showScreen = showScreen
        ) {
            withContext(DispatcherIO) {
                repository.getHistoryTrackIds()
            }
        }
    }

    fun openLocalPlaylist(
        playlist: LocalPlaylist,
        restoreTrackId: String? = null,
        autoPlayFirst: Boolean = false,
        previewOnly: Boolean = false,
        showScreen: Boolean = true
    ) {
        if (isCoordinatorLoading) return
        if (!previewOnly) {
            recordSession(
                LastPlaybackSession(
                    type = LastPlaybackType.LOCAL_PLAYLIST,
                    id = playlist.id,
                    title = playlist.title,
                    lastTrackId = restoreTrackId
                )
            )
        }
        artistProfileJob?.cancel()
        clearNavigationContextState()
        refreshPlaylist = {
            val current = playlistManager.localPlaylists.firstOrNull { it.id == playlist.id } ?: playlist
            openLocalPlaylist(current, previewOnly = true, showScreen = false)
        }
        currentScreenTitle = playlist.title
        isDownloadedTracksScreen = true
        isLikesPlaylistScreen = false
        currentArtistId = null
        if (showScreen) onSetTracksListVisible(true)
        tracksListOrigin = TracksListOrigin.HOME
        if (!previewOnly) playlistManager.currentOpenUserPlaylist = null
        activeBrowsedFolderSource = null
        activeBrowsedFolderPath = null
        activeQueueSource = null
        activeQueueFolderPath = null
        activeQueueFolderName = playlist.title
        launchSafe {
            setLoading(true)
            onError(null)
            resetPagination()
            try {
                val tracks = withContext(DispatcherIO) {
                    getTracksFromLocalPaths(playlist.trackPaths)
                }
                if (tracks.isNotEmpty()) {
                    loadedTracks.clear()
                    loadedTracks.addAll(tracks)
                    allTrackIds = tracks.map { it.id }
                    canLoadMore = false
                    println("TrackListCoordinator: Открыт локальный плейлист '${playlist.title}' (${tracks.size} треков)")
                    if (tracks.size < playlist.trackPaths.size) {
                        println("TrackListCoordinator: Найдено ${tracks.size} из ${playlist.trackPaths.size} треков плейлиста '${playlist.title}'")
                    }
                    if (!previewOnly && autoPlayFirst) {
                        val target = restoreTrackId?.let { rid ->
                            tracks.firstOrNull { it.id == rid || it.realId == rid }
                        } ?: tracks.first()
                        onPlayTrack(
                            target.id,
                            target.title,
                            target.artists.firstOrNull()?.name ?: "",
                            null,
                            true,
                            false,
                            TrackPlaySource.PLAY
                        )
                    } else if (!previewOnly && restoreTrackId != null) {
                        val target = tracks.firstOrNull { it.id == restoreTrackId || it.realId == restoreTrackId } ?: tracks.firstOrNull()
                        if (target != null) {
                            playbackManager.setInitialTrack(target)
                        }
                    } else if (!previewOnly) {
                        val first = tracks.firstOrNull()
                        if (first != null) {
                            playbackManager.setInitialTrack(first)
                        }
                    }
                } else {
                    loadedTracks.clear()
                    allTrackIds = emptyList()
                    if (playlist.trackPaths.isEmpty()) {
                        onError("Плейлист '${playlist.title}' пуст.")
                    } else {
                        onError("В плейлисте '${playlist.title}' ${playlist.trackPaths.size} трек(ов), но файлы еще не скачаны на это устройство. Откройте YamSync («Синхронизация») для быстрой загрузки файлов.")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError("Ошибка чтения плейлиста: ${e.message}")
            } finally {
                setLoading(false)
            }
        }
    }

    fun openCustomSource(
        source: CustomMediaSource,
        restoreTrackId: String? = null,
        previewOnly: Boolean = false,
        showScreen: Boolean = true,
        forceRefresh: Boolean = false
    ) {
        if (isCoordinatorLoading) return
        localFolderBgVerifyJob?.cancel()
        artistProfileJob?.cancel()
        clearNavigationContextState()
        if (!previewOnly) recordSession(
            LastPlaybackSession(
                type = LastPlaybackType.CUSTOM_SOURCE,
                sourceId = source.id,
                path = source.path,
                title = source.name,
                lastTrackId = restoreTrackId
            )
        )
        currentScreenTitle = source.name
        isDownloadedTracksScreen = true
        isLikesPlaylistScreen = false
        currentArtistId = null
        if (showScreen) onSetTracksListVisible(true)
        tracksListOrigin = TracksListOrigin.HOME
        if (!previewOnly) playlistManager.currentOpenUserPlaylist = null
        val isDir = source.type == LocalSourceType.FOLDER
        activeBrowsedFolderSource = null
        activeBrowsedFolderPath = null
        activeQueueSource = if (isDir) source else null
        activeQueueFolderPath = if (isDir) source.path else null
        activeQueueFolderName = source.name
        launchSafe {
            setLoading(true)
            onError(null)
            resetPagination()
            var loadingClearedEarly = false
            try {
                val cacheRoot = getMusicStoragePath()
                val cached = if (isDir && !forceRefresh) {
                    withContext(DispatcherIO) { loadFolderScanCache(cacheRoot, source.path) }
                } else emptyList()

                if (cached.isNotEmpty()) {
                    loadedTracks.clear()
                    loadedTracks.addAll(cached)
                    allTrackIds = cached.map { it.id }
                    canLoadMore = false
                    setLoading(false)
                    loadingClearedEarly = true
                    if (!previewOnly && restoreTrackId != null) {
                        val target = cached.firstOrNull { it.id == restoreTrackId || it.realId == restoreTrackId } ?: cached.firstOrNull()
                        if (target != null) {
                            playbackManager.setInitialTrack(target)
                        }
                    }
                    if (!isFolderScanRecentlyVerified(source.path)) {
                        localFolderBgVerifyJob = coordinatorScope.launch(Dispatchers.Main.immediate) {
                            val fresh = withContext(DispatcherIO) {
                                localMediaManager.getTracksForSource(source).also {
                                    saveFolderScanCache(cacheRoot, source.path, it)
                                }
                            }
                            if (isActive && isDownloadedTracksScreen && activeQueueFolderPath == source.path &&
                                haveFolderTracksChanged(cached, fresh)
                            ) {
                                loadedTracks.clear()
                                loadedTracks.addAll(fresh)
                                allTrackIds = fresh.map { it.id }
                            }
                        }
                    }
                } else {
                    val tracks = withContext(DispatcherIO) {
                        localMediaManager.getTracksForSource(source).also {
                            if (isDir && it.isNotEmpty()) saveFolderScanCache(cacheRoot, source.path, it)
                        }
                    }
                    if (tracks.isNotEmpty()) {
                        loadedTracks.clear()
                        loadedTracks.addAll(tracks)
                        allTrackIds = tracks.map { it.id }
                        canLoadMore = false
                        println("TrackListCoordinator: Открыт пользовательский источник '${source.name}' (${tracks.size} треков)")
                        if (!previewOnly && restoreTrackId != null) {
                            val target = tracks.firstOrNull { it.id == restoreTrackId || it.realId == restoreTrackId } ?: tracks.firstOrNull()
                            if (target != null) {
                                playbackManager.setInitialTrack(target)
                            }
                        }
                    } else {
                        onError("В источнике '${source.name}' нет доступных аудиофайлов.")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError("Ошибка чтения источника: ${e.message}")
            } finally {
                if (!loadingClearedEarly) {
                    setLoading(false)
                }
            }
        }
    }

    fun browseFolder(folderPath: String, rootPath: String? = null): FolderListing {
        return localMediaManager.browseFolder(folderPath, rootPath)
    }

    fun playFolder(
        folderPath: String,
        folderName: String,
        source: CustomMediaSource? = null,
        isRecursive: Boolean = true
    ) {
        if (isCoordinatorLoading) return
        localFolderBgVerifyJob?.cancel()
        artistProfileJob?.cancel()
        clearNavigationContextState()
        recordSession(
            LastPlaybackSession(
                type = LastPlaybackType.CUSTOM_FOLDER,
                sourceId = source?.id,
                path = folderPath,
                title = folderName,
                isRecursive = isRecursive
            )
        )
        activeBrowsedFolderSource = source
        activeBrowsedFolderPath = folderPath
        tracksListOrigin = if (source != null) TracksListOrigin.FOLDER_BROWSER else TracksListOrigin.HOME
        activeQueueSource = source
        activeQueueFolderPath = folderPath
        activeQueueFolderName = folderName
        currentScreenTitle = folderName
        isDownloadedTracksScreen = true
        isLikesPlaylistScreen = false
        currentArtistId = null
        onSetTracksListVisible(true)
        playlistManager.currentOpenUserPlaylist = null
        launchSafe {
            setLoading(true)
            onError(null)
            resetPagination()
            var loadingClearedEarly = false
            try {
                val cacheRoot = getMusicStoragePath()
                val cached = if (isRecursive) {
                    withContext(DispatcherIO) { loadFolderScanCache(cacheRoot, folderPath) }
                } else emptyList()

                if (cached.isNotEmpty()) {
                    loadedTracks.clear()
                    loadedTracks.addAll(cached)
                    allTrackIds = cached.map { it.id }
                    canLoadMore = false
                    setLoading(false)
                    loadingClearedEarly = true
                    val first = cached.first()
                    onPlayTrack(
                        first.id,
                        first.title,
                        first.artists.firstOrNull()?.name ?: "Unknown Artist",
                        first.albums.firstOrNull()?.id,
                        true,
                        false,
                        TrackPlaySource.PLAY
                    )
                    if (!isFolderScanRecentlyVerified(folderPath)) {
                        localFolderBgVerifyJob = coordinatorScope.launch(Dispatchers.Main.immediate) {
                            val fresh = withContext(DispatcherIO) {
                                scanDownloadedTracks(folderPath).also {
                                    saveFolderScanCache(cacheRoot, folderPath, it)
                                }
                            }
                            if (isActive && isDownloadedTracksScreen && activeQueueFolderPath == folderPath &&
                                haveFolderTracksChanged(cached, fresh)
                            ) {
                                loadedTracks.clear()
                                loadedTracks.addAll(fresh)
                                allTrackIds = fresh.map { it.id }
                            }
                        }
                    }
                } else {
                    val tracks = withContext(DispatcherIO) {
                        if (isRecursive) {
                            scanDownloadedTracks(folderPath).also {
                                if (it.isNotEmpty()) saveFolderScanCache(cacheRoot, folderPath, it)
                            }
                        } else {
                            localMediaManager.browseFolder(folderPath).tracks
                        }
                    }
                    if (tracks.isNotEmpty()) {
                        loadedTracks.clear()
                        loadedTracks.addAll(tracks)
                        allTrackIds = tracks.map { it.id }
                        canLoadMore = false
                        println("TrackListCoordinator: Запущена папка '$folderName' (рекурсивно: $isRecursive, ${tracks.size} треков)")
                        val first = tracks.first()
                        onPlayTrack(
                            first.id,
                            first.title,
                            first.artists.firstOrNull()?.name ?: "Unknown Artist",
                            first.albums.firstOrNull()?.id,
                            true,
                            false,
                            TrackPlaySource.PLAY
                        )
                    } else {
                        onError("В папке '$folderName' нет аудиофайлов.")
                    }
                }
            } catch (e: Exception) {
                onError("Ошибка чтения папки: ${e.message}")
            } finally {
                if (!loadingClearedEarly) {
                    setLoading(false)
                }
            }
        }
    }

    fun openFolderPlaylist(
        folderPath: String,
        folderName: String,
        source: CustomMediaSource? = null,
        restoreTrackId: String? = null,
        isRecursive: Boolean = true,
        previewOnly: Boolean = false,
        origin: TracksListOrigin = if (source != null) TracksListOrigin.FOLDER_BROWSER else TracksListOrigin.HOME,
        showScreen: Boolean = true,
        forceRefresh: Boolean = false
    ) {
        if (isCoordinatorLoading) return
        localFolderBgVerifyJob?.cancel()
        artistProfileJob?.cancel()
        clearNavigationContextState()
        if (!previewOnly) {
            recordSession(
                LastPlaybackSession(
                    type = LastPlaybackType.CUSTOM_FOLDER,
                    sourceId = source?.id,
                    path = folderPath,
                    title = folderName,
                    isRecursive = isRecursive,
                    lastTrackId = restoreTrackId
                )
            )
        }
        activeBrowsedFolderSource = source
        activeBrowsedFolderPath = folderPath
        tracksListOrigin = origin
        activeQueueSource = source
        activeQueueFolderPath = folderPath
        activeQueueFolderName = folderName
        currentScreenTitle = folderName
        isDownloadedTracksScreen = true
        isLikesPlaylistScreen = false
        currentArtistId = null
        if (showScreen) onSetTracksListVisible(true)
        if (!previewOnly) playlistManager.currentOpenUserPlaylist = null
        launchSafe {
            setLoading(true)
            onError(null)
            resetPagination()
            var loadingClearedEarly = false
            try {
                val cacheRoot = getMusicStoragePath()
                val cached = if (isRecursive && !forceRefresh) {
                    withContext(DispatcherIO) { loadFolderScanCache(cacheRoot, folderPath) }
                } else emptyList()

                if (cached.isNotEmpty()) {
                    loadedTracks.clear()
                    loadedTracks.addAll(cached)
                    allTrackIds = cached.map { it.id }
                    canLoadMore = false
                    setLoading(false)
                    loadingClearedEarly = true
                    if (!previewOnly && restoreTrackId != null) {
                        val target = cached.firstOrNull { it.id == restoreTrackId || it.realId == restoreTrackId } ?: cached.firstOrNull()
                        if (target != null) {
                            playbackManager.setInitialTrack(target)
                        }
                    }
                    if (!isFolderScanRecentlyVerified(folderPath)) {
                        localFolderBgVerifyJob = coordinatorScope.launch(Dispatchers.Main.immediate) {
                            val fresh = withContext(DispatcherIO) {
                                scanDownloadedTracks(folderPath).also {
                                    saveFolderScanCache(cacheRoot, folderPath, it)
                                }
                            }
                            if (isActive && isDownloadedTracksScreen && activeQueueFolderPath == folderPath &&
                                haveFolderTracksChanged(cached, fresh)
                            ) {
                                loadedTracks.clear()
                                loadedTracks.addAll(fresh)
                                allTrackIds = fresh.map { it.id }
                            }
                        }
                    }
                } else {
                    val tracks = withContext(DispatcherIO) {
                        if (isRecursive) {
                            scanDownloadedTracks(folderPath).also {
                                if (it.isNotEmpty()) saveFolderScanCache(cacheRoot, folderPath, it)
                            }
                        } else {
                            localMediaManager.browseFolder(folderPath).tracks
                        }
                    }
                    if (tracks.isNotEmpty()) {
                        loadedTracks.clear()
                        loadedTracks.addAll(tracks)
                        allTrackIds = tracks.map { it.id }
                        canLoadMore = false
                        println("TrackListCoordinator: Восстановлена папка '$folderName' (рекурсивно: $isRecursive, ${tracks.size} треков)")
                        if (!previewOnly && restoreTrackId != null) {
                            val target = tracks.firstOrNull { it.id == restoreTrackId || it.realId == restoreTrackId } ?: tracks.firstOrNull()
                            if (target != null) {
                                playbackManager.setInitialTrack(target)
                            }
                        }
                    } else {
                        onError("В папке '$folderName' нет аудиофайлов.")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError("Ошибка чтения папки: ${e.message}")
            } finally {
                if (!loadingClearedEarly) {
                    setLoading(false)
                }
            }
        }
    }

    fun playSingleLocalTrack(
        track: FullTrackInfo,
        folderTracks: List<FullTrackInfo> = listOf(track),
        folderName: String? = null,
        folderPath: String? = null,
        source: CustomMediaSource? = null
    ) {
        val title = folderName?.takeIf { it.isNotBlank() } ?: track.title
        if (!folderPath.isNullOrBlank()) {
            recordSession(
                LastPlaybackSession(
                    type = LastPlaybackType.CUSTOM_FOLDER,
                    sourceId = source?.id,
                    path = folderPath,
                    title = title,
                    isRecursive = false,
                    lastTrackId = track.id,
                    lastTrackTitle = track.title,
                    lastArtistName = track.artists.firstOrNull()?.name,
                    lastCoverUri = track.coverUri
                )
            )
        } else if (source != null) {
            recordSession(
                LastPlaybackSession(
                    type = LastPlaybackType.CUSTOM_SOURCE,
                    sourceId = source.id,
                    path = source.path,
                    title = source.name,
                    isRecursive = false,
                    lastTrackId = track.id,
                    lastTrackTitle = track.title,
                    lastArtistName = track.artists.firstOrNull()?.name,
                    lastCoverUri = track.coverUri
                )
            )
        }
        artistProfileJob?.cancel()
        clearNavigationContextState()
        currentScreenTitle = title
        activeBrowsedFolderSource = source
        activeBrowsedFolderPath = folderPath
        tracksListOrigin = if (source != null) TracksListOrigin.FOLDER_BROWSER else TracksListOrigin.HOME
        activeQueueSource = source
        activeQueueFolderPath = folderPath
        activeQueueFolderName = title
        isDownloadedTracksScreen = true
        isLikesPlaylistScreen = false
        currentArtistId = null
        onSetTracksListVisible(true)
        playlistManager.currentOpenUserPlaylist = null
        resetPagination()
        val queue = if (folderTracks.contains(track)) folderTracks else (listOf(track) + folderTracks)
        loadedTracks.clear()
        loadedTracks.addAll(queue)
        allTrackIds = queue.map { it.id }
        canLoadMore = false
        onPlayTrack(
            track.id,
            track.title,
            track.artists.firstOrNull()?.name ?: "Unknown Artist",
            track.albums.firstOrNull()?.id,
            true,
            false,
            TrackPlaySource.PLAY
        )
    }

    fun playTrackByExternalId(trackId: String) {
        launchSafe {
            try {
                val response = withContext(DispatcherIO) {
                    repository.getTracksDetails(listOf(trackId))
                }
                val trackInfo = response.result.firstOrNull()
                if (trackInfo != null) {
                    if (loadedTracks.none { it.id == trackInfo.id }) {
                        loadedTracks.add(0, trackInfo)
                    }
                    if (!allTrackIds.contains(trackInfo.id)) {
                        allTrackIds = listOf(trackInfo.id) + allTrackIds
                    }
                    val artistName = trackInfo.artists.firstOrNull()?.name ?: "Unknown Artist"
                    val albumId = trackInfo.albums.firstOrNull()?.id
                    onPlayTrack(
                        trackInfo.id,
                        trackInfo.title,
                        artistName,
                        albumId,
                        true,
                        false,
                        TrackPlaySource.PLAY
                    )
                } else {
                    onError("Трек не найден: $trackId")
                }
            } catch (e: Exception) {
                onError("Не удалось загрузить трек: ${e.message}")
            }
        }
    }

    fun restorePlaylistSession(session: LastPlaybackSession, wasTracksListVisible: Boolean = true) {
        when (session.type) {
            LastPlaybackType.DOWNLOADED -> {
                loadDownloadedTracksPlaylist(restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
            }
            LastPlaybackType.LOCAL_PLAYLIST -> {
                launchSafe {
                    if (playlistManager.localPlaylists.isEmpty()) {
                        val list = withContext(DispatcherIO) {
                            io.github.audiz.loadLocalPlaylists(getMusicStoragePath())
                        }
                        if (list.isNotEmpty()) {
                            playlistManager.localPlaylists.clear()
                            playlistManager.localPlaylists.addAll(list)
                        }
                    }
                    val playlist = playlistManager.localPlaylists.firstOrNull {
                        it.id == session.id || it.title.equals(session.title, ignoreCase = true)
                    }
                    if (playlist != null) {
                        openLocalPlaylist(playlist, restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                    } else {
                        loadDownloadedTracksPlaylist(restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                    }
                }
            }
            LastPlaybackType.CUSTOM_SOURCE -> {
                val path = session.path
                val source = localMediaManager.customSources.firstOrNull { it.id == session.sourceId || it.path == path }
                if (source != null) {
                    openCustomSource(source, restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                } else if (!path.isNullOrBlank()) {
                    openFolderPlaylist(
                        folderPath = path,
                        folderName = session.title ?: "Папка",
                        restoreTrackId = session.lastTrackId,
                        isRecursive = session.isRecursive,
                        showScreen = wasTracksListVisible
                    )
                } else {
                    loadDownloadedTracksPlaylist(restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                }
            }
            LastPlaybackType.CUSTOM_FOLDER -> {
                val path = session.path
                if (!path.isNullOrBlank()) {
                    val source = localMediaManager.customSources.firstOrNull { it.id == session.sourceId || it.path == path }
                    openFolderPlaylist(
                        folderPath = path,
                        folderName = session.title ?: "Папка",
                        source = source,
                        restoreTrackId = session.lastTrackId,
                        isRecursive = session.isRecursive,
                        showScreen = wasTracksListVisible
                    )
                } else {
                    loadDownloadedTracksPlaylist(restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                }
            }
            LastPlaybackType.YANDEX_USER_PLAYLIST -> {
                val kind = session.kind
                val uid = session.uid
                val uuid = session.uuid
                val title = session.title ?: "Плейлист"
                if (kind != null && kind > 0L && uid != null && uid > 0L) {
                    loadPlaylistTracks(uid, kind, title, restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                } else if (!uuid.isNullOrBlank()) {
                    loadPlaylistByUuid(uuid, title, restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                } else {
                    loadDownloadedTracksPlaylist(restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                }
            }
            LastPlaybackType.YANDEX_UUID -> {
                val uuid = session.uuid
                if (!uuid.isNullOrBlank()) {
                    loadPlaylistByUuid(uuid, session.title, restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                } else {
                    loadDownloadedTracksPlaylist(restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                }
            }
            LastPlaybackType.YANDEX_LIKES -> {
                loadLikesPlaylist(restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
            }
            LastPlaybackType.YANDEX_HISTORY -> {
                loadHistory(restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
            }
            LastPlaybackType.ARTIST -> {
                val artistId = session.artistId
                if (!artistId.isNullOrBlank()) {
                    loadArtistPopularTracks(artistId, session.artistName, restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                } else {
                    loadDownloadedTracksPlaylist(restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                }
            }
            LastPlaybackType.ARTIST_PROFILE -> {
                val artistId = session.artistId
                if (!artistId.isNullOrBlank()) {
                    loadArtistProfile(artistId, session.artistName, showScreen = wasTracksListVisible)
                } else {
                    loadDownloadedTracksPlaylist(restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible)
                }
            }
            LastPlaybackType.ALBUM -> {
                session.albumId?.let { loadAlbumTracks(it, session.title.orEmpty(), restoreTrackId = session.lastTrackId, showScreen = wasTracksListVisible) }
            }
            LastPlaybackType.WAVE -> {
                // Волна обрабатывается WaveManager
            }
        }
    }

    fun openQueueView(
        origin: TracksListOrigin = TracksListOrigin.HOME,
        isWaveMode: Boolean = false,
        waveTracks: List<FullTrackInfo> = emptyList(),
        waveTitle: String? = null
    ) {
        if (isWaveMode && waveTracks.isNotEmpty()) {
            artistProfileJob?.cancel()
            clearNavigationContextState()
            isDownloadedTracksScreen = false
            isLikesPlaylistScreen = false
            currentArtistId = null
            loadedTracks.clear()
            loadedTracks.addAll(waveTracks)
            currentScreenTitle = if (!waveTitle.isNullOrBlank()) {
                "Моя Волна • $waveTitle"
            } else {
                "Очередь Моей Волны"
            }
            activeBrowsedFolderSource = null
            activeBrowsedFolderPath = null
            playlistManager.currentOpenUserPlaylist = null
            tracksListOrigin = origin
            onSetTracksListVisible(true)
        } else if (loadedTracks.isNotEmpty()) {
            if (activeQueueFolderName != null && (currentScreenTitle.isBlank() || currentScreenTitle == "Загружено треков")) {
                currentScreenTitle = activeQueueFolderName ?: "Очередь воспроизведения"
            }
            tracksListOrigin = origin
            onSetTracksListVisible(true)
        }
    }

    fun toggleQueueView(
        isWaveMode: Boolean = false,
        waveTracks: List<FullTrackInfo> = emptyList(),
        waveTitle: String? = null,
        isTracksListVisible: Boolean,
        setTracksListVisible: (Boolean) -> Unit
    ) {
        if (isTracksListVisible) {
            setTracksListVisible(false)
            tracksListOrigin = TracksListOrigin.HOME
        } else if (isWaveMode && waveTracks.isNotEmpty()) {
            openQueueView(TracksListOrigin.HOME, isWaveMode = true, waveTracks = waveTracks, waveTitle = waveTitle)
        } else if (loadedTracks.isNotEmpty()) {
            if (activeQueueFolderName != null && (currentScreenTitle.isBlank() || currentScreenTitle == "Загружено треков")) {
                currentScreenTitle = activeQueueFolderName ?: "Очередь воспроизведения"
            }
            tracksListOrigin = TracksListOrigin.HOME
            setTracksListVisible(true)
        }
    }
}
