package io.github.audiz.player

import io.github.audiz.models.TrackOrigin

/** 3-state repeat cycle: off -> all -> one -> off. */
enum class RepeatMode3 { OFF, ALL, ONE }

/**
 * 🎵 Единая модель состояния пользовательского интерфейса аудиоплеера (UDF).
 * Консолидирует все свойства воспроизведения, метаданных и статусов трека.
 */
data class PlayerUiState(
    val trackId: String? = null,
    val albumId: Long? = null,
    val title: String = "",
    val artist: String = "",
    val coverUri: String? = null,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val volume: Float = 1f,
    val crossfadeSeconds: Int = 0,
    val bitrate: Int? = null,
    val audioFormat: String? = null,
    val sampleRateHz: Int? = null,
    val channelCount: Int? = null,
    val isHQ: Boolean = false,
    val isShuffle: Boolean = false,
    val repeatMode: RepeatMode3 = RepeatMode3.OFF,
    val trackOrigin: TrackOrigin = TrackOrigin.YANDEX_ONLINE,
    val isNextLoading: Boolean = false,
    val isPrevLoading: Boolean = false,
    val isPlayLoading: Boolean = false,
    val isLiked: Boolean = false,
    val isDisliked: Boolean = false,
    val isSavedToDisk: Boolean = false,
    val isSavingToDisk: Boolean = false,
    val isWaveMode: Boolean = false,
    val currentWaveTitle: String? = null,
    val sleepTimer: SleepTimerState = SleepTimerState()
)
