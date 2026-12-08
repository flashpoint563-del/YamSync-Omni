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
import androidx.compose.runtime.mutableStateOf
import io.github.audiz.synchronized
import io.github.audiz.loadYandexTrackIndex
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

    private data class Revision(val generation: Long, val global: Long)
    private data class DownloadedSnapshot(
        val revision: Revision,
        val storagePath: String,
        val paths: Map<String, String>,
        val yandexIds: Map<String, String>
    )
    private data class PlaybackSnapshot(val revision: Revision, val index: LocalTrackMatcher.LocalLibraryMatchIndex)

    private val downloadedSnapshot = mutableStateOf<DownloadedSnapshot?>(null)
    private var playbackSnapshot: PlaybackSnapshot? = null
    private val playbackResolutionCache = linkedMapOf<String, LocalTrackResolution?>()
    private val downloadedBuildLock = Any()
    private val playbackBuildLock = Any()
    private var generation = 0L

    private fun revision() = Revision(generation, globalCacheVersion)

    private val cacheLock = Any()

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @kotlin.concurrent.Volatile
    private var isWarmingUpBackground = false

    var onIndexWarmed: (() -> Unit)? = null

    private fun triggerBackgroundWarmUp() {
        synchronized(cacheLock) {
            if (isWarmingUpBackground) return
            isWarmingUpBackground = true
        }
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
            generation++
            playbackResolutionCache.clear()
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
    private fun ensureIndexLoaded(): DownloadedSnapshot = synchronized(downloadedBuildLock) build@{
        while (true) {
            val target = synchronized(cacheLock) { revision() }
            downloadedSnapshot.value?.takeIf { it.revision == target }?.let { return@build it }
            val storagePath = getMusicStoragePath().trim()
            val built = DownloadedSnapshot(
                target,
                storagePath,
                scanDownloadedIndex(storagePath),
                loadYandexTrackIndex(storagePath)
            )
            val published = synchronized(cacheLock) {
                if (revision() != target) false else {
                    downloadedSnapshot.value = built
                    true
                }
            }
            if (published) return@build built
        }
        error("Unreachable")
    }

    private fun scanDownloadedIndex(storagePath: String): Map<String, String> {
        val downloadedIndex = mutableMapOf<String, String>()
        if (storagePath.isBlank()) return emptyMap()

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
        return downloadedIndex
    }

    /**
     * Собирает индекс для умного сопоставления при воспроизведении:
     * 1) Треки из "Моих папок и плейлистов" (CUSTOM_SOURCE).
     * 2) Треки из основной библиотеки загрузок (DOWNLOADED_LIBRARY).
     */
    private fun ensurePlaybackIndexLoaded(): PlaybackSnapshot = synchronized(playbackBuildLock) build@{
        while (true) {
            val (target, existing) = synchronized(cacheLock) {
                val current = revision()
                current to playbackSnapshot?.takeIf { it.revision == current }
            }
            if (existing != null) return@build existing
            val built = PlaybackSnapshot(target, buildPlaybackIndex())
            val published = synchronized(cacheLock) {
                if (revision() != target) false else {
                    playbackSnapshot = built
                    playbackResolutionCache.clear()
                    true
                }
            }
            if (published) {
                onIndexWarmed?.let { callback -> backgroundScope.launch(Dispatchers.Main) { callback() } }
                return@build built
            }
        }
        error("Unreachable")
    }

    private fun cachedMatch(
        snapshot: PlaybackSnapshot,
        key: String,
        calculate: (LocalTrackMatcher.LocalLibraryMatchIndex) -> LocalTrackResolution?
    ): LocalTrackResolution? {
        synchronized(cacheLock) {
            if (snapshot === playbackSnapshot && playbackResolutionCache.containsKey(key)) {
                return playbackResolutionCache[key]
            }
        }
        val result = calculate(snapshot.index)
        synchronized(cacheLock) {
            if (snapshot === playbackSnapshot && revision() == snapshot.revision) {
                if (playbackResolutionCache.size >= 4096) {
                    playbackResolutionCache.remove(playbackResolutionCache.keys.first())
                }
                playbackResolutionCache[key] = result
            }
        }
        return result
    }

    private fun buildPlaybackIndex(): LocalTrackMatcher.LocalLibraryMatchIndex {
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

        return LocalTrackMatcher.LocalLibraryMatchIndex(candidates)
    }

    fun warmUp() {
        ensureIndexLoaded()
        ensurePlaybackIndexLoaded()
    }

    internal fun getCustomSourcePaths(): List<String> =
        getCustomSourceEntries?.invoke().orEmpty().map { entry -> entry.track.realId ?: entry.track.id }

    fun isPlaybackIndexReady(): Boolean = synchronized(cacheLock) {
        playbackSnapshot?.revision == revision()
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

        val snapshot = synchronized(cacheLock) { playbackSnapshot?.takeIf { it.revision == revision() } }
        if (snapshot == null) {
            triggerBackgroundWarmUp()
            return null
        }
        return cachedMatch(snapshot, cacheKey) { index ->
            val queries = buildList {
                if (cleanTitle.isNotBlank()) {
                    add(TrackMatchQuery(trackId = trackId, artist = cleanArtist, title = cleanTitle, durationMs = durationMs))
                }
                addAll(alternativeQueries)
            }
            index.findBestMatch(
                queries = queries,
                allowFuzzy = allowFuzzy,
                prioritizeCustomSources = true,
                includeCustomSources = true,
                includeDownloadedLibrary = false
            )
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

        fun resolve() = cachedMatch(ensurePlaybackIndexLoaded(), cacheKey) { index ->
            index.findBestMatch(
                queries = queries,
                allowFuzzy = allowFuzzy,
                prioritizeCustomSources = true,
                includeCustomSources = true,
                includeDownloadedLibrary = false
            )
        }

        val resolved = resolve() ?: return null
        if (localFileExists(resolved.filePath)) return resolved
        invalidateCache()
        val retried = resolve()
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

        fun resolve() = cachedMatch(ensurePlaybackIndexLoaded(), cacheKey) { index ->
            index.findBestMatch(
                queries = queries,
                allowFuzzy = allowFuzzy,
                prioritizeCustomSources = prioritizeCustom,
                includeCustomSources = true,
                includeDownloadedLibrary = true
            )
        }

        val resolved = resolve() ?: return null
        if (localFileExists(resolved.filePath)) return resolved
        invalidateCache()
        val retried = resolve()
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
    fun getDownloadedTrackPath(artist: String, title: String): String? =
        lookupDownloadedPath(ensureIndexLoaded().paths, artist, title)

    /** UI reads the last completed snapshot while a newer one is being prepared. */
    fun peekDownloadedTrackPath(artist: String, title: String): String? =
        peekDownloadedSnapshot()?.let { lookupDownloadedPath(it.paths, artist, title) }

    fun peekDownloadedYandexId(path: String): String? =
        peekDownloadedSnapshot()?.yandexIds?.let { it[path.replace('\\', '/')] ?: it[path] }

    private fun peekDownloadedSnapshot(): DownloadedSnapshot? {
        val snapshot = downloadedSnapshot.value
        if (snapshot?.revision != synchronized(cacheLock) { revision() }) triggerBackgroundWarmUp()
        return snapshot?.takeIf { it.storagePath == getMusicStoragePath().trim() }
    }

    private fun lookupDownloadedPath(paths: Map<String, String>, artist: String, title: String): String? {
        val lowerTitle = title.trim().lowercase()
        if (lowerTitle.isBlank()) return null
        val lowerArtist = artist.trim().lowercase()
        return paths["$lowerArtist::$lowerTitle"]
            ?: paths["$lowerArtist — $lowerTitle"]
            ?: paths["$lowerArtist - $lowerTitle"]
            ?: if (lowerArtist.isBlank()) paths[lowerTitle] else null
    }
}
