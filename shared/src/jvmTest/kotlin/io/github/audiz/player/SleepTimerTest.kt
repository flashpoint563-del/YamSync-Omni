package io.github.audiz.player

import io.github.audiz.AppConfigKeys
import io.github.audiz.api.MusicRepository
import io.github.audiz.loadAppConfig
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.saveAppConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SleepTimerTest {
    private class DeferredDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = Unit
    }

    private fun withPlaybackManager(
        tracks: List<FullTrackInfo> = listOf(
            FullTrackInfo(id = "t1", title = "Track 1", durationMs = 180_000L),
            FullTrackInfo(id = "t2", title = "Track 2", durationMs = 180_000L)
        ),
        block: (PlaybackManager) -> Unit
    ) {
        val previousMinutes = loadAppConfig(AppConfigKeys.SLEEP_TIMER_MINUTES)
        val previousShuffle = loadAppConfig(AppConfigKeys.PLAYER_SHUFFLE)
        val previousRepeat = loadAppConfig(AppConfigKeys.PLAYER_REPEAT_MODE)
        val scope = CoroutineScope(SupervisorJob() + DeferredDispatcher())
        val manager = PlaybackManager(
            scope = scope,
            repository = MusicRepository(),
            getMusicStoragePath = { "" },
            getSelectedQuality = { "1" },
            isRecordToDisk = { false },
            getLoadedTracks = { tracks }
        )
        try {
            manager.queueManager.isShuffleEnabled = false
            manager.setInitialTrack(tracks.first())
            block(manager)
        } finally {
            manager.release()
            scope.cancel()
            saveAppConfig(AppConfigKeys.SLEEP_TIMER_MINUTES, previousMinutes.orEmpty())
            saveAppConfig(AppConfigKeys.PLAYER_SHUFFLE, previousShuffle.orEmpty())
            saveAppConfig(AppConfigKeys.PLAYER_REPEAT_MODE, previousRepeat.orEmpty())
        }
    }

    @Test
    fun restoresValidMinutesAndBoundsInvalidPreferences() {
        assertEquals(30, SleepTimerMath.restoredMinutes(null))
        assertEquals(30, SleepTimerMath.restoredMinutes("oops"))
        assertEquals(1, SleepTimerMath.restoredMinutes("0"))
        assertEquals(180, SleepTimerMath.restoredMinutes("999"))
        assertEquals(47, SleepTimerMath.restoredMinutes("47"))
    }

    @Test
    fun remembersSelectionWithoutRestoringRunningTimer() = withPlaybackManager { manager ->
        manager.rememberSleepDuration(37)
        assertEquals(37, manager.sleepTimerState.durationMinutes)
        manager.startSleepTimer(46, true)
        withPlaybackManager { restored ->
            assertEquals(46, restored.sleepTimerState.durationMinutes)
            assertFalse(restored.sleepTimerState.isActive)
        }
    }

    @Test
    fun extensionPreservesSecondsAndOriginalSelection() = withPlaybackManager { manager ->
        manager.startSleepTimer(175, true)
        manager.tickSleepTimerOneSecond()
        manager.extendSleepTimer(5)
        manager.extendSleepTimer(15)
        assertEquals(10799L, manager.sleepTimerState.remainingSeconds)
        assertEquals(10800L, manager.sleepTimerState.totalSeconds)
        assertTrue(manager.sleepTimerState.finishAtEndOfTrack)
        manager.setSleepTimerFinishTrack(false)
        assertFalse(manager.sleepTimerState.finishAtEndOfTrack)
        assertEquals(10799L, manager.sleepTimerState.remainingSeconds)
        manager.cancelSleepTimer()
        assertEquals(175, manager.sleepTimerState.durationMinutes)
        manager.extendSleepTimer(5)
        assertFalse(manager.sleepTimerState.isActive)
    }

    @Test
    fun formattingHelpersProduceExpectedStrings() {
        assertEquals("30 мин", SleepTimerMath.formatDurationMinutes(30))
        assertEquals("1 ч", SleepTimerMath.formatDurationMinutes(60))
        assertEquals("1 ч 15 мин", SleepTimerMath.formatDurationMinutes(75))
        assertEquals("3 ч", SleepTimerMath.formatDurationMinutes(180))

        assertEquals("05:09", SleepTimerMath.formatCountdown(309L))
        assertEquals("1:02:03", SleepTimerMath.formatCountdown(3723L))
        assertEquals("00:00", SleepTimerMath.formatCountdown(-5L))
    }

    @Test
    fun sleepTimerStartsTicksAndCancels() = withPlaybackManager { manager ->
        val messages = mutableListOf<String>()
        manager.onSleepTimerStatusMessage = { messages += it }

        manager.startSleepTimer(minutes = 30, finishAtEndOfTrack = false)
        assertTrue(manager.sleepTimerState.isActive)
        assertEquals(1800L, manager.sleepTimerState.remainingSeconds)
        assertEquals(30, manager.sleepTimerState.durationMinutes)
        assertFalse(manager.sleepTimerState.waitingForTrackEnd)

        assertTrue(manager.tickSleepTimerOneSecond())
        assertEquals(1799L, manager.sleepTimerState.remainingSeconds)

        manager.cancelSleepTimer()
        assertFalse(manager.sleepTimerState.isActive)
        assertEquals(0L, manager.sleepTimerState.remainingSeconds)
        assertEquals("Таймер сна отключён", messages.lastOrNull())
    }

    @Test
    fun sleepTimerExpirationPausesImmediatelyWhenFinishAtEndOfTrackIsOff() = withPlaybackManager { manager ->
        val messages = mutableListOf<String>()
        manager.onSleepTimerStatusMessage = { messages += it }
        manager.setPlayingStateForTest(playing = true, paused = false)

        manager.startSleepTimer(minutes = 1, finishAtEndOfTrack = false)
        manager.onSleepTimerExpired()

        assertFalse(manager.sleepTimerState.isActive)
        assertFalse(manager.sleepTimerState.waitingForTrackEnd)
        assertTrue(manager.isPaused)
        assertEquals("Таймер сна: воспроизведение остановлено", messages.lastOrNull())
    }

    @Test
    fun sleepTimerWaitsForTrackEndAndStopsWithoutAdvancingToNextTrack() = withPlaybackManager { manager ->
        val messages = mutableListOf<String>()
        manager.onSleepTimerStatusMessage = { messages += it }
        manager.setPlayingStateForTest(playing = true, paused = false)

        manager.startSleepTimer(minutes = 15, finishAtEndOfTrack = true)
        manager.onSleepTimerExpired()

        // Does not pause mid-track; switches into waitingForTrackEnd
        assertTrue(manager.sleepTimerState.isActive)
        assertTrue(manager.sleepTimerState.waitingForTrackEnd)
        assertEquals(0L, manager.sleepTimerState.remainingSeconds)
        assertTrue(manager.isPlaying)
        assertFalse(manager.isPaused)
        assertTrue(manager.isPlaylistFinishedForAutoAdvance("t1"))
        assertEquals("Таймер сна: остановится после этого трека", messages.lastOrNull())

        // Natural track completion stops cleanly on t1 instead of advancing to t2
        manager.advanceAfterTrackEnd(prevId = "t1", crossfadeMs = 0L, finished = true)
        assertFalse(manager.sleepTimerState.isActive)
        assertFalse(manager.sleepTimerState.waitingForTrackEnd)
        assertFalse(manager.isPlaying)
        assertFalse(manager.isPaused)
        assertEquals("t1", manager.trackId)
        assertEquals("Таймер сна: воспроизведение остановлено", messages.lastOrNull())
    }
}
