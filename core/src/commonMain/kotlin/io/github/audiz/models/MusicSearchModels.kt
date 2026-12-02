package io.github.audiz.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class YandexError(
    val name: String? = null,
    val message: String? = null
)

@Serializable
data class YandexMusicResponse(
    val invocationInfo: InvocationInfo? = null,
    val error: YandexError? = null,
    val result: SearchResult? = null
)

@Serializable
data class SearchResult(
    val searchRequestId: String = "",
    val text: String = "",
    val results: List<TypedResult> = emptyList(),
    val bestResults: List<JsonElement> = emptyList()
)

@Serializable
data class TypedResult(
    val type: String,
    val playlist: PlaylistInfo? = null,
    val artist: ArtistInfo? = null,
    val album: AlbumInfo? = null,
    val track: TrackInfo? = null,
    val wave: WaveSearchResultInfo? = null
)

@Serializable
data class WaveSearchResultId(
    val tag: String? = null,
    val type: String? = null
)

@Serializable
data class WaveSearchResultInfo(
    val id: WaveSearchResultId? = null,
    val seeds: List<String> = emptyList(),
    val title: String? = null,
    val subTitle: String? = null,
    val color: String? = null,
    val header: String? = null
)

@Serializable
data class PlaylistInfo(
    val uid: Long,
    val title: String,
    val description: String? = null,
    val trackCount: Int,
    val kind: Long? = null,
    val playlistUuid: String? = null,
    val coverUri: String? = null,
    val revision: Int? = null
)

@Serializable
data class YandexPlaylistDetails(
    val uid: Long,
    val kind: Long,
    val title: String,
    val revision: Int,
    val trackCount: Int,
    val tracks: List<YandexPlaylistTrackItem> = emptyList()
)

@Serializable
data class YandexPlaylistTrackItem(
    val id: String,
    val albumId: Long? = null,
    val title: String = "",
    val artist: String = ""
)

@Serializable
data class ArtistInfo(
    val id: String,
    val name: String,
    val likesCount: Int? = null,
    val genres: List<String> = emptyList(),
    val counts: ArtistCounts? = null,
    val coverUri: String? = null,
    val cover: PersonalPlaylistCover? = null
) {
    val effectiveCoverUri: String?
        get() = coverUri?.takeIf { it.isNotBlank() } ?: cover?.uri?.takeIf { it.isNotBlank() }
}

@Serializable
data class ArtistCounts(
    val tracks: Int? = null,
    val directAlbums: Int? = null
)

@Serializable
data class AlbumInfo(
    val id: Long,
    val title: String,
    val year: Int? = null,
    val trackCount: Int = 0,
    val genre: String? = null,
    val coverUri: String? = null,
    val cover: PersonalPlaylistCover? = null,
    val type: String? = null,
    val artists: List<TrackArtistInfo> = emptyList()
) {
    val effectiveCoverUri: String?
        get() = coverUri?.takeIf { it.isNotBlank() } ?: cover?.uri?.takeIf { it.isNotBlank() }

    val releaseType: AlbumReleaseType
        get() = AlbumReleaseType.fromApi(type)
}

@Serializable
data class TrackInfo(
    val id: String,
    val title: String,
    val durationMs: Long,
    // 🔥 ИСПРАВЛЕНИЕ: Используем TrackArtistInfo вместо ArtistInfo, чтобы избежать конфликта типов (Long vs String)
    val artists: List<TrackArtistInfo> = emptyList(),
    val coverUri: String? = null
) {
    fun toFullTrackInfo(): FullTrackInfo = FullTrackInfo(
        id = id,
        title = title,
        durationMs = durationMs,
        artists = artists.map { FullArtistInfo(id = it.id, name = it.name) },
        coverUri = coverUri
    )
}

// 🔥 ДОБАВЛЕНО: Специальная модель для артистов внутри быстрого поиска треков
@Serializable
data class TrackArtistInfo(
    val id: Long, // 🔥 Здесь строго Long, чтобы парсинг не падал на числах без кавычек
    val name: String,
    val likesCount: Int? = null
)

@Serializable
data class YandexArtistTrackIdsResponse(
    val invocationInfo: InvocationInfo? = null,
    val error: YandexError? = null,
    val result: List<String> = emptyList() // Массив ID треков
)

@Serializable
data class InvocationInfo(
    val reqId: String? = null,
    val hostname: String? = null,
    val execDurationMillis: Int? = null
)

@Serializable
data class YandexTracksDetailsResponse(
    val invocationInfo: InvocationInfo? = null,
    val error: YandexError? = null,
    val result: List<FullTrackInfo> = emptyList()
)

/**
 * Происхождение трека для внутренней логики (лайки/дизлайки/скачивание) и UI-индикации.
 */
enum class TrackOrigin {
    YANDEX_ONLINE,
    YANDEX_DOWNLOADED,
    LOCAL_FILE
}

@Serializable
data class FullTrackInfo(
    val id: String = "",
    val realId: String? = null,
    val title: String = "",
    val version: String? = null,
    val available: Boolean = false,
    val durationMs: Long = 0,
    val artists: List<FullArtistInfo> = emptyList(),
    val albums: List<FullAlbumInfo> = emptyList(),
    val coverUri: String? = null,
    val ogImage: String? = null,
    val yandexTrackId: String? = null
)

val FullTrackInfo.effectiveCoverUri: String?
    get() = coverUri ?: albums.firstOrNull()?.coverUri ?: ogImage

/**
 * Возвращает чистый Yandex trackId, если трек относится к Яндекс Музыке
 * (либо онлайн-трек, либо локально скачанный трек из Яндекса с привязанным yandexTrackId).
 * Для сторонних локальных файлов возвращает null.
 */
fun FullTrackInfo.resolvedYandexTrackId(): String? {
    val explicit = yandexTrackId?.trim()?.removePrefix("local:")?.substringBefore(":")?.takeIf { it.isNotBlank() && !isLocalTrackId(it) }
    if (explicit != null) return explicit
    if (!isLocal) {
        val candidate = id.trim().removePrefix("local:").substringBefore(":").takeIf { it.isNotBlank() && !isLocalTrackId(it) }
        if (candidate != null) return candidate
        val realCandidate = realId?.trim()?.removePrefix("local:")?.substringBefore(":")?.takeIf { it.isNotBlank() && !isLocalTrackId(it) }
        if (realCandidate != null) return realCandidate
    }
    return null
}

/**
 * Проверяет, является ли идентификатор трека ссылкой на локальный файл на устройстве
 * (а не облачным треком Яндекс Музыки).
 */
fun isLocalTrackId(id: String?): Boolean {
    if (id.isNullOrBlank()) return false
    val trimmed = id.trim()
    if (trimmed.startsWith("local:") || trimmed.startsWith("file:") || trimmed.startsWith("/") || trimmed.startsWith("~")) {
        return true
    }
    // Windows absolute path with drive letter (например, C:\... или D:/...)
    if (trimmed.length >= 3 && trimmed[0].isLetter() && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/')) {
        return true
    }
    return false
}

val FullTrackInfo.isLocal: Boolean
    get() = isLocalTrackId(id) || (realId != null && isLocalTrackId(realId))

fun FullTrackInfo.toTrackInfo(): TrackInfo = TrackInfo(
    id = id,
    title = title,
    durationMs = durationMs,
    artists = artists.map { TrackArtistInfo(id = it.id, name = it.name) },
    coverUri = effectiveCoverUri
)

@Serializable
data class FullArtistInfo(
    val id: Long = 0,
    val name: String = "",
    val available: Boolean = false
)

@Serializable
data class FullAlbumInfo(
    val id: Long = 0,
    val title: String = "",
    val year: Int? = null,
    val trackCount: Int = 0,
    val genre: String? = null,
    val coverUri: String? = null
)

enum class AlbumReleaseType(val apiValue: String) {
    ALBUM("album"),
    SINGLE("single"),
    COMPILATION("compilation"),
    OTHER("other");

    companion object {
        fun fromApi(raw: String?): AlbumReleaseType = when (raw?.trim()?.lowercase()) {
            null, "", "album" -> ALBUM
            "single" -> SINGLE
            "compilation" -> COMPILATION
            else -> OTHER
        }
    }
}

@Serializable
data class ArtistAlbumItem(
    val id: Long,
    val title: String,
    val year: Int? = null,
    val trackCount: Int = 0,
    val genre: String? = null,
    val coverUri: String? = null,
    val type: String? = null,
    val artists: List<FullArtistInfo> = emptyList()
) {
    val releaseType: AlbumReleaseType
        get() = AlbumReleaseType.fromApi(type)
}

@Serializable
data class ArtistBriefInfo(
    val id: String,
    val name: String,
    val coverUri: String? = null,
    val genres: List<String> = emptyList(),
    val trackCount: Int? = null,
    val directAlbumsCount: Int? = null,
    val likesCount: Int? = null,
    val popularTracks: List<FullTrackInfo> = emptyList(),
    val albums: List<ArtistAlbumItem> = emptyList()
)

@Serializable
data class ArtistTracksPage(
    val tracks: List<FullTrackInfo> = emptyList(),
    val page: Int = 0,
    val perPage: Int = 50,
    val total: Int? = null
) {
    val hasMore: Boolean
        get() = if (total != null) {
            (page + 1) * perPage < total && tracks.isNotEmpty()
        } else {
            tracks.size >= perPage
        }
}

data class AlbumDetailsWithTracks(
    val album: FullAlbumInfo,
    val artists: List<FullArtistInfo> = emptyList(),
    val volumes: List<List<FullTrackInfo>> = emptyList(),
    val allIds: List<String> = emptyList()
) {
    val flatTracks: List<FullTrackInfo>
        get() = volumes.flatten()
}

@Serializable
data class YandexTrackDownloadInfoResponse(
    val downloadInfo: DownloadInfo
)

@Serializable
data class DownloadInfo(
    val trackId: String,
    val quality: String,
    val codec: String,
    val bitrate: Int,
    val transport: String,
    val key: String,
    val gain: Boolean,
    val urls: List<String>,
    val url: String,
    val realId: String
)

// 🔥 Модель ответа от landing-blocks/collection/* (содержит playlistUuid и список треков)
@Serializable
data class YandexLandingPlaylistResponse(
    val invocationInfo: InvocationInfo? = null,
    val result: LandingPlaylistResult
)

@Serializable
data class LandingPlaylistResult(
    val playlistUuid: String,
    val title: String = "",
    val trackCount: Int = 0,
    val tracks: List<LandingTrackShort> = emptyList()
)

@Serializable
data class LandingTrackShort(
    val id: Long,
    val albumId: Long? = null
)

// 🔥 Модель ответа от /playlist/{uuid} (содержит полный список треков)
@Serializable
data class YandexPlaylistByUuidResponse(
    val invocationInfo: InvocationInfo? = null,
    val result: PlaylistByUuidResult
)

@Serializable
data class PlaylistByUuidResult(
    val playlistUuid: String = "",
    val title: String = "",
    val trackCount: Int = 0,
    val tracks: List<LandingTrackShort> = emptyList()
)

// 🌊 Модели ответов Моей волны (Rotor Radio)
@Serializable
data class RotorSequenceItem(
    val liked: Boolean = false,
    val track: FullTrackInfo? = null
)

@Serializable
data class RotorSessionResponse(
    val radioSessionId: String? = null,
    val batchId: String? = null,
    val sequence: List<RotorSequenceItem> = emptyList(),
    val pumpkin: Boolean = false,
    val terminated: Boolean = false
)

// 🎵 Персональные плейлисты (landing-blocks/personal-playlists)
@Serializable
data class PersonalPlaylistsResponse(
    val items: List<PersonalPlaylistItemWrapper> = emptyList()
)

@Serializable
data class PersonalPlaylistItemWrapper(
    val type: String = "",
    val data: PersonalPlaylistItemData? = null
)

private val ENGLISH_PERSONAL_TITLE_TO_RU = mapOf(
    "playlist of the day" to "Плейлист дня",
    "premiere" to "Премьера",
    "deja vu" to "Дежавю",
    "déjà vu" to "Дежавю",
    "missed likes" to "Тайник",
    "stash" to "Тайник",
    "podcasts of the week" to "Подкасты недели",
    "playlist with alice" to "Плейлист с Алисой",
    "with alice" to "Плейлист с Алисой"
)

@Serializable
data class PersonalPlaylistItemData(
    val playlist: PersonalPlaylistInfo? = null,
    val playlistType: String = "",
    val description: String? = null,
    val notify: Boolean = false,
    val idForFrom: String? = null
) {
    val displayTitle: String get() {
        val rawTitle = playlist?.title?.trim().orEmpty()
        if (rawTitle.isNotBlank()) {
            val localized = ENGLISH_PERSONAL_TITLE_TO_RU[rawTitle.lowercase()]
            if (localized != null) return localized
            return rawTitle
        }
        return when (playlistType) {
            "playlistOfTheDay", "daily" -> "Плейлист дня"
            "recentTracks" -> "Премьера"
            "neverHeard" -> "Дежавю"
            "missedLikes" -> "Тайник"
            "podcasts" -> "Подкасты недели"
            "origin" -> "Плейлист с Алисой"
            else -> "Подборка"
        }
    }

    val displayDescription: String get() {
        val rawDesc = description?.trim().orEmpty()
        if (rawDesc.isNotBlank() && rawDesc.any { it in '\u0400'..'\u04FF' }) {
            return rawDesc
        }
        return when (playlistType) {
            "playlistOfTheDay", "daily" -> "Собрано для вас"
            "recentTracks" -> "Новинки под ваш вкус"
            "neverHeard" -> "Треки, которые могут понравиться"
            "missedLikes" -> "Забытые любимые треки"
            "podcasts" -> "Свежие выпуски для вас"
            "origin" -> "Подборка с Алисой"
            else -> "Собрано для вас"
        }
    }
}

@Serializable
data class PersonalPlaylistInfo(
    val uid: Long = 0L,
    val playlistUuid: String = "",
    val kind: Long = 0L,
    val title: String = "",
    val cover: PersonalPlaylistCover? = null
) {
    val canOpen: Boolean get() = playlistUuid.isNotBlank() || (uid > 0L && kind > 0L)
    val stableKey: String get() = playlistUuid.ifBlank { "${uid}:${kind}" }
}

@Serializable
data class PersonalPlaylistCover(
    val uri: String? = null
)

/**
 * Метаданные прямого аудиопотока для потокового воспроизведения и чанковой загрузки
 */
data class TrackStreamMeta(
    val directUrl: String,
    val aesKey: ByteArray,
    val codec: String,
    val bitrate: Int?,
    val totalSizeBytes: Long
)

