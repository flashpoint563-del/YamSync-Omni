package io.github.audiz.download

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.audiz.DispatcherIO
import io.github.audiz.StreamedAudioBuffer
import io.github.audiz.api.MusicRepository
import io.github.audiz.clearDownloadsWithConfirmation
import io.github.audiz.clearPlaylistsCache
import io.github.audiz.copyFileToDirectPath
import io.github.audiz.copyFileToFolder
import io.github.audiz.createStreamedAudioBuffer
import io.github.audiz.confirmExternalAudioDeletion
import io.github.audiz.deleteTrackFile
import io.github.audiz.loadAppConfig
import io.github.audiz.localFileExists
import io.github.audiz.resolveLocalPath
import io.github.audiz.unregisterYandexTrackFile
import io.github.audiz.player.LocalTrackResolver
import io.github.audiz.saveAppConfig
import io.github.audiz.models.BatchTrackDownloadInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.effectiveCoverUri
import io.github.audiz.models.isLocalTrackId
import io.github.audiz.registerYandexTrackFile
import io.github.audiz.trackFileExists
import io.github.audiz.ui.CoverImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 💾 Менеджер скачивания и управления аудиофайлами на диске.
 * Инкапсулирует:
 * - Скачивание трека по клику (с выбором качества HQ/LQ).
 * - Удаление трека с диска и очистку хранилища.
 * - Режим «Сохранение лайков» (автоматическое скачивание новых лайкнутых треков).
 * - Проверку наличия трека на диске во всех подпапках качества.
 * - Версионирование локальной библиотеки (downloadVersion) для реактивного обновления карточек UI.
 */
class DownloadManager(
    private val scope: CoroutineScope,
    private val repository: MusicRepository,
    val localTrackResolver: LocalTrackResolver,
    private val getSelectedQuality: () -> String,
    private val getPlayingTrackId: () -> String?,
    private val getPlayingTrackTitle: () -> String,
    private val getPlayingArtistName: () -> String,
    private val getPlayingFilePath: () -> String?,
    private val onUpdatePlayingFilePath: (String) -> Unit = {},
    private val onStopPlayback: () -> Unit = {},
    private val onTrackDeleted: ((trackId: String, wasPlaying: Boolean) -> Unit)? = null,
    private val onAllTracksCleared: (() -> Unit)? = null,
    private val onError: (String) -> Unit = {},
    private val onStatusMessage: (String) -> Unit = {},
    private val findTrackInfo: ((String) -> FullTrackInfo?)? = null,
    private val getPlayingTrackCoverUrl: (() -> String?)? = null,
    private val onStorageStatusMessage: (String) -> Unit = onStatusMessage,
    private val getFallbackTrackInfo: (() -> FullTrackInfo?)? = null,
    private val getLivePlaybackPositionMs: (() -> Long)? = null,
    private val onTrackDeletedWithContext: ((trackId: String, deletedPath: String?, wasPlaying: Boolean, resumePosMs: Long) -> Unit)? = null
) {
    /**
     * Вторичный конструктор для 100% обратной совместимости.
     */
    constructor(
        scope: CoroutineScope,
        repository: MusicRepository,
        getMusicStoragePath: () -> String,
        getSelectedQuality: () -> String,
        getPlayingTrackId: () -> String?,
        getPlayingTrackTitle: () -> String,
        getPlayingArtistName: () -> String,
        getPlayingFilePath: () -> String?,
        onUpdatePlayingFilePath: (String) -> Unit = {},
        onStopPlayback: () -> Unit = {},
        onTrackDeleted: ((trackId: String, wasPlaying: Boolean) -> Unit)? = null,
        onAllTracksCleared: (() -> Unit)? = null,
        onError: (String) -> Unit = {},
        onStatusMessage: (String) -> Unit = {},
        findTrackInfo: ((String) -> FullTrackInfo?)? = null,
        getPlayingTrackCoverUrl: (() -> String?)? = null
    ) : this(
        scope = scope,
        repository = repository,
        localTrackResolver = LocalTrackResolver(getMusicStoragePath),
        getSelectedQuality = getSelectedQuality,
        getPlayingTrackId = getPlayingTrackId,
        getPlayingTrackTitle = getPlayingTrackTitle,
        getPlayingArtistName = getPlayingArtistName,
        getPlayingFilePath = getPlayingFilePath,
        onUpdatePlayingFilePath = onUpdatePlayingFilePath,
        onStopPlayback = onStopPlayback,
        onTrackDeleted = onTrackDeleted,
        onAllTracksCleared = onAllTracksCleared,
        onError = onError,
        onStatusMessage = onStatusMessage,
        findTrackInfo = findTrackInfo,
        getPlayingTrackCoverUrl = getPlayingTrackCoverUrl
    )

    private val getMusicStoragePath: () -> String get() = localTrackResolver.getMusicStoragePath
    var downloadingTrackId by mutableStateOf<String?>(null)
        private set

    var isTrackDownloading by mutableStateOf(false)
        private set

    var downloadVersion by mutableStateOf(0)
        private set

    var isRecordToDiskActive by mutableStateOf(
        loadAppConfig(io.github.audiz.AppConfigKeys.SAVE_LIKES_TO_DISK)?.toBooleanStrictOrNull() ?: false
    )
        private set

    private data class PendingDownloadRequest(
        val trackId: String,
        val trackTitle: String,
        val artistName: String,
        val albumTitle: String?,
        val year: String?,
        val coverUri: String?
    )

    private val pendingDownloadQueue = ArrayDeque<PendingDownloadRequest>()

    private fun resolveActiveTrackId(): String? = getPlayingTrackId() ?: getFallbackTrackInfo?.invoke()?.id
    private fun resolveActiveTrackTitle(): String = getPlayingTrackTitle().ifBlank { getFallbackTrackInfo?.invoke()?.title ?: "" }
    private fun resolveActiveArtistName(): String = getPlayingArtistName().ifBlank {
        getFallbackTrackInfo?.invoke()?.artists?.joinToString { it.name } ?: ""
    }

    fun incrementDownloadVersion() {
        localTrackResolver.invalidateCache()
        downloadVersion++
    }

    /**
     * Переключить режим автосохранения лайкнутых треков на диск.
     * Применяется только к новым лайкам с этого момента; уже лайкнутые/текущие треки не скачиваются автоматически.
     */
    fun toggleRecordToDisk(active: Boolean = !isRecordToDiskActive) {
        isRecordToDiskActive = active
        saveAppConfig(io.github.audiz.AppConfigKeys.SAVE_LIKES_TO_DISK, active.toString())
        println("DownloadManager: Сохранение лайков установлено в: $active")
    }

    /**
     * Проверяет, сохранен ли текущий воспроизводимый трек в библиотеке на диске
     */
    val isCurrentTrackSavedToDisk: Boolean
        get() {
            val id = resolveActiveTrackId() ?: return false
            if (isLocalTrackId(id)) return true
            @Suppress("UNUSED_VARIABLE")
            val v = downloadVersion // чтение состояния для реактивной рекомпозиции
            return peekTrackDownloaded(resolveActiveArtistName(), resolveActiveTrackTitle())
        }

    /**
     * Проверяет, идет ли скачивание текущего трека в библиотеку прямо сейчас
     */
    val isCurrentTrackSavingToDisk: Boolean
        get() {
            val activeId = resolveActiveTrackId() ?: return false
            val cleanActive = activeId.removePrefix("local:").substringBefore(":")
            val cleanDownloading = downloadingTrackId?.removePrefix("local:")?.substringBefore(":")
            return isTrackDownloading && cleanDownloading != null && cleanDownloading == cleanActive
        }

    /**
     * Скачать текущий трек на диск или удалить его из библиотеки, если уже скачан
     */
    fun toggleCurrentTrackSaveOrDelete() {
        val trackId = resolveActiveTrackId() ?: return
        val title = resolveActiveTrackTitle()
        val artist = resolveActiveArtistName()

        if (isCurrentTrackSavedToDisk) {
            println("DownloadManager: Кнопка сохранения: удаление трека из библиотеки: $artist — $title")
            deleteTrack(trackId, title, artist)
        } else {
            println("DownloadManager: Кнопка сохранения: принудительное скачивание трека: $artist — $title")
            downloadTrack(trackId, title, artist)
        }
    }

    /**
     * 🔥 Скачивание трека по клику (с автоматическим встраиванием обложки и метаданных)
     */
    fun downloadTrack(
        trackId: String,
        trackTitle: String,
        artistName: String,
        albumTitle: String? = null,
        year: String? = null,
        coverUri: String? = null,
        queueIfBusy: Boolean = false
    ) {
        if (isTrackDownloading) {
            if (queueIfBusy) {
                val cleanNew = trackId.removePrefix("local:").substringBefore(":")
                val cleanCur = downloadingTrackId?.removePrefix("local:")?.substringBefore(":")
                if (cleanNew != cleanCur && pendingDownloadQueue.none {
                        it.trackId.removePrefix("local:").substringBefore(":") == cleanNew
                    }
                ) {
                    pendingDownloadQueue.addLast(
                        PendingDownloadRequest(trackId, trackTitle, artistName, albumTitle, year, coverUri)
                    )
                }
            } else if (downloadingTrackId != trackId) {
                onStatusMessage("⏳ Дождитесь завершения текущей загрузки...")
            }
            return
        }
        if (isLocalTrackId(trackId)) {
            onStatusMessage("✅ Файл уже находится на диске: $trackTitle")
            return
        }

        scope.launch {
            isTrackDownloading = true
            downloadingTrackId = trackId
            var streamBuffer: StreamedAudioBuffer? = null
            try {
                val quality = getSelectedQuality()
                val cleanArtist = artistName.trim()
                val cleanTitle = trackTitle.trim()
                val qualityFolder = if (quality == "2") "HQ" else "LQ"
                val storagePath = getMusicStoragePath()
                val basePath = "$storagePath/$qualityFolder"

                var extension = "mp3"
                var fullFileName = ""

                val streamInfo = repository.downloadTrackAudioToSink(
                    trackId = trackId,
                    quality = quality,
                    onStart = { rawType, _, _ ->
                        val rawExtension = rawType.substringBefore("-")
                        extension = if (rawExtension.equals("aac", ignoreCase = true)) "m4a" else rawExtension
                        fullFileName = sanitizeKeepSpaces(
                            if (cleanArtist.isNotEmpty()) "$cleanArtist — $cleanTitle.$extension"
                            else "$cleanTitle.$extension"
                        )
                        if (trackFileExists(basePath, cleanArtist, fullFileName)) {
                            false
                        } else {
                            streamBuffer = withContext(DispatcherIO) { createStreamedAudioBuffer(extension) }
                            true
                        }
                    },
                    onChunk = { bytes, length ->
                        withContext(DispatcherIO) {
                            streamBuffer?.write(bytes, length)
                        }
                    }
                )

                if (streamInfo.abortedByCaller) {
                    println("⏭️ Трек уже существует: $fullFileName")
                    onStatusMessage("✅ Уже скачан: $fullFileName")
                    return@launch
                }

                val activeBuffer = streamBuffer ?: error("Не удалось создать потоковый буфер")
                val tagMeta = resolveTagMetadata(
                    trackId = trackId,
                    albumTitle = albumTitle,
                    year = year,
                    coverUri = coverUri
                )

                val savedPath = withContext(DispatcherIO) {
                    val path = activeBuffer.commitToTrackFile(
                        basePath = basePath,
                        artist = cleanArtist,
                        fileName = fullFileName,
                        extension = extension,
                        title = cleanTitle,
                        album = tagMeta.album,
                        year = tagMeta.year,
                        coverBytes = tagMeta.coverBytes
                    )
                    if (storagePath.isNotBlank()) {
                        registerYandexTrackFile(storagePath, path, trackId)
                    }
                    path
                }
                streamBuffer = null

                println("Saving to: $savedPath (streamed: ${streamInfo.totalBytesWritten} bytes)")
                localTrackResolver.invalidateCache()
                downloadVersion++

                if (getPlayingTrackId() == trackId) {
                    onUpdatePlayingFilePath(savedPath)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: e.toString()
                val userMsg = if (msg.contains("connect", ignoreCase = true) || msg.contains("host", ignoreCase = true) || msg.contains("socket", ignoreCase = true)) {
                    "Не удалось скачать трек: нет подключения к интернету"
                } else {
                    "Ошибка скачивания трека: $msg"
                }
                onError(userMsg)
            } finally {
                streamBuffer?.let { buf -> runCatching { buf.abort() } }
                isTrackDownloading = false
                downloadingTrackId = null
                if (pendingDownloadQueue.isNotEmpty()) {
                    val next = pendingDownloadQueue.removeFirst()
                    downloadTrack(
                        trackId = next.trackId,
                        trackTitle = next.trackTitle,
                        artistName = next.artistName,
                        albumTitle = next.albumTitle,
                        year = next.year,
                        coverUri = next.coverUri,
                        queueIfBusy = false
                    )
                }
            }
        }
    }

    /**
     * 🗑️ Удалить трек с диска
     */
    internal fun getDownloadedCopyPath(
        artist: String,
        title: String,
        linkedPath: String?,
        knownDownloadPath: String? = null
    ): String? {
        val normalizedLink = linkedPath?.let { resolveLocalPath(it).replace('\\', '/') }
        return sequenceOf(knownDownloadPath, getDownloadedTrackPath(artist, title))
            .filterNotNull()
            .firstOrNull { path ->
                localTrackResolver.isPathInMusicStorage(path) && localFileExists(path) &&
                    !resolveLocalPath(path).replace('\\', '/').equals(normalizedLink, ignoreCase = true)
            }
    }

    fun deleteTrack(trackId: String, trackTitle: String, artistName: String, downloadedCopyPath: String? = null) {
        scope.launch {
            try {
                val cleanArtist = artistName.trim()
                val cleanTitle = trackTitle.trim()

                // 1. Локальный путь, если trackId указывает на файл или начинается с "local:"
                val resolvedPath = when {
                    downloadedCopyPath != null -> downloadedCopyPath
                    trackId.startsWith("local:") -> trackId.removePrefix("local:")
                    isLocalTrackId(trackId) -> trackId
                    localFileExists(trackId) -> trackId
                    else -> {
                        localTrackResolver.findLocalTrackFile(
                            trackId = trackId,
                            artist = cleanArtist,
                            title = cleanTitle,
                            selectedQuality = getSelectedQuality()
                        ) ?: localTrackResolver.getDownloadedTrackPath(cleanArtist, cleanTitle)
                    }
                }

                val playingFilePath = getPlayingFilePath()?.removePrefix("local:")
                val localPath = resolvedPath ?: if (
                    (getPlayingTrackId() == trackId || getPlayingTrackId()?.removePrefix("local:") == trackId.removePrefix("local:")) &&
                    playingFilePath != null &&
                    localFileExists(playingFilePath) &&
                    (isLocalTrackId(trackId) || localTrackResolver.isPathInMusicStorage(playingFilePath))
                ) {
                    playingFilePath
                } else null

                // 2. Проверяем, играет ли этот трек сейчас (с нормализацией префикса local: и проверкой localPath / playingFilePath)
                val playingId = getPlayingTrackId()
                val isPlayingCurrent = if (downloadedCopyPath != null) {
                    playingFilePath != null && localPath != null &&
                        resolveLocalPath(playingFilePath) == resolveLocalPath(localPath)
                } else (playingId != null && (
                    playingId == trackId ||
                    playingId.removePrefix("local:") == trackId.removePrefix("local:") ||
                    (localPath != null && (playingId == localPath || playingId.removePrefix("local:") == localPath))
                )) || (playingFilePath != null && (
                    playingFilePath == trackId ||
                    playingFilePath == trackId.removePrefix("local:") ||
                    (localPath != null && playingFilePath == localPath)
                ))

                val resumePosMs = if (isPlayingCurrent) (getLivePlaybackPositionMs?.invoke() ?: 0L) else 0L

                // Если трек сейчас играет, останавливаем его воспроизведение перед удалением файла с диска
                if (isPlayingCurrent) {
                    onStopPlayback()
                }
                val storagePath = getMusicStoragePath()

                // 3. Вызываем удаление файла на диске
                val directDeletion = withContext(DispatcherIO) {
                    deleteTrackFile(
                        basePath = storagePath,
                        artist = cleanArtist,
                        trackTitle = cleanTitle,
                        localFilePath = localPath,
                        exactPath = localPath != null
                    )
                }
                val confirmedDeletion = if (!directDeletion && localPath != null) {
                    confirmExternalAudioDeletion(localPath)
                } else null

                if (directDeletion || confirmedDeletion == true) {
                    if (confirmedDeletion == true && localPath != null) {
                        withContext(DispatcherIO) { unregisterYandexTrackFile(storagePath, localPath) }
                    }
                    LocalTrackResolver.invalidateAllCaches()
                    localTrackResolver.invalidateCache()
                    downloadVersion++
                    onTrackDeleted?.invoke(trackId, isPlayingCurrent)
                    onTrackDeletedWithContext?.invoke(trackId, localPath, isPlayingCurrent, resumePosMs)
                    onStatusMessage("🗑️ Трек удален с диска: $cleanTitle")
                } else if (confirmedDeletion == null) {
                    onError("Не удалось найти или удалить файл на диске: $cleanTitle")
                }
            } catch (e: Exception) {
                onError("Ошибка при удалении трека: ${e.message}")
            }
        }
    }

    /**
     * 🧹 Очистить кеш плейлистов
     */
    fun clearPlaylistsCache() {
        scope.launch {
            try {
                val storagePath = getMusicStoragePath()
                val count = withContext(DispatcherIO) {
                    io.github.audiz.clearPlaylistsCache(storagePath)
                }
                onStorageStatusMessage("✅ Кеш плейлистов очищен ($count файлов удалено)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onStorageStatusMessage("❌ Ошибка очистки кеша: ${e.message}")
            }
        }
    }

    /**
     * 💣 Удалить все скачанные треки с диска
     */
    fun clearAllDownloadedMusic() {
        scope.launch {
            try {
                onStopPlayback()
                val storagePath = getMusicStoragePath()
                val result = withContext(DispatcherIO) {
                    clearDownloadsWithConfirmation(storagePath)
                }
                localTrackResolver.invalidateCache()
                downloadVersion++
                if (result.remaining == 0) onAllTracksCleared?.invoke()
                onStorageStatusMessage(
                    if (result.remaining == 0) "Удалено скачанных треков: ${result.deleted}"
                    else "Удалено: ${result.deleted}. Осталось на диске: ${result.remaining}"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onStorageStatusMessage("❌ Ошибка удаления музыки: ${e.message}")
            }
        }
    }

    fun sanitizeKeepSpaces(input: String): String = LocalTrackResolver.sanitizeKeepSpaces(input)

    /**
     * Проверка, скачан ли трек на диск (в HQ или LQ или в корневую папку)
     */
    fun peekTrackDownloaded(artist: String, title: String): Boolean {
        @Suppress("UNUSED_VARIABLE")
        val version = downloadVersion
        return localTrackResolver.peekDownloadedTrackPath(artist, title) != null
    }

    fun isTrackDownloaded(artistName: String, trackTitle: String): Boolean {
        @Suppress("UNUSED_VARIABLE")
        val version = downloadVersion
        return localTrackResolver.isTrackDownloaded(artistName, trackTitle)
    }

    /**
     * Возвращает абсолютный путь к скачанному треку, если он существует на диске
     */
    fun getDownloadedTrackPath(artistName: String, trackTitle: String): String? {
        return localTrackResolver.getDownloadedTrackPath(artistName, trackTitle)
    }

    /**
     * Гарантирует наличие файла трека на диске (находит существующий или скачивает его с встраиванием тегов)
     */
    suspend fun ensureTrackFile(
        trackId: String,
        trackTitle: String,
        artistName: String,
        albumTitle: String? = null,
        year: String? = null,
        coverUri: String? = null
    ): String? = ensureTrackFileWithInfo(
        trackId = trackId,
        trackTitle = trackTitle,
        artistName = artistName,
        batchInfo = null,
        albumTitle = albumTitle,
        year = year,
        coverUri = coverUri
    )

    /**
     * ⚡ Гарантирует наличие файла трека на диске с возможностью использования уже предзагруженного BatchTrackDownloadInfo
     */
    internal val defaultDownloadQuality: String get() = getSelectedQuality()

    suspend fun ensureTrackFileWithInfo(
        trackId: String,
        trackTitle: String,
        artistName: String,
        batchInfo: BatchTrackDownloadInfo? = null,
        albumTitle: String? = null,
        year: String? = null,
        coverUri: String? = null,
        quality: String = getSelectedQuality()
    ): String? {
        if (trackId.startsWith("local:")) {
            val localPath = trackId.removePrefix("local:")
            if (localFileExists(localPath)) return localPath
        }

        val existing = getDownloadedTrackPath(artistName, trackTitle)
        if (existing != null) return existing

        var streamBuffer: StreamedAudioBuffer? = null
        return try {
            val cleanArtist = artistName.trim()
            val cleanTitle = trackTitle.trim()
            val qualityFolder = if (quality == "2") "HQ" else "LQ"
            val storagePath = getMusicStoragePath()
            val basePath = "$storagePath/$qualityFolder"

            var extension = "mp3"
            var fullFileName = ""

            val onStart: suspend (String, Int?, Long?) -> Boolean = { rawType, _, _ ->
                val rawExtension = rawType.substringBefore("-")
                extension = if (rawExtension.equals("aac", ignoreCase = true)) "m4a" else rawExtension
                fullFileName = sanitizeKeepSpaces(
                    if (cleanArtist.isNotEmpty()) "$cleanArtist — $cleanTitle.$extension"
                    else "$cleanTitle.$extension"
                )
                streamBuffer = withContext(DispatcherIO) { createStreamedAudioBuffer(extension) }
                true
            }
            val onChunk: suspend (ByteArray, Int) -> Unit = { bytes, length ->
                withContext(DispatcherIO) {
                    streamBuffer?.write(bytes, length)
                }
            }

            if (batchInfo != null) {
                repository.downloadTrackAudioFromInfoToSink(
                    info = batchInfo,
                    onStart = onStart,
                    onChunk = onChunk
                )
            } else {
                repository.downloadTrackAudioToSink(
                    trackId = trackId,
                    quality = quality,
                    onStart = onStart,
                    onChunk = onChunk
                )
            }

            val activeBuffer = streamBuffer ?: return null
            val tagMeta = resolveTagMetadata(
                trackId = trackId,
                albumTitle = albumTitle,
                year = year,
                coverUri = coverUri
            )

            val savedPath = withContext(DispatcherIO) {
                val path = activeBuffer.commitToTrackFile(
                    basePath = basePath,
                    artist = cleanArtist,
                    fileName = fullFileName,
                    extension = extension,
                    title = cleanTitle,
                    album = tagMeta.album,
                    year = tagMeta.year,
                    coverBytes = tagMeta.coverBytes
                )
                if (storagePath.isNotBlank() && !isLocalTrackId(trackId)) {
                    registerYandexTrackFile(storagePath, path, trackId)
                }
                path
            }
            streamBuffer = null
            localTrackResolver.invalidateCache()
            downloadVersion++

            if (getPlayingTrackId() == trackId) {
                onUpdatePlayingFilePath(savedPath)
            }
            savedPath
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("DownloadManager: Ошибка при подготовке файла трека: ${e.message}")
            null
        } finally {
            streamBuffer?.let { buf -> runCatching { buf.abort() } }
        }
    }

    /**
     * ⚡ Запрос ссылок аудиопотоков батчем (порциями до 10 треков)
     */
    suspend fun getBatchTrackDownloadInfo(trackIds: List<String>, quality: String = getSelectedQuality()): Map<String, BatchTrackDownloadInfo> {
        return repository.getBatchTrackDownloadInfo(trackIds, quality = quality)
    }

    /**
     * 💾 Сохранить трек в указанную папку
     */
    fun saveTrackToCustomFolder(
        track: FullTrackInfo,
        targetDirectory: String,
        customFileName: String? = null,
        onComplete: ((String?) -> Unit)? = null
    ) {
        scope.launch {
            var streamBuffer: StreamedAudioBuffer? = null
            try {
                val cleanArtist = track.artists.joinToString(", ") { it.name }.trim()
                val cleanTitle = track.title.trim()
                val defaultBaseTitle = if (cleanArtist.isNotEmpty()) "$cleanArtist — $cleanTitle" else cleanTitle
                val chosenBaseTitle = customFileName?.trim()?.ifBlank { null } ?: defaultBaseTitle

                onStatusMessage("⏳ Сохранение '$chosenBaseTitle' в папку...")

                // 1. Проверяем, есть ли трек уже локально на диске
                var localSrcPath: String? = null
                if (track.id.startsWith("local:")) {
                    val p = track.id.removePrefix("local:")
                    if (localFileExists(p)) localSrcPath = p
                }
                if (localSrcPath == null) {
                    val downloaded = getDownloadedTrackPath(cleanArtist, cleanTitle)
                    if (downloaded != null && localFileExists(downloaded)) {
                        localSrcPath = downloaded
                    }
                }
                if (localSrcPath == null) {
                    val currentPlayPath = getPlayingFilePath()?.removePrefix("local:")
                    if (currentPlayPath != null && (getPlayingTrackId() == track.id || getPlayingTrackId() == track.realId) && localFileExists(currentPlayPath)) {
                        localSrcPath = currentPlayPath
                    }
                }

                if (localSrcPath != null) {
                    val ext = localSrcPath.substringAfterLast('.', "mp3")
                    val rawName = if (chosenBaseTitle.endsWith(".$ext", ignoreCase = true)) {
                        chosenBaseTitle
                    } else {
                        "$chosenBaseTitle.$ext"
                    }
                    val fileName = sanitizeKeepSpaces(rawName)
                    val saved = withContext(DispatcherIO) {
                        copyFileToFolder(localSrcPath, targetDirectory, fileName)
                    }
                    if (saved != null) {
                        onStatusMessage("✅ Файл сохранён: $fileName")
                        onComplete?.invoke(saved)
                    } else {
                        onStatusMessage("❌ Ошибка копирования файла")
                        onComplete?.invoke(null)
                    }
                    return@launch
                }

                // 2. Если трека нет на диске — скачиваем аудиопоток из Яндекс Музыки потоково
                val quality = getSelectedQuality()
                var extension = "mp3"
                var fileName = ""

                repository.downloadTrackAudioToSink(
                    trackId = track.id,
                    quality = quality,
                    onStart = { rawType, _, _ ->
                        val rawExtension = rawType.substringBefore("-")
                        extension = if (rawExtension.equals("aac", ignoreCase = true)) "m4a" else rawExtension
                        val rawName = if (chosenBaseTitle.endsWith(".$extension", ignoreCase = true)) {
                            chosenBaseTitle
                        } else {
                            "$chosenBaseTitle.$extension"
                        }
                        fileName = sanitizeKeepSpaces(rawName)
                        streamBuffer = withContext(DispatcherIO) { createStreamedAudioBuffer(extension) }
                        true
                    },
                    onChunk = { bytes, length ->
                        withContext(DispatcherIO) {
                            streamBuffer?.write(bytes, length)
                        }
                    }
                )

                val activeBuffer = streamBuffer ?: error("Не удалось создать потоковый буфер")
                val tagMeta = resolveTagMetadata(
                    trackId = track.id,
                    albumTitle = track.albums.firstOrNull()?.title,
                    year = track.albums.firstOrNull()?.year?.toString(),
                    coverUri = track.coverUri
                )

                val saved = withContext(DispatcherIO) {
                    activeBuffer.commitToFolder(
                        targetDir = targetDirectory,
                        fileName = fileName,
                        extension = extension,
                        title = cleanTitle,
                        artist = cleanArtist,
                        album = tagMeta.album,
                        year = tagMeta.year,
                        coverBytes = tagMeta.coverBytes
                    )
                }
                streamBuffer = null

                if (saved != null) {
                    onStatusMessage("✅ Трек скачан и сохранён: $fileName")
                    onComplete?.invoke(saved)
                } else {
                    onStatusMessage("❌ Ошибка сохранения трека на диск")
                    onComplete?.invoke(null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onStatusMessage("❌ Ошибка: ${e.message ?: e.toString()}")
                onComplete?.invoke(null)
            } finally {
                streamBuffer?.let { buf -> runCatching { buf.abort() } }
            }
        }
    }

    /**
     * 💾 Сохранить трек по конкретному выбранному пути файла (из системного Save As диалога)
     */
    fun saveTrackToFilePath(
        track: FullTrackInfo,
        targetFilePath: String,
        onComplete: ((String?) -> Unit)? = null
    ) {
        scope.launch {
            var streamBuffer: StreamedAudioBuffer? = null
            try {
                val cleanArtist = track.artists.joinToString(", ") { it.name }.trim()
                val cleanTitle = track.title.trim()
                val baseTitle = if (cleanArtist.isNotEmpty()) "$cleanArtist — $cleanTitle" else cleanTitle

                onStatusMessage("⏳ Сохранение '$baseTitle'...")

                // 1. Проверяем, есть ли трек уже локально на диске
                var localSrcPath: String? = null
                if (track.id.startsWith("local:")) {
                    val p = track.id.removePrefix("local:")
                    if (localFileExists(p)) localSrcPath = p
                }
                if (localSrcPath == null) {
                    val downloaded = getDownloadedTrackPath(cleanArtist, cleanTitle)
                    if (downloaded != null && localFileExists(downloaded)) {
                        localSrcPath = downloaded
                    }
                }
                if (localSrcPath == null) {
                    val currentPlayPath = getPlayingFilePath()?.removePrefix("local:")
                    if (currentPlayPath != null && (getPlayingTrackId() == track.id || getPlayingTrackId() == track.realId) && localFileExists(currentPlayPath)) {
                        localSrcPath = currentPlayPath
                    }
                }

                if (localSrcPath != null) {
                    val ext = localSrcPath.substringAfterLast('.', "mp3")
                    val normalizedPath = if (targetFilePath.substringAfterLast('/', "").contains('.')) {
                        targetFilePath
                    } else {
                        "$targetFilePath.$ext"
                    }
                    val saved = withContext(DispatcherIO) {
                        copyFileToDirectPath(localSrcPath, normalizedPath)
                    }
                    if (saved != null) {
                        val fileName = saved.substringAfterLast('/', saved.substringAfterLast('\\', saved))
                        onStatusMessage("✅ Файл сохранён: $fileName")
                        onComplete?.invoke(saved)
                    } else {
                        onStatusMessage("❌ Ошибка копирования файла")
                        onComplete?.invoke(null)
                    }
                    return@launch
                }

                // 2. Если трека нет на диске — скачиваем аудиопоток из Яндекс Музыки потоково
                val quality = getSelectedQuality()
                var extension = "mp3"
                var normalizedPath = targetFilePath

                repository.downloadTrackAudioToSink(
                    trackId = track.id,
                    quality = quality,
                    onStart = { rawType, _, _ ->
                        val rawExtension = rawType.substringBefore("-")
                        extension = if (rawExtension.equals("aac", ignoreCase = true)) "m4a" else rawExtension
                        normalizedPath = if (targetFilePath.substringAfterLast('/', "").contains('.')) {
                            targetFilePath
                        } else {
                            "$targetFilePath.$extension"
                        }
                        streamBuffer = withContext(DispatcherIO) { createStreamedAudioBuffer(extension) }
                        true
                    },
                    onChunk = { bytes, length ->
                        withContext(DispatcherIO) {
                            streamBuffer?.write(bytes, length)
                        }
                    }
                )

                val activeBuffer = streamBuffer ?: error("Не удалось создать потоковый буфер")
                val tagMeta = resolveTagMetadata(
                    trackId = track.id,
                    albumTitle = track.albums.firstOrNull()?.title,
                    year = track.albums.firstOrNull()?.year?.toString(),
                    coverUri = track.coverUri
                )

                val saved = withContext(DispatcherIO) {
                    activeBuffer.commitToDirectPath(
                        destFilePath = normalizedPath,
                        extension = extension,
                        title = cleanTitle,
                        artist = cleanArtist,
                        album = tagMeta.album,
                        year = tagMeta.year,
                        coverBytes = tagMeta.coverBytes
                    )
                }
                streamBuffer = null

                if (saved != null) {
                    val fileName = saved.substringAfterLast('/', saved.substringAfterLast('\\', saved))
                    onStatusMessage("✅ Трек скачан и сохранён: $fileName")
                    onComplete?.invoke(saved)
                } else {
                    onStatusMessage("❌ Ошибка сохранения трека на диск")
                    onComplete?.invoke(null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onStatusMessage("❌ Ошибка: ${e.message ?: e.toString()}")
                onComplete?.invoke(null)
            } finally {
                streamBuffer?.let { buf -> runCatching { buf.abort() } }
            }
        }
    }

    private class ResolvedTagMetadata(
        val album: String?,
        val year: String?,
        val coverBytes: ByteArray?
    )

    private suspend fun resolveTagMetadata(
        trackId: String,
        albumTitle: String? = null,
        year: String? = null,
        coverUri: String? = null
    ): ResolvedTagMetadata {
        val info = findTrackInfo?.invoke(trackId)
        var effectiveCoverUri = coverUri ?: info?.effectiveCoverUri
        var effectiveAlbum = albumTitle ?: info?.albums?.firstOrNull()?.title
        var effectiveYear = year ?: info?.albums?.firstOrNull()?.year?.toString()

        if (effectiveCoverUri == null && getPlayingTrackId() == trackId) {
            effectiveCoverUri = getPlayingTrackCoverUrl?.invoke()
        }

        if (effectiveCoverUri == null && !isLocalTrackId(trackId)) {
            try {
                val details = repository.getTracksDetails(listOf(trackId))
                val fetched = details.result.firstOrNull()
                if (fetched != null) {
                    effectiveCoverUri = fetched.effectiveCoverUri
                    if (effectiveAlbum == null) effectiveAlbum = fetched.albums.firstOrNull()?.title
                    if (effectiveYear == null) effectiveYear = fetched.albums.firstOrNull()?.year?.toString()
                }
            } catch (_: Exception) {}
        }

        val coverBytes = effectiveCoverUri?.let { uri ->
            val url1000 = CoverImageLoader.formatCoverUrl(uri, 1000)
            val url600 = CoverImageLoader.formatCoverUrl(uri, 600)
            (if (url1000 != null) repository.fetchImageBytes(url1000) else null)
                ?: if (url600 != null && url600 != url1000) repository.fetchImageBytes(url600) else null
        }

        return ResolvedTagMetadata(
            album = effectiveAlbum,
            year = effectiveYear,
            coverBytes = coverBytes
        )
    }
}
