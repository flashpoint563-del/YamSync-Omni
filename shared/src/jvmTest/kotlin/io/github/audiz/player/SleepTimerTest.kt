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
import kotlin.math.PI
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
            saveAppConfig(AppConfigKeys.PLAYER_SHUFFLE, previousShuffle.orEmpty())
            saveAppConfig(AppConfigKeys.PLAYER_REPEAT_MODE, previousRepeat.orEmpty())
        }
    }

    @Test
    fun spiralMathClampsAndConvertsMinutesToTurns() {
        assertEquals(1, SleepTimerMath.clampMinutes(0))
        assertEquals(1, SleepTimerMath.clampMinutes(-20))
        assertEquals(180, SleepTimerMath.clampMinutes(181))
        assertEquals(180, SleepTimerMath.clampMinutes(999))
        assertEquals(45, SleepTimerMath.clampMinutes(45))

        assertEquals(0.5f, SleepTimerMath.minutesToTurns(30), 0.001f)
        assertEquals(1f, SleepTimerMath.minutesToTurns(60), 0.001f)
        assertEquals(2f, SleepTimerMath.minutesToTurns(120), 0.001f)
        assertEquals(3f, SleepTimerMath.minutesToTurns(180), 0.001f)

        assertEquals(100f, SleepTimerMath.spiralRadius(0f, rStart = 100f, pitch = 20f), 0.001f)
        assertEquals(140f, SleepTimerMath.spiralRadius(2f, rStart = 100f, pitch = 20f), 0.001f)
    }

    @Test
    fun spiralAnglesAndTapSelectCorrectOuterTurn() {
        val rStart = 100f
        val pitch = 20f

        // 12, 3, 6, 9 o'clock angles
        assertEquals(0f, SleepTimerMath.touchToAngleRadians(0f, -100f), 0.001f)
        assertEquals((PI / 2).toFloat(), SleepTimerMath.touchToAngleRadians(100f, 0f), 0.001f)
        assertEquals(PI.toFloat(), SleepTimerMath.touchToAngleRadians(0f, 100f), 0.001f)
        assertEquals((1.5 * PI).toFloat(), SleepTimerMath.touchToAngleRadians(-100f, 0f), 0.001f)

        // At 3 o'clock (quarter turn): turn 0 -> 15 min (r=105), turn 1 -> 75 min (r=125), turn 2 -> 135 min (r=145)
        assertEquals(15, SleepTimerMath.tapToMinutes(dx = 105f, dy = 0f, rStart = rStart, pitch = pitch))
        assertEquals(75, SleepTimerMath.tapToMinutes(dx = 125f, dy = 0f, rStart = rStart, pitch = pitch))
        assertEquals(135, SleepTimerMath.tapToMinutes(dx = 145f, dy = 0f, rStart = rStart, pitch = pitch))

        // Near end of 3rd turn at 12 o'clock -> 180 min
        assertEquals(180, SleepTimerMath.tapToMinutes(dx = 2f, dy = -160f, rStart = rStart, pitch = pitch))
    }

    @Test
    fun dragAngleDeltaCrossesTwelveOClockContinuouslyAcrossTurns() {
        val beforeMidnight = (2.0 * PI * 59.0 / 60.0).toFloat()
        val afterMidnight = (2.0 * PI * 1.0 / 60.0).toFloat()

        val forward = SleepTimerMath.applyDragAngleDelta(
            currentMinutes = 59f,
            previousAngleRad = beforeMidnight,
            newAngleRad = afterMidnight
        )
        assertEquals(61f, forward, 0.05f)

        val backward = SleepTimerMath.applyDragAngleDelta(
            currentMinutes = 61f,
            previousAngleRad = afterMidnight,
            newAngleRad = beforeMidnight
        )
        assertEquals(59f, backward, 0.05f)

        val clampedMax = SleepTimerMath.applyDragAngleDelta(
            currentMinutes = 179f,
            previousAngleRad = beforeMidnight,
            newAngleRad = afterMidnight
        )
        assertEquals(180f, clampedMax, 0.001f)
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
