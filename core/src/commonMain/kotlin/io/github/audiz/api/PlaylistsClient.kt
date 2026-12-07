package io.github.audiz.api

import io.github.audiz.models.*
import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

/**
 * 📂 Клиент плейлистов, альбомов, отметок мне нравится/не нравится и истории прослушиваний
 */
class PlaylistsClient(
    private val context: ApiSessionContext,
    private val searchClient: SearchClient? = null,
    private val fckCensorRegistry: FckCensorRegistry = FckCensorRegistry()
) {
    private val client get() = context.client
    private val playlistJson get() = context.json
    private val apiHosts = listOf("api.music.yandex.ru", "api.music.yandex.net")

    private fun HttpRequestBuilder.applyAuthHeaders() {
        with(context) { applyAuthHeaders() }
    }

    private suspend fun postWithHostFallback(
        path: String,
        block: HttpRequestBuilder.() -> Unit = {}
    ): HttpResponse? {
        var lastResponse: HttpResponse? = null
        for (host in apiHosts) {
            try {
                val url = "https://$host$path"
                val response = client.post(url) {
                    applyAuthHeaders()
                    block()
                }
                if (response.status.value in 200..299) {
                    return response
                }
                lastResponse = response
                println("PlaylistsClient: $host вернул HTTP ${response.status} для $path, пробуем фолбэк...")
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                println("PlaylistsClient: Ошибка запроса к $host$path: ${e.message}")
            }
        }
        return lastResponse
    }

    private suspend fun getWithHostFallback(
        path: String,
        block: HttpRequestBuilder.() -> Unit = {}
    ): HttpResponse? {
        var lastResponse: HttpResponse? = null
        for (host in apiHosts) {
            try {
                val url = "https://$host$path"
                val response = client.get(url) {
                    applyAuthHeaders()
                    block()
                }
                if (response.status.value in 200..299) {
                    return response
                }
                lastResponse = response
                println("PlaylistsClient: $host вернул HTTP ${response.status} для GET $path, пробуем фолбэк...")
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                println("PlaylistsClient: Ошибка GET запроса к $host$path: ${e.message}")
            }
        }
        return lastResponse
    }

    /**
     * ❤️ Добавить трек в избранное (лайк)
     * POST /users/{userId}/likes/tracks/add?track-id={cleanKey}
     * Фолбэк: POST /users/{userId}/likes/tracks/add-multiple (с track-ids) и резервный хост .net
     */
    suspend fun likeTrack(trackIdWithAlbum: String): Boolean {
        val userId = context.getUserId()
        if (userId.isNullOrBlank()) {
            println("PlaylistsClient: Не удалось поставить лайк: userId неизвестен")
            return false
        }
        val cleanTrackId = trackIdWithAlbum.removePrefix("local:").substringBefore(":")
        val albumPart = trackIdWithAlbum.removePrefix("local:").substringAfter(":", "").toLongOrNull()
        val trackKey = if (albumPart != null && albumPart > 0) "$cleanTrackId:$albumPart" else cleanTrackId

        val addResp = postWithHostFallback("/users/$userId/likes/tracks/add") {
            parameter("track-id", trackKey)
        }
        if (addResp != null && addResp.status.value in 200..299) {
            println("PlaylistsClient: Лайк отправлен (track-id=$trackKey) -> статус ${addResp.status}")
            return true
        }
        val multiResp = postWithHostFallback("/users/$userId/likes/tracks/add-multiple") {
            parameter("track-ids", cleanTrackId)
        }
        val ok = multiResp != null && multiResp.status.value in 200..299
        println("PlaylistsClient: Фолбэк лайка (add-multiple?track-ids=$cleanTrackId) -> статус ${multiResp?.status}")
        return ok
    }

    /**
     * 💔 Удалить трек из избранного
     * POST /users/{userId}/likes/tracks/remove?track-ids={cleanTrackId}
     * Фолбэк: POST /users/{userId}/likes/tracks/{cleanTrackId}/remove и резервный хост .net
     */
    suspend fun unlikeTrack(trackIdWithAlbum: String): Boolean {
        val userId = context.getUserId()
        if (userId.isNullOrBlank()) {
            println("PlaylistsClient: Не удалось снять лайк: userId неизвестен")
            return false
        }
        val cleanTrackId = trackIdWithAlbum.removePrefix("local:").substringBefore(":")
        val removeResp = postWithHostFallback("/users/$userId/likes/tracks/remove") {
            parameter("track-ids", cleanTrackId)
            parameter("track-id", cleanTrackId)
        }
        if (removeResp != null && removeResp.status.value in 200..299) {
            println("PlaylistsClient: Лайк снят (track-ids=$cleanTrackId) -> статус ${removeResp.status}")
            return true
        }
        val pathResp = postWithHostFallback("/users/$userId/likes/tracks/$cleanTrackId/remove")
        val ok = pathResp != null && pathResp.status.value in 200..299
        println("PlaylistsClient: Фолбэк снятия лайка ($cleanTrackId/remove) -> статус ${pathResp?.status}")
        return ok
    }

    /**
     * 💔 Добавить трек в дизлайки
     * POST /users/{userId}/dislikes/tracks/add?track-id={trackKey}
     */
    suspend fun dislikeTrack(trackIdWithAlbum: String): Boolean {
        val userId = context.getUserId()
        if (userId.isNullOrBlank()) {
            println("PlaylistsClient: Не удалось поставить дизлайк: userId неизвестен")
            return false
        }
        val cleanTrackId = trackIdWithAlbum.removePrefix("local:").substringBefore(":")
        val albumPart = trackIdWithAlbum.removePrefix("local:").substringAfter(":", "").toLongOrNull()
        val trackKey = if (albumPart != null && albumPart > 0) "$cleanTrackId:$albumPart" else cleanTrackId

        val addResp = postWithHostFallback("/users/$userId/dislikes/tracks/add") {
            parameter("track-id", trackKey)
        }
        if (addResp != null && addResp.status.value in 200..299) {
            println("PlaylistsClient: Дизлайк отправлен (track-id=$trackKey) -> статус ${addResp.status}")
            return true
        }
        val fallbackResp = postWithHostFallback("/users/$userId/dislikes/tracks/add") {
            parameter("track-id", cleanTrackId)
        }
        val ok = fallbackResp != null && fallbackResp.status.value in 200..299
        println("PlaylistsClient: Фолбэк дизлайка (track-id=$cleanTrackId) -> статус ${fallbackResp?.status}")
        return ok
    }

    /**
     * 🤍 Снять дизлайк с трека
     * POST /users/{userId}/dislikes/tracks/remove?track-ids={cleanTrackId}
     * Фолбэк: POST /users/{userId}/dislikes/tracks/{cleanTrackId}/remove
     */
    suspend fun undislikeTrack(trackIdWithAlbum: String): Boolean {
        val userId = context.getUserId()
        if (userId.isNullOrBlank()) {
            println("PlaylistsClient: Не удалось снять дизлайк: userId неизвестен")
            return false
        }
        val cleanTrackId = trackIdWithAlbum.removePrefix("local:").substringBefore(":")
        val removeResp = postWithHostFallback("/users/$userId/dislikes/tracks/remove") {
            parameter("track-ids", cleanTrackId)
            parameter("track-id", cleanTrackId)
        }
        if (removeResp != null && removeResp.status.value in 200..299) {
            println("PlaylistsClient: Дизлайк снят (track-ids=$cleanTrackId) -> статус ${removeResp.status}")
            return true
        }
        val pathResp = postWithHostFallback("/users/$userId/dislikes/tracks/$cleanTrackId/remove")
        val ok = pathResp != null && pathResp.status.value in 200..299
        println("PlaylistsClient: Фолбэк снятия дизлайка ($cleanTrackId/remove) -> статус ${pathResp?.status}")
        return ok
    }

    /**
     * 🚫 Получить список ID дизлайкнутых треков аккаунта
     * GET /users/{userId}/dislikes/tracks
     */
    suspend fun getDislikedTrackIds(): List<String> {
        val userId = context.getUserId() ?: return emptyList()
        return try {
            val response = getWithHostFallback("/users/$userId/dislikes/tracks") ?: return emptyList()
            if (response.status.value !in 200..299) return emptyList()
            val rawText = response.bodyAsText()
            val root = playlistJson.parseToJsonElement(rawText).jsonObject
            val resultElem = root["result"] ?: return emptyList()
            val tracksArray: JsonArray = when (resultElem) {
                is JsonArray -> resultElem
                is JsonObject -> {
                    resultElem["library"]?.jsonObject?.get("tracks")?.jsonArray
                        ?: resultElem["tracks"]?.jsonArray
                        ?: JsonArray(emptyList())
                }
                else -> JsonArray(emptyList())
            }
            tracksArray.mapNotNull { elem ->
                when (elem) {
                    is JsonPrimitive -> elem.content.removePrefix("local:").substringBefore(":").takeIf { it.isNotBlank() }
                    is JsonObject -> {
                        val rawId = elem["id"]?.jsonPrimitive?.content
                            ?: elem["trackId"]?.jsonPrimitive?.content
                            ?: elem["track"]?.jsonObject?.get("id")?.jsonPrimitive?.content
                        rawId?.removePrefix("local:")?.substringBefore(":")?.takeIf { it.isNotBlank() }
                    }
                    else -> null
                }
            }.distinct()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            println("PlaylistsClient: Ошибка загрузки списка дизлайков: ${e.message}")
            emptyList()
        }
    }

    /**
     * 🔥 Получаем playlistUuid из landing-blocks/collection/playlist-with-likes
     */
    suspend fun getLikesPlaylistUuid(): String {
        val rawText: String = client.get(ApiUrls.LANDING_LIKES_URL) {
            applyAuthHeaders()
        }.bodyAsText()

        val json = Json { ignoreUnknownKeys = true }
        val root = json.parseToJsonElement(rawText).jsonObject
        val result = root["result"]?.jsonObject
            ?: throw Exception("Нет поля 'result' в ответе landing-blocks")
        val playlist = result["playlist"]?.jsonObject
            ?: throw Exception("Нет поля 'playlist' в result. Ключи: ${result.keys}")
        val uuid = playlist["playlistUuid"]?.jsonPrimitive?.content
            ?: throw Exception("Нет поля 'playlistUuid' в playlist. Ключи: ${playlist.keys}")
        return uuid
    }

    /**
     * ⚡ Быстрая загрузка плейлиста по UUID с получением полных метаданных треков за один запрос
     * GET https://api.music.yandex.ru/playlist/{uuid}?richTracks=true
     */
    suspend fun getPlaylistWithTracksByUuid(uuid: String): Pair<List<String>, List<FullTrackInfo>> {
        val rawText: String = client.get("${ApiUrls.PLAYLIST_BY_UUID_URL}/$uuid") {
            applyAuthHeaders()
            parameter("resumeStream", false)
            parameter("richTracks", true)
        }.bodyAsText()

        val root = playlistJson.parseToJsonElement(rawText).jsonObject
        val playlistObj = root["result"]?.jsonObject ?: root
        val tracksArray = playlistObj["tracks"]?.jsonArray
            ?: throw Exception("Нет поля 'tracks' в ответе playlist/$uuid. Ключи: ${playlistObj.keys}")

        val allIds = mutableListOf<String>()
        val richTracks = mutableListOf<FullTrackInfo>()

        for (elem in tracksArray) {
            val obj = elem.jsonObject
            val trackElem = obj["track"]
            val id = obj["id"]?.jsonPrimitive?.content
                ?: (trackElem as? JsonObject)?.get("id")?.jsonPrimitive?.content
            if (!id.isNullOrBlank()) {
                allIds.add(id)
            }
            if (trackElem is JsonObject) {
                try {
                    val fullTrack = playlistJson.decodeFromJsonElement(FullTrackInfo.serializer(), trackElem)
                    val effectiveId = if (fullTrack.id.isNotBlank()) fullTrack.id else (id ?: "")
                    val directCoverUri = trackElem["coverUri"]?.jsonPrimitive?.content
                        ?: trackElem["ogImage"]?.jsonPrimitive?.content
                        ?: (trackElem["albums"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonObject)?.get("coverUri")?.jsonPrimitive?.content }
                    val resolvedTrack = if (fullTrack.coverUri.isNullOrBlank() && !directCoverUri.isNullOrBlank()) {
                        fullTrack.copy(id = effectiveId, coverUri = directCoverUri)
                    } else if (fullTrack.id.isBlank()) {
                        fullTrack.copy(id = effectiveId)
                    } else fullTrack
                    if (effectiveId.isNotBlank()) {
                        richTracks.add(fckCensorRegistry.spoofFullTrackInfo(resolvedTrack))
                    }
                } catch (e: Exception) {
                    println("PlaylistsClient: Не удалось распарсить rich-трек: ${e.message}")
                }
            }
        }
        val rawTrackIds = playlistObj["trackIds"]?.jsonArray
        val allIdsFromTrackIds = rawTrackIds?.mapNotNull { elem ->
            when (elem) {
                is JsonPrimitive -> elem.content.takeIf { it.isNotBlank() }
                is JsonObject -> elem["id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                else -> null
            }
        }
        val finalAllIds = if (!allIdsFromTrackIds.isNullOrEmpty()) allIdsFromTrackIds else allIds
        return Pair(finalAllIds, richTracks)
    }

    /**
     * Получаем список ID треков из /playlist/{uuid}
     */
    suspend fun getPlaylistTrackIdsByUuid(uuid: String): List<String> {
        val rawText: String = client.get("${ApiUrls.PLAYLIST_BY_UUID_URL}/$uuid") {
            applyAuthHeaders()
            parameter("resumeStream", false)
            parameter("richTracks", false)
        }.bodyAsText()

        val json = Json { ignoreUnknownKeys = true }
        val root = json.parseToJsonElement(rawText).jsonObject
        val playlistObj = root["result"]?.jsonObject ?: root
        val tracks = playlistObj["tracks"]?.jsonArray
            ?: throw Exception("Нет поля 'tracks' в ответе playlist/$uuid. Ключи: ${playlistObj.keys}")
        return tracks.mapNotNull {
            it.jsonObject["id"]?.jsonPrimitive?.content
                ?: it.jsonObject["track"]?.jsonObject?.get("id")?.jsonPrimitive?.content
        }
    }

    /**
     * ⚡ Быстрая загрузка плейлиста пользователя с получением полных метаданных треков за один запрос
     * GET https://api.music.yandex.ru/users/{uid}/playlists/{kind}?richTracks=true
     */
    suspend fun getPlaylistWithTracksByUidKind(uid: Long, kind: Long): Pair<List<String>, List<FullTrackInfo>> {
        val url = "https://api.music.yandex.ru/users/$uid/playlists/$kind"
        val rawText: String = client.get(url) {
            applyAuthHeaders()
            parameter("resumeStream", false)
            parameter("richTracks", true)
        }.bodyAsText()

        val root = playlistJson.parseToJsonElement(rawText).jsonObject
        val playlistObj = root["result"]?.jsonObject ?: root
        val tracksArray = playlistObj["tracks"]?.jsonArray
            ?: throw Exception("Нет поля 'tracks' в ответе $url. Ключи: ${playlistObj.keys}")

        val allIds = mutableListOf<String>()
        val richTracks = mutableListOf<FullTrackInfo>()

        for (elem in tracksArray) {
            val obj = elem.jsonObject
            val trackElem = obj["track"]
            val id = obj["id"]?.jsonPrimitive?.content
                ?: (trackElem as? JsonObject)?.get("id")?.jsonPrimitive?.content
            if (!id.isNullOrBlank()) {
                allIds.add(id)
            }
            if (trackElem is JsonObject) {
                try {
                    val fullTrack = playlistJson.decodeFromJsonElement(FullTrackInfo.serializer(), trackElem)
                    val effectiveId = if (fullTrack.id.isNotBlank()) fullTrack.id else (id ?: "")
                    val directCoverUri = trackElem["coverUri"]?.jsonPrimitive?.content
                        ?: trackElem["ogImage"]?.jsonPrimitive?.content
                        ?: (trackElem["albums"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonObject)?.get("coverUri")?.jsonPrimitive?.content }
                    val resolvedTrack = if (fullTrack.coverUri.isNullOrBlank() && !directCoverUri.isNullOrBlank()) {
                        fullTrack.copy(id = effectiveId, coverUri = directCoverUri)
                    } else if (fullTrack.id.isBlank()) {
                        fullTrack.copy(id = effectiveId)
                    } else fullTrack
                    if (effectiveId.isNotBlank()) {
                        richTracks.add(fckCensorRegistry.spoofFullTrackInfo(resolvedTrack))
                    }
                } catch (e: Exception) {
                    println("PlaylistsClient: Не удалось распарсить rich-трек: ${e.message}")
                }
            }
        }
        val rawTrackIds = playlistObj["trackIds"]?.jsonArray
        val allIdsFromTrackIds = rawTrackIds?.mapNotNull { elem ->
            when (elem) {
                is JsonPrimitive -> elem.content.takeIf { it.isNotBlank() }
                is JsonObject -> elem["id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                else -> null
            }
        }
        val finalAllIds = if (!allIdsFromTrackIds.isNullOrEmpty()) allIdsFromTrackIds else allIds
        return Pair(finalAllIds, richTracks)
    }

    /**
     * 💿 Получение полной информации об альбоме и его треках по дискам (volumes)
     * GET https://api.music.yandex.ru/albums/{albumId}/with-tracks
     */
    suspend fun getAlbumDetailsWithTracks(albumId: Long): AlbumDetailsWithTracks {
        val response = getWithHostFallback("/albums/$albumId/with-tracks")
        if (response == null) {
            fckCensorRegistry.synthesizeAlbumDetailsWithTracks(albumId)?.let { return it }
            throw IllegalStateException("Не удалось загрузить альбом (ошибка сети)")
        }
        if (response.status == HttpStatusCode.Unauthorized) {
            throw IllegalStateException("Требуется авторизация. Пожалуйста, укажите OAuth токен в настройках приложения.")
        }
        if (response.status.value !in 200..299) {
            fckCensorRegistry.synthesizeAlbumDetailsWithTracks(albumId)?.let { return it }
            throw IllegalStateException("Ошибка загрузки альбома (HTTP ${response.status.value})")
        }
        val rawText = response.bodyAsText()
        val parsed = parseAlbumDetailsWithTracks(rawText, albumId, playlistJson)
        if (!fckCensorRegistry.isActive()) return parsed

        val existingIds = parsed.volumes.flatten().mapTo(HashSet()) {
            FckCensorDatabase.cleanTrackId(it.id) ?: it.id
        }
        val missingIds = fckCensorRegistry.collectMissingAlbumTrackIds(albumId, existingIds)
        val sc = searchClient
        val extraFetched = if (missingIds.isNotEmpty() && sc != null) {
            runCatching {
                sc.getTracksDetails(missingIds).result.associateBy {
                    FckCensorDatabase.cleanTrackId(it.id) ?: it.id
                }
            }.getOrDefault(emptyMap())
        } else {
            emptyMap()
        }
        return fckCensorRegistry.spoofAlbumDetailsWithTracks(parsed, extraFetchedTracks = extraFetched)
    }

    /**
     * 💿 Получение треков альбома
     * GET https://api.music.yandex.ru/albums/{albumId}/with-tracks
     */
    suspend fun getAlbumWithTracks(albumId: Long): Pair<List<String>, List<FullTrackInfo>> {
        val details = getAlbumDetailsWithTracks(albumId)
        return Pair(details.allIds, details.flatTracks)
    }

    /**
     * 🎵 Получаем список ID треков плейлиста по uid владельца и kind
     * GET https://api.music.yandex.ru/users/{uid}/playlists/{kind}
     */
    suspend fun getPlaylistTrackIds(uid: Long, kind: Long): List<String> {
        val url = "https://api.music.yandex.ru/users/$uid/playlists/$kind"
        val rawText: String = client.get(url) {
            applyAuthHeaders()
            parameter("resumeStream", false)
            parameter("richTracks", false)
        }.bodyAsText()

        val json = Json { ignoreUnknownKeys = true }
        val root = json.parseToJsonElement(rawText).jsonObject
        val playlistObj = root["result"]?.jsonObject ?: root
        val tracks = playlistObj["tracks"]?.jsonArray
            ?: throw Exception("Нет поля 'tracks' в ответе $url. Ключи: ${playlistObj.keys}")
        return tracks.mapNotNull {
            it.jsonObject["id"]?.jsonPrimitive?.content
                ?: it.jsonObject["track"]?.jsonObject?.get("id")?.jsonPrimitive?.content
        }
    }

    /**
     * 🎵 Получаем персональные плейлисты пользователя (Плейлист дня, Премьера, Дежавю и др.)
     * GET https://api.music.yandex.ru/landing-blocks/personal-playlists
     */
    suspend fun getPersonalPlaylists(): List<PersonalPlaylistItemData> = PersonalPlaylistLoader { url ->
        val response = client.get(url) {
            applyAuthHeaders()
            timeout { requestTimeoutMillis = 8_000L }
        }
        if (response.status.isSuccess()) response.bodyAsText() else null
    }.load()

    /**
     * 🎵 Получаем пользовательские плейлисты из аккаунта Яндекс Музыки
     * GET https://api.music.yandex.ru/users/{uid}/playlists/list
     */
    suspend fun getUserPlaylists(): List<PlaylistInfo> {
        val uid = context.getAccountUid() ?: context.cachedUserId ?: return emptyList()
        val url = "${ApiUrls.USER_PLAYLISTS_BASE_URL}/$uid/playlists/list"
        return try {
            val response: HttpResponse = client.get(url) {
                applyAuthHeaders()
            }
            if (response.status.value !in 200..299) {
                println("PlaylistsClient: Ошибка получения пользовательских плейлистов: статус ${response.status}")
                return emptyList()
            }
            val rawText = response.bodyAsText()
            val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
            val root = json.parseToJsonElement(rawText).jsonObject
            val array = root["result"]?.jsonArray ?: return emptyList()
            array.mapNotNull { elem ->
                try {
                    val obj = elem.jsonObject
                    val ownerObj = obj["owner"]?.jsonObject
                    val pUid = obj["uid"]?.jsonPrimitive?.content?.toLongOrNull()
                        ?: ownerObj?.get("uid")?.jsonPrimitive?.content?.toLongOrNull()
                        ?: uid.toLongOrNull()
                        ?: 0L
                    val kind = obj["kind"]?.jsonPrimitive?.content?.toLongOrNull()
                    val title = obj["title"]?.jsonPrimitive?.content ?: "Без названия"
                    val description = obj["description"]?.jsonPrimitive?.content
                    val trackCount = obj["trackCount"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    val uuid = obj["playlistUuid"]?.jsonPrimitive?.content
                    val coverObj = obj["cover"]?.jsonObject
                    val coverUri = coverObj?.get("uri")?.jsonPrimitive?.content
                    val revision = obj["revision"]?.jsonPrimitive?.content?.toIntOrNull()
                    PlaylistInfo(
                        uid = pUid,
                        title = title,
                        description = description,
                        trackCount = trackCount,
                        kind = kind,
                        playlistUuid = uuid,
                        coverUri = coverUri,
                        revision = revision
                    )
                } catch (e: Exception) {
                    println("PlaylistsClient: Ошибка разбора плейлиста: ${e.message}")
                    null
                }
            }
        } catch (e: Exception) {
            println("PlaylistsClient: Исключение при получении плейлистов пользователя: ${e.message}")
            emptyList()
        }
    }

    /**
     * 📋 Получить детальную информацию о плейлисте пользователя (с актуальной ревизией и списком треков)
     * GET https://api.music.yandex.ru/users/{uid}/playlists/{kind}?richTracks=true
     */
    suspend fun getPlaylistDetails(uid: Long, kind: Long): YandexPlaylistDetails? {
        val effectiveUid = if (uid > 0L) uid.toString() else (context.getAccountUid() ?: context.cachedUserId ?: uid.toString())
        val url = "${ApiUrls.USER_PLAYLISTS_BASE_URL}/$effectiveUid/playlists/$kind"
        return try {
            val response: HttpResponse = client.get(url) {
                applyAuthHeaders()
                parameter("resumeStream", false)
                parameter("richTracks", true)
            }
            if (response.status.value !in 200..299) {
                println("PlaylistsClient: Ошибка getPlaylistDetails $url: статус ${response.status}")
                return null
            }
            val rawText = response.bodyAsText()
            val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
            val root = json.parseToJsonElement(rawText).jsonObject
            val pObj = root["result"]?.jsonObject ?: root
            val revision = pObj["revision"]?.jsonPrimitive?.content?.toIntOrNull() ?: 1
            val trackCount = pObj["trackCount"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
            val title = pObj["title"]?.jsonPrimitive?.content ?: "Плейлист"
            val tracksArray = pObj["tracks"]?.jsonArray ?: JsonArray(emptyList())
            val items = tracksArray.mapNotNull { elem ->
                try {
                    val obj = elem.jsonObject
                    val trackObj = obj["track"]?.jsonObject
                    val id = obj["id"]?.jsonPrimitive?.content
                        ?: trackObj?.get("id")?.jsonPrimitive?.content
                        ?: return@mapNotNull null
                    val albumId = obj["albumId"]?.jsonPrimitive?.content?.toLongOrNull()
                        ?: trackObj?.get("albums")?.jsonArray?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.content?.toLongOrNull()
                    val trackTitle = trackObj?.get("title")?.jsonPrimitive?.content ?: ""
                    val artistName = trackObj?.get("artists")?.jsonArray?.firstOrNull()?.jsonObject?.get("name")?.jsonPrimitive?.content ?: ""
                    YandexPlaylistTrackItem(
                        id = id,
                        albumId = albumId,
                        title = trackTitle,
                        artist = artistName
                    )
                } catch (e: Exception) {
                    null
                }
            }
            YandexPlaylistDetails(
                uid = uid,
                kind = kind,
                title = title,
                revision = revision,
                trackCount = trackCount,
                tracks = items
            )
        } catch (e: Exception) {
            println("PlaylistsClient: Ошибка getPlaylistDetails: ${e.message}")
            null
        }
    }

    /**
     * ➕ Добавить трек в персональный плейлист Яндекс Музыки
     * POST https://api.music.yandex.ru/users/{uid}/playlists/{kind}/change
     */
    suspend fun addTrackToPlaylist(kind: Long, trackId: String, albumId: Long? = null): Boolean {
        val uid = context.getAccountUid() ?: context.cachedUserId ?: return false
        val numericUid = uid.toLongOrNull() ?: 0L
        var cleanTrackId = trackId.removePrefix("local:")
        var resolvedAlbumId = albumId

        if (cleanTrackId.contains(":")) {
            val parts = cleanTrackId.split(":")
            cleanTrackId = parts[0]
            if (resolvedAlbumId == null || resolvedAlbumId <= 0L) {
                resolvedAlbumId = parts.getOrNull(1)?.toLongOrNull()
            }
        }

        if (cleanTrackId.toLongOrNull() != null && (resolvedAlbumId == null || resolvedAlbumId <= 0L)) {
            try {
                val sc = searchClient ?: SearchClient(context)
                val details = sc.getTracksDetails(listOf(cleanTrackId))
                val firstTrack = details.result.firstOrNull()
                resolvedAlbumId = firstTrack?.albums?.firstOrNull()?.id
            } catch (e: Exception) {
                println("PlaylistsClient: Не удалось получить albumId для трека $cleanTrackId: ${e.message}")
            }
        }

        val details = getPlaylistDetails(numericUid, kind)
        val revision = details?.revision ?: 1

        if (details != null && details.tracks.any { it.id == cleanTrackId }) {
            println("PlaylistsClient: Трек $cleanTrackId уже есть в плейлисте $kind")
            return true
        }

        val url = "${ApiUrls.USER_PLAYLISTS_BASE_URL}/$uid/playlists/$kind/change"
        val albumPart = if (resolvedAlbumId != null && resolvedAlbumId > 0L) """, "albumId": $resolvedAlbumId""" else ""
        val idValue = if (cleanTrackId.toLongOrNull() != null) cleanTrackId else "\"$cleanTrackId\""
        val diff = """[{"op": "insert", "at": 0, "tracks": [{"id": $idValue$albumPart}]}]"""
        println("PlaylistsClient: Добавление трека в плейлист $kind (rev: $revision, diff: $diff)")

        return try {
            val response: HttpResponse = client.submitForm(
                url = url,
                formParameters = Parameters.build {
                    append("kind", kind.toString())
                    append("revision", revision.toString())
                    append("diff", diff)
                }
            ) {
                applyAuthHeaders()
            }
            val body = response.bodyAsText()
            val status = response.status.value in 200..299
            println("PlaylistsClient: Ответ добавления в плейлист: ${response.status} ($body)")

            if (!status && body.contains("revision", ignoreCase = true)) {
                val freshDetails = getPlaylistDetails(numericUid, kind)
                val freshRevision = freshDetails?.revision
                if (freshRevision != null && freshRevision != revision) {
                    println("PlaylistsClient: Повторяем добавление с актуальной ревизией: $freshRevision")
                    val retryResp: HttpResponse = client.submitForm(
                        url = url,
                        formParameters = Parameters.build {
                            append("kind", kind.toString())
                            append("revision", freshRevision.toString())
                            append("diff", diff)
                        }
                    ) {
                        applyAuthHeaders()
                    }
                    val retryStatus = retryResp.status.value in 200..299
                    val retryBody = retryResp.bodyAsText()
                    println("PlaylistsClient: Ответ повторного добавления: ${retryResp.status} ($retryBody)")
                    return retryStatus
                }
            }
            status
        } catch (e: Exception) {
            println("PlaylistsClient: Ошибка добавления трека в плейлист: ${e.message}")
            false
        }
    }

    /**
     * 🗑️ Удалить трек из персонального плейлиста Яндекс Музыки
     * POST https://api.music.yandex.ru/users/{uid}/playlists/{kind}/change
     */
    suspend fun removeTrackFromPlaylist(kind: Long, trackId: String): Boolean {
        val uid = context.getAccountUid() ?: context.cachedUserId ?: return false
        val numericUid = uid.toLongOrNull() ?: 0L
        val cleanTrackId = trackId.removePrefix("local:").substringBefore(":")

        val details = getPlaylistDetails(numericUid, kind) ?: return false
        val index = details.tracks.indexOfFirst { it.id == cleanTrackId }
        if (index < 0) {
            println("PlaylistsClient: Трек $cleanTrackId не найден в плейлисте $kind")
            return false
        }

        val url = "${ApiUrls.USER_PLAYLISTS_BASE_URL}/$uid/playlists/$kind/change"
        val diff = """[{"op": "delete", "from": $index, "to": ${index + 1}}]"""
        println("PlaylistsClient: Удаление трека $cleanTrackId (индекс $index) из плейлиста $kind (rev: ${details.revision}, diff: $diff)")

        return try {
            val response: HttpResponse = client.submitForm(
                url = url,
                formParameters = Parameters.build {
                    append("kind", kind.toString())
                    append("revision", details.revision.toString())
                    append("diff", diff)
                }
            ) {
                applyAuthHeaders()
            }
            val body = response.bodyAsText()
            val status = response.status.value in 200..299
            println("PlaylistsClient: Ответ удаления из плейлиста: ${response.status} ($body)")

            if (!status && body.contains("revision", ignoreCase = true)) {
                val freshDetails = getPlaylistDetails(numericUid, kind)
                val freshIndex = freshDetails?.tracks?.indexOfFirst { it.id == cleanTrackId } ?: -1
                val freshRev = freshDetails?.revision
                if (freshRev != null && freshIndex >= 0) {
                    println("PlaylistsClient: Повторяем удаление с ревизией $freshRev (индекс $freshIndex)")
                    val retryDiff = """[{"op": "delete", "from": $freshIndex, "to": ${freshIndex + 1}}]"""
                    val retryResp: HttpResponse = client.submitForm(
                        url = url,
                        formParameters = Parameters.build {
                            append("kind", kind.toString())
                            append("revision", freshRev.toString())
                            append("diff", retryDiff)
                        }
                    ) {
                        applyAuthHeaders()
                    }
                    val retryStatus = retryResp.status.value in 200..299
                    val retryBody = retryResp.bodyAsText()
                    println("PlaylistsClient: Ответ повторного удаления: ${retryResp.status} ($retryBody)")
                    return retryStatus
                }
            }
            status
        } catch (e: Exception) {
            println("PlaylistsClient: Ошибка удаления трека из плейлиста: ${e.message}")
            false
        }
    }

    /**
     * ➕ Создать новый плейлист в аккаунте Яндекс Музыки
     * POST https://api.music.yandex.ru/users/{uid}/playlists/create
     */
    suspend fun createPlaylist(title: String, visibility: String = "public"): PlaylistInfo? {
        val uid = context.getAccountUid() ?: context.cachedUserId ?: return null
        val cleanTitle = title.trim().ifBlank { "Новый плейлист" }
        val url = "${ApiUrls.USER_PLAYLISTS_BASE_URL}/$uid/playlists/create"
        println("PlaylistsClient: Создание плейлиста в аккаунте '$cleanTitle'")
        return try {
            val response: HttpResponse = client.submitForm(
                url = url,
                formParameters = Parameters.build {
                    append("title", cleanTitle)
                    append("visibility", visibility)
                }
            ) {
                applyAuthHeaders()
            }
            if (response.status.value !in 200..299) {
                println("PlaylistsClient: Ошибка создания плейлиста: статус ${response.status}")
                return null
            }
            val rawText = response.bodyAsText()
            val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
            val root = json.parseToJsonElement(rawText).jsonObject
            val obj = root["result"]?.jsonObject ?: return null
            val kind = obj["kind"]?.jsonPrimitive?.content?.toLongOrNull()
            val pTitle = obj["title"]?.jsonPrimitive?.content ?: cleanTitle
            val desc = obj["description"]?.jsonPrimitive?.content
            val uuid = obj["playlistUuid"]?.jsonPrimitive?.content
            val coverUri = obj["cover"]?.jsonObject?.get("uri")?.jsonPrimitive?.content
            val revision = obj["revision"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
            PlaylistInfo(
                uid = uid.toLongOrNull() ?: 0L,
                title = pTitle,
                description = desc,
                trackCount = 0,
                kind = kind,
                playlistUuid = uuid,
                coverUri = coverUri,
                revision = revision
            )
        } catch (e: Exception) {
            println("PlaylistsClient: Ошибка создания плейлиста: ${e.message}")
            null
        }
    }

    /**
     * ✏️ Переименовать персональный плейлист в аккаунте Яндекс Музыки
     * POST https://api.music.yandex.ru/users/{uid}/playlists/{kind}/name?value={new_title}
     */
    suspend fun renamePlaylist(kind: Long, newTitle: String, uid: Long? = null): PlaylistInfo? {
        val targetUid = (if (uid != null && uid > 0L) uid.toString() else null)
            ?: context.getAccountUid() ?: context.cachedUserId ?: return null
        val cleanTitle = newTitle.trim().ifBlank { "Плейлист" }
        val url = "${ApiUrls.USER_PLAYLISTS_BASE_URL}/$targetUid/playlists/$kind/name"
        println("PlaylistsClient: Переименование плейлиста $kind в '$cleanTitle' (uid: $targetUid)")
        return try {
            val response: HttpResponse = client.post(url) {
                parameter("value", cleanTitle)
                applyAuthHeaders()
            }
            if (response.status.value !in 200..299) {
                println("PlaylistsClient: Ошибка переименования плейлиста: статус ${response.status} (${response.bodyAsText()})")
                return null
            }
            val rawText = response.bodyAsText()
            println("PlaylistsClient: Ответ переименования плейлиста: $rawText")
            val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
            val root = json.parseToJsonElement(rawText).jsonObject
            val obj = root["result"]?.jsonObject ?: root
            val pKind = obj["kind"]?.jsonPrimitive?.content?.toLongOrNull() ?: kind
            val pTitle = obj["title"]?.jsonPrimitive?.content ?: cleanTitle
            val desc = obj["description"]?.jsonPrimitive?.content
            val uuid = obj["playlistUuid"]?.jsonPrimitive?.content
            val coverObj = obj["cover"]?.jsonObject
            val coverUri = coverObj?.get("uri")?.jsonPrimitive?.content
                ?: coverObj?.get("itemsUri")?.jsonArray?.firstOrNull()?.jsonPrimitive?.content
                ?: obj["ogImage"]?.jsonPrimitive?.content
            val revision = obj["revision"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
            val trackCount = obj["trackCount"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
            val pUid = obj["uid"]?.jsonPrimitive?.content?.toLongOrNull()
                ?: targetUid.toLongOrNull()
                ?: 0L
            PlaylistInfo(
                uid = pUid,
                title = pTitle,
                description = desc,
                trackCount = trackCount,
                kind = pKind,
                playlistUuid = uuid,
                coverUri = coverUri,
                revision = revision
            )
        } catch (e: Exception) {
            println("PlaylistsClient: Ошибка переименования плейлиста: ${e.message}")
            null
        }
    }

    /**
     * 🔥 Получаем историю прослушивания (уникальные ID треков)
     */
    suspend fun getHistoryTrackIds(): List<String> {
        val rawText: String = client.get(ApiUrls.HISTORY_URL) {
            applyAuthHeaders()
            parameter("fullModelsCount", 25)
        }.bodyAsText()

        val json = Json { ignoreUnknownKeys = true }
        val root = json.parseToJsonElement(rawText).jsonObject
        val result = root["result"]?.jsonObject
            ?: throw Exception("Нет поля 'result' в ответе music-history")
        val historyTabs = result["historyTabs"]?.jsonArray
            ?: throw Exception("Нет поля 'historyTabs' в result")

        val trackIds = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (tab in historyTabs) {
            val items = tab.jsonObject["items"]?.jsonArray ?: continue
            for (item in items) {
                val tracks = item.jsonObject["tracks"]?.jsonArray ?: continue
                for (track in tracks) {
                    val trackId = track.jsonObject["data"]
                        ?.jsonObject?.get("itemId")
                        ?.jsonObject?.get("trackId")
                        ?.jsonPrimitive?.content ?: continue
                    if (seen.add(trackId)) {
                        trackIds.add(trackId)
                    }
                }
            }
        }
        return trackIds
    }
}

fun parseAlbumDetailsWithTracks(
    rawText: String,
    fallbackAlbumId: Long = 0L,
    json: Json = Json { ignoreUnknownKeys = true }
): AlbumDetailsWithTracks {
    val root = json.parseToJsonElement(rawText).jsonObject
    val albumObj = root["result"]?.jsonObject ?: root

    val albumId = albumObj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: fallbackAlbumId
    val albumTitle = albumObj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: ""
    val albumYear = albumObj["year"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        ?: albumObj["releaseDate"]?.jsonPrimitive?.contentOrNull?.take(4)?.toIntOrNull()
    val albumGenre = albumObj["genre"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    val albumCoverUri = albumObj["coverUri"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: (albumObj["cover"] as? JsonObject)?.get("uri")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: albumObj["ogImage"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    val albumArtists = (albumObj["artists"] as? JsonArray)?.mapNotNull { elem ->
        val aObj = elem as? JsonObject ?: return@mapNotNull null
        try {
            json.decodeFromJsonElement(FullArtistInfo.serializer(), aObj)
        } catch (_: Throwable) {
            val name = aObj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            FullArtistInfo(
                id = aObj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                name = name
            )
        }
    } ?: emptyList()

    val volumesArray = albumObj["volumes"] as? JsonArray
    val directTracksArray = albumObj["tracks"] as? JsonArray
    val allIds = mutableListOf<String>()
    val volumes = mutableListOf<List<FullTrackInfo>>()

    fun parseTrackArray(arr: JsonArray): List<FullTrackInfo> {
        val list = mutableListOf<FullTrackInfo>()
        for (elem in arr) {
            val obj = elem as? JsonObject ?: continue
            val trackObj = obj["track"] as? JsonObject ?: obj
            val rawId = trackObj["id"]?.jsonPrimitive?.contentOrNull
                ?: obj["id"]?.jsonPrimitive?.contentOrNull
            if (!rawId.isNullOrBlank()) {
                allIds.add(rawId)
            }
            try {
                val decoded = json.decodeFromJsonElement(FullTrackInfo.serializer(), trackObj)
                val effectiveId = decoded.id.ifBlank { rawId ?: "" }
                if (effectiveId.isNotBlank()) {
                    val effectiveCover = decoded.effectiveCoverUri ?: albumCoverUri
                    val normalized = decoded.copy(
                        id = effectiveId,
                        coverUri = decoded.coverUri ?: effectiveCover
                    )
                    list.add(normalized)
                }
            } catch (e: Exception) {
                println("PlaylistsClient: Не удалось распарсить трек альбома: ${e.message}")
            }
        }
        return list
    }

    if (volumesArray != null) {
        for (v in volumesArray) {
            val discArr = v as? JsonArray ?: continue
            val parsedDisc = parseTrackArray(discArr)
            if (parsedDisc.isNotEmpty()) {
                volumes.add(parsedDisc)
            }
        }
    } else if (directTracksArray != null) {
        val parsedDisc = parseTrackArray(directTracksArray)
        if (parsedDisc.isNotEmpty()) {
            volumes.add(parsedDisc)
        }
    }

    val trackCount = albumObj["trackCount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        ?: volumes.sumOf { it.size }

    val albumInfo = FullAlbumInfo(
        id = albumId,
        title = albumTitle,
        year = albumYear,
        trackCount = trackCount,
        genre = albumGenre,
        coverUri = albumCoverUri
    )

    return AlbumDetailsWithTracks(
        album = albumInfo,
        artists = albumArtists,
        volumes = volumes,
        allIds = allIds
    )
}

