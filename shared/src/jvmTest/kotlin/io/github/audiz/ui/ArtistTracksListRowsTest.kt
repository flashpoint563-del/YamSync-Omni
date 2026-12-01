package io.github.audiz.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot
import io.github.audiz.models.AlbumDetailsWithTracks
import io.github.audiz.models.FullAlbumInfo
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtistTracksListRowsTest {

    private fun track(id: String, title: String = "Track $id", artistName: String = "Artist"): FullTrackInfo =
        FullTrackInfo(
            id = id,
            title = title,
            artists = listOf(FullArtistInfo(id = 100L, name = artistName))
        )

    @Test
    fun derivedDisplayRowsUpdatesWhenSnapshotStateListIsPopulatedInPlace() {
        val loadedTracks = mutableStateListOf<FullTrackInfo>()
        val displayRowsState = derivedStateOf {
            buildAlbumDisplayRows(tracks = loadedTracks, albumDetails = null)
        }

        // Initially empty (loading state)
        assertTrue(displayRowsState.value.isEmpty())

        // Simulate TrackListCoordinator.addAll(...) mutating the same SnapshotStateList in place
        Snapshot.withMutableSnapshot {
            loadedTracks.addAll(listOf(track("1"), track("2"), track("3")))
        }

        val rowsAfterLoad = displayRowsState.value
        assertEquals(3, rowsAfterLoad.size)
        rowsAfterLoad.forEachIndexed { idx, row ->
            val trackRow = assertIs<AlbumDisplayRow.TrackRow>(row)
            assertEquals((idx + 1).toString(), trackRow.track.id)
            assertNull(trackRow.trackNumber)
        }

        // Simulate pagination appending more items
        Snapshot.withMutableSnapshot {
            loadedTracks.addAll(listOf(track("4"), track("5")))
        }
        assertEquals(5, displayRowsState.value.size)

        // Simulate clear + reload (switching to another playlist / folder)
        Snapshot.withMutableSnapshot {
            loadedTracks.clear()
            loadedTracks.addAll(listOf(track("local:1", "Local Song")))
        }
        assertEquals(1, displayRowsState.value.size)
        val singleRow = assertIs<AlbumDisplayRow.TrackRow>(displayRowsState.value.first())
        assertEquals("local:1", singleRow.track.id)
    }

    @Test
    fun derivedCommonArtistUpdatesWhenSnapshotStateListIsPopulatedInPlace() {
        val loadedTracks = mutableStateListOf<FullTrackInfo>()
        val commonArtistState = derivedStateOf {
            resolveCommonArtist(tracks = loadedTracks, suppress = false)
        }

        assertNull(commonArtistState.value)

        Snapshot.withMutableSnapshot {
            loadedTracks.addAll(
                listOf(
                    track("1", artistName = "Same Artist"),
                    track("2", artistName = "Same Artist")
                )
            )
        }
        assertEquals("Same Artist", commonArtistState.value?.name)

        Snapshot.withMutableSnapshot {
            loadedTracks.add(track("3", artistName = "Different Artist"))
        }
        assertNull(commonArtistState.value)
    }

    @Test
    fun buildAlbumDisplayRowsBuildsDiscHeadersAndTrackNumbersForMultiDiscAlbum() {
        val t1 = track("10")
        val t2 = track("20")
        val t3 = track("30")
        val albumDetails = AlbumDetailsWithTracks(
            album = FullAlbumInfo(id = 999L, title = "Double Album", trackCount = 3),
            volumes = listOf(listOf(t1, t2), listOf(t3))
        )

        val rows = buildAlbumDisplayRows(
            tracks = listOf(t1, t2, t3),
            albumDetails = albumDetails
        )

        assertEquals(5, rows.size)
        assertEquals(1, assertIs<AlbumDisplayRow.DiscHeader>(rows[0]).discNumber)
        assertEquals(1, assertIs<AlbumDisplayRow.TrackRow>(rows[1]).trackNumber)
        assertEquals("10", assertIs<AlbumDisplayRow.TrackRow>(rows[1]).track.id)
        assertEquals(2, assertIs<AlbumDisplayRow.TrackRow>(rows[2]).trackNumber)
        assertEquals(2, assertIs<AlbumDisplayRow.DiscHeader>(rows[3]).discNumber)
        assertEquals(1, assertIs<AlbumDisplayRow.TrackRow>(rows[4]).trackNumber)
        assertEquals("30", assertIs<AlbumDisplayRow.TrackRow>(rows[4]).track.id)
    }
}
