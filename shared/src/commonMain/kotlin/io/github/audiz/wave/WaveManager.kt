package io.github.audiz.wave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import io.github.audiz.DispatcherIO
import kotlinx.coroutines.withContext
import io.github.audiz.TrackPlaySource
import io.github.audiz.api.MusicRepository
import io.github.audiz.api.RotorFeedbackItem
import io.github.audiz.models.RotorSessionResponse
import io.github.audiz.api.currentIsoUtcTimestamp
import io.github.audiz.api.generatePlayUuid
import io.github.audiz.models.LastPlaybackSession
import io.github.audiz.models.FullArtistInfo
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.player.PlaybackManager
import io.github.audiz.player.PlaybackQueueManager
import io.github.audiz.player.WavePlaybackBridge
import io.github.audiz.AppConfigKeys
import io.github.audiz.loadAppConfig
import io.github.audiz.saveAppConfig
import io.github.audiz.models.ThematicWavePreset
import io.github.audiz.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 🌊 Менеджер режима «Моя Волна» (Ynison WebSocket + Rotor Radio REST API).
 * Инкапсулирует:
 * - Управление сессиями волны (Ynison session ID, Rotor radio session ID, batch ID).
 * - Очередь треков текущей пачки и историю переходов (до 5 треков назад/вперед).
 * - Буфер накопления фидбеков (skip, trackFinished) и запрос следующих пачек.
 * - Взаимодействие с PlaybackManager для запуска воспроизведения треков волны.
 */
class WaveManager(
    private val scope: CoroutineScope,
    private val repository: MusicRepository,
    private val getAccessToken: () -> String,
    private val onTrackLiked: ((String) -> Unit)? = null,
    private val onError: ((String) -> Unit)? = null,
    private val isTrackDisliked: (String) -> Boolean = { false },
    private val restoreTrackDetails: suspend (String) -> FullTrackInfo? = { id ->
        if (getAccessToken().isBlank()) null
        else repository.getTracksDetails(listOf(id)).result.firstOrNull { it.id == id }
    },
    private val isSkipAiTracksEnabled: () -> Boolean = { false },
    private val isTrackKnownAi: (FullTrackInfo) -> Boolean? = { null },
    private val checkTrackAi: suspend (FullTrackInfo) -> Boolean = { false },
    private val prefetchWaveTracksAi: (List<FullTrackInfo>) -> Unit = {},
    private val onAiTrackSkipped: ((FullTrackInfo) -> Unit)? = null
) : WavePlaybackBridge {
    private var playbackManager: PlaybackManager? = null

    fun attachPlayback(playback: PlaybackManager) {
        this.playbackManager = playback
    }

    // 🌊 Ynison Моя Волна session_id:
    var ynisonWaveSessionId by mutableStateOf<String?>(null)
        private set
    var isFetchingYnison by mutableStateOf(false)
        private set
    var ynisonHost by mutableStateOf<String?>(null)
        private set
    var ynisonError by mutableStateOf<String?>(null)
        private set

    // 🌊 Состояния «Моя Волна» (Rotor Radio):
    var waveRadioSessionId by mutableStateOf<String?>(null)
        private set
    var waveBatchId by mutableStateOf<String?>(null)
        private set
    override val waveTracks: SnapshotStateList<FullTrackInfo> = mutableStateListOf()
    override var waveCurrentIndex by mutableStateOf(0)
        private set
    override var isWaveMode by mutableStateOf(false)
        private set
    var isWaveLoading by mutableStateOf(false)
        private set

    // 🌊 Тематическая Волна (по жанру / настроению):
    var currentWaveTitle by mutableStateOf<String?>(null)
        private set
    var currentWaveSeeds by mutableStateOf<List<String>>(emptyList())
        private set

    companion object {
        val ALL_STYLE_PRESETS: List<ThematicWavePreset> = listOf(
            ThematicWavePreset("Рок", listOf("genre:rock")),
            ThematicWavePreset("Поп", listOf("genre:pop")),
            ThematicWavePreset("Поп-рок", listOf("genre:pop-rock")),
            ThematicWavePreset("Хип-хоп", listOf("genre:rap")),
            ThematicWavePreset("Электроника", listOf("genre:electronic")),
            ThematicWavePreset("Метал", listOf("genre:metal")),
            ThematicWavePreset("Джаз", listOf("genre:jazz")),
            ThematicWavePreset("Инди", listOf("genre:indie")),
            ThematicWavePreset("Панк", listOf("genre:punk")),
            ThematicWavePreset("Lo-Fi", listOf("genre:lofi")),
            ThematicWavePreset("Классика", listOf("genre:classical")),
            ThematicWavePreset("R&B", listOf("genre:rnb")),
            ThematicWavePreset("Фолк", listOf("genre:folk")),
            ThematicWavePreset("Саундтреки", listOf("genre:soundtrack")),
            ThematicWavePreset("Диско", listOf("genre:disco")),
            ThematicWavePreset("Блюз", listOf("genre:blues")),
            ThematicWavePreset("Альтернатива", listOf("genre:alternative")),
            ThematicWavePreset("Эмбиент", listOf("genre:ambient")),
            ThematicWavePreset("Регги", listOf("genre:reggae")),
            ThematicWavePreset("Синти-поп", listOf("genre:synthpop")),
            ThematicWavePreset("Фанк", listOf("genre:funk"))
        )
        val MOOD_PRESETS = listOf(
            ThematicWavePreset("Спокойное", listOf("mood:calm")),
            ThematicWavePreset("Энергичное", listOf("mood:energetic")),
            ThematicWavePreset("Радостное", listOf("mood:happy")),
            ThematicWavePreset("Грустное", listOf("mood:sad"))
        )
        val ACTIVITY_PRESETS = listOf(
            ThematicWavePreset("Для концентрации", listOf("activity:study-background")),
            ThematicWavePreset("Тренировка", listOf("activity:workout")),
            ThematicWavePreset("В дороге", listOf("activity:road-trip")),
            ThematicWavePreset("Перед сном", listOf("activity:fall-asleep"))
        )
        private const val AI_CHECK_TIMEOUT_MS = 1800L
        private const val MAX_CONSECUTIVE_AI_BATCH_SKIPS = 3
    }

    // 🌊 Постоянные пресеты тематических волн (динамически разные музыкальные стили):
    val defaultThematicWaves: SnapshotStateList<ThematicWavePreset> = mutableStateListOf()

    fun refreshDefaultThematicWaves() {
        val available = ALL_STYLE_PRESETS.filterNot { preset ->
            recentThematicWaves.any { it.title.equals(preset.title, ignoreCase = true) || it.seeds == preset.seeds }
        }
        val selected = available.shuffled().take(3)
        defaultThematicWaves.clear()
        defaultThematicWaves.addAll(selected)
    }

    // 🌊 До 3 недавних тематических волн:
    val recentThematicWaves: SnapshotStateList<ThematicWavePreset> = mutableStateListOf()
    private val waveJson = Json { ignoreUnknownKeys = true }

    fun loadSavedWaveStyle(): ThematicWavePreset? {
        return try {
            val jsonStr = loadAppConfig(AppConfigKeys.LAST_WAVE_STYLE)
            if (!jsonStr.isNullOrBlank()) {
                waveJson.decodeFromString<ThematicWavePreset>(jsonStr)
            } else null
        } catch (e: Throwable) {
            null
        }
    }

    fun restoreWaveStyleFromConfig(): ThematicWavePreset? {
        val saved = loadSavedWaveStyle()
        if (saved != null && saved.seeds.isNotEmpty()) {
            currentWaveTitle = saved.title
            currentWaveSeeds = saved.seeds
            isWaveMode = true
            return saved
        }
        return null
    }

    init {
        loadRecentThematicWaves()
        refreshDefaultThematicWaves()
    }

    private fun loadRecentThematicWaves() {
        try {
            val jsonStr = loadAppConfig(AppConfigKeys.RECENT_THEMATIC_WAVES)
            if (!jsonStr.isNullOrBlank()) {
                val list = waveJson.decodeFromString<List<ThematicWavePreset>>(jsonStr)
                recentThematicWaves.clear()
                recentThematicWaves.addAll(list.take(3))
            }
        } catch (e: Throwable) {
            println("WaveManager: Ошибка загрузки недавних волн: ${e.message}")
        }
    }

    private fun recordThematicWave(title: String?, seeds: List<String>) {
        if (seeds.isEmpty()) return
        val displayTitle = title?.takeIf { it.isNotBlank() } ?: "Моя Волна"
        val entry = ThematicWavePreset(displayTitle, seeds)

        // Исключаем предыдущее появление такой же волны (по seeds или по названию)
        val filtered = recentThematicWaves.filterNot { it.seeds == seeds || it.title == displayTitle }
        val updated = (listOf(entry) + filtered).take(3)

        recentThematicWaves.clear()
        recentThematicWaves.addAll(updated)

        try {
            val jsonStr = waveJson.encodeToString(updated)
            saveAppConfig(AppConfigKeys.RECENT_THEMATIC_WAVES, jsonStr)
        } catch (e: Throwable) {
            println("WaveManager: Ошибка сохранения недавних волн: ${e.message}")
        }

        // Если запущенная волна была среди пресетов, заменяем её новым стилем
        if (defaultThematicWaves.any { it.title.equals(displayTitle, ignoreCase = true) || it.seeds == seeds }) {
            refreshDefaultThematicWaves()
        }
    }

    var activeWaveTrack by mutableStateOf<FullTrackInfo?>(null)
        private set

    val currentWaveTrack: FullTrackInfo?
        get() = activeWaveTrack ?: waveTracks.getOrNull(waveCurrentIndex)

    /**
     * ⏭ Получить кандидата на следующий трек в Моей Волне (для предзагрузки)
     */
    override fun getNextWaveTrackCandidate(): FullTrackInfo? {
        val currentId = currentWaveTrack?.id
        val futureCandidate = waveFutureTracks.firstOrNull {
            it.id != currentId && !isTrackDisliked(it.id) && !isAiConfirmed(it)
        }
        if (futureCandidate != null) return futureCandidate

        for (i in (waveCurrentIndex + 1) until waveTracks.size) {
            val candidate = waveTracks.getOrNull(i)
            if (candidate != null && candidate.id != currentId && !isTrackDisliked(candidate.id) && !isAiConfirmed(candidate)) {
                return candidate
            }
        }
        return null
    }

    // 🌊 История навигации Моей Волны (до 5 треков назад / вперед):
    val wavePastTracks: SnapshotStateList<FullTrackInfo> = mutableStateListOf()
    val waveFutureTracks: SnapshotStateList<FullTrackInfo> = mutableStateListOf()

    // 🌊 Буфер накопленных фидбеков Моей Волны (строго изолирован от плейлистов):
    private val pendingWaveFeedbacks = mutableListOf<RotorFeedbackItem>()
    private val waveTrackBatchMap = mutableMapOf<String, String>()
    private val trackStartTimestamps = mutableMapOf<String, String>()
    private val trackPlayIds = mutableMapOf<String, String>()
    private var replenishmentJob: Job? = null
    private var pendingWavePlayJob: Job? = null
    private var wavePlayRequestId: Long = 0L

    internal fun filteredTracks(response: RotorSessionResponse): List<FullTrackInfo> {
        val candidates = response.sequence.mapNotNull { it.track }
            .filterNot { isTrackDisliked(it.id) }
            .distinctBy { it.id }
        if (shouldSkipAiTracks()) prefetchWaveTracksAi(candidates)
        return candidates.filterNot { isAiConfirmed(it) }
    }

    private fun shouldSkipAiTracks(): Boolean = isSkipAiTracksEnabled()

    private fun isAiConfirmed(track: FullTrackInfo): Boolean =
        shouldSkipAiTracks() && isTrackKnownAi(track) == true

    /** Восстановить последний трек без автозапуска и загрузить продолжение волны. */
    fun restoreSession(session: LastPlaybackSession): Job? {
        val track = session.lastTrackId?.takeIf { it.isNotBlank() }?.let { id ->
            session.lastTrackInfo?.takeIf { it.id == id } ?: FullTrackInfo(
                id = id,
                title = session.lastTrackTitle.orEmpty(),
                artists = listOf(FullArtistInfo(id = 0L, name = session.lastArtistName.orEmpty())),
                coverUri = session.lastCoverUri,
                durationMs = session.lastDurationMs,
                available = true
            )
        }
        if (track != null) {
            installInitialTracks(emptyList(), track)
            playbackManager?.setInitialTrack(track)
        }
        if (session.waveSeeds.isNotEmpty()) {
            startThematicWave(session.waveTitle, session.waveSeeds, autoPlay = false, restoredTrack = track)
        } else {
            initializeWave(autoPlay = false, source = TrackPlaySource.PLAY, restoredTrack = track)
        }
        return if (track != null && track.durationMs <= 0L) scope.launch {
            try {
                val details = withContext(DispatcherIO) { restoreTrackDetails(track.id) } ?: return@launch
                if (details.id != track.id || !isWaveMode || currentWaveTrack?.id != track.id) return@launch
                val index = waveTracks.indexOfFirst { it.id == track.id }
                if (index >= 0) waveTracks[index] = details
                activeWaveTrack = details
                playbackManager?.refreshRestoredTrackMetadata(details)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w("WaveManager", "Не удалось уточнить метаданные восстановленного трека: ${e.message}")
            }
        } else null
    }

    internal fun installInitialTracks(
        tracks: List<FullTrackInfo>,
        restoredTrack: FullTrackInfo? = null,
        activateWaveMode: Boolean = true
    ) {
        val selected = restoredTrack?.let { saved ->
            tracks.firstOrNull { it.id == saved.id && it.durationMs > 0L }
                ?: currentWaveTrack?.takeIf { it.id == saved.id && it.durationMs > 0L }
                ?: saved
        }
        waveTracks.clear()
        if (selected != null) waveTracks.add(selected)
        waveTracks.addAll(tracks.filter { it.id != selected?.id }.distinctBy { it.id })
        waveCurrentIndex = 0
        activeWaveTrack = waveTracks.firstOrNull()
        if (activateWaveMode) {
            isWaveMode = waveTracks.isNotEmpty()
        }
        if (restoredTrack != null && selected != null) playbackManager?.refreshRestoredTrackMetadata(selected)
    }

    override fun loadInitialWave(autoPlay: Boolean, source: TrackPlaySource) {
        initializeWave(autoPlay, source)
    }

    private fun initializeWave(autoPlay: Boolean, source: TrackPlaySource, restoredTrack: FullTrackInfo? = null) {
        currentWaveTitle = null
        currentWaveSeeds = emptyList()
        try {
            saveAppConfig(AppConfigKeys.LAST_WAVE_STYLE, "")
        } catch (e: Throwable) {
            println("WaveManager: Ошибка сброса стиля волны: ${e.message}")
        }
        val token = getAccessToken()
        if (token.isBlank()) return
        if (autoPlay) {
            when (source) {
                TrackPlaySource.NEXT -> playbackManager?.setLoadingFlags(next = true, prev = false, play = false)
                TrackPlaySource.PREV -> playbackManager?.setLoadingFlags(next = false, prev = true, play = false)
                TrackPlaySource.PLAY -> playbackManager?.setLoadingFlags(next = false, prev = false, play = true)
            }
        }
        scope.launch {
            isWaveLoading = true
            isFetchingYnison = true
            try {
                val sid = try {
                    repository.fetchYnisonWaveSessionId()
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    println("WaveManager: Ошибка получения Ynison сессии: ${e.message}")
                    null
                }
                ynisonWaveSessionId = sid
                ynisonHost = repository.lastYnisonHost
                ynisonError = repository.lastYnisonError
                println("WaveManager: Ynison Wave Session ID = $sid (host: $ynisonHost, error: $ynisonError)")

                var rotorResponse: RotorSessionResponse? = null
                if (!sid.isNullOrBlank()) {
                    try {
                        println("WaveManager: Клонируем сессию Волны: $sid")
                        rotorResponse = repository.cloneRotorSession(sid)
                    } catch (e: Throwable) {
                        if (e is CancellationException) throw e
                        println("WaveManager: Ошибка клонирования Ynison сессии ($sid): ${e.message}, пробуем Rotor fallback...")
                    }
                }

                if (rotorResponse == null || rotorResponse.sequence.isEmpty()) {
                    println("WaveManager: Ynison недоступен или пуст. Запрашиваем Rotor user:onyourwave...")
                    rotorResponse = repository.createRotorSession(listOf("user:onyourwave"))
                }

                if (restoredTrack != null && (!isWaveMode || currentWaveTrack?.id != restoredTrack.id)) return@launch
                val response = rotorResponse
                waveRadioSessionId = response.radioSessionId ?: sid
                waveBatchId = response.batchId
                replenishmentJob?.cancel()
                trackStartTimestamps.clear()
                trackPlayIds.clear()
                waveTracks.clear()
                wavePastTracks.clear()
                waveFutureTracks.clear()
                pendingWaveFeedbacks.clear()
                waveTrackBatchMap.clear()
                val rawParsed = response.sequence.mapNotNull { it.track }
                    .filterNot { isTrackDisliked(it.id) }
                    .distinctBy { it.id }
                if (shouldSkipAiTracks() && rawParsed.isNotEmpty()) {
                    prefetchWaveTracksAi(rawParsed)
                }
                val parsedTracks = rawParsed.filterNot { isAiConfirmed(it) }
                installInitialTracks(
                    tracks = parsedTracks,
                    restoredTrack = restoredTrack,
                    activateWaveMode = autoPlay || restoredTrack != null
                )
                rawParsed.forEach { t ->
                    response.batchId?.let { bId -> waveTrackBatchMap[t.id] = bId }
                }
                response.sequence.forEach { item ->
                    val t = item.track
                    if (item.liked && t != null) {
                        onTrackLiked?.invoke(t.id)
                    }
                }
                println("WaveManager: Волна инициализирована! Загружено треков: ${waveTracks.size}, batchId: $waveBatchId")

                if (restoredTrack != null && !autoPlay && waveTracks.size <= 7) {
                    // Warm the restored queue before the first burst of manual skips.
                    currentWaveTrack?.let { replenishWaveAhead(null, it) }
                }
                if (autoPlay && waveTracks.isNotEmpty()) {
                    playWaveTrack(0, source = source)
                } else if (autoPlay && restoredTrack == null && rawParsed.isNotEmpty() && shouldSkipAiTracks()) {
                    handleAllRemainingWaveTracksAreAi(source = source, crossfadeMs = 0L, consecutiveBatchSkips = 1)
                } else if (autoPlay) {
                    playbackManager?.resetLoadingFlags()
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                AppLogger.e("WaveManager", "Ошибка инициализации Волны: ${e.message}", e)
                onError?.invoke("Ошибка инициализации Волны: ${e.message}")
                if (autoPlay) {
                    playbackManager?.resetLoadingFlags()
                }
            } finally {
                isFetchingYnison = false
                isWaveLoading = false
            }
        }
    }

    /**
     * 🌊 Запустить тематическую Мою Волну (по жанру, артисту, стилю через seeds)
     */
    fun startThematicWave(
        title: String?,
        seeds: List<String>,
        autoPlay: Boolean = true,
        source: TrackPlaySource = TrackPlaySource.PLAY,
        restoredTrack: FullTrackInfo? = null
    ) {
        if (seeds.isEmpty()) {
            initializeWave(autoPlay = autoPlay, source = source, restoredTrack = restoredTrack)
            return
        }

        currentWaveTitle = title
        currentWaveSeeds = seeds
        recordThematicWave(title, seeds)

        try {
            val jsonStr = waveJson.encodeToString(ThematicWavePreset(title?.takeIf { it.isNotBlank() } ?: "Моя Волна", seeds))
            saveAppConfig(AppConfigKeys.LAST_WAVE_STYLE, jsonStr)
        } catch (e: Throwable) {
            println("WaveManager: Ошибка сохранения последнего стиля волны: ${e.message}")
        }

        val token = getAccessToken()
        if (token.isBlank()) return

        if (autoPlay) {
            when (source) {
                TrackPlaySource.NEXT -> playbackManager?.setLoadingFlags(next = true, prev = false, play = false)
                TrackPlaySource.PREV -> playbackManager?.setLoadingFlags(next = false, prev = true, play = false)
                TrackPlaySource.PLAY -> playbackManager?.setLoadingFlags(next = false, prev = false, play = true)
            }
        }

        var fallbackToPersonal = false
        scope.launch {
            isWaveLoading = true
            try {
                println("WaveManager: Запуск тематической Волны '$title', seeds=$seeds")
                val response = repository.createRotorSession(seeds)
                val sid = response.radioSessionId
                val rawParsed = response.sequence.mapNotNull { it.track }
                    .filterNot { isTrackDisliked(it.id) }
                    .distinctBy { it.id }
                if (rawParsed.isEmpty()) {
                    throw IllegalStateException("Для волны не найдено доступных треков")
                }
                if (shouldSkipAiTracks()) {
                    prefetchWaveTracksAi(rawParsed)
                }
                val parsedTracks = rawParsed.filterNot { isAiConfirmed(it) }

                if (restoredTrack != null && (!isWaveMode || currentWaveTrack?.id != restoredTrack.id)) return@launch
                waveRadioSessionId = sid
                waveBatchId = response.batchId
                replenishmentJob?.cancel()
                trackStartTimestamps.clear()
                trackPlayIds.clear()
                waveTracks.clear()
                wavePastTracks.clear()
                waveFutureTracks.clear()
                pendingWaveFeedbacks.clear()
                waveTrackBatchMap.clear()

                installInitialTracks(
                    tracks = parsedTracks,
                    restoredTrack = restoredTrack,
                    activateWaveMode = autoPlay || restoredTrack != null
                )
                rawParsed.forEach { t ->
                    response.batchId?.let { bId -> waveTrackBatchMap[t.id] = bId }
                }
                response.sequence.forEach { item ->
                    val t = item.track
                    if (item.liked && t != null) {
                        onTrackLiked?.invoke(t.id)
                    }
                }
                println("WaveManager: Тематическая Волна запущена! Загружено треков: ${waveTracks.size}, radioSessionId: $waveRadioSessionId, batchId: $waveBatchId")

                if (restoredTrack != null && !autoPlay && waveTracks.size <= 7) {
                    // Warm the restored queue before the first burst of manual skips.
                    currentWaveTrack?.let { replenishWaveAhead(null, it) }
                }
                if (autoPlay && waveTracks.isNotEmpty()) {
                    playWaveTrack(0, source = source)
                } else if (autoPlay && restoredTrack == null && shouldSkipAiTracks()) {
                    handleAllRemainingWaveTracksAreAi(source = source, crossfadeMs = 0L, consecutiveBatchSkips = 1)
                } else if (autoPlay) {
                    playbackManager?.resetLoadingFlags()
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                AppLogger.e("WaveManager", "Ошибка запуска тематической Волны: ${e.message}", e)
                val waveName = title?.takeIf { it.isNotBlank() } ?: "выбранная волна"
                onError?.invoke("Волна «$waveName» недоступна (требуется подписка Плюс). Включаем Мою Волну...")
                fallbackToPersonal = true
            } finally {
                isWaveLoading = false
                if (fallbackToPersonal) {
                    initializeWave(autoPlay = autoPlay, source = source, restoredTrack = restoredTrack)
                } else if (autoPlay && waveTracks.isEmpty() && pendingWavePlayJob?.isActive != true && replenishmentJob?.isActive != true) {
                    playbackManager?.resetLoadingFlags()
                }
            }
        }
    }

    /**
     * 🔄 Сбросить Мою Волну к дефолтной персональной волне пользователя
     */
    fun resetToDefaultWave(autoPlay: Boolean = true) {
        currentWaveTitle = null
        currentWaveSeeds = emptyList()
        try {
            saveAppConfig(AppConfigKeys.LAST_WAVE_STYLE, "")
        } catch (e: Throwable) {
            println("WaveManager: Ошибка сброса стиля волны: ${e.message}")
        }
        loadInitialWave(autoPlay = autoPlay, source = TrackPlaySource.PLAY)
    }

    /**
     * 🌊 Воспроизвести трек Волны по индексу (0..4)
     */
    fun playWaveTrack() {
        playWaveTrack(waveCurrentIndex, TrackPlaySource.PLAY, 0L)
    }

    override fun playWaveTrack(index: Int, source: TrackPlaySource, crossfadeMs: Long) {
        playWaveTrackInternal(index = index, source = source, crossfadeMs = crossfadeMs, consecutiveAiBatchSkips = 0)
    }

    private fun playWaveTrackInternal(
        index: Int,
        source: TrackPlaySource,
        crossfadeMs: Long,
        consecutiveAiBatchSkips: Int
    ) {
        if (index < 0 || index >= waveTracks.size) return
        pendingWavePlayJob?.cancel()
        val requestId = ++wavePlayRequestId

        if (!shouldSkipAiTracks()) {
            startWaveTrackPlayback(waveTracks[index], index, source, crossfadeMs)
            return
        }

        var cursor = index
        while (cursor < waveTracks.size) {
            val candidate = waveTracks[cursor]
            if (isTrackDisliked(candidate.id) || isAiConfirmed(candidate)) {
                cursor++
                continue
            }
            val knownAi = isTrackKnownAi(candidate)
            if (knownAi == false) {
                startWaveTrackPlayback(candidate, cursor, source, crossfadeMs)
                return
            }
            break
        }

        if (cursor >= waveTracks.size) {
            handleAllRemainingWaveTracksAreAi(source, crossfadeMs, consecutiveAiBatchSkips)
            return
        }

        when (source) {
            TrackPlaySource.NEXT -> playbackManager?.setLoadingFlags(next = true, prev = false, play = false)
            TrackPlaySource.PREV -> playbackManager?.setLoadingFlags(next = false, prev = true, play = false)
            TrackPlaySource.PLAY -> playbackManager?.setLoadingFlags(next = false, prev = false, play = true)
        }
        pendingWavePlayJob = scope.launch {
            var scanIdx = cursor
            while (scanIdx < waveTracks.size) {
                if (wavePlayRequestId != requestId) return@launch
                val candidate = waveTracks[scanIdx]
                if (isTrackDisliked(candidate.id) || isAiConfirmed(candidate)) {
                    scanIdx++
                    continue
                }
                val known = isTrackKnownAi(candidate)
                val isAi = known ?: (withTimeoutOrNull(AI_CHECK_TIMEOUT_MS.milliseconds) {
                    try {
                        checkTrackAi(candidate)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        false
                    }
                } ?: false)
                if (wavePlayRequestId != requestId) return@launch
                if (isAi && shouldSkipAiTracks()) {
                    println("🤖 Волна: пропускаем ИИ-трек ${candidate.title} (${candidate.id})")
                    onAiTrackSkipped?.invoke(candidate)
                    scanIdx++
                    continue
                }
                startWaveTrackPlayback(candidate, scanIdx, source, crossfadeMs)
                return@launch
            }
            if (wavePlayRequestId == requestId) {
                handleAllRemainingWaveTracksAreAi(source, crossfadeMs, consecutiveAiBatchSkips)
            }
        }
    }

    private fun startWaveTrackPlayback(
        track: FullTrackInfo,
        index: Int,
        source: TrackPlaySource,
        crossfadeMs: Long
    ) {
        waveCurrentIndex = index
        isWaveMode = true
        activeWaveTrack = track
        onTrackPlaybackStarted(track)
        println("🌊 Волна: Воспроизведение трека [$index/${waveTracks.size}]: ${track.title}")

        // 🌊 Превентивная дозагрузка: если впереди осталось <= 4 треков, сразу пополняем очередь в фоне
        val remainingAhead = waveTracks.size - (index + 1)
        if (remainingAhead <= 4 && replenishmentJob?.isActive != true) {
            replenishWaveAhead(null, track)
        }

        playbackManager?.playTrack(
            targetTrackId = track.id,
            targetTrackTitle = track.title,
            targetArtistName = track.artists.joinToString { it.name },
            targetAlbumId = track.albums.firstOrNull()?.id,
            targetCoverUri = track.coverUri,
            isManualSelection = false,
            isWave = true,
            source = source,
            crossfadeMs = crossfadeMs
        )
    }

    private fun handleAllRemainingWaveTracksAreAi(
        source: TrackPlaySource,
        crossfadeMs: Long,
        consecutiveBatchSkips: Int
    ) {
        if (consecutiveBatchSkips >= MAX_CONSECUTIVE_AI_BATCH_SKIPS) {
            AppLogger.w("WaveManager", "Волна: $MAX_CONSECUTIVE_AI_BATCH_SKIPS пачек подряд состояли только из ИИ-треков")
            onError?.invoke("В этой волне подряд идут только ИИ-треки. Попробуйте другую волну или отключите фильтр.")
            playbackManager?.resetLoadingFlags()
            return
        }
        val radioSessionId = waveRadioSessionId ?: ynisonWaveSessionId
        if (radioSessionId == null || getAccessToken().isBlank()) {
            playbackManager?.resetLoadingFlags()
            return
        }
        when (source) {
            TrackPlaySource.NEXT -> playbackManager?.setLoadingFlags(next = true, prev = false, play = false)
            TrackPlaySource.PREV -> playbackManager?.setLoadingFlags(next = false, prev = true, play = false)
            TrackPlaySource.PLAY -> playbackManager?.setLoadingFlags(next = false, prev = false, play = true)
        }
        val requestId = wavePlayRequestId
        replenishmentJob?.cancel()
        replenishmentJob = scope.launch {
            isWaveLoading = true
            try {
                val feedbacksToSend = pendingWaveFeedbacks.toList()
                pendingWaveFeedbacks.clear()
                val nextResponse = repository.getRotorNextTracks(
                    radioSessionId = radioSessionId,
                    feedbacks = feedbacksToSend,
                    remainingQueue = emptyList()
                )
                if (wavePlayRequestId != requestId) return@launch
                waveBatchId = nextResponse.batchId
                waveTracks.clear()
                val newTracks = nextResponse.sequence.mapNotNull { it.track }
                if (shouldSkipAiTracks() && newTracks.isNotEmpty()) {
                    prefetchWaveTracksAi(newTracks)
                }
                val pastIds = wavePastTracks.map { it.id }.toSet()
                val filteredNew = newTracks
                    .filter { it.id !in pastIds && !isTrackDisliked(it.id) && !isAiConfirmed(it) }
                    .distinctBy { it.id }
                val finalNew = if (filteredNew.isNotEmpty()) {
                    filteredNew
                } else {
                    newTracks.filter { !isTrackDisliked(it.id) && !isAiConfirmed(it) }.distinctBy { it.id }
                }
                waveTracks.addAll(finalNew)
                newTracks.forEach { t ->
                    nextResponse.batchId?.let { bId -> waveTrackBatchMap[t.id] = bId }
                }
                nextResponse.sequence.forEach { item ->
                    val t = item.track
                    if (item.liked && t != null) {
                        onTrackLiked?.invoke(t.id)
                    }
                }
                waveCurrentIndex = 0
                isWaveMode = true
                if (waveTracks.isNotEmpty()) {
                    playWaveTrackInternal(
                        index = 0,
                        source = source,
                        crossfadeMs = crossfadeMs,
                        consecutiveAiBatchSkips = consecutiveBatchSkips + 1
                    )
                } else if (newTracks.isNotEmpty() && shouldSkipAiTracks()) {
                    handleAllRemainingWaveTracksAreAi(source, crossfadeMs, consecutiveBatchSkips + 1)
                } else {
                    playbackManager?.resetLoadingFlags()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.e("WaveManager", "Ошибка дозагрузки Волны при фильтрации ИИ-треков: ${e.message}", e)
                onError?.invoke("Ошибка загрузки Волны: ${e.message}")
                playbackManager?.resetLoadingFlags()
            } finally {
                isWaveLoading = false
            }
        }
    }

    fun playWaveTrackDirect(track: FullTrackInfo, source: TrackPlaySource = TrackPlaySource.PLAY, crossfadeMs: Long = 0L) {
        pendingWavePlayJob?.cancel()
        wavePlayRequestId++
        isWaveMode = true
        activeWaveTrack = track
        val idx = waveTracks.indexOfFirst { it.id == track.id }
        if (idx != -1) {
            waveCurrentIndex = idx
        } else {
            // Если трек из истории отсутствовал в текущей пачке:
            // вставляем его в текущую пачку на текущую позицию, чтобы индекс и очередь были согласованы
            val insertIdx = waveCurrentIndex.coerceIn(0, waveTracks.size)
            waveTracks.add(insertIdx, track)
            waveCurrentIndex = insertIdx
        }
        onTrackPlaybackStarted(track)
        println("🌊 Волна: Воспроизведение трека из истории: ${track.title}")
        playbackManager?.playTrack(
            targetTrackId = track.id,
            targetTrackTitle = track.title,
            targetArtistName = track.artists.joinToString { it.name },
            targetAlbumId = track.albums.firstOrNull()?.id,
            targetCoverUri = track.coverUri,
            isManualSelection = false,
            isWave = true,
            source = source,
            crossfadeMs = crossfadeMs
        )
    }

    private fun onTrackPlaybackStarted(track: FullTrackInfo) {
        val startTs = currentIsoUtcTimestamp()
        val playId = generatePlayUuid()
        trackStartTimestamps[track.id] = startTs
        trackPlayIds[track.id] = playId

        val radioSessionId = waveRadioSessionId ?: ynisonWaveSessionId
        val bId = waveTrackBatchMap[track.id] ?: waveBatchId
        if (!radioSessionId.isNullOrBlank() && !bId.isNullOrBlank()) {
            val albumId = track.albums.firstOrNull()?.id ?: 0
            val trackIdWithAlbum = "${track.id}:$albumId"
            scope.launch {
                repository.sendRotorFeedbackTrackStarted(
                    radioSessionId = radioSessionId,
                    batchId = bId,
                    trackIdWithAlbum = trackIdWithAlbum,
                    timestamp = startTs
                )
            }
        }
    }

    /**
     * ⏮ Переход к предыдущему треку в Моей волне (до 5 треков назад)
     */
    override fun playPrevWaveTrack(allowRestart: Boolean) {
        try {
            if (!isWaveMode) {
                if (waveTracks.isNotEmpty()) {
                    playWaveTrack(waveCurrentIndex, source = TrackPlaySource.PREV)
                }
                return
            }

            while (wavePastTracks.isNotEmpty() && isAiConfirmed(wavePastTracks.last())) {
                wavePastTracks.removeLastOrNull()
            }
            if (wavePastTracks.isEmpty()) {
                println("🌊 Волна: История назад пуста (достигнут лимит 5 треков)")
                if (allowRestart) {
                    val currentPos = playbackManager?.positionMs ?: 0L
                    if (currentPos > 2000L) {
                        playbackManager?.seekTo(0L)
                    }
                }
                return
            }

            playbackManager?.setLoadingFlags(next = false, prev = true, play = false)

            val current = currentWaveTrack
            if (current != null) {
                waveFutureTracks.removeAll { it.id == current.id }
                waveFutureTracks.add(0, current)
                while (waveFutureTracks.size > 5) {
                    waveFutureTracks.removeLastOrNull()
                }
            }

            val prevTrack = wavePastTracks.removeLastOrNull() ?: run {
                println("🌊 Волна: Не удалось извлечь предыдущий трек из истории")
                playbackManager?.setLoadingFlags(next = false, prev = false, play = false)
                return
            }
            waveFutureTracks.removeAll { it.id == prevTrack.id }
            println("🌊 Волна: Назад к треку [в истории назад: ${wavePastTracks.size}, вперед: ${waveFutureTracks.size}]: ${prevTrack.title}")
            playWaveTrackDirect(prevTrack, source = TrackPlaySource.PREV)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            AppLogger.e("WaveManager", "Ошибка в playPrevWaveTrack: ${t.message}", t)
            playbackManager?.setLoadingFlags(next = false, prev = false, play = false)
        }
    }

    /**
     * ⏭ Переход к следующему треку в Моей волне:
     * Если пользователь ранее нажимал «Назад», возвращаемся вперед по истории.
     * Если история вперед исчерпана — пропускаем трек (skip) с запросом новой пачки.
     */
    override fun playNextWaveTrack(crossfadeMs: Long) {
        playbackManager?.setLoadingFlags(next = true, prev = false, play = false)

        val current = currentWaveTrack
        while (waveFutureTracks.isNotEmpty() &&
            (waveFutureTracks.first().id == current?.id || isAiConfirmed(waveFutureTracks.first()) || isTrackDisliked(waveFutureTracks.first().id))
        ) {
            waveFutureTracks.removeAt(0)
        }

        if (waveFutureTracks.isNotEmpty()) {
            if (current != null && wavePastTracks.lastOrNull()?.id != current.id) {
                wavePastTracks.add(current)
                if (wavePastTracks.size > 5) {
                    wavePastTracks.removeAt(0)
                }
            }
            val nextTrack = waveFutureTracks.removeAt(0)
            println("🌊 Волна: Вперед по истории к треку [в истории вперед: ${waveFutureTracks.size}]: ${nextTrack.title}")
            playWaveTrackDirect(nextTrack, source = TrackPlaySource.NEXT, crossfadeMs = crossfadeMs)
        } else {
            skipWaveTrack(crossfadeMs = crossfadeMs)
        }
    }

    /**
     * 🌊 Возобновить или запустить Мою Волну с сохранением выбранного стиля (без сброса на дефолт)
     */
    override fun resumeOrLoadWave(autoPlay: Boolean, source: TrackPlaySource) {
        if (waveTracks.isNotEmpty()) {
            if (autoPlay) {
                playWaveTrack(waveCurrentIndex, source)
            }
        } else if (currentWaveSeeds.isNotEmpty()) {
            startThematicWave(currentWaveTitle, currentWaveSeeds, autoPlay = autoPlay, source = source)
        } else {
            loadInitialWave(autoPlay = autoPlay, source = source)
        }
    }

    /**
     * 🌊 Переключить play/pause для Моей волны
     */
    fun togglePlayPauseWave() {
        val pm = playbackManager
        if (isWaveMode && pm?.trackId != null) {
            pm.togglePlayPause()
        } else {
            resumeOrLoadWave(autoPlay = true, source = TrackPlaySource.PLAY)
        }
    }

    /**
     * ⏭ Пропустить трек в Моей волне (skip):
     * Если в очереди уже есть следующий трек — переключаем мгновенно (Zero Latency)
     * и в фоне отправляем фидбек + обновляем хвост очереди.
     */
    fun skipWaveTrack(crossfadeMs: Long = 0L) {
        skipWaveTrackInternal(crossfadeMs = crossfadeMs, recordCurrentInPast = true)
    }

    private fun skipWaveTrackInternal(crossfadeMs: Long = 0L, recordCurrentInPast: Boolean = true) {
        if (!isWaveMode) {
            if (waveTracks.isNotEmpty()) {
                val nextIndex = if (waveCurrentIndex + 1 < waveTracks.size) waveCurrentIndex + 1 else 0
                playWaveTrack(nextIndex, source = TrackPlaySource.NEXT, crossfadeMs = crossfadeMs)
            }
            return
        }

        // Ищем следующий допустимый трек в текущей пачке (пропуская подтверждённые ИИ/дизлайкнутые треки)
        var nextIndex = waveCurrentIndex + 1
        while (nextIndex < waveTracks.size && (isAiConfirmed(waveTracks[nextIndex]) || isTrackDisliked(waveTracks[nextIndex].id))) {
            nextIndex++
        }

        // Если в текущей очереди есть следующий трек — мгновенно переключаем на него (Zero Latency)
        if (nextIndex < waveTracks.size) {
            val oldTrack = currentWaveTrack
            val nextTrack = waveTracks[nextIndex]

            if (recordCurrentInPast && oldTrack != null && wavePastTracks.lastOrNull()?.id != oldTrack.id) {
                wavePastTracks.add(oldTrack)
                if (wavePastTracks.size > 5) {
                    wavePastTracks.removeAt(0)
                }
            }
            waveFutureTracks.clear()

            // 1. Мгновенно запускаем воспроизведение следующего трека
            playWaveTrack(nextIndex, source = TrackPlaySource.NEXT, crossfadeMs = crossfadeMs)

            val radioSessionId = waveRadioSessionId ?: ynisonWaveSessionId
            val batchId = waveBatchId
            if (radioSessionId == null || batchId == null) {
                return
            }

            // 2. В фоне отправляем skip фидбек, отчет /plays и обновляем хвост очереди
            replenishmentJob?.cancel()
            replenishmentJob = scope.launch {
                try {
                    val oldAlbumId = oldTrack?.albums?.firstOrNull()?.id ?: 0
                    val oldTrackIdWithAlbum = "${oldTrack?.id}:$oldAlbumId"
                    val bId = (oldTrack?.let { waveTrackBatchMap[it.id] }) ?: waveBatchId ?: batchId
                    val playedSeconds = ((playbackManager?.positionMs ?: 0L).toDouble() / 1000.0).coerceAtLeast(0.0)
                    val durSeconds = if ((oldTrack?.durationMs ?: 0L) > 0) (oldTrack!!.durationMs.toDouble() / 1000.0) else playedSeconds
                    val startTs = (oldTrack?.let { trackStartTimestamps[it.id] }) ?: currentIsoUtcTimestamp()
                    val playId = (oldTrack?.let { trackPlayIds[it.id] }) ?: generatePlayUuid()

                    // Отправляем /plays для пропущенного трека
                    if (oldTrack != null) {
                        repository.sendPlayReport(
                            trackId = oldTrack.id,
                            albumId = oldAlbumId.toString(),
                            radioSessionId = radioSessionId,
                            batchId = bId,
                            totalPlayedSeconds = playedSeconds,
                            endPositionSeconds = playedSeconds,
                            trackLengthSeconds = durSeconds,
                            startTimestamp = startTs,
                            changeReason = "skip",
                            playId = playId
                        )

                        // Добавляем событие skip в буфер фидбеков (без trackLengthSeconds)
                        pendingWaveFeedbacks.add(
                            RotorFeedbackItem(
                                batchId = bId,
                                trackId = oldTrackIdWithAlbum,
                                eventType = "skip",
                                totalPlayedSeconds = playedSeconds,
                                trackLengthSeconds = null
                            )
                        )
                    }

                    val feedbacksToSend = pendingWaveFeedbacks.toList()
                    pendingWaveFeedbacks.clear()

                    val nextAlbumId = nextTrack.albums.firstOrNull()?.id ?: 0
                    val nextTrackIdWithAlbum = "${nextTrack.id}:$nextAlbumId"
                    val transitionQueue = listOf(nextTrackIdWithAlbum)

                    println("🌊 Волна: отправка ${feedbacksToSend.size} фидбеков (skip: ${oldTrack?.title}), обновляем очередь после ${nextTrack.title}...")
                    val nextResponse = repository.getRotorNextTracks(
                        radioSessionId = radioSessionId,
                        feedbacks = feedbacksToSend,
                        remainingQueue = transitionQueue
                    )

                    waveBatchId = nextResponse.batchId
                    val newTracks = nextResponse.sequence.mapNotNull { it.track }
                    if (shouldSkipAiTracks() && newTracks.isNotEmpty()) {
                        prefetchWaveTracksAi(newTracks)
                    }

                    // Заменяем треки в очереди ПОСЛЕ текущего играющего (waveCurrentIndex)
                    while (waveTracks.size > waveCurrentIndex + 1) {
                        waveTracks.removeLastOrNull() ?: break
                    }
                    val existingIds = waveTracks.map { it.id }.toSet()
                    val pastIds = wavePastTracks.map { it.id }.toSet()
                    val forbiddenIds = buildSet {
                        addAll(existingIds)
                        addAll(pastIds)
                        oldTrack?.let { add(it.id) }
                        add(nextTrack.id)
                    }
                    val filteredNew = newTracks
                        .filter { it.id !in forbiddenIds && !isTrackDisliked(it.id) && !isAiConfirmed(it) }
                        .distinctBy { it.id }
                    val finalNew = if (filteredNew.isNotEmpty()) {
                        filteredNew
                    } else {
                        newTracks
                            .filter { it.id !in existingIds && it.id != oldTrack?.id && it.id != nextTrack.id && !isTrackDisliked(it.id) && !isAiConfirmed(it) }
                            .distinctBy { it.id }
                    }
                    waveTracks.addAll(finalNew)
                    newTracks.forEach { t ->
                        nextResponse.batchId?.let { b -> waveTrackBatchMap[t.id] = b }
                    }
                    nextResponse.sequence.forEach { item ->
                        val t = item.track
                        if (item.liked && t != null) {
                            onTrackLiked?.invoke(t.id)
                        }
                    }
                    println("🌊 Волна: Очередь обновлена новыми рекомендациями (${newTracks.size} шт). Всего в очереди: ${waveTracks.size}")
                    playbackManager?.onQueueUpdated()
                    // Keep a reserve for rapid skips, bounded to one extra request.
                    if (finalNew.size <= 4 && currentWaveTrack?.id == nextTrack.id) {
                        appendWaveBatch(radioSessionId, oldTrack, nextTrack)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    println("WaveManager: Ошибка обновления очереди после skip: ${e.message}")
                }
            }
            return
        }

        // Repeated taps on an empty queue must not restart the same network request.
        if (isWaveLoading && replenishmentJob?.isActive == true) return

        // Если в очереди больше нет следующих треков — проверяем сессию
        val radioSessionId = waveRadioSessionId ?: ynisonWaveSessionId
        val batchId = waveBatchId
        if (radioSessionId == null) {
            println("WaveManager: skipWaveTrack - сессия не готова, перезапускаем")
            loadInitialWave(autoPlay = true, source = TrackPlaySource.NEXT)
            return
        }

        // Показываем загрузку и ждем ответа сервера
        playbackManager?.setLoadingFlags(next = true, prev = false, play = false)
        val current = currentWaveTrack
        if (recordCurrentInPast && current != null && wavePastTracks.lastOrNull()?.id != current.id) {
            wavePastTracks.add(current)
            if (wavePastTracks.size > 5) {
                wavePastTracks.removeAt(0)
            }
        }
        waveFutureTracks.clear()

        replenishmentJob?.cancel()
        replenishmentJob = scope.launch {
            isWaveLoading = true
            try {
                val albumId = current?.albums?.firstOrNull()?.id ?: 0
                val trackIdWithAlbum = "${current?.id}:$albumId"
                val bId = (current?.let { waveTrackBatchMap[it.id] }) ?: waveBatchId ?: batchId ?: ""
                val playedSeconds = ((playbackManager?.positionMs ?: 0L).toDouble() / 1000.0).coerceAtLeast(0.0)
                val durSeconds = if ((current?.durationMs ?: 0L) > 0) (current!!.durationMs.toDouble() / 1000.0) else playedSeconds
                val startTs = (current?.let { trackStartTimestamps[it.id] }) ?: currentIsoUtcTimestamp()
                val playId = (current?.let { trackPlayIds[it.id] }) ?: generatePlayUuid()

                if (current != null) {
                    // Do not block an empty queue on the independent /plays acknowledgement.
                    launch {
                        try {
                            repository.sendPlayReport(
                                trackId = current.id,
                                albumId = albumId.toString(),
                                radioSessionId = radioSessionId,
                                batchId = bId,
                                totalPlayedSeconds = playedSeconds,
                                endPositionSeconds = playedSeconds,
                                trackLengthSeconds = durSeconds,
                                startTimestamp = startTs,
                                changeReason = "skip",
                                playId = playId
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            AppLogger.w("WaveManager", "Не удалось отправить отчёт о пропуске: ${e.message}")
                        }
                    }
                    pendingWaveFeedbacks.add(
                        RotorFeedbackItem(
                            batchId = bId,
                            trackId = trackIdWithAlbum,
                            eventType = "skip",
                            totalPlayedSeconds = playedSeconds,
                            trackLengthSeconds = null
                        )
                    )
                }

                val feedbacksToSend = pendingWaveFeedbacks.toList()
                pendingWaveFeedbacks.clear()

                val transitionQueue = emptyList<String>()

                println("🌊 Волна: очередь пуста, отправка ${feedbacksToSend.size} фидбеков, запрашиваем новую пачку...")
                val nextResponse = repository.getRotorNextTracks(
                    radioSessionId = radioSessionId,
                    feedbacks = feedbacksToSend,
                    remainingQueue = transitionQueue
                )

                waveBatchId = nextResponse.batchId
                waveTracks.clear()
                val newTracks = nextResponse.sequence.mapNotNull { it.track }
                if (shouldSkipAiTracks() && newTracks.isNotEmpty()) {
                    prefetchWaveTracksAi(newTracks)
                }
                val pastIds = wavePastTracks.map { it.id }.toSet()
                val forbiddenIds = buildSet {
                    addAll(pastIds)
                    current?.let { add(it.id) }
                }
                val filteredNew = newTracks
                    .filter { it.id !in forbiddenIds && !isTrackDisliked(it.id) && !isAiConfirmed(it) }
                    .distinctBy { it.id }
                val finalNew = if (filteredNew.isNotEmpty()) {
                    filteredNew
                } else {
                    newTracks
                        .filter { it.id != current?.id && !isTrackDisliked(it.id) && !isAiConfirmed(it) }
                        .distinctBy { it.id }
                }
                waveTracks.addAll(finalNew)
                newTracks.forEach { t ->
                    nextResponse.batchId?.let { b -> waveTrackBatchMap[t.id] = b }
                }
                nextResponse.sequence.forEach { item ->
                    val t = item.track
                    if (item.liked && t != null) {
                        onTrackLiked?.invoke(t.id)
                    }
                }
                waveCurrentIndex = 0
                isWaveMode = true
                println("🌊 Волна: Новая пачка из ${waveTracks.size} треков загружена после skip! Запуск первого трека.")

                if (waveTracks.isNotEmpty()) {
                    playWaveTrack(0, source = TrackPlaySource.NEXT)
                    isWaveLoading = false
                    if (waveTracks.size <= 5 && currentWaveTrack?.id == waveTracks.first().id) {
                        appendWaveBatch(radioSessionId, current, waveTracks.first())
                    }
                } else if (newTracks.isNotEmpty() && shouldSkipAiTracks()) {
                    handleAllRemainingWaveTracksAreAi(source = TrackPlaySource.NEXT, crossfadeMs = 0L, consecutiveBatchSkips = 1)
                } else {
                    playbackManager?.resetLoadingFlags()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.e("WaveManager", "Ошибка при skip в Волне: ${e.message}", e)
                onError?.invoke("Ошибка при skip в Волне: ${e.message}")
                playbackManager?.resetLoadingFlags()
            } finally {
                isWaveLoading = false
            }
        }
    }

    /**
     * 🌊 Обработка естественного окончания трека (Next не нажималась):
     * Если в истории вперед есть треки (пользователь нажимал назад) -> играем следующий из истории.
     * Иначе: если в текущей пачке еще есть треки (1..4) -> играем следующий.
     * Если доиграл 5-й трек -> загружаем новую пачку из 5 треков.
     */
    override fun onWaveTrackFinished(crossfadeMs: Long) {
        if (!isWaveMode) return
        // Доиграл трек из очереди «Далее»: он не относится к Волне, переход определяет очередь.
        if (playbackManager?.isPlayingUpNextTrack == true) {
            println("🌊 Волна: доиграл трек очереди, фидбек Волне не отправляется")
            playbackManager?.playNextTrack(source = TrackPlaySource.PLAY, crossfadeMs = crossfadeMs)
            return
        }

        val current = currentWaveTrack
        if (current != null) recordWaveTrackFinished(current)

        // Очищаем из waveFutureTracks любые вхождения текущего доигравшего трека и отфильтрованных ИИ-треков
        while (waveFutureTracks.isNotEmpty() &&
            (waveFutureTracks.first().id == current?.id || isAiConfirmed(waveFutureTracks.first()) || isTrackDisliked(waveFutureTracks.first().id))
        ) {
            waveFutureTracks.removeAt(0)
        }

        if (waveFutureTracks.isNotEmpty()) {
            val nextTrack = waveFutureTracks.removeAt(0)
            println("🌊 Волна: трек доиграл. Переход к следующему из истории: ${nextTrack.title}")
            playWaveTrackDirect(nextTrack, source = TrackPlaySource.PLAY, crossfadeMs = crossfadeMs)
            return
        }

        if (waveCurrentIndex + 1 < waveTracks.size) {
            var nextIndex = waveCurrentIndex + 1
            while (nextIndex < waveTracks.size &&
                (waveTracks[nextIndex].id == current?.id || isAiConfirmed(waveTracks[nextIndex]) || isTrackDisliked(waveTracks[nextIndex].id))
            ) {
                nextIndex++
            }
            if (nextIndex < waveTracks.size) {
                println("🌊 Волна: трек доиграл. Переходим к следующему треку пачки ($nextIndex/${waveTracks.size})")
                playWaveTrack(nextIndex, source = TrackPlaySource.PLAY, crossfadeMs = crossfadeMs)

                // Проверяем остаток очереди: если осталось <= 4 треков впереди, в фоне дозагружаем следующую пачку
                val remainingAhead = waveTracks.size - (nextIndex + 1)
                if (remainingAhead <= 4) {
                    replenishWaveAhead(current, waveTracks[nextIndex])
                }
                return
            }
        }

        println("🌊 Волна: вся пачка из ${waveTracks.size} треков доиграла. Запрашиваем следующую пачку...")
        loadNextWaveBatchAfterNaturalCompletion(current, crossfadeMs = crossfadeMs)
    }

    /** Следующим играет трек очереди «Далее»: учитываем завершение текущего трека Волны без перехода. */
    override fun reportWaveTrackFinished(trackId: String?) {
        if (!isWaveMode) return
        val current = currentWaveTrack ?: return
        if (trackId != null && !PlaybackQueueManager.isSameTrack(current, trackId)) return
        recordWaveTrackFinished(current)
    }

    private var lastFinishedPlayId: String? = null

    private fun recordWaveTrackFinished(current: FullTrackInfo) {
        if (wavePastTracks.lastOrNull()?.id != current.id) {
            wavePastTracks.add(current)
            if (wavePastTracks.size > 5) {
                wavePastTracks.removeAt(0)
            }
        }

        // Накапливаем фидбек trackFinished для завершившегося трека Волны
        val albumId = current.albums.firstOrNull()?.id ?: 0
        val trackIdWithAlbum = "${current.id}:$albumId"
        val bId = waveTrackBatchMap[current.id] ?: waveBatchId ?: ""
        val playedSec = ((playbackManager?.durationMs ?: 0L).toDouble() / 1000.0).coerceAtLeast(0.0)
        val lengthSec = if (current.durationMs > 0) current.durationMs.toDouble() / 1000.0 else playedSec
        val startTs = trackStartTimestamps[current.id] ?: currentIsoUtcTimestamp()
        val playId = trackPlayIds[current.id] ?: generatePlayUuid()
        val radioSessionId = waveRadioSessionId ?: ynisonWaveSessionId
        // Одно прослушивание учитывается один раз, даже если завершение пришло из нескольких источников.
        if (playId == lastFinishedPlayId) return
        lastFinishedPlayId = playId

        // Отправляем /plays со статусом finish
        if (!radioSessionId.isNullOrBlank() && bId.isNotBlank()) {
            scope.launch {
                repository.sendPlayReport(
                    trackId = current.id,
                    albumId = albumId.toString(),
                    radioSessionId = radioSessionId,
                    batchId = bId,
                    totalPlayedSeconds = playedSec,
                    endPositionSeconds = playedSec,
                    trackLengthSeconds = lengthSec,
                    startTimestamp = startTs,
                    changeReason = "finish",
                    playId = playId
                )
            }
        }

        pendingWaveFeedbacks.add(
            RotorFeedbackItem(
                batchId = bId,
                trackId = trackIdWithAlbum,
                eventType = "trackFinished",
                totalPlayedSeconds = playedSec,
                trackLengthSeconds = lengthSec
            )
        )
    }

    private fun replenishWaveAhead(finishedTrack: FullTrackInfo?, currentPlayingTrack: FullTrackInfo) {
        val radioSessionId = waveRadioSessionId ?: ynisonWaveSessionId ?: return
        if (replenishmentJob?.isActive == true) return
        replenishmentJob = scope.launch {
            // A manual skip replaces this job immediately with its feedback request.
            kotlinx.coroutines.yield()
            appendWaveBatch(radioSessionId, finishedTrack, currentPlayingTrack)
        }
    }

    private suspend fun appendWaveBatch(
        radioSessionId: String,
        finishedTrack: FullTrackInfo?,
        currentPlayingTrack: FullTrackInfo
    ) {
        try {
            val feedbacksToSend = pendingWaveFeedbacks.toList()
            pendingWaveFeedbacks.clear()

            val currentAlbumId = currentPlayingTrack.albums.firstOrNull()?.id ?: 0
            val queueTransition = buildList {
                add("${currentPlayingTrack.id}:$currentAlbumId")
                waveTracks.drop(waveCurrentIndex + 1).forEach { track ->
                    if (track.id != currentPlayingTrack.id) add("${track.id}:${track.albums.firstOrNull()?.id ?: 0}")
                }
            }

            println("🌊 Волна: фоновое пополнение очереди (${feedbacksToSend.size} фидбеков, queue: $queueTransition)...")
            val nextResponse = repository.getRotorNextTracks(
                radioSessionId = radioSessionId,
                feedbacks = feedbacksToSend,
                remainingQueue = queueTransition
            )

            waveBatchId = nextResponse.batchId
            val newTracks = nextResponse.sequence.mapNotNull { it.track }
            if (shouldSkipAiTracks() && newTracks.isNotEmpty()) {
                prefetchWaveTracksAi(newTracks)
            }
            val existingIds = waveTracks.map { it.id }.toSet()
            val pastIds = wavePastTracks.map { it.id }.toSet()
            val forbiddenIds = buildSet {
                addAll(existingIds)
                addAll(pastIds)
                finishedTrack?.let { add(it.id) }
                add(currentPlayingTrack.id)
            }
            val filteredNew = newTracks
                .filter { it.id !in forbiddenIds && !isTrackDisliked(it.id) && !isAiConfirmed(it) }
                .distinctBy { it.id }
            val finalNew = if (filteredNew.isNotEmpty()) {
                filteredNew
            } else {
                newTracks
                    .filter { it.id !in existingIds && it.id != finishedTrack?.id && it.id != currentPlayingTrack.id && !isTrackDisliked(it.id) && !isAiConfirmed(it) }
                    .distinctBy { it.id }
            }
            waveTracks.addAll(finalNew)
            newTracks.forEach { t ->
                nextResponse.batchId?.let { b -> waveTrackBatchMap[t.id] = b }
            }
            nextResponse.sequence.forEach { item ->
                val t = item.track
                if (item.liked && t != null) {
                    onTrackLiked?.invoke(t.id)
                }
            }
            println("🌊 Волна: Очередь успешно пополнена! Всего треков: ${waveTracks.size}")
            playbackManager?.onQueueUpdated()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            println("WaveManager: Ошибка при фоновом пополнении Волны: ${e.message}")
        }
    }

    fun loadNextWaveBatchAfterNaturalCompletion(lastFinishedTrack: FullTrackInfo? = null, crossfadeMs: Long = 0L) {
        if (!isWaveMode) return
        val radioSessionId = waveRadioSessionId ?: ynisonWaveSessionId
        if (radioSessionId == null) {
            loadInitialWave(autoPlay = true, source = TrackPlaySource.PLAY)
            return
        }

        playbackManager?.setLoadingFlags(next = false, prev = false, play = true)
        replenishmentJob?.cancel()
        replenishmentJob = scope.launch {
            isWaveLoading = true
            try {
                val feedbacksToSend = pendingWaveFeedbacks.toList()
                pendingWaveFeedbacks.clear()

                val queueList = emptyList<String>()

                println("🌊 Волна: пачка завершена, отправка ${feedbacksToSend.size} накопленных фидбеков...")
                val nextResponse = repository.getRotorNextTracks(
                    radioSessionId = radioSessionId,
                    feedbacks = feedbacksToSend,
                    remainingQueue = queueList
                )

                waveBatchId = nextResponse.batchId
                waveTracks.clear()
                val newTracks = nextResponse.sequence.mapNotNull { it.track }
                if (shouldSkipAiTracks() && newTracks.isNotEmpty()) {
                    prefetchWaveTracksAi(newTracks)
                }
                val pastIds = wavePastTracks.map { it.id }.toSet()
                val forbiddenIds = buildSet {
                    addAll(pastIds)
                    lastFinishedTrack?.let { add(it.id) }
                }
                val filteredNew = newTracks
                    .filter { it.id !in forbiddenIds && !isTrackDisliked(it.id) && !isAiConfirmed(it) }
                    .distinctBy { it.id }
                val finalNew = if (filteredNew.isNotEmpty()) {
                    filteredNew
                } else {
                    newTracks
                        .filter { it.id != lastFinishedTrack?.id && !isTrackDisliked(it.id) && !isAiConfirmed(it) }
                        .distinctBy { it.id }
                }
                waveTracks.addAll(finalNew)
                newTracks.forEach { t ->
                    nextResponse.batchId?.let { bId -> waveTrackBatchMap[t.id] = bId }
                }
                nextResponse.sequence.forEach { item ->
                    val t = item.track
                    if (item.liked && t != null) {
                        onTrackLiked?.invoke(t.id)
                    }
                }
                waveCurrentIndex = 0
                isWaveMode = true
                println("🌊 Волна: Новая пачка из ${waveTracks.size} треков получена после завершения предыдущей! Запуск.")

                if (waveTracks.isNotEmpty()) {
                    playWaveTrack(0, source = TrackPlaySource.PLAY, crossfadeMs = crossfadeMs)
                } else if (newTracks.isNotEmpty() && shouldSkipAiTracks()) {
                    handleAllRemainingWaveTracksAreAi(source = TrackPlaySource.PLAY, crossfadeMs = crossfadeMs, consecutiveBatchSkips = 1)
                } else {
                    playbackManager?.resetLoadingFlags()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.e("WaveManager", "Ошибка при загрузке следующей пачки Волны: ${e.message}", e)
                onError?.invoke("Ошибка при загрузке следующей пачки Волны: ${e.message}")
                playbackManager?.resetLoadingFlags()
            } finally {
                isWaveLoading = false
            }
        }
    }

    /**
     * 🌊 Отправить фидбек треку Моей волны ("like", "unlike", "dislike")
     */
    fun sendWaveTrackFeedback(eventType: String, track: FullTrackInfo? = currentWaveTrack) {
        if (!isWaveMode || track == null) return
        val radioSessionId = waveRadioSessionId ?: ynisonWaveSessionId ?: return
        val bId = waveTrackBatchMap[track.id] ?: waveBatchId ?: return
        val albumId = track.albums.firstOrNull()?.id ?: 0
        val trackIdWithAlbum = "${track.id}:$albumId"
        val playedSec = ((playbackManager?.getLivePositionMs() ?: playbackManager?.positionMs ?: 0L).toDouble() / 1000.0).coerceAtLeast(0.0)
        val lengthSec = if (track.durationMs > 0) track.durationMs.toDouble() / 1000.0 else null
        scope.launch {
            repository.sendRotorFeedback(
                radioSessionId = radioSessionId,
                batchId = bId,
                trackIdWithAlbum = trackIdWithAlbum,
                eventType = eventType,
                totalPlayedSeconds = playedSec,
                trackLengthSeconds = lengthSec
            )
        }
    }

    /**
     * 💔 Дизлайкнуть текущий трек в Моей волне: отправляет Rotor dislike + /plays skip,
     * удаляет трек из очереди Волны и переходит к следующему.
     */
    fun dislikeCurrentWaveTrack(onNoTrackRemaining: () -> Unit = {}) {
        val current = currentWaveTrack
        if (!isWaveMode || current == null) {
            onNoTrackRemaining()
            return
        }
        val radioSessionId = waveRadioSessionId ?: ynisonWaveSessionId
        val bId = waveTrackBatchMap[current.id] ?: waveBatchId ?: ""
        val albumId = current.albums.firstOrNull()?.id ?: 0
        val trackIdWithAlbum = "${current.id}:$albumId"
        val playedSec = ((playbackManager?.getLivePositionMs() ?: playbackManager?.positionMs ?: 0L).toDouble() / 1000.0).coerceAtLeast(0.0)
        val durSec = if (current.durationMs > 0) current.durationMs.toDouble() / 1000.0 else playedSec
        val startTs = trackStartTimestamps[current.id] ?: currentIsoUtcTimestamp()
        val playId = trackPlayIds[current.id] ?: generatePlayUuid()

        wavePastTracks.removeAll { it.id == current.id }
        waveFutureTracks.removeAll { it.id == current.id }
        val removedIdx = waveTracks.indexOfFirst { it.id == current.id }
        if (removedIdx >= 0) {
            waveTracks.removeAt(removedIdx)
            if (removedIdx < waveCurrentIndex) {
                waveCurrentIndex = (waveCurrentIndex - 1).coerceAtLeast(0)
            }
        }
        waveFutureTracks.removeAll { isTrackDisliked(it.id) }
        waveTracks.removeAll { isTrackDisliked(it.id) }

        if (!radioSessionId.isNullOrBlank() && bId.isNotBlank()) {
            scope.launch {
                repository.sendPlayReport(
                    trackId = current.id,
                    albumId = albumId.toString(),
                    radioSessionId = radioSessionId,
                    batchId = bId,
                    totalPlayedSeconds = playedSec,
                    endPositionSeconds = playedSec,
                    trackLengthSeconds = durSec,
                    startTimestamp = startTs,
                    changeReason = "skip",
                    playId = playId
                )
                repository.sendRotorFeedback(
                    radioSessionId = radioSessionId,
                    batchId = bId,
                    trackIdWithAlbum = trackIdWithAlbum,
                    eventType = "dislike",
                    totalPlayedSeconds = playedSec,
                    trackLengthSeconds = durSec
                )
            }
        }

        if (waveFutureTracks.isNotEmpty()) {
            val nextTrack = waveFutureTracks.removeAt(0)
            playWaveTrackDirect(nextTrack, source = TrackPlaySource.NEXT)
            return
        }

        val targetIndex = waveCurrentIndex.coerceIn(0, (waveTracks.size - 1).coerceAtLeast(0))
        if (waveTracks.isNotEmpty() && targetIndex < waveTracks.size) {
            playWaveTrack(targetIndex, source = TrackPlaySource.NEXT)
            return
        }

        if (radioSessionId != null && getAccessToken().isNotBlank()) {
            playbackManager?.setLoadingFlags(next = true, prev = false, play = false)
            pendingWaveFeedbacks.add(
                RotorFeedbackItem(
                    batchId = bId,
                    trackId = trackIdWithAlbum,
                    eventType = "skip",
                    totalPlayedSeconds = playedSec,
                    trackLengthSeconds = null
                )
            )
            loadNextWaveBatchAfterNaturalCompletion(current)
        } else {
            activeWaveTrack = null
            onNoTrackRemaining()
        }
    }

    /**
     * Проверяет, не является ли текущий активный трек Моей волны ИИ-треком (например, когда ответ Slopless
     * пришёл с небольшой задержкой после начала воспроизведения), и при необходимости пропускает его.
     */
    fun checkActiveWaveTrackAi() {
        if (!isWaveMode || !shouldSkipAiTracks()) return
        if (playbackManager?.isPlayingUpNextTrack == true) return
        val current = currentWaveTrack ?: return
        val activeId = playbackManager?.trackId
        if (activeId != null && !PlaybackQueueManager.isSameTrack(current, activeId)) return
        if (isAiConfirmed(current)) {
            println("🤖 Волна: активный трек ${current.title} определён как ИИ — пропускаем")
            onAiTrackSkipped?.invoke(current)
            skipWaveTrackInternal(crossfadeMs = 0L, recordCurrentInPast = false)
        }
    }

    fun onSkipAiTracksSettingChanged(enabled: Boolean) {
        if (!enabled || !isWaveMode) return
        if (waveTracks.isNotEmpty()) {
            prefetchWaveTracksAi(waveTracks.toList())
        }
        if (playbackManager?.isPlayingUpNextTrack == true) return
        val current = currentWaveTrack ?: return
        val decision = isTrackKnownAi(current)
        if (decision == true) {
            checkActiveWaveTrackAi()
        } else if (decision == null) {
            scope.launch {
                val isAi = try {
                    checkTrackAi(current)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
                if (isAi && shouldSkipAiTracks() && isWaveMode && currentWaveTrack?.id == current.id) {
                    checkActiveWaveTrackAi()
                }
            }
        }
    }

    /**
     * Сбросить режим Волны при запуске трека не из Волны (из поиска или плейлиста).
     */
    fun resetWaveMode() {
        isWaveMode = false
        pendingWavePlayJob?.cancel()
        wavePlayRequestId++
        replenishmentJob?.cancel()
        pendingWaveFeedbacks.clear()
        trackStartTimestamps.clear()
        trackPlayIds.clear()
    }
}
