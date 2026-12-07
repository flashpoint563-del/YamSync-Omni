package io.github.audiz.api

import io.github.audiz.models.AlbumDetailsWithTracks
import io.github.audiz.models.ArtistAlbumItem
import io.github.audiz.models.ArtistBriefInfo
import io.github.audiz.models.ArtistTracksPage
import io.github.audiz.models.FckCensorAudioReplacement
import io.github.audiz.models.FckCensorDatabase
import io.github.audiz.models.FckCensorOriginalTrackMeta
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.RotorSessionResponse
import io.github.audiz.models.TrackInfo
import io.github.audiz.models.YandexMusicResponse
import kotlin.concurrent.Volatile

/**
 * Потокобезопасный реестр базы подмен FckCensor в рамках сессии [MusicRepository].
 * Хранит активную иммутабельную базу [FckCensorDatabase], флаг включения [isEnabled]
 * и кэш исходных (до подмены) названий/исполнителей треков для нечёткого сопоставления с локальными файлами.
 */
class FckCensorRegistry(
    initialEnabled: Boolean = true,
    initialDatabase: FckCensorDatabase = FckCensorDatabase.EMPTY
) {
    @Volatile
    var isEnabled: Boolean = initialEnabled

    @Volatile
    var database: FckCensorDatabase = initialDatabase
        private set

    @Volatile
    private var originalMetaByTrackId: Map<String, FckCensorOriginalTrackMeta> = emptyMap()

    @Volatile
    var bypassedAudioTrackIds: Set<String> = emptySet()

    fun updateDatabase(newDatabase: FckCensorDatabase) {
        database = newDatabase
    }

    fun clearDatabase() {
        database = FckCensorDatabase.EMPTY
    }

    fun isActive(): Boolean = isEnabled && database.hasData()

    fun resolveAudioReplacement(trackId: String): FckCensorAudioReplacement? {
        if (!isActive()) return null
        val cleanId = FckCensorDatabase.cleanTrackId(trackId)
        if (cleanId != null && cleanId in bypassedAudioTrackIds) return null
        return database.resolveAudioReplacement(trackId)
    }

    fun hasAudioReplacement(trackId: String): Boolean = resolveAudioReplacement(trackId) != null

    fun hasAnyAudioReplacement(trackId: String): Boolean {
        if (!isActive()) return false
        return database.resolveAudioReplacement(trackId) != null
    }

    fun isMetadataSpoofed(trackId: String): Boolean {
        if (!isActive()) return false
        val cleanId = FckCensorDatabase.cleanTrackId(trackId) ?: return false
        return database.tracks.containsKey(cleanId)
    }

    fun isAlbumSpoofed(albumId: Long?): Boolean {
        if (!isActive() || albumId == null || albumId <= 0L) return false
        return database.albums.containsKey(albumId.toString())
    }

    fun getTrackLyricsUrl(trackId: String): String? {
        if (!isActive()) return null
        return database.getTrackLyricsUrl(trackId)
    }

    fun recordOriginalMeta(track: FullTrackInfo) {
        val cleanId = FckCensorDatabase.cleanTrackId(track.id) ?: return
        val db = database
        if (!db.tracks.containsKey(cleanId) && !db.albums.containsKey(track.albums.firstOrNull()?.id?.toString())) {
            return
        }
        val title = track.title.trim()
        val artist = track.artists.joinToString(", ") { it.name }.trim()
        if (title.isBlank() && artist.isBlank()) return
        val current = originalMetaByTrackId
        if (current.containsKey(cleanId)) return
        val updated = LinkedHashMap<String, FckCensorOriginalTrackMeta>(minOf(current.size + 1, MAX_ORIGINAL_CACHE))
        if (current.size >= MAX_ORIGINAL_CACHE) {
            var skipFirst = true
            for ((k, v) in current) {
                if (skipFirst) {
                    skipFirst = false
                    continue
                }
                updated[k] = v
            }
        } else {
            updated.putAll(current)
        }
        updated[cleanId] = FckCensorOriginalTrackMeta(
            title = title,
            artist = artist,
            durationMs = track.durationMs
        )
        originalMetaByTrackId = updated
    }

    fun getOriginalMeta(trackId: String): FckCensorOriginalTrackMeta? {
        val cleanId = FckCensorDatabase.cleanTrackId(trackId) ?: return null
        return originalMetaByTrackId[cleanId]
    }

    fun spoofFullTrackInfo(track: FullTrackInfo): FullTrackInfo {
        if (!isActive()) return track
        recordOriginalMeta(track)
        return database.spoofFullTrackInfo(track)
    }

    fun spoofTrackInfo(track: TrackInfo): TrackInfo {
        if (!isActive()) return track
        return database.spoofTrackInfo(track)
    }

    fun spoofSearchResponse(response: YandexMusicResponse): YandexMusicResponse {
        if (!isActive()) return response
        return database.spoofSearchResponse(response)
    }

    fun spoofRotorResponse(response: RotorSessionResponse): RotorSessionResponse {
        if (!isActive()) return response
        return database.spoofRotorResponse(response)
    }

    fun spoofArtistBriefInfo(
        brief: ArtistBriefInfo,
        extraTracks: Map<String, FullTrackInfo> = emptyMap(),
        extraAlbums: Map<Long, ArtistAlbumItem> = emptyMap()
    ): ArtistBriefInfo {
        if (!isActive()) return brief
        brief.popularTracks.forEach { recordOriginalMeta(it) }
        extraTracks.values.forEach { recordOriginalMeta(it) }
        return database.spoofArtistBriefInfo(brief, extraTracks, extraAlbums)
    }

    fun spoofArtistAlbums(artistId: String, albums: List<ArtistAlbumItem>): List<ArtistAlbumItem> {
        if (!isActive()) return albums
        return database.applyInsertionsToAlbums(artistId, albums)
    }

    fun spoofArtistTracksPage(
        artistId: String,
        tracksPage: ArtistTracksPage,
        extraTracks: Map<String, FullTrackInfo> = emptyMap()
    ): ArtistTracksPage {
        if (!isActive()) return tracksPage
        tracksPage.tracks.forEach { recordOriginalMeta(it) }
        extraTracks.values.forEach { recordOriginalMeta(it) }
        return database.spoofArtistTracksPage(artistId, tracksPage, extraTracks)
    }

    fun collectMissingArtistTrackIds(artistId: String, existingTrackIds: Set<String>): List<String> {
        if (!isActive()) return emptyList()
        return database.collectMissingArtistTrackIds(artistId, existingTrackIds)
    }

    fun collectMissingAlbumTrackIds(albumId: Long, existingTrackIds: Set<String>): List<String> {
        if (!isActive()) return emptyList()
        return database.collectMissingAlbumTrackIds(albumId, existingTrackIds)
    }

    fun spoofAlbumDetailsWithTracks(
        details: AlbumDetailsWithTracks,
        extraFetchedTracks: Map<String, FullTrackInfo> = emptyMap()
    ): AlbumDetailsWithTracks {
        if (!isActive()) return details
        details.volumes.forEach { disc -> disc.forEach { recordOriginalMeta(it) } }
        extraFetchedTracks.values.forEach { recordOriginalMeta(it) }
        return database.spoofAlbumDetailsWithTracks(details, extraFetchedTracks)
    }

    fun synthesizeAlbumDetailsWithTracks(
        albumId: Long,
        extraFetchedTracks: Map<String, FullTrackInfo> = emptyMap()
    ): AlbumDetailsWithTracks? {
        if (!isActive()) return null
        extraFetchedTracks.values.forEach { recordOriginalMeta(it) }
        return database.synthesizeAlbumDetailsWithTracks(albumId, extraFetchedTracks)
    }

    fun synthesizeFullTrackInfo(trackId: String): FullTrackInfo? {
        if (!isActive()) return null
        return database.synthesizeFullTrackInfo(trackId)
    }

    companion object {
        private const val MAX_ORIGINAL_CACHE = 4096
    }
}
