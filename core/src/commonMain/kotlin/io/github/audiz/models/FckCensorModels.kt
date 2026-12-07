package io.github.audiz.models

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

const val FCK_CENSOR_DEFAULT_LIST_URL = "https://raw.githubusercontent.com/fcensor-data/FkCensorData/main/list_v2.json"
const val FCK_CENSOR_CLIENT_VERSION = "2.5.0"
const val FCK_CENSOR_CUSTOM_ID_MIN = 600_000_000_000_000L
const val FCK_CENSOR_CUSTOM_ID_MAX = 600_000_002_000_000L

data class FckCensorArtistSpoof(
    val id: String? = null,
    val name: String? = null,
    val coverUri: String? = null,
    val popularTrackIds: List<String> = emptyList()
) {
    val numericId: Long? get() = id?.toLongOrNull()
}

data class FckCensorAlbumSpoof(
    val id: String? = null,
    val title: String? = null,
    val releaseDate: String? = null,
    val year: Int? = null,
    val coverUri: String? = null,
    val ogImage: String? = null,
    val type: String? = null,
    val trackCount: Int? = null,
    val artists: List<FckCensorArtistSpoof>? = null,
    val inferredArtists: List<FckCensorArtistSpoof>? = null,
    val volumeTrackIds: List<List<String>>? = null,
    val insertionIndex: Int? = null,
    val hasExplicitNullInsertionIndex: Boolean = false,
    val replaceArtistsInAlbumVolumes: Boolean? = null
) {
    val effectiveArtists: List<FckCensorArtistSpoof>?
        get() = artists?.takeIf { it.isNotEmpty() } ?: inferredArtists?.takeIf { it.isNotEmpty() }

    val effectiveCoverUri: String?
        get() = coverUri?.takeIf { it.isNotBlank() } ?: ogImage?.takeIf { it.isNotBlank() }

    val resolvedYear: Int?
        get() = year ?: releaseDate?.take(4)?.toIntOrNull()

    val resolvedTrackCount: Int?
        get() = trackCount ?: volumeTrackIds?.sumOf { it.size }?.takeIf { it > 0 }

    val resolvedType: String?
        get() = type ?: volumeTrackIds?.sumOf { it.size }?.let { count ->
            if (count > 1) "album" else if (count == 1) "single" else null
        }
}

data class FckCensorTrackSpoof(
    val id: String? = null,
    val title: String? = null,
    val coverUri: String? = null,
    val ogImage: String? = null,
    val durationMs: Long? = null,
    val available: Boolean? = null,
    val artists: List<FckCensorArtistSpoof>? = null,
    val albums: List<FckCensorAlbumSpoof>? = null,
    val insertionIndex: Int? = null,
    val hasExplicitNullInsertionIndex: Boolean = false,
    val audioSourceId: String? = null,
    val lyricsUrl: String? = null
) {
    val effectiveCoverUri: String?
        get() = coverUri?.takeIf { it.isNotBlank() } ?: ogImage?.takeIf { it.isNotBlank() }

    fun mergeWithDuration(extraDurationMs: Long?): FckCensorTrackSpoof {
        if (extraDurationMs == null || extraDurationMs <= 0L) return this
        return if (durationMs == null || durationMs <= 0L) copy(durationMs = extraDurationMs) else this
    }
}

data class FckCensorInsertion(
    val releaseId: String,
    val index: Int? = null
)

data class FckCensorArtistInsertions(
    val tracks: List<FckCensorInsertion> = emptyList(),
    val albums: List<FckCensorInsertion> = emptyList()
)

data class FckCensorDirectUrlEntry(
    val url: String,
    val durationMs: Long? = null
)

sealed interface FckCensorAudioReplacement {
    data class DirectUrl(val url: String, val durationMs: Long? = null) : FckCensorAudioReplacement
    data class AudioSourceTrack(val sourceTrackId: String) : FckCensorAudioReplacement
}

data class FckCensorOriginalTrackMeta(
    val title: String,
    val artist: String,
    val durationMs: Long = 0L
)

object FckCensorSemver {
    private val RANGE_REGEX = Regex("""^(>=|<=|!=|[><=^~])?\s*(\d+(?:\.\d+)*)$""")

    private data class SemverTuple(val major: Int, val minor: Int, val patch: Int) : Comparable<SemverTuple> {
        override fun compareTo(other: SemverTuple): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            return patch.compareTo(other.patch)
        }
    }

    private fun parseTuple(raw: String): SemverTuple? {
        val parts = raw.trim().split('.')
        if (parts.isEmpty() || parts.any { it.toIntOrNull() == null }) return null
        return SemverTuple(
            major = parts.getOrNull(0)?.toIntOrNull() ?: 0,
            minor = parts.getOrNull(1)?.toIntOrNull() ?: 0,
            patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
        )
    }

    fun versionSatisfies(currentVersion: String, range: String): Boolean {
        val match = RANGE_REGEX.matchEntire(range.trim()) ?: return false
        val op = match.groupValues[1].ifEmpty { "=" }
        val target = parseTuple(match.groupValues[2]) ?: return false
        val current = parseTuple(currentVersion) ?: return false

        return when (op) {
            ">=" -> current >= target
            "<=" -> current <= target
            "!=" -> current != target
            ">" -> current > target
            "<" -> current < target
            "=" -> current == target
            "^" -> when {
                target.major > 0 -> current.major == target.major && current >= target
                target.minor > 0 -> current.major == 0 && current.minor == target.minor && current >= target
                else -> current == target
            }
            "~" -> current.major == target.major && current.minor == target.minor && current.patch >= target.patch
            else -> false
        }
    }

    fun versionsSatisfies(currentVersion: String, ranges: List<String>): Boolean {
        if (ranges.isEmpty()) return true
        return ranges.any { rawRange ->
            val parts = rawRange.split('&').map { it.trim() }.filter { it.isNotEmpty() }
            parts.isNotEmpty() && parts.all { versionSatisfies(currentVersion, it) }
        }
    }
}

fun httpsifyFckCensorUrl(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return trimmed
    return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        trimmed
    } else {
        "https://${trimmed.trimStart('/')}"
    }
}

data class FckCensorDatabase(
    val tracks: Map<String, FckCensorTrackSpoof> = emptyMap(),
    val albums: Map<String, FckCensorAlbumSpoof> = emptyMap(),
    val artists: Map<String, FckCensorArtistSpoof> = emptyMap(),
    val artistsInsertions: Map<String, FckCensorArtistInsertions> = emptyMap(),
    val directUrlsByTrackId: Map<String, FckCensorDirectUrlEntry> = emptyMap(),
    val trackAlbumIdByTrackId: Map<String, String> = emptyMap()
) {
    val tracksCount: Int get() = tracks.size
    val albumsCount: Int get() = albums.size
    val artistsCount: Int get() = artists.size
    val audioReplacementsCount: Int
        get() {
            val ids = HashSet<String>(directUrlsByTrackId.keys)
            for ((id, spoof) in tracks) {
                if (!spoof.audioSourceId.isNullOrBlank()) ids.add(id)
            }
            return ids.size
        }

    fun hasData(): Boolean =
        tracks.isNotEmpty() || albums.isNotEmpty() || artists.isNotEmpty() ||
            artistsInsertions.isNotEmpty() || directUrlsByTrackId.isNotEmpty()

    fun resolveAudioReplacement(trackId: String): FckCensorAudioReplacement? {
        val cleanId = cleanTrackId(trackId) ?: return null
        directUrlsByTrackId[cleanId]?.let { entry ->
            return FckCensorAudioReplacement.DirectUrl(
                url = httpsifyFckCensorUrl(entry.url),
                durationMs = entry.durationMs
            )
        }
        val sourceId = tracks[cleanId]?.audioSourceId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (sourceId == cleanId) return null
        return FckCensorAudioReplacement.AudioSourceTrack(sourceId)
    }

    fun hasAudioReplacement(trackId: String): Boolean = resolveAudioReplacement(trackId) != null

    fun getTrackSpoof(trackId: String): FckCensorTrackSpoof? {
        val cleanId = cleanTrackId(trackId) ?: return null
        return tracks[cleanId]
    }

    fun getTrackLyricsUrl(trackId: String): String? {
        val cleanId = cleanTrackId(trackId) ?: return null
        return tracks[cleanId]?.lyricsUrl?.takeIf { it.isNotBlank() }?.let { httpsifyFckCensorUrl(it) }
    }

    fun getAlbumSpoof(albumId: Long): FckCensorAlbumSpoof? = albums[albumId.toString()]

    fun getArtistSpoof(artistId: String): FckCensorArtistSpoof? = artists[artistId.trim()]

    fun getArtistInsertions(artistId: String): FckCensorArtistInsertions? = artistsInsertions[artistId.trim()]

    fun spoofArtist(artist: ArtistInfo): ArtistInfo {
        val spoof = artists[artist.id] ?: return artist
        val resolvedName = spoof.name?.takeIf { it.isNotBlank() } ?: artist.name
        val resolvedCover = spoof.coverUri?.takeIf { it.isNotBlank() }
        val insertions = artistsInsertions[artist.id]
        val updatedCounts = if (insertions != null && artist.counts != null) {
            artist.counts.copy(
                tracks = artist.counts.tracks?.plus(insertions.tracks.size),
                directAlbums = artist.counts.directAlbums?.plus(insertions.albums.size)
            )
        } else {
            artist.counts
        }
        return artist.copy(
            name = resolvedName,
            coverUri = resolvedCover ?: artist.coverUri,
            cover = if (resolvedCover != null) PersonalPlaylistCover(uri = resolvedCover) else artist.cover,
            counts = updatedCounts
        )
    }

    fun spoofFullArtist(artist: FullArtistInfo): FullArtistInfo {
        val spoof = artists[artist.id.toString()] ?: return artist
        val resolvedName = spoof.name?.takeIf { it.isNotBlank() } ?: artist.name
        return artist.copy(name = resolvedName)
    }

    fun spoofTrackArtist(artist: TrackArtistInfo): TrackArtistInfo {
        val spoof = artists[artist.id.toString()] ?: return artist
        val resolvedName = spoof.name?.takeIf { it.isNotBlank() } ?: artist.name
        return artist.copy(name = resolvedName)
    }

    fun spoofFullAlbum(album: FullAlbumInfo): FullAlbumInfo {
        val spoof = albums[album.id.toString()] ?: return album
        return album.copy(
            title = spoof.title?.takeIf { it.isNotBlank() } ?: album.title,
            year = spoof.resolvedYear ?: album.year,
            trackCount = spoof.resolvedTrackCount ?: album.trackCount,
            coverUri = spoof.effectiveCoverUri ?: album.coverUri
        )
    }

    fun spoofAlbumInfo(album: AlbumInfo): AlbumInfo {
        val spoof = albums[album.id.toString()]
        val resolvedTitle = spoof?.title?.takeIf { it.isNotBlank() } ?: album.title
        val resolvedYear = spoof?.resolvedYear ?: album.year
        val resolvedTrackCount = spoof?.resolvedTrackCount ?: album.trackCount
        val resolvedCover = spoof?.effectiveCoverUri ?: album.coverUri
        val resolvedType = spoof?.resolvedType ?: album.type
        val spoofArtists = spoof?.artists
        val baseArtists = if (!spoofArtists.isNullOrEmpty()) {
            spoofArtists.toTrackArtists()
        } else {
            album.artists
        }
        val finalArtists = baseArtists.map { spoofTrackArtist(it) }
        return album.copy(
            title = resolvedTitle,
            year = resolvedYear,
            trackCount = resolvedTrackCount,
            coverUri = resolvedCover,
            cover = if (spoof?.effectiveCoverUri != null) PersonalPlaylistCover(uri = spoof.effectiveCoverUri) else album.cover,
            type = resolvedType,
            artists = finalArtists
        )
    }

    fun spoofArtistAlbumItem(album: ArtistAlbumItem): ArtistAlbumItem {
        val spoof = albums[album.id.toString()]
        val resolvedTitle = spoof?.title?.takeIf { it.isNotBlank() } ?: album.title
        val resolvedYear = spoof?.resolvedYear ?: album.year
        val resolvedTrackCount = spoof?.resolvedTrackCount ?: album.trackCount
        val resolvedCover = spoof?.effectiveCoverUri ?: album.coverUri
        val resolvedType = spoof?.resolvedType ?: album.type
        val spoofArtists = spoof?.artists
        val baseArtists = if (!spoofArtists.isNullOrEmpty()) {
            spoofArtists.toFullArtists()
        } else {
            album.artists
        }
        val finalArtists = baseArtists.map { spoofFullArtist(it) }
        return album.copy(
            title = resolvedTitle,
            year = resolvedYear,
            trackCount = resolvedTrackCount,
            coverUri = resolvedCover,
            type = resolvedType,
            artists = finalArtists
        )
    }

    fun spoofTrackInfo(track: TrackInfo): TrackInfo {
        val cleanId = cleanTrackId(track.id)
        val spoof = cleanId?.let { tracks[it] }
        val resolvedTitle = spoof?.title?.takeIf { it.isNotBlank() } ?: track.title
        val resolvedDuration = spoof?.durationMs?.takeIf { it > 0L } ?: track.durationMs
        val spoofArtists = spoof?.artists
        val baseArtists = if (!spoofArtists.isNullOrEmpty()) {
            spoofArtists.toTrackArtists()
        } else {
            track.artists
        }
        val finalArtists = baseArtists.map { spoofTrackArtist(it) }
        val resolvedCover = spoof?.effectiveCoverUri ?: track.coverUri
        return track.copy(
            title = resolvedTitle,
            durationMs = resolvedDuration,
            artists = finalArtists,
            coverUri = resolvedCover
        )
    }

    fun spoofFullTrackInfo(track: FullTrackInfo): FullTrackInfo {
        if (track.isLocal) return track
        val cleanId = cleanTrackId(track.id) ?: cleanTrackId(track.realId) ?: return track
        val spoof = tracks[cleanId]
        val hasAudio = hasAudioReplacement(cleanId)

        val resolvedTitle = spoof?.title?.takeIf { it.isNotBlank() } ?: track.title
        val resolvedDuration = spoof?.durationMs?.takeIf { it > 0L }
            ?: directUrlsByTrackId[cleanId]?.durationMs?.takeIf { it > 0L }
            ?: track.durationMs
        val resolvedAvailable = if (hasAudio) true else (spoof?.available ?: track.available)

        val spoofArtists = spoof?.artists
        var baseArtists = if (!spoofArtists.isNullOrEmpty()) {
            spoofArtists.toFullArtists()
        } else {
            track.artists
        }

        val spoofAlbums = spoof?.albums
        val mappedAlbumId = trackAlbumIdByTrackId[cleanId]
        val spoofedAlbums = if (track.albums.isNotEmpty()) {
            track.albums.map { spoofFullAlbum(it) }
        } else if (!spoofAlbums.isNullOrEmpty()) {
            spoofAlbums.map { it.toFullAlbumInfo() }
        } else if (mappedAlbumId != null) {
            listOfNotNull(albums[mappedAlbumId]?.let { spoofFullAlbum(it.toFullAlbumInfo()) })
        } else {
            track.albums
        }

        var resolvedCover = spoof?.effectiveCoverUri
        if (resolvedCover == null && track.albums.isNotEmpty()) {
            for (origAlbum in track.albums) {
                val albSpoof = albums[origAlbum.id.toString()] ?: continue
                if (resolvedCover == null) {
                    resolvedCover = albSpoof.effectiveCoverUri
                }
                if (spoof?.artists.isNullOrEmpty() &&
                    albSpoof.replaceArtistsInAlbumVolumes == true &&
                    !albSpoof.artists.isNullOrEmpty()
                ) {
                    baseArtists = albSpoof.artists.toFullArtists()
                }
            }
        }
        val finalCover = resolvedCover ?: track.coverUri ?: spoofedAlbums.firstOrNull()?.coverUri
        val finalOgImage = spoof?.ogImage ?: resolvedCover ?: track.ogImage
        val finalArtists = baseArtists.map { spoofFullArtist(it) }

        return track.copy(
            title = resolvedTitle,
            available = resolvedAvailable,
            durationMs = resolvedDuration,
            artists = finalArtists,
            albums = spoofedAlbums,
            coverUri = finalCover,
            ogImage = finalOgImage
        )
    }

    fun synthesizeFullTrackInfo(trackId: String): FullTrackInfo? {
        val cleanId = cleanTrackId(trackId) ?: return null
        val spoof = tracks[cleanId]
        val directEntry = directUrlsByTrackId[cleanId]
        if (spoof == null && directEntry == null) return null

        val durationMs = spoof?.durationMs?.takeIf { it > 0L }
            ?: directEntry?.durationMs?.takeIf { it > 0L }
            ?: 0L
        val rawTitle = spoof?.title?.takeIf { it.isNotBlank() } ?: "Трек #$cleanId"
        val mappedAlbum = trackAlbumIdByTrackId[cleanId]?.let { albums[it] }
        val artists = (spoof?.artists?.takeIf { it.isNotEmpty() } ?: mappedAlbum?.effectiveArtists)
            .orEmpty()
            .toFullArtists()
            .map { spoofFullArtist(it) }
        val albumsList = spoof?.albums
            ?.takeIf { it.isNotEmpty() }
            ?.map { spoofFullAlbum(it.toFullAlbumInfo()) }
            ?: listOfNotNull(mappedAlbum?.let { spoofFullAlbum(it.toFullAlbumInfo()) })
        val cover = spoof?.effectiveCoverUri ?: albumsList.firstOrNull()?.coverUri

        return FullTrackInfo(
            id = cleanId,
            title = rawTitle,
            available = hasAudioReplacement(cleanId) || (spoof?.available ?: false),
            durationMs = durationMs,
            artists = artists,
            albums = albumsList,
            coverUri = cover,
            ogImage = spoof?.ogImage ?: cover
        )
    }

    fun synthesizeArtistAlbumItem(albumId: String): ArtistAlbumItem? {
        val idLong = albumId.trim().toLongOrNull() ?: return null
        val spoof = albums[idLong.toString()] ?: return null
        val singleTrackSpoof = if (spoof.volumeTrackIds?.size == 1 && spoof.volumeTrackIds[0].size == 1) {
            tracks[spoof.volumeTrackIds[0][0]]
        } else null

        val title = spoof.title?.takeIf { it.isNotBlank() }
            ?: singleTrackSpoof?.title?.takeIf { it.isNotBlank() }
            ?: "Релиз #$idLong"
        val cover = spoof.effectiveCoverUri ?: singleTrackSpoof?.effectiveCoverUri
        val artistsList = (spoof.effectiveArtists ?: singleTrackSpoof?.artists)
            ?.toFullArtists()
            ?.map { spoofFullArtist(it) }
            ?: emptyList()

        return ArtistAlbumItem(
            id = idLong,
            title = title,
            year = spoof.resolvedYear,
            trackCount = spoof.resolvedTrackCount ?: 0,
            coverUri = cover,
            type = spoof.resolvedType,
            artists = artistsList
        )
    }

    fun collectMissingArtistTrackIds(artistId: String, existingTrackIds: Set<String>): List<String> {
        val insertions = artistsInsertions[artistId.trim()]?.tracks ?: return emptyList()
        return insertions.map { it.releaseId }.filter { it !in existingTrackIds }.distinct()
    }

    fun applyInsertionsToTracks(
        artistId: String,
        baseTracks: List<FullTrackInfo>,
        extraResolvedTracks: Map<String, FullTrackInfo>
    ): List<FullTrackInfo> {
        val rawInsertions = artistsInsertions[artistId.trim()]?.tracks
        val spoofedBase = baseTracks.map { spoofFullTrackInfo(it) }
        if (rawInsertions.isNullOrEmpty()) return spoofedBase

        val popularOrder = artists[artistId.trim()]?.popularTrackIds.orEmpty()
        val insertions = if (popularOrder.isNotEmpty()) {
            val rankById = HashMap<String, Int>(popularOrder.size)
            popularOrder.forEachIndexed { idx, tid ->
                if (!rankById.containsKey(tid)) rankById[tid] = idx
            }
            rawInsertions.withIndex()
                .sortedWith(compareBy<IndexedValue<FckCensorInsertion>> { rankById[it.value.releaseId] ?: Int.MAX_VALUE }.thenBy { it.index })
                .map { it.value }
        } else {
            rawInsertions
        }

        val mutable = spoofedBase.toMutableList()
        val presentIds = mutable.mapTo(HashSet()) { cleanTrackId(it.id) ?: it.id }

        for (ins in insertions) {
            val id = ins.releaseId
            if (id in presentIds) continue
            val track = extraResolvedTracks[id]?.let { spoofFullTrackInfo(it) }
                ?: synthesizeFullTrackInfo(id)
                ?: continue
            presentIds.add(id)
            insertAtFckCensorIndex(mutable, track, ins.index)
        }
        return mutable
    }

    fun applyInsertionsToAlbums(
        artistId: String,
        baseAlbums: List<ArtistAlbumItem>,
        extraFetchedAlbums: Map<Long, ArtistAlbumItem> = emptyMap()
    ): List<ArtistAlbumItem> {
        val insertions = artistsInsertions[artistId.trim()]?.albums
        val spoofedBase = baseAlbums.map { spoofArtistAlbumItem(it) }
        if (insertions.isNullOrEmpty()) return spoofedBase

        val mutable = spoofedBase.toMutableList()
        val presentIds = mutable.mapTo(HashSet()) { it.id.toString() }

        for (ins in insertions) {
            val id = ins.releaseId
            if (id in presentIds) continue
            val idLong = id.toLongOrNull() ?: continue
            val item = extraFetchedAlbums[idLong]?.let { spoofArtistAlbumItem(it) }
                ?: synthesizeArtistAlbumItem(id)
                ?: continue
            presentIds.add(id)
            insertAtFckCensorIndex(mutable, item, ins.index)
        }
        return mutable
    }

    fun spoofArtistBriefInfo(
        brief: ArtistBriefInfo,
        extraTracks: Map<String, FullTrackInfo> = emptyMap(),
        extraAlbums: Map<Long, ArtistAlbumItem> = emptyMap()
    ): ArtistBriefInfo {
        val spoof = artists[brief.id]
        val insertions = artistsInsertions[brief.id]
        val updatedTracks = applyInsertionsToTracks(brief.id, brief.popularTracks, extraTracks)
        val updatedAlbums = applyInsertionsToAlbums(brief.id, brief.albums, extraAlbums)
        return brief.copy(
            name = spoof?.name?.takeIf { it.isNotBlank() } ?: brief.name,
            coverUri = spoof?.coverUri?.takeIf { it.isNotBlank() } ?: brief.coverUri,
            trackCount = if (insertions != null && brief.trackCount != null) {
                maxOf(brief.trackCount + insertions.tracks.size, updatedTracks.size)
            } else brief.trackCount,
            directAlbumsCount = if (insertions != null && brief.directAlbumsCount != null) {
                maxOf(brief.directAlbumsCount + insertions.albums.size, updatedAlbums.size)
            } else brief.directAlbumsCount,
            popularTracks = updatedTracks,
            albums = updatedAlbums
        )
    }

    fun spoofAlbumDetailsWithTracks(
        details: AlbumDetailsWithTracks,
        extraFetchedTracks: Map<String, FullTrackInfo> = emptyMap()
    ): AlbumDetailsWithTracks {
        val albumIdStr = details.album.id.toString()
        val albumSpoof = albums[albumIdStr]

        var spoofedAlbum = spoofFullAlbum(details.album)
        val spoofAlbumArtists = albumSpoof?.artists
        var spoofedArtists = if (!spoofAlbumArtists.isNullOrEmpty()) {
            spoofAlbumArtists.toFullArtists()
        } else {
            details.artists
        }.map { spoofFullArtist(it) }

        val existingById = LinkedHashMap<String, FullTrackInfo>()
        for (disc in details.volumes) {
            for (t in disc) {
                val cid = cleanTrackId(t.id) ?: t.id
                existingById[cid] = t
            }
        }
        for ((k, v) in extraFetchedTracks) {
            if (!existingById.containsKey(k)) {
                existingById[k] = v
            }
        }

        val albumCover = spoofedAlbum.coverUri
        val replaceArtists = albumSpoof?.replaceArtistsInAlbumVolumes == true && spoofedArtists.isNotEmpty()

        fun finalizeTrack(raw: FullTrackInfo): FullTrackInfo {
            val cleanId = cleanTrackId(raw.id) ?: raw.id
            val trackSpoof = tracks[cleanId]
            var t = spoofFullTrackInfo(raw)
            if (t.albums.isEmpty()) {
                t = t.copy(albums = listOf(spoofedAlbum))
            }
            if (t.coverUri.isNullOrBlank() && !albumCover.isNullOrBlank()) {
                t = t.copy(coverUri = albumCover, ogImage = t.ogImage ?: albumCover)
            }
            if (replaceArtists && trackSpoof?.artists.isNullOrEmpty()) {
                t = t.copy(artists = spoofedArtists)
            }
            return t
        }

        val spoofVolumes = albumSpoof?.volumeTrackIds
        val finalVolumes: List<List<FullTrackInfo>> = if (!spoofVolumes.isNullOrEmpty()) {
            val merged = mutableListOf<List<FullTrackInfo>>()
            val seenIds = HashSet<String>()
            for (discIds in spoofVolumes) {
                val discTracks = mutableListOf<FullTrackInfo>()
                for (tid in discIds) {
                    seenIds.add(tid)
                    val rawTrack = existingById[tid] ?: synthesizeFullTrackInfo(tid) ?: continue
                    discTracks.add(finalizeTrack(rawTrack))
                }
                if (discTracks.isNotEmpty()) merged.add(discTracks)
            }
            // Сохраняем оставшиеся треки из ответа Яндекса, если они не были перечислены в spoofVolumes
            for (disc in details.volumes) {
                val remainder = disc.filter { (cleanTrackId(it.id) ?: it.id) !in seenIds }.map(::finalizeTrack)
                if (remainder.isNotEmpty()) {
                    if (merged.isEmpty()) merged.add(remainder) else merged[0] = merged[0] + remainder
                }
            }
            merged
        } else {
            details.volumes.map { disc -> disc.map(::finalizeTrack) }
        }

        // Наследование полей для одиночного трека-сингла (1 диск, 1 трек) как в main-api.ts
        if (finalVolumes.size == 1 && finalVolumes[0].size == 1) {
            val singleTrack = finalVolumes[0][0]
            val trackSpoof = tracks[cleanTrackId(singleTrack.id) ?: singleTrack.id]
            if (trackSpoof != null) {
                spoofedAlbum = spoofedAlbum.copy(
                    title = trackSpoof.title?.takeIf { it.isNotBlank() } ?: spoofedAlbum.title,
                    coverUri = trackSpoof.effectiveCoverUri ?: spoofedAlbum.coverUri
                )
                if (!trackSpoof.artists.isNullOrEmpty()) {
                    spoofedArtists = trackSpoof.artists.toFullArtists().map { spoofFullArtist(it) }
                }
            }
        }

        val finalIds = finalVolumes.flatten().map { it.id }.ifEmpty { details.allIds }
        val resolvedCount = maxOf(spoofedAlbum.trackCount, finalIds.size)
        return details.copy(
            album = spoofedAlbum.copy(trackCount = resolvedCount),
            artists = spoofedArtists,
            volumes = finalVolumes,
            allIds = finalIds
        )
    }

    fun collectMissingAlbumTrackIds(albumId: Long, existingTrackIds: Set<String>): List<String> {
        val volumes = albums[albumId.toString()]?.volumeTrackIds ?: return emptyList()
        return volumes.flatten().filter { it !in existingTrackIds }.distinct()
    }

    fun synthesizeAlbumDetailsWithTracks(
        albumId: Long,
        extraFetchedTracks: Map<String, FullTrackInfo> = emptyMap()
    ): AlbumDetailsWithTracks? {
        val albumSpoof = albums[albumId.toString()] ?: return null
        val stub = AlbumDetailsWithTracks(
            album = albumSpoof.toFullAlbumInfo().copy(id = albumId),
            artists = albumSpoof.effectiveArtists.orEmpty().toFullArtists(),
            volumes = emptyList(),
            allIds = albumSpoof.volumeTrackIds?.flatten().orEmpty()
        )
        return spoofAlbumDetailsWithTracks(stub, extraFetchedTracks)
    }

    fun spoofArtistTracksPage(
        artistId: String,
        tracksPage: ArtistTracksPage,
        extraResolvedTracks: Map<String, FullTrackInfo> = emptyMap()
    ): ArtistTracksPage {
        val updatedTracks = if (tracksPage.page == 0) {
            applyInsertionsToTracks(artistId, tracksPage.tracks, extraResolvedTracks)
        } else {
            tracksPage.tracks.map { spoofFullTrackInfo(it) }
        }
        val extraAdded = (updatedTracks.size - tracksPage.tracks.size).coerceAtLeast(0)
        val updatedTotal = tracksPage.total?.let { it + extraAdded }
        return tracksPage.copy(tracks = updatedTracks, total = updatedTotal)
    }

    fun spoofRotorResponse(response: RotorSessionResponse): RotorSessionResponse {
        if (!hasData() || response.sequence.isEmpty()) return response
        return response.copy(
            sequence = response.sequence.map { item ->
                val t = item.track
                if (t != null) item.copy(track = spoofFullTrackInfo(t)) else item
            }
        )
    }

    fun spoofSearchResponse(response: YandexMusicResponse): YandexMusicResponse {
        val result = response.result ?: return response
        if (!hasData()) return response
        val spoofedResults = result.results.map { item ->
            when (item.type) {
                "track" -> item.track?.let { item.copy(track = spoofTrackInfo(it)) } ?: item
                "album" -> item.album?.let { item.copy(album = spoofAlbumInfo(it)) } ?: item
                "artist" -> item.artist?.let { item.copy(artist = spoofArtist(it)) } ?: item
                else -> item
            }
        }
        return response.copy(result = result.copy(results = spoofedResults))
    }

    companion object {
        val EMPTY = FckCensorDatabase()

        private val parserJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun cleanTrackId(rawId: String?): String? {
            if (rawId.isNullOrBlank()) return null
            val trimmed = rawId.trim()
            if (isLocalTrackId(trimmed)) return null
            return trimmed.removePrefix("local:").substringBefore(":").takeIf { it.isNotBlank() }
        }

        fun isSyntheticTrackId(rawId: String?): Boolean {
            val numeric = cleanTrackId(rawId)?.toLongOrNull() ?: return false
            return numeric in FCK_CENSOR_CUSTOM_ID_MIN until FCK_CENSOR_CUSTOM_ID_MAX
        }

        private fun appendUrlVersion(url: String, version: String?): String {
            val v = version?.trim()?.takeIf { it.isNotEmpty() } ?: return url
            val sep = if ('?' in url) '&' else '?'
            return "$url${sep}v=$v"
        }

        fun parseListV2(
            rawJson: String,
            clientVersion: String = FCK_CENSOR_CLIENT_VERSION
        ): FckCensorDatabase {
            val root = parserJson.parseToJsonElement(rawJson) as? JsonObject
                ?: throw IllegalArgumentException("list_v2.json root is not a JSON object")
            val sourcesArray = root["sources"] as? JsonArray
                ?: throw IllegalArgumentException("list_v2.json missing 'sources' array")

            val tracks = LinkedHashMap<String, FckCensorTrackSpoof>()
            val albums = LinkedHashMap<String, FckCensorAlbumSpoof>()
            val artists = LinkedHashMap<String, FckCensorArtistSpoof>()
            val insertions = LinkedHashMap<String, MutableArtistInsertions>()
            val directUrls = LinkedHashMap<String, FckCensorDirectUrlEntry>()

            for (sourceElem in sourcesArray) {
                val sourceObj = sourceElem as? JsonObject ?: continue
                val supportedVersions = parseSupportedVersions(sourceObj["supportedVersions"])
                if (supportedVersions.isNotEmpty() && !FckCensorSemver.versionsSatisfies(clientVersion, supportedVersions)) {
                    continue
                }

                (sourceObj["tracks"] as? JsonObject)?.forEach { (id, elem) ->
                    if (!tracks.containsKey(id)) {
                        (elem as? JsonObject)?.let { tracks[id] = parseTrackSpoof(id, it) }
                    }
                }

                (sourceObj["albums"] as? JsonObject)?.forEach { (id, elem) ->
                    if (!albums.containsKey(id)) {
                        (elem as? JsonObject)?.let { albums[id] = parseAlbumSpoof(id, it) }
                    }
                }

                (sourceObj["artists"] as? JsonObject)?.forEach { (id, elem) ->
                    if (!artists.containsKey(id)) {
                        (elem as? JsonObject)?.let { artists[id] = parseArtistSpoof(id, it) }
                    }
                }

                (sourceObj["artistsInsertions"] as? JsonObject)?.forEach { (artistId, elem) ->
                    if (!insertions.containsKey(artistId)) {
                        (elem as? JsonObject)?.let { obj ->
                            insertions[artistId] = parseArtistInsertions(obj)
                        }
                    }
                }

                val storagesArray = sourceObj["tracksStorages"] as? JsonArray
                if (storagesArray != null) {
                    val sourceDirectUrls = LinkedHashMap<String, FckCensorDirectUrlEntry>()
                    for (storageElem in storagesArray) {
                        val storageObj = storageElem as? JsonObject ?: continue
                        val urlTemplate = storageObj.strOrNull("urlTemplate")

                        // Внутри хранилища явная запись в tracks приоритетнее trackIds (F_ckCensor / FckCensor)
                        val tracksMap = storageObj["tracks"] as? JsonObject
                        if (tracksMap != null) {
                            for ((tid, replElem) in tracksMap) {
                                var rawTarget: String? = null
                                var duration: Long? = null
                                var version: String? = null
                                when (replElem) {
                                    is JsonPrimitive -> {
                                        rawTarget = replElem.contentOrNull?.trim()
                                    }
                                    is JsonObject -> {
                                        rawTarget = replElem.entityIdOrNull("url")
                                        duration = replElem.longOrNull("durationMs")
                                        version = replElem.entityIdOrNull("v")
                                    }
                                    else -> Unit
                                }
                                if (!rawTarget.isNullOrBlank()) {
                                    val baseUrl = if (!rawTarget.contains("://") && !urlTemplate.isNullOrBlank()) {
                                        httpsifyFckCensorUrl(urlTemplate.replace("%%", rawTarget))
                                    } else {
                                        httpsifyFckCensorUrl(rawTarget)
                                    }
                                    val resolvedUrl = appendUrlVersion(baseUrl, version)
                                    if (!sourceDirectUrls.containsKey(tid)) {
                                        sourceDirectUrls[tid] = FckCensorDirectUrlEntry(url = resolvedUrl, durationMs = duration)
                                    }
                                }
                                if (duration != null && duration > 0L) {
                                    val existing = tracks[tid] ?: FckCensorTrackSpoof(id = tid)
                                    tracks[tid] = existing.mergeWithDuration(duration)
                                }
                            }
                        }

                        val trackIdsArr = storageObj["trackIds"] as? JsonArray
                        if (trackIdsArr != null && !urlTemplate.isNullOrBlank()) {
                            for (item in trackIdsArr) {
                                when (item) {
                                    is JsonPrimitive -> {
                                        val tid = item.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: continue
                                        val url = httpsifyFckCensorUrl(urlTemplate.replace("%%", tid))
                                        if (!sourceDirectUrls.containsKey(tid)) {
                                            sourceDirectUrls[tid] = FckCensorDirectUrlEntry(url = url, durationMs = null)
                                        }
                                    }
                                    is JsonObject -> {
                                        val tid = item.entityIdOrNull("id") ?: continue
                                        val duration = item.longOrNull("durationMs")
                                        val version = item.entityIdOrNull("v")
                                        val url = appendUrlVersion(
                                            httpsifyFckCensorUrl(urlTemplate.replace("%%", tid)),
                                            version
                                        )
                                        if (!sourceDirectUrls.containsKey(tid)) {
                                            sourceDirectUrls[tid] = FckCensorDirectUrlEntry(url = url, durationMs = duration)
                                        }
                                        if (duration != null && duration > 0L) {
                                            val existing = tracks[tid] ?: FckCensorTrackSpoof(id = tid)
                                            tracks[tid] = existing.mergeWithDuration(duration)
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                    // Более поздние sources перекрывают более ранние в tracksStorages (remote-api.ts)
                    directUrls.putAll(sourceDirectUrls)
                }
            }

            val trackAlbumIds = postProcess(insertions, tracks, albums)

            val immutableInsertions = insertions.mapValues { (_, v) ->
                FckCensorArtistInsertions(
                    tracks = v.tracks.toList(),
                    albums = v.albums.toList()
                )
            }

            return FckCensorDatabase(
                tracks = tracks,
                albums = albums,
                artists = artists,
                artistsInsertions = immutableInsertions,
                directUrlsByTrackId = directUrls,
                trackAlbumIdByTrackId = trackAlbumIds
            )
        }

        private fun postProcess(
            insertions: LinkedHashMap<String, MutableArtistInsertions>,
            tracks: LinkedHashMap<String, FckCensorTrackSpoof>,
            albums: LinkedHashMap<String, FckCensorAlbumSpoof>
        ): Map<String, String> {
            // 0. Выводим исполнителей альбома из его треков, если у самого альбома artists не заданы (F_ckCensor)
            for ((albumId, albumSpoof) in albums) {
                if (!albumSpoof.artists.isNullOrEmpty()) continue
                val volumes = albumSpoof.volumeTrackIds ?: continue
                val counts = LinkedHashMap<String, Int>()
                val artistsByKey = LinkedHashMap<String, List<FckCensorArtistSpoof>>()
                for (disc in volumes) {
                    for (tid in disc) {
                        val tArtists = tracks[tid]?.artists?.takeIf { it.isNotEmpty() } ?: continue
                        val key = tArtists.joinToString(",") { it.id ?: it.name.orEmpty() }
                        counts[key] = (counts[key] ?: 0) + 1
                        if (!artistsByKey.containsKey(key)) artistsByKey[key] = tArtists
                    }
                }
                val bestKey = counts.maxByOrNull { it.value }?.key
                val inferred = bestKey?.let { artistsByKey[it] }
                if (!inferred.isNullOrEmpty()) {
                    albums[albumId] = albumSpoof.copy(inferredArtists = inferred)
                }
            }

            // 1. collectAutoInsertions: соответствует main-api.ts: entity.artists?.length && entity.__fckCensor?.insertionIndex !== null
            for ((trackId, trackSpoof) in tracks) {
                val trackArtists = trackSpoof.artists
                if (!trackArtists.isNullOrEmpty() && !trackSpoof.hasExplicitNullInsertionIndex) {
                    val ins = FckCensorInsertion(releaseId = trackId, index = trackSpoof.insertionIndex)
                    for (artist in trackArtists) {
                        val aid = artist.id?.takeIf { it.isNotBlank() } ?: continue
                        val target = insertions.getOrPut(aid) { MutableArtistInsertions() }
                        if (target.tracks.none { it.releaseId == trackId }) {
                            target.tracks.add(ins)
                        }
                    }
                }
            }
            for ((albumId, albumSpoof) in albums) {
                val albumArtists = albumSpoof.effectiveArtists
                if (!albumArtists.isNullOrEmpty() && !albumSpoof.hasExplicitNullInsertionIndex) {
                    val ins = FckCensorInsertion(releaseId = albumId, index = albumSpoof.insertionIndex)
                    for (artist in albumArtists) {
                        val aid = artist.id?.takeIf { it.isNotBlank() } ?: continue
                        val target = insertions.getOrPut(aid) { MutableArtistInsertions() }
                        if (target.albums.none { it.releaseId == albumId }) {
                            target.albums.add(ins)
                        }
                    }
                }
            }

            // 2. inheritAlbumCovers и связь трек -> альбом (trackAlbums)
            val trackAlbumIds = LinkedHashMap<String, String>()
            for ((albumId, albumSpoof) in albums) {
                val albumCover = albumSpoof.effectiveCoverUri
                val volumes = albumSpoof.volumeTrackIds ?: continue
                for (disc in volumes) {
                    for (tid in disc) {
                        if (!trackAlbumIds.containsKey(tid)) trackAlbumIds[tid] = albumId
                        if (albumCover != null) {
                            val existing = tracks[tid] ?: continue
                            if (existing.coverUri == null) {
                                tracks[tid] = existing.copy(coverUri = albumCover)
                            }
                        }
                    }
                }
            }
            return trackAlbumIds
        }

        private class MutableArtistInsertions(
            val tracks: MutableList<FckCensorInsertion> = mutableListOf(),
            val albums: MutableList<FckCensorInsertion> = mutableListOf()
        )

        private fun <T> insertAtFckCensorIndex(list: MutableList<T>, item: T, index: Int?) {
            if (index == null) {
                list.add(item)
                return
            }
            val resolvedIndex = if (index < 0) {
                (list.size + 1 + index).coerceIn(0, list.size)
            } else {
                index.coerceIn(0, list.size)
            }
            list.add(resolvedIndex, item)
        }

        private fun parseSupportedVersions(elem: JsonElement?): List<String> = when (elem) {
            is JsonPrimitive -> listOfNotNull(elem.contentOrNull?.takeIf { it.isNotBlank() })
            is JsonArray -> elem.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
            else -> emptyList()
        }

        private fun parseArtistSpoof(fallbackId: String?, obj: JsonObject): FckCensorArtistSpoof {
            val coverUri = obj.strOrNull("coverUri")
                ?: (obj["cover"] as? JsonObject)?.strOrNull("uri")
                ?: obj.strOrNull("ogImage")
            val meta = obj["__fckCensor"] as? JsonObject
            val popularTrackIds = (meta?.get("popular") as? JsonArray)?.mapNotNull { elem ->
                (elem as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            }.orEmpty()
            return FckCensorArtistSpoof(
                id = obj.entityIdOrNull("id") ?: fallbackId,
                name = obj.strOrNull("name"),
                coverUri = coverUri,
                popularTrackIds = popularTrackIds
            )
        }

        private fun parseAlbumSpoof(fallbackId: String?, obj: JsonObject): FckCensorAlbumSpoof {
            val meta = obj["__fckCensor"] as? JsonObject
            val hasExplicitNull = meta != null &&
                meta.containsKey("insertionIndex") &&
                meta["insertionIndex"] is JsonNull
            val insertionIndex = if (!hasExplicitNull) meta?.intOrNull("insertionIndex") else null
            val replaceArtists = meta?.boolOrNull("replaceArtistsInAlbumVolumes")
            val artists = (obj["artists"] as? JsonArray)?.mapNotNull { elem ->
                (elem as? JsonObject)?.let { parseArtistSpoof(null, it) }
            }
            val volumes = (obj["volumes"] as? JsonArray)?.mapNotNull { discElem ->
                val discArr = discElem as? JsonArray ?: return@mapNotNull null
                discArr.mapNotNull { trackElem ->
                    when (trackElem) {
                        is JsonObject -> trackElem.entityIdOrNull("id")
                        is JsonPrimitive -> trackElem.contentOrNull?.takeIf { it.isNotBlank() }
                        else -> null
                    }
                }
            }
            val coverUri = obj.strOrNull("coverUri") ?: (obj["cover"] as? JsonObject)?.strOrNull("uri")
            return FckCensorAlbumSpoof(
                id = obj.entityIdOrNull("id") ?: fallbackId,
                title = obj.strOrNull("title"),
                releaseDate = obj.strOrNull("releaseDate"),
                year = obj.intOrNull("year"),
                coverUri = coverUri,
                ogImage = obj.strOrNull("ogImage"),
                type = obj.strOrNull("type"),
                trackCount = obj.intOrNull("trackCount"),
                artists = artists,
                volumeTrackIds = volumes,
                insertionIndex = insertionIndex,
                hasExplicitNullInsertionIndex = hasExplicitNull,
                replaceArtistsInAlbumVolumes = replaceArtists
            )
        }

        private fun parseTrackSpoof(fallbackId: String?, obj: JsonObject): FckCensorTrackSpoof {
            val meta = obj["__fckCensor"] as? JsonObject
            val hasExplicitNull = meta != null &&
                meta.containsKey("insertionIndex") &&
                meta["insertionIndex"] is JsonNull
            val insertionIndex = if (!hasExplicitNull) meta?.intOrNull("insertionIndex") else null
            val audioSourceId = meta?.entityIdOrNull("audioSourceId")
            val lyricsUrl = meta?.strOrNull("lyrics")?.let { httpsifyFckCensorUrl(it) }
            val artists = (obj["artists"] as? JsonArray)?.mapNotNull { elem ->
                (elem as? JsonObject)?.let { parseArtistSpoof(null, it) }
            }
            val albumsList = (obj["albums"] as? JsonArray)?.mapNotNull { elem ->
                (elem as? JsonObject)?.let { parseAlbumSpoof(null, it) }
            }
            return FckCensorTrackSpoof(
                id = obj.entityIdOrNull("id") ?: fallbackId,
                title = obj.strOrNull("title"),
                coverUri = obj.strOrNull("coverUri"),
                ogImage = obj.strOrNull("ogImage"),
                durationMs = obj.longOrNull("durationMs"),
                available = obj.boolOrNull("available"),
                artists = artists,
                albums = albumsList,
                insertionIndex = insertionIndex,
                hasExplicitNullInsertionIndex = hasExplicitNull,
                audioSourceId = audioSourceId,
                lyricsUrl = lyricsUrl
            )
        }

        private fun parseArtistInsertions(obj: JsonObject): MutableArtistInsertions {
            fun parseList(arr: JsonArray?): MutableList<FckCensorInsertion> {
                val out = mutableListOf<FckCensorInsertion>()
                arr?.forEach { elem ->
                    val itemObj = elem as? JsonObject ?: return@forEach
                    val releaseId = itemObj.entityIdOrNull("releaseId") ?: return@forEach
                    val idx = itemObj.intOrNull("index")
                    out.add(FckCensorInsertion(releaseId = releaseId, index = idx))
                }
                return out
            }
            return MutableArtistInsertions(
                tracks = parseList(obj["tracks"] as? JsonArray),
                albums = parseList(obj["albums"] as? JsonArray)
            )
        }

        private fun JsonObject.strOrNull(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

        private fun JsonObject.entityIdOrNull(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }

        private fun JsonObject.intOrNull(key: String): Int? =
            (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

        private fun JsonObject.longOrNull(key: String): Long? =
            (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }

        private fun JsonObject.boolOrNull(key: String): Boolean? =
            (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}

private fun List<FckCensorArtistSpoof>.toFullArtists(): List<FullArtistInfo> =
    mapNotNull { a ->
        val idLong = a.numericId ?: 0L
        val name = a.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        FullArtistInfo(id = idLong, name = name, available = true)
    }

private fun List<FckCensorArtistSpoof>.toTrackArtists(): List<TrackArtistInfo> =
    mapNotNull { a ->
        val idLong = a.numericId ?: 0L
        val name = a.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        TrackArtistInfo(id = idLong, name = name)
    }

private fun FckCensorAlbumSpoof.toFullAlbumInfo(): FullAlbumInfo = FullAlbumInfo(
    id = id?.toLongOrNull() ?: 0L,
    title = title ?: "",
    year = resolvedYear,
    trackCount = resolvedTrackCount ?: 0,
    coverUri = effectiveCoverUri
)
