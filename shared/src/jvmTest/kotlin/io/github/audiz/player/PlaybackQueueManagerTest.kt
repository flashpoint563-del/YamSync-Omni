package io.github.audiz.player

import io.github.audiz.AppConfigKeys
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.saveAppConfig
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PlaybackQueueManagerTest {

    @Test
    fun missingMetadataCannotBorrowPreviousWaveArtistOrCover() {
        val previous = FullTrackInfo(
            id = "34156581",
            title = "Waiting (10 Years)",
            artists = listOf(io.github.audiz.models.FullArtistInfo(name = "Low Roar")),
            coverUri = "low-roar-cover"
        )
        val current = createDummyTrack("99699938", "Шанс")
        val fallback = PlaybackQueueManager.matchingWaveTrack(current.id, previous)
        assertEquals(null, fallback?.artists)
        assertEquals(null, fallback?.coverUri)
        assertEquals(previous, PlaybackQueueManager.matchingWaveTrack(null, previous))
        assertEquals(previous, PlaybackQueueManager.matchingWaveTrack("34156581:4193502", previous))
    }

    @AfterTest
    fun tearDown() {
        saveAppConfig(AppConfigKeys.PLAYER_SHUFFLE, "false")
        saveAppConfig(AppConfigKeys.PLAYER_REPEAT_MODE, RepeatMode3.OFF.name)
    }

    private fun createDummyTrack(id: String, title: String = "Track $id"): FullTrackInfo {
        return FullTrackInfo(
            id = id,
            title = title,
            artists = emptyList(),
            albums = emptyList(),
            durationMs = 180000L
        )
    }

    @Test
    fun testGetRecentTrackIdsWithEmptyHistory() {
        val queueManager = PlaybackQueueManager()
        val recent = queueManager.getRecentTrackIds(activeId = "1")
        assertEquals(listOf("1"), recent)
    }

    @Test
    fun testGetRecentTrackIdsLimitToFive() {
        val queueManager = PlaybackQueueManager()
        queueManager.recordPlayed("1")
        queueManager.recordPlayed("2")
        queueManager.recordPlayed("3")
        queueManager.recordPlayed("4")
        queueManager.recordPlayed("5")

        // Active track is "6", history has 1..5
        val recent = queueManager.getRecentTrackIds(activeId = "6", limit = 5)
        assertEquals(listOf("6", "5", "4", "3", "2"), recent)
        assertFalse(recent.contains("1"))
    }

    @Test
    fun testGetRecentTrackIdsDeduplication() {
        val queueManager = PlaybackQueueManager()
        queueManager.recordPlayed("1")
        queueManager.recordPlayed("2")
        queueManager.recordPlayed("1")
        queueManager.recordPlayed("3")
        queueManager.recordPlayed("4")

        // Active track is "5"
        val recent = queueManager.getRecentTrackIds(activeId = "5", limit = 5)
        assertEquals(listOf("5", "4", "3", "1", "2"), recent)
    }

    @Test
    fun testGetRecentTrackIdsLocalPrefixMatching() {
        val queueManager = PlaybackQueueManager()
        queueManager.recordPlayed("local:/music/track1.mp3")
        queueManager.recordPlayed("/music/track2.mp3")

        val recent = queueManager.getRecentTrackIds(activeId = "/music/track1.mp3", limit = 5)
        assertEquals(listOf("/music/track1.mp3", "/music/track2.mp3"), recent)
    }

    @Test
    fun testShuffleCandidatesWhenTracksGreaterThanFive() {
        val queueManager = PlaybackQueueManager()
        val tracks = (1..10).map { createDummyTrack(it.toString()) }

        // Simulate playing tracks 1, 2, 3, 4
        queueManager.recordPlayed("1")
        queueManager.recordPlayed("2")
        queueManager.recordPlayed("3")
        queueManager.recordPlayed("4")

        // Active track is 5
        val candidates = queueManager.getShuffleCandidates(activeId = "5", tracks = tracks)

        // Candidates must ONLY be 6, 7, 8, 9, 10
        val candidateIds = candidates.map { it.id }.toSet()
        assertEquals(setOf("6", "7", "8", "9", "10"), candidateIds)
        assertFalse(candidateIds.contains("1"))
        assertFalse(candidateIds.contains("2"))
        assertFalse(candidateIds.contains("3"))
        assertFalse(candidateIds.contains("4"))
        assertFalse(candidateIds.contains("5"))
    }

    @Test
    fun testShuffleCandidatesWhenTracksLessThanOrEqualToFive() {
        val queueManager = PlaybackQueueManager()
        val tracks = (1..5).map { createDummyTrack(it.toString()) }

        // Simulate playing track 1, active is 2
        queueManager.recordPlayed("1")

        val candidates = queueManager.getShuffleCandidates(activeId = "2", tracks = tracks)

        // In True Shuffle: 1 and 2 are already played in this cycle, so only 3, 4, 5 remain
        val candidateIds = candidates.map { it.id }.toSet()
        assertEquals(setOf("3", "4", "5"), candidateIds)
        assertFalse(candidateIds.contains("1"))
        assertFalse(candidateIds.contains("2"))
    }

    @Test
    fun testShuffleCandidatesSingleTrack() {
        val queueManager = PlaybackQueueManager()
        val tracks = listOf(createDummyTrack("1"))

        val candidates = queueManager.getShuffleCandidates(activeId = "1", tracks = tracks)
        assertEquals(1, candidates.size)
        assertEquals("1", candidates.first().id)
    }

    @Test
    fun testShuffleFullCycleNoRepeatsUntilAllPlayed() {
        val queueManager = PlaybackQueueManager()
        queueManager.isShuffleEnabled = true
        val tracks = (1..7).map { createDummyTrack(it.toString()) }

        val playedOrder = mutableListOf<String>()
        var currentId: String? = "1"
        playedOrder.add("1")

        // Play through the remaining 6 tracks of the 7-track playlist
        repeat(6) {
            val next = queueManager.getNextFromList(activeId = currentId, tracks = tracks)
            assertNotNull(next)
            queueManager.recordPlayed(currentId!!)
            playedOrder.add(next.id)
            currentId = next.id
        }

        // Entire playlist of 7 tracks must have played with ZERO duplicates
        assertEquals(7, playedOrder.size)
        assertEquals(7, playedOrder.distinct().size, "All 7 tracks in cycle must be unique")
        assertEquals((1..7).map { it.toString() }.toSet(), playedOrder.toSet())
    }

    @Test
    fun testShuffleNewCycleBoundaryProtection() {
        val queueManager = PlaybackQueueManager()
        queueManager.isShuffleEnabled = true
        val tracks = (1..5).map { createDummyTrack(it.toString()) }

        // Play 1, 2, 3, 4
        queueManager.recordPlayed("1")
        queueManager.recordPlayed("2")
        queueManager.recordPlayed("3")
        queueManager.recordPlayed("4")

        // Active track is 5 (final track of cycle 1)
        val candidatesForCycle2 = queueManager.getShuffleCandidates(activeId = "5", tracks = tracks)

        // Cycle 1 completed! First track of cycle 2 must NOT be track 5
        val candidateIds = candidatesForCycle2.map { it.id }.toSet()
        assertEquals(setOf("1", "2", "3", "4"), candidateIds)
        assertFalse(candidateIds.contains("5"), "Last track of cycle 1 must not repeat as first track of cycle 2")
    }

    @Test
    fun testShuffleTwoTracksAlternation() {
        val queueManager = PlaybackQueueManager()
        queueManager.isShuffleEnabled = true
        val tracks = listOf(createDummyTrack("1"), createDummyTrack("2"))

        var current = "1"
        repeat(6) {
            val next = queueManager.getNextFromList(activeId = current, tracks = tracks)
            assertNotNull(next)
            val expected = if (current == "1") "2" else "1"
            assertEquals(expected, next.id)
            queueManager.recordPlayed(current)
            current = next.id
        }
    }

    @Test
    fun testShufflePersistenceAcrossInstances() {
        val original = io.github.audiz.loadAppConfig(io.github.audiz.AppConfigKeys.PLAYER_SHUFFLE)
        try {
            val qm1 = PlaybackQueueManager()
            qm1.isShuffleEnabled = true
            assertEquals(true, qm1.isShuffleEnabled)

            val qm2 = PlaybackQueueManager()
            assertEquals(true, qm2.isShuffleEnabled, "Shuffle state should be restored from app config")

            qm2.toggleShuffle()
            assertEquals(false, qm2.isShuffleEnabled)

            val qm3 = PlaybackQueueManager()
            assertEquals(false, qm3.isShuffleEnabled, "Shuffle toggle should be reflected in new instance")
        } finally {
            io.github.audiz.saveAppConfig(io.github.audiz.AppConfigKeys.PLAYER_SHUFFLE, original ?: "")
        }
    }

    @Test
    fun testRepeatMode3CycleAndPersistence() {
        val original = io.github.audiz.loadAppConfig(AppConfigKeys.PLAYER_REPEAT_MODE)
        try {
            saveAppConfig(AppConfigKeys.PLAYER_REPEAT_MODE, RepeatMode3.OFF.name)
            val qm1 = PlaybackQueueManager()
            assertEquals(RepeatMode3.OFF, qm1.repeatMode)

            assertEquals(RepeatMode3.ALL, qm1.toggleRepeatMode())
            assertEquals(RepeatMode3.ALL, PlaybackQueueManager().repeatMode)

            assertEquals(RepeatMode3.ONE, qm1.toggleRepeatMode())
            assertEquals(RepeatMode3.ONE, PlaybackQueueManager().repeatMode)

            assertEquals(RepeatMode3.OFF, qm1.toggleRepeatMode())
            assertEquals(RepeatMode3.OFF, PlaybackQueueManager().repeatMode)
        } finally {
            saveAppConfig(AppConfigKeys.PLAYER_REPEAT_MODE, original ?: "")
        }
    }

    @Test
    fun testDislikedTracksSkippedInSequentialAndShuffle() {
        val queueManager = PlaybackQueueManager()
        val tracks = (1..4).map { createDummyTrack(it.toString()) }
        val disliked = setOf("2", "4")

        val next = queueManager.getNextFromList(
            activeId = "1",
            tracks = tracks,
            isTrackDisliked = { it in disliked }
        )
        assertEquals("3", next?.id)

        val wrappedNext = queueManager.getNextFromList(
            activeId = "3",
            tracks = tracks,
            isTrackDisliked = { it in disliked }
        )
        assertEquals("1", wrappedNext?.id)

        val prev = queueManager.getPrevFromList(
            activeId = "1",
            tracks = tracks,
            isTrackDisliked = { it in disliked }
        )
        assertEquals("3", prev?.id)

        val shuffleCandidates = queueManager.getShuffleCandidates(
            activeId = "1",
            tracks = tracks,
            isTrackDisliked = { it in disliked }
        )
        assertEquals(listOf("3"), shuffleCandidates.map { it.id })
    }

    @Test
    fun testHasUnplayedInShuffleCycle() {
        val queueManager = PlaybackQueueManager()
        val tracks = (1..3).map { createDummyTrack(it.toString()) }
        queueManager.recordPlayed("1")

        assertTrue(queueManager.hasUnplayedInShuffleCycle(activeId = "2", tracks = tracks))

        queueManager.recordPlayed("2")
        assertFalse(queueManager.hasUnplayedInShuffleCycle(activeId = "3", tracks = tracks))
    }

    @Test
    fun testDislikedInfoPredicateSkipsTracksWithoutIdLookup() {
        val queueManager = PlaybackQueueManager()
        val tracks = listOf(
            createDummyTrack("local:/music/song1.mp3").copy(yandexTrackId = "9001"),
            createDummyTrack("local:/music/song2.mp3").copy(yandexTrackId = "9002"),
            createDummyTrack("local:/music/song3.mp3")
        )
        val dislikedYandex = setOf("9002")

        val next = queueManager.getNextFromList(
            activeId = tracks[0].id,
            tracks = tracks,
            isTrackDislikedInfo = { info -> info.yandexTrackId in dislikedYandex }
        )
        assertEquals(tracks[2].id, next?.id)

        val candidates = queueManager.getShuffleCandidates(
            activeId = tracks[0].id,
            tracks = tracks,
            isTrackDislikedInfo = { info -> info.yandexTrackId in dislikedYandex }
        )
        assertEquals(listOf(tracks[2].id), candidates.map { it.id })
    }

    @Test
    fun testPeekPrevCandidateSequentialVsShuffle() {
        val queueManager = PlaybackQueueManager()
        val tracks = (1..5).map { createDummyTrack(it.toString()) }
        queueManager.recordPlayed("1")

        // В обычном режиме после скачка 1 -> 5 предыдущий кандидат по списку — 4
        queueManager.isShuffleEnabled = false
        assertEquals("4", queueManager.peekPrevCandidate("5", tracks, emptyList())?.id)
        assertEquals(listOf("1"), queueManager.playbackHistory)

        // В режиме Shuffle предыдущий кандидат — 1 из истории прослушивания (без удаления из истории)
        queueManager.isShuffleEnabled = true
        assertEquals("1", queueManager.peekPrevCandidate("5", tracks, emptyList())?.id)
        assertEquals(listOf("1"), queueManager.playbackHistory)
    }

    @Test
    fun testToggleShuffleClearsForwardHistory() {
        val queueManager = PlaybackQueueManager()
        queueManager.isShuffleEnabled = true
        queueManager.recordForward("5")
        assertEquals(listOf("5"), queueManager.forwardHistory)

        queueManager.toggleShuffle()
        assertFalse(queueManager.isShuffleEnabled)
        assertTrue(queueManager.forwardHistory.isEmpty())

        queueManager.recordForward("3")
        queueManager.setShuffle(true)
        assertTrue(queueManager.forwardHistory.isEmpty())
    }
}
