package io.github.audiz.player

import io.github.audiz.AppConfigKeys
import io.github.audiz.loadAppConfig
import io.github.audiz.saveAppConfig
import io.github.audiz.api.MusicRepository
import io.github.audiz.models.FullTrackInfo
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.coroutines.CoroutineContext
import kotlin.test.*

class PlaybackManagerUpNextTest {
    // Отложенный запуск аудиозадач позволяет проверить маршрутизацию без аудиоустройства и сети.
    private class DeferredDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = Unit
    }

    private val a = FullTrackInfo(id = "a", title = "A")
    private val b = FullTrackInfo(id = "b", title = "B")
    private val c = FullTrackInfo(id = "c", title = "C")
    private val x = FullTrackInfo(id = "local:/queued.wav", title = "Queued", durationMs = 123456, coverUri = "cover")

    private fun fixture(tracks: List<FullTrackInfo> = listOf(a, b, c), block: (PlaybackManager) -> Unit) {
        val previousPosition = loadAppConfig(AppConfigKeys.LAST_PLAYBACK_POSITION)
        val previousShuffle = loadAppConfig(AppConfigKeys.PLAYER_SHUFFLE)
        val scope = CoroutineScope(SupervisorJob() + DeferredDispatcher())
        val manager = PlaybackManager(scope, MusicRepository(), getMusicStoragePath = { "" },
            getSelectedQuality = { "1" }, isRecordToDisk = { false }, getLoadedTracks = { tracks })
        try {
            manager.queueManager.isShuffleEnabled = false
            manager.setInitialTrack(a)
            block(manager)
        } finally {
            manager.release()
            scope.cancel()
            saveAppConfig(AppConfigKeys.LAST_PLAYBACK_POSITION, previousPosition.orEmpty())
            saveAppConfig(AppConfigKeys.PLAYER_SHUFFLE, previousShuffle.orEmpty())
        }
    }

    @Test
    fun restoresPositionOnlyForMatchingUnfinishedTrack() = fixture { first ->
        first.setInitialTrack(x)
        first.seekTo(42_000L)
        fixture { reopened ->
            assertEquals(0L, reopened.positionMs)
            reopened.setInitialTrack(x)
            assertFalse(reopened.isPlaying)
            assertEquals(42_000L, reopened.positionMs)
            reopened.setInitialTrack(x.copy(durationMs = 42_000L))
            assertEquals(0L, reopened.positionMs)
        }
    }

    @Test
    fun queueOverridesPreloadAndReturnsToOriginalNextTrack() = fixture { manager ->
        manager.addToUpNext(x)
        assertEquals(a.id, manager.trackId)
        assertEquals(x, manager.plannedNextTrack)
        manager.playNextTrack()
        assertEquals(x, manager.upNextQueue.state.current?.track)
        assertEquals(b, manager.calculateNextTrackCandidate())
        assertEquals(x, manager.findTrackInfo(x.id))
        manager.setInitialTrack(x)
        manager.playNextTrack()
        assertEquals(b, manager.upNextQueue.state.current?.track)
        assertTrue(manager.upNextQueue.state.pending.isEmpty())
    }

    @Test
    fun clearedPendingQueueStillReturnsToOriginalPlaylist() = fixture { manager ->
        manager.addToUpNext(x)
        manager.addToUpNext(c)
        manager.playNextTrack()
        manager.setInitialTrack(x)
        manager.upNextQueue.clearPending()
        manager.refreshUpNextPreload()
        assertEquals(b, manager.plannedNextTrack)
        manager.playNextTrack()
        assertEquals(b, manager.upNextQueue.state.current?.track)
    }

    @Test
    fun explicitSelectionClearsQueueAndRestartsNormalNavigation() = fixture { manager ->
        manager.addToUpNext(x)
        manager.playNextTrack()
        manager.playTrack(c.id, c.title, "")
        assertEquals(UpNextState(), manager.upNextQueue.state)
    }

    @Test
    fun shuffleDoesNotChangeInsertedOrderOrLoseOriginalCycle() = fixture { manager ->
        manager.queueManager.isShuffleEnabled = true
        manager.queueManager.recordPlayedInCycle(a.id)
        manager.queueManager.plannedNextTrack = c
        manager.addToUpNext(x)
        manager.addToUpNext(c)
        assertEquals(x, manager.calculateNextTrackCandidate())
        manager.playNextTrack()
        val resume = manager.upNextQueue.state.resumeTrack
        assertEquals(c, resume)
        assertEquals(c, manager.calculateNextTrackCandidate())
        manager.setInitialTrack(x)
        manager.playNextTrack()
        assertEquals(c, manager.upNextQueue.state.current?.track)
        assertEquals(resume, manager.calculateNextTrackCandidate())
        assertFalse(manager.queueManager.playedInCycleTrackIds.contains(x.id))
        assertTrue(manager.queueManager.playedInCycleTrackIds.contains(a.id))
        manager.queueManager.isShuffleEnabled = false
    }

    @Test
    fun endOfLoadedPageKeepsOriginalAnchorForPagination() = fixture(listOf(a)) { manager ->
        manager.addToUpNext(x)
        manager.playNextTrack()
        assertEquals(a.id, manager.upNextQueue.state.anchorId)
        assertNull(manager.upNextQueue.state.resumeTrack)
        manager.setInitialTrack(x)
        manager.playNextTrack()
        // Догрузка страницы запланирована на диспетчере, а исходный курсор сохранён.
        assertFalse(manager.upNextQueue.state.suspended)
        assertEquals(a.id, manager.upNextQueue.state.anchorId)
    }

    @Test
    fun waveTrackEndPlaysUpNextQueueBeforeResumingWave() {
        val w1 = FullTrackInfo(id = "w1", title = "W1")
        val w2 = FullTrackInfo(id = "w2", title = "W2")
        val w3 = FullTrackInfo(id = "w3", title = "W3")
        val waveTracks = listOf(w1, w2, w3)
        var waveIndex = 0
        var waveFinishedCalls = 0
        val reportedFinished = mutableListOf<String?>()
        val playedWaveIndexes = mutableListOf<Int>()
        val previousPosition = loadAppConfig(AppConfigKeys.LAST_PLAYBACK_POSITION)
        val previousShuffle = loadAppConfig(AppConfigKeys.PLAYER_SHUFFLE)
        val scope = CoroutineScope(SupervisorJob() + DeferredDispatcher())
        val manager = PlaybackManager(scope, MusicRepository(), getMusicStoragePath = { "" },
            getSelectedQuality = { "1" }, isRecordToDisk = { false }, getLoadedTracks = { emptyList() },
            isWaveMode = { true },
            onPlayWaveByIndex = { index, _ -> playedWaveIndexes += index; waveIndex = index },
            onWaveTrackFinished = { waveFinishedCalls++ },
            getWaveTracks = { waveTracks },
            getWaveCurrentIndex = { waveIndex },
            getNextWaveTrack = { waveTracks.getOrNull(waveIndex + 1) },
            onWaveTrackFinishedReported = { reportedFinished += it })
        try {
            manager.queueManager.isShuffleEnabled = false
            manager.setInitialTrack(w1)
            manager.addToUpNext(x)
            manager.addToUpNext(c)

            // Конец трека Волны: следующим играет очередь, Волна не переключается.
            manager.advanceAfterTrackEnd(w1.id, 0L)
            assertEquals(x, manager.upNextQueue.state.current?.track)
            assertEquals(listOf<String?>(w1.id), reportedFinished)

            manager.setInitialTrack(x)
            manager.advanceAfterTrackEnd(x.id, 0L)
            assertEquals(c, manager.upNextQueue.state.current?.track)

            // Очередь исчерпана: возвращаемся ровно к следующему треку Волны.
            manager.setInitialTrack(c)
            manager.advanceAfterTrackEnd(c.id, 0L)
            assertEquals(listOf(1), playedWaveIndexes)
            assertEquals(0, waveFinishedCalls)
            // Треки очереди не учитываются как прослушивания Волны.
            assertEquals(listOf<String?>(w1.id), reportedFinished)
        } finally {
            manager.release()
            scope.cancel()
            saveAppConfig(AppConfigKeys.LAST_PLAYBACK_POSITION, previousPosition.orEmpty())
            saveAppConfig(AppConfigKeys.PLAYER_SHUFFLE, previousShuffle.orEmpty())
        }
    }

    @Test
    fun coverSwipePrevSwitchesTrackImmediatelyInsteadOfRestarting() {
        fixture { manager ->
            manager.setInitialTrack(b)
            manager.seekTo(15_000L)

            // Кнопка «Предыдущий» (allowRestartCurrent = true) после 5 сек перематывает трек в начало
            manager.playPrevTrack(allowRestartCurrent = true)
            assertEquals(0L, manager.positionMs)
            assertEquals(b.id, manager.trackId)
            assertFalse(manager.isPrevLoading)
            assertTrue(manager.queueManager.forwardHistory.isEmpty())
        }

        fixture { manager ->
            manager.setInitialTrack(b)
            manager.seekTo(15_000L)

            // Свайп по обложке (allowRestartCurrent = false) сразу переключает на предыдущий трек
            manager.playPrevTrack(allowRestartCurrent = false)
            assertEquals(15_000L, manager.positionMs)
            assertTrue(manager.isPrevLoading)
            assertEquals(listOf(b.id), manager.queueManager.forwardHistory)
        }
    }

    @Test
    fun currentWaveTrackSkipsPlaylistScanAndFallsBackForAliases() {
        val scope = CoroutineScope(SupervisorJob() + DeferredDispatcher())
        var scans = 0
        var index = 1
        val local = b.copy(id = "local:b", realId = "local:alias")
        val manager = PlaybackManager(
            scope, MusicRepository(), getMusicStoragePath = { "" },
            getSelectedQuality = { "1" }, isRecordToDisk = { false },
            getLoadedTracks = { scans++; listOf(local) },
            isWaveMode = { true }, getWaveTracks = { listOf(a, b) },
            getWaveCurrentIndex = { index }
        )
        try {
            scans = 0
            assertEquals(b, manager.findTrackInfo("b"))
            assertEquals(0, scans)
            assertEquals(local, manager.findTrackInfo("alias"))
            index = -1
            assertEquals(local, manager.findTrackInfo("b"))
            assertEquals(a, manager.findTrackInfo("a"))
        } finally {
            manager.release()
            scope.cancel()
        }
    }

    @Test
    fun coverSwipePrevInWaveModePassesAllowRestartFalse() {
        val prevWaveCalls = mutableListOf<Boolean>()
        val scope = CoroutineScope(SupervisorJob() + DeferredDispatcher())
        val waveBridge = object : WavePlaybackBridge {
            override val isWaveMode: Boolean = true
            override val waveTracks: List<FullTrackInfo> = listOf(a, b)
            override val waveCurrentIndex: Int = 1
            override fun playWaveTrack(index: Int, source: io.github.audiz.TrackPlaySource, crossfadeMs: Long) = Unit
            override fun playNextWaveTrack(crossfadeMs: Long) = Unit
            override fun playPrevWaveTrack(allowRestart: Boolean) {
                prevWaveCalls += allowRestart
            }
            override fun onWaveTrackFinished(crossfadeMs: Long) = Unit
            override fun loadInitialWave(autoPlay: Boolean, source: io.github.audiz.TrackPlaySource) = Unit
            override fun resumeOrLoadWave(autoPlay: Boolean, source: io.github.audiz.TrackPlaySource) = Unit
            override fun getNextWaveTrackCandidate(): FullTrackInfo? = null
        }
        val manager = PlaybackManager(
            scope = scope,
            repository = MusicRepository(),
            localTrackResolver = LocalTrackResolver { "" },
            queueSource = object : PlaybackQueueSource {
                override fun getLoadedTracks(): List<FullTrackInfo> = emptyList()
                override fun getSearchTracks(): List<FullTrackInfo> = emptyList()
                override suspend fun loadMoreTracks(): Boolean = false
            },
            queueManager = PlaybackQueueManager(),
            waveBridge = waveBridge,
            getSelectedQuality = { "1" },
            isRecordToDisk = { false },
            onTrackSavedToDisk = {},
            onError = {}
        )
        try {
            manager.setInitialTrack(b)
            manager.seekTo(15_000L)

            manager.playPrevTrack(allowRestartCurrent = false)
            assertEquals(listOf(false), prevWaveCalls)
            assertEquals(15_000L, manager.positionMs)

            manager.playPrevTrack(allowRestartCurrent = true)
            assertEquals(listOf(false), prevWaveCalls)
            assertEquals(0L, manager.positionMs)
        } finally {
            manager.release()
            scope.cancel()
        }
    }

    @Test
    fun sequentialPrevAfterManualJumpGoesToPreviousTrackInListInsteadOfHistory() {
        val d = FullTrackInfo(id = "d", title = "D", coverUri = "cover-d")
        val e = FullTrackInfo(id = "e", title = "E", coverUri = "cover-e")
        val aWithCover = a.copy(coverUri = "cover-a")
        val tracks = listOf(aWithCover, b.copy(coverUri = "cover-b"), c.copy(coverUri = "cover-c"), d, e)

        fixture(tracks) { manager ->
            manager.setInitialTrack(aWithCover)
            manager.playTrack(e.id, e.title, "", isManualSelection = true)
            manager.setInitialTrack(e)
            assertEquals(listOf(aWithCover.id), manager.queueManager.playbackHistory)

            // В последовательном режиме шаг назад с 5-го трека должен вести на 4-й (d), а не на 1-й (a)
            manager.playPrevTrack(allowRestartCurrent = false)
            assertEquals(d.coverUri, manager.coverUri)
            assertEquals(listOf(aWithCover.id), manager.queueManager.playbackHistory)
            assertEquals(listOf(e.id), manager.queueManager.forwardHistory)
        }
    }

    @Test
    fun shufflePrevAfterManualJumpUsesPlaybackHistory() {
        val d = FullTrackInfo(id = "d", title = "D", coverUri = "cover-d")
        val e = FullTrackInfo(id = "e", title = "E", coverUri = "cover-e")
        val aWithCover = a.copy(coverUri = "cover-a")
        val tracks = listOf(aWithCover, b.copy(coverUri = "cover-b"), c.copy(coverUri = "cover-c"), d, e)

        fixture(tracks) { manager ->
            manager.queueManager.isShuffleEnabled = true
            manager.setInitialTrack(aWithCover)
            manager.playTrack(e.id, e.title, "", isManualSelection = true)
            manager.setInitialTrack(e)

            // В режиме Shuffle шаг назад с 5-го трека возвращается к реально игравшему 1-му треку (a)
            manager.playPrevTrack(allowRestartCurrent = false)
            assertEquals(aWithCover.coverUri, manager.coverUri)
            assertTrue(manager.queueManager.playbackHistory.isEmpty())
            assertEquals(listOf(e.id), manager.queueManager.forwardHistory)
        }
    }

    @Test
    fun sequentialUpNextPreviousWalksPlaylistOrderInsteadOfJumpHistory() {
        val d = FullTrackInfo(id = "d", title = "D")
        val e = FullTrackInfo(id = "e", title = "E")
        val tracks = listOf(a, b, c, d, e)

        fixture(tracks) { manager ->
            manager.setInitialTrack(a)
            manager.playTrack(e.id, e.title, "", isManualSelection = true)
            manager.setInitialTrack(e)

            manager.addToUpNext(x)
            manager.playNextTrack()
            assertEquals(x, manager.upNextQueue.state.current?.track)
            assertEquals(e, manager.upNextQueue.previous())
            assertEquals(d, manager.upNextQueue.previous())
        }
    }
}
