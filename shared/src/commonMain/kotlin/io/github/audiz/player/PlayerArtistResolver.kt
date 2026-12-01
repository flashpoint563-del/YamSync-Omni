package io.github.audiz.player

import io.github.audiz.models.ArtistInfo
import io.github.audiz.models.FullAlbumInfo
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.TypedResult
import io.github.audiz.models.resolvedYandexTrackId

private val TRACK_PREFIX_REGEX = Regex("^\\d+[.\\-)\\s]+")

private fun isUsableArtistName(name: String): Boolean {
    return name.isNotBlank() &&
        !name.equals("Unknown Artist", ignoreCase = true) &&
        !name.equals("Яндекс Музыка", ignoreCase = true) &&
        !name.equals("Локальный файл", ignoreCase = true)
}

private fun isUsableAlbumTitle(title: String): Boolean {
    val trimmed = title.trim()
    return trimmed.isNotBlank() &&
        !trimmed.startsWith("На диске", ignoreCase = true)
}

/** Восстанавливает всех исполнителей трека с валидными ID для перехода в профиль или выбора из нескольких. */
internal suspend fun resolvePlayerArtists(
    track: FullTrackInfo,
    fallbackName: String = "",
    getTrackDetails: suspend (String) -> FullTrackInfo?,
    searchArtists: suspend (String) -> List<ArtistInfo>
): List<FullArtistInfo> {
    val directValid = track.artists.filter { it.id > 0L }.distinctBy { it.id }
    val yandexId = track.resolvedYandexTrackId()
    val needsDetailsEnrichment = yandexId != null && (track.artists.isEmpty() || track.artists.any { it.id <= 0L })
    if (needsDetailsEnrichment) {
        val remoteArtists = try {
            getTrackDetails(yandexId)?.artists?.filter { it.id > 0L }?.distinctBy { it.id }.orEmpty()
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            emptyList()
        }
        if (remoteArtists.isNotEmpty()) {
            return remoteArtists
        }
    }
    if (directValid.isNotEmpty()) {
        return directValid
    }

    suspend fun findExact(candidate: String): FullArtistInfo? {
        if (!isUsableArtistName(candidate)) return null
        val artist = searchArtists(candidate).firstOrNull {
            it.name.trim().equals(candidate, ignoreCase = true) && (it.id.toLongOrNull() ?: 0L) > 0
        } ?: return null
        return FullArtistInfo(id = artist.id.toLong(), name = artist.name)
    }

    val namedArtists = track.artists
        .map { it.name.trim() }
        .filter { isUsableArtistName(it) }
        .distinctBy { it.lowercase() }

    if (namedArtists.size > 1) {
        val resolved = namedArtists.mapNotNull { name -> findExact(name) }.distinctBy { it.id }
        if (resolved.isNotEmpty()) return resolved
    }

    val rawName = namedArtists.firstOrNull() ?: fallbackName.trim()
    if (!isUsableArtistName(rawName)) return emptyList()

    findExact(rawName)?.let { return listOf(it) }

    val primaryCandidate = rawName.substringBefore(',').trim()
    if (primaryCandidate != rawName) {
        findExact(primaryCandidate)?.let { return listOf(it) }
    }
    return emptyList()
}

/** Восстанавливает ID исполнителя, если плеер получил только имя из локального файла или поиска. */
internal suspend fun resolvePlayerArtist(
    track: FullTrackInfo,
    fallbackName: String,
    getTrackDetails: suspend (String) -> FullTrackInfo?,
    searchArtists: suspend (String) -> List<ArtistInfo>
): FullArtistInfo? = resolvePlayerArtists(
    track = track,
    fallbackName = fallbackName,
    getTrackDetails = getTrackDetails,
    searchArtists = searchArtists
).firstOrNull()

/** Восстанавливает ID и название альбома по метаданным трека, деталям Яндекс Музыки или поиску. */
internal suspend fun resolvePlayerAlbum(
    track: FullTrackInfo,
    fallbackAlbumId: Long? = null,
    getTrackDetails: suspend (String) -> FullTrackInfo?,
    searchAlbumsAndTracks: suspend (String) -> List<TypedResult>
): FullAlbumInfo? {
    val directAlbum = track.albums.firstOrNull { it.id > 0L }
    if (directAlbum != null) {
        if (isUsableAlbumTitle(directAlbum.title)) return directAlbum
        val yandexId = track.resolvedYandexTrackId()
        if (yandexId != null) {
            getTrackDetails(yandexId)?.albums?.firstOrNull { it.id > 0L }?.let { return it }
        }
        return FullAlbumInfo(id = directAlbum.id, title = "")
    }

    val usableLocalAlbumTitle = track.albums
        .firstOrNull { isUsableAlbumTitle(it.title) }
        ?.title
        ?.trim()
        .orEmpty()

    if (fallbackAlbumId != null && fallbackAlbumId > 0L) {
        if (usableLocalAlbumTitle.isNotBlank()) {
            return FullAlbumInfo(id = fallbackAlbumId, title = usableLocalAlbumTitle)
        }
        val yandexId = track.resolvedYandexTrackId()
        if (yandexId != null) {
            getTrackDetails(yandexId)?.albums?.firstOrNull { it.id > 0L }?.let { return it }
        }
        return FullAlbumInfo(id = fallbackAlbumId, title = "")
    }

    val yandexId = track.resolvedYandexTrackId()
    if (yandexId != null) {
        getTrackDetails(yandexId)?.albums?.firstOrNull { it.id > 0L }?.let { return it }
    }

    val artistName = track.artists.firstOrNull { isUsableArtistName(it.name.trim()) }?.name?.trim().orEmpty()
    val primaryArtist = artistName.substringBefore(',').trim()

    if (usableLocalAlbumTitle.isNotBlank()) {
        val albumQuery = if (primaryArtist.isNotBlank()) "$primaryArtist $usableLocalAlbumTitle" else usableLocalAlbumTitle
        val albumResults = searchAlbumsAndTracks(albumQuery).mapNotNull { it.album }.filter { it.id > 0L }
        val exactAlbum = albumResults.firstOrNull { it.title.trim().equals(usableLocalAlbumTitle, ignoreCase = true) }
            ?: albumResults.firstOrNull {
                it.title.trim().contains(usableLocalAlbumTitle, ignoreCase = true) ||
                    usableLocalAlbumTitle.contains(it.title.trim(), ignoreCase = true)
            }
        if (exactAlbum != null) {
            return FullAlbumInfo(id = exactAlbum.id, title = exactAlbum.title)
        }
    }

    val cleanTrackTitle = track.title.trim().replace(TRACK_PREFIX_REGEX, "").trim()
    if (cleanTrackTitle.isBlank()) return null

    val trackQuery = if (primaryArtist.isNotBlank()) "$primaryArtist $cleanTrackTitle" else cleanTrackTitle
    val trackResults = searchAlbumsAndTracks(trackQuery).mapNotNull { it.track }
    val matchedTrack = trackResults.firstOrNull { candidate ->
        val titleMatch = candidate.title.trim().equals(cleanTrackTitle, ignoreCase = true)
        if (!titleMatch) return@firstOrNull false
        if (primaryArtist.isBlank()) return@firstOrNull true
        candidate.artists.any { a ->
            a.name.trim().equals(primaryArtist, ignoreCase = true) ||
                a.name.trim().equals(artistName, ignoreCase = true)
        }
    } ?: trackResults.firstOrNull { candidate ->
        candidate.title.trim().equals(cleanTrackTitle, ignoreCase = true)
    } ?: return null

    if (matchedTrack.id.isBlank()) return null
    return getTrackDetails(matchedTrack.id)?.albums?.firstOrNull { it.id > 0L }
}
