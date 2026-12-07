package io.github.audiz.playlist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import io.github.audiz.DispatcherIO
import io.github.audiz.api.MusicRepository
import io.github.audiz.api.generatePlayUuid
import io.github.audiz.currentTimeMillis
import io.github.audiz.download.DownloadManager
import io.github.audiz.exportPlaylistToM3u8
import io.github.audiz.getTracksFromLocalPaths
import io.github.audiz.loadLocalPlaylists
import io.github.audiz.loadPersonalPlaylistsCache
import io.github.audiz.loadUserPlaylistsCache
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.LocalPlaylist
import io.github.audiz.models.PersonalPlaylistItemData
import io.github.audiz.models.PlaylistInfo
import io.github.audiz.models.effectiveCoverUri
import io.github.audiz.models.isLocalTrackId
import io.github.audiz.models.resolvedYandexTrackId
import io.github.audiz.util.AppLogger
import io.github.audiz.models.YandexPlaylistDetails
import io.github.audiz.saveLocalPlaylists
import io.github.audiz.savePersonalPlaylistsCache
import io.github.audiz.saveUserPlaylistsCache
import io.github.audiz.saveLocalLikedPaths
import io.github.audiz.loadLocalLikedPaths
import io.github.audiz.saveDislikedTrackIdsCache
import io.github.audiz.loadDislikedTrackIdsCache
import io.github.audiz.deleteTrackFile
import io.github.audiz.localFileExists
import io.github.audiz.resolveLocalPath
import io.github.audiz.censor.TrackSourceOverrideManager
import io.github.audiz.player.LocalTrackResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 📥 Модель состояния активного прогресса скачивания плейлиста в оффлайн
 */
data class PlaylistDownloadProgress(
    val playlistId: String,
    val playlistTitle: String,
    val downloadedCount: Int = 0,
    val totalCount: Int = 0,
    val currentTrackTitle: String = "",
    val skippedCount: Int = 0,
    val isIndeterminate: Boolean = false
)

/**
 * 📂 Менеджер плейлистов и пользовательских отметок (Лайки/Дизлайки).
 * Инкапсулирует:
 * - Персональные плейлисты Яндекса (Плейлист дня, Дежавю, Премьера и др.) и их дисковый кеш.
 * - Пользовательские плейлисты аккаунта Яндекс Музыки (CRUD, добавление/удаление треков, кеш ID).
 * - Локальные оффлайн-плейлисты на диске (CRUD, автоскачивание треков, экспорт в M3U8).
 * - Лайки и дизлайки (оптимистичный UI, фоновая синхронизация с сервером и откат при ошибках).
 */
class PlaylistManager(
    private val scope: CoroutineScope,
    private val repository: MusicRepository,
    private val getMusicStoragePath: () -> String,
    private val getAccessToken: () -> String,
    private val downloadManager: DownloadManager,
    private val onStatusMessage: (String) -> Unit = {},
    private val onError: (String) -> Unit = {},
    private val trackSourceOverrideManager: TrackSourceOverrideManager? = null
) {
    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        AppLogger.e("PlaylistManager", "❌ Uncaught coroutine exception: ${throwable.message}")
    }

    private fun launchSafe(block: suspend CoroutineScope.() -> Unit): Job {
        return scope.launch(Dispatchers.Main + coroutineExceptionHandler) {
            try {
                block()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppLogger.e("PlaylistManager", "❌ Error in safe coroutine: ${t.message}")
            }
        }
    }

    // 📥 Активное состояние скачивания плейлиста в оффлайн
    var activeDownloadProgress by mutableStateOf<PlaylistDownloadProgress?>(null)
        private set

    private var activeDownloadJob: Job? = null

    /**
     * ⏹️ Отменить текущее активное скачивание плейлиста
     */
    fun cancelPlaylistDownload() {
        val current = activeDownloadProgress
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        activeDownloadProgress = null
        if (current != null) {
            onStatusMessage("⏹️ Скачивание плейлиста '${current.playlistTitle}' отменено")
        }
    }

    // 🎵 Персональные плейлисты (Плейлист дня, Премьера, Дежавю и т.д.)
    val personalPlaylists = mutableStateListOf<PersonalPlaylistItemData>()
    var isPersonalPlaylistsLoading by mutableStateOf(false)
        private set

    // 📁 Персональные локальные оффлайн-плейлисты (на диске)
    val localPlaylists = mutableStateListOf<LocalPlaylist>()
    var isLocalPlaylistsLoading by mutableStateOf(false)
        private set
    var onLocalPlaylistsChanged: (() -> Unit)? = null

    var playlistsVersion by mutableStateOf(0L)
        private set

    fun notifyPlaylistsChanged() {
        playlistsVersion++
    }

    private fun notifyLocalPlaylistsChanged() {
        notifyPlaylistsChanged()
        onLocalPlaylistsChanged?.invoke()
    }

    // ☁️ Пользовательские плейлисты из Яндекс Музыки
    val userPlaylists = mutableStateListOf<PlaylistInfo>()
    var isUserPlaylistsLoading by mutableStateOf(false)
        private set
    var currentOpenUserPlaylist by mutableStateOf<PlaylistInfo?>(null)

    // ☁️ Кеш идентификаторов треков пользовательских плейлистов Яндекс (kind -> Set<trackId>)
    val userPlaylistsTrackIds = mutableStateMapOf<Long, Set<String>>()

    // ❤️ Список ID лайкнутых треков Яндекса ("Мне нравится")
    val likedTrackIds = mutableStateSetOf<String>()

    // ❤️ Локальные файлы, добавленные в "Мне нравится" (нормализованные пути)
    val localLikedPaths = mutableStateSetOf<String>()

    // 💔 Список ID треков в дизлайках
    val dislikedTrackIds = mutableStateSetOf<String>()

    private val likedCleanCache = HashSet<String>()
    private var likedCacheSize = -1
    private var likedCacheFirst: String? = null

    private val dislikedCleanCache = HashSet<String>()
    private var dislikedCacheSize = -1
    private var dislikedCacheFirst: String? = null

    private val localLikedBasenameCache = HashSet<String>()
    private var localLikedCacheSize = -1
    private var localLikedCacheFirst: String? = null

    private fun ensureLikedCleanCache() {
        val curSize = likedTrackIds.size
        val curFirst = likedTrackIds.firstOrNull()
        if (likedCacheSize == curSize && likedCacheFirst == curFirst) return
        likedCleanCache.clear()
        for (raw in likedTrackIds) {
            likedCleanCache.add(raw.removePrefix("local:").substringBefore(":"))
        }
        likedCacheSize = curSize
        likedCacheFirst = curFirst
    }

    private fun ensureDislikedCleanCache() {
        val curSize = dislikedTrackIds.size
        val curFirst = dislikedTrackIds.firstOrNull()
        if (dislikedCacheSize == curSize && dislikedCacheFirst == curFirst) return
        dislikedCleanCache.clear()
        for (raw in dislikedTrackIds) {
            dislikedCleanCache.add(raw.removePrefix("local:").substringBefore(":"))
        }
        dislikedCacheSize = curSize
        dislikedCacheFirst = curFirst
    }

    private fun ensureLocalLikedBasenameCache() {
        val curSize = localLikedPaths.size
        val curFirst = localLikedPaths.firstOrNull()
        if (localLikedCacheSize == curSize && localLikedCacheFirst == curFirst) return
        localLikedBasenameCache.clear()
        for (path in localLikedPaths) {
            val name = path.substringAfterLast('/').lowercase()
            if (name.isNotBlank()) localLikedBasenameCache.add(name)
        }
        localLikedCacheSize = curSize
        localLikedCacheFirst = curFirst
    }

    var onLikeSyncRollback: ((trackId: String, isLiked: Boolean) -> Unit)? = null

    /**
     * 🎵 Загрузка персональных плейлистов (Плейлист дня, Премьера, Дежавю и др.)
     */
    fun loadPersonalPlaylists() {
        launchSafe {
            isPersonalPlaylistsLoading = true
            try {
                val token = getAccessToken()
                val storagePath = getMusicStoragePath()
                if (personalPlaylists.isEmpty()) {
                    try {
                        val cached = withContext(DispatcherIO) {
                            loadPersonalPlaylistsCache(storagePath)
                        }
                        if (cached.isNotEmpty() && personalPlaylists.isEmpty()) {
                            personalPlaylists.clear()
                            personalPlaylists.addAll(cached)
                            println("PlaylistManager: Быстро загружено персональных плейлистов из кеша: ${cached.size}")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        println("PlaylistManager: Ошибка загрузки персональных плейлистов из кеша: ${e.message}")
                    }
                }
                if (token.isNotBlank()) {
                    try {
                        val playlists = withContext(DispatcherIO) {
                            repository.getPersonalPlaylists()
                        }
                        if (playlists.isNotEmpty()) {
                            personalPlaylists.clear()
                            personalPlaylists.addAll(playlists)
                            println("PlaylistManager: Загружено персональных плейлистов: ${playlists.size}")
                            withContext(DispatcherIO) {
                                savePersonalPlaylistsCache(storagePath, playlists)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        println("PlaylistManager: Ошибка загрузки персональных плейлистов: ${e.message}")
                    }
                }
            } finally {
                isPersonalPlaylistsLoading = false
            }
        }
    }

    /**
     * ☁️ Загрузка пользовательских плейлистов из Яндекс Музыки
     */
    fun loadUserPlaylists() {
        launchSafe {
            isUserPlaylistsLoading = true
            val token = getAccessToken()
            val storagePath = getMusicStoragePath()
            if (userPlaylists.isEmpty()) {
                try {
                    val cached = withContext(DispatcherIO) {
                        loadUserPlaylistsCache(storagePath)
                    }
                    if (cached.isNotEmpty() && userPlaylists.isEmpty()) {
                        userPlaylists.clear()
                        userPlaylists.addAll(cached)
                        println("PlaylistManager: Быстро загружено пользовательских плейлистов из кеша: ${cached.size}")
                    }
                } catch (e: Throwable) {
                    println("PlaylistManager: Ошибка загрузки пользовательских плейлистов из кеша: ${e.message}")
                }
            }
            if (token.isNotBlank()) {
                try {
                    val playlists = withContext(DispatcherIO) {
                        repository.getUserPlaylists()
                    }
                    if (playlists.isNotEmpty()) {
                        userPlaylists.clear()
                        userPlaylists.addAll(playlists)
                        println("PlaylistManager: Загружено пользовательских плейлистов из Яндекса: ${playlists.size}")
                        withContext(DispatcherIO) {
                            saveUserPlaylistsCache(storagePath, playlists)
                        }
                        val listCopy = playlists.toList()
                        scope.launch(DispatcherIO) {
                            for (pl in listCopy) {
                                val kind = pl.kind ?: continue
                                if (!userPlaylistsTrackIds.containsKey(kind)) {
                                    try {
                                        val trackIds = repository.getPlaylistTrackIds(pl.uid, kind)
                                        val cleanIds = trackIds.map { it.substringBefore(":") }.toSet()
                                        withContext(Dispatchers.Main) {
                                            userPlaylistsTrackIds[kind] = cleanIds
                                            notifyPlaylistsChanged()
                                        }
                                        delay(250L)
                                    } catch (_: Throwable) {
                                        // Игнорируем сбои отдельных плейлистов
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Throwable) {
                    println("PlaylistManager: Ошибка загрузки пользовательских плейлистов: ${e.message}")
                }
            }
            isUserPlaylistsLoading = false
        }
    }

    /**
     * 💾 Загрузка локальных плейлистов с диска
     */
    fun loadLocalPlaylistsFromDisk() {
        launchSafe {
            isLocalPlaylistsLoading = true
            val storagePath = getMusicStoragePath()
            try {
                val list = withContext(DispatcherIO) {
                    loadLocalPlaylists(storagePath)
                }
                localPlaylists.clear()
                localPlaylists.addAll(list)
                notifyPlaylistsChanged()
                println("PlaylistManager: Загружено локальных плейлистов: ${list.size}")
            } catch (e: Throwable) {
                println("PlaylistManager: Ошибка загрузки локальных плейлистов: ${e.message}")
            } finally {
                isLocalPlaylistsLoading = false
            }
        }
    }

    /**
     * ➕ Создать новый локальный плейлист
     */
    fun createLocalPlaylist(title: String, description: String = ""): LocalPlaylist {
        val cleanTitle = title.trim().ifBlank { "Мой плейлист" }
        val now = currentTimeMillis()
        val newPlaylist = LocalPlaylist(
            id = generatePlayUuid(),
            title = cleanTitle,
            description = description.trim(),
            createdAt = now,
            updatedAt = now,
            trackPaths = emptyList()
        )
        localPlaylists.add(0, newPlaylist)
        val storagePath = getMusicStoragePath()
        scope.launch(DispatcherIO) {
            saveLocalPlaylists(storagePath, localPlaylists.toList())
            notifyLocalPlaylistsChanged()
        }
        onStatusMessage("✅ Создан плейлист '$cleanTitle'")
        return newPlaylist
    }

    /**
     * ✏️ Переименовать локальный плейлист
     */
    fun renameLocalPlaylist(playlistId: String, newTitle: String) {
        val idx = localPlaylists.indexOfFirst { it.id == playlistId }
        if (idx < 0) return
        val current = localPlaylists[idx]
        val cleanTitle = newTitle.trim().ifBlank { current.title }
        val updated = current.copy(title = cleanTitle, updatedAt = currentTimeMillis())
        localPlaylists[idx] = updated
        val storagePath = getMusicStoragePath()
        scope.launch(DispatcherIO) {
            saveLocalPlaylists(storagePath, localPlaylists.toList())
            notifyLocalPlaylistsChanged()
        }
        onStatusMessage("✅ Плейлист переименован в '$cleanTitle'")
    }

    /**
     * 🗑️ Удалить локальный плейлист.
     * При [deleteDownloadedTracks] = true удаляет скачанные треки этого плейлиста с диска,
     * но СТРОГО только те, которые находятся в директории приложения (закачки),
     * исключая пользовательскую медиатеку и файлы, используемые в других локальных плейлистах.
     */
    fun deleteLocalPlaylist(playlistId: String, deleteDownloadedTracks: Boolean = true) {
        val targetPlaylist = localPlaylists.firstOrNull { it.id == playlistId } ?: return
        localPlaylists.removeAll { it.id == playlistId }
        val storagePath = getMusicStoragePath()
        scope.launch(DispatcherIO) {
            saveLocalPlaylists(storagePath, localPlaylists.toList())
            notifyLocalPlaylistsChanged()

            if (deleteDownloadedTracks && targetPlaylist.trackPaths.isNotEmpty()) {
                val rawStorage = storagePath.trim()
                if (rawStorage.isNotBlank()) {
                    val normalizedStorage = resolveLocalPath(rawStorage).replace('\\', '/').trimEnd('/')

                    // 🛡️ Защита: собираем пути треков остальных локальных плейлистов
                    val otherPlaylistsTracks = localPlaylists
                        .flatMap { it.trackPaths }
                        .mapNotNull { path ->
                            val clean = path.trim()
                                .removePrefix("local:")
                                .removePrefix("file://")
                                .removePrefix("file:")
                                .removeSurrounding("\"")
                                .removeSurrounding("'")
                            val res = resolveLocalPath(clean).replace('\\', '/')
                            if (res.isNotBlank()) res.lowercase() else null
                        }
                        .toSet()

                    var deletedFilesCount = 0

                    for (rawTrackPath in targetPlaylist.trackPaths.distinct()) {
                        try {
                            val cleanTrack = rawTrackPath.trim()
                                .removePrefix("local:")
                                .removePrefix("file://")
                                .removePrefix("file:")
                                .removeSurrounding("\"")
                                .removeSurrounding("'")

                            val resolved = resolveLocalPath(cleanTrack).replace('\\', '/')

                            // Ищем реальный путь файла на диске:
                            val candidatePath = when {
                                localFileExists(resolved) -> resolved
                                localFileExists("$normalizedStorage/$cleanTrack") -> "$normalizedStorage/$cleanTrack"
                                else -> null
                            }

                            if (candidatePath != null) {
                                val normCandidate = resolveLocalPath(candidatePath).replace('\\', '/')

                                // 🔒 КРИТИЧЕСКАЯ ЗАЩИТА:
                                // Файл удаляется ТОЛЬКО если он расположен внутри папки закачек приложения!
                                // Файлы из внешней медиатеки пользователя (папки устройства, личная музыка) НИКОГДА не удаляются.
                                val isInsideAppStorage = normCandidate.startsWith("$normalizedStorage/", ignoreCase = true) ||
                                        normCandidate.startsWith("$normalizedStorage\\", ignoreCase = true)

                                // Также не удаляем файл, если он используется в другом оставшемся плейлисте
                                val isUsedInAnotherPlaylist = normCandidate.lowercase() in otherPlaylistsTracks

                                if (isInsideAppStorage && !isUsedInAnotherPlaylist) {
                                    val deleted = deleteTrackFile(
                                        basePath = normalizedStorage,
                                        artist = "",
                                        trackTitle = "",
                                        localFilePath = normCandidate
                                    )
                                    if (deleted) {
                                        deletedFilesCount++
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            AppLogger.e("PlaylistManager", "Ошибка при удалении трека плейлиста: ${e.message}")
                        }
                    }

                    if (deletedFilesCount > 0) {
                        LocalTrackResolver.invalidateAllCaches()
                        downloadManager.incrementDownloadVersion()
                        withContext(Dispatchers.Main) {
                            onStatusMessage("🗑️ Плейлист и $deletedFilesCount скачанных треков удалены")
                        }
                        return@launch
                    }
                }
            }

            withContext(Dispatchers.Main) {
                onStatusMessage("🗑️ Плейлист удален")
            }
        }
    }

    /**
     * 🎵 Добавить трек в локальный плейлист.
     * ⚡ Если трек еще не скачан на диск — автоматически скачивает его!
     */
    fun addTrackToLocalPlaylist(playlistId: String, track: FullTrackInfo, onComplete: ((Boolean) -> Unit)? = null) {
        val idx = localPlaylists.indexOfFirst { it.id == playlistId }
        if (idx < 0) {
            onComplete?.invoke(false)
            return
        }
        val playlist = localPlaylists[idx]

        launchSafe {
            onStatusMessage("⏳ Добавление в '${playlist.title}': ${track.title}...")
            val artist = track.artists.firstOrNull()?.name ?: "Unknown Artist"
            val path = downloadManager.ensureTrackFile(track.id, track.title, artist)
            if (path == null) {
                onStatusMessage("❌ Не удалось сохранить трек на диск")
                onComplete?.invoke(false)
                return@launchSafe
            }

            if (!playlist.trackPaths.contains(path)) {
                val updated = playlist.copy(
                    trackPaths = playlist.trackPaths + path,
                    updatedAt = currentTimeMillis()
                )
                localPlaylists[idx] = updated
                val storagePath = getMusicStoragePath()
                withContext(DispatcherIO) {
                    saveLocalPlaylists(storagePath, localPlaylists.toList())
                    notifyLocalPlaylistsChanged()
                }
                onStatusMessage("✅ Добавлено в '${playlist.title}': ${track.title}")
                onComplete?.invoke(true)
            } else {
                onStatusMessage("ℹ️ Трек уже в плейлисте '${playlist.title}'")
                onComplete?.invoke(true)
            }
        }
    }

    /**
     * ➖ Удалить трек из локального плейлиста по пути или ID
     */
    fun removeTrackFromLocalPlaylist(
        playlistId: String,
        trackPathOrId: String,
        onTrackRemoved: ((String) -> Unit)? = null
    ) {
        val idx = localPlaylists.indexOfFirst { it.id == playlistId }
        if (idx < 0) return
        val playlist = localPlaylists[idx]
        val cleanPath = trackPathOrId.removePrefix("local:")
        val updatedList = playlist.trackPaths.filterNot { it == cleanPath || it == trackPathOrId }
        val updated = playlist.copy(trackPaths = updatedList, updatedAt = currentTimeMillis())
        localPlaylists[idx] = updated
        val storagePath = getMusicStoragePath()
        scope.launch(DispatcherIO) {
            saveLocalPlaylists(storagePath, localPlaylists.toList())
            notifyLocalPlaylistsChanged()
        }
        onTrackRemoved?.invoke(cleanPath)
        onStatusMessage("Удалено из плейлиста")
    }

    /**
     * ➖ Удалить трек из локального плейлиста по объекту трека
     */
    fun removeTrackFromLocalPlaylist(
        playlistId: String,
        track: FullTrackInfo,
        onTrackRemoved: ((String) -> Unit)? = null
    ) {
        val idx = localPlaylists.indexOfFirst { it.id == playlistId }
        if (idx < 0) return
        val playlist = localPlaylists[idx]
        val cleanPath = (track.realId ?: track.id).removePrefix("local:")
        val rawId = track.id.removePrefix("local:")
        val artist = track.artists.firstOrNull()?.name ?: ""
        val downloadedPath = downloadManager.getDownloadedTrackPath(artist, track.title)
        val updatedList = playlist.trackPaths.filterNot { path ->
            path == cleanPath ||
            path == rawId ||
            path == track.id ||
            (downloadedPath != null && path == downloadedPath) ||
            (cleanPath.isNotBlank() && path.endsWith(cleanPath))
        }
        val updated = playlist.copy(trackPaths = updatedList, updatedAt = currentTimeMillis())
        localPlaylists[idx] = updated
        val storagePath = getMusicStoragePath()
        scope.launch(DispatcherIO) {
            saveLocalPlaylists(storagePath, localPlaylists.toList())
            notifyLocalPlaylistsChanged()
        }
        onTrackRemoved?.invoke(cleanPath)
        onStatusMessage("Удалено из плейлиста")
    }

    /**
     * 🗑️ Удалить трек из всех локальных плейлистов при его физическом удалении с диска
     */
    fun removeTrackFileFromAllPlaylists(trackPathOrId: String) {
        val clean = trackPathOrId.removePrefix("local:")
        var anyModified = false
        for (i in localPlaylists.indices) {
            val pl = localPlaylists[i]
            val filtered = pl.trackPaths.filterNot {
                it == clean || it == trackPathOrId || it.removePrefix("local:") == clean
            }
            if (filtered.size != pl.trackPaths.size) {
                localPlaylists[i] = pl.copy(trackPaths = filtered, updatedAt = currentTimeMillis())
                anyModified = true
            }
        }
        if (anyModified) {
            val storagePath = getMusicStoragePath()
            scope.launch(DispatcherIO) {
                saveLocalPlaylists(storagePath, localPlaylists.toList())
                notifyLocalPlaylistsChanged()
            }
        }
    }


    /**
     * ☁️ Создать новый плейлист в аккаунте Яндекс Музыки
     */
    fun createYandexPlaylist(title: String, onComplete: ((PlaylistInfo?) -> Unit)? = null) {
        val cleanTitle = title.trim().ifBlank { "Новый плейлист" }
        launchSafe {
            onStatusMessage("⏳ Создание плейлиста '$cleanTitle' в Яндекс Музыке...")
            val created = repository.createPlaylist(cleanTitle)
            if (created != null) {
                userPlaylists.add(0, created)
                val storagePath = getMusicStoragePath()
                withContext(DispatcherIO) {
                    saveUserPlaylistsCache(storagePath, userPlaylists.toList())
                }
                onStatusMessage("✅ Создан плейлист Яндекс '$cleanTitle'")
                onComplete?.invoke(created)
            } else {
                onStatusMessage("❌ Не удалось создать плейлист в аккаунте")
                onComplete?.invoke(null)
            }
        }
    }

    /**
     * ✏️ Переименовать плейлист в аккаунте Яндекс Музыки
     */
    fun renameYandexPlaylist(playlist: PlaylistInfo, newTitle: String, onComplete: ((Boolean) -> Unit)? = null) {
        val kind = playlist.kind
        if (kind == null) {
            onStatusMessage("❌ Невозможно переименовать данный плейлист (нет kind)")
            onComplete?.invoke(false)
            return
        }
        val cleanTitle = newTitle.trim().ifBlank { playlist.title }
        if (cleanTitle == playlist.title) {
            onComplete?.invoke(true)
            return
        }
        launchSafe {
            onStatusMessage("⏳ Переименование плейлиста в '$cleanTitle'...")
            val updated = repository.renamePlaylist(kind, cleanTitle, playlist.uid)
            if (updated != null) {
                val idx = userPlaylists.indexOfFirst { it.kind == kind }
                val merged = playlist.copy(
                    title = updated.title.ifBlank { cleanTitle },
                    trackCount = if (updated.trackCount > 0) updated.trackCount else playlist.trackCount,
                    coverUri = updated.coverUri ?: playlist.coverUri,
                    description = updated.description ?: playlist.description,
                    revision = if ((updated.revision ?: 0) > 0) updated.revision else playlist.revision
                )
                if (idx >= 0) {
                    userPlaylists[idx] = merged
                }
                val storagePath = getMusicStoragePath()
                withContext(DispatcherIO) {
                    saveUserPlaylistsCache(storagePath, userPlaylists.toList())
                }
                if (currentOpenUserPlaylist?.kind == kind) {
                    currentOpenUserPlaylist = merged
                }
                onStatusMessage("✅ Плейлист переименован в '$cleanTitle'")
                onComplete?.invoke(true)
            } else {
                onStatusMessage("❌ Не удалось переименовать плейлист в Яндекс Музыке")
                onComplete?.invoke(false)
            }
        }
    }

    /**
     * ☁️ Добавить трек в персональный плейлист Яндекс Музыки
     */
    fun addTrackToYandexPlaylist(playlist: PlaylistInfo, track: FullTrackInfo, onComplete: ((Boolean) -> Unit)? = null) {
        val kind = playlist.kind
        if (kind == null || kind <= 0L) {
            onStatusMessage("❌ Некорректный идентификатор плейлиста")
            onComplete?.invoke(false)
            return
        }

        launchSafe {
            onStatusMessage("⏳ Добавление в плейлист '${playlist.title}': ${track.title}...")

            var cleanTrackId = (track.realId?.ifBlank { null } ?: track.id).removePrefix("local:")
            var albumId = track.albums.firstOrNull()?.id

            if (cleanTrackId.contains(":")) {
                val parts = cleanTrackId.split(":")
                cleanTrackId = parts[0]
                if (albumId == null || albumId <= 0L) {
                    albumId = parts.getOrNull(1)?.toLongOrNull()
                }
            }

            if (cleanTrackId.contains("/") || cleanTrackId.contains("\\") || cleanTrackId.toLongOrNull() == null) {
                try {
                    val query = "${track.artists.firstOrNull()?.name ?: ""} ${track.title}".trim()
                    if (query.isNotBlank()) {
                        val searchResp = repository.searchInstant(query)
                        val foundTrack = searchResp.result?.results?.firstOrNull { it.type == "track" }?.track
                        if (foundTrack != null) {
                            cleanTrackId = foundTrack.id
                        }
                    }
                } catch (e: Exception) {
                    println("PlaylistManager: Ошибка сопоставления локального трека в Яндекс Музыке: ${e.message}")
                }
            }

            if (cleanTrackId.toLongOrNull() == null) {
                onStatusMessage("❌ Трек не найден в каталоге Яндекс Музыки")
                onComplete?.invoke(false)
                return@launchSafe
            }

            val success = repository.addTrackToPlaylist(kind, cleanTrackId, albumId)
            if (success) {
                onStatusMessage("✅ Добавлено в плейлист Яндекс: ${track.title}")
                val rawTrackId = track.id.removePrefix("local:").substringBefore(":")
                val currentIds = userPlaylistsTrackIds[kind] ?: emptySet()
                userPlaylistsTrackIds[kind] = currentIds + cleanTrackId + rawTrackId
                notifyPlaylistsChanged()
                val idx = userPlaylists.indexOfFirst { it.kind == kind }
                if (idx >= 0) {
                    val cur = userPlaylists[idx]
                    userPlaylists[idx] = cur.copy(trackCount = cur.trackCount + 1)
                    val storagePath = getMusicStoragePath()
                    withContext(DispatcherIO) {
                        saveUserPlaylistsCache(storagePath, userPlaylists.toList())
                    }
                }
                onComplete?.invoke(true)
            } else {
                onStatusMessage("❌ Ошибка добавления трека в плейлист Яндекс")
                onComplete?.invoke(false)
            }
        }
    }

    /**
     * 🗑️ Удалить трек из персонального плейлиста Яндекс Музыки
     */
    fun removeTrackFromYandexPlaylist(
        playlist: PlaylistInfo,
        track: FullTrackInfo,
        onTrackRemoved: ((String) -> Unit)? = null,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        val kind = playlist.kind
        if (kind == null || kind <= 0L) {
            onStatusMessage("❌ Некорректный идентификатор плейлиста")
            onComplete?.invoke(false)
            return
        }

        launchSafe {
            onStatusMessage("⏳ Удаление из плейлиста '${playlist.title}': ${track.title}...")
            var cleanTrackId = (track.realId?.ifBlank { null } ?: track.id).removePrefix("local:").substringBefore(":")

            if (cleanTrackId.contains("/") || cleanTrackId.contains("\\") || cleanTrackId.toLongOrNull() == null) {
                try {
                    val query = "${track.artists.firstOrNull()?.name ?: ""} ${track.title}".trim()
                    if (query.isNotBlank()) {
                        val searchResp = repository.searchInstant(query)
                        val foundTrack = searchResp.result?.results?.firstOrNull { it.type == "track" }?.track
                        if (foundTrack != null) {
                            cleanTrackId = foundTrack.id
                        }
                    }
                } catch (e: Exception) {
                    println("PlaylistManager: Ошибка сопоставления трека при удалении: ${e.message}")
                }
            }

            val success = repository.removeTrackFromPlaylist(kind, cleanTrackId)
            if (success) {
                onStatusMessage("✅ Удалено из плейлиста '${playlist.title}': ${track.title}")
                val rawTrackId = track.id.removePrefix("local:").substringBefore(":")
                val currentIds = userPlaylistsTrackIds[kind] ?: emptySet()
                userPlaylistsTrackIds[kind] = currentIds - cleanTrackId - rawTrackId
                notifyPlaylistsChanged()
                val idx = userPlaylists.indexOfFirst { it.kind == kind }
                if (idx >= 0) {
                    val cur = userPlaylists[idx]
                    val newCount = (cur.trackCount - 1).coerceAtLeast(0)
                    userPlaylists[idx] = cur.copy(trackCount = newCount)
                    val storagePath = getMusicStoragePath()
                    withContext(DispatcherIO) {
                        saveUserPlaylistsCache(storagePath, userPlaylists.toList())
                    }
                }
                onTrackRemoved?.invoke(cleanTrackId)
                onComplete?.invoke(true)
            } else {
                onStatusMessage("❌ Ошибка удаления трека из плейлиста Яндекс")
                onComplete?.invoke(false)
            }
        }
    }

    /**
     * 📋 Загрузить детали плейлиста Яндекс Музыки (с треками) для отображения в диалоге
     */
    suspend fun loadYandexPlaylistDetails(playlist: PlaylistInfo): YandexPlaylistDetails? {
        val kind = playlist.kind ?: return null
        val uid = if (playlist.uid > 0L) playlist.uid else (repository.getAccountUid()?.toLongOrNull() ?: 0L)
        val details = repository.getPlaylistDetails(uid, kind)
        if (details != null) {
            val ids = details.tracks.map { it.id.substringBefore(":") }.toSet()
            val current = userPlaylistsTrackIds[kind] ?: emptySet()
            userPlaylistsTrackIds[kind] = current + ids
            notifyPlaylistsChanged()
        }
        return details
    }

    /**
     * 🔍 Проверить, содержится ли трек в локальном плейлисте
     */
    fun isTrackInLocalPlaylist(playlist: LocalPlaylist, track: FullTrackInfo, resolvedDownloadedPath: String? = null): Boolean {
        if (playlist.trackPaths.isEmpty()) return false
        val cleanPath = (track.realId ?: track.id).removePrefix("local:")
        val rawId = track.id.removePrefix("local:")

        // 1. Быстрая проверка по памяти (ID и пути) без обращения к диску!
        if (playlist.trackPaths.any { path ->
            path == cleanPath ||
            path == rawId ||
            path == track.id ||
            (cleanPath.isNotBlank() && path.endsWith(cleanPath))
        }) {
            return true
        }

        // 2. Только если по ID не совпало — проверяем совпадение со скачанным файлом
        val downloadedPath = resolvedDownloadedPath ?: run {
            val artist = track.artists.firstOrNull()?.name ?: ""
            downloadManager.getDownloadedTrackPath(artist, track.title)
        }
        return downloadedPath != null && playlist.trackPaths.contains(downloadedPath)
    }

    /**
     * 🔍 Проверить, содержится ли трек хотя бы в одном плейлисте (локальном или облачном Яндекс)
     */
    fun isTrackInAnyPlaylist(track: FullTrackInfo): Boolean {
        // 1. Сначала быстрая проверка облачных плейлистов Яндекс Музыки (чисто память O(1))
        val cleanTrackId = (track.realId?.ifBlank { null } ?: track.id).removePrefix("local:").substringBefore(":")
        val rawTrackId = track.id.removePrefix("local:").substringBefore(":")

        if (userPlaylistsTrackIds.values.any { ids ->
            ids.contains(cleanTrackId) || ids.contains(rawTrackId) || ids.contains(track.id)
        }) {
            return true
        }

        // 2. Проверяем локальные оффлайн-плейлисты (вычисляем путь скачанного файла не более 1 раза)
        if (localPlaylists.isEmpty()) return false
        val cleanPath = (track.realId ?: track.id).removePrefix("local:")
        val rawId = track.id.removePrefix("local:")
        if (localPlaylists.any { pl ->
                pl.trackPaths.any { path ->
                    path == cleanPath || path == rawId || path == track.id ||
                        (cleanPath.isNotBlank() && path.endsWith(cleanPath))
                }
            }) {
            return true
        }
        val isLocal = isLocalTrackId(track.id) || (track.realId != null && isLocalTrackId(track.realId))
        if (isLocal) return false
        val artist = track.artists.firstOrNull()?.name ?: ""
        val downloadedPath = downloadManager.getDownloadedTrackPath(artist, track.title) ?: return false
        return localPlaylists.any { it.trackPaths.contains(downloadedPath) }
    }

    /**
     * 🔢 Подсчитать количество плейлистов, в которых содержится трек
     */
    fun getTrackPlaylistsCount(track: FullTrackInfo): Int {
        var count = 0
        if (localPlaylists.isNotEmpty()) {
            val cleanPath = (track.realId ?: track.id).removePrefix("local:")
            val rawId = track.id.removePrefix("local:")
            val isLocal = isLocalTrackId(track.id) || (track.realId != null && isLocalTrackId(track.realId))
            val downloadedPath = if (isLocal) {
                null
            } else {
                val artist = track.artists.firstOrNull()?.name ?: ""
                downloadManager.getDownloadedTrackPath(artist, track.title)
            }

            for (playlist in localPlaylists) {
                val matched = playlist.trackPaths.any { path ->
                    path == cleanPath ||
                        path == rawId ||
                        path == track.id ||
                        (downloadedPath != null && path == downloadedPath) ||
                        (cleanPath.isNotBlank() && path.endsWith(cleanPath))
                }
                if (matched) {
                    count++
                }
            }
        }

        val cleanTrackId = (track.realId?.ifBlank { null } ?: track.id).removePrefix("local:").substringBefore(":")
        val rawTrackId = track.id.removePrefix("local:").substringBefore(":")

        for (ids in userPlaylistsTrackIds.values) {
            if (ids.contains(cleanTrackId) || ids.contains(rawTrackId) || ids.contains(track.id)) {
                count++
            }
        }
        return count
    }

    /**
     * 💾 Скачать весь плейлист из Яндекс Музыки в локальный оффлайн-плейлист
     */
    fun downloadYandexPlaylistToLocal(playlist: PlaylistInfo) {
        if (activeDownloadJob?.isActive == true) {
            onStatusMessage("⚠️ Уже выполняется скачивание другого плейлиста (${activeDownloadProgress?.playlistTitle})")
            return
        }

        val playlistKey = playlist.kind?.toString() ?: playlist.playlistUuid ?: playlist.title

        activeDownloadProgress = PlaylistDownloadProgress(
            playlistId = playlistKey,
            playlistTitle = playlist.title,
            downloadedCount = 0,
            totalCount = 0,
            currentTrackTitle = "Получение списка треков...",
            skippedCount = 0,
            isIndeterminate = true
        )

        activeDownloadJob = scope.launch(Dispatchers.Main + coroutineExceptionHandler) {
            var downloadedCount = 0
            var localSubstitutedCount = 0
            var skippedCount = 0
            try {
                onStatusMessage("⏳ Подготовка скачивания плейлиста '${playlist.title}'...")
                var localPl = localPlaylists.firstOrNull { it.title.equals(playlist.title, ignoreCase = true) }
                if (localPl == null) {
                    localPl = createLocalPlaylist(playlist.title, playlist.description ?: "")
                }

                val rawTrackIds = try {
                    val uuid = playlist.playlistUuid
                    if (!uuid.isNullOrBlank()) {
                        repository.getPlaylistTrackIdsByUuid(uuid)
                    } else {
                        val kind = playlist.kind ?: 0L
                        repository.getPlaylistTrackIds(playlist.uid, kind)
                    }
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    onStatusMessage("❌ Ошибка получения треков плейлиста: ${e.message}")
                    return@launch
                }

                // Дедуплицируем треки по базовому ID, исключая повторы
                val cleanTrackIdList = mutableListOf<String>()
                val seenTrackIds = mutableSetOf<String>()
                for (raw in rawTrackIds) {
                    val trimmed = raw.trim()
                    if (trimmed.isBlank()) continue
                    val baseId = trimmed.substringBefore(":")
                    if (seenTrackIds.add(baseId)) {
                        cleanTrackIdList.add(trimmed)
                    }
                }

                if (cleanTrackIdList.isEmpty()) {
                    onStatusMessage("ℹ️ В плейлисте нет треков")
                    return@launch
                }

                val totalTracks = cleanTrackIdList.size
                activeDownloadProgress = activeDownloadProgress?.copy(
                    totalCount = totalTracks,
                    isIndeterminate = false,
                    currentTrackTitle = ""
                )
                onStatusMessage("📥 Скачивание плейлиста: 0/$totalTracks")

                val existingPaths = localPl.trackPaths.toMutableSet()

                // Скачивание порциями строго до 10 треков за раз
                for (chunk in cleanTrackIdList.chunked(10)) {
                    ensureActive()
                    try {
                        val detailsResp = repository.getTracksDetails(chunk)
                        val fullTracks = detailsResp.result
                        val fullTracksMap = fullTracks.associateBy { it.id.substringBefore(":") }

                        val localSubPathMap = if (trackSourceOverrideManager != null && fullTracks.isNotEmpty()) {
                            withContext(DispatcherIO) {
                                buildMap {
                                    for (t in fullTracks) {
                                        val subPath = trackSourceOverrideManager.resolveLocalSubstitutionPath(
                                            track = t,
                                            allowIndexLoad = true
                                        )
                                        if (!subPath.isNullOrBlank()) {
                                            put(t.id, subPath)
                                        }
                                    }
                                }
                            }
                        } else emptyMap()

                        val idsNeedingBatchInfo = chunk.filter { rawId ->
                            val baseId = rawId.substringBefore(":")
                            val track = fullTracksMap[baseId] ?: fullTracks.firstOrNull { it.id == rawId }
                            if (track == null || localSubPathMap.containsKey(track.id) || track.id.startsWith("local:")) {
                                false
                            } else {
                                val artist = track.artists.firstOrNull()?.name ?: "Unknown Artist"
                                downloadManager.getDownloadedTrackPath(artist, track.title) == null
                            }
                        }

                        val batchInfoMap = if (idsNeedingBatchInfo.isNotEmpty()) {
                            downloadManager.getBatchTrackDownloadInfo(idsNeedingBatchInfo)
                        } else emptyMap()

                        val chunkPaths = mutableListOf<String>()

                        for (rawId in chunk) {
                            ensureActive()
                            val baseId = rawId.substringBefore(":")
                            val track = fullTracksMap[baseId] ?: fullTracks.firstOrNull { it.id == rawId }

                            if (track == null) {
                                skippedCount++
                                activeDownloadProgress = activeDownloadProgress?.copy(
                                    skippedCount = skippedCount
                                )
                                continue
                            }

                            val artist = track.artists.firstOrNull()?.name ?: "Unknown Artist"
                            val localSubPath = localSubPathMap[track.id]
                            if (localSubPath != null) {
                                activeDownloadProgress = activeDownloadProgress?.copy(
                                    currentTrackTitle = "$artist — ${track.title} (ЛОК)"
                                )
                                if (existingPaths.add(localSubPath)) {
                                    chunkPaths.add(localSubPath)
                                }
                                downloadedCount++
                                localSubstitutedCount++
                                activeDownloadProgress = activeDownloadProgress?.copy(
                                    downloadedCount = downloadedCount,
                                    skippedCount = skippedCount
                                )
                                onStatusMessage("📥 Подготовка: $downloadedCount/$totalTracks ($artist — ${track.title}, ЛОК)")
                                continue
                            }

                            activeDownloadProgress = activeDownloadProgress?.copy(
                                currentTrackTitle = "$artist — ${track.title}"
                            )

                            val batchInfo = batchInfoMap[baseId] ?: batchInfoMap[rawId] ?: batchInfoMap[track.id]
                            val path = downloadManager.ensureTrackFileWithInfo(
                                trackId = track.id,
                                trackTitle = track.title,
                                artistName = artist,
                                batchInfo = batchInfo,
                                albumTitle = track.albums.firstOrNull()?.title,
                                year = track.albums.firstOrNull()?.year?.toString(),
                                coverUri = track.coverUri
                            )

                            if (path != null) {
                                if (existingPaths.add(path)) {
                                    chunkPaths.add(path)
                                }
                                downloadedCount++
                            } else {
                                skippedCount++
                            }

                            activeDownloadProgress = activeDownloadProgress?.copy(
                                downloadedCount = downloadedCount,
                                skippedCount = skippedCount
                            )
                            onStatusMessage("📥 Скачивание: $downloadedCount/$totalTracks ($artist — ${track.title})")
                        }

                        if (chunkPaths.isNotEmpty()) {
                            val idx = localPlaylists.indexOfFirst { it.id == localPl.id }
                            if (idx >= 0) {
                                val cur = localPlaylists[idx]
                                localPlaylists[idx] = cur.copy(
                                    trackPaths = (cur.trackPaths + chunkPaths).distinct(),
                                    updatedAt = currentTimeMillis()
                                )
                            }
                        }
                    } catch (e: Throwable) {
                        if (e is CancellationException) throw e
                        AppLogger.e("PlaylistManager", "Ошибка пачки скачивания: ${e.message}")
                    }
                }

                val localInfo = if (localSubstitutedCount > 0) ", из них $localSubstitutedCount ЛОК" else ""
                val statusText = if (skippedCount > 0) {
                    "✅ Плейлист '${playlist.title}' сохранён ($downloadedCount треков$localInfo, $skippedCount недоступно)"
                } else {
                    "✅ Плейлист '${playlist.title}' полностью сохранён ($downloadedCount треков$localInfo)!"
                }
                onStatusMessage(statusText)
            } catch (e: CancellationException) {
                AppLogger.d("PlaylistManager", "Скачивание плейлиста '${playlist.title}' прервано")
                throw e
            } catch (e: Throwable) {
                onStatusMessage("❌ Ошибка при скачивании плейлиста: ${e.message}")
            } finally {
                withContext(NonCancellable) {
                    val storagePath = getMusicStoragePath()
                    withContext(DispatcherIO) {
                        saveLocalPlaylists(storagePath, localPlaylists.toList())
                        notifyLocalPlaylistsChanged()
                    }
                }
                activeDownloadProgress = null
                activeDownloadJob = null
            }
        }
    }

    /**
     * 💾 Скачать коллекцию треков (альбом или «Мне нравится») напрямую в библиотеку на диске (HQ/LQ)
     */
    fun downloadTracksCollectionToLibrary(
        collectionId: String,
        collectionTitle: String,
        rawTrackIds: List<String>,
        preloadedTracks: List<FullTrackInfo> = emptyList(),
        resolveTrackIdsIfEmpty: (suspend () -> List<String>)? = null
    ) {
        if (activeDownloadJob?.isActive == true) {
            onStatusMessage("⚠️ Уже выполняется скачивание (${activeDownloadProgress?.playlistTitle})")
            return
        }

        activeDownloadProgress = PlaylistDownloadProgress(
            playlistId = collectionId,
            playlistTitle = collectionTitle,
            downloadedCount = 0,
            totalCount = 0,
            currentTrackTitle = "Подготовка треков...",
            skippedCount = 0,
            isIndeterminate = true
        )

        activeDownloadJob = scope.launch(Dispatchers.Main + coroutineExceptionHandler) {
            var downloadedCount = 0
            var actualDownloadedCount = 0
            var localSubstitutedCount = 0
            var skippedCount = 0
            try {
                val preloadedOnlineIds = preloadedTracks.mapNotNull { track ->
                    track.resolvedYandexTrackId() ?: track.id.takeIf { it.isNotBlank() && !isLocalTrackId(it) }
                }
                val initialIds = (rawTrackIds + preloadedOnlineIds).ifEmpty {
                    resolveTrackIdsIfEmpty?.invoke().orEmpty()
                }

                val cleanTrackIdList = mutableListOf<String>()
                val seenBaseIds = mutableSetOf<String>()
                for (raw in initialIds) {
                    val trimmed = raw.trim()
                    if (trimmed.isBlank() || isLocalTrackId(trimmed)) continue
                    val baseId = trimmed.substringBefore(":")
                    if (baseId.isNotBlank() && seenBaseIds.add(baseId)) {
                        cleanTrackIdList.add(trimmed)
                    }
                }

                if (cleanTrackIdList.isEmpty()) {
                    onStatusMessage("ℹ️ Нет онлайн-треков для скачивания")
                    return@launch
                }

                val preloadedMap = buildMap<String, FullTrackInfo> {
                    for (track in preloadedTracks) {
                        val baseId = (track.resolvedYandexTrackId() ?: track.id).substringBefore(":")
                        if (baseId.isNotBlank() && !containsKey(baseId)) {
                            put(baseId, track)
                        }
                    }
                }

                val totalTracks = cleanTrackIdList.size
                activeDownloadProgress = activeDownloadProgress?.copy(
                    totalCount = totalTracks,
                    isIndeterminate = false,
                    currentTrackTitle = ""
                )
                onStatusMessage("📥 Скачивание «$collectionTitle»: 0/$totalTracks")

                for (chunk in cleanTrackIdList.chunked(10)) {
                    ensureActive()
                    try {
                        val missingIds = chunk.filter { rawId ->
                            val baseId = rawId.substringBefore(":")
                            !preloadedMap.containsKey(baseId)
                        }
                        val fetchedTracks = if (missingIds.isNotEmpty()) {
                            repository.getTracksDetails(missingIds).result
                        } else emptyList()
                        val fetchedMap = fetchedTracks.associateBy { it.id.substringBefore(":") }

                        val chunkTracks = chunk.mapNotNull { rawId ->
                            val baseId = rawId.substringBefore(":")
                            preloadedMap[baseId]
                                ?: fetchedMap[baseId]
                                ?: fetchedTracks.firstOrNull { it.id == rawId }
                        }

                        val localSubPathMap = if (trackSourceOverrideManager != null && chunkTracks.isNotEmpty()) {
                            withContext(DispatcherIO) {
                                buildMap {
                                    for (t in chunkTracks) {
                                        val subPath = trackSourceOverrideManager.resolveLocalSubstitutionPath(
                                            track = t,
                                            allowIndexLoad = true
                                        )
                                        if (!subPath.isNullOrBlank()) {
                                            put(t.id, subPath)
                                        }
                                    }
                                }
                            }
                        } else emptyMap()

                        val idsNeedingBatchInfo = chunk.filter { rawId ->
                            val baseId = rawId.substringBefore(":")
                            val track = preloadedMap[baseId]
                                ?: fetchedMap[baseId]
                                ?: fetchedTracks.firstOrNull { it.id == rawId }
                            if (track == null || localSubPathMap.containsKey(track.id) || track.id.startsWith("local:")) {
                                false
                            } else {
                                val artist = track.artists.firstOrNull()?.name ?: "Unknown Artist"
                                downloadManager.getDownloadedTrackPath(artist, track.title) == null
                            }
                        }

                        val batchInfoMap = if (idsNeedingBatchInfo.isNotEmpty()) {
                            downloadManager.getBatchTrackDownloadInfo(idsNeedingBatchInfo)
                        } else emptyMap()

                        for (rawId in chunk) {
                            ensureActive()
                            val baseId = rawId.substringBefore(":")
                            val track = preloadedMap[baseId]
                                ?: fetchedMap[baseId]
                                ?: fetchedTracks.firstOrNull { it.id == rawId }

                            if (track == null) {
                                skippedCount++
                                activeDownloadProgress = activeDownloadProgress?.copy(
                                    skippedCount = skippedCount
                                )
                                continue
                            }

                            val artist = track.artists.firstOrNull()?.name ?: "Unknown Artist"
                            if (localSubPathMap.containsKey(track.id)) {
                                activeDownloadProgress = activeDownloadProgress?.copy(
                                    currentTrackTitle = "$artist — ${track.title} (ЛОК)"
                                )
                                downloadedCount++
                                localSubstitutedCount++
                                activeDownloadProgress = activeDownloadProgress?.copy(
                                    downloadedCount = downloadedCount,
                                    skippedCount = skippedCount
                                )
                                onStatusMessage("📥 Проверка: $downloadedCount/$totalTracks ($artist — ${track.title}, ЛОК)")
                                continue
                            }

                            activeDownloadProgress = activeDownloadProgress?.copy(
                                currentTrackTitle = "$artist — ${track.title}"
                            )

                            val batchInfo = batchInfoMap[baseId] ?: batchInfoMap[rawId] ?: batchInfoMap[track.id]
                            val path = downloadManager.ensureTrackFileWithInfo(
                                trackId = track.id,
                                trackTitle = track.title,
                                artistName = artist,
                                batchInfo = batchInfo,
                                albumTitle = track.albums.firstOrNull()?.title,
                                year = track.albums.firstOrNull()?.year?.toString(),
                                coverUri = track.effectiveCoverUri
                            )

                            if (path != null) {
                                downloadedCount++
                                actualDownloadedCount++
                            } else {
                                skippedCount++
                            }

                            activeDownloadProgress = activeDownloadProgress?.copy(
                                downloadedCount = downloadedCount,
                                skippedCount = skippedCount
                            )
                            onStatusMessage("📥 Скачивание: $downloadedCount/$totalTracks ($artist — ${track.title})")
                        }
                    } catch (e: Throwable) {
                        if (e is CancellationException) throw e
                        AppLogger.e("PlaylistManager", "Ошибка пачки скачивания коллекции '$collectionTitle': ${e.message}")
                    }
                }

                val statusText = when {
                    actualDownloadedCount == 0 && localSubstitutedCount > 0 && skippedCount == 0 ->
                        "ℹ️ «$collectionTitle»: все треки уже есть в локальных папках (ЛОК: $localSubstitutedCount)"
                    localSubstitutedCount > 0 && skippedCount > 0 ->
                        "✅ «$collectionTitle»: скачано $actualDownloadedCount, ЛОК пропущено $localSubstitutedCount, недоступно $skippedCount"
                    localSubstitutedCount > 0 ->
                        "✅ «$collectionTitle»: скачано $actualDownloadedCount, ЛОК пропущено $localSubstitutedCount"
                    skippedCount > 0 ->
                        "✅ «$collectionTitle»: скачано $downloadedCount, пропущено $skippedCount"
                    else ->
                        "✅ «$collectionTitle»: все $downloadedCount треков скачаны!"
                }
                onStatusMessage(statusText)
            } catch (e: CancellationException) {
                AppLogger.d("PlaylistManager", "Скачивание «$collectionTitle» прервано")
                throw e
            } catch (e: Throwable) {
                onStatusMessage("❌ Ошибка скачивания «$collectionTitle»: ${e.message}")
            } finally {
                activeDownloadProgress = null
                activeDownloadJob = null
            }
        }
    }

    /**
     * 📋 Экспорт локального плейлиста в файл .m3u8
     */
    fun exportLocalPlaylist(playlistId: String): String {
        val playlist = localPlaylists.firstOrNull { it.id == playlistId } ?: return ""
        val tracks = getTracksFromLocalPaths(playlist.trackPaths)
        val storagePath = getMusicStoragePath()
        val path = exportPlaylistToM3u8(storagePath, playlist, tracks)
        if (path.isNotEmpty()) {
            onStatusMessage("✅ Экспортирован в M3U8: ${playlist.title}")
        }
        return path
    }

    private fun normalizeLocalPathKey(path: String): String =
        path.trim().removePrefix("local:").removePrefix("file://").removePrefix("file:").replace('\\', '/')

    fun loadLocalLikedPathsFromDisk() {
        val storagePath = getMusicStoragePath()
        if (storagePath.isBlank()) return
        launchSafe {
            val loaded = withContext(DispatcherIO) { loadLocalLikedPaths(storagePath) }
            localLikedPaths.clear()
            localLikedPaths.addAll(loaded)
            notifyPlaylistsChanged()
        }
    }

    fun isLocalTrackLiked(pathOrId: String?): Boolean {
        if (pathOrId.isNullOrBlank() || localLikedPaths.isEmpty()) return false
        val norm = normalizeLocalPathKey(pathOrId)
        if (norm.isBlank()) return false
        if (localLikedPaths.contains(norm)) return true
        val targetName = norm.substringAfterLast('/').lowercase()
        if (targetName.isBlank()) return false
        ensureLocalLikedBasenameCache()
        if (!localLikedBasenameCache.contains(targetName)) return false
        val resolvedNorm = normalizeLocalPathKey(resolveLocalPath(norm))
        return resolvedNorm.isNotBlank() && localLikedPaths.contains(resolvedNorm)
    }

    fun setLocalTrackLiked(pathOrId: String, liked: Boolean) {
        val norm = normalizeLocalPathKey(pathOrId)
        if (norm.isBlank()) return
        val resolvedNorm = normalizeLocalPathKey(resolveLocalPath(norm))
        val target = resolvedNorm.ifBlank { norm }
        val existing = localLikedPaths.filterNot {
            it == norm || (resolvedNorm.isNotBlank() && it == resolvedNorm)
        }
        localLikedPaths.clear()
        if (liked) {
            localLikedPaths.add(target)
        }
        localLikedPaths.addAll(existing)
        notifyPlaylistsChanged()
        val storagePath = getMusicStoragePath()
        if (storagePath.isNotBlank()) {
            val snapshot = localLikedPaths.toList()
            scope.launch(DispatcherIO) {
                saveLocalLikedPaths(storagePath, snapshot)
            }
        }
    }

    fun removeLocalLikeForDeletedFile(pathOrId: String) {
        val norm = normalizeLocalPathKey(pathOrId)
        if (norm.isBlank()) return
        val resolvedNorm = normalizeLocalPathKey(resolveLocalPath(norm))
        val targetName = norm.substringAfterLast('/').lowercase()
        val removed = localLikedPaths.removeAll { existing ->
            existing == norm ||
                (resolvedNorm.isNotBlank() && existing == resolvedNorm) ||
                (targetName.isNotBlank() && existing.substringAfterLast('/').lowercase() == targetName)
        }
        if (removed) {
            notifyPlaylistsChanged()
            val storagePath = getMusicStoragePath()
            if (storagePath.isNotBlank()) {
                val snapshot = localLikedPaths.toList()
                scope.launch(DispatcherIO) {
                    saveLocalLikedPaths(storagePath, snapshot)
                }
            }
        }
    }

    private fun persistDislikesCache() {
        val storagePath = getMusicStoragePath()
        if (storagePath.isBlank()) return
        val snapshot = dislikedTrackIds.map { it.removePrefix("local:").substringBefore(":") }
            .filter { it.isNotBlank() }
            .distinct()
        scope.launch(DispatcherIO) {
            saveDislikedTrackIdsCache(storagePath, snapshot)
        }
    }

    fun loadDislikedTrackIdsFromCache() {
        val storagePath = getMusicStoragePath()
        if (storagePath.isBlank()) return
        launchSafe {
            val cached = withContext(DispatcherIO) { loadDislikedTrackIdsCache(storagePath) }
            if (cached.isNotEmpty()) {
                dislikedTrackIds.addAll(cached)
            }
        }
    }

    fun syncDislikedTrackIds() {
        val storagePath = getMusicStoragePath()
        if (getAccessToken().isBlank()) {
            loadDislikedTrackIdsFromCache()
            return
        }
        launchSafe {
            try {
                if (storagePath.isNotBlank() && dislikedTrackIds.isEmpty()) {
                    val cached = withContext(DispatcherIO) { loadDislikedTrackIdsCache(storagePath) }
                    if (cached.isNotEmpty()) dislikedTrackIds.addAll(cached)
                }
                val ids = withContext(DispatcherIO) { repository.getDislikedTrackIds() }
                if (ids.isNotEmpty()) {
                    dislikedTrackIds.clear()
                    dislikedTrackIds.addAll(ids.map { it.removePrefix("local:").substringBefore(":") })
                    if (storagePath.isNotBlank()) {
                        withContext(DispatcherIO) {
                            saveDislikedTrackIdsCache(storagePath, dislikedTrackIds.toList())
                        }
                    }
                    println("PlaylistManager: Синхронизировано ${dislikedTrackIds.size} дизлайкнутых треков")
                }
            } catch (e: Throwable) {
                println("PlaylistManager: Ошибка синхронизации дизлайков: ${e.message}")
            }
        }
    }

    /** Проверяет, лайкнут ли трек (с учетом нормализации ID и суффиксов альбомов) */
    fun isTrackLiked(trackId: String?): Boolean {
        if (trackId.isNullOrBlank()) return false
        val stripped = trackId.trim().removePrefix("local:").trim()
        if (isLocalTrackId(stripped)) return isLocalTrackLiked(trackId)
        if (likedTrackIds.isEmpty()) return false
        val clean = stripped.substringBefore(":")
        if (likedTrackIds.contains(clean) || likedTrackIds.contains(trackId)) return true
        ensureLikedCleanCache()
        return likedCleanCache.contains(clean)
    }

    /** Проверяет, дизлайкнут ли трек (с учетом нормализации ID и суффиксов альбомов) */
    fun isTrackDisliked(trackId: String?): Boolean {
        if (trackId.isNullOrBlank() || dislikedTrackIds.isEmpty()) return false
        val stripped = trackId.trim().removePrefix("local:").trim()
        if (isLocalTrackId(stripped)) return false
        val clean = stripped.substringBefore(":")
        if (dislikedTrackIds.contains(clean) || dislikedTrackIds.contains(trackId)) return true
        ensureDislikedCleanCache()
        return dislikedCleanCache.contains(clean)
    }

    /**
     * ❤️ Загрузить и обновить список всех лайкнутых треков пользователя в фоне
     */
    fun syncLikedTrackIds() {
        if (getAccessToken().isBlank()) return
        launchSafe {
            try {
                val ids = withContext(DispatcherIO) {
                    val uuid = repository.getLikesPlaylistUuid()
                    repository.getPlaylistTrackIdsByUuid(uuid)
                }
                likedTrackIds.clear()
                likedTrackIds.addAll(ids.map { it.removePrefix("local:").substringBefore(":") })
                println("PlaylistManager: Синхронизировано ${likedTrackIds.size} лайкнутых треков")
            } catch (e: Throwable) {
                println("PlaylistManager: Ошибка синхронизации лайкнутых треков: ${e.message}")
            }
        }
    }

    fun setYandexTrackLiked(
        trackId: String,
        albumId: Long? = null,
        liked: Boolean,
        onServerResult: ((Boolean) -> Unit)? = null
    ) {
        val cleanTrackId = trackId.removePrefix("local:").substringBefore(":")
        if (cleanTrackId.isBlank() || isLocalTrackId(cleanTrackId)) {
            onServerResult?.invoke(false)
            return
        }
        val parsedAlbumId = trackId.removePrefix("local:").substringAfter(":", "").toLongOrNull()
        val finalAlbumId = albumId ?: parsedAlbumId
        val trackKey = if (finalAlbumId != null && finalAlbumId > 0) "$cleanTrackId:$finalAlbumId" else cleanTrackId

        val wasLiked = isTrackLiked(cleanTrackId)
        val wasDisliked = isTrackDisliked(cleanTrackId)

        if (liked) {
            likedTrackIds.add(cleanTrackId)
            if (wasDisliked) {
                val legacyDislikes = dislikedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
                dislikedTrackIds.removeAll(legacyDislikes)
                persistDislikesCache()
            }
        } else {
            val legacy = likedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
            likedTrackIds.removeAll(legacy)
        }

        if (getAccessToken().isBlank()) {
            onServerResult?.invoke(true)
            return
        }

        launchSafe {
            val success = if (liked) {
                if (wasDisliked) repository.undislikeTrack(trackKey)
                repository.likeTrack(trackKey)
            } else {
                repository.unlikeTrack(trackKey)
            }
            if (!success) {
                if (wasLiked) likedTrackIds.add(cleanTrackId) else likedTrackIds.remove(cleanTrackId)
                if (wasDisliked) {
                    dislikedTrackIds.add(cleanTrackId)
                    persistDislikesCache()
                }
                onLikeSyncRollback?.invoke(cleanTrackId, wasLiked)
                println("PlaylistManager: ❌ Ошибка синхронизации лайка на сервере для $trackKey, состояние откатано")
            } else {
                println("PlaylistManager: ✅ Статус лайка ($liked) для $trackKey успешно обновлен на сервере")
            }
            onServerResult?.invoke(success)
        }
    }

    fun setYandexTrackDisliked(
        trackId: String,
        albumId: Long? = null,
        disliked: Boolean,
        alsoUnlike: Boolean = true,
        onServerResult: ((Boolean) -> Unit)? = null
    ) {
        val cleanTrackId = trackId.removePrefix("local:").substringBefore(":")
        if (cleanTrackId.isBlank() || isLocalTrackId(cleanTrackId)) {
            onServerResult?.invoke(false)
            return
        }
        val parsedAlbumId = trackId.removePrefix("local:").substringAfter(":", "").toLongOrNull()
        val finalAlbumId = albumId ?: parsedAlbumId
        val trackKey = if (finalAlbumId != null && finalAlbumId > 0) "$cleanTrackId:$finalAlbumId" else cleanTrackId

        val wasDisliked = isTrackDisliked(cleanTrackId)
        val wasLiked = isTrackLiked(cleanTrackId)

        if (disliked) {
            dislikedTrackIds.add(cleanTrackId)
            if (wasLiked && alsoUnlike) {
                val legacyLikes = likedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
                likedTrackIds.removeAll(legacyLikes)
            }
        } else {
            val legacy = dislikedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
            dislikedTrackIds.removeAll(legacy)
        }
        persistDislikesCache()

        if (getAccessToken().isBlank()) {
            onServerResult?.invoke(true)
            return
        }

        launchSafe {
            val success = if (disliked) {
                if (wasLiked && alsoUnlike) repository.unlikeTrack(trackKey)
                repository.dislikeTrack(trackKey)
            } else {
                repository.undislikeTrack(trackKey)
            }
            if (!success) {
                if (wasDisliked) dislikedTrackIds.add(cleanTrackId) else dislikedTrackIds.remove(cleanTrackId)
                if (wasLiked && alsoUnlike) {
                    likedTrackIds.add(cleanTrackId)
                    onLikeSyncRollback?.invoke(cleanTrackId, true)
                }
                persistDislikesCache()
                println("PlaylistManager: ❌ Ошибка синхронизации дизлайка на сервере для $trackKey, состояние откатано")
            } else {
                println("PlaylistManager: ✅ Статус дизлайка ($disliked) для $trackKey успешно обновлен на сервере")
            }
            onServerResult?.invoke(success)
        }
    }

    /**
     * Переключить лайк для трека (оптимистичное обновление + запрос на сервер)
     */
    fun toggleLike(trackId: String, albumId: Long? = null) {
        if (isLocalTrackId(trackId)) {
            setLocalTrackLiked(trackId, !isLocalTrackLiked(trackId))
            return
        }
        val cleanTrackId = trackId.removePrefix("local:").substringBefore(":")
        val parsedAlbumId = trackId.removePrefix("local:").substringAfter(":", "").toLongOrNull()
        val finalAlbumId = albumId ?: parsedAlbumId
        val trackKey = if (finalAlbumId != null && finalAlbumId > 0) "$cleanTrackId:$finalAlbumId" else cleanTrackId

        val wasLiked = isTrackLiked(trackId)
        val wasDisliked = isTrackDisliked(trackId)

        if (wasLiked) {
            likedTrackIds.remove(cleanTrackId)
            likedTrackIds.remove(trackId)
            val legacy = likedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
            likedTrackIds.removeAll(legacy)
            println("PlaylistManager: Трек $cleanTrackId удален из лайков (локально)")
        } else {
            likedTrackIds.add(cleanTrackId)
            println("PlaylistManager: Трек $cleanTrackId добавлен в лайки (локально)")
            if (wasDisliked) {
                dislikedTrackIds.remove(cleanTrackId)
                dislikedTrackIds.remove(trackId)
                val legacyDislikes = dislikedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
                dislikedTrackIds.removeAll(legacyDislikes)
                persistDislikesCache()
                println("PlaylistManager: Трек $cleanTrackId удален из дизлайков из-за лайка")
            }
        }

        if (isLocalTrackId(trackId) || getAccessToken().isBlank()) return

        launchSafe {
            if (wasLiked) {
                val success = repository.unlikeTrack(trackKey)
                if (!success) {
                    likedTrackIds.add(cleanTrackId)
                    onLikeSyncRollback?.invoke(cleanTrackId, true)
                    println("PlaylistManager: ❌ Ошибка изменения статуса лайка на сервере для $trackKey, состояние откатано")
                } else {
                    println("PlaylistManager: ✅ Статус лайка для $trackKey успешно обновлен на сервере")
                }
            } else {
                if (wasDisliked) {
                    repository.undislikeTrack(trackKey)
                }
                val success = repository.likeTrack(trackKey)
                if (!success) {
                    likedTrackIds.remove(cleanTrackId)
                    likedTrackIds.remove(trackId)
                    val legacy = likedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
                    likedTrackIds.removeAll(legacy)
                    if (wasDisliked) {
                        dislikedTrackIds.add(cleanTrackId)
                        persistDislikesCache()
                    }
                    onLikeSyncRollback?.invoke(cleanTrackId, false)
                    println("PlaylistManager: ❌ Ошибка изменения статуса лайка на сервере для $trackKey, состояние откатано")
                } else {
                    println("PlaylistManager: ✅ Статус лайка для $trackKey успешно обновлен на сервере")
                }
            }
        }
    }

    /**
     * Переключить дизлайк для трека (оптимистичное обновление + запрос на сервер)
     */
    fun toggleDislike(trackId: String, albumId: Long? = null, onDisliked: (() -> Unit)? = null) {
        val cleanTrackId = trackId.removePrefix("local:").substringBefore(":")
        val parsedAlbumId = trackId.removePrefix("local:").substringAfter(":", "").toLongOrNull()
        val finalAlbumId = albumId ?: parsedAlbumId
        val trackKey = if (finalAlbumId != null && finalAlbumId > 0) "$cleanTrackId:$finalAlbumId" else cleanTrackId

        val wasDisliked = isTrackDisliked(trackId)
        val wasLiked = isTrackLiked(trackId)

        if (wasDisliked) {
            dislikedTrackIds.remove(cleanTrackId)
            dislikedTrackIds.remove(trackId)
            val legacy = dislikedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
            dislikedTrackIds.removeAll(legacy)
            println("PlaylistManager: Трек $cleanTrackId удален из дизлайков (локально)")
        } else {
            dislikedTrackIds.add(cleanTrackId)
            println("PlaylistManager: Трек $cleanTrackId добавлен в дизлайки (локально)")
            if (wasLiked) {
                likedTrackIds.remove(cleanTrackId)
                likedTrackIds.remove(trackId)
                val legacyLikes = likedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
                likedTrackIds.removeAll(legacyLikes)
                println("PlaylistManager: Трек $cleanTrackId удален из лайков из-за дизлайка")
            }
        }
        persistDislikesCache()

        if (!isLocalTrackId(trackId) && getAccessToken().isNotBlank()) {
            launchSafe {
                if (wasDisliked) {
                    val success = repository.undislikeTrack(trackKey)
                    if (!success) {
                        dislikedTrackIds.add(cleanTrackId)
                        persistDislikesCache()
                        println("PlaylistManager: ❌ Ошибка снятия дизлайка на сервере для $trackKey, состояние откатано")
                    } else {
                        println("PlaylistManager: ✅ Статус дизлайка для $trackKey успешно обновлен на сервере (снят)")
                    }
                } else {
                    if (wasLiked) {
                        repository.unlikeTrack(trackKey)
                    }
                    val success = repository.dislikeTrack(trackKey)
                    if (!success) {
                        dislikedTrackIds.remove(cleanTrackId)
                        dislikedTrackIds.remove(trackId)
                        val legacy = dislikedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
                        dislikedTrackIds.removeAll(legacy)
                        if (wasLiked) {
                            likedTrackIds.add(cleanTrackId)
                            onLikeSyncRollback?.invoke(cleanTrackId, true)
                        }
                        persistDislikesCache()
                        println("PlaylistManager: ❌ Ошибка добавления дизлайка на сервере для $trackKey, состояние откатано")
                    } else {
                        println("PlaylistManager: ✅ Дизлайк для $trackKey успешно отправлен на сервер")
                    }
                }
            }
        }

        if (!wasDisliked) {
            onDisliked?.invoke()
        }
    }

    /**
     * Всегда поставить дизлайк треку (если еще не стоит) и вызвать onDisliked (например, переключение на следующий)
     */
    fun dislikeTrack(trackId: String, albumId: Long? = null, onDisliked: (() -> Unit)? = null) {
        val cleanTrackId = trackId.removePrefix("local:").substringBefore(":")
        val finalAlbumId = albumId ?: trackId.removePrefix("local:").substringAfter(":", "").toLongOrNull()
        val trackKey = if (finalAlbumId != null && finalAlbumId > 0) "$cleanTrackId:$finalAlbumId" else cleanTrackId

        val wasDisliked = isTrackDisliked(trackId)
        val wasLiked = isTrackLiked(trackId)

        if (!wasDisliked) {
            dislikedTrackIds.add(cleanTrackId)
            println("PlaylistManager: Трек $cleanTrackId добавлен в дизлайки")
            if (wasLiked) {
                likedTrackIds.remove(cleanTrackId)
                likedTrackIds.remove(trackId)
                val legacyLikes = likedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
                likedTrackIds.removeAll(legacyLikes)
            }
            persistDislikesCache()

            if (!isLocalTrackId(trackId) && getAccessToken().isNotBlank()) {
                launchSafe {
                    if (wasLiked) {
                        repository.unlikeTrack(trackKey)
                    }
                    val success = repository.dislikeTrack(trackKey)
                    if (!success) {
                        dislikedTrackIds.remove(cleanTrackId)
                        dislikedTrackIds.remove(trackId)
                        val legacy = dislikedTrackIds.filter { it.removePrefix("local:").substringBefore(":") == cleanTrackId }
                        dislikedTrackIds.removeAll(legacy)
                        if (wasLiked) {
                            likedTrackIds.add(cleanTrackId)
                            onLikeSyncRollback?.invoke(cleanTrackId, true)
                        }
                        persistDislikesCache()
                        println("PlaylistManager: ❌ Ошибка добавления дизлайка на сервере для $trackKey, состояние откатано")
                    } else {
                        println("PlaylistManager: ✅ Дизлайк для $trackKey успешно отправлен на сервер")
                    }
                }
            }
        }

        onDisliked?.invoke()
    }
}
