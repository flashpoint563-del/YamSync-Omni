package io.github.audiz

import io.github.audiz.MediaPlaybackService.MediaServiceActionOutcome
import kotlin.test.Test
import kotlin.test.assertEquals

class MediaPlaybackServiceActionTest {

    @Test
    fun stopActionStopsOnlyServiceWithoutClosingApp() {
        assertEquals(
            MediaServiceActionOutcome.STOP_SERVICE_ONLY,
            MediaPlaybackService.resolveActionOutcome(MediaPlaybackService.ACTION_STOP, isPlaying = true)
        )
        assertEquals(
            MediaServiceActionOutcome.STOP_SERVICE_ONLY,
            MediaPlaybackService.resolveActionOutcome(MediaPlaybackService.ACTION_STOP, isPlaying = false)
        )
    }

    @Test
    fun closeAppActionClosesApplication() {
        assertEquals(
            MediaServiceActionOutcome.CLOSE_APPLICATION,
            MediaPlaybackService.resolveActionOutcome(MediaPlaybackService.ACTION_CLOSE_APP, isPlaying = true)
        )
        assertEquals(
            MediaServiceActionOutcome.CLOSE_APPLICATION,
            MediaPlaybackService.resolveActionOutcome(MediaPlaybackService.ACTION_CLOSE_APP, isPlaying = false)
        )
    }

    @Test
    fun nullActionStopsServiceWhenNotPlayingAndStartsForegroundWhenPlaying() {
        assertEquals(
            MediaServiceActionOutcome.STOP_SERVICE_ONLY,
            MediaPlaybackService.resolveActionOutcome(action = null, isPlaying = false)
        )
        assertEquals(
            MediaServiceActionOutcome.START_FOREGROUND,
            MediaPlaybackService.resolveActionOutcome(action = null, isPlaying = true)
        )
    }

    @Test
    fun updateActionStartsForeground() {
        assertEquals(
            MediaServiceActionOutcome.START_FOREGROUND,
            MediaPlaybackService.resolveActionOutcome(MediaPlaybackService.ACTION_UPDATE, isPlaying = false)
        )
    }
}
