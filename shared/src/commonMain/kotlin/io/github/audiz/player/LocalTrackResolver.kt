package io.github.audiz.player

import io.github.audiz.DispatcherIO
import io.github.audiz.isFolderScanRecentlyVerified
import io.github.audiz.loadFolderScanCache
import io.github.audiz.localFileExists
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.isLocalTrackId
import io.github.audiz.resolveLocalPath
import io.github.audiz.sanitizeKeepSpaces
import io.github.audiz.saveFolderScanCache
import io.github.audiz.scanDownloadedTrackPaths
import io.github.audiz.scanDownloadedTracks
import io.github.audiz.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Запись трека из раздела «Мои папки и плейлисты» для приоритетного сопоставления при воспроизведении.
 */
data class CustomSourceTrackEntry(
    val track: FullTrackInfo,
    val sourceName: String,
    val sourceOrder: Int = 0
)

/**
 * 🔍 Резолвер локальных аудиотреков на диске с мгновенным O(1) in-memory кэшированием.
 * Отвечает за:
 * - Разрешение прямых путей локальных файлов ("local:/path/to/audio").
 * - Мгновенную проверку наличия скачанных треков (для UI-бейджей и удаления из основной библиотеки).
 * - Умное сопоставление для воспроизведения с приоритетом пользовательских папок и плейлистов
 *   ("Мои папки и плейлисты") и нечётким поиском (fuzzy matching).
 */
class LocalTrackResolver(
    val getMusicStoragePath: () -> String,
    private val getCustomSourceEntries: (() -> List<CustomSourceTrackEntry>)?,
    private val isCustomSourcesPriorityEnabled: () -> Boolean,
    private val isFuzzyMatchingEnabled: () -> Boolean
) {
    constructor(getMusicStoragePath: () -> String) : this(
        getMusicStoragePath = getMusicStoragePath,
        getCustomSourceEntries = null,
        isCustomSourcesPriorityEnabled = { true },
        isFuzzyMatchingEnabled = { true }
    )
    companion object {
        fun sanitizeKeepSpaces(input: String): String = io.github.audiz.sanitizeKeepSpaces(input)

        private val versionLock = Any()

        @kotlin.concurrent.Volatile
        var globalCacheVersion: Long = 0L
            private set

        fun invalidateAllCaches() {
            synchronized(versionLock) {
                globalCacheVersion++
            }
            io.github.audiz.ui.CoverImageLoader.invalidateLocalCoverCache()
        }
    }

    private var localCacheVersion: Long = -1L
    private val downloadedPathCache = mutableMapOf<String, String>()
    private val downloadedIndex = mutableMapOf<String, String>()

    private var playbackCacheVersion: Long = -1L
    private var playbackMatchIndex: LocalTrackMatcher.LocalLibraryMatchIndex? = null
    private val playbackResolutionCache = mutableMapOf<String, LocalTrackResolution?>()

    private val cacheLock = Any()

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @kotlin.concurrent.Volatile
    private var isWarmingUpBackground = false

    var onIndexWarmed: (() -> Unit)? = null

    private fun triggerBackgroundWarmUp() {
        if (isWarmingUpBackground) return
        isWarmingUpBackground = true
        backgroundScope.launch(DispatcherIO) {
            try {
                warmUp()
            } catch (_: Throwable) {
            } finally {
                isWarmingUpBackground = false
            }
        }
    }

    fun invalidateCache() {
        synchronized(cacheLock) {
            downloadedPathCache.clear()
            downloadedIndex.clear()
            localCacheVersion = -1L
            playbackMatchIndex = null
            playbackResolutionCache.clear()
            playbackCacheVersion = -1L
        }
    }

    /**
     * Проверяет, принадлежит ли файл на диске основной папке загрузок (musicStoragePath),
     * чтобы операции удаления онлайн-трека никогда не затронули личные папки пользователя.
     */
    fun isPathInMusicStorage(path: String?): Boolean {
        val rawPath = path?.trim()?.removePrefix("local:")?.takeIf { it.isNotBlank() } ?: return false
        val storagePath = getMusicStoragePath().trim().replace('\\', '/').trimEnd('/')
        if (storagePath.isBlank()) return false
        val normPath = resolveLocalPath(rawPath).replace('\\', '/')
        return normPath.equals(storagePath, ignoreCase = true) ||
            normPath.startsWith("$storagePath/", ignoreCase = true)
    }

    /**
     * Быстрая загрузка карты всех скачанных аудиофайлов основной библиотеки в память.
     * Предотвращает системные вызовы stat/access во время анимации скролла списка.
     */
    private fun ensureIndexLoaded() {
        synchronized(cacheLock) {
            if (localCacheVersion == globalCacheVersion) return
            downloadedPathCache.clear()
            downloadedIndex.clear()
            localCacheVersion = globalCacheVersion

            val storagePath = getMusicStoragePath().trim()
            if (storagePath.isBlank()) return

            try {
                val paths = scanDownloadedTrackPaths(storagePath)
                val delimiters = listOf(" — ", " – ", " - ", "_—_", "_-_")
                for (p in paths) {
                    val fileName = p.substringAfterLast('/')
                    val rawName = fileName.substringBeforeLast('.')

                    var artist = ""
                    var title = rawName
                    for (delim in delimiters) {
                        if (rawName.contains(delim)) {
                            val parts = rawName.split(delim, limit = 2)
                            artist = parts[0].trim()
                            title = parts[1].trim()
                            break
                        }
                    }

                    if (artist.isBlank()) {
                        val parent = p.substringBeforeLast('/').substringAfterLast('/')
                        val ignoreParents = setOf("hq", "lq", "yamsync", "music", "yandexdownloader", "download", "downloads")
                        if (parent.lowercase() !in ignoreParents) {
                            artist = parent
                        }
                    }

                    val cleanTitle = title.trim().lowercase()
                    val cleanArtist = artist.trim().lowercase()
                    val cleanRaw = rawName.trim().lowercase()

                    if (cleanTitle.isNotBlank()) {
                        if (cleanArtist.isNotBlank()) {
                            downloadedIndex["$cleanArtist::$cleanTitle"] = p
                            downloadedIndex["$cleanArtist — $cleanTitle"] = p
                            downloadedIndex["$cleanArtist - $cleanTitle"] = p
                        }
                        downloadedIndex[cleanTitle] = p
                        downloadedIndex[cleanRaw] = p
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    /**
     * Собирает индекс для умного сопоставления при воспроизведении:
     * 1) Треки из "Моих папок и плейлистов" (CUSTOM_SOURCE).
     * 2) Треки из основной библиотеки загрузок (DOWNLOADED_LIBRARY).
     */
    private fun ensurePlaybackIndexLoaded(): LocalTrackMatcher.LocalLibraryMatchIndex {
        synchronized(cacheLock) {
            val existing = playbackMatchIndex
            if (existing != null && playbackCacheVersion == globalCacheVersion) {
                return existing
            }
            playbackResolutionCache.clear()
            playbackCacheVersion = globalCacheVersion

            val candidates = mutableListOf<LocalTrackCandidate>()
            val seenPaths = HashSet<String>()

            // 1. Пользовательские папки, отдельные файлы и плейлисты ("Мои папки и плейлисты")
            try {
                val customEntries = getCustomSourceEntries?.invoke().orEmpty()
                for (entry in customEntries) {
                    val path = (entry.track.realId ?: entry.track.id.removePrefix("local:")).replace('\\', '/')
                    if (path.isBlank() || !seenPaths.add(path)) continue
                    val artist = entry.track.artists.joinToString(", ") { it.name }.trim()
                        .let { if (it.equals("Unknown Artist", ignoreCase = true)) "" else it }
                    val title = entry.track.title.trim()
                    if (title.isBlank()) continue
                    candidates.add(
                        LocalTrackCandidate(
                            filePath = path,
                            artist = artist,
                            title = title,
                            durationMs = entry.track.durationMs,
                            yandexTrackId = entry.track.yandexTrackId,
                            source = LocalMatchSource.CUSTOM_SOURCE,
                            sourceName = entry.sourceName,
                            sourceOrder = entry.sourceOrder,
                            qualityRank = LocalTrackMatcher.qualityRankForPath(path)
                        )
                    )
                }
            } catch (_: Throwable) {}

            // 2. Скачанные треки основной папки хранилища
            val storagePath = getMusicStoragePath().trim()
            if (storagePath.isNotBlank()) {
                try {
                    val cached = loadFolderScanCache(storagePath, storagePath)
                    val downloadedTracks = if (cached.isNotEmpty() || isFolderScanRecentlyVerified(storagePath)) {
                        cached
                    } else {
                        val scanned = scanDownloadedTracks(storagePath)
                        saveFolderScanCache(storagePath, storagePath, scanned)
                        scanned
                    }
                    for (track in downloadedTracks) {
                        val path = (track.realId ?: track.id.removePrefix("local:")).replace('\\', '/')
                        if (path.isBlank() || !seenPaths.add(path)) continue
                        val artist = track.artists.joinToString(", ") { it.name }.trim()
                            .let { if (it.equals("Unknown Artist", ignoreCase = true)) "" else it }
                        val title = track.title.trim()
                        if (title.isBlank()) continue
                        candidates.add(
                            LocalTrackCandidate(
                                filePath = path,
                                artist = artist,
                                title = title,
                                durationMs = track.durationMs,
                                yandexTrackId = track.yandexTrackId,
                                source = LocalMatchSource.DOWNLOADED_LIBRARY,
                                sourceName = null,
                                sourceOrder = 10_000,
                                qualityRank = LocalTrackMatcher.qualityRankForPath(path)
                            )
                        )
                    }
                } catch (_: Throwable) {}
            }

            val built = LocalTrackMatcher.LocalLibraryMatchIndex(candidates)
            playbackMatchIndex = built
            onIndexWarmed?.let { callback -> backgroundScope.launch(Dispatchers.Main) { callback() } }
            return built
        }
    }

    fun warmUp() {
        ensureIndexLoaded()
        ensurePlaybackIndexLoaded()
    }

    internal fun getCustomSourcePaths(): List<String> =
        getCustomSourceEntries?.invoke().orEmpty().map { entry -> entry.track.realId ?: entry.track.id }

    fun isPlaybackIndexReady(): Boolean = synchronized(cacheLock) {
        playbackMatchIndex != null && playbackCacheVersion == globalCacheVersion
    }

    /**
     * Неблокирующая проверка совпадения в уже прогретом in-memory индексе (для UI-бейджей при скролле).
     * Никогда не обращается к диску и не запускает сканирование в главном потоке.
     */
    fun peekCachedCustomMatch(
        trackId: String,
        artist: String,
        title: String,
        durationMs: Long = 0L,
        alternativeQueries: List<TrackMatchQuery> = emptyList()
    ): LocalTrackResolution? {
        if (!isCustomSourcesPriorityEnabled()) return null
        if (isLocalTrackId(trackId) || trackId.contains('/') || trackId.contains('\\')) return null
        val cleanArtist = artist.trim()
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank() && alternativeQueries.isEmpty()) return null
        val allowFuzzy = isFuzzyMatchingEnabled()

        val cacheKey = buildString {
            append("peek|").append(trackId).append('|')
            append(cleanArtist).append('|')
            append(cleanTitle).append('|')
            append(durationMs).append('|')
            append(allowFuzzy)
            if (alternativeQueries.isNotEmpty()) {
                for (q in alternativeQueries) {
                    append("|alt:").append(q.artist).append(':').append(q.title)
                }
            }
        }

        return synchronized(cacheLock) {
            if (playbackCacheVersion != globalCacheVersion || playbackMatchIndex == null) {
                triggerBackgroundWarmUp()
                return@synchronized null
            }
            val index = playbackMatchIndex ?: return@synchronized null
            if (playbackResolutionCache.containsKey(cacheKey)) {
                return@synchronized playbackResolutionCache[cacheKey]
            }
            val queries = buildList {
                if (cleanTitle.isNotBlank()) {
                    add(TrackMatchQuery(trackId = trackId, artist = cleanArtist, title = cleanTitle, durationMs = durationMs))
                }
                addAll(alternativeQueries)
            }
            val match = index.findBestMatch(
                queries = queries,
                allowFuzzy = allowFuzzy,
                prioritizeCustomSources = true,
                includeCustomSources = true,
                includeDownloadedLibrary = false
            )
            playbackResolutionCache[cacheKey] = match
            match
        }
    }

    /**
     * Находит совпадение в разделе «Мои папки и плейлисты» (CUSTOM_SOURCE)
     * с гарантированной загрузкой индекса (безопасно вызывать в фоновых корутинах).
     * Не затрагивает основную библиотеку загрузок (`musicStoragePath`).
     */
    fun resolveCustomSourceMatch(
        trackId: String,
        artist: String,
        title: String,
        durationMs: Long = 0L,
        alternativeQueries: List<TrackMatchQuery> = emptyList()
    ): LocalTrackResolution? {
        if (!isCustomSourcesPriorityEnabled()) return null
        if (isLocalTrackId(trackId) || trackId.contains('/') || trackId.contains('\\')) return null
        val cleanArtist = artist.trim()
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank() && alternativeQueries.isEmpty()) return null
        val allowFuzzy = isFuzzyMatchingEnabled()

        val queries = buildList {
            if (cleanTitle.isNotBlank()) {
                add(
                    TrackMatchQuery(
                        trackId = trackId,
                        artist = cleanArtist,
                        title = cleanTitle,
                        durationMs = durationMs
                    )
                )
            }
            addAll(alternativeQueries)
        }
        val cacheKey = buildString {
            append("custom|").append(trackId).append('|')
            append(cleanArtist).append('|')
            append(cleanTitle).append('|')
            append(durationMs).append('|')
            append(allowFuzzy)
            if (alternativeQueries.isNotEmpty()) {
                for (q in alternativeQueries) {
                    append("|alt:").append(q.artist).append(':').append(q.title)
                }
            }
        }

        val resolved = synchronized(cacheLock) {
            if (playbackCacheVersion == globalCacheVersion && playbackResolutionCache.containsKey(cacheKey)) {
                playbackResolutionCache[cacheKey]
            } else {
                val index = ensurePlaybackIndexLoaded()
                val match = index.findBestMatch(
                    queries = queries,
                    allowFuzzy = allowFuzzy,
                    prioritizeCustomSources = true,
                    includeCustomSources = true,
                    includeDownloadedLibrary = false
                )
                playbackResolutionCache[cacheKey] = match
                match
            }
        } ?: return null

        if (localFileExists(resolved.filePath)) {
            return resolved
        }

        invalidateCache()
        val retried = synchronized(cacheLock) {
            val index = ensurePlaybackIndexLoaded()
            val match = index.findBestMatch(
                queries = queries,
                allowFuzzy = allowFuzzy,
                prioritizeCustomSources = true,
                includeCustomSources = true,
                includeDownloadedLibrary = false
            )
            playbackResolutionCache[cacheKey] = match
            match
        }
        return retried?.takeIf { localFileExists(it.filePath) }
    }

    /**
     * Разрешает локальный файл для ВОСПРОИЗВЕДЕНИЯ или предзагрузки:
     * - Прямые пути ("local:/...") имеют абсолютный приоритет.
     * - Приоритетно проверяет "Мои папки и плейлисты" (если включена настройка),
     *   а затем основную библиотеку загрузок.
     * - Поддерживает нечёткое сопоставление (ё/е, теги, доп. символы, опечатки, звёздочки).
     */
    fun resolveForPlayback(
        trackId: String,
        artist: String,
        title: String,
        selectedQuality: String = "1",
        durationMs: Long = 0L,
        alternativeQueries: List<TrackMatchQuery> = emptyList()
    ): LocalTrackResolution? {
        if (isLocalTrackId(trackId) || trackId.contains('/') || trackId.contains('\\')) {
            val candidate = trackId.removePrefix("local:")
            val resolved = resolveLocalPath(candidate)
            if (localFileExists(resolved)) {
                return LocalTrackResolution(
                    filePath = resolved,
                    source = LocalMatchSource.DIRECT_PATH,
                    matchQuality = LocalMatchQuality.EXACT,
                    score = 1.0,
                    matchedArtist = artist,
                    matchedTitle = title
                )
            }
        }

        val cleanArtist = artist.trim()
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank() && alternativeQueries.isEmpty()) return null

        val prioritizeCustom = isCustomSourcesPriorityEnabled()
        val allowFuzzy = isFuzzyMatchingEnabled()

        val queries = buildList {
            if (cleanTitle.isNotBlank()) {
                add(
                    TrackMatchQuery(
                        trackId = trackId,
                        artist = cleanArtist,
                        title = cleanTitle,
                        durationMs = durationMs
                    )
                )
            }
            addAll(alternativeQueries)
        }
        val cacheKey = buildString {
            append(trackId).append('|')
            append(cleanArtist).append('|')
            append(cleanTitle).append('|')
            append(durationMs).append('|')
            append(prioritizeCustom).append('|')
            append(allowFuzzy)
            if (alternativeQueries.isNotEmpty()) {
                for (q in alternativeQueries) {
                    append("|alt:").append(q.artist).append(':').append(q.title)
                }
            }
        }

        val resolved = synchronized(cacheLock) {
            if (playbackCacheVersion == globalCacheVersion && playbackResolutionCache.containsKey(cacheKey)) {
                playbackResolutionCache[cacheKey]
            } else {
                val index = ensurePlaybackIndexLoaded()
                val match = index.findBestMatch(
                    queries = queries,
                    allowFuzzy = allowFuzzy,
                    prioritizeCustomSources = prioritizeCustom,
                    includeCustomSources = true,
                    includeDownloadedLibrary = true
                )
                playbackResolutionCache[cacheKey] = match
                match
            }
        } ?: return null

        if (localFileExists(resolved.filePath)) {
            return resolved
        }

        // Файл исчез с диска: сбрасываем кеш и пробуем один раз переиндексировать
        invalidateCache()
        val retried = synchronized(cacheLock) {
            val index = ensurePlaybackIndexLoaded()
            val match = index.findBestMatch(
                queries = queries,
                allowFuzzy = allowFuzzy,
                prioritizeCustomSources = prioritizeCustom,
                includeCustomSources = true,
                includeDownloadedLibrary = true
            )
            playbackResolutionCache[cacheKey] = match
            match
        }
        return retried?.takeIf { localFileExists(it.filePath) }
    }

    /**
     * Поиск существующего пути файла трека на диске В ОСНОВНОЙ БИБЛИОТЕКЕ ЗАГРУЗОК.
     * Проверяет явный путь `local:/...`, затем папки качества HQ/LQ в `musicStoragePath`.
     * (Намеренно НЕ затрагивает пользовательские папки из "Моих папок и плейлистов",
     * чтобы удаление скачанного трека не могло удалить личные файлы пользователя.)
     */
    fun findLocalTrackFile(
        trackId: String,
        artist: String,
        title: String,
        selectedQuality: String = "1"
    ): String? {
        if (isLocalTrackId(trackId) || trackId.contains('/') || trackId.contains('\\')) {
            val candidate = trackId.removePrefix("local:")
            val resolved = resolveLocalPath(candidate)
            if (localFileExists(resolved)) {
                return resolved
            }
        }

        val candidate = getDownloadedTrackPath(artist, title) ?: return null
        if (localFileExists(candidate)) return candidate
        invalidateCache()
        return null
    }

    /**
     * Проверка, скачан ли трек на диск (мгновенный O(1) поиск в оперативной памяти).
     */
    fun isTrackDownloaded(artist: String, title: String): Boolean {
        return getDownloadedTrackPath(artist, title) != null
    }

    /**
     * Получить абсолютный путь к скачанному треку, если он существует.
     * Результаты кэшируются в памяти, полностью исключая системные вызовы диска при скролле.
     */
    fun getDownloadedTrackPath(artist: String, title: String): String? {
        val cleanArtist = artist.trim()
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return null
        val cacheKey = "$cleanArtist::$cleanTitle"

        synchronized(cacheLock) {
            if (localCacheVersion != globalCacheVersion) {
                ensureIndexLoaded()
            }
            downloadedPathCache[cacheKey]?.let { cached ->
                return cached.ifEmpty { null }
            }

            val lowerArtist = cleanArtist.lowercase()
            val lowerTitle = cleanTitle.lowercase()

            val found = downloadedIndex["$lowerArtist::$lowerTitle"]
                ?: downloadedIndex["$lowerArtist — $lowerTitle"]
                ?: downloadedIndex["$lowerArtist - $lowerTitle"]
                ?: if (lowerArtist.isBlank()) downloadedIndex[lowerTitle] else null

            downloadedPathCache[cacheKey] = found ?: ""
            return found
        }
    }
}
