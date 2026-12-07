package io.github.audiz.api

import io.github.audiz.models.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.serialization.json.*

/**
 * 🔍 Клиент поиска, артистов и пакетного получения информации о треках
 */
class SearchClient(
    private val context: ApiSessionContext,
    private val fckCensorRegistry: FckCensorRegistry = FckCensorRegistry()
) {
    private val client get() = context.client
    private val json get() = context.json

    private fun HttpRequestBuilder.applyAuthHeaders() {
        with(context) { applyAuthHeaders() }
    }

    suspend fun searchInstant(
        query: String,
        pageSize: Int = 36,
        types: String = "album,artist,playlist,track,wave,podcast,podcast_episode,clip,concert"
    ): YandexMusicResponse {
        val response = client.get(ApiUrls.SEARCH_URL) {
            applyAuthHeaders()

            parameter("text", query)
            parameter("type", types)
            parameter("page", 0)
            parameter("pageSize", pageSize)
            parameter("withLikesCount", true)
            parameter("withBestResults", true)
        }

        if (response.status == HttpStatusCode.Unauthorized) {
            throw IllegalStateException("Требуется авторизация. Пожалуйста, укажите OAuth токен в настройках приложения (шестерёнка вверху).")
        }

        if (response.status == HttpStatusCode.Forbidden) {
            throw IllegalStateException("Доступ ограничен сервисом Яндекс Музыка (HTTP 403 / проверка безопасности или регион).")
        }

        if (response.status.value !in 200..299) {
            val body = runCatching { response.bodyAsText() }.getOrDefault("")
            throw IllegalStateException("Ошибка сервера Яндекс Музыки (HTTP ${response.status.value}): $body")
        }

        val parsed = response.body<YandexMusicResponse>()
        if (parsed.result == null) {
            val err = parsed.error?.message ?: parsed.error?.name
            if (!err.isNullOrBlank()) {
                throw IllegalStateException("Ошибка Яндекс Музыки: $err")
            }
            throw IllegalStateException("Ничего не найдено по запросу '$query'")
        }

        // Преобразуем bestResults (главный артист, волна по артисту и т.д.) в TypedResult и добавляем в начало выдачи
        val bestTypedResults = parsed.result.bestResults.mapNotNull { parseBestResultItem(it) }
        val allResults = if (bestTypedResults.isNotEmpty()) {
            val enrichedBestResults = bestTypedResults.map { item ->
                when {
                    item.type == "artist" && item.artist != null -> {
                        val matching = parsed.result.results.firstOrNull {
                            it.type == "artist" && it.artist?.id == item.artist.id
                        }?.artist
                        if (matching != null) {
                            val mergedGenres = if (item.artist.genres.isNotEmpty()) item.artist.genres else matching.genres
                            val mergedCounts = item.artist.counts ?: matching.counts
                            val mergedLikes = item.artist.likesCount ?: matching.likesCount
                            val mergedCoverUri = item.artist.effectiveCoverUri ?: matching.effectiveCoverUri
                            val mergedCover = item.artist.cover ?: matching.cover
                            item.copy(
                                artist = item.artist.copy(
                                    genres = mergedGenres,
                                    counts = mergedCounts,
                                    likesCount = mergedLikes,
                                    coverUri = mergedCoverUri,
                                    cover = mergedCover
                                )
                            )
                        } else item
                    }
                    item.type == "album" && item.album != null -> {
                        val matching = parsed.result.results.firstOrNull {
                            it.type == "album" && it.album?.id == item.album.id
                        }?.album
                        if (matching != null) {
                            item.copy(
                                album = item.album.copy(
                                    year = item.album.year ?: matching.year,
                                    trackCount = if (item.album.trackCount > 0) item.album.trackCount else matching.trackCount,
                                    genre = item.album.genre ?: matching.genre,
                                    coverUri = item.album.effectiveCoverUri ?: matching.effectiveCoverUri,
                                    cover = item.album.cover ?: matching.cover,
                                    type = item.album.type ?: matching.type,
                                    artists = item.album.artists.ifEmpty { matching.artists }
                                )
                            )
                        } else item
                    }
                    else -> item
                }
            }
            (enrichedBestResults + parsed.result.results).distinctBy { item ->
                when (item.type) {
                    "artist" -> "artist:${item.artist?.id}"
                    "track" -> "track:${item.track?.id}"
                    "album" -> "album:${item.album?.id}"
                    "playlist" -> "playlist:${item.playlist?.uid}:${item.playlist?.kind}"
                    "wave" -> "wave:${item.wave?.title}"
                    else -> item.toString()
                }
            }
        } else {
            parsed.result.results
        }
        val finalResult = parsed.result.copy(results = allResults)
        return fckCensorRegistry.spoofSearchResponse(parsed.copy(result = finalResult))
    }

    private fun parseBestResultItem(element: JsonElement): TypedResult? {
        val obj = element as? JsonObject ?: return null
        val type = obj["type"]?.jsonPrimitive?.content ?: return null
        return when (type) {
            "best_result_artist" -> {
                val wrapper = obj["best_result_artist"]?.jsonObject ?: return null
                val artistObj = wrapper["artist"]?.jsonObject ?: return null
                val id = artistObj["id"]?.jsonPrimitive?.content ?: return null
                val name = artistObj["name"]?.jsonPrimitive?.content ?: return null
                val likesCount = wrapper["likesCount"]?.jsonPrimitive?.content?.toIntOrNull()
                    ?: artistObj.intOrNull("likesCount")
                val genres = (artistObj["genres"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { g -> g.isNotBlank() } }
                    ?: emptyList()
                val countsObj = artistObj["counts"] as? JsonObject
                val trackCount = countsObj?.intOrNull("tracks")
                val directAlbums = countsObj?.intOrNull("directAlbums")
                val coverUri = extractCoverUri(artistObj) ?: extractCoverUri(wrapper)
                TypedResult(
                    type = "artist",
                    artist = ArtistInfo(
                        id = id,
                        name = name,
                        likesCount = likesCount,
                        genres = genres,
                        counts = if (trackCount != null || directAlbums != null) {
                            ArtistCounts(tracks = trackCount, directAlbums = directAlbums)
                        } else null,
                        coverUri = coverUri
                    )
                )
            }
            "best_result_wave" -> {
                val wrapper = obj["best_result_wave"]?.jsonObject ?: return null
                val title = wrapper["title"]?.jsonPrimitive?.content ?: "Моя Волна"
                val header = wrapper["header"]?.jsonPrimitive?.content ?: "Моя волна по артисту"
                val seeds = wrapper["seeds"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content } ?: emptyList()
                val stationId = wrapper["stationId"]?.jsonPrimitive?.content
                TypedResult(
                    type = "wave",
                    wave = WaveSearchResultInfo(
                        id = WaveSearchResultId(tag = stationId, type = "artist"),
                        seeds = seeds,
                        title = title,
                        header = header
                    )
                )
            }
            "best_result_track" -> {
                val wrapper = obj["best_result_track"]?.jsonObject ?: return null
                val trackObj = wrapper["track"]?.jsonObject ?: return null
                try {
                    val track = json.decodeFromJsonElement(TrackInfo.serializer(), trackObj)
                    TypedResult(type = "track", track = track)
                } catch (_: Throwable) { null }
            }
            "best_result_album" -> {
                val wrapper = obj["best_result_album"]?.jsonObject ?: return null
                val albumObj = wrapper["album"]?.jsonObject ?: return null
                try {
                    val decoded = json.decodeFromJsonElement(AlbumInfo.serializer(), albumObj)
                    val resolvedCover = decoded.effectiveCoverUri ?: extractCoverUri(albumObj) ?: extractCoverUri(wrapper)
                    TypedResult(
                        type = "album",
                        album = if (resolvedCover != null && decoded.coverUri.isNullOrBlank()) {
                            decoded.copy(coverUri = resolvedCover)
                        } else decoded
                    )
                } catch (_: Throwable) { null }
            }
            "best_result_playlist" -> {
                val wrapper = obj["best_result_playlist"]?.jsonObject ?: return null
                val playlistObj = wrapper["playlist"]?.jsonObject ?: return null
                try {
                    val playlist = json.decodeFromJsonElement(PlaylistInfo.serializer(), playlistObj)
                    TypedResult(type = "playlist", playlist = playlist)
                } catch (_: Throwable) { null }
            }
            else -> null
        }
    }

    suspend fun getTrackIds(artistId: String): YandexArtistTrackIdsResponse {
        val response = client.get {
            url {
                protocol = URLProtocol.HTTPS
                host = "api.music.yandex.ru"
                path("artists", artistId, "track-ids")
            }
            applyAuthHeaders()
        }
        if (response.status == HttpStatusCode.Unauthorized) {
            throw IllegalStateException("Требуется авторизация. Пожалуйста, укажите OAuth токен в настройках приложения.")
        }
        if (response.status.value !in 200..299) {
            throw IllegalStateException("Ошибка получения треков артиста (HTTP ${response.status.value})")
        }
        return response.body()
    }

    private suspend fun getArtistEndpointWithFallback(
        pathSegments: List<String>,
        queryParams: Map<String, String> = emptyMap()
    ): HttpResponse {
        val hosts = listOf("api.music.yandex.ru", "api.music.yandex.net")
        var lastResponse: HttpResponse? = null
        var lastError: Throwable? = null
        for (hostName in hosts) {
            try {
                val response = client.get {
                    url {
                        protocol = URLProtocol.HTTPS
                        host = hostName
                        path(*pathSegments.toTypedArray())
                    }
                    queryParams.forEach { (k, v) -> parameter(k, v) }
                    applyAuthHeaders()
                }
                if (response.status == HttpStatusCode.Unauthorized) {
                    throw IllegalStateException("Требуется авторизация. Пожалуйста, укажите OAuth токен в настройках приложения.")
                }
                if (response.status.value in 200..299) {
                    return response
                }
                lastResponse = response
            } catch (e: Throwable) {
                if (e is IllegalStateException && e.message?.contains("авторизация", ignoreCase = true) == true) throw e
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastError = e
            }
        }
        val statusCode = lastResponse?.status?.value
        if (statusCode != null) {
            throw IllegalStateException("Ошибка загрузки данных артиста (HTTP $statusCode)")
        }
        throw IllegalStateException(lastError?.message ?: "Ошибка сети при загрузке данных артиста")
    }

    suspend fun getArtistBriefInfo(artistId: String): ArtistBriefInfo {
        val response = getArtistEndpointWithFallback(listOf("artists", artistId, "brief-info"))
        val rawText = response.bodyAsText()
        val parsed = parseArtistBriefInfo(rawText, artistId, json)
        if (!fckCensorRegistry.isActive()) return parsed

        val existingTrackIds = parsed.popularTracks.mapTo(HashSet()) {
            FckCensorDatabase.cleanTrackId(it.id) ?: it.id
        }
        val missingTrackIds = fckCensorRegistry.collectMissingArtistTrackIds(artistId, existingTrackIds)
        val extraTracks = if (missingTrackIds.isNotEmpty()) {
            runCatching {
                getTracksDetails(missingTrackIds).result.associateBy {
                    FckCensorDatabase.cleanTrackId(it.id) ?: it.id
                }
            }.getOrDefault(emptyMap())
        } else {
            emptyMap()
        }
        return fckCensorRegistry.spoofArtistBriefInfo(parsed, extraTracks = extraTracks)
    }

    suspend fun getArtistPopularTracks(
        artistId: String,
        page: Int = 0,
        pageSize: Int = 50
    ): ArtistTracksPage {
        val response = getArtistEndpointWithFallback(
            pathSegments = listOf("artists", artistId, "tracks"),
            queryParams = mapOf(
                "page" to page.toString(),
                "page-size" to pageSize.toString()
            )
        )
        val rawText = response.bodyAsText()
        val parsed = parseArtistTracksPage(rawText, page, pageSize, json)
        if (!fckCensorRegistry.isActive()) return parsed

        val extraTracks = if (parsed.page == 0) {
            val existingTrackIds = parsed.tracks.mapTo(HashSet()) {
                FckCensorDatabase.cleanTrackId(it.id) ?: it.id
            }
            val missingTrackIds = fckCensorRegistry.collectMissingArtistTrackIds(artistId, existingTrackIds)
            if (missingTrackIds.isNotEmpty()) {
                runCatching {
                    getTracksDetails(missingTrackIds).result.associateBy {
                        FckCensorDatabase.cleanTrackId(it.id) ?: it.id
                    }
                }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }
        } else {
            emptyMap()
        }
        return fckCensorRegistry.spoofArtistTracksPage(artistId, parsed, extraTracks = extraTracks)
    }

    suspend fun getArtistAlbums(
        artistId: String,
        page: Int = 0,
        pageSize: Int = 50
    ): List<ArtistAlbumItem> {
        val response = getArtistEndpointWithFallback(
            pathSegments = listOf("artists", artistId, "albums"),
            queryParams = mapOf(
                "page" to page.toString(),
                "page-size" to pageSize.toString(),
                "sort-by" to "year",
                "sort-order" to "desc"
            )
        )
        val rawText = response.bodyAsText()
        val parsed = parseArtistAlbums(rawText, json)
        if (!fckCensorRegistry.isActive()) return parsed
        return if (page == 0) {
            fckCensorRegistry.spoofArtistAlbums(artistId, parsed)
        } else {
            parsed.map { fckCensorRegistry.database.spoofArtistAlbumItem(it) }
        }
    }

    suspend fun getTracksDetails(trackIds: List<String>): YandexTracksDetailsResponse {
        val activeCensor = fckCensorRegistry.isActive()
        val realTrackIds = if (activeCensor) {
            trackIds.filter { !FckCensorDatabase.isSyntheticTrackId(it) }
        } else {
            trackIds
        }

        if (activeCensor && realTrackIds.isEmpty()) {
            val synthesized = trackIds.mapNotNull { requestedRaw ->
                val cleanReq = FckCensorDatabase.cleanTrackId(requestedRaw) ?: return@mapNotNull null
                fckCensorRegistry.synthesizeFullTrackInfo(cleanReq)
            }
            return YandexTracksDetailsResponse(result = synthesized)
        }

        val response = client.post(ApiUrls.TRACKS_URL) {
            applyAuthHeaders()

            setBody(MultiPartFormDataContent(
                formData {
                    realTrackIds.forEach { id ->
                        append("trackIds", id)
                    }
                    append("removeDuplicates", "false")
                    append("withProgress", "true")
                }
            ))
        }
        if (response.status == HttpStatusCode.Unauthorized) {
            throw IllegalStateException("Требуется авторизация. Пожалуйста, укажите OAuth токен в настройках приложения.")
        }
        if (response.status.value !in 200..299) {
            throw IllegalStateException("Ошибка получения информации о треках (HTTP ${response.status.value})")
        }
        val rawResponse: YandexTracksDetailsResponse = response.body()
        val mappedResults = rawResponse.result.map { track ->
            val normalized = if (track.coverUri.isNullOrBlank()) {
                val resolvedCover = track.effectiveCoverUri
                if (!resolvedCover.isNullOrBlank()) track.copy(coverUri = resolvedCover) else track
            } else {
                track
            }
            fckCensorRegistry.spoofFullTrackInfo(normalized)
        }
        val finalResults = if (activeCensor) {
            val byId = LinkedHashMap<String, FullTrackInfo>()
            for (track in mappedResults) {
                val cid = FckCensorDatabase.cleanTrackId(track.id) ?: track.id
                if (!byId.containsKey(cid)) byId[cid] = track
            }
            val ordered = mutableListOf<FullTrackInfo>()
            val emitted = HashSet<String>()
            for (requestedRaw in trackIds) {
                val cleanReq = FckCensorDatabase.cleanTrackId(requestedRaw) ?: continue
                if (!emitted.add(cleanReq)) continue
                val resolved = byId[cleanReq] ?: fckCensorRegistry.synthesizeFullTrackInfo(cleanReq)
                if (resolved != null) ordered.add(resolved)
            }
            for (track in mappedResults) {
                val cid = FckCensorDatabase.cleanTrackId(track.id) ?: track.id
                if (emitted.add(cid)) ordered.add(track)
            }
            ordered
        } else {
            mappedResults
        }
        return rawResponse.copy(result = finalResults)
    }
}

private fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.intOrNull(key: String): Int? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

private fun JsonObject.longOrNull(key: String): Long? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

private fun extractCoverUri(obj: JsonObject): String? {
    obj.stringOrNull("coverUri")?.let { return it }
    (obj["cover"] as? JsonObject)?.stringOrNull("uri")?.let { return it }
    obj.stringOrNull("ogImage")?.let { return it }
    val allCovers = obj["allCovers"] as? JsonArray
    val firstCover = allCovers?.firstOrNull() as? JsonObject
    return firstCover?.stringOrNull("uri")
}

private fun decodeTrackSafe(elem: JsonElement, json: Json): FullTrackInfo? {
    val obj = elem as? JsonObject ?: return null
    val trackObj = (obj["track"] as? JsonObject) ?: obj
    return try {
        val decoded = json.decodeFromJsonElement(FullTrackInfo.serializer(), trackObj)
        val resolvedId = decoded.id.ifBlank { trackObj.stringOrNull("id").orEmpty() }
        if (resolvedId.isBlank()) return null
        val cover = decoded.coverUri?.takeIf { it.isNotBlank() }
            ?: decoded.effectiveCoverUri?.takeIf { it.isNotBlank() }
            ?: extractCoverUri(trackObj)
        decoded.copy(
            id = resolvedId,
            coverUri = cover
        )
    } catch (_: Throwable) {
        null
    }
}

private fun decodeAlbumItem(elem: JsonElement, json: Json): ArtistAlbumItem? {
    val obj = elem as? JsonObject ?: return null
    val id = obj.longOrNull("id") ?: return null
    val title = obj.stringOrNull("title") ?: return null
    val year = obj.intOrNull("year")
        ?: obj.stringOrNull("releaseDate")?.take(4)?.toIntOrNull()
    val trackCount = obj.intOrNull("trackCount") ?: 0
    val genre = obj.stringOrNull("genre")
    val coverUri = extractCoverUri(obj)
    val type = obj.stringOrNull("type")
    val artists = (obj["artists"] as? JsonArray)?.mapNotNull { artistElem ->
        val aObj = artistElem as? JsonObject ?: return@mapNotNull null
        try {
            json.decodeFromJsonElement(FullArtistInfo.serializer(), aObj)
        } catch (_: Throwable) {
            val aName = aObj.stringOrNull("name") ?: return@mapNotNull null
            FullArtistInfo(
                id = aObj.longOrNull("id") ?: 0L,
                name = aName
            )
        }
    } ?: emptyList()
    return ArtistAlbumItem(
        id = id,
        title = title,
        year = year,
        trackCount = trackCount,
        genre = genre,
        coverUri = coverUri,
        type = type,
        artists = artists
    )
}

fun parseArtistBriefInfo(
    rawText: String,
    fallbackArtistId: String = "",
    json: Json = Json { ignoreUnknownKeys = true }
): ArtistBriefInfo {
    val root = json.parseToJsonElement(rawText).jsonObject
    val resultObj = root["result"] as? JsonObject ?: root
    val artistObj = resultObj["artist"] as? JsonObject ?: resultObj
    val id = artistObj.stringOrNull("id") ?: fallbackArtistId
    val name = artistObj.stringOrNull("name") ?: "Исполнитель"
    val coverUri = extractCoverUri(artistObj) ?: extractCoverUri(resultObj)
    val genres = (artistObj["genres"] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { g -> g.isNotBlank() } }
        ?: emptyList()
    val countsObj = artistObj["counts"] as? JsonObject
    val trackCount = countsObj?.intOrNull("tracks")
    val directAlbumsCount = countsObj?.intOrNull("directAlbums")
    val likesCount = artistObj.intOrNull("likesCount")
        ?: resultObj.intOrNull("likesCount")
    val popularTracks = (resultObj["popularTracks"] as? JsonArray)
        ?.mapNotNull { decodeTrackSafe(it, json) }
        ?: emptyList()
    val primaryAlbums = (resultObj["albums"] as? JsonArray)
        ?.mapNotNull { decodeAlbumItem(it, json) }
        ?: emptyList()
    val extraAlbums = (resultObj["alsoAlbums"] as? JsonArray)
        ?.mapNotNull { decodeAlbumItem(it, json) }
        ?: emptyList()
    val mergedAlbums = (primaryAlbums + extraAlbums)
        .distinctBy { it.id }
        .sortedByDescending { it.year ?: 0 }

    return ArtistBriefInfo(
        id = id,
        name = name,
        coverUri = coverUri,
        genres = genres,
        trackCount = trackCount,
        directAlbumsCount = directAlbumsCount,
        likesCount = likesCount,
        popularTracks = popularTracks,
        albums = mergedAlbums
    )
}

fun parseArtistAlbums(
    rawText: String,
    json: Json = Json { ignoreUnknownKeys = true }
): List<ArtistAlbumItem> {
    val root = json.parseToJsonElement(rawText).jsonObject
    val resultElem = root["result"] ?: root
    val albumsArray = when (resultElem) {
        is JsonArray -> resultElem
        is JsonObject -> resultElem["albums"] as? JsonArray ?: JsonArray(emptyList())
        else -> JsonArray(emptyList())
    }
    return albumsArray
        .mapNotNull { decodeAlbumItem(it, json) }
        .distinctBy { it.id }
        .sortedByDescending { it.year ?: 0 }
}

fun parseArtistTracksPage(
    rawText: String,
    requestedPage: Int = 0,
    requestedPageSize: Int = 50,
    json: Json = Json { ignoreUnknownKeys = true }
): ArtistTracksPage {
    val root = json.parseToJsonElement(rawText).jsonObject
    val resultElem = root["result"] ?: root
    val tracksArray = when (resultElem) {
        is JsonArray -> resultElem
        is JsonObject -> resultElem["tracks"] as? JsonArray ?: JsonArray(emptyList())
        else -> JsonArray(emptyList())
    }
    val pagerObj = (resultElem as? JsonObject)?.get("pager") as? JsonObject
    val page = pagerObj?.intOrNull("page") ?: requestedPage
    val perPage = pagerObj?.intOrNull("perPage") ?: requestedPageSize
    val total = pagerObj?.intOrNull("total")
    val tracks = tracksArray.mapNotNull { decodeTrackSafe(it, json) }
    return ArtistTracksPage(
        tracks = tracks,
        page = page,
        perPage = perPage,
        total = total
    )
}
