package io.github.audiz.api

import io.github.audiz.models.AlbumReleaseType
import kotlin.test.Test
import kotlin.test.assertEquals

class ArtistAndAlbumParserTest {
    @Test
    fun parseArtistBriefInfoExtractsCountsAlbumsAndPopularTracks() {
        val payload = """
            {
              "result": {
                "artist": {
                  "id": "41052",
                  "name": "Daft Punk",
                  "cover": { "uri": "avatars.yandex.net/get-music-content/1/%%" },
                  "genres": ["electronic", "house"],
                  "counts": {
                    "tracks": 120,
                    "directAlbums": 14
                  },
                  "likesCount": 98765
                },
                "popularTracks": [
                  { "id": "101", "title": "Get Lucky", "durationMs": 248000 },
                  { "id": "102", "title": "One More Time", "durationMs": 320000 }
                ],
                "albums": [
                  { "id": 10, "title": "Discovery", "year": 2001, "trackCount": 14, "type": "album" },
                  { "id": 20, "title": "Random Access Memories", "year": 2013, "trackCount": 13, "type": "album" }
                ],
                "alsoAlbums": [
                  { "id": 20, "title": "Random Access Memories", "year": 2013, "trackCount": 13, "type": "album" },
                  { "id": 30, "title": "Tron: Legacy", "year": 2010, "trackCount": 22, "type": "compilation" }
                ]
              }
            }
        """.trimIndent()

        val brief = parseArtistBriefInfo(payload, fallbackArtistId = "41052")
        assertEquals("41052", brief.id)
        assertEquals("Daft Punk", brief.name)
        assertEquals(listOf("electronic", "house"), brief.genres)
        assertEquals(120, brief.trackCount)
        assertEquals(14, brief.directAlbumsCount)
        assertEquals(98765, brief.likesCount)
        assertEquals(listOf("101", "102"), brief.popularTracks.map { it.id })
        assertEquals(listOf(20L, 30L, 10L), brief.albums.map { it.id })
        assertEquals(AlbumReleaseType.COMPILATION, brief.albums[1].releaseType)
    }

    @Test
    fun parseArtistAlbumsClassifiesSinglesAndAlbumsAndSortsByYearDesc() {
        val payload = """
            {
              "result": {
                "albums": [
                  { "id": 1, "title": "Old Single", "year": 2018, "trackCount": 1, "type": "single" },
                  { "id": 2, "title": "Fresh LP", "releaseDate": "2024-05-10T00:00:00+00:00", "trackCount": 11, "type": "album" },
                  { "id": 3, "title": "Other Release", "year": 2021, "trackCount": 5, "type": "podcast" }
                ]
              }
            }
        """.trimIndent()

        val albums = parseArtistAlbums(payload)
        assertEquals(listOf(2L, 3L, 1L), albums.map { it.id })
        assertEquals(AlbumReleaseType.ALBUM, albums[0].releaseType)
        assertEquals(2024, albums[0].year)
        assertEquals(AlbumReleaseType.OTHER, albums[1].releaseType)
        assertEquals(AlbumReleaseType.SINGLE, albums[2].releaseType)
    }

    @Test
    fun parseArtistTracksPagePreservesPopularityOrderAndPager() {
        val payload = """
            {
              "result": {
                "pager": { "page": 1, "perPage": 50, "total": 135 },
                "tracks": [
                  { "id": "t3", "title": "Third Popular" },
                  { "id": "t1", "title": "First Popular" },
                  { "id": "t2", "title": "Second Popular" }
                ]
              }
            }
        """.trimIndent()

        val page = parseArtistTracksPage(payload, requestedPage = 1, requestedPageSize = 50)
        assertEquals(1, page.page)
        assertEquals(50, page.perPage)
        assertEquals(135, page.total)
        assertEquals(listOf("t3", "t1", "t2"), page.tracks.map { it.id })
    }

    @Test
    fun parseAlbumDetailsWithTracksPreservesMultiDiscVolumesAndOrder() {
        val payload = """
            {
              "result": {
                "id": 777,
                "title": "Double Disc Album",
                "year": 2023,
                "genre": "rock",
                "trackCount": 3,
                "coverUri": "avatars.yandex.net/get-music-content/777/%%",
                "artists": [
                  { "id": 11, "name": "Main Artist" },
                  { "id": 12, "name": "Guest Artist" }
                ],
                "volumes": [
                  [
                    { "id": "10", "title": "Disc 1 Track 1" },
                    { "id": "11", "title": "Disc 1 Track 2" }
                  ],
                  [
                    { "id": "20", "title": "Disc 2 Track 1" }
                  ]
                ]
              }
            }
        """.trimIndent()

        val details = parseAlbumDetailsWithTracks(payload, fallbackAlbumId = 777L)
        assertEquals(777L, details.album.id)
        assertEquals("Double Disc Album", details.album.title)
        assertEquals(2023, details.album.year)
        assertEquals("rock", details.album.genre)
        assertEquals(3, details.album.trackCount)
        assertEquals(listOf(11L, 12L), details.artists.map { it.id })
        assertEquals(2, details.volumes.size)
        assertEquals(listOf("10", "11"), details.volumes[0].map { it.id })
        assertEquals(listOf("20"), details.volumes[1].map { it.id })
        assertEquals(listOf("10", "11", "20"), details.allIds)
        assertEquals(listOf("10", "11", "20"), details.flatTracks.map { it.id })
    }
}
