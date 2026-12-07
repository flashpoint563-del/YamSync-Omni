package io.github.audiz.ui

import io.github.audiz.models.AlbumInfo
import io.github.audiz.models.ArtistInfo
import io.github.audiz.models.PlaylistInfo
import io.github.audiz.models.SearchResult
import io.github.audiz.models.TrackInfo
import io.github.audiz.models.TypedResult
import io.github.audiz.models.WaveSearchResultId
import io.github.audiz.models.WaveSearchResultInfo
import io.github.audiz.models.YandexMusicResponse
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchResultGroupingTest {

    private fun trackResult(id: String, title: String = "Track $id") = TypedResult(
        type = "track",
        track = TrackInfo(id = id, title = title, durationMs = 180_000L)
    )

    private fun artistResult(id: String, name: String = "Artist $id") = TypedResult(
        type = "artist",
        artist = ArtistInfo(id = id, name = name)
    )

    private fun albumResult(id: Long, title: String = "Album $id") = TypedResult(
        type = "album",
        album = AlbumInfo(id = id, title = title, trackCount = 10)
    )

    private fun playlistResult(uid: Long, kind: Long, title: String = "Playlist $uid") = TypedResult(
        type = "playlist",
        playlist = PlaylistInfo(uid = uid, kind = kind, title = title, trackCount = 15)
    )

    private fun waveResult(tag: String, title: String = "Wave $tag") = TypedResult(
        type = "wave",
        wave = WaveSearchResultInfo(id = WaveSearchResultId(tag = tag, type = "artist"), title = title)
    )

    @Test
    fun filterOptionsHiddenForSingleCategoryAndShownWithCountsForMultiple() {
        val singleCategory = listOf(trackResult("1"), trackResult("2"))
        assertTrue(buildSearchFilterOptions(singleCategory).isEmpty())

        val mixed = listOf(
            trackResult("1"),
            trackResult("2"),
            artistResult("a1"),
            albumResult(10L),
            playlistResult(1L, 100L)
        )
        val options = buildSearchFilterOptions(mixed)
        assertEquals(
            listOf(
                SearchFilterOption(SearchResultFilter.ALL, 5),
                SearchFilterOption(SearchResultFilter.TRACKS, 2),
                SearchFilterOption(SearchResultFilter.ARTISTS, 1),
                SearchFilterOption(SearchResultFilter.ALBUMS, 1),
                SearchFilterOption(SearchResultFilter.PLAYLISTS, 1)
            ),
            options
        )
    }

    @Test
    fun allModePlacesBestResultFirstThenTracksBeforeOtherSectionsWithoutDuplicates() {
        val bestArtistJson = Json.parseToJsonElement(
            """{"type":"best_result_artist","best_result_artist":{"artist":{"id":"a1","name":"Best Artist"}}}"""
        )
        val bestWaveJson = Json.parseToJsonElement(
            """{"type":"best_result_wave","best_result_wave":{"stationId":"artist:a1","title":"Волна артиста"}}"""
        )
        val response = YandexMusicResponse(
            result = SearchResult(
                text = "query",
                bestResults = listOf(bestArtistJson, bestWaveJson),
                results = listOf(
                    trackResult("local:1", "Offline Track"),
                    artistResult("a1", "Best Artist"),
                    waveResult("artist:a1", "Волна артиста"),
                    albumResult(100L, "Top Album"),
                    trackResult("t2", "Online Track"),
                    artistResult("a2", "Second Artist"),
                    playlistResult(7L, 33L, "Mix")
                )
            )
        )

        val rows = buildSearchDisplayRows(response, SearchResultFilter.ALL)

        val headerKinds = rows.filterIsInstance<SearchDisplayRow.SectionHeader>().map { it.kind }
        assertEquals(
            listOf(
                SearchSectionKind.BEST,
                SearchSectionKind.TRACKS,
                SearchSectionKind.ARTISTS,
                SearchSectionKind.ALBUMS,
                SearchSectionKind.PLAYLISTS
            ),
            headerKinds
        )

        // Best section contains artist a1 + wave, and neither is duplicated below
        val bestHeaderIdx = rows.indexOfFirst { it is SearchDisplayRow.SectionHeader && it.kind == SearchSectionKind.BEST }
        val tracksHeaderIdx = rows.indexOfFirst { it is SearchDisplayRow.SectionHeader && it.kind == SearchSectionKind.TRACKS }
        val bestItems = rows.subList(bestHeaderIdx + 1, tracksHeaderIdx).filterIsInstance<SearchDisplayRow.ResultItem>()
        assertEquals(2, bestItems.size)
        assertEquals("a1", bestItems[0].item.artist?.id)
        assertTrue(bestItems[0].isBestResult)
        assertEquals("Волна артиста", bestItems[1].item.wave?.title)
        assertTrue(bestItems[1].isBestResult)

        // Tracks section starts with local track, followed by online track
        val artistsHeaderIdx = rows.indexOfFirst { it is SearchDisplayRow.SectionHeader && it.kind == SearchSectionKind.ARTISTS }
        val trackItems = rows.subList(tracksHeaderIdx + 1, artistsHeaderIdx).filterIsInstance<SearchDisplayRow.ResultItem>()
        assertEquals(listOf("local:1", "t2"), trackItems.map { it.item.track?.id })
        assertFalse(trackItems[0].isBestResult)
    }

    @Test
    fun specificFilterIncludesBestMatchingItemWithoutSectionHeaders() {
        val bestArtistJson = Json.parseToJsonElement(
            """{"type":"best_result_artist","best_result_artist":{"artist":{"id":"a1","name":"Best Artist"}}}"""
        )
        val response = YandexMusicResponse(
            result = SearchResult(
                text = "artist",
                bestResults = listOf(bestArtistJson),
                results = listOf(
                    artistResult("a1", "Best Artist"),
                    trackResult("t1"),
                    artistResult("a2", "Other Artist")
                )
            )
        )

        val rows = buildSearchDisplayRows(response, SearchResultFilter.ARTISTS)
        assertTrue(rows.none { it is SearchDisplayRow.SectionHeader })
        val items = rows.filterIsInstance<SearchDisplayRow.ResultItem>()
        assertEquals(listOf("a1", "a2"), items.map { it.item.artist?.id })
        assertTrue(items[0].isBestResult)
        assertFalse(items[1].isBestResult)
    }

    @Test
    fun duplicateItemsGenerateStrictlyUniqueKeys() {
        val response = YandexMusicResponse(
            result = SearchResult(
                text = "dup",
                results = listOf(
                    trackResult("same_id"),
                    trackResult("same_id"),
                    albumResult(42L),
                    albumResult(42L)
                )
            )
        )

        val rows = buildSearchDisplayRows(response, SearchResultFilter.ALL)
        val keys = rows.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }
}
