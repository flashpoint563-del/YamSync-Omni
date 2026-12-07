package io.github.audiz.censor

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.audiz.DispatcherIO
import io.github.audiz.FCK_CENSOR_CACHE_MAX_AGE_MS
import io.github.audiz.api.MusicRepository
import io.github.audiz.core.CoreLogger
import io.github.audiz.currentTimeMillis
import io.github.audiz.loadFckCensorCache
import io.github.audiz.models.FckCensorDatabase
import io.github.audiz.player.LocalTrackResolver
import io.github.audiz.saveFckCensorCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Реактивный менеджер загрузки, дискового кэширования и жизненного цикла базы подмен FckCensor (list_v2.json).
 *
 * Особенности:
 * - При старте мгновенно поднимает кэшированную базу с диска (если есть), не блокируя запуск UI.
 * - Если кэш отсутствует или старше 6 часов (TTL), выполняет фоновую синхронизацию по сети.
 * - При сетевой ошибке сохраняет активной предыдущую кэшированную базу.
 */
@Stable
class CensorBypassManager(
    private val scope: CoroutineScope,
    private val repository: MusicRepository,
    private val getStoragePath: () -> String,
    initialEnabled: Boolean = true,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) {
    var enabled by mutableStateOf(initialEnabled)
        private set

    var isRefreshing by mutableStateOf(false)
        private set

    var lastSyncMs by mutableStateOf<Long?>(null)
        private set

    var lastError by mutableStateOf<String?>(null)
        private set

    var tracksCount by mutableIntStateOf(0)
        private set

    var albumsCount by mutableIntStateOf(0)
        private set

    var audioReplacementsCount by mutableIntStateOf(0)
        private set

    @kotlin.concurrent.Volatile
    var onDatabaseUpdated: (() -> Unit)? = null

    private val refreshMutex = Mutex()
    private var startupJob: Job? = null

    init {
        repository.fckCensorRegistry.isEnabled = initialEnabled
    }

    fun startupLoad(): Job {
        startupJob?.takeIf { it.isActive }?.let { return it }
        val job = scope.launch(DispatcherIO) {
            val storagePath = getStoragePath()
            val cached = runCatching {
                loadFckCensorCache(
                    basePath = storagePath,
                    maxAgeMs = FCK_CENSOR_CACHE_MAX_AGE_MS,
                    expectedSourceUrl = repository.fckCensorClient.listUrl
                )
            }.getOrNull()

            var hasValidCache = false
            var isExpired = true
            if (cached != null) {
                val parsed = runCatching {
                    FckCensorDatabase.parseListV2(cached.rawJson)
                }.onFailure { err ->
                    CoreLogger.w("CensorBypass", "Повреждённый кэш list_v2.json: ${err.message}")
                }.getOrNull()

                if (parsed != null && parsed.hasData()) {
                    hasValidCache = true
                    isExpired = cached.isExpired
                    repository.fckCensorRegistry.updateDatabase(parsed)
                    LocalTrackResolver.invalidateAllCaches()
                    withContext(mainDispatcher) {
                        syncCounters(parsed, syncedAt = cached.updatedAtMs, error = null)
                        onDatabaseUpdated?.invoke()
                    }
                }
            }

            if (enabled && (!hasValidCache || isExpired)) {
                refreshInternal(force = false)
            }
        }
        startupJob = job
        return job
    }

    fun refreshNow(force: Boolean = true): Job {
        return scope.launch(DispatcherIO) {
            refreshInternal(force = force)
        }
    }

    fun updateEnabled(isEnabled: Boolean) {
        if (enabled == isEnabled) return
        enabled = isEnabled
        repository.fckCensorRegistry.isEnabled = isEnabled
        LocalTrackResolver.invalidateAllCaches()
        if (isEnabled && !repository.fckCensorRegistry.database.hasData()) {
            startupLoad()
        }
        onDatabaseUpdated?.invoke()
    }

    fun formatStatusSummary(): String {
        if (!enabled) return "Отключено"
        if (isRefreshing) {
            return if (tracksCount > 0 || audioReplacementsCount > 0) {
                "Обновление... (треков: $tracksCount, аудио: $audioReplacementsCount)"
            } else {
                "Загрузка базы FckCensor..."
            }
        }
        if (tracksCount > 0 || albumsCount > 0 || audioReplacementsCount > 0) {
            val base = "Треков: $tracksCount • Альбомов: $albumsCount • Аудио: $audioReplacementsCount"
            val err = lastError
            return if (err.isNullOrBlank()) base else "$base (кэш; ошибка: $err)"
        }
        val err = lastError
        return if (!err.isNullOrBlank()) {
            "Ошибка загрузки: $err"
        } else {
            "База ещё не загружена"
        }
    }

    private suspend fun refreshInternal(force: Boolean) {
        refreshMutex.withLock {
            if (!force && !enabled) return
            withContext(mainDispatcher) {
                isRefreshing = true
                lastError = null
            }
            try {
                val result = repository.fckCensorClient.fetchRemoteList()
                val storagePath = getStoragePath()
                saveFckCensorCache(
                    basePath = storagePath,
                    rawJson = result.rawJson,
                    sourceUrl = repository.fckCensorClient.listUrl
                )
                repository.fckCensorRegistry.updateDatabase(result.database)
                LocalTrackResolver.invalidateAllCaches()
                val now = currentTimeMillis()
                withContext(mainDispatcher) {
                    syncCounters(result.database, syncedAt = now, error = null)
                    isRefreshing = false
                    onDatabaseUpdated?.invoke()
                }
            } catch (e: CancellationException) {
                withContext(mainDispatcher) {
                    isRefreshing = false
                }
                throw e
            } catch (t: Throwable) {
                val msg = t.message?.takeIf { it.isNotBlank() } ?: t::class.simpleName ?: "Ошибка сети"
                CoreLogger.w("CensorBypass", "Не удалось обновить базу FckCensor: $msg")
                withContext(mainDispatcher) {
                    lastError = msg
                    isRefreshing = false
                }
            }
        }
    }

    private fun syncCounters(db: FckCensorDatabase, syncedAt: Long?, error: String?) {
        tracksCount = db.tracksCount
        albumsCount = db.albumsCount
        audioReplacementsCount = db.audioReplacementsCount
        if (syncedAt != null) lastSyncMs = syncedAt
        lastError = error
    }
}
