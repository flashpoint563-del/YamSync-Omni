package io.github.audiz.tracklist

import io.github.audiz.models.FullTrackInfo
import io.github.audiz.player.PlaybackQueueManager
import io.github.audiz.models.LastPlaybackSession
import io.github.audiz.models.LastPlaybackType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TrackListNavigationTest {
    private fun artistSession(id: String) = LastPlaybackSession(
        type = LastPlaybackType.ARTIST,
        artistId = id,
        title = "Треки: $id"
    )

    @Test
    fun browsingArtistKeepsPlayingQueueAndItsPagination() {
        val playlist = mutableListOf("playing", "next")
        val artistTracks = mutableListOf("artist-one", "artist-two")
        val navigation = TrackListNavigation(playlist)

        navigation.browse(artistTracks, artistSession("42"))
        playlist.add("next-page")
        artistTracks.add("artist-next-page")

        assertSame(artistTracks, navigation.displayed)
        assertSame(playlist, navigation.active)
        assertEquals(listOf("playing", "next", "next-page"), navigation.active)
        assertTrue(navigation.isPreview)
    }

    @Test
    fun closingOrChangingArtistDoesNotReplacePlayingPlaylist() {
        val playlist = listOf("playing", "next")
        val navigation = TrackListNavigation(playlist)
        navigation.browse(listOf("first-artist"), artistSession("42"))
        val secondArtist = listOf("second-artist")
        navigation.browse(secondArtist, artistSession("43"))

        assertSame(playlist, navigation.active)
        assertSame(secondArtist, navigation.closePreview())
        assertSame(playlist, navigation.displayed)
        assertFalse(navigation.isPreview)
        assertNull(navigation.selectTrack())
    }

    @Test
    fun selectingTrackActivatesArtistAndReturnsItsSessionOnlyOnce() {
        val navigation = TrackListNavigation(listOf("playing", "next"))
        navigation.browse(listOf("first-artist"), artistSession("42"))
        val selectedArtist = listOf("selected", "artist-next")
        val selectedSession = artistSession("43")
        navigation.browse(selectedArtist, selectedSession)

        assertEquals(selectedSession, navigation.selectTrack())
        assertSame(selectedArtist, navigation.active)
        assertSame(selectedArtist, navigation.displayed)
        assertFalse(navigation.isPreview)
        assertNull(navigation.selectTrack())
        assertNull(navigation.closePreview())
        assertSame(selectedArtist, navigation.active)
    }

    @Test
    fun nextTrackUsesOriginalPlaylistUntilArtistTrackIsSelected() {
        val current = FullTrackInfo(id = "current")
        val playlistNext = FullTrackInfo(id = "playlist-next")
        val artistNext = FullTrackInfo(id = "artist-next")
        val navigation = TrackListNavigation(listOf(current, playlistNext))
        val queue = PlaybackQueueManager().apply { isShuffleEnabled = false }
        fun next() = queue.calculateNextCandidate(
            activeId = current.id,
            isWaveMode = false,
            nextWaveTrack = null,
            loadedTracks = navigation.active,
            searchTracks = emptyList()
        )
        navigation.browse(listOf(current, artistNext), artistSession("42"))

        assertEquals(playlistNext.id, next()?.id)
        navigation.closePreview()
        assertEquals(playlistNext.id, next()?.id)
        navigation.browse(listOf(current, artistNext), artistSession("42"))
        navigation.selectTrack()
        assertEquals(artistNext.id, next()?.id)
    }

    @Test
    fun nestedBackStackReturnsToLikesPlaylistAcrossMultipleLevels() {
        val activeQueue = listOf("queue-track")
        val likes = listOf("like-1", "like-2")
        val artist = listOf("artist-1")
        val album = listOf("album-1")
        val navigation = TrackListNavigation(activeQueue)

        navigation.browse(likes, LastPlaybackSession(type = LastPlaybackType.YANDEX_LIKES, title = "Мне нравится"))
        assertFalse(navigation.hasParent)

        navigation.push(artist, artistSession("42"))
        assertSame(artist, navigation.displayed)
        assertTrue(navigation.hasParent)

        navigation.push(
            album,
            LastPlaybackSession(type = LastPlaybackType.ALBUM, albumId = 100L, title = "Альбом")
        )
        assertSame(album, navigation.displayed)
        assertTrue(navigation.hasParent)

        val poppedAlbum = navigation.popPreview()
        assertEquals(true, poppedAlbum?.returnToParent)
        assertSame(album, poppedAlbum?.closed)
        assertSame(artist, navigation.displayed)
        assertTrue(navigation.hasParent)

        val poppedArtist = navigation.popPreview()
        assertEquals(true, poppedArtist?.returnToParent)
        assertSame(artist, poppedArtist?.closed)
        assertSame(likes, navigation.displayed)
        assertFalse(navigation.hasParent)
        assertTrue(navigation.isPreview)

        val poppedLikes = navigation.popPreview()
        assertEquals(false, poppedLikes?.returnToParent)
        assertSame(likes, poppedLikes?.closed)
        assertSame(activeQueue, navigation.displayed)
        assertFalse(navigation.isPreview)
    }

    @Test
    fun pushingFromActiveLikesReturnsToActiveLikesOnBack() {
        val likes = listOf("like-1", "like-2")
        val artist = listOf("artist-1")
        val navigation = TrackListNavigation(listOf("old"))

        navigation.browse(likes, LastPlaybackSession(type = LastPlaybackType.YANDEX_LIKES, title = "Мне нравится"))
        navigation.selectTrack()
        assertSame(likes, navigation.active)
        assertFalse(navigation.isPreview)

        navigation.push(artist, artistSession("42"))
        assertTrue(navigation.hasParent)
        assertSame(artist, navigation.displayed)
        assertSame(likes, navigation.active)

        val popped = navigation.popPreview()
        assertEquals(true, popped?.returnToParent)
        assertSame(artist, popped?.closed)
        assertSame(likes, navigation.displayed)
        assertFalse(navigation.isPreview)
        assertFalse(navigation.hasParent)
    }

    @Test
    fun selectTrackWithDiscardedReturnsPreviousActiveAndIntermediatePreviews() {
        val initialActive = listOf("old-active")
        val likes = listOf("like-1")
        val artist = listOf("artist-1")
        val navigation = TrackListNavigation(initialActive)

        navigation.browse(likes, LastPlaybackSession(type = LastPlaybackType.YANDEX_LIKES, title = "Мне нравится"))
        navigation.push(artist, artistSession("42"))

        val selected = navigation.selectTrackWithDiscarded()
        assertEquals(artistSession("42"), selected?.session)
        assertEquals(listOf(initialActive, likes), selected?.discarded)
        assertSame(artist, navigation.active)
        assertFalse(navigation.isPreview)
    }

    @Test
    fun artistProfilePushesPopularTracksAndAlbumThenPopsBackToProfile() {
        val activeQueue = listOf("queue-track")
        val profile = listOf("profile-screen")
        val popularTracks = listOf("pop-1", "pop-2")
        val album = listOf("album-1", "album-2")
        val navigation = TrackListNavigation(activeQueue)

        navigation.browse(
            profile,
            LastPlaybackSession(type = LastPlaybackType.ARTIST_PROFILE, artistId = "42", artistName = "Artist", title = "Artist")
        )
        assertFalse(navigation.hasParent)

        navigation.push(
            popularTracks,
            LastPlaybackSession(type = LastPlaybackType.ARTIST, artistId = "42", artistName = "Artist", title = "Популярные: Artist")
        )
        assertSame(popularTracks, navigation.displayed)
        assertTrue(navigation.hasParent)

        val poppedPopular = navigation.popPreview()
        assertEquals(true, poppedPopular?.returnToParent)
        assertSame(profile, navigation.displayed)
        assertFalse(navigation.hasParent)

        navigation.push(
            album,
            LastPlaybackSession(type = LastPlaybackType.ALBUM, albumId = 555L, title = "Album")
        )
        assertSame(album, navigation.displayed)
        assertTrue(navigation.hasParent)

        val poppedAlbum = navigation.popPreview()
        assertEquals(true, poppedAlbum?.returnToParent)
        assertSame(profile, navigation.displayed)
        assertTrue(navigation.isPreview)
    }

    @Test
    fun previousAndRetiredKeysTrackParentScreensAcrossStack() {
        val activeQueue = listOf("queue")
        val likes = listOf("likes")
        val artist = listOf("artist")
        val album = listOf("album")
        val navigation = TrackListNavigation(activeQueue)

        val initialKey = navigation.displayedKey
        assertNull(navigation.previous)
        assertNull(navigation.previousKey)

        navigation.browse(likes, LastPlaybackSession(type = LastPlaybackType.YANDEX_LIKES, title = "Мне нравится"))
        val likesKey = navigation.displayedKey
        assertNull(navigation.previous)
        assertNull(navigation.previousKey)

        navigation.push(artist, artistSession("42"))
        val artistKey = navigation.displayedKey
        assertSame(likes, navigation.previous)
        assertEquals(likesKey, navigation.previousKey)

        navigation.push(album, LastPlaybackSession(type = LastPlaybackType.ALBUM, albumId = 100L, title = "Album"))
        val albumKey = navigation.displayedKey
        assertSame(artist, navigation.previous)
        assertEquals(artistKey, navigation.previousKey)

        val poppedAlbum = navigation.popPreview()
        assertEquals(albumKey, poppedAlbum?.key)
        assertSame(likes, navigation.previous)
        assertEquals(likesKey, navigation.previousKey)

        val selected = navigation.selectTrackWithDiscarded()
        assertEquals(listOf(initialKey, likesKey), selected?.discardedKeys)
        assertEquals(artistKey, navigation.displayedKey)
        assertNull(navigation.previous)
        assertNull(navigation.previousKey)

        navigation.push(album, LastPlaybackSession(type = LastPlaybackType.ALBUM, albumId = 100L, title = "Album"))
        assertSame(artist, navigation.previous)
        assertEquals(artistKey, navigation.previousKey)
    }
}
