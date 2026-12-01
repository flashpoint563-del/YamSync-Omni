package io.github.audiz.player

import io.github.audiz.models.AlbumInfo
import io.github.audiz.models.ArtistInfo
import io.github.audiz.models.FullAlbumInfo
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.TrackArtistInfo
import io.github.audiz.models.TrackInfo
import io.github.audiz.models.TypedResult
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail

class PlayerArtistResolverTest {
    @Test
    fun localTrackWithZeroArtistIdResolvesByName() = runBlocking {
        val track = FullTrackInfo(
            id = "local:/music/Lana Del Rey — West Coast.m4a",
            artists = listOf(FullArtistInfo(id = 0, name = "Lana Del Rey"))
        )
        val artist = resolvePlayerArtist(track, "Lana Del Rey", { fail("Local paths must not be sent as track IDs") }) { query ->
            assertEquals("Lana Del Rey", query)
            listOf(ArtistInfo("9", "Unrelated artist"), ArtistInfo("111", "Lana Del Rey"))
        }
        assertEquals(111L, artist?.id)
        assertEquals("Lana Del Rey", artist?.name)
    }

    @Test
    fun knownArtistDoesNotRequireNetworkLookup() = runBlocking {
        val expected = FullArtistInfo(id = 111, name = "Artist")
        val artist = resolvePlayerArtist(
            FullTrackInfo(id = "1", artists = listOf(expected)), "Artist",
            { fail("Metadata already contains artist ID") }, { fail("Metadata already contains artist ID") }
        )
        assertEquals(expected, artist)
    }

    @Test
    fun remoteTrackCanRecoverArtistFromTrackDetails() = runBlocking {
        val expected = FullArtistInfo(id = 222, name = "Artist")
        val artist = resolvePlayerArtist(FullTrackInfo(id = "123"), "Artist", { id ->
            assertEquals("123", id)
            FullTrackInfo(id = id, artists = listOf(expected))
        }, { fail("Track details should resolve the artist") })
        assertEquals(expected, artist)
    }

    @Test
    fun unrelatedSearchResultDoesNotOpenAnotherArtist() = runBlocking {
        val artist = resolvePlayerArtist(
            FullTrackInfo(id = "local:/music/song.m4a", artists = listOf(FullArtistInfo(name = "Artist"))),
            "Artist", { fail("Local track") }, { listOf(ArtistInfo("111", "Other Artist")) }
        )
        assertNull(artist)
    }

    @Test
    fun missingArtistNameUsesPlayerMetadataAndIgnoresCase() = runBlocking {
        val artist = resolvePlayerArtist(FullTrackInfo(id = "local:/music/song.m4a"), " Artist ", { fail("Local track") }) {
            assertEquals("Artist", it)
            listOf(ArtistInfo("111", "ARTIST"))
        }
        assertEquals(111L, artist?.id)
    }

    @Test
    fun directAlbumInMetadataResolvesWithoutNetworkLookup() = runBlocking {
        val expected = FullAlbumInfo(id = 555L, title = "Purple Noon")
        val album = resolvePlayerAlbum(
            track = FullTrackInfo(id = "1", albums = listOf(expected)),
            getTrackDetails = { fail("Album already present") },
            searchAlbumsAndTracks = { fail("Album already present") }
        )
        assertEquals(expected, album)
    }

    @Test
    fun remoteTrackWithoutAlbumsRecoversAlbumFromTrackDetails() = runBlocking {
        val expected = FullAlbumInfo(id = 777L, title = "Junk")
        val album = resolvePlayerAlbum(
            track = FullTrackInfo(id = "999", title = "Walkway Blues"),
            getTrackDetails = { id ->
                assertEquals("999", id)
                FullTrackInfo(id = id, albums = listOf(expected))
            },
            searchAlbumsAndTracks = { fail("Details should resolve album") }
        )
        assertEquals(expected, album)
    }

    @Test
    fun localTrackIgnoresDiskPlaceholderAndResolvesAlbumBySearch() = runBlocking {
        val track = FullTrackInfo(
            id = "local:/music/Haunt.m4a",
            title = "Haunt",
            artists = listOf(FullArtistInfo(id = 0, name = "Washed Out")),
            albums = listOf(FullAlbumInfo(id = 0L, title = "На диске (M4A)"))
        )
        val album = resolvePlayerAlbum(
            track = track,
            getTrackDetails = { id ->
                assertEquals("444", id)
                FullTrackInfo(id = id, albums = listOf(FullAlbumInfo(id = 888L, title = "Purple Noon")))
            },
            searchAlbumsAndTracks = { query ->
                assertEquals("Washed Out Haunt", query)
                listOf(
                    TypedResult(
                        type = "track",
                        track = TrackInfo(
                            id = "444",
                            title = "Haunt",
                            durationMs = 310_000L,
                            artists = listOf(TrackArtistInfo(id = 10L, name = "Washed Out"))
                        )
                    )
                )
            }
        )
        assertEquals(888L, album?.id)
        assertEquals("Purple Noon", album?.title)
    }

    @Test
    fun localTrackWithAlbumTagMatchesAlbumSearchDirectly() = runBlocking {
        val track = FullTrackInfo(
            id = "local:/music/Haunt.m4a",
            title = "Haunt",
            artists = listOf(FullArtistInfo(id = 0, name = "Washed Out")),
            albums = listOf(FullAlbumInfo(id = 0L, title = "Purple Noon"))
        )
        val album = resolvePlayerAlbum(
            track = track,
            getTrackDetails = { fail("Album search should resolve directly") },
            searchAlbumsAndTracks = { query ->
                assertEquals("Washed Out Purple Noon", query)
                listOf(
                    TypedResult(
                        type = "album",
                        album = AlbumInfo(id = 321L, title = "Purple Noon", trackCount = 10)
                    )
                )
            }
        )
        assertEquals(321L, album?.id)
        assertEquals("Purple Noon", album?.title)
    }

    @Test
    fun multiArtistTrackReturnsAllArtistsWithoutNetworkLookup() = runBlocking {
        val first = FullArtistInfo(id = 10L, name = "Artist One")
        val second = FullArtistInfo(id = 20L, name = "Artist Two")
        val artists = resolvePlayerArtists(
            track = FullTrackInfo(id = "123", artists = listOf(first, second)),
            fallbackName = "Artist One, Artist Two",
            getTrackDetails = { fail("All artists already have valid IDs") },
            searchArtists = { fail("All artists already have valid IDs") }
        )
        assertEquals(listOf(first, second), artists)
    }

    @Test
    fun remoteTrackWithPartialArtistIdsEnrichesAllArtistsFromDetails() = runBlocking {
        val first = FullArtistInfo(id = 10L, name = "Artist One")
        val second = FullArtistInfo(id = 20L, name = "Artist Two")
        val artists = resolvePlayerArtists(
            track = FullTrackInfo(id = "555", artists = listOf(FullArtistInfo(id = 0L, name = "Artist One"))),
            fallbackName = "Artist One",
            getTrackDetails = { id ->
                assertEquals("555", id)
                FullTrackInfo(id = id, artists = listOf(first, second))
            },
            searchArtists = { fail("Track details should enrich multi-artist list") }
        )
        assertEquals(listOf(first, second), artists)
    }

    @Test
    fun localTrackWithMultipleNamedArtistsResolvesEachBySearch() = runBlocking {
        val track = FullTrackInfo(
            id = "local:/music/collab.flac",
            artists = listOf(
                FullArtistInfo(id = 0L, name = "Artist A"),
                FullArtistInfo(id = 0L, name = "Artist B")
            )
        )
        val artists = resolvePlayerArtists(
            track = track,
            fallbackName = "Artist A, Artist B",
            getTrackDetails = { fail("Local track must not query track details") },
            searchArtists = { name ->
                when (name) {
                    "Artist A" -> listOf(ArtistInfo("101", "Artist A"))
                    "Artist B" -> listOf(ArtistInfo("202", "Artist B"))
                    else -> emptyList()
                }
            }
        )
        assertEquals(listOf(101L, 202L), artists.map { it.id })
        assertEquals(listOf("Artist A", "Artist B"), artists.map { it.name })
    }
}
