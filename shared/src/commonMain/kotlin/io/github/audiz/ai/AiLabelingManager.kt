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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    private val cacheMutex = Mutex()
    private val artistCache = LinkedHashMap<String, CachedEntry>(256, 0.75f)
    private val trackCache = LinkedHashMap<String, CachedEntry>(512, 0.75f)
    private val inflightArtists = mutableMapOf<String, Job>()
    private val inflightTracks = mutableMapOf<String, Job>()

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

    fun ensureArtistChecked(artistId: String?) {
        if (!enabled) return
        val cleanId = SloplessPolicy.normalizeYandexNumericId(artistId) ?: return
        scope.launch {
            launchArtistCheck(cleanId)
        }
    }

    fun ensureTrackChecked(trackId: String?) {
        if (!enabled) return
        val cleanId = SloplessPolicy.normalizeYandexNumericId(trackId) ?: return
        scope.launch {
            launchTrackCheck(cleanId)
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
        val uniqueTrackIds = LinkedHashSet<String>()
        val uniqueArtistIds = LinkedHashSet<String>()
        for (track in tracks.take(limit)) {
            SloplessPolicy.normalizeYandexNumericId(track.id)
                ?.let { uniqueTrackIds.add(it) }
            for (artist in track.artists) {
                if (artist.id > 0L) {
                    uniqueArtistIds.add(artist.id.toString())
                }
            }
        }
        scope.launch {
            for (artistId in uniqueArtistIds) {
                launchArtistCheck(artistId)
            }
            for (trackId in uniqueTrackIds) {
                launchTrackCheck(trackId)
            }
        }
    }

    private suspend fun launchArtistCheck(cleanId: String) {
        cacheMutex.withLock {
            val cached = artistCache[cleanId]
            if (cached != null && !cached.expiresAt.hasPassedNow()) {
                return
            }
            if (inflightArtists.containsKey(cleanId)) {
                return
            }
            val job = scope.launch(DispatcherIO) {
                try {
                    val (isAi, ttlMinutes) = requestSemaphore.withPermit {
                        when (val res = sloplessClient.getArtist(cleanId)) {
                            is SloplessLookupResult.Found -> {
                                SloplessPolicy.decideArtist(res.data).isAi to RESULT_TTL_MINUTES
                            }
                            SloplessLookupResult.NotFound -> false to NOT_FOUND_TTL_MINUTES
                            SloplessLookupResult.NetworkError -> false to ERROR_TTL_MINUTES
                        }
                    }
                    cacheMutex.withLock {
                        putBounded(
                            artistCache,
                            cleanId,
                            CachedEntry(isAi, TimeSource.Monotonic.markNow() + ttlMinutes.minutes),
                            MAX_ARTIST_CACHE
                        )
                    }
                    withContext(Dispatchers.Main.immediate) {
                        val prev = artistAiStates[cleanId]
                        if (prev != isAi) {
                            artistAiStates[cleanId] = isAi
                            if (prev == true || isAi) {
                                onAiStateChanged?.invoke()
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                } finally {
                    cacheMutex.withLock {
                        inflightArtists.remove(cleanId)
                    }
                }
            }
            inflightArtists[cleanId] = job
        }
    }

    private suspend fun launchTrackCheck(cleanId: String) {
        cacheMutex.withLock {
            val cached = trackCache[cleanId]
            if (cached != null && !cached.expiresAt.hasPassedNow()) {
                return
            }
            if (inflightTracks.containsKey(cleanId)) {
                return
            }
            val job = scope.launch(DispatcherIO) {
                try {
                    val (isAi, ttlMinutes) = requestSemaphore.withPermit {
                        when (val res = sloplessClient.getTrack(cleanId)) {
                            is SloplessLookupResult.Found -> {
                                SloplessPolicy.decideTrack(res.data).isAi to RESULT_TTL_MINUTES
                            }
                            SloplessLookupResult.NotFound -> false to NOT_FOUND_TTL_MINUTES
                            SloplessLookupResult.NetworkError -> false to ERROR_TTL_MINUTES
                        }
                    }
                    cacheMutex.withLock {
                        putBounded(
                            trackCache,
                            cleanId,
                            CachedEntry(isAi, TimeSource.Monotonic.markNow() + ttlMinutes.minutes),
                            MAX_TRACK_CACHE
                        )
                    }
                    withContext(Dispatchers.Main.immediate) {
                        val prev = trackAiStates[cleanId]
                        if (prev != isAi) {
                            trackAiStates[cleanId] = isAi
                            if (prev == true || isAi) {
                                onAiStateChanged?.invoke()
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                } finally {
                    cacheMutex.withLock {
                        inflightTracks.remove(cleanId)
                    }
                }
            }
            inflightTracks[cleanId] = job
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
