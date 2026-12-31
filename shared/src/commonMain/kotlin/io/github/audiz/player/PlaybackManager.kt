package io.github.audiz.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.audiz.AudioPlayer
import io.github.audiz.SystemMediaControls
import io.github.audiz.TrackPlaySource
import io.github.audiz.acquirePlaybackWakeLock
import io.github.audiz.currentTimeMillis
import io.github.audiz.getFileSize
import io.github.audiz.loadAppConfig
import io.github.audiz.localFileExists
import io.github.audiz.releasePlaybackWakeLock
import io.github.audiz.saveAppConfig
import io.github.audiz.AppConfigKeys
import io.github.audiz.saveTrackFile
import io.github.audiz.trackFileExists
import io.github.audiz.stream.LocalStreamProxy
import io.github.audiz.api.MusicRepository
import io.github.audiz.censor.TrackSourceMode
import io.github.audiz.censor.TrackSourceOverrideManager
import io.github.audiz.models.DownloadedTrackAudio
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.effectiveCoverUri
import io.github.audiz.ui.CoverImageLoader
import io.github.audiz.util.AudioMetadataTagger
import io.github.audiz.DispatcherIO
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import androidx.compose.runtime.snapshotFlow
import kotlinx.serialization.json.Json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

data class TrackChange(val trackId: String, val source: TrackPlaySource)


/**
 * ⚡ Модель предзагруженного аудиотрека для мгновенного воспроизведения.
 */
data class PreloadedAudio(
    val trackId: String,
    val audioData: DownloadedTrackAudio?,
    val quality: String,
    val filePath: String? = null,
    val localMatch: LocalTrackResolution? = null
)

/**
 * 🎵 Выделенный менеджер воспроизведения музыки и управления очередью треков.
 * Инкапсулирует:
 * - Стейт-машину аудиоплеера (play, pause, seek, volume, прогресс, битрейт).
 * - Аппаратную интеграцию (AudioPlayer, SystemMediaControls, PlatformWakeLock).
 * - Навигацию по истории и очереди треков (Next, Prev, Shuffle, loop).
 */
class PlaybackManager(
    private val scope: CoroutineScope,
    private val repository: MusicRepository,
    val localTrackResolver: LocalTrackResolver,
    val queueSource: PlaybackQueueSource,
    val queueManager: PlaybackQueueManager = PlaybackQueueManager(),
    val waveBridge: WavePlaybackBridge? = null,
    private val getSelectedQuality: () -> String,
    private val isRecordToDisk: () -> Boolean,
    private val onTrackSavedToDisk: (() -> Unit)? = null,
    private val onTrackStarted: ((trackId: String, title: String, artist: String, coverUri: String?, isWave: Boolean) -> Unit)? = null,
    private val onError: (String) -> Unit = {},
    private val onTrackMetadataChanged: ((FullTrackInfo) -> Unit)? = null,
    val trackSourceOverrideManager: TrackSourceOverrideManager? = null
) {
    val upNextQueue = UpNextQueue()
    private var restoringUpNext = false
    private val queueJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun restoreUpNextQueue() {
        val saved = withContext(DispatcherIO) {
            try {
                loadAppConfig(AppConfigKeys.PLAYER_UP_NEXT)?.let { queueJson.decodeFromString(UpNextState.serializer(), it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { null }
        }
        if (saved != null && upNextQueue.state == UpNextState()) {
            upNextQueue.restore(saved)
            queueManager.playedInCycleTrackIds.addAll(saved.shuffleCycle)
            restoringUpNext = saved.current?.inserted == true
            if (restoringUpNext) saved.current?.track?.let { setInitialTrack(it) }
        }
        scope.launch {
            snapshotFlow { upNextQueue.state }.collect { state ->
                withContext(DispatcherIO) {
                    saveAppConfig(AppConfigKeys.PLAYER_UP_NEXT, queueJson.encodeToString(UpNextState.serializer(), state))
                }
            }
        }
    }

    fun addToUpNext(track: FullTrackInfo, first: Boolean = false) {
        val state = upNextQueue.state
        if (state.pending.isEmpty() && !state.suspended && state.forward.isEmpty()) {
            val resume = calculateResumeTrack(trackId)
            upNextQueue.prepareResume(resume, trackId, queueManager.playedInCycleTrackIds)
        }
        upNextQueue.add(track, first)
        refreshUpNextPreload()
    }

    fun refreshUpNextPreload() {
        preloadJob?.cancel()
        preloadedAudio = null
        plannedNextTrack = null
        plannedNextTrack = calculateNextTrackCandidate()
        if (isPlaying) schedulePreload()
    }

    fun clearUpNextForSelection() {
        restoringUpNext = false
        upNextQueue.reset()
        plannedNextTrack = null
    }

    private fun playUpNextTrack(track: FullTrackInfo, source: TrackPlaySource, crossfadeMs: Long = 0L) {
        val waveIndex = waveBridge?.waveTracks?.indexOfFirst { PlaybackQueueManager.isSameTrack(it, track.id) } ?: -1
        if (waveBridge?.isWaveMode == true && upNextQueue.state.current?.inserted == false && waveIndex >= 0) {
            waveBridge.playWaveTrack(waveIndex, source, crossfadeMs)
        } else {
            playTrack(track.id, track.title, track.artists.joinToString { it.name },
                targetAlbumId = track.albums.firstOrNull()?.id, targetCoverUri = track.coverUri,
                isManualSelection = false, source = source, crossfadeMs = crossfadeMs, queueSelection = true)
        }
    }

    private fun calculateResumeTrack(activeId: String?): FullTrackInfo? {
        val originalTracks = queueSource.getLoadedTracks()
        return if (waveBridge?.isWaveMode != true && !isShuffleEnabled &&
            originalTracks.lastOrNull()?.let { PlaybackQueueManager.isSameTrack(it, activeId) } == true) {
            null
        } else calculateBaseNextTrackCandidate(activeId)
    }

    private fun historyBeforeUpNext(): List<FullTrackInfo> {
        if (upNextQueue.state.started || upNextQueue.state.pending.isEmpty()) return emptyList()
        if (!isShuffleEnabled && waveBridge?.isWaveMode != true) {
            val loaded = queueSource.getLoadedTracks()
            val activeId = trackId
            if (loaded.isNotEmpty() && activeId != null) {
                val idx = loaded.indexOfFirst { PlaybackQueueManager.isSameTrack(it, activeId) }
                if (idx >= 0) {
                    return loaded.subList(0, idx).filterNot(::isDislikedTrack)
                }
            }
        }
        val index = buildMap<String, FullTrackInfo> {
            val tracks = queueSource.getLoadedTracks() + queueSource.getSearchTracks() + waveBridge?.waveTracks.orEmpty()
            for (track in tracks) {
                put(track.id.removePrefix("local:"), track)
                track.realId?.let { put(it.removePrefix("local:"), track) }
            }
        }
        return queueManager.playbackHistory.mapNotNull { index[it.removePrefix("local:")] }
    }

    private val hasUpNextTransition: Boolean get() = upNextQueue.state.let {
        it.pending.isNotEmpty() || it.forward.isNotEmpty() || it.suspended || it.current?.inserted == true
    }

    /** Сейчас играет трек из очереди «Далее», а не из исходного списка или Волны. */
    val isPlayingUpNextTrack: Boolean get() = upNextQueue.state.current?.inserted == true

    /**
     * Единая точка автоперехода после окончания трека: очередь «Далее» всегда имеет приоритет над Волной.
     * [finished] = false означает, что трек не доигран (ошибка), и о завершении Волне не сообщаем.
     */
    internal fun advanceAfterTrackEnd(prevId: String? = trackId, crossfadeMs: Long, finished: Boolean = true) {
        if (finished && !remoteSleepTimer && sleepTimerState.isActive && sleepTimerState.waitingForTrackEnd) {
            val current = sleepTimerState
            sleepTimerJob?.cancel()
            sleepTimerJob = null
            sleepTimerState = SleepTimerState(
                isActive = false,
                remainingSeconds = 0L,
                durationMinutes = current.durationMinutes,
                finishAtEndOfTrack = current.finishAtEndOfTrack,
                waitingForTrackEnd = false
            )
            stopAtPlaylistEnd(prevId)
            onSleepTimerStatusMessage?.invoke("Таймер сна: воспроизведение остановлено")
            return
        }
        val bridge = waveBridge
        if (finished && bridge?.isWaveMode != true && !isPlayingUpNextTrack && queueManager.repeatMode == RepeatMode3.ONE) {
            val targetId = prevId ?: trackId
            val info = targetId?.let { findTrackInfo(it) }
            if (targetId != null) {
                playTrack(
                    targetTrackId = targetId,
                    targetTrackTitle = info?.title ?: trackTitle,
                    targetArtistName = info?.artists?.joinToString { it.name } ?: artistName,
                    targetAlbumId = info?.albums?.firstOrNull()?.id ?: albumId,
                    targetCoverUri = info?.effectiveCoverUri ?: coverUri,
                    isManualSelection = false,
                    isWave = false,
                    source = TrackPlaySource.PLAY,
                    crossfadeMs = crossfadeMs
                )
                return
            }
        }
        if (bridge?.isWaveMode == true && !hasUpNextTransition) {
            bridge.onWaveTrackFinished(crossfadeMs)
            return
        }
        if (finished && bridge?.isWaveMode == true && !isPlayingUpNextTrack) {
            bridge.reportWaveTrackFinished(prevId)
        }
        playNextTrack(prevId, source = TrackPlaySource.PLAY, crossfadeMs = crossfadeMs, isAutoAdvance = true)
    }

    private fun skipFailedUpNext(id: String) {
        if (upNextQueue.state.current?.inserted == true && upNextQueue.state.current?.track?.id == id) {
            upNextQueue.discardFailedCurrent()
            scope.launch { playNextTrack(id, TrackPlaySource.PLAY) }
        }
    }

    /**
     * Вторичный конструктор для 100% обратной совместимости с тестами и существующим кодом.
     */
    constructor(
        scope: CoroutineScope,
        repository: MusicRepository,
        getMusicStoragePath: () -> String,
        getSelectedQuality: () -> String,
        isRecordToDisk: () -> Boolean,
        onTrackSavedToDisk: (() -> Unit)? = null,
        isTrackDownloaded: (artist: String, title: String) -> Boolean = { _, _ -> false },
        getLoadedTracks: () -> List<FullTrackInfo>,
        getSearchTracks: () -> List<FullTrackInfo> = { emptyList() },
        onLoadMoreTracks: (suspend () -> Boolean)? = null,
        isWaveMode: () -> Boolean = { false },
        onPlayWaveByIndex: ((Int, TrackPlaySource) -> Unit)? = null,
        onPlayNextWave: (() -> Unit)? = null,
        onPlayPrevWave: (() -> Unit)? = null,
        onWaveTrackFinished: ((crossfadeMs: Long) -> Unit)? = null,
        onInitialWave: ((autoPlay: Boolean, source: TrackPlaySource) -> Unit)? = null,
        getWaveTracks: () -> List<FullTrackInfo> = { emptyList() },
        getWaveCurrentIndex: () -> Int = { 0 },
        getNextWaveTrack: (() -> FullTrackInfo?)? = null,
        onWaveTrackFinishedReported: ((trackId: String?) -> Unit)? = null,
        onError: (String) -> Unit = {}
    ) : this(
        scope = scope,
        repository = repository,
        localTrackResolver = LocalTrackResolver(getMusicStoragePath),
        queueSource = object : PlaybackQueueSource {
            override fun getLoadedTracks(): List<FullTrackInfo> = getLoadedTracks()
            override fun getSearchTracks(): List<FullTrackInfo> = getSearchTracks()
            override suspend fun loadMoreTracks(): Boolean = onLoadMoreTracks?.invoke() ?: false
        },
        queueManager = PlaybackQueueManager(),
        waveBridge = object : WavePlaybackBridge {
            override val isWaveMode: Boolean get() = isWaveMode()
            override val waveTracks: List<FullTrackInfo> get() = getWaveTracks()
            override val waveCurrentIndex: Int get() = getWaveCurrentIndex()
            override fun playWaveTrack(index: Int, source: TrackPlaySource, crossfadeMs: Long) {
                onPlayWaveByIndex?.invoke(index, source)
            }
            override fun playNextWaveTrack(crossfadeMs: Long) { onPlayNextWave?.invoke() }
            override fun playPrevWaveTrack(allowRestart: Boolean) { onPlayPrevWave?.invoke() }
            override fun onWaveTrackFinished(crossfadeMs: Long) { onWaveTrackFinished?.invoke(crossfadeMs) }
            override fun loadInitialWave(autoPlay: Boolean, source: TrackPlaySource) { onInitialWave?.invoke(autoPlay, source) }
            override fun resumeOrLoadWave(autoPlay: Boolean, source: TrackPlaySource) { onInitialWave?.invoke(autoPlay, source) }
            override fun getNextWaveTrackCandidate(): FullTrackInfo? = getNextWaveTrack?.invoke()
            override fun reportWaveTrackFinished(trackId: String?) { onWaveTrackFinishedReported?.invoke(trackId) }
        },
        getSelectedQuality = getSelectedQuality,
        isRecordToDisk = isRecordToDisk,
        onTrackSavedToDisk = onTrackSavedToDisk,
        onError = onError
    )

    companion object {
        const val PREV_RESTART_THRESHOLD_MS = 5000L // 5 секунд: если трек играет дольше, ⏮ начинает его сначала
        const val PREV_DOUBLE_CLICK_WINDOW_MS = 2000L // 2 секунды: окно для повторного нажатия ⏮ для перехода на предыдущий

        internal fun formatFromFilePath(path: String?): String? {
            val fileName = path?.trim()?.removePrefix("local:")?.removePrefix("file://")
                ?.substringAfterLast('/')?.substringAfterLast('\\')
                ?.takeIf { it.contains('.') }
                ?: return null
            val ext = fileName.substringAfterLast('.').trim()
            return ext.takeIf { it.isNotEmpty() && it.length <= 6 && it.all(Char::isLetterOrDigit) }?.uppercase()
        }

        internal fun formatFromCodec(codec: String?): String? {
            val raw = codec?.trim()?.substringBefore('-')?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            return when (raw) {
                "flac" -> "FLAC"
                "aac", "mp4a" -> "M4A"
                "mp3", "mpeg" -> "MP3"
                "opus" -> "OPUS"
                "ogg" -> "OGG"
                "wav" -> "WAV"
                else -> raw.uppercase()
            }
        }

        internal fun calculateBitrateKbps(sizeBytes: Long?, durationMs: Long): Int? {
            return io.github.audiz.api.averageBitrateKbps(sizeBytes, durationMs.toDouble())
        }
    }

    val audioPlayer = AudioPlayer()
    val systemMediaControls = SystemMediaControls()
    var isTrackLiked: ((String?) -> Boolean)? = null
    var isTrackDisliked: ((String) -> Boolean)? = null
    var isTrackDislikedInfo: ((FullTrackInfo) -> Boolean)? = null

    private fun isDislikedTrack(track: FullTrackInfo): Boolean {
        return isTrackDislikedInfo?.invoke(track) ?: (isTrackDisliked?.invoke(track.id) == true)
    }

    var isPlaying by mutableStateOf(false)
        private set
    var isPaused by mutableStateOf(false)
        private set
    var trackId by mutableStateOf<String?>(null)
        private set
    var lastTrackChange by mutableStateOf<TrackChange?>(null)
        private set

    private fun selectPlaybackTrack(id: String, source: TrackPlaySource) {
        resetBitrate()
        if (trackId != id) {
            lastTrackChange = TrackChange(id, source)
            trackId = id
        }
    }

    var albumId by mutableStateOf<Long?>(null)
        private set
    var trackTitle by mutableStateOf("")
        private set
    var artistName by mutableStateOf("")
        private set
    var durationMs by mutableStateOf(0L)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var bitrate by mutableStateOf<Int?>(null)
        private set
    private var sources = TrackBitrate()
    private var bitrateSession = 0L

    private fun resetBitrate() {
        bitrateSession++
        sources = TrackBitrate()
        currentPlayingSizeBytes = null
        bitrate = null
    }

    private fun refreshBitrate(duration: Long = durationMs) {
        bitrate = sources.resolve(currentPlayingSizeBytes, duration)
    }

    private fun inspectFile(path: String) {
        val session = bitrateSession
        scope.launch {
            val header = withContext(DispatcherIO) { readTrackHeader(path) } ?: return@launch
            if (session == bitrateSession && currentPlayingFilePath == path) {
                sources = sources.withHeader(header)
                refreshBitrate()
            }
        }
    }
    var audioFormat by mutableStateOf<String?>(null)
        private set
    var sampleRateHz by mutableStateOf<Int?>(null)
        private set
    var channelCount by mutableStateOf<Int?>(null)
        private set
    var coverUri by mutableStateOf<String?>(null)
        private set
    var volume by mutableStateOf(loadAppConfig(AppConfigKeys.PLAYER_VOLUME)?.toFloatOrNull() ?: 1f)
        private set

    // 📻 Плавный переход между треками (Кроссфейд в секундах, 0 = Выкл / Умный стык)
    var crossfadeSeconds by mutableStateOf(loadAppConfig(AppConfigKeys.PLAYER_CROSSFADE_SECONDS)?.toIntOrNull() ?: 3)

    // 🔇 Пропускать тишину в начале и конце трека
    var skipTrackSilence by mutableStateOf(loadAppConfig(AppConfigKeys.SKIP_TRACK_SILENCE) == "true")
        private set

    // ⏰ Таймер сна
    var sleepTimerState by mutableStateOf(
        SleepTimerState(durationMinutes = SleepTimerMath.restoredMinutes(loadAppConfig(AppConfigKeys.SLEEP_TIMER_MINUTES)))
    )
        private set
    var onSleepTimerStatusMessage: ((String) -> Unit)? = null
    private var sleepTimerJob: Job? = null
    private var remoteSleepTimer = false

    val isShuffleEnabled: Boolean get() = queueManager.isShuffleEnabled
    val repeatMode: RepeatMode3 get() = queueManager.repeatMode

    fun toggleRepeatMode(): RepeatMode3 = queueManager.toggleRepeatMode()

    var isNextLoading by mutableStateOf(false)
        private set
    var isPrevLoading by mutableStateOf(false)
        private set
    var isPlayLoading by mutableStateOf(false)
        private set

    var currentPlayingFilePath: String? = null
        private set
    var currentLocalMatch by mutableStateOf<LocalTrackResolution?>(null)
        private set
    var currentPlayingSizeBytes: Long? = null
        private set
    var isCurrentTrackHQ: Boolean = false
        private set

    // ⚡ Предзагрузка следующего трека
    var plannedNextTrack: FullTrackInfo?
        get() = queueManager.plannedNextTrack
        set(value) { queueManager.plannedNextTrack = value }
    var preloadedAudio: PreloadedAudio? = null
        private set
    private var preloadJob: Job? = null

    // ⏱ Запас на запуск следующего трека перед кроссфейдом по фактическим замерам
    private val transitionLead = TransitionLeadEstimator { currentTimeMillis() }

    private var progressJob: Job? = null
    private var playTrackJob: Job? = null
    @Volatile private var isSeeking: Boolean = false
    @Volatile private var hasTriggeredAutoAdvance: Boolean = false
    @Volatile private var lastSeekTimestamp: Long = 0L
    @Volatile private var lastPrevClickTimestamp: Long = 0L
    @Volatile private var pendingStartPositionMs: Long = 0L
    private var trackStartSystemTime: Long = 0L

    // 📜 История воспроизведения для точного возврата назад (⏮) и перехода вперед (⏭)
    val playbackHistory: MutableList<String> get() = queueManager.playbackHistory
    val forwardHistory: MutableList<String> get() = queueManager.forwardHistory

    var wasInterruptedBySystem: Boolean = false
        private set

    init {
        audioPlayer.setVolume(volume)

        // 🐧 Кросс-платформенная интеграция с системным медиаплеером / MPRIS / SMTC
        systemMediaControls.initialize(
            onPlay = { if (isPaused) togglePlayPause() },
            onPause = { if (isPlaying && !isPaused) togglePlayPause() },
            onTogglePlayPause = { togglePlayPause() },
            onNext = { playNextTrack() },
            onPrev = { playPrevTrack() },
            onSeek = { seekTo(it) }
        )

        // 🎵 Аппаратный коллбэк завершения трека
        audioPlayer.setOnCompletionListener {
            if (!hasTriggeredAutoAdvance) {
                handleTrackFinished(isNaturalCompletion = true)
            }
        }

        // 📻 Нативный аппаратный тайм-обсервер (надежно срабатывает в фоне / при выключенном экране на iOS)
        audioPlayer.setOnNearEndListener {
            val totalDur = if (durationMs > 0) durationMs else audioPlayer.getDurationMs()
            val crossfadeMs = crossfadeSeconds * 1000L
            val maxAllowedCrossfade = (totalDur * 0.35f).toLong()
            val effectiveCrossfadeMs = if (crossfadeMs > 0L) minOf(crossfadeMs, maxAllowedCrossfade) else 0L

            if (!hasTriggeredAutoAdvance && !isSeeking && isPlaying && !isPaused && totalDur > 6000L && !isPlaylistFinishedForAutoAdvance(trackId)) {
                hasTriggeredAutoAdvance = true
                if (effectiveCrossfadeMs > 0L) {
                    transitionLead.onTransitionRequested(isNextTrackLocal(), isNextTrackPreloaded())
                }
                println("PlaybackManager: 📻 Аппаратный TimeObserver: автопереход к следующему треку (кроссфейд: ${effectiveCrossfadeMs}мс)")
                advanceAfterTrackEnd(crossfadeMs = effectiveCrossfadeMs)
            }
        }

        audioPlayer.setOnPlaybackStartedListener {
            scope.launch {
                audioPlayer.averageBitrateBps()?.let {
                    sources = sources.copy(averageBps = it)
                    refreshBitrate()
                }
                transitionLead.onPlaybackStarted()
                val pendingSeek = pendingStartPositionMs
                if (pendingSeek > 0L) {
                    pendingStartPositionMs = 0L
                    try {
                        audioPlayer.seekTo(pendingSeek)
                        positionMs = pendingSeek
                    } catch (_: Throwable) {}
                }
                isNextLoading = false
                isPrevLoading = false
                isPlayLoading = false
                isPlaying = true
                isPaused = false
                releasePlaybackWakeLock()
                systemMediaControls.updatePlaybackState(true, false, positionMs)
                startProgressPolling()
            }
        }

        audioPlayer.setOnErrorListener { errorMsg ->
            scope.launch {
                handlePlaybackError(errorMsg)
            }
        }

        audioPlayer.setOnStreamFormatListener { sr, ch ->
            scope.launch {
                if (sr > 0) sampleRateHz = sr
                if (ch > 0) channelCount = ch
            }
        }

        // 🎧 Обработка системных прерываний (звонки, будильники) и отключений (Bluetooth/наушники)
        audioPlayer.setOnInterruptionListener { shouldPause, canResume ->
            scope.launch {
                if (shouldPause) {
                    if (isPlaying && !isPaused) {
                        positionMs = audioPlayer.getCurrentPositionMs()
                        audioPlayer.pause()
                        isPaused = true
                        savePosition()
                        wasInterruptedBySystem = canResume
                        systemMediaControls.updatePlaybackState(isPlaying = false, isPaused = true, positionMs)
                    }
                } else {
                    // Прерывание завершилось (звонок окончен)
                    if (wasInterruptedBySystem && isPaused && canResume) {
                        wasInterruptedBySystem = false
                        audioPlayer.resume()
                        isPaused = false
                        systemMediaControls.updatePlaybackState(isPlaying = true, isPaused = false, positionMs)
                        startProgressPolling()
                    }
                }
            }
        }

        // 🌐 Запуск локального HTTP стриминг-прокси (Zero-Latency Audio Streaming)
        try {
            LocalStreamProxy.onAudioHeader = { id, header ->
                scope.launch {
                    if (trackId?.removePrefix("local:") == id.removePrefix("local:")) {
                        sources = sources.withHeader(header)
                        refreshBitrate()
                    }
                }
            }
            LocalStreamProxy.start(
                repository = repository,
                getMusicStoragePath = localTrackResolver.getMusicStoragePath,
                isRecordToDisk = isRecordToDisk,
                onTrackSaved = { savedTrackId, filePath ->
                    scope.launch {
                        val cleanSavedId = savedTrackId.removePrefix("local:")
                        val cleanActiveId = trackId?.removePrefix("local:")
                        if (cleanActiveId != null && cleanActiveId == cleanSavedId) {
                            currentPlayingFilePath = filePath
                            val savedSize = withContext(DispatcherIO) { getFileSize(filePath).takeIf { it > 0 } }
                            if (currentPlayingFilePath != filePath || trackId?.removePrefix("local:") != cleanSavedId) return@launch
                            if (savedSize != null) {
                                currentPlayingSizeBytes = savedSize
                            }
                            formatFromFilePath(filePath)?.let { audioFormat = it }
                            val effectiveDuration = durationMs.takeIf { it > 0L }
                                ?: audioPlayer.getDurationMs().takeIf { it > 0L } ?: 0L
                            refreshBitrate(effectiveDuration)
                            inspectFile(filePath)
                        }
                        onTrackSavedToDisk?.invoke()
                    }
                },
                onStreamMeta = { streamTrackId, codec, metaBitrate, totalSizeBytes ->
                    scope.launch {
                        val cleanStreamId = streamTrackId.removePrefix("local:")
                        val cleanActiveId = trackId?.removePrefix("local:")
                        if (cleanActiveId != null && cleanActiveId == cleanStreamId) {
                            formatFromCodec(codec)?.let { audioFormat = it }
                            if (totalSizeBytes > 0L) {
                                currentPlayingSizeBytes = totalSizeBytes
                            }
                            val effectiveDuration = durationMs.takeIf { it > 0L }
                                ?: audioPlayer.getDurationMs().takeIf { it > 0L } ?: 0L
                            if (metaBitrate != null && metaBitrate > 0) sources = sources.copy(apiKbps = metaBitrate)
                            refreshBitrate(effectiveDuration)
                        }
                    }
                },
                prepareTaggedAudio = { tagTrackId, tagTitle, tagArtist, tagExt, rawBytes ->
                    prepareTaggedAudioBytes(tagTrackId, tagTitle, tagArtist, tagExt, rawBytes)
                },
                prepareTagMetadata = { tagTrackId ->
                    resolveAudioTagMetadata(tagTrackId)
                }
            )
        } catch (e: Throwable) {
            println("PlaybackManager: Ошибка запуска LocalStreamProxy: ${e.message}")
        }
    }

    fun changeVolume(newVolume: Float) {
        volume = newVolume
        audioPlayer.setVolume(newVolume)
        saveAppConfig(AppConfigKeys.PLAYER_VOLUME, newVolume.toString())
    }

    fun changeCrossfade(seconds: Int) {
        val clamped = seconds.coerceIn(0, 12)
        crossfadeSeconds = clamped
        saveAppConfig(AppConfigKeys.PLAYER_CROSSFADE_SECONDS, clamped.toString())
    }

    fun changeSkipTrackSilence(enabled: Boolean) {
        skipTrackSilence = enabled
        saveAppConfig(AppConfigKeys.SKIP_TRACK_SILENCE, enabled.toString())
        if (!enabled) {
            audioPlayer.setLeadingSilenceSkipArmed(false)
        }
    }

    fun toggleShuffle() {
        queueManager.toggleShuffle()
        upNextQueue.captureShuffleCycle(queueManager.playedInCycleTrackIds)
        preloadJob?.cancel()
        preloadedAudio = null
        queueManager.plannedNextTrack = null
        queueManager.plannedNextTrack = calculateNextTrackCandidate()
        schedulePreload()
    }

    fun setLoadingFlags(next: Boolean, prev: Boolean, play: Boolean) {
        isNextLoading = next
        isPrevLoading = prev
        isPlayLoading = play
    }

    fun resetLoadingFlags() {
        isNextLoading = false
        isPrevLoading = false
        isPlayLoading = false
    }

    fun updateCurrentPlayingFilePath(path: String?) {
        currentPlayingFilePath = path
        if (path != null) {
            formatFromFilePath(path)?.let { audioFormat = it }
            scope.launch {
                val size = withContext(DispatcherIO) { getFileSize(path).takeIf { it > 0 } }
                if (currentPlayingFilePath == path && size != null) {
                    currentPlayingSizeBytes = size
                    val effectiveDuration = durationMs.takeIf { it > 0L }
                        ?: audioPlayer.getDurationMs().takeIf { it > 0L } ?: 0L
                    refreshBitrate(effectiveDuration)
                    inspectFile(path)
                }
            }
        }
    }

    fun rememberSleepDuration(minutes: Int) {
        val duration = SleepTimerMath.clampMinutes(minutes)
        if (duration == sleepTimerState.durationMinutes) return
        saveAppConfig(AppConfigKeys.SLEEP_TIMER_MINUTES, duration.toString())
        if (!sleepTimerState.isActive) sleepTimerState = sleepTimerState.copy(durationMinutes = duration, totalSeconds = duration * 60L)
    }

    fun setSleepTimerFinishTrack(enabled: Boolean) {
        val timer = sleepTimerState
        if (timer.isActive && !timer.waitingForTrackEnd) {
            sleepTimerState = timer.copy(finishAtEndOfTrack = enabled)
        }
    }

    fun extendSleepTimer(minutes: Int) {
        val timer = sleepTimerState
        if (!timer.isActive || timer.waitingForTrackEnd || minutes <= 0) return
        val extra = minutes * 60L
        if (timer.remainingSeconds + extra > SleepTimerMath.MAX_MINUTES * 60L) return
        sleepTimerState = timer.copy(
            remainingSeconds = timer.remainingSeconds + extra,
            totalSeconds = timer.totalSeconds + extra
        )
    }

    fun startSleepTimer(
        minutes: Int,
        finishAtEndOfTrack: Boolean,
        remoteExpiry: (suspend (Boolean) -> Boolean)? = null
    ) {
        val clamped = SleepTimerMath.clampMinutes(minutes)
        rememberSleepDuration(clamped)
        sleepTimerJob?.cancel()
        remoteSleepTimer = remoteExpiry != null
        val totalSeconds = clamped * 60L
        sleepTimerState = SleepTimerState(
            isActive = true,
            remainingSeconds = totalSeconds,
            durationMinutes = clamped,
            finishAtEndOfTrack = finishAtEndOfTrack,
            waitingForTrackEnd = false
        )
        onSleepTimerStatusMessage?.invoke("Таймер сна: ${SleepTimerMath.formatDurationMinutes(clamped)}")
        sleepTimerJob = scope.launch {
            while (sleepTimerState.isActive && !sleepTimerState.waitingForTrackEnd && sleepTimerState.remainingSeconds > 0L) {
                delay(1000L)
                if (remoteExpiry != null && sleepTimerState.remainingSeconds == 1L) {
                    val finishTrack = sleepTimerState.finishAtEndOfTrack
                    sleepTimerState = sleepTimerState.copy(remainingSeconds = 0, waitingForTrackEnd = finishTrack)
                    val stopped = remoteExpiry(finishTrack)
                    sleepTimerState = sleepTimerState.copy(isActive = false, waitingForTrackEnd = false)
                    onSleepTimerStatusMessage?.invoke(
                        if (stopped) "Таймер сна: воспроизведение остановлено"
                        else "Таймер сна: не удалось подтвердить остановку на устройстве"
                    )
                    break
                }
                if (!tickSleepTimerOneSecond()) break
            }
        }
    }

    internal fun tickSleepTimerOneSecond(): Boolean {
        val current = sleepTimerState
        if (!current.isActive || current.waitingForTrackEnd) return false
        val nextSec = (current.remainingSeconds - 1L).coerceAtLeast(0L)
        return if (nextSec > 0L) {
            sleepTimerState = current.copy(remainingSeconds = nextSec)
            true
        } else {
            onSleepTimerExpired()
            false
        }
    }

    internal fun onSleepTimerExpired() {
        val current = sleepTimerState
        if (!current.isActive) return
        if (current.finishAtEndOfTrack && isPlaying && !isPaused && trackId != null) {
            sleepTimerState = current.copy(remainingSeconds = 0L, waitingForTrackEnd = true)
            onSleepTimerStatusMessage?.invoke("Таймер сна: остановится после этого трека")
        } else {
            pauseForSleepTimer()
            sleepTimerState = SleepTimerState(
                isActive = false,
                remainingSeconds = 0L,
                durationMinutes = current.durationMinutes,
                finishAtEndOfTrack = current.finishAtEndOfTrack,
                waitingForTrackEnd = false
            )
            onSleepTimerStatusMessage?.invoke("Таймер сна: воспроизведение остановлено")
        }
    }

    private fun pauseForSleepTimer() {
        wasInterruptedBySystem = false
        progressJob?.cancel()
        if (isPlaying && !isPaused) {
            val livePos = audioPlayer.getCurrentPositionMs()
            if (livePos > 0L) positionMs = livePos
            audioPlayer.pause()
            isPaused = true
            savePosition()
            systemMediaControls.updatePlaybackState(false, true, positionMs)
        }
        resetLoadingFlags()
    }

    fun cancelSleepTimer(notify: Boolean = true) {
        remoteSleepTimer = false
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        val current = sleepTimerState
        if (current.isActive) {
            sleepTimerState = SleepTimerState(
                isActive = false,
                remainingSeconds = 0L,
                durationMinutes = current.durationMinutes,
                finishAtEndOfTrack = current.finishAtEndOfTrack,
                waitingForTrackEnd = false
            )
            if (notify) {
                onSleepTimerStatusMessage?.invoke("Таймер сна отключён")
            }
        }
    }

    internal fun setPlayingStateForTest(playing: Boolean, paused: Boolean) {
        isPlaying = playing
        isPaused = paused
    }

    private var savedPosition = loadAppConfig(AppConfigKeys.LAST_PLAYBACK_POSITION)

    private fun savePosition(position: Long = positionMs) {
        val id = trackId ?: return
        val value = "${position.coerceAtLeast(0L)}:$id"
        if (value == savedPosition) return
        saveAppConfig(AppConfigKeys.LAST_PLAYBACK_POSITION, value)
        savedPosition = value
    }

    private fun restoredPosition(track: FullTrackInfo): Long {
        val saved = savedPosition ?: return 0L
        val id = saved.substringAfter(':', "")
        if (id != track.id && id != track.realId) return 0L
        val position = saved.substringBefore(':').toLongOrNull() ?: return 0L
        return position.takeIf { it > 0L && (track.durationMs <= 0L || it < track.durationMs) } ?: 0L
    }

    fun stopPlayback() {
        if (isPlaying && !isPaused) savePosition(getLivePositionMs())
        cancelSleepTimer(notify = false)
        wasInterruptedBySystem = false
        hasTriggeredAutoAdvance = false
        lastPrevClickTimestamp = 0L
        playTrackJob?.cancel()
        playTrackJob = null
        isNextLoading = false
        isPrevLoading = false
        isPlayLoading = false
        progressJob?.cancel()
        audioPlayer.stop()
        releasePlaybackWakeLock()
        isPlaying = false
        isPaused = false
        trackId = null
        albumId = null
        positionMs = 0L
        durationMs = 0L
        trackTitle = ""
        artistName = ""
        resetBitrate()
        audioFormat = null
        sampleRateHz = null
        channelCount = null
        currentPlayingFilePath = null
        currentLocalMatch = null
        currentPlayingSizeBytes = null
        isCurrentTrackHQ = false
        preloadJob?.cancel()
        preloadJob = null
        preloadedAudio = null
        queueManager.clearAll()
        systemMediaControls.clear()
    }

    fun getLivePositionMs(): Long {
        if (isPlaying && !isPaused && !isSeeking) {
            val pos = audioPlayer.getCurrentPositionMs()
            if (pos > 0L) return pos
        }
        return positionMs
    }

    fun seekTo(position: Long) {
        val safePos = position.coerceAtLeast(0L)
        lastSeekTimestamp = currentTimeMillis()
        isSeeking = true
        hasTriggeredAutoAdvance = false
        try {
            io.github.audiz.dsp.AudioVisualizer.resetTrackAudibility()
        } catch (_: Throwable) {}
        try {
            audioPlayer.setLeadingSilenceSkipArmed(false)
            audioPlayer.seekTo(safePos)
            positionMs = safePos
            savePosition()
            systemMediaControls.updatePlaybackState(isPlaying, isPaused, safePos)
        } catch (t: Throwable) {
            println("PlaybackManager: Ошибка seekTo: ${t.message}")
        } finally {
            scope.launch {
                delay(700)
                if (currentTimeMillis() - lastSeekTimestamp >= 600) {
                    isSeeking = false
                }
            }
        }
    }

    fun togglePlayPause() {
        wasInterruptedBySystem = false
        if (isPlaying && !isPaused) {
            positionMs = audioPlayer.getCurrentPositionMs()
            audioPlayer.pause()
            isPaused = true
            savePosition()
            systemMediaControls.updatePlaybackState(false, true, positionMs)
        } else if (isPaused) {
            audioPlayer.resume()
            isPaused = false
            systemMediaControls.updatePlaybackState(true, false, positionMs)
            startProgressPolling()
        } else if (trackId == null) {
            if (upNextQueue.state.pending.isNotEmpty()) {
                playNextTrack(source = TrackPlaySource.PLAY)
                return
            }
            isPlayLoading = true
            val waveTracks = waveBridge?.waveTracks ?: emptyList()
            if (waveTracks.isNotEmpty()) {
                waveBridge?.playWaveTrack(waveBridge.waveCurrentIndex, TrackPlaySource.PLAY)
            } else {
                waveBridge?.resumeOrLoadWave(true, TrackPlaySource.PLAY)
            }
        } else if (waveBridge?.isWaveMode == true && upNextQueue.state.current?.inserted != true &&
            waveBridge.waveTracks.getOrNull(waveBridge.waveCurrentIndex)?.id == trackId) {
            waveBridge.playWaveTrack(waveBridge.waveCurrentIndex, TrackPlaySource.PLAY)
        } else {
            isPlayLoading = true
            playTrack(
                targetTrackId = trackId!!,
                targetTrackTitle = trackTitle,
                targetArtistName = artistName,
                targetAlbumId = albumId,
                isManualSelection = false,
                source = TrackPlaySource.PLAY,
                queueSelection = upNextQueue.state.current?.inserted == true
            )
        }
    }

    /**
     * 🎵 Установить начальный трек (для восстановления сессии при рестарте).
     * Выставляет метаданные трека в плеере в состоянии готовности к запуску.
     */
    fun setInitialTrack(initial: FullTrackInfo) {
        val track = if (restoringUpNext) upNextQueue.state.current?.track ?: initial else initial
        if (!restoringUpNext) upNextQueue.restoreOriginalTrack(initial)
        trackId = track.id
        trackTitle = track.title
        artistName = track.artists.joinToString { it.name }.ifBlank { "Unknown Artist" }
        albumId = track.albums.firstOrNull()?.id
        durationMs = track.durationMs
        positionMs = restoredPosition(track)
        coverUri = track.coverUri
        resetBitrate()
        audioFormat = formatFromFilePath(track.id)
        sampleRateHz = null
        channelCount = null
        isPlaying = false
        isPaused = false
    }

    internal fun refreshRestoredTrackMetadata(track: FullTrackInfo) {
        if (trackId != track.id) return
        upNextQueue.restoreOriginalTrack(track)
        if (track.durationMs > 0L) durationMs = track.durationMs
        if (track.title.isNotBlank()) trackTitle = track.title
        if (track.artists.isNotEmpty()) artistName = track.artists.joinToString { it.name }
        albumId = track.albums.firstOrNull()?.id ?: albumId
        coverUri = track.coverUri ?: coverUri
        onTrackMetadataChanged?.invoke(track)
        if (isPlaying || isPaused) {
            systemMediaControls.updateMetadata(trackTitle, artistName, "", durationMs, trackId, coverUri,
                isLiked = isTrackLiked?.invoke(trackId) == true)
        }
    }

    fun sanitizeKeepSpaces(input: String): String = LocalTrackResolver.sanitizeKeepSpaces(input)

    fun findTrackInfo(targetTrackId: String): FullTrackInfo? {
        upNextQueue.findTrack(targetTrackId)?.let { return it }

        // MediaSession and Compose ask for the same track repeatedly during a skip.
        // Only use the active wave slot for an exact ID; aliases keep the usual lookup order.
        val wave = waveBridge
        if (wave?.isWaveMode == true) {
            val current = wave.waveTracks.getOrNull(wave.waveCurrentIndex)
            if (current != null && current.id == targetTrackId) return current
        }

        val cleanTarget = targetTrackId.removePrefix("local:")
        val localTarget = "local:$cleanTarget"
        fun matches(track: FullTrackInfo): Boolean =
            track.id == cleanTarget || track.id == localTarget ||
                track.realId == cleanTarget || track.realId == localTarget

        return queueSource.getLoadedTracks().firstOrNull(::matches)
            ?: wave?.waveTracks?.firstOrNull(::matches)
            ?: queueSource.getSearchTracks().firstOrNull(::matches)
    }

    private data class FckCensorTrackContext(
        val title: String,
        val artist: String,
        val albumId: Long?,
        val coverUri: String?,
        val durationMs: Long,
        val alternativeQueries: List<TrackMatchQuery>
    )

    private fun resolveTrackPlaybackContext(
        trackId: String,
        rawTitle: String,
        rawArtist: String,
        rawAlbumId: Long?,
        rawCoverUri: String?,
        resolvedTrackInfo: FullTrackInfo?
    ): FckCensorTrackContext {
        val registry = repository.fckCensorRegistry
        val spoofedInfo = if (registry.isActive()) {
            resolvedTrackInfo?.let { registry.spoofFullTrackInfo(it) }
                ?: registry.synthesizeFullTrackInfo(trackId)
                ?: registry.spoofFullTrackInfo(
                    FullTrackInfo(
                        id = trackId,
                        title = rawTitle,
                        artists = if (rawArtist.isNotBlank()) listOf(io.github.audiz.models.FullArtistInfo(name = rawArtist)) else emptyList(),
                        coverUri = rawCoverUri
                    )
                )
        } else {
            resolvedTrackInfo
        }

        val displayTitle = (spoofedInfo?.title?.takeIf { it.isNotBlank() } ?: rawTitle).trim()
        val displayArtist = (spoofedInfo?.artists?.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.name } ?: rawArtist).trim()
        val displayAlbumId = rawAlbumId ?: spoofedInfo?.albums?.firstOrNull()?.id
        val displayCoverUri = rawCoverUri ?: spoofedInfo?.effectiveCoverUri
        var displayDurationMs = resolvedTrackInfo?.durationMs?.takeIf { it > 0L }
            ?: spoofedInfo?.durationMs?.takeIf { it > 0L }
            ?: 0L

        val alts = mutableListOf<TrackMatchQuery>()
        if (registry.isActive()) {
            val origMeta = registry.getOriginalMeta(trackId)
            if (origMeta != null) {
                if (displayDurationMs <= 0L && origMeta.durationMs > 0L) {
                    displayDurationMs = origMeta.durationMs
                }
                if (origMeta.title.isNotBlank() &&
                    (!origMeta.title.equals(displayTitle, ignoreCase = true) ||
                        !origMeta.artist.equals(displayArtist, ignoreCase = true))
                ) {
                    alts.add(
                        TrackMatchQuery(
                            trackId = trackId,
                            artist = origMeta.artist,
                            title = origMeta.title,
                            durationMs = displayDurationMs
                        )
                    )
                }
            }
            val rawTrimTitle = rawTitle.trim()
            val rawTrimArtist = rawArtist.trim()
            if (rawTrimTitle.isNotBlank() &&
                (!rawTrimTitle.equals(displayTitle, ignoreCase = true) ||
                    !rawTrimArtist.equals(displayArtist, ignoreCase = true))
            ) {
                alts.add(
                    TrackMatchQuery(
                        trackId = trackId,
                        artist = rawTrimArtist,
                        title = rawTrimTitle,
                        durationMs = displayDurationMs
                    )
                )
            }
        }

        return FckCensorTrackContext(
            title = displayTitle,
            artist = displayArtist,
            albumId = displayAlbumId,
            coverUri = displayCoverUri,
            durationMs = displayDurationMs,
            alternativeQueries = alts.distinctBy { "${it.artist.lowercase()}|${it.title.lowercase()}" }
        )
    }

    private fun resolveDiskForTrackWithOverride(
        trackId: String,
        artist: String,
        title: String,
        selectedQuality: String,
        durationMs: Long,
        alternativeQueries: List<TrackMatchQuery>
    ): LocalTrackResolution? {
        val override = trackSourceOverrideManager?.getOverride(trackId)
        if (override != null) {
            when (override.mode) {
                TrackSourceMode.LOCAL_FILE -> {
                    val rawPath = override.customLocalPath?.trim().orEmpty()
                    if (rawPath.isNotBlank()) {
                        val resolvedPath = io.github.audiz.resolveLocalPath(rawPath)
                        if (localFileExists(resolvedPath)) {
                            val label = override.customLocalLabel?.takeIf { it.isNotBlank() }
                                ?: resolvedPath.replace('\\', '/').substringAfterLast('/')
                            return LocalTrackResolution(
                                filePath = resolvedPath,
                                source = LocalMatchSource.CUSTOM_SOURCE,
                                matchQuality = LocalMatchQuality.EXACT,
                                score = 1.0,
                                matchedArtist = artist,
                                matchedTitle = title,
                                sourceName = label
                            )
                        }
                    }
                }
                TrackSourceMode.FCK_CENSOR,
                TrackSourceMode.YANDEX_ORIGINAL -> return null
                TrackSourceMode.AUTO -> Unit
            }
        }
        return localTrackResolver.resolveForPlayback(
            trackId = trackId,
            artist = artist,
            title = title,
            selectedQuality = selectedQuality,
            durationMs = durationMs,
            alternativeQueries = alternativeQueries
        )
    }

    fun restartCurrentTrackForSourceChange(targetTrackId: String) {
        val cleanTarget = targetTrackId.removePrefix("local:").substringBefore(":")
        LocalStreamProxy.invalidateTrackSession(cleanTarget)
        if (preloadedAudio?.trackId?.removePrefix("local:")?.substringBefore(":") == cleanTarget) {
            preloadedAudio = null
        }
        val activeId = trackId?.removePrefix("local:")?.substringBefore(":")
        if (activeId != null && activeId == cleanTarget && (isPlaying || isPaused)) {
            val resumePos = getLivePositionMs().coerceAtLeast(0L)
            val info = findTrackInfo(targetTrackId)
            val isWave = waveBridge?.isWaveMode == true
            playTrack(
                targetTrackId = trackId ?: targetTrackId,
                targetTrackTitle = trackTitle.ifBlank { info?.title ?: "" },
                targetArtistName = artistName.ifBlank { info?.artists?.joinToString(", ") { it.name } ?: "" },
                targetAlbumId = albumId ?: info?.albums?.firstOrNull()?.id,
                targetCoverUri = coverUri ?: info?.effectiveCoverUri,
                isManualSelection = false,
                isWave = isWave,
                source = TrackPlaySource.PLAY,
                startPositionMs = resumePos
            )
        } else {
            refreshUpNextPreload()
        }
    }

    /**
     * Воспроизвести трек: если файл есть на диске — играть с диска; иначе скачать по сети.
     */
    fun playTrack(
        targetTrackId: String,
        targetTrackTitle: String,
        targetArtistName: String,
        targetAlbumId: Long? = null,
        targetCoverUri: String? = null,
        isManualSelection: Boolean = true,
        isWave: Boolean = false,
        source: TrackPlaySource = TrackPlaySource.PLAY,
        crossfadeMs: Long = 0L,
        queueSelection: Boolean = false,
        startPositionMs: Long = 0L
    ) {
        val initialPosition = if (startPositionMs == 0L && !isPlaying && !isPaused &&
            !isManualSelection && source == TrackPlaySource.PLAY && targetTrackId == trackId
        ) positionMs else startPositionMs
        val resolvedTrackInfo = findTrackInfo(targetTrackId)
        val trackCtx = resolveTrackPlaybackContext(
            trackId = targetTrackId,
            rawTitle = targetTrackTitle,
            rawArtist = targetArtistName,
            rawAlbumId = targetAlbumId,
            rawCoverUri = targetCoverUri,
            resolvedTrackInfo = resolvedTrackInfo
        )
        if (isManualSelection) clearUpNextForSelection()
        restoringUpNext = false
        if (!isManualSelection && !queueSelection) {
            val info = resolvedTrackInfo ?: FullTrackInfo(id = targetTrackId, title = trackCtx.title)
            upNextQueue.normalTrackSelected(info)
        }
        if (crossfadeMs <= 0L) {
            hasTriggeredAutoAdvance = false
            transitionLead.cancel()
        }
        isFallbackDownloading = false
        wasInterruptedBySystem = false
        progressJob?.cancel()
        val effectiveCrossfade = if (crossfadeMs > 0L) {
            crossfadeMs
        } else {
            0L
        }
        lastPrevClickTimestamp = 0L
        coverUri = trackCtx.coverUri
        if (isManualSelection) {
            val currentId = trackId
            if (currentId != null && currentId != targetTrackId) {
                queueManager.recordPlayed(currentId)
                queueManager.clearForwardHistory()
            }
        }

        playTrackJob?.cancel()
        preloadJob?.cancel()
        io.github.audiz.dsp.AudioVisualizer.resetTrackAudibility()
        if (preloadedAudio?.trackId != targetTrackId) {
            preloadedAudio = null
        }
        when (source) {
            TrackPlaySource.NEXT -> {
                isNextLoading = true
                isPrevLoading = false
                isPlayLoading = false
            }
            TrackPlaySource.PREV -> {
                isPrevLoading = true
                isNextLoading = false
                isPlayLoading = false
            }
            TrackPlaySource.PLAY -> {
                isPlayLoading = true
                isNextLoading = false
                isPrevLoading = false
            }
        }

        var thisJob: Job? = null
        thisJob = scope.launch {
            val cleanArtist = trackCtx.artist
            val cleanTitle = trackCtx.title
            val musicStoragePath = localTrackResolver.getMusicStoragePath()
            val selectedQuality = getSelectedQuality()
            var isStreamingStarted = false
            try {
                val resolvedAlbumId = trackCtx.albumId
                val sanitizedArtist = sanitizeKeepSpaces(cleanArtist.ifBlank { "Unknown Artist" })
                val knownDuration = trackCtx.durationMs

                // 🔍 1. Проверяем, есть ли файл на диске (с приоритетом "Моих папок и плейлистов" и нечётким поиском)
                val preloaded = preloadedAudio
                val resolvedDisk = withContext(DispatcherIO) {
                    val resolution = preloaded?.takeIf {
                        it.trackId == targetTrackId && it.quality == selectedQuality &&
                            it.filePath != null && localFileExists(it.filePath)
                    }?.let { pre ->
                        pre.localMatch ?: LocalTrackResolution(
                            filePath = pre.filePath!!,
                            source = if (localTrackResolver.isPathInMusicStorage(pre.filePath)) {
                                LocalMatchSource.DOWNLOADED_LIBRARY
                            } else {
                                LocalMatchSource.CUSTOM_SOURCE
                            },
                            matchQuality = LocalMatchQuality.EXACT,
                            matchedArtist = cleanArtist,
                            matchedTitle = cleanTitle
                        )
                    } ?: resolveDiskForTrackWithOverride(
                        trackId = targetTrackId,
                        artist = cleanArtist,
                        title = cleanTitle,
                        selectedQuality = selectedQuality,
                        durationMs = knownDuration,
                        alternativeQueries = trackCtx.alternativeQueries
                    )
                    val size = resolution?.filePath?.let { getFileSize(it).takeIf { s -> s > 0 } }
                    resolution?.let { it to size }
                }

                // Если файл найден — играем с диска без скачивания
                if (resolvedDisk != null) {
                    val (localResolution, resolvedSize) = resolvedDisk
                    val existingFilePath = localResolution.filePath
                    if (localResolution.source == LocalMatchSource.CUSTOM_SOURCE) {
                        println(
                            "▶️ Подмена из «${localResolution.sourceName ?: "Мои папки"}» " +
                                "(${localResolution.matchQuality}, ${(localResolution.score * 100).toInt()}%): $existingFilePath"
                        )
                    } else {
                        println("▶️ Играем с диска: $existingFilePath")
                    }
                    isNextLoading = false
                    isPrevLoading = false
                    isPlayLoading = false
                    selectPlaybackTrack(targetTrackId, source)
                    albumId = resolvedAlbumId
                    trackTitle = cleanTitle
                    artistName = cleanArtist
                    currentPlayingFilePath = existingFilePath
                    currentLocalMatch = localResolution
                    currentPlayingSizeBytes = resolvedSize
                    isCurrentTrackHQ = (selectedQuality == "2") &&
                        (existingFilePath.contains("HQ", ignoreCase = true) || existingFilePath.endsWith(".flac", ignoreCase = true))
                    audioFormat = formatFromFilePath(existingFilePath)
                    val seekTarget = initialPosition.coerceAtLeast(0L)
                    pendingStartPositionMs = seekTarget
                    positionMs = seekTarget
                    durationMs = knownDuration
                    refreshBitrate()
                    inspectFile(existingFilePath)
                    sampleRateHz = null
                    channelCount = null
                    audioPlayer.setLeadingSilenceSkipArmed(skipTrackSilence && seekTarget == 0L)
                    audioPlayer.playFromFile(existingFilePath, effectiveCrossfade)
                    if (seekTarget > 0L) {
                        pendingStartPositionMs = 0L
                        try {
                            audioPlayer.seekTo(seekTarget)
                            positionMs = seekTarget
                        } catch (_: Throwable) {}
                    }
                    isPlaying = true
                    isPaused = false
                    releasePlaybackWakeLock()
                    val isLikedNow = isTrackLiked?.invoke(targetTrackId) == true
                    systemMediaControls.updateMetadata(
                        cleanTitle,
                        cleanArtist,
                        "",
                        durationMs,
                        targetTrackId,
                        coverUri,
                        isLiked = isLikedNow
                    )
                    systemMediaControls.updatePlaybackState(true, false, positionMs)
                    onTrackStarted?.invoke(targetTrackId, cleanTitle, cleanArtist, coverUri, isWave)
                    preloadedAudio = null
                    startProgressPolling()
                    queueManager.plannedNextTrack = calculateNextTrackCandidate()
                    schedulePreload()

                    // Дочитываем длительность (если неизвестна) уже после запуска звука
                    if (durationMs <= 0L) {
                        scope.launch {
                            val playerDur = audioPlayer.getDurationMs()
                            if (trackId != targetTrackId || currentPlayingFilePath != existingFilePath) return@launch
                            if (playerDur > 0L) {
                                durationMs = playerDur
                            } else {
                                try {
                                    val localInfo = withContext(DispatcherIO) {
                                        io.github.audiz.getTracksFromLocalPaths(listOf(existingFilePath)).firstOrNull()
                                    }
                                    if (trackId == targetTrackId && localInfo != null && localInfo.durationMs > 0L) {
                                        durationMs = localInfo.durationMs
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {}
                            }
                            if (trackId == targetTrackId && durationMs > 0L) {
                                refreshBitrate()
                                systemMediaControls.updateMetadata(
                                    cleanTitle,
                                    cleanArtist,
                                    "",
                                    durationMs,
                                    targetTrackId,
                                    coverUri,
                                    isLiked = isLikedNow
                                )
                            }
                        }
                    }
                    return@launch
                }

                // 2. Если трек локальный, но файла нет — не запрашиваем сеть
                if (targetTrackId.startsWith("local:")) {
                    onError("Локальный файл не найден на диске: ${targetTrackId.removePrefix("local:")}")
                    skipFailedUpNext(targetTrackId)
                    releasePlaybackWakeLock()
                    isNextLoading = false
                    isPrevLoading = false
                    isPlayLoading = false
                    return@launch
                }

                // 3. 📥 Файла нет на диске и трек сетевой
                val isPreloadedInMemory = preloaded?.trackId == targetTrackId && preloaded.quality == selectedQuality && preloaded.audioData != null

                // 🌐 Если нет готового аудио в памяти и работает локальный стриминг-прокси — запускаем воспроизведение мгновенно!
                if (!isPreloadedInMemory && LocalStreamProxy.isRunning()) {
                    selectPlaybackTrack(targetTrackId, source)
                    albumId = resolvedAlbumId
                    trackTitle = cleanTitle
                    artistName = cleanArtist
                    val seekTarget = initialPosition.coerceAtLeast(0L)
                    pendingStartPositionMs = seekTarget
                    positionMs = seekTarget
                    durationMs = knownDuration

                    audioFormat = if (selectedQuality == "2") "FLAC" else "M4A"
                    isCurrentTrackHQ = (selectedQuality == "2")
                    currentPlayingFilePath = null
                    currentLocalMatch = null
                    currentPlayingSizeBytes = null

                    val streamUrl = withContext(DispatcherIO) {
                        LocalStreamProxy.getStreamUrl(
                            trackId = targetTrackId,
                            quality = selectedQuality,
                            title = cleanTitle,
                            artist = cleanArtist
                        )
                    }
                    println("⚡ [Стриминг] Мгновенный запуск потока через LocalStreamProxy: $streamUrl")
                    sampleRateHz = null
                    channelCount = null
                    isStreamingStarted = true
                    audioPlayer.setLeadingSilenceSkipArmed(skipTrackSilence && seekTarget == 0L)
                    audioPlayer.playFromUrl(streamUrl, effectiveCrossfade)

                    isPlaying = true
                    isPaused = false
                    isNextLoading = false
                    isPrevLoading = false
                    isPlayLoading = false
                    releasePlaybackWakeLock()
                    systemMediaControls.updateMetadata(
                        cleanTitle,
                        cleanArtist,
                        "",
                        durationMs,
                        targetTrackId,
                        coverUri,
                        isLiked = isTrackLiked?.invoke(targetTrackId) == true
                    )
                    systemMediaControls.updatePlaybackState(true, false, positionMs)
                    onTrackStarted?.invoke(targetTrackId, cleanTitle, cleanArtist, coverUri, isWave)
                    startProgressPolling()
                    preloadedAudio = null
                    queueManager.plannedNextTrack = calculateNextTrackCandidate()
                    schedulePreload()
                    return@launch
                }

                val qualityFolder = if (selectedQuality == "2") "HQ" else "LQ"
                val basePath = "$musicStoragePath/$qualityFolder"

                val audioData = if (isPreloadedInMemory) {
                    println("⚡ [Предзагрузка] Используем готовое аудио из памяти для: $cleanTitle")
                    preloaded.audioData
                } else {
                    repository.downloadTrackAudio(targetTrackId, quality = selectedQuality)
                }
                preloadedAudio = null

                val rawExtension = audioData.type.substringBefore("-")
                val extension = if (rawExtension.equals("aac", ignoreCase = true)) "m4a" else rawExtension
                val fullFileName = sanitizeKeepSpaces(if (cleanArtist.isNotEmpty()) {
                    "$cleanArtist — $cleanTitle.$extension"
                } else {
                    "$cleanTitle.$extension"
                })

                selectPlaybackTrack(targetTrackId, source)
                albumId = resolvedAlbumId
                trackTitle = cleanTitle
                artistName = cleanArtist

                val seekTarget = initialPosition.coerceAtLeast(0L)
                pendingStartPositionMs = seekTarget
                positionMs = seekTarget
                durationMs = knownDuration
                currentPlayingSizeBytes = audioData.result.size.toLong()
                sources = (parseTrackHeader(audioData.result) ?: TrackBitrate()).copy(apiKbps = audioData.bitrate)
                refreshBitrate()
                audioFormat = formatFromCodec(rawExtension) ?: formatFromFilePath("track.$extension")
                isCurrentTrackHQ = (selectedQuality == "2")

                if (isRecordToDisk() && musicStoragePath.isNotBlank()) {
                    val taggedBytes = prepareTaggedAudioBytes(targetTrackId, cleanTitle, cleanArtist, extension, audioData.result)
                    saveTrackFile(basePath, cleanArtist, fullFileName, taggedBytes)
                    localTrackResolver.invalidateCache()
                    onTrackSavedToDisk?.invoke()
                    val resolvedFile = localTrackResolver.findLocalTrackFile(
                        trackId = targetTrackId,
                        artist = cleanArtist,
                        title = cleanTitle,
                        selectedQuality = selectedQuality
                    ) ?: "$basePath/$sanitizedArtist/$fullFileName"
                    currentPlayingFilePath = resolvedFile
                    currentLocalMatch = LocalTrackResolution(
                        filePath = resolvedFile,
                        source = LocalMatchSource.DOWNLOADED_LIBRARY,
                        matchQuality = LocalMatchQuality.EXACT,
                        matchedArtist = cleanArtist,
                        matchedTitle = cleanTitle
                    )
                    sampleRateHz = null
                    channelCount = null
                    audioPlayer.setLeadingSilenceSkipArmed(skipTrackSilence && seekTarget == 0L)
                    audioPlayer.playFromFile(resolvedFile, effectiveCrossfade)
                } else {
                    println("💾 Record to disk выключен: воспроизводим трек без сохранения в библиотеку")
                    currentPlayingFilePath = null
                    currentLocalMatch = null
                    sampleRateHz = null
                    channelCount = null
                    audioPlayer.setLeadingSilenceSkipArmed(skipTrackSilence && seekTarget == 0L)
                    audioPlayer.playFromBytes(audioData.result, effectiveCrossfade)
                }
                if (seekTarget > 0L) {
                    pendingStartPositionMs = 0L
                    try {
                        audioPlayer.seekTo(seekTarget)
                        positionMs = seekTarget
                    } catch (_: Throwable) {}
                }

                isPlaying = true
                isPaused = false
                isNextLoading = false
                isPrevLoading = false
                isPlayLoading = false
                releasePlaybackWakeLock()
                systemMediaControls.updateMetadata(
                    cleanTitle,
                    cleanArtist,
                    "",
                    durationMs,
                    targetTrackId,
                    coverUri,
                    isLiked = isTrackLiked?.invoke(targetTrackId) == true
                )
                systemMediaControls.updatePlaybackState(true, false, positionMs)
                onTrackStarted?.invoke(targetTrackId, cleanTitle, cleanArtist, coverUri, isWave)
                startProgressPolling()
                queueManager.plannedNextTrack = calculateNextTrackCandidate()
                schedulePreload()

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                releasePlaybackWakeLock()
                isNextLoading = false
                isPrevLoading = false
                isPlayLoading = false
                val errorMsg = e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName ?: "Неизвестная ошибка"
                io.github.audiz.util.AppLogger.e("PlaybackManager", "Ошибка воспроизведения '$cleanTitle': $errorMsg", e)
                onError("Ошибка воспроизведения: $errorMsg")
                skipFailedUpNext(targetTrackId)
            } finally {
                if (!isStreamingStarted) {
                    val currentJob = coroutineContext[Job]
                    if (currentJob == null || !currentJob.isCancelled || playTrackJob === currentJob || playTrackJob === thisJob) {
                        isNextLoading = false
                        isPrevLoading = false
                        isPlayLoading = false
                    }
                }
            }
        }
        playTrackJob = thisJob
    }

    /**
     * Fallback: принудительно скачать и воспроизвести в LQ
     */
    fun playTrackForceLQ(
        targetTrackId: String,
        targetTrackTitle: String,
        targetArtistName: String,
        source: TrackPlaySource = TrackPlaySource.PLAY
    ) {
        wasInterruptedBySystem = false
        playTrackJob?.cancel()
        when (source) {
            TrackPlaySource.NEXT -> {
                isNextLoading = true
                isPrevLoading = false
                isPlayLoading = false
            }
            TrackPlaySource.PREV -> {
                isPrevLoading = true
                isNextLoading = false
                isPlayLoading = false
            }
            TrackPlaySource.PLAY -> {
                isPlayLoading = true
                isNextLoading = false
                isPrevLoading = false
            }
        }
        var thisJob: Job? = null
        thisJob = scope.launch {
            val resolvedInfo = findTrackInfo(targetTrackId)
            val trackCtx = resolveTrackPlaybackContext(
                trackId = targetTrackId,
                rawTitle = targetTrackTitle,
                rawArtist = targetArtistName,
                rawAlbumId = albumId,
                rawCoverUri = resolvedInfo?.coverUri,
                resolvedTrackInfo = resolvedInfo
            )
            val cleanArtist = trackCtx.artist
            val cleanTitle = trackCtx.title
            val musicStoragePath = localTrackResolver.getMusicStoragePath()
            try {
                val sanitizedArtist = sanitizeKeepSpaces(cleanArtist.ifBlank { "Unknown Artist" })
                val qualityFolder = "LQ"
                val basePath = "$musicStoragePath/$qualityFolder"

                val knownDuration = trackCtx.durationMs
                val localResolution = withContext(DispatcherIO) {
                    resolveDiskForTrackWithOverride(
                        trackId = targetTrackId,
                        artist = cleanArtist,
                        title = cleanTitle,
                        selectedQuality = "1",
                        durationMs = knownDuration,
                        alternativeQueries = trackCtx.alternativeQueries
                    )
                }

                if (localResolution != null) {
                    val existingFilePath = localResolution.filePath
                    println("▶️ Играем LQ с диска: $existingFilePath")
                    isNextLoading = false
                    isPrevLoading = false
                    isPlayLoading = false
                    selectPlaybackTrack(targetTrackId, source)
                    trackTitle = cleanTitle
                    artistName = cleanArtist
                    currentPlayingFilePath = existingFilePath
                    currentLocalMatch = localResolution
                    positionMs = 0L
                    durationMs = knownDuration
                    isCurrentTrackHQ = false
                    audioFormat = formatFromFilePath(existingFilePath)
                    currentPlayingSizeBytes = withContext(DispatcherIO) { getFileSize(existingFilePath).takeIf { it > 0 } }
                    refreshBitrate()
                    inspectFile(existingFilePath)
                    sampleRateHz = null
                    channelCount = null
                    audioPlayer.setLeadingSilenceSkipArmed(skipTrackSilence)
                    audioPlayer.playFromFile(existingFilePath)
                    isPlaying = true
                    isPaused = false
                    releasePlaybackWakeLock()
                    startProgressPolling()
                    queueManager.plannedNextTrack = calculateNextTrackCandidate()
                    schedulePreload()
                    return@launch
                }

                if (LocalStreamProxy.isRunning()) {
                    selectPlaybackTrack(targetTrackId, source)
                    trackTitle = cleanTitle
                    artistName = cleanArtist
                    positionMs = 0L
                    durationMs = knownDuration

                    audioFormat = "M4A"
                    sampleRateHz = null
                    channelCount = null
                    isCurrentTrackHQ = false
                    currentPlayingFilePath = null
                    currentLocalMatch = null
                    currentPlayingSizeBytes = null

                    val streamUrl = LocalStreamProxy.getStreamUrl(
                        trackId = targetTrackId,
                        quality = "1",
                        title = cleanTitle,
                        artist = cleanArtist
                    )
                    println("⚡ [Стриминг LQ] Запуск потока через LocalStreamProxy: $streamUrl")
                    audioPlayer.setLeadingSilenceSkipArmed(skipTrackSilence)
                    audioPlayer.playFromUrl(streamUrl)

                    val resolvedCoverUri = findTrackInfo(targetTrackId)?.coverUri
                    coverUri = resolvedCoverUri
                    val isWave = waveBridge?.isWaveMode == true

                    isPlaying = true
                    isPaused = false
                    isNextLoading = false
                    isPrevLoading = false
                    isPlayLoading = false
                    releasePlaybackWakeLock()
                    systemMediaControls.updateMetadata(
                        cleanTitle,
                        cleanArtist,
                        "",
                        durationMs,
                        targetTrackId,
                        resolvedCoverUri,
                        isLiked = isTrackLiked?.invoke(targetTrackId) == true
                    )
                    systemMediaControls.updatePlaybackState(true, false, 0L)
                    onTrackStarted?.invoke(targetTrackId, cleanTitle, cleanArtist, resolvedCoverUri, isWave)
                    startProgressPolling()
                    preloadedAudio = null
                    queueManager.plannedNextTrack = calculateNextTrackCandidate()
                    schedulePreload()
                    return@launch
                }

                println("📥 Скачиваем LQ трек...")
                val audioData = repository.downloadTrackAudio(targetTrackId, quality = "1")
                val rawExtension = audioData.type.substringBefore("-")
                val extension = if (rawExtension.equals("aac", ignoreCase = true)) "m4a" else rawExtension
                val fullFileName = sanitizeKeepSpaces(if (cleanArtist.isNotEmpty()) {
                    "$cleanArtist — $cleanTitle.$extension"
                } else {
                    "$cleanTitle.$extension"
                })

                selectPlaybackTrack(targetTrackId, source)
                trackTitle = cleanTitle
                artistName = cleanArtist

                positionMs = 0L
                durationMs = knownDuration
                currentPlayingSizeBytes = audioData.result.size.toLong()
                sources = (parseTrackHeader(audioData.result) ?: TrackBitrate()).copy(apiKbps = audioData.bitrate)
                refreshBitrate()
                audioFormat = formatFromCodec(rawExtension) ?: formatFromFilePath("track.$extension")
                isCurrentTrackHQ = false

                if (isRecordToDisk() && musicStoragePath.isNotBlank()) {
                    val taggedBytes = prepareTaggedAudioBytes(targetTrackId, cleanTitle, cleanArtist, extension, audioData.result)
                    saveTrackFile(basePath, cleanArtist, fullFileName, taggedBytes)
                    onTrackSavedToDisk?.invoke()
                    val resolvedFile = localTrackResolver.findLocalTrackFile(
                        trackId = targetTrackId,
                        artist = cleanArtist,
                        title = cleanTitle,
                        selectedQuality = "1"
                    ) ?: "$basePath/$sanitizedArtist/$fullFileName"
                    currentPlayingFilePath = resolvedFile
                    currentLocalMatch = LocalTrackResolution(
                        filePath = resolvedFile,
                        source = LocalMatchSource.DOWNLOADED_LIBRARY,
                        matchQuality = LocalMatchQuality.EXACT,
                        matchedArtist = cleanArtist,
                        matchedTitle = cleanTitle
                    )
                    sampleRateHz = null
                    channelCount = null
                    audioPlayer.setLeadingSilenceSkipArmed(skipTrackSilence)
                    audioPlayer.playFromFile(resolvedFile)
                } else {
                    currentPlayingFilePath = null
                    currentLocalMatch = null
                    sampleRateHz = null
                    channelCount = null
                    audioPlayer.setLeadingSilenceSkipArmed(skipTrackSilence)
                    audioPlayer.playFromBytes(audioData.result)
                }

                isPlaying = true
                isPaused = false
                isNextLoading = false
                isPrevLoading = false
                isPlayLoading = false
                releasePlaybackWakeLock()
                startProgressPolling()
                queueManager.plannedNextTrack = calculateNextTrackCandidate()
                schedulePreload()

            } catch (e: Exception) {
                releasePlaybackWakeLock()
                isNextLoading = false
                isPrevLoading = false
                isPlayLoading = false
                io.github.audiz.util.AppLogger.e("PlaybackManager", "Ошибка LQ fallback: ${e.message}", e)
                onError("Ошибка LQ fallback: ${e.message}")
            } finally {
                val currentJob = coroutineContext[Job]
                if (currentJob == null || !currentJob.isCancelled || playTrackJob === currentJob || playTrackJob === thisJob) {
                    isNextLoading = false
                    isPrevLoading = false
                    isPlayLoading = false
                }
            }
        }
        playTrackJob = thisJob
    }

    private fun startProgressPolling() {
        savePosition()
        progressJob?.cancel()
        trackStartSystemTime = currentTimeMillis()
        progressJob = scope.launch {
            var lastSavedPosition = positionMs
            var hasStartedPlaying = false
            var checksWithoutPlaying = 0

            while (true) {
                delay(250)
                val isAudioPlaying = audioPlayer.isPlaying()

                if (isAudioPlaying) {
                    hasStartedPlaying = true
                    checksWithoutPlaying = 0
                    val pendingSeek = pendingStartPositionMs
                    if (pendingSeek > 0L) {
                        pendingStartPositionMs = 0L
                        try {
                            audioPlayer.seekTo(pendingSeek)
                            positionMs = pendingSeek
                        } catch (_: Throwable) {}
                    } else if (!isSeeking) {
                        positionMs = audioPlayer.getCurrentPositionMs()
                    }
                    if (kotlin.math.abs(positionMs - lastSavedPosition) >= 5_000L) {
                        savePosition()
                        lastSavedPosition = positionMs
                    }
                    if (positionMs > 0L) transitionLead.onAudioAdvancing()
                    val audioDur = audioPlayer.getDurationMs()
                    val durationChanged = audioDur > 0 && durationMs != audioDur
                    if (durationChanged) {
                        durationMs = audioDur
                        trackId?.let { id ->
                            findTrackInfo(id)?.copy(durationMs = audioDur)?.let { onTrackMetadataChanged?.invoke(it) }
                        }
                        systemMediaControls.updateMetadata(
                            title = trackTitle,
                            artist = artistName,
                            album = "",
                            durationMs = durationMs,
                            trackId = trackId,
                            coverUri = coverUri,
                            isLiked = isTrackLiked?.invoke(trackId) == true
                        )
                    }

                    systemMediaControls.updatePlaybackState(true, false, positionMs)

                    val totalDur = if (durationMs > 0) durationMs else audioDur
                    val playedSinceStartMs = currentTimeMillis() - trackStartSystemTime

                    // Сбрасываем флаг автоперехода только когда новый трек уверенно заиграл (> 2.5 сек)
                    if (hasTriggeredAutoAdvance && playedSinceStartMs > 1500L && (positionMs > 2500L || (totalDur in 1..5000L && positionMs > totalDur / 2))) {
                        hasTriggeredAutoAdvance = false
                    }

                    if (durationChanged) refreshBitrate()

                    // 📻 Радио-стык / Кроссфейд: автопереход к следующему треку заранее
                    val crossfadeMs = crossfadeSeconds * 1000L
                    val maxAllowedCrossfade = (totalDur * 0.35f).toLong()
                    val effectiveCrossfadeMs = if (crossfadeMs > 0L) minOf(crossfadeMs, maxAllowedCrossfade) else 0L
                    val isNextLocal = isNextTrackLocal()
                    val isNextPreloaded = isNextTrackPreloaded()

                    val leadHeadroomMs = transitionLead.leadMs(
                        hasCrossfade = crossfadeMs > 0L,
                        isNextLocal = isNextLocal,
                        isNextPreloaded = isNextPreloaded
                    )
                    val triggerThresholdMs = if (crossfadeMs > 0L) {
                        (effectiveCrossfadeMs + leadHeadroomMs).coerceAtMost(maxAllowedCrossfade + leadHeadroomMs).coerceAtMost((totalDur * 0.45f).toLong())
                    } else {
                        leadHeadroomMs
                    }
                    audioPlayer.updateNearEndThreshold(triggerThresholdMs, totalDur)

                    // Обнаружение тишины в хвосте трека (при включённой настройке пропуска тишины)
                    val isSilenceAtTail = skipTrackSilence && io.github.audiz.dsp.AudioVisualizer.isSilenceDetectedInTail(positionMs, totalDur)
                    val isNearTrackEnd = if (crossfadeMs > 0L) {
                        positionMs >= (totalDur - triggerThresholdMs)
                    } else {
                        false
                    }

                    if (!hasTriggeredAutoAdvance && !isSeeking && totalDur > 6000L && playedSinceStartMs > 3000L && (isNearTrackEnd || isSilenceAtTail) && !isPlaylistFinishedForAutoAdvance(trackId)) {
                        hasTriggeredAutoAdvance = true
                        val transitionCrossfadeMs = if (isSilenceAtTail && !isNearTrackEnd) 0L else effectiveCrossfadeMs
                        if (transitionCrossfadeMs > 0L) {
                            transitionLead.onTransitionRequested(isNextLocal, isNextPreloaded)
                        }
                        println("PlaybackManager: 📻 Автопереключение на следующий трек (кроссфейд: ${transitionCrossfadeMs}мс, позиция: $positionMs / $totalDur мс, тишина: $isSilenceAtTail)")
                        advanceAfterTrackEnd(crossfadeMs = transitionCrossfadeMs)
                    }
                } else if (!isPaused && isPlaying) {
                    if (isSeeking) {
                        continue
                    }
                    if (!hasStartedPlaying) {
                        checksWithoutPlaying++
                        if (checksWithoutPlaying < 48) { // 12 секунд на сетевой запуск и буферизацию
                            continue
                        }
                        println("PlaybackManager: Трек не запустился за 12 секунд -> ошибка запуска")
                        handleTrackFinished(isNaturalCompletion = false)
                        break
                    }

                    // Трек уже играл, но временно не играет (буферизация, системная пауза или естественный конец)
                    val currentPos = audioPlayer.getCurrentPositionMs()
                    val totalDur = if (durationMs > 0) durationMs else audioPlayer.getDurationMs()
                    val nearEndThreshold = if (crossfadeSeconds > 0) ((crossfadeSeconds * 1000L) + 3000L).coerceAtMost((totalDur * 0.45f).toLong()) else 3500L
                    val isNearEnd = totalDur > 0 && (currentPos >= (totalDur - nearEndThreshold) || (totalDur > 10000L && currentPos >= totalDur * 0.95f))

                    val timeSinceStart = currentTimeMillis() - trackStartSystemTime
                    if (isNearEnd && timeSinceStart > 3000L) {
                        println("PlaybackManager: Трек завершился около конца ($currentPos / $totalDur мс)")
                        if (!hasTriggeredAutoAdvance) {
                            handleTrackFinished(isNaturalCompletion = true)
                        }
                        break
                    }

                    checksWithoutPlaying++
                    if (checksWithoutPlaying < 12) { // даем 3 секунды на буферизацию
                        continue
                    }

                    // Если через 3 секунды плеер все еще не играет и пауза не была нажата пользователем:
                    // Синхронизируем стейт с реальным состоянием аудиоустройства (звонок, отключение BT)
                    if (!audioPlayer.isPlaying()) {
                        println("PlaybackManager: Воспроизведение остановлено в середине трека -> синхронизируем паузу")
                        positionMs = currentPos
                        isPaused = true
                        savePosition()
                        systemMediaControls.updatePlaybackState(isPlaying = false, isPaused = true, positionMs)
                        break
                    }
                }
            }
        }
    }

    private var isFallbackDownloading = false

    private suspend fun handlePlaybackError(errorMsg: String) {
        println("PlaybackManager: ⚠️ Ошибка воспроизведения: $errorMsg (trackId=$trackId, currentPlayingFilePath=$currentPlayingFilePath)")
        val currentId = trackId
        val currentTitle = trackTitle
        val currentArtist = artistName

        if (currentId != null && !currentId.startsWith("local:") && currentPlayingFilePath == null && !isFallbackDownloading) {
            println("PlaybackManager: 🔄 Потоковое воспроизведение не удалось. Переключаемся на прямое скачивание для трека $currentTitle ($currentId)...")
            isFallbackDownloading = true
            try {
                val selectedQuality = getSelectedQuality()
                val audioData = repository.downloadTrackAudio(currentId, quality = selectedQuality)

                if (trackId != currentId) {
                    println("PlaybackManager: Трек сменился во время фоллбэк-скачивания ($currentId -> $trackId), отменяем воспроизведение")
                    return
                }

                val cleanTitle = currentTitle.trim()
                val cleanArtist = currentArtist.trim()
                val rawExtension = audioData.type.substringBefore("-")
                val extension = if (rawExtension.equals("aac", ignoreCase = true)) "m4a" else rawExtension
                val fullFileName = sanitizeKeepSpaces(if (cleanArtist.isNotEmpty()) {
                    "$cleanArtist — $cleanTitle.$extension"
                } else {
                    "$cleanTitle.$extension"
                })
                val qualityFolder = if (selectedQuality == "2") "HQ" else "LQ"
                val basePath = "${localTrackResolver.getMusicStoragePath()}/$qualityFolder"
                val sanitizedArtist = sanitizeKeepSpaces(cleanArtist.ifBlank { "Unknown Artist" })

                val knownDuration = findTrackInfo(currentId)?.durationMs?.takeIf { it > 0 } ?: 0L

                positionMs = 0L
                durationMs = knownDuration
                resetBitrate()
                currentPlayingSizeBytes = audioData.result.size.toLong()
                sources = (parseTrackHeader(audioData.result) ?: TrackBitrate()).copy(apiKbps = audioData.bitrate)
                refreshBitrate()
                audioFormat = formatFromCodec(rawExtension) ?: formatFromFilePath("track.$extension")
                isCurrentTrackHQ = (selectedQuality == "2")

                if (isRecordToDisk()) {
                    val taggedBytes = prepareTaggedAudioBytes(currentId, cleanTitle, cleanArtist, extension, audioData.result)
                    saveTrackFile(basePath, cleanArtist, fullFileName, taggedBytes)
                    onTrackSavedToDisk?.invoke()
                    val filePath = "$basePath/$sanitizedArtist/$fullFileName"
                    currentPlayingFilePath = filePath
                    currentLocalMatch = LocalTrackResolution(
                        filePath = filePath,
                        source = LocalMatchSource.DOWNLOADED_LIBRARY,
                        matchQuality = LocalMatchQuality.EXACT,
                        matchedArtist = cleanArtist,
                        matchedTitle = cleanTitle
                    )
                    sampleRateHz = null
                    channelCount = null
                    audioPlayer.setLeadingSilenceSkipArmed(skipTrackSilence)
                    audioPlayer.playFromFile(filePath, 0L)
                } else {
                    currentPlayingFilePath = null
                    currentLocalMatch = null
                    sampleRateHz = null
                    channelCount = null
                    audioPlayer.setLeadingSilenceSkipArmed(skipTrackSilence)
                    audioPlayer.playFromBytes(audioData.result, 0L)
                }

                isPlaying = true
                isPaused = false
                isNextLoading = false
                isPrevLoading = false
                isPlayLoading = false
                releasePlaybackWakeLock()
                systemMediaControls.updateMetadata(
                    cleanTitle,
                    cleanArtist,
                    "",
                    durationMs,
                    currentId,
                    coverUri,
                    isLiked = isTrackLiked?.invoke(currentId) == true
                )
                systemMediaControls.updatePlaybackState(true, false, 0L)
                startProgressPolling()
                queueManager.plannedNextTrack = calculateNextTrackCandidate()
                schedulePreload()
                return
            } catch (e: Exception) {
                println("PlaybackManager: ❌ Прямое скачивание после ошибки стриминга завершилось ошибкой: ${e.message}")
            } finally {
                isFallbackDownloading = false
            }
        }

        isNextLoading = false
        isPrevLoading = false
        isPlayLoading = false
        isPlaying = false
        isPaused = false
        releasePlaybackWakeLock()
        val fullError = "Ошибка воспроизведения: $errorMsg"
        io.github.audiz.util.AppLogger.e("PlaybackManager", fullError)
        onError(fullError)
        trackId?.let { skipFailedUpNext(it) }
    }

    fun handleTrackFinished(isNaturalCompletion: Boolean = false) {
        scope.launch {
            if (!isPlaying && !isNaturalCompletion) return@launch
            if (isSeeking) return@launch

            val wasAutoTriggered = hasTriggeredAutoAdvance
            hasTriggeredAutoAdvance = true
            acquirePlaybackWakeLock()

            progressJob?.cancel()
            if (isNaturalCompletion) savePosition(0L)
            val prevId = trackId
            val prevTitle = trackTitle
            val prevArtist = artistName
            isPlaying = false
            trackId = null
            positionMs = durationMs

            if (prevId != null) {
                if (isNaturalCompletion) {
                    if (LocalStreamProxy.isRunning()) {
                        LocalStreamProxy.onTrackCompleted(prevId, if (isCurrentTrackHQ) "2" else "1")
                    }
                    val naturalCrossfadeMs = if (wasAutoTriggered) {
                        (crossfadeSeconds * 1000L).takeIf { it > 0L } ?: 0L
                    } else {
                        0L // Если трек физически уже завершился (EOF) до автоперехода — играем следующий сразу на 100% громкости
                    }
                    advanceAfterTrackEnd(prevId, naturalCrossfadeMs)
                } else {
                    if (upNextQueue.state.current?.inserted == true) {
                        onError("Не удалось воспроизвести трек очереди: $prevTitle")
                        skipFailedUpNext(prevId)
                        return@launch
                    }
                    println("⚠️ Трек упал или не смог запуститься.")
                    if (prevId.startsWith("local:")) {
                        onError("Ошибка: не удалось воспроизвести локальный файл.")
                        playNextTrack(prevId, source = TrackPlaySource.PLAY, crossfadeMs = 0L)
                    } else if (isCurrentTrackHQ) {
                        println("♻️ Fallback: Пытаемся скачать и воспроизвести LQ версию...")
                        isCurrentTrackHQ = false
                        playTrackForceLQ(prevId, prevTitle, prevArtist, source = TrackPlaySource.PLAY)
                    } else {
                        onError("Ошибка: не удалось воспроизвести трек даже в LQ.")
                        advanceAfterTrackEnd(prevId, 0L, finished = false)
                    }
                }
            }
        }
    }

    internal fun isPlaylistFinishedForAutoAdvance(activeId: String?): Boolean {
        if (!remoteSleepTimer && sleepTimerState.isActive && sleepTimerState.waitingForTrackEnd) return true
        if (waveBridge?.isWaveMode == true || hasUpNextTransition) return false
        if (queueManager.repeatMode != RepeatMode3.OFF) return false
        val loaded = queueSource.getLoadedTracks()
        if (loaded.isEmpty()) return false
        return if (isShuffleEnabled) {
            !queueManager.hasUnplayedInShuffleCycle(activeId, loaded, isTrackDislikedInfo = ::isDislikedTrack)
        } else {
            val idx = if (activeId != null) loaded.indexOfFirst { PlaybackQueueManager.isSameTrack(it, activeId) } else -1
            idx != -1 && ((idx + 1) until loaded.size).none { !isDislikedTrack(loaded[it]) }
        }
    }

    private fun stopAtPlaylistEnd(fallbackTrackId: String?) {
        progressJob?.cancel()
        audioPlayer.stop()
        releasePlaybackWakeLock()
        if (trackId == null && fallbackTrackId != null) {
            trackId = fallbackTrackId
        }
        isPlaying = false
        isPaused = false
        positionMs = 0L
        hasTriggeredAutoAdvance = false
        resetLoadingFlags()
        systemMediaControls.updatePlaybackState(false, false, 0L)
    }

    /**
     * Переход к следующему треку в очереди
     */
    fun playNextTrack(
        currentId: String? = trackId,
        source: TrackPlaySource = TrackPlaySource.NEXT,
        crossfadeMs: Long = 0L,
        isAutoAdvance: Boolean = false
    ) {
        lastPrevClickTimestamp = 0L
        if (source == TrackPlaySource.NEXT) {
            isNextLoading = true
            isPrevLoading = false
            isPlayLoading = false
        }
        val resumeAnchor = upNextQueue.state.let {
            it.anchorId.takeIf { _ -> it.suspended && it.pending.isEmpty() && it.forward.isEmpty() }
        }
        val currentInfo = (currentId ?: trackId)?.let { findTrackInfo(it) }
        val queued = upNextQueue.next(currentInfo, resume = {
            queueManager.plannedNextTrack = null
            calculateResumeTrack(currentId ?: trackId)
        }, shuffleCycle = { queueManager.playedInCycleTrackIds }, past = historyBeforeUpNext())
        if (queued != null) {
            playUpNextTrack(queued, source, crossfadeMs)
            return
        }
        if (waveBridge?.isWaveMode == true) {
            waveBridge.playNextWaveTrack(crossfadeMs)
            return
        }

        val activeId = resumeAnchor ?: currentId ?: trackId
        val loadedTracks = queueSource.getLoadedTracks()
        val searchTracks = queueSource.getSearchTracks()

        // 1. История перемотки вперед
        val fromForward = if (!upNextQueue.state.started) {
            queueManager.popNextFromForwardHistory(activeId, loadedTracks, searchTracks, isTrackDislikedInfo = ::isDislikedTrack)
        } else null
        if (fromForward != null) {
            playTrack(
                targetTrackId = fromForward.id,
                targetTrackTitle = fromForward.title,
                targetArtistName = fromForward.artists.joinToString { it.name },
                targetAlbumId = fromForward.albums.firstOrNull()?.id,
                isManualSelection = false,
                source = source,
                crossfadeMs = crossfadeMs
            )
            return
        }

        if (activeId != null && !upNextQueue.state.started) {
            queueManager.recordPlayed(activeId)
        }

        // 2. Текущий плейлист (loadedTracks)
        if (loadedTracks.isNotEmpty()) {
            if (isShuffleEnabled) {
                if (isAutoAdvance && queueManager.repeatMode == RepeatMode3.OFF &&
                    !queueManager.hasUnplayedInShuffleCycle(activeId, loadedTracks, isTrackDislikedInfo = ::isDislikedTrack)
                ) {
                    stopAtPlaylistEnd(activeId)
                    return
                }
                val nextTrack = queueManager.getNextFromList(activeId, loadedTracks, isTrackDislikedInfo = ::isDislikedTrack)
                if (nextTrack != null) {
                    playTrack(
                        targetTrackId = nextTrack.id,
                        targetTrackTitle = nextTrack.title,
                        targetArtistName = nextTrack.artists.joinToString { it.name },
                        targetAlbumId = nextTrack.albums.firstOrNull()?.id,
                        isManualSelection = false,
                        source = source,
                        crossfadeMs = crossfadeMs
                    )
                    return
                } else {
                    stopAtPlaylistEnd(activeId)
                    return
                }
            } else {
                val currentIndex = if (activeId != null) loadedTracks.indexOfFirst { PlaybackQueueManager.isSameTrack(it, activeId) } else -1
                val nextSequential = if (currentIndex != -1) {
                    ((currentIndex + 1) until loadedTracks.size)
                        .asSequence()
                        .map { loadedTracks[it] }
                        .firstOrNull { !isDislikedTrack(it) }
                } else null

                if (nextSequential != null) {
                    playTrack(
                        targetTrackId = nextSequential.id,
                        targetTrackTitle = nextSequential.title,
                        targetArtistName = nextSequential.artists.joinToString { it.name },
                        targetAlbumId = nextSequential.albums.firstOrNull()?.id,
                        isManualSelection = false,
                        source = source,
                        crossfadeMs = crossfadeMs
                    )
                    return
                } else if (currentIndex != -1) {
                    if (source == TrackPlaySource.NEXT) isNextLoading = true
                    scope.launch {
                        try {
                            val loaded = queueSource.loadMoreTracks()
                            val updatedTracks = queueSource.getLoadedTracks()
                            if (loaded) {
                                val nextAfterLoad = ((currentIndex + 1) until updatedTracks.size)
                                    .asSequence()
                                    .map { updatedTracks[it] }
                                    .firstOrNull { !isDislikedTrack(it) }
                                if (nextAfterLoad != null) {
                                    playTrack(
                                        targetTrackId = nextAfterLoad.id,
                                        targetTrackTitle = nextAfterLoad.title,
                                        targetArtistName = nextAfterLoad.artists.joinToString { it.name },
                                        targetAlbumId = nextAfterLoad.albums.firstOrNull()?.id,
                                        isManualSelection = false,
                                        source = source,
                                        crossfadeMs = crossfadeMs
                                    )
                                    return@launch
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            println("PlaybackManager: Ошибка догрузки следующей страницы: ${e.message}")
                            if (source == TrackPlaySource.NEXT) isNextLoading = false
                        }
                        if (isAutoAdvance && queueManager.repeatMode == RepeatMode3.OFF) {
                            stopAtPlaylistEnd(activeId)
                            return@launch
                        }
                        val finalTracks = queueSource.getLoadedTracks()
                        val firstAllowed = finalTracks.firstOrNull { !isDislikedTrack(it) }
                        if (firstAllowed != null) {
                            playTrack(
                                targetTrackId = firstAllowed.id,
                                targetTrackTitle = firstAllowed.title,
                                targetArtistName = firstAllowed.artists.joinToString { it.name },
                                targetAlbumId = firstAllowed.albums.firstOrNull()?.id,
                                isManualSelection = false,
                                source = source,
                                crossfadeMs = crossfadeMs
                            )
                        } else {
                            stopAtPlaylistEnd(activeId)
                        }
                    }
                    return
                } else {
                    val firstAllowed = loadedTracks.firstOrNull { !isDislikedTrack(it) }
                    if (firstAllowed != null) {
                        playTrack(
                            targetTrackId = firstAllowed.id,
                            targetTrackTitle = firstAllowed.title,
                            targetArtistName = firstAllowed.artists.joinToString { it.name },
                            targetAlbumId = firstAllowed.albums.firstOrNull()?.id,
                            isManualSelection = false,
                            source = source,
                            crossfadeMs = crossfadeMs
                        )
                        return
                    }
                }
            }
        }

        // 3. Результаты поиска
        if (searchTracks.isNotEmpty()) {
            val nextTrack = queueManager.getNextFromList(activeId, searchTracks, isTrackDislikedInfo = ::isDislikedTrack)
            if (nextTrack != null) {
                playTrack(
                    targetTrackId = nextTrack.id,
                    targetTrackTitle = nextTrack.title,
                    targetArtistName = nextTrack.artists.joinToString { it.name },
                    targetAlbumId = null,
                    isManualSelection = false,
                    source = source,
                    crossfadeMs = crossfadeMs
                )
                return
            }
        }

        // 4. Волна
        val waveTracks = waveBridge?.waveTracks ?: emptyList()
        if (activeId == null && waveTracks.isNotEmpty()) {
            waveBridge?.playNextWaveTrack()
        } else {
            isNextLoading = false
        }
    }

    /**
     * Переход к предыдущему треку в очереди (или перезапуск текущего, если прошло > 5 сек и [allowRestartCurrent] == true)
     */
    fun playPrevTrack(
        currentId: String? = trackId,
        source: TrackPlaySource = TrackPlaySource.PREV,
        allowRestartCurrent: Boolean = true
    ) {
        try {
            val now = currentTimeMillis()
            val currentPos = if (positionMs > 0L) positionMs else audioPlayer.getCurrentPositionMs()
            val timeSinceLastPrev = now - lastPrevClickTimestamp

            // 🔄 Если трек уже играет больше 5 секунд и это НЕ быстрый повторный клик (прошло > 2 сек):
            // перематываем текущий трек на начало и запускаем воспроизведение (для свайпа обложки пропускаем)
            if (allowRestartCurrent && trackId != null && currentPos > PREV_RESTART_THRESHOLD_MS && timeSinceLastPrev > PREV_DOUBLE_CLICK_WINDOW_MS) {
                println("PlaybackManager: ⏮ Трек играет $currentPos мс (> 5 сек) -> перезапуск с начала")
                lastPrevClickTimestamp = now
                seekTo(0L)
                if (isPaused) {
                    audioPlayer.resume()
                    isPaused = false
                    systemMediaControls.updatePlaybackState(isPlaying = true, isPaused = false, 0L)
                    startProgressPolling()
                } else if (!isPlaying) {
                    togglePlayPause()
                }
                return
            }

            // Если сработал переход к предыдущему треку — сбрасываем таймер быстрого клика
            lastPrevClickTimestamp = 0L

            if (source == TrackPlaySource.PREV) {
                isPrevLoading = true
                isNextLoading = false
                isPlayLoading = false
            }
            val queuedPrevious = upNextQueue.previous()
            if (queuedPrevious != null) {
                playUpNextTrack(queuedPrevious, source)
                return
            }
            if (upNextQueue.state.started) {
                isPrevLoading = false
                return
            }
            if (waveBridge?.isWaveMode == true) {
                waveBridge.playPrevWaveTrack(allowRestart = allowRestartCurrent)
                return
            }

            val activeId = currentId ?: trackId
            val loadedTracks = queueSource.getLoadedTracks()
            val searchTracks = queueSource.getSearchTracks()

            // 1. Реальная история прослушивания используется только в режиме Shuffle (в обычном режиме шаг назад идёт строго по списку)
            val prevFromHistory = if (isShuffleEnabled) {
                queueManager.popPrevFromPlaybackHistory(activeId, loadedTracks, searchTracks, isTrackDislikedInfo = ::isDislikedTrack)
            } else null
            if (prevFromHistory != null) {
                playTrack(
                    targetTrackId = prevFromHistory.id,
                    targetTrackTitle = prevFromHistory.title,
                    targetArtistName = prevFromHistory.artists.joinToString { it.name },
                    targetAlbumId = prevFromHistory.albums.firstOrNull()?.id,
                    isManualSelection = false,
                    source = source
                )
                return
            }

            // 2. Текущий плейлист (loadedTracks)
            if (loadedTracks.isNotEmpty()) {
                if (activeId != null) queueManager.recordForward(activeId)
                val prevTrack = queueManager.getPrevFromList(activeId, loadedTracks, isTrackDislikedInfo = ::isDislikedTrack)
                if (prevTrack != null) {
                    playTrack(
                        targetTrackId = prevTrack.id,
                        targetTrackTitle = prevTrack.title,
                        targetArtistName = prevTrack.artists.joinToString { it.name },
                        targetAlbumId = prevTrack.albums.firstOrNull()?.id,
                        isManualSelection = false,
                        source = source
                    )
                    return
                }
            }

            // 3. Результаты поиска
            if (searchTracks.isNotEmpty()) {
                if (activeId != null) queueManager.recordForward(activeId)
                val prevTrack = queueManager.getPrevFromList(activeId, searchTracks, isTrackDislikedInfo = ::isDislikedTrack)
                if (prevTrack != null) {
                    playTrack(
                        targetTrackId = prevTrack.id,
                        targetTrackTitle = prevTrack.title,
                        targetArtistName = prevTrack.artists.joinToString { it.name },
                        targetAlbumId = null,
                        isManualSelection = false,
                        source = source
                    )
                    return
                }
            }

            val waveTracks = waveBridge?.waveTracks ?: emptyList()
            if (activeId == null && waveTracks.isNotEmpty()) {
                waveBridge?.playPrevWaveTrack(allowRestart = allowRestartCurrent)
            } else {
                isPrevLoading = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            io.github.audiz.util.AppLogger.e("PlaybackManager", "Ошибка playPrevTrack: ${t.message}", t)
            isPrevLoading = false
        }
    }

    /**
     * ⏭ Вычислить кандидата на следующий трек в очереди с учетом приоритетов:
     * 1. Моя Волна (getNextWaveTrack)
     * 2. История перемотки вперед (forwardHistory)
     * 3. Текущий список треков (loadedTracks) со случайным (Shuffle) или последовательным порядком
     * 4. Результаты поиска (searchTracks)
     */
    fun calculateNextTrackCandidate(): FullTrackInfo? {
        upNextQueue.peek()?.let { return it }
        val candidate = calculateBaseNextTrackCandidate(if (upNextQueue.state.suspended) upNextQueue.state.anchorId else trackId)
        if (upNextQueue.state.current?.inserted != true) {
            upNextQueue.captureShuffleCycle(queueManager.playedInCycleTrackIds)
        }
        return candidate
    }

    private fun calculateBaseNextTrackCandidate(activeId: String?): FullTrackInfo? {
        return queueManager.calculateNextCandidate(
            activeId = activeId,
            isWaveMode = waveBridge?.isWaveMode == true,
            nextWaveTrack = waveBridge?.getNextWaveTrackCandidate(),
            loadedTracks = queueSource.getLoadedTracks(),
            searchTracks = queueSource.getSearchTracks(),
            isTrackDislikedInfo = ::isDislikedTrack
        )
    }

    /** Следующий трек запустится без сети: файл на диске или аудио уже в памяти. */
    private fun isNextTrackLocal(): Boolean {
        val next = queueManager.plannedNextTrack
        val preloaded = preloadedAudio?.takeIf { it.trackId == next?.id }
        return preloaded?.filePath != null || preloaded?.audioData != null ||
            next?.id?.startsWith("local:") == true ||
            (currentPlayingFilePath != null && next?.let {
                val nextCtx = resolveTrackPlaybackContext(
                    trackId = it.id,
                    rawTitle = it.title,
                    rawArtist = it.artists.joinToString(", ") { a -> a.name },
                    rawAlbumId = it.albums.firstOrNull()?.id,
                    rawCoverUri = it.effectiveCoverUri,
                    resolvedTrackInfo = it
                )
                resolveDiskForTrackWithOverride(
                    trackId = it.id,
                    artist = nextCtx.artist,
                    title = nextCtx.title,
                    selectedQuality = getSelectedQuality(),
                    durationMs = nextCtx.durationMs,
                    alternativeQueries = nextCtx.alternativeQueries
                )
            } != null)
    }

    /** Для следующего трека уже подготовлено начало потока. */
    private fun isNextTrackPreloaded(): Boolean {
        val nextId = queueManager.plannedNextTrack?.id ?: return false
        return preloadedAudio?.trackId == nextId
    }

    /**
     * ⚡ Запуск фоновой предзагрузки запланированного следующего трека
     */
    fun schedulePreload() {
        preloadJob?.cancel()
        val nextTrack = plannedNextTrack ?: return
        val targetTrackId = nextTrack.id
        val nextCtx = resolveTrackPlaybackContext(
            trackId = targetTrackId,
            rawTitle = nextTrack.title,
            rawArtist = nextTrack.artists.joinToString(", ") { it.name },
            rawAlbumId = nextTrack.albums.firstOrNull()?.id,
            rawCoverUri = nextTrack.effectiveCoverUri,
            resolvedTrackInfo = nextTrack
        )
        val cleanTitle = nextCtx.title
        val cleanArtist = nextCtx.artist
        val selectedQuality = getSelectedQuality()

        // 🖼️ Фоновая предзагрузка HD-обложки (1000x1000) следующего и предыдущего треков
        nextCtx.coverUri?.let { uri ->
            CoverImageLoader.preloadCover(uri, 1000)
        }
        val loadedTracks = queueSource.getLoadedTracks()
        val searchTracks = queueSource.getSearchTracks()
        if (loadedTracks.isNotEmpty() || searchTracks.isNotEmpty()) {
            val prevTrack = queueManager.peekPrevCandidate(trackId, loadedTracks, searchTracks, isTrackDislikedInfo = ::isDislikedTrack)
            prevTrack?.effectiveCoverUri?.let { uri ->
                CoverImageLoader.preloadCover(uri, 1000)
            }
        }

        if (preloadedAudio?.trackId == targetTrackId && preloadedAudio?.quality == selectedQuality) {
            return
        }

        preloadJob = scope.launch {
            // Задержка 3 секунды для предотвращения лишних скачиваний при быстром перелистывании
            delay(3000L)

            if (trackId == targetTrackId || plannedNextTrack?.id != targetTrackId) {
                return@launch
            }

            try {
                val musicStoragePath = localTrackResolver.getMusicStoragePath()
                val sanitizedArtist = LocalTrackResolver.sanitizeKeepSpaces(cleanArtist.ifBlank { "Unknown Artist" })

                // 1. Проверяем, есть ли уже файл на диске (с учётом приоритетных папок и нечёткого поиска)
                val localResolution = withContext(DispatcherIO) {
                    resolveDiskForTrackWithOverride(
                        trackId = targetTrackId,
                        artist = cleanArtist,
                        title = cleanTitle,
                        selectedQuality = selectedQuality,
                        durationMs = nextCtx.durationMs,
                        alternativeQueries = nextCtx.alternativeQueries
                    )
                }

                if (localResolution != null) {
                    println("⚡ [Предзагрузка] Трек '$cleanTitle' найден локально: ${localResolution.filePath}")
                    preloadedAudio = PreloadedAudio(
                        trackId = targetTrackId,
                        audioData = null,
                        quality = selectedQuality,
                        filePath = localResolution.filePath,
                        localMatch = localResolution
                    )
                    return@launch
                }

                if (targetTrackId.startsWith("local:")) {
                    return@launch
                }

                // 2. ⚡ Если запущен LocalStreamProxy — предзагружаем только Chunk 0 (256 КБ), экономя трафик!
                if (LocalStreamProxy.isRunning()) {
                    println("⚡ [Предзагрузка] Предзагрузка первого чанка стрима через LocalStreamProxy: $cleanTitle")
                    try {
                        LocalStreamProxy.preloadTrack(targetTrackId, selectedQuality)
                        if (plannedNextTrack?.id == targetTrackId) {
                            preloadedAudio = PreloadedAudio(
                                trackId = targetTrackId,
                                audioData = null,
                                quality = selectedQuality,
                                filePath = null
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        println("⚡ [Предзагрузка] Ошибка предзагрузки стрима: ${e.message}")
                    }
                    return@launch
                }

                // 3. Скачиваем трек в фоне (fallback для сред без прокси)
                println("⚡ [Предзагрузка] Фоновое скачивание трека: $cleanTitle ($cleanArtist) [Качество: $selectedQuality]")
                val audioData = repository.downloadTrackAudio(targetTrackId, quality = selectedQuality)

                if (plannedNextTrack?.id != targetTrackId) {
                    return@launch
                }

                if (isRecordToDisk()) {
                    val qualityFolder = if (selectedQuality == "2") "HQ" else "LQ"
                    val basePath = "$musicStoragePath/$qualityFolder"
                    val rawExtension = audioData.type.substringBefore("-")
                    val extension = if (rawExtension.equals("aac", ignoreCase = true)) "m4a" else rawExtension
                    val fullFileName = sanitizeKeepSpaces(if (cleanArtist.isNotEmpty()) {
                        "$cleanArtist — $cleanTitle.$extension"
                    } else {
                        "$cleanTitle.$extension"
                    })
                    val taggedBytes = prepareTaggedAudioBytes(targetTrackId, cleanTitle, cleanArtist, extension, audioData.result)
                    saveTrackFile(basePath, cleanArtist, fullFileName, taggedBytes)
                    localTrackResolver.invalidateCache()
                    onTrackSavedToDisk?.invoke()
                    val filePath = "$basePath/$sanitizedArtist/$fullFileName"
                    println("⚡ [Предзагрузка] Трек '$cleanTitle' сохранен на диск: $filePath")
                    preloadedAudio = PreloadedAudio(
                        trackId = targetTrackId,
                        audioData = null,
                        quality = selectedQuality,
                        filePath = filePath
                    )
                } else {
                    println("⚡ [Предзагрузка] Трек '$cleanTitle' сохранен в памяти (${audioData.result.size} байт)")
                    preloadedAudio = PreloadedAudio(
                        trackId = targetTrackId,
                        audioData = audioData,
                        quality = selectedQuality,
                        filePath = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("⚡ [Предзагрузка] Не удалось предзагрузить трек: ${e.message}")
            }
        }
    }

    private suspend fun resolveAudioTagMetadata(targetTrackId: String): io.github.audiz.stream.AudioTagMetadata {
        val info = findTrackInfo(targetTrackId)
        val cleanTarget = targetTrackId.removePrefix("local:")
        val isCurrentPlayingTrack = trackId?.removePrefix("local:") == cleanTarget
        var effectiveCoverUri = info?.effectiveCoverUri
            ?: if (isCurrentPlayingTrack) coverUri else null
        var effectiveAlbum = info?.albums?.firstOrNull()?.title
        var effectiveYear = info?.albums?.firstOrNull()?.year?.toString()

        if (effectiveCoverUri == null && !targetTrackId.startsWith("local:")) {
            try {
                val details = repository.getTracksDetails(listOf(targetTrackId))
                val fetched = details.result.firstOrNull()
                if (fetched != null) {
                    effectiveCoverUri = fetched.effectiveCoverUri
                    if (effectiveAlbum == null) effectiveAlbum = fetched.albums.firstOrNull()?.title
                    if (effectiveYear == null) effectiveYear = fetched.albums.firstOrNull()?.year?.toString()
                }
            } catch (_: Exception) {}
        }

        val coverBytes = effectiveCoverUri?.let { uri ->
            val url1000 = CoverImageLoader.formatCoverUrl(uri, 1000)
            val url600 = CoverImageLoader.formatCoverUrl(uri, 600)
            (if (url1000 != null) repository.fetchImageBytes(url1000) else null)
                ?: if (url600 != null && url600 != url1000) repository.fetchImageBytes(url600) else null
        }

        return io.github.audiz.stream.AudioTagMetadata(
            album = effectiveAlbum,
            year = effectiveYear,
            coverBytes = coverBytes
        )
    }

    private suspend fun prepareTaggedAudioBytes(
        targetTrackId: String,
        cleanTitle: String,
        cleanArtist: String,
        extension: String,
        rawAudioBytes: ByteArray
    ): ByteArray {
        val meta = resolveAudioTagMetadata(targetTrackId)
        return AudioMetadataTagger.embedMetadata(
            audioBytes = rawAudioBytes,
            extension = extension,
            title = cleanTitle,
            artist = cleanArtist,
            album = meta.album,
            year = meta.year,
            coverBytes = meta.coverBytes
        )
    }

    /**
     * 🌊 Уведомление об изменении очереди (например, дозагрузка треков в Моей Волне)
     */
    fun onQueueUpdated() {
        val candidate = calculateNextTrackCandidate()
        if (candidate?.id != plannedNextTrack?.id) {
            plannedNextTrack = candidate
            schedulePreload()
        }
    }

    fun release() {
        if (isPlaying && !isPaused) savePosition(getLivePositionMs())
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        preloadJob?.cancel()
        preloadJob = null
        preloadedAudio = null
        plannedNextTrack = null
        playTrackJob?.cancel()
        progressJob?.cancel()
        audioPlayer.release()
        systemMediaControls.release()
        LocalStreamProxy.stop()
    }
}
