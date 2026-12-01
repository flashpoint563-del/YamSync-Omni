package io.github.audiz

import android.content.Intent
import io.github.audiz.auto.AndroidMediaRuntime
import io.github.audiz.auto.AutoLogger
import kotlin.math.abs

actual class SystemMediaControls {

    private var lastSyncedActive: Boolean = false
    private var lastSyncedPaused: Boolean = false
    private var lastSyncedPosMs: Long = -1L
    private var lastSyncedPosElapsedMs: Long = 0L
    private var lastSyncedTrackId: String? = null

    actual fun setCustomActions(
        onToggleLike: (() -> Unit)?,
        onDislike: (() -> Unit)?
    ) {
        MediaPlaybackBridge.onToggleLike = onToggleLike
        MediaPlaybackBridge.onDislike = onDislike
    }

    actual fun initialize(
        onPlay: () -> Unit,
        onPause: () -> Unit,
        onTogglePlayPause: () -> Unit,
        onNext: () -> Unit,
        onPrev: () -> Unit,
        onSeek: (Long) -> Unit
    ) {
        try {
            val context = AppContextHolder.getOrNull()
            MediaPlaybackBridge.onPlay = onPlay
            MediaPlaybackBridge.onPause = onPause
            MediaPlaybackBridge.onTogglePlayPause = onTogglePlayPause
            MediaPlaybackBridge.onNext = onNext
            MediaPlaybackBridge.onPrev = onPrev
            MediaPlaybackBridge.onSeek = onSeek
            MediaPlaybackBridge.onCloseApp = {
                try {
                    val appCtx = AppContextHolder.getOrNull()
                    if (appCtx != null) {
                        val intent = Intent(appCtx, MediaPlaybackService::class.java).apply {
                            action = MediaPlaybackService.ACTION_CLOSE_APP
                        }
                        appCtx.startService(intent)
                    }
                } catch (e: Throwable) {
                    AutoLogger.w("MediaControls", "Ошибка вызова ACTION_CLOSE_APP: ${e.message}")
                }
            }
            AutoLogger.d("MediaControls", "SystemMediaControls инициализирован (без ручного startForegroundService)")
            if (context != null) {
                AndroidMediaRuntime.notifyStateChanged(context, isPlaybackActiveOrPaused = false)
            }
        } catch (e: Exception) {
            AutoLogger.e("MediaControls", "Ошибка инициализации SystemMediaControls", e)
        }
    }

    actual fun updateMetadata(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        trackId: String?,
        coverUri: String?,
        isLiked: Boolean
    ) {
        try {
            MediaPlaybackBridge.currentTitle = title
            MediaPlaybackBridge.currentArtist = artist
            MediaPlaybackBridge.currentAlbum = album
            MediaPlaybackBridge.currentTrackId = trackId
            MediaPlaybackBridge.currentCoverUri = coverUri
            MediaPlaybackBridge.durationMs = durationMs
            MediaPlaybackBridge.isLiked = isLiked
            lastSyncedTrackId = trackId

            val context = AppContextHolder.getOrNull()
            val activeOrPaused = MediaPlaybackBridge.isPlaying || MediaPlaybackBridge.isPaused || trackId != null
            AndroidMediaRuntime.notifyStateChanged(context, isPlaybackActiveOrPaused = activeOrPaused)
        } catch (_: Exception) {}
    }

    actual fun updateLikedState(isLiked: Boolean) {
        try {
            MediaPlaybackBridge.isLiked = isLiked
            val context = AppContextHolder.getOrNull()
            val activeOrPaused = MediaPlaybackBridge.isPlaying || MediaPlaybackBridge.isPaused || MediaPlaybackBridge.currentTrackId != null
            AndroidMediaRuntime.notifyStateChanged(context, isPlaybackActiveOrPaused = activeOrPaused)
        } catch (_: Exception) {}
    }

    actual fun updatePlaybackState(
        isPlaying: Boolean,
        isPaused: Boolean,
        positionMs: Long
    ) {
        try {
            val active = isPlaying && !isPaused
            val nowElapsed = android.os.SystemClock.elapsedRealtime()
            val expectedPos = if (lastSyncedActive && lastSyncedPosMs >= 0L) {
                lastSyncedPosMs + (nowElapsed - lastSyncedPosElapsedMs)
            } else {
                lastSyncedPosMs
            }

            val stateChanged = (lastSyncedActive != active) ||
                (lastSyncedPaused != isPaused) ||
                (lastSyncedTrackId != MediaPlaybackBridge.currentTrackId)
            val positionJumped = lastSyncedPosMs < 0L || abs(positionMs - expectedPos) > 1500L

            MediaPlaybackBridge.isPlaying = active
            MediaPlaybackBridge.isPaused = isPaused
            MediaPlaybackBridge.currentPositionMs = positionMs

            if (stateChanged || positionJumped || (!isPlaying && !isPaused)) {
                lastSyncedActive = active
                lastSyncedPaused = isPaused
                lastSyncedPosMs = positionMs
                lastSyncedPosElapsedMs = nowElapsed
                lastSyncedTrackId = MediaPlaybackBridge.currentTrackId

                val context = AppContextHolder.getOrNull()
                AndroidMediaRuntime.notifyStateChanged(
                    context = context,
                    isPlaybackActiveOrPaused = isPlaying || isPaused
                )
            }
        } catch (_: Exception) {}
    }

    actual fun clear() {
        try {
            MediaPlaybackBridge.isPlaying = false
            MediaPlaybackBridge.isPaused = false
            MediaPlaybackBridge.currentTrackId = null
            MediaPlaybackBridge.currentTitle = ""
            MediaPlaybackBridge.currentArtist = ""
            MediaPlaybackBridge.currentAlbum = ""
            MediaPlaybackBridge.currentCoverUri = null
            MediaPlaybackBridge.currentArtworkBitmap = null
            MediaPlaybackBridge.currentPositionMs = 0L
            MediaPlaybackBridge.durationMs = 0L
            lastSyncedActive = false
            lastSyncedPaused = false
            lastSyncedPosMs = -1L
            lastSyncedTrackId = null
            AndroidMediaRuntime.notifyStateChanged(AppContextHolder.getOrNull(), isPlaybackActiveOrPaused = false)
        } catch (_: Exception) {}
    }

    actual fun release() {
        clear()
    }
}
