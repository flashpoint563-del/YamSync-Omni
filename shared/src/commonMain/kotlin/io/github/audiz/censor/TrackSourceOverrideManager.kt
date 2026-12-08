package io.github.audiz.censor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.audiz.AppConfigKeys
import io.github.audiz.api.MusicRepository
import io.github.audiz.core.CoreLogger
import io.github.audiz.loadAppConfig
import io.github.audiz.localFileExists
import io.github.audiz.models.FckCensorDatabase
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.isLocalTrackId
import io.github.audiz.models.resolvedYandexTrackId
import io.github.audiz.player.LocalMatchQuality
import io.github.audiz.player.LocalMatchSource
import io.github.audiz.player.LocalTrackResolution
import io.github.audiz.player.LocalTrackResolver
import io.github.audiz.player.TrackMatchQuery
import io.github.audiz.resolveLocalPath
import io.github.audiz.saveAppConfig
import io.github.audiz.synchronized
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Режим выбора источника воспроизведения для конкретного трека.
 */
@Serializable
enum class TrackSourceMode {
    AUTO,
    LOCAL_FILE,
    FCK_CENSOR,
    YANDEX_ORIGINAL
}

/**
 * Сохранённое пользователем переопределение источника воспроизведения для трека.
 */
@Serializable
@Immutable
data class TrackSourceOverride(
    val mode: TrackSourceMode = TrackSourceMode.AUTO,
    val customLocalPath: String? = null,
    val customLocalLabel: String? = null
)

/**
 * Категория активного источника / подмены трека для UI-индикации (бейджей).
 */
enum class TrackSubstitutionKind {
    NONE,
    LOCAL_MANUAL,
    LOCAL_CUSTOM_FOLDER,
    FCK_CENSOR_AUDIO,
    FCK_CENSOR_META,
    YANDEX_FORCED_ORIGINAL;

    val isLocalSubstitution: Boolean
        get() = this == LOCAL_MANUAL || this == LOCAL_CUSTOM_FOLDER
}

/**
 * Итоговый статус подмены и источника трека для отображения бейджей и контекстного меню.
 */
@Immutable
data class TrackSourceStatus(
    val kind: TrackSubstitutionKind = TrackSubstitutionKind.NONE,
    val badgeLabel: String = "",
    val badgeDescription: String = "",
    val customSourceName: String? = null,
    val customLocalPath: String? = null,
    val matchScore: Double? = null,
    val matchQuality: LocalMatchQuality? = null,
    val hasFckCensorAudio: Boolean = false,
    val isFckCensorMetaSpoofed: Boolean = false,
    val activeOverride: TrackSourceOverride? = null
) {
    val hasBadge: Boolean get() = kind != TrackSubstitutionKind.NONE && badgeLabel.isNotBlank()
    val isOverridden: Boolean get() = activeOverride != null && activeOverride.mode != TrackSourceMode.AUTO
    val isLocalSubstituted: Boolean get() = kind.isLocalSubstitution && !customLocalPath.isNullOrBlank()
}

/**
 * Менеджер ручных переопределений источника трека и расчёта статуса подмен (Этап 3).
 *
 * Хранит выбор пользователя (Авто / Локальный файл / FckCensor / Оригинал Яндекса),
 * синхронизирует список исключений аудио с [FckCensorRegistry] и предоставляет
 * реактивный статус подмены для UI-бейджей без блокирующих операций на главном потоке.
 */
@Stable
class TrackSourceOverrideManager(
    private val repository: MusicRepository,
    private val localTrackResolver: LocalTrackResolver,
    initialShowBadges: Boolean = true,
    private val loadPersistedJson: () -> String? = { loadAppConfig(AppConfigKeys.TRACK_SOURCE_OVERRIDES) },
    private val savePersistedJson: (String) -> Unit = { saveAppConfig(AppConfigKeys.TRACK_SOURCE_OVERRIDES, it) }
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        isLenient = true
    }

    private val overrides = LinkedHashMap<String, TrackSourceOverride>()
    private val lock = Any()

    var showBadges by mutableStateOf(initialShowBadges)
        private set

    var overrideVersion by mutableIntStateOf(0)
        private set

    var onOverridesChanged: ((trackId: String) -> Unit)? = null

    init {
        loadFromConfig()
    }

    fun updateShowBadges(enabled: Boolean) {
        showBadges = enabled
    }

    fun notifySourcesUpdated() {
        overrideVersion++
    }

    fun isAlbumSpoofed(albumId: Long?): Boolean {
        if (!showBadges) return false
        @Suppress("UNUSED_VARIABLE")
        val v = overrideVersion
        return repository.fckCensorRegistry.isAlbumSpoofed(albumId)
    }

    fun normalizeKey(trackId: String?): String? {
        val raw = trackId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (isLocalTrackId(raw) || raw.contains('/') || raw.contains('\\')) return null
        return FckCensorDatabase.cleanTrackId(raw)
    }

    fun getOverride(trackId: String?): TrackSourceOverride? {
        val key = normalizeKey(trackId) ?: return null
        @Suppress("UNUSED_VARIABLE")
        val v = overrideVersion
        return synchronized(lock) { overrides[key] }
    }

    fun getAllOverrides(): Map<String, TrackSourceOverride> {
        @Suppress("UNUSED_VARIABLE")
        val v = overrideVersion
        return synchronized(lock) { LinkedHashMap(overrides) }
    }

    fun setOverride(trackId: String, override: TrackSourceOverride) {
        val key = normalizeKey(trackId) ?: return
        synchronized(lock) {
            if (override.mode == TrackSourceMode.AUTO && override.customLocalPath.isNullOrBlank()) {
                overrides.remove(key)
            } else {
                overrides[key] = override
            }
            syncBypassedTrackIdsLocked()
            persistLocked()
        }
        overrideVersion++
        onOverridesChanged?.invoke(key)
    }

    fun clearOverride(trackId: String) {
        val key = normalizeKey(trackId) ?: return
        val removed = synchronized(lock) {
            val prev = overrides.remove(key)
            if (prev != null) {
                syncBypassedTrackIdsLocked()
                persistLocked()
            }
            prev != null
        }
        if (removed) {
            overrideVersion++
            onOverridesChanged?.invoke(key)
        }
    }

    fun resolveTrackStatus(
        trackId: String?,
        title: String,
        artist: String,
        albumId: Long? = null,
        activeLocalMatch: LocalTrackResolution? = null,
        allowIndexLoad: Boolean = false
    ): TrackSourceStatus {
        @Suppress("UNUSED_VARIABLE")
        val v = overrideVersion
        val key = normalizeKey(trackId) ?: return TrackSourceStatus()
        val registry = repository.fckCensorRegistry
        val override = synchronized(lock) { overrides[key] }
        val hasFckAudio = registry.hasAnyAudioReplacement(key)
        val isMetaSpoofed = registry.isMetadataSpoofed(key) || registry.isAlbumSpoofed(albumId)

        // 1. Явные ручные переопределения пользователя
        if (override != null) {
            when (override.mode) {
                TrackSourceMode.LOCAL_FILE -> {
                    val path = override.customLocalPath?.let { resolveLocalPath(it) }
                    val fileExists = path != null && localFileExists(path)
                    if (fileExists) {
                        val fileName = override.customLocalLabel?.takeIf { it.isNotBlank() }
                            ?: path.replace('\\', '/').substringAfterLast('/')
                        return TrackSourceStatus(
                            kind = TrackSubstitutionKind.LOCAL_MANUAL,
                            badgeLabel = "ЛОК",
                            badgeDescription = "Локальный файл (выбран вручную): $fileName",
                            customSourceName = fileName,
                            customLocalPath = path,
                            matchScore = 1.0,
                            matchQuality = LocalMatchQuality.EXACT,
                            hasFckCensorAudio = hasFckAudio,
                            isFckCensorMetaSpoofed = isMetaSpoofed,
                            activeOverride = override
                        )
                    }
                }
                TrackSourceMode.FCK_CENSOR -> {
                    if (hasFckAudio || isMetaSpoofed) {
                        return TrackSourceStatus(
                            kind = if (hasFckAudio) TrackSubstitutionKind.FCK_CENSOR_AUDIO else TrackSubstitutionKind.FCK_CENSOR_META,
                            badgeLabel = "FCK",
                            badgeDescription = if (hasFckAudio) {
                                "Вручную выбран поток FckCensor"
                            } else {
                                "Метаданные/обложка из базы FckCensor"
                            },
                            hasFckCensorAudio = hasFckAudio,
                            isFckCensorMetaSpoofed = isMetaSpoofed,
                            activeOverride = override
                        )
                    }
                    return TrackSourceStatus(activeOverride = override)
                }
                TrackSourceMode.YANDEX_ORIGINAL -> {
                    return TrackSourceStatus(
                        kind = TrackSubstitutionKind.YANDEX_FORCED_ORIGINAL,
                        badgeLabel = "ЯНД",
                        badgeDescription = "Вручную выбран оригинал Яндекс Музыки",
                        hasFckCensorAudio = hasFckAudio,
                        isFckCensorMetaSpoofed = isMetaSpoofed,
                        activeOverride = override
                    )
                }
                TrackSourceMode.AUTO -> Unit
            }
        }

        // 2. Автоматический приоритет: Этап 1 (Мои папки и плейлисты)
        val matchedCustom = activeLocalMatch?.takeIf { it.source == LocalMatchSource.CUSTOM_SOURCE }
            ?: run {
                val origMeta = registry.getOriginalMeta(key)
                val alts = if (origMeta != null && origMeta.title.isNotBlank() &&
                    (!origMeta.title.equals(title, ignoreCase = true) ||
                        !origMeta.artist.equals(artist, ignoreCase = true))
                ) {
                    listOf(
                        TrackMatchQuery(
                            trackId = key,
                            artist = origMeta.artist,
                            title = origMeta.title,
                            durationMs = origMeta.durationMs
                        )
                    )
                } else {
                    emptyList()
                }
                if (allowIndexLoad) {
                    localTrackResolver.resolveCustomSourceMatch(
                        trackId = key,
                        artist = artist,
                        title = title,
                        alternativeQueries = alts
                    )
                } else {
                    localTrackResolver.peekCachedCustomMatch(
                        trackId = key,
                        artist = artist,
                        title = title,
                        alternativeQueries = alts
                    )
                }
            }

        if (matchedCustom != null && matchedCustom.source == LocalMatchSource.CUSTOM_SOURCE) {
            val folderLabel = matchedCustom.sourceName?.takeIf { it.isNotBlank() } ?: "Мои папки"
            val pct = (matchedCustom.score * 100).toInt().coerceIn(0, 100)
            val qualityDesc = when (matchedCustom.matchQuality) {
                LocalMatchQuality.EXACT -> "точное совпадение"
                LocalMatchQuality.NORMALIZED -> "совпадение $pct%"
                LocalMatchQuality.FUZZY -> "нечёткое совпадение $pct%"
            }
            return TrackSourceStatus(
                kind = TrackSubstitutionKind.LOCAL_CUSTOM_FOLDER,
                badgeLabel = "ЛОК",
                badgeDescription = "Подмена из «$folderLabel» ($qualityDesc)",
                customSourceName = folderLabel,
                customLocalPath = matchedCustom.filePath,
                matchScore = matchedCustom.score,
                matchQuality = matchedCustom.matchQuality,
                hasFckCensorAudio = hasFckAudio,
                isFckCensorMetaSpoofed = isMetaSpoofed,
                activeOverride = override
            )
        }

        // 3. Этап 2: подмена аудио или метаданных из FckCensor
        if (hasFckAudio) {
            return TrackSourceStatus(
                kind = TrackSubstitutionKind.FCK_CENSOR_AUDIO,
                badgeLabel = "FCK",
                badgeDescription = "Аудиопоток и метаданные из базы FckCensor",
                hasFckCensorAudio = true,
                isFckCensorMetaSpoofed = isMetaSpoofed,
                activeOverride = override
            )
        }
        if (isMetaSpoofed) {
            return TrackSourceStatus(
                kind = TrackSubstitutionKind.FCK_CENSOR_META,
                badgeLabel = "FCK",
                badgeDescription = "Название и/или обложка восстановлены по базе FckCensor",
                hasFckCensorAudio = false,
                isFckCensorMetaSpoofed = true,
                activeOverride = override
            )
        }

        return TrackSourceStatus(
            kind = TrackSubstitutionKind.NONE,
            hasFckCensorAudio = false,
            isFckCensorMetaSpoofed = false,
            activeOverride = override
        )
    }

    fun resolveTrackStatus(
        track: FullTrackInfo,
        activeLocalMatch: LocalTrackResolution? = null,
        allowIndexLoad: Boolean = false
    ): TrackSourceStatus {
        val artist = track.artists.joinToString(", ") { it.name }.trim()
        val trackId = track.resolvedYandexTrackId() ?: track.id
        val albumId = track.albums.firstOrNull()?.id
        return resolveTrackStatus(
            trackId = trackId,
            title = track.title,
            artist = artist,
            albumId = albumId,
            activeLocalMatch = activeLocalMatch,
            allowIndexLoad = allowIndexLoad
        )
    }

    fun resolveLocalSubstitutionPath(
        track: FullTrackInfo,
        allowIndexLoad: Boolean = true
    ): String? {
        val status = resolveTrackStatus(track = track, allowIndexLoad = allowIndexLoad)
        return if (status.isLocalSubstituted) status.customLocalPath else null
    }

    internal fun getLinkedLocalPaths(): Set<String> {
        val manualPaths = synchronized(lock) {
            overrides.values.filter { it.mode == TrackSourceMode.LOCAL_FILE }.mapNotNull { it.customLocalPath }
        }
        return (manualPaths + localTrackResolver.getCustomSourcePaths()).toSet()
    }

    private fun loadFromConfig() {
        val raw = runCatching { loadPersistedJson() }.getOrNull()?.trim().orEmpty()
        if (raw.isBlank()) return
        try {
            val decoded = json.decodeFromString(
                MapSerializer(String.serializer(), TrackSourceOverride.serializer()),
                raw
            )
            synchronized(lock) {
                overrides.clear()
                for ((k, v) in decoded) {
                    val norm = normalizeKey(k) ?: continue
                    if (v.mode != TrackSourceMode.AUTO || !v.customLocalPath.isNullOrBlank()) {
                        overrides[norm] = v
                    }
                }
                syncBypassedTrackIdsLocked()
            }
        } catch (e: Throwable) {
            CoreLogger.w("TrackSourceOverride", "Не удалось прочитать переопределения источников: ${e.message}")
        }
    }

    private fun syncBypassedTrackIdsLocked() {
        val bypassed = overrides.entries
            .filter { it.value.mode == TrackSourceMode.YANDEX_ORIGINAL }
            .map { it.key }
            .toSet()
        repository.fckCensorRegistry.bypassedAudioTrackIds = bypassed
    }

    private fun persistLocked() {
        try {
            val encoded = json.encodeToString(
                MapSerializer(String.serializer(), TrackSourceOverride.serializer()),
                overrides
            )
            savePersistedJson(encoded)
        } catch (e: Throwable) {
            CoreLogger.w("TrackSourceOverride", "Не удалось сохранить переопределения источников: ${e.message}")
        }
    }
}

val LocalTrackSourceManager = staticCompositionLocalOf<TrackSourceOverrideManager?> { null }
val LocalOnSelectTrackSource = staticCompositionLocalOf<((FullTrackInfo) -> Unit)?> { null }

@Composable
fun rememberTrackSourceStatus(
    trackId: String?,
    title: String,
    artist: String,
    albumId: Long? = null,
    activeLocalMatch: LocalTrackResolution? = null
): TrackSourceStatus {
    val manager = LocalTrackSourceManager.current ?: return TrackSourceStatus()
    if (!manager.showBadges) return TrackSourceStatus()
    @Suppress("UNUSED_VARIABLE")
    val version = manager.overrideVersion
    return remember(manager, trackId, title, artist, albumId, activeLocalMatch, version) {
        manager.resolveTrackStatus(
            trackId = trackId,
            title = title,
            artist = artist,
            albumId = albumId,
            activeLocalMatch = activeLocalMatch
        )
    }
}

@Composable
fun rememberTrackSourceStatus(
    track: FullTrackInfo?,
    activeLocalMatch: LocalTrackResolution? = null
): TrackSourceStatus {
    if (track == null) return TrackSourceStatus()
    val artist = remember(track.id, track.artists) {
        track.artists.joinToString(", ") { it.name }
    }
    val trackId = track.resolvedYandexTrackId() ?: track.id
    val albumId = track.albums.firstOrNull()?.id
    return rememberTrackSourceStatus(
        trackId = trackId,
        title = track.title,
        artist = artist,
        albumId = albumId,
        activeLocalMatch = activeLocalMatch
    )
}

/**
 * Реактивный статус локальной подмены («ЛОК») независимо от настройки видимости бейджей,
 * чтобы кнопка скачивания и проверки оффлайн-статуса работали единообразно даже при скрытых бейджах.
 */
@Composable
fun rememberTrackLocalSubstitution(
    track: FullTrackInfo?,
    activeLocalMatch: LocalTrackResolution? = null
): TrackSourceStatus {
    if (track == null) return TrackSourceStatus()
    val manager = LocalTrackSourceManager.current ?: return TrackSourceStatus()
    @Suppress("UNUSED_VARIABLE")
    val version = manager.overrideVersion
    val artist = remember(track.id, track.artists) {
        track.artists.joinToString(", ") { it.name }
    }
    val trackId = track.resolvedYandexTrackId() ?: track.id
    val albumId = track.albums.firstOrNull()?.id
    return remember(manager, trackId, track.title, artist, albumId, activeLocalMatch, version) {
        manager.resolveTrackStatus(
            trackId = trackId,
            title = track.title,
            artist = artist,
            albumId = albumId,
            activeLocalMatch = activeLocalMatch
        )
    }
}
