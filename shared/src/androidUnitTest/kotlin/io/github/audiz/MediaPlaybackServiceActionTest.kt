package io.github.audiz

import io.github.audiz.MediaPlaybackService.MediaServiceActionOutcome
import io.github.audiz.auto.AutoMediaTreeProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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

    @Test
    fun aiChangeNotifiesOnlyTrackContainingParents() {
        assertFalse(MediaPlaybackService.shouldNotifyParentOnAiChange(AutoMediaTreeProvider.ROOT_ID))
        assertFalse(MediaPlaybackService.shouldNotifyParentOnAiChange(AutoMediaTreeProvider.TAB_WAVE))
        assertFalse(MediaPlaybackService.shouldNotifyParentOnAiChange(AutoMediaTreeProvider.TAB_LIBRARY))
        assertFalse(MediaPlaybackService.shouldNotifyParentOnAiChange(AutoMediaTreeProvider.TAB_OFFLINE))
        assertFalse(MediaPlaybackService.shouldNotifyParentOnAiChange(AutoMediaTreeProvider.LIB_PERSONAL))
        assertFalse(MediaPlaybackService.shouldNotifyParentOnAiChange(AutoMediaTreeProvider.LIB_PLAYLISTS))

        assertTrue(MediaPlaybackService.shouldNotifyParentOnAiChange(AutoMediaTreeProvider.LIB_LIKES))
        assertTrue(MediaPlaybackService.shouldNotifyParentOnAiChange(AutoMediaTreeProvider.LIB_HISTORY))
        assertTrue(MediaPlaybackService.shouldNotifyParentOnAiChange(AutoMediaTreeProvider.TAB_QUEUE))
        assertTrue(MediaPlaybackService.shouldNotifyParentOnAiChange(AutoMediaTreeProvider.OFFLINE_TRACKS))
    }
}
