package io.github.audiz.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.audiz.DispatcherIO
import io.github.audiz.api.SloplessClient
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.SloplessLookupResult
import io.github.audiz.models.SloplessPolicy
import io.github.audiz.models.resolvedYandexTrackId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Immutable
data class TrackAiStatus(
    val isAiTrack: Boolean = false,
    val isAiArtist: Boolean = false
) {
    val hasAny: Boolean get() = isAiTrack || isAiArtist
}

private data class CachedEntry(
    val isAi: Boolean,
    val expiresAt: TimeMark
)

/**
 * Реактивный менеджер маркировки ИИ-треков и ИИ-исполнителей через API Slopless (slopless.art).
 * Выполняет дедуплицированные фоновые запросы с ограничением параллелизма и TTL-кешем,
 * не блокируя UI и обновляя только затронутые карточки.
 */
@Stable
class AiLabelingManager(
    private val scope: CoroutineScope,
    private val sloplessClient: SloplessClient,
    initialEnabled: Boolean = true
) {
    var enabled by mutableStateOf(initialEnabled)
        private set

    private val artistAiStates = mutableStateMapOf<String, Boolean>()
    private val trackAiStates = mutableStateMapOf<String, Boolean>()

    // Потокобезопасные снапшоты последних результатов (для синхронных проверок фильтрации Волны без зависимости от UI-флага)
    private val stateLock = Any()
    private val resolvedArtistAi = HashMap<String, Boolean>()
    private val resolvedTrackAi = HashMap<String, Boolean>()

    private val cacheMutex = Mutex()
    private val artistCache = LinkedHashMap<String, CachedEntry>(256, 0.75f)
    private val trackCache = LinkedHashMap<String, CachedEntry>(512, 0.75f)
    private val inflightArtists = mutableMapOf<String, Deferred<Boolean>>()
    private val inflightTracks = mutableMapOf<String, Deferred<Boolean>>()

    private val requestSemaphore = Semaphore(MAX_CONCURRENT_REQUESTS)
    @kotlin.concurrent.Volatile
    var onAiStateChanged: (() -> Unit)? = null

    fun updateEnabled(isEnabled: Boolean) {
        if (enabled != isEnabled) {
            enabled = isEnabled
            onAiStateChanged?.invoke()
        }
    }

    fun isArtistAi(artistId: String?): Boolean {
        if (!enabled) return false
        val cleanId = SloplessPolicy.normalizeYandexNumericId(artistId) ?: return false
        return artistAiStates[cleanId] == true
    }

    fun isTrackAi(trackId: String?): Boolean {
        if (!enabled) return false
        val cleanId = SloplessPolicy.normalizeYandexNumericId(trackId) ?: return false
        return trackAiStates[cleanId] == true
    }

    fun getTrackAiStatus(trackId: String?, artistIds: List<Long>): TrackAiStatus {
        if (!enabled) return TrackAiStatus()
        val trackAi = isTrackAi(trackId)
        val artistAi = artistIds.any { id -> id > 0L && isArtistAi(id.toString()) }
        return TrackAiStatus(isAiTrack = trackAi, isAiArtist = artistAi)
    }

    /**
     * Быстрая неблокирующая проверка кэшированного ИИ-статуса трека/исполнителя для фильтрации Моей волны.
     * Работает независимо от UI-переключателя отображения бейджей [enabled].
     * Возвращает `null`, если для однозначного ответа ещё не все идентификаторы проверены.
     */
    fun getCachedTrackAiDecision(track: FullTrackInfo): Boolean? {
        val cleanTrackId = SloplessPolicy.normalizeYandexNumericId(track.resolvedYandexTrackId() ?: track.id)
        val artistIds = track.artists.mapNotNull { it.id.takeIf { id -> id > 0L }?.toString() }
        if (cleanTrackId == null && artistIds.isEmpty()) return false

        return io.github.audiz.synchronized(stateLock) {
            if (cleanTrackId != null && resolvedTrackAi[cleanTrackId] == true) return@synchronized true
            if (artistIds.any { resolvedArtistAi[it] == true }) return@synchronized true

            val trackKnown = cleanTrackId == null || resolvedTrackAi.containsKey(cleanTrackId)
            val artistsKnown = artistIds.all { resolvedArtistAi.containsKey(it) }
            if (trackKnown && artistsKnown) false else null
        }
    }

    /**
     * Асинхронно проверяет (с использованием TTL-кэша и дедупликации) ИИ-статус трека и его исполнителей.
     * Работает независимо от UI-переключателя отображения бейджей [enabled].
     */
    suspend fun isTrackOrArtistAi(track: FullTrackInfo): Boolean {
        getCachedTrackAiDecision(track)?.let { return it }

        val cleanTrackId = SloplessPolicy.normalizeYandexNumericId(track.resolvedYandexTrackId() ?: track.id)
        val artistIds = track.artists.mapNotNull { it.id.takeIf { id -> id > 0L }?.toString() }.distinct()
        if (cleanTrackId == null && artistIds.isEmpty()) return false

        return coroutineScope {
            val trackDeferred = cleanTrackId?.let { id ->
                async { ensureArtistOrTrackDeferred(isTrack = true, cleanId = id).await() }
            }
            val artistDeferreds = artistIds.map { id ->
                async { ensureArtistOrTrackDeferred(isTrack = false, cleanId = id).await() }
            }
            if (trackDeferred?.await() == true) return@coroutineScope true
            artistDeferreds.any { it.await() }
        }
    }

    fun ensureArtistChecked(artistId: String?) {
        if (!enabled) return
        val cleanId = SloplessPolicy.normalizeYandexNumericId(artistId) ?: return
        scope.launch {
            ensureArtistOrTrackDeferred(isTrack = false, cleanId = cleanId).start()
        }
    }

    fun ensureTrackChecked(trackId: String?) {
        if (!enabled) return
        val cleanId = SloplessPolicy.normalizeYandexNumericId(trackId) ?: return
        scope.launch {
            ensureArtistOrTrackDeferred(isTrack = true, cleanId = cleanId).start()
        }
    }

    fun prefetchTrack(trackId: String?, artistIds: List<Long>) {
        if (!enabled) return
        ensureTrackChecked(trackId)
        for (artistId in artistIds) {
            if (artistId > 0L) {
                ensureArtistChecked(artistId.toString())
            }
        }
    }

    fun prefetchTracks(tracks: List<FullTrackInfo>, limit: Int = 40) {
        if (!enabled || tracks.isEmpty()) return
        prefetchTracksInternal(tracks, limit)
    }

    /**
     * Предзагружает ИИ-статусы для фильтрации треков (например, в Моей волне),
     * даже если отображение ИИ-бейджей в UI отключено.
     */
    fun prefetchTracksForFilter(tracks: List<FullTrackInfo>, limit: Int = 40) {
        if (tracks.isEmpty()) return
        prefetchTracksInternal(tracks, limit)
    }

    private fun prefetchTracksInternal(tracks: List<FullTrackInfo>, limit: Int) {
        val uniqueTrackIds = LinkedHashSet<String>()
        val uniqueArtistIds = LinkedHashSet<String>()
        for (track in tracks.take(limit)) {
            SloplessPolicy.normalizeYandexNumericId(track.resolvedYandexTrackId() ?: track.id)
                ?.let { uniqueTrackIds.add(it) }
            for (artist in track.artists) {
                if (artist.id > 0L) {
                    uniqueArtistIds.add(artist.id.toString())
                }
            }
        }
        scope.launch {
            for (artistId in uniqueArtistIds) {
                ensureArtistOrTrackDeferred(isTrack = false, cleanId = artistId).start()
            }
            for (trackId in uniqueTrackIds) {
                ensureArtistOrTrackDeferred(isTrack = true, cleanId = trackId).start()
            }
        }
    }

    private suspend fun ensureArtistOrTrackDeferred(isTrack: Boolean, cleanId: String): Deferred<Boolean> {
        return cacheMutex.withLock {
            val cache = if (isTrack) trackCache else artistCache
            val cached = cache[cleanId]
            if (cached != null && !cached.expiresAt.hasPassedNow()) {
                return@withLock kotlinx.coroutines.CompletableDeferred(cached.isAi)
            }
            val inflight = if (isTrack) inflightTracks else inflightArtists
            inflight[cleanId]?.let { return@withLock it }

            val deferred = scope.async(DispatcherIO) {
                try {
                    val (isAi, ttlMinutes) = requestSemaphore.withPermit {
                        if (isTrack) {
                            when (val res = sloplessClient.getTrack(cleanId)) {
                                is SloplessLookupResult.Found -> SloplessPolicy.decideTrack(res.data).isAi to RESULT_TTL_MINUTES
                                SloplessLookupResult.NotFound -> false to NOT_FOUND_TTL_MINUTES
                                SloplessLookupResult.NetworkError -> false to ERROR_TTL_MINUTES
                            }
                        } else {
                            when (val res = sloplessClient.getArtist(cleanId)) {
                                is SloplessLookupResult.Found -> SloplessPolicy.decideArtist(res.data).isAi to RESULT_TTL_MINUTES
                                SloplessLookupResult.NotFound -> false to NOT_FOUND_TTL_MINUTES
                                SloplessLookupResult.NetworkError -> false to ERROR_TTL_MINUTES
                            }
                        }
                    }
                    cacheMutex.withLock {
                        putBounded(
                            cache,
                            cleanId,
                            CachedEntry(isAi, TimeSource.Monotonic.markNow() + ttlMinutes.minutes),
                            if (isTrack) MAX_TRACK_CACHE else MAX_ARTIST_CACHE
                        )
                    }
                    io.github.audiz.synchronized(stateLock) {
                        if (isTrack) {
                            resolvedTrackAi[cleanId] = isAi
                        } else {
                            resolvedArtistAi[cleanId] = isAi
                        }
                    }
                    withContext(Dispatchers.Main.immediate) {
                        val states = if (isTrack) trackAiStates else artistAiStates
                        val prev = states[cleanId]
                        if (prev != isAi) {
                            states[cleanId] = isAi
                            if (prev == true || isAi) {
                                onAiStateChanged?.invoke()
                            }
                        } else if (isAi) {
                            // Even if UI state already matched, notify listeners (e.g., Wave filter when showAiLabels=false)
                            onAiStateChanged?.invoke()
                        }
                    }
                    isAi
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                } finally {
                    cacheMutex.withLock {
                        inflight.remove(cleanId)
                    }
                }
            }
            inflight[cleanId] = deferred
            deferred
        }
    }

    private fun <V> putBounded(map: LinkedHashMap<String, V>, key: String, value: V, maxSize: Int) {
        if (map.containsKey(key)) {
            map.remove(key)
        } else if (map.size >= maxSize) {
            val eldestKey = map.keys.firstOrNull()
            if (eldestKey != null) map.remove(eldestKey)
        }
        map[key] = value
    }

    companion object {
        private const val MAX_CONCURRENT_REQUESTS = 6
        private const val MAX_ARTIST_CACHE = 4096
        private const val MAX_TRACK_CACHE = 8192
        private const val RESULT_TTL_MINUTES = 60
        private const val NOT_FOUND_TTL_MINUTES = 20
        private const val ERROR_TTL_MINUTES = 2
    }
}

val LocalAiLabelingManager = staticCompositionLocalOf<AiLabelingManager?> { null }

@Composable
fun rememberArtistAiStatus(artistId: String?): Boolean {
    val manager = LocalAiLabelingManager.current ?: return false
    if (!manager.enabled || artistId.isNullOrBlank()) return false
    LaunchedEffect(manager, artistId, manager.enabled) {
        manager.ensureArtistChecked(artistId)
    }
    return manager.isArtistAi(artistId)
}

@Composable
fun rememberTrackAiStatus(trackId: String?, artistIds: List<Long>): TrackAiStatus {
    val manager = LocalAiLabelingManager.current ?: return TrackAiStatus()
    if (!manager.enabled) return TrackAiStatus()
    val hasValidIds = androidx.compose.runtime.remember(trackId, artistIds) {
        SloplessPolicy.normalizeYandexNumericId(trackId) != null || artistIds.any { it > 0L }
    }
    if (!hasValidIds) return TrackAiStatus()
    LaunchedEffect(manager, trackId, artistIds, manager.enabled) {
        manager.prefetchTrack(trackId, artistIds)
    }
    return manager.getTrackAiStatus(trackId, artistIds)
}

@Composable
fun rememberTrackAiStatus(track: FullTrackInfo?): TrackAiStatus {
    if (track == null) return TrackAiStatus()
    val yandexTrackId = track.id
    val artistIds = androidx.compose.runtime.remember(track.id, track.artists) {
        track.artists.map { it.id }
    }
    return rememberTrackAiStatus(yandexTrackId, artistIds)
}
