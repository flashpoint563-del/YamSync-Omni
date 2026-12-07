package io.github.audiz.censor

import io.github.audiz.api.FckCensorRegistry
import io.github.audiz.models.AlbumDetailsWithTracks
import io.github.audiz.models.AlbumInfo
import io.github.audiz.models.ArtistAlbumItem
import io.github.audiz.models.ArtistBriefInfo
import io.github.audiz.models.ArtistCounts
import io.github.audiz.models.ArtistInfo
import io.github.audiz.models.ArtistTracksPage
import io.github.audiz.models.FCK_CENSOR_DEFAULT_LIST_URL
import io.github.audiz.models.FckCensorAudioReplacement
import io.github.audiz.models.FckCensorDatabase
import io.github.audiz.models.FckCensorSemver
import io.github.audiz.models.FullAlbumInfo
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.RotorSequenceItem
import io.github.audiz.models.RotorSessionResponse
import io.github.audiz.models.SearchResult
import io.github.audiz.models.TrackInfo
import io.github.audiz.models.TypedResult
import io.github.audiz.models.YandexMusicResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FckCensorParserAndSpoofTest {

    @Test
    fun semverSatisfiesSupportsComparatorsCaretAndTilde() {
        assertTrue(FckCensorSemver.versionSatisfies("2.5.0", ">=2.4.0"))
        assertTrue(FckCensorSemver.versionSatisfies("2.5.0", "^2.1.0"))
        assertTrue(FckCensorSemver.versionSatisfies("2.5.0", "~2.5.0"))
        assertFalse(FckCensorSemver.versionSatisfies("2.5.0", ">=3.0.0"))
        assertFalse(FckCensorSemver.versionSatisfies("2.5.0", "^1.9.0"))
        assertFalse(FckCensorSemver.versionSatisfies("2.5.0", "!=2.5.0"))
        assertTrue(FckCensorSemver.versionsSatisfies("2.5.0", listOf("^1.0.0", ">=2.5.0")))
    }

    @Test
    fun parseListV2HandlesSupportedVersionsStoragesInsertionsAndCoverInheritance() {
        val rawJson = """
            {
              "sources": [
                {
                  "supportedVersions": "^1.0.0",
                  "tracks": {
                    "100": { "title": "Should Be Skipped" }
                  }
                },
                {
                  "supportedVersions": ">=2.0.0",
                  "artists": {
                    "10": { "id": "10", "name": "Unblocked Artist", "coverUri": "avatars.yandex.net/artist10/%%" }
                  },
                  "albums": {
                    "200": {
                      "id": "200",
                      "title": "Real Album Title",
                      "year": 2024,
                      "coverUri": "avatars.yandex.net/album200/%%",
                      "artists": [{ "id": "10", "name": "Unblocked Artist" }],
                      "volumes": [[{ "id": "101" }, { "id": "102" }]],
                      "__fckCensor": { "insertionIndex": 0, "replaceArtistsInAlbumVolumes": true }
                    },
                    "201": {
                      "id": "201",
                      "title": "No Auto Insert Album",
                      "artists": [{ "id": "10", "name": "Unblocked Artist" }],
                      "__fckCensor": { "insertionIndex": null }
                    }
                  },
                  "tracks": {
                    "101": {
                      "id": "101",
                      "title": "Uncensored Song",
                      "artists": [{ "id": "10", "name": "Unblocked Artist" }],
                      "__fckCensor": { "insertionIndex": 0 }
                    },
                    "102": {
                      "id": "102",
                      "title": "Explicit Null Insertion Track",
                      "artists": [{ "id": "10", "name": "Unblocked Artist" }],
                      "__fckCensor": { "insertionIndex": null, "audioSourceId": "999" }
                    },
                    "103": {
                      "id": "103",
                      "title": "Tail Track",
                      "artists": [{ "id": "10", "name": "Unblocked Artist" }],
                      "__fckCensor": { "insertionIndex": -1 }
                    }
                  },
                  "tracksStorages": [
                    {
                      "urlTemplate": "cdn1.example.com/audio/%%.mp3",
                      "trackIds": [
                        "101",
                        { "id": "104", "durationMs": 215000 }
                      ]
                    }
                  ]
                },
                {
                  "supportedVersions": ["~2.5.0"],
                  "tracksStorages": [
                    {
                      "urlTemplate": "cdn2.example.org/files/%%",
                      "tracks": {
                        "101": { "url": "track_101.flac", "durationMs": 180000 }
                      }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val db = FckCensorDatabase.parseListV2(rawJson, clientVersion = "2.5.0")

        // Version filter skipped 100
        assertNull(db.getTrackSpoof("100"))

        // Later source tracksStorages overrides earlier source
        val repl101 = assertIs<FckCensorAudioReplacement.DirectUrl>(db.resolveAudioReplacement("101"))
        assertEquals("https://cdn2.example.org/files/track_101.flac", repl101.url)
        assertEquals(180000L, repl101.durationMs)

        // Track 102 uses audioSourceId redirect
        val repl102 = assertIs<FckCensorAudioReplacement.AudioSourceTrack>(db.resolveAudioReplacement("102"))
        assertEquals("999", repl102.sourceTrackId)

        // Track 104 got durationMs propagated from tracksStorages
        val repl104 = assertIs<FckCensorAudioReplacement.DirectUrl>(db.resolveAudioReplacement("104"))
        assertEquals("https://cdn1.example.com/audio/104.mp3", repl104.url)
        assertEquals(215000L, db.getTrackSpoof("104")?.durationMs)

        // inheritAlbumCovers applied album 200's coverUri to spoofed tracks 101 and 102
        assertEquals("avatars.yandex.net/album200/%%", db.getTrackSpoof("101")?.coverUri)
        assertEquals("avatars.yandex.net/album200/%%", db.getTrackSpoof("102")?.coverUri)

        // Auto insertions respected explicit null vs numeric indices
        val artistIns = db.getArtistInsertions("10")
        assertNotNull(artistIns)
        assertEquals(listOf("101", "103"), artistIns.tracks.map { it.releaseId })
        assertEquals(listOf("200"), artistIns.albums.map { it.releaseId })
    }

    @Test
    fun registrySpoofsSearchBriefAlbumRotorAndRespectsEnabledToggle() {
        val rawJson = """
            {
              "sources": [
                {
                  "artists": {
                    "10": { "id": "10", "name": "Real Artist", "coverUri": "cdn.test/artist.jpg" }
                  },
                  "albums": {
                    "200": {
                      "id": "200",
                      "title": "Real Album",
                      "coverUri": "cdn.test/album.jpg",
                      "artists": [{ "id": "10", "name": "Real Artist" }],
                      "volumes": [[{ "id": "101" }, { "id": "102" }]],
                      "__fckCensor": { "replaceArtistsInAlbumVolumes": true }
                    },
                    "300": {
                      "id": "300",
                      "title": "Single Release",
                      "coverUri": "cdn.test/single_album.jpg",
                      "volumes": [[{ "id": "103" }]]
                    }
                  },
                  "tracks": {
                    "101": { "id": "101", "title": "Real Track 1" },
                    "103": {
                      "id": "103",
                      "title": "Real Single Track",
                      "coverUri": "cdn.test/single_track.jpg",
                      "artists": [{ "id": "10", "name": "Real Artist" }]
                    }
                  },
                  "tracksStorages": [
                    {
                      "urlTemplate": "cdn.test/%%.mp3",
                      "trackIds": [{ "id": "101", "durationMs": 200000 }]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val db = FckCensorDatabase.parseListV2(rawJson)
        val registry = FckCensorRegistry(initialEnabled = true, initialDatabase = db)

        val censoredTrack101 = FullTrackInfo(
            id = "101",
            title = "Censored ***",
            available = false,
            durationMs = 0L,
            artists = listOf(FullArtistInfo(id = 10L, name = "Old Artist")),
            albums = listOf(FullAlbumInfo(id = 200L, title = "Old Album"))
        )

        val spoofedTrack101 = registry.spoofFullTrackInfo(censoredTrack101)
        assertEquals("Real Track 1", spoofedTrack101.title)
        assertTrue(spoofedTrack101.available)
        assertEquals(200000L, spoofedTrack101.durationMs)
        assertEquals("Real Artist", spoofedTrack101.artists.first().name)
        assertEquals("cdn.test/album.jpg", spoofedTrack101.coverUri)

        // Original censored metadata was preserved for Stage 1 fuzzy matching
        val origMeta = registry.getOriginalMeta("101")
        assertNotNull(origMeta)
        assertEquals("Censored ***", origMeta.title)
        assertEquals("Old Artist", origMeta.artist)

        // Album details: track 102 inherits album artists via replaceArtistsInAlbumVolumes = true
        val rawAlbum = AlbumDetailsWithTracks(
            album = FullAlbumInfo(id = 200L, title = "Old Album", trackCount = 1),
            artists = listOf(FullArtistInfo(id = 10L, name = "Old Artist")),
            volumes = listOf(
                listOf(
                    censoredTrack101,
                    FullTrackInfo(id = "102", title = "Normal Track 2", artists = listOf(FullArtistInfo(id = 99L, name = "Wrong")))
                )
            ),
            allIds = listOf("101", "102")
        )
        val spoofedAlbum = registry.spoofAlbumDetailsWithTracks(rawAlbum)
        assertEquals("Real Album", spoofedAlbum.album.title)
        assertEquals("Real Artist", spoofedAlbum.volumes[0][1].artists.first().name)

        // Single-track album inherits track title/cover/artists (1 volume, 1 track)
        val singleAlbum = AlbumDetailsWithTracks(
            album = FullAlbumInfo(id = 300L, title = "Old Single", trackCount = 1),
            artists = emptyList(),
            volumes = listOf(listOf(FullTrackInfo(id = "103", title = "Censored Single"))),
            allIds = listOf("103")
        )
        val spoofedSingle = registry.spoofAlbumDetailsWithTracks(singleAlbum)
        assertEquals("Real Single Track", spoofedSingle.album.title)
        assertEquals("cdn.test/single_track.jpg", spoofedSingle.album.coverUri)
        assertEquals("Real Artist", spoofedSingle.artists.first().name)

        // Search, Rotor, and Artist brief spoofing
        val searchResp = YandexMusicResponse(
            result = SearchResult(
                results = listOf(
                    TypedResult(type = "track", track = TrackInfo(id = "101", title = "Censored ***", durationMs = 0L)),
                    TypedResult(type = "album", album = AlbumInfo(id = 200L, title = "Old Album")),
                    TypedResult(type = "artist", artist = ArtistInfo(id = "10", name = "Old Artist", counts = ArtistCounts(tracks = 5, directAlbums = 1)))
                )
            )
        )
        val spoofedSearch = registry.spoofSearchResponse(searchResp)
        assertEquals("Real Track 1", spoofedSearch.result?.results?.get(0)?.track?.title)
        assertEquals("Real Album", spoofedSearch.result?.results?.get(1)?.album?.title)
        assertEquals("Real Artist", spoofedSearch.result?.results?.get(2)?.artist?.name)

        val rotorResp = RotorSessionResponse(
            radioSessionId = "sid",
            sequence = listOf(RotorSequenceItem(track = censoredTrack101))
        )
        assertEquals("Real Track 1", registry.spoofRotorResponse(rotorResp).sequence.first().track?.title)

        val brief = ArtistBriefInfo(
            id = "10",
            name = "Old Artist",
            popularTracks = listOf(FullTrackInfo(id = "500", title = "Normal Track")),
            albums = listOf(ArtistAlbumItem(id = 501L, title = "Normal Album"))
        )
        val spoofedBrief = registry.spoofArtistBriefInfo(brief)
        assertEquals("Real Artist", spoofedBrief.name)
        assertTrue(spoofedBrief.popularTracks.any { it.id == "103" && it.title == "Real Single Track" })
        assertTrue(spoofedBrief.albums.any { it.id == 200L && it.title == "Real Album" })

        val page0 = ArtistTracksPage(tracks = listOf(FullTrackInfo(id = "500", title = "Normal")), page = 0, perPage = 50, total = 1)
        val spoofedPage = registry.spoofArtistTracksPage("10", page0)
        assertEquals(2, spoofedPage.tracks.size)
        assertEquals(2, spoofedPage.total)

        // Turning off registry disables all spoofing and audio replacement immediately
        registry.isEnabled = false
        assertFalse(registry.isActive())
        assertNull(registry.resolveAudioReplacement("101"))
        assertEquals("Censored ***", registry.spoofFullTrackInfo(censoredTrack101).title)
        assertEquals("Old Artist", registry.spoofSearchResponse(searchResp).result?.results?.get(2)?.artist?.name)
    }

    @Test
    fun parseListV2SupportsFkCensorDataExtensionsVersionParamsLyricsPopularOrderAndSyntheticIds() {
        assertEquals(
            "https://raw.githubusercontent.com/fcensor-data/FkCensorData/main/list_v2.json",
            FCK_CENSOR_DEFAULT_LIST_URL
        )
        assertTrue(FckCensorSemver.versionsSatisfies("2.5.0", listOf(">=2.0.0 & <3.0.0")))
        assertFalse(FckCensorSemver.versionsSatisfies("2.5.0", listOf(">=2.0.0 & <2.5.0")))

        val fkJson = """
            {
              "sources": [
                {
                  "supportedVersions": ">=2.0.0 & <3.0.0",
                  "artists": {
                    "5330511": {
                      "__fckCensor": {
                        "popular": ["600000001000047", "600000001000046"]
                      }
                    }
                  },
                  "albums": {
                    "41250972": {
                      "title": "Synthetic Album",
                      "coverUri": "avatars.yandex.net/album41250972/%%",
                      "volumes": [[
                        { "id": "600000001000046" },
                        { "id": "600000001000047" }
                      ]]
                    }
                  },
                  "tracks": {
                    "600000001000046": {
                      "artists": [{ "id": 5330511, "name": "FACE" }],
                      "title": "ПОДРУГА ПОДРУГ",
                      "__fckCensor": {
                        "lyrics": "raw.githubusercontent.com/fcensor-data/FkCensorData/refs/heads/main/lyrics/600000001000046.lrc?v=1794774355"
                      }
                    },
                    "600000001000047": {
                      "artists": [{ "id": 5330511, "name": "FACE" }],
                      "title": "РЫТЬ"
                    }
                  },
                  "tracksStorages": [
                    {
                      "urlTemplate": "raw.githubusercontent.com/fcensor-data/FkCensorData_01/refs/heads/main/tracks/%%",
                      "tracks": {
                        "137300019": { "url": "override_137300019", "durationMs": 99500, "v": 42 }
                      },
                      "trackIds": [
                        { "id": 137300019, "durationMs": 99109, "v": 1796332240 },
                        { "id": 600000001000046, "durationMs": 180000, "v": 1794774355 },
                        { "id": 600000001000047, "durationMs": 170000 }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val db = FckCensorDatabase.parseListV2(fkJson, clientVersion = "2.5.0")

        // Explicit tracks entry wins over trackIds in the same storage and appends ?v=...
        val replOverride = assertIs<FckCensorAudioReplacement.DirectUrl>(db.resolveAudioReplacement("137300019"))
        assertEquals(
            "https://raw.githubusercontent.com/fcensor-data/FkCensorData_01/refs/heads/main/tracks/override_137300019?v=42",
            replOverride.url
        )
        assertEquals(99500L, replOverride.durationMs)

        // Synthetic ID 600000001000046 resolved with ?v=..., lyrics URL, cover, and album association
        assertTrue(FckCensorDatabase.isSyntheticTrackId("600000001000046"))
        assertFalse(FckCensorDatabase.isSyntheticTrackId("137300019"))
        val repl46 = assertIs<FckCensorAudioReplacement.DirectUrl>(db.resolveAudioReplacement("600000001000046"))
        assertEquals(
            "https://raw.githubusercontent.com/fcensor-data/FkCensorData_01/refs/heads/main/tracks/600000001000046?v=1794774355",
            repl46.url
        )
        assertEquals(
            "https://raw.githubusercontent.com/fcensor-data/FkCensorData/refs/heads/main/lyrics/600000001000046.lrc?v=1794774355",
            db.getTrackLyricsUrl("600000001000046")
        )

        val synthTrack = db.synthesizeFullTrackInfo("600000001000046")
        assertNotNull(synthTrack)
        assertEquals("ПОДРУГА ПОДРУГ", synthTrack.title)
        assertEquals("FACE", synthTrack.artists.firstOrNull()?.name)
        assertEquals("Synthetic Album", synthTrack.albums.firstOrNull()?.title)
        assertEquals("avatars.yandex.net/album41250972/%%", synthTrack.coverUri)

        // Inferred album artists allow album insertion and synthesis without explicit album.artists
        val synthAlbum = db.synthesizeAlbumDetailsWithTracks(41250972L)
        assertNotNull(synthAlbum)
        assertEquals("FACE", synthAlbum.artists.firstOrNull()?.name)
        assertEquals(2, synthAlbum.volumes.first().size)

        // Popular order places 600000001000047 before 600000001000046
        val artistTracks = db.applyInsertionsToTracks("5330511", emptyList(), emptyMap())
        assertEquals(listOf("600000001000047", "600000001000046"), artistTracks.map { it.id })
    }
}
