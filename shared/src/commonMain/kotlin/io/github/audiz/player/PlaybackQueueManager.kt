package io.github.audiz.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.audiz.AppConfigKeys
import io.github.audiz.loadAppConfig
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.saveAppConfig
import io.github.audiz.synchronized

/**
 * 🔀 Менеджер очереди воспроизведения.
 * Инкапсулирует:
 * - Управление режимом случайного выбора (Shuffle).
 * - Историю воспроизведения (playbackHistory, forwardHistory).
 * - Расчет кандидата на следующий и предыдущий трек.
 * - Планирование предзагрузки следующего трека (plannedNextTrack).
 */
class PlaybackQueueManager {
    companion object {
        const val MAX_HISTORY_SIZE = 100
        const val RECENT_HISTORY_SIZE = 5

        // The wave can still point to the previous song during queue or Auto transitions.
        internal fun matchingWaveTrack(playerId: String?, wave: FullTrackInfo?): FullTrackInfo? =
            wave?.takeIf { playerId == null || isSameTrack(it, playerId) }

        fun isSameTrack(track: FullTrackInfo, targetId: String?): Boolean {
            if (targetId == null) return false
            if (track.id == targetId || track.realId == targetId) return true
            val cleanTarget = targetId.removePrefix("local:").substringBefore(":")
            val cleanTrackId = track.id.removePrefix("local:").substringBefore(":")
            val cleanRealId = track.realId?.removePrefix("local:")?.substringBefore(":")
            return cleanTrackId == cleanTarget || (cleanRealId != null && cleanRealId == cleanTarget)
        }

        fun isSameTrackId(id1: String?, id2: String?): Boolean {
            if (id1 == null || id2 == null) return false
            if (id1 == id2) return true
            val clean1 = id1.removePrefix("local:").substringBefore(":")
            val clean2 = id2.removePrefix("local:").substringBefore(":")
            return clean1 == clean2
        }
    }

    private var _isShuffleEnabled = mutableStateOf(loadAppConfig(AppConfigKeys.PLAYER_SHUFFLE) == "true")
    var isShuffleEnabled: Boolean
        get() = _isShuffleEnabled.value
        set(value) {
            _isShuffleEnabled.value = value
            saveAppConfig(AppConfigKeys.PLAYER_SHUFFLE, value.toString())
        }

    private var _repeatMode = mutableStateOf(
        loadAppConfig(AppConfigKeys.PLAYER_REPEAT_MODE)?.let { raw ->
            RepeatMode3.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
        } ?: RepeatMode3.OFF
    )
    var repeatMode: RepeatMode3
        get() = _repeatMode.value
        set(value) {
            _repeatMode.value = value
            saveAppConfig(AppConfigKeys.PLAYER_REPEAT_MODE, value.name)
        }

    fun toggleRepeatMode(): RepeatMode3 {
        val next = when (repeatMode) {
            RepeatMode3.OFF -> RepeatMode3.ALL
            RepeatMode3.ALL -> RepeatMode3.ONE
            RepeatMode3.ONE -> RepeatMode3.OFF
        }
        repeatMode = next
        return next
    }

    var plannedNextTrack by mutableStateOf<FullTrackInfo?>(null)

    val playbackHistory = mutableListOf<String>()
    val forwardHistory = mutableListOf<String>()

    // 🔀 ID треков, уже сыгравших в текущем цикле перемешивания (True Shuffle)
    val playedInCycleTrackIds = mutableSetOf<String>()

    // ID последнего завершенного трека предыдущего цикла для защиты от повтора на стыке кругов
    var lastCompletedCycleTrackId: String? = null

    fun toggleShuffle(): Boolean {
        isShuffleEnabled = !isShuffleEnabled
        resetShuffleCycle()
        clearForwardHistory()
        return isShuffleEnabled
    }

    fun setShuffle(enabled: Boolean) {
        if (isShuffleEnabled != enabled) {
            isShuffleEnabled = enabled
            resetShuffleCycle()
            clearForwardHistory()
        }
    }

    fun recordPlayed(trackId: String) {
        if (trackId.isBlank()) return
        synchronized(playbackHistory) {
            playbackHistory.add(trackId)
            if (playbackHistory.size > MAX_HISTORY_SIZE) {
                playbackHistory.removeAt(0)
            }
        }
        recordPlayedInCycle(trackId)
    }

    fun recordPlayedInCycle(trackId: String) {
        if (trackId.isBlank()) return
        val clean = trackId.removePrefix("local:")
        playedInCycleTrackIds.add(trackId)
        playedInCycleTrackIds.add(clean)
    }

    fun isTrackPlayedInCycle(track: FullTrackInfo): Boolean {
        val clean = track.id.removePrefix("local:")
        val realClean = track.realId?.removePrefix("local:")
        return playedInCycleTrackIds.contains(track.id) ||
               playedInCycleTrackIds.contains(clean) ||
               (track.realId != null && playedInCycleTrackIds.contains(track.realId)) ||
               (realClean != null && playedInCycleTrackIds.contains(realClean))
    }

    fun resetShuffleCycle() {
        playedInCycleTrackIds.clear()
        lastCompletedCycleTrackId = null
    }

    fun recordForward(trackId: String) {
        if (trackId.isBlank()) return
        synchronized(forwardHistory) {
            forwardHistory.add(trackId)
            if (forwardHistory.size > MAX_HISTORY_SIZE) {
                forwardHistory.removeAt(0)
            }
        }
    }

    fun clearForwardHistory() {
        synchronized(forwardHistory) {
            forwardHistory.clear()
        }
    }

    fun clearAll() {
        synchronized(playbackHistory) { playbackHistory.clear() }
        synchronized(forwardHistory) { forwardHistory.clear() }
        plannedNextTrack = null
        resetShuffleCycle()
    }

    /**
     * Извлечь следующий трек из истории перемотки вперед (если пользователь нажимал ⏮, а затем ⏭).
     */
    fun popNextFromForwardHistory(
        activeId: String?,
        loadedTracks: List<FullTrackInfo>,
        searchTracks: List<FullTrackInfo>,
        isTrackDisliked: (String) -> Boolean = { false },
        isTrackDislikedInfo: ((FullTrackInfo) -> Boolean)? = null
    ): FullTrackInfo? {
        val dislikedCheck: (FullTrackInfo) -> Boolean = isTrackDislikedInfo ?: { isTrackDisliked(it.id) }
        return synchronized(forwardHistory) {
            while (forwardHistory.isNotEmpty()) {
                val nextId = forwardHistory.removeLastOrNull() ?: break
                if (!isSameTrackId(nextId, activeId)) {
                    if (activeId != null) {
                        recordPlayed(activeId)
                    }
                    val foundLoaded = loadedTracks.firstOrNull { isSameTrack(it, nextId) && !dislikedCheck(it) }
                    if (foundLoaded != null) return@synchronized foundLoaded

                    val foundSearch = searchTracks.firstOrNull { isSameTrack(it, nextId) && !dislikedCheck(it) }
                    if (foundSearch != null) return@synchronized foundSearch
                }
            }
            null
        }
    }

    /**
     * Извлечь предыдущий трек из истории воспроизведения (при нажатии ⏮).
     */
    fun popPrevFromPlaybackHistory(
        activeId: String?,
        loadedTracks: List<FullTrackInfo>,
        searchTracks: List<FullTrackInfo>,
        isTrackDisliked: (String) -> Boolean = { false },
        isTrackDislikedInfo: ((FullTrackInfo) -> Boolean)? = null
    ): FullTrackInfo? {
        val dislikedCheck: (FullTrackInfo) -> Boolean = isTrackDislikedInfo ?: { isTrackDisliked(it.id) }
        return synchronized(playbackHistory) {
            while (playbackHistory.isNotEmpty()) {
                val prevId = playbackHistory.removeLastOrNull() ?: break
                if (!isSameTrackId(prevId, activeId)) {
                    if (activeId != null) {
                        recordForward(activeId)
                    }
                    val foundLoaded = loadedTracks.firstOrNull { isSameTrack(it, prevId) && !dislikedCheck(it) }
                    if (foundLoaded != null) return@synchronized foundLoaded

                    val foundSearch = searchTracks.firstOrNull { isSameTrack(it, prevId) && !dislikedCheck(it) }
                    if (foundSearch != null) return@synchronized foundSearch
                }
            }
            null
        }
    }

    /**
     * Неразрушающий просмотр кандидата на предыдущий трек (например, для предзагрузки обложки).
     * В режиме Shuffle смотрит историю прослушивания; в последовательном режиме — предыдущий трек в списке.
     */
    fun peekPrevCandidate(
        activeId: String?,
        loadedTracks: List<FullTrackInfo>,
        searchTracks: List<FullTrackInfo>,
        isTrackDisliked: (String) -> Boolean = { false },
        isTrackDislikedInfo: ((FullTrackInfo) -> Boolean)? = null
    ): FullTrackInfo? {
        val dislikedCheck: (FullTrackInfo) -> Boolean = isTrackDislikedInfo ?: { isTrackDisliked(it.id) }
        if (isShuffleEnabled) {
            val prevFromHistory = synchronized(playbackHistory) {
                for (i in playbackHistory.indices.reversed()) {
                    val prevId = playbackHistory[i]
                    if (!isSameTrackId(prevId, activeId)) {
                        val foundLoaded = loadedTracks.firstOrNull { isSameTrack(it, prevId) && !dislikedCheck(it) }
                        if (foundLoaded != null) return@synchronized foundLoaded
                        val foundSearch = searchTracks.firstOrNull { isSameTrack(it, prevId) && !dislikedCheck(it) }
                        if (foundSearch != null) return@synchronized foundSearch
                    }
                }
                null
            }
            if (prevFromHistory != null) return prevFromHistory
        }
        if (loadedTracks.isNotEmpty()) {
            getPrevFromList(activeId, loadedTracks, isTrackDislikedInfo = dislikedCheck)?.let { return it }
        }
        if (searchTracks.isNotEmpty()) {
            getPrevFromList(activeId, searchTracks, isTrackDislikedInfo = dislikedCheck)?.let { return it }
        }
        return null
    }

    /**
     * Получить список идентификаторов последних воспроизведенных треков (до [limit] штук).
     * Включает текущий активный трек [activeId] (если задан) и предшествующие треки из [playbackHistory].
     * Возвращает уникальные идентификаторы треков в порядке от самых недавних к более ранним.
     */
    fun getRecentTrackIds(activeId: String?, limit: Int = RECENT_HISTORY_SIZE): List<String> {
        val recent = mutableListOf<String>()

        fun addIfNew(id: String?) {
            if (id.isNullOrBlank()) return
            if (recent.none { isSameTrackId(it, id) }) {
                recent.add(id)
            }
        }

        addIfNew(activeId)

        synchronized(playbackHistory) {
            for (i in playbackHistory.indices.reversed()) {
                if (recent.size >= limit) break
                addIfNew(playbackHistory[i])
            }
        }

        return recent
    }

    /**
     * 🔀 Вычисление списка кандидатов для режима перемешивания (Shuffle) без повторов треков (True Shuffle).
     */
    fun getShuffleCandidates(
        activeId: String?,
        tracks: List<FullTrackInfo>,
        isTrackDisliked: (String) -> Boolean = { false },
        isTrackDislikedInfo: ((FullTrackInfo) -> Boolean)? = null
    ): List<FullTrackInfo> {
        val dislikedCheck: (FullTrackInfo) -> Boolean = isTrackDislikedInfo ?: { isTrackDisliked(it.id) }
        val allowed = tracks.filterNot(dislikedCheck)
        return getShuffleCandidatesFromAllowed(activeId, allowed)
    }

    private fun getShuffleCandidatesFromAllowed(
        activeId: String?,
        allowed: List<FullTrackInfo>
    ): List<FullTrackInfo> {
        if (allowed.isEmpty()) return emptyList()
        if (allowed.size <= 1) return allowed

        // Если в сыгранных треках круга нет ни одного трека из переданного списка (пользователь переключил плейлист), сбрасываем круг
        val hasAnyTrackFromCurrentList = allowed.any { isTrackPlayedInCycle(it) }
        if (!hasAnyTrackFromCurrentList && playedInCycleTrackIds.isNotEmpty()) {
            resetShuffleCycle()
        }

        // 1. Фиксируем текущий активный трек в сыгранных текущего круга
        if (activeId != null) {
            recordPlayedInCycle(activeId)
        }

        // 2. Ищем еще не игравшие в текущем круге треки (исключая сыгранные и текущий активный)
        val unplayed = allowed.filter { track ->
            !isTrackPlayedInCycle(track) && !isSameTrack(track, activeId)
        }

        if (unplayed.isNotEmpty()) {
            return unplayed
        }

        // 3. Все треки плейлиста сыграли! Круг завершен.
        lastCompletedCycleTrackId = activeId
        playedInCycleTrackIds.clear()

        val newCycleCandidates = allowed.filter { !isSameTrack(it, lastCompletedCycleTrackId) }
        return if (newCycleCandidates.isNotEmpty()) newCycleCandidates else allowed
    }

    fun hasUnplayedInShuffleCycle(
        activeId: String?,
        tracks: List<FullTrackInfo>,
        isTrackDisliked: (String) -> Boolean = { false },
        isTrackDislikedInfo: ((FullTrackInfo) -> Boolean)? = null
    ): Boolean {
        val dislikedCheck: (FullTrackInfo) -> Boolean = isTrackDislikedInfo ?: { isTrackDisliked(it.id) }
        return tracks.any { !dislikedCheck(it) && !isTrackPlayedInCycle(it) && !isSameTrack(it, activeId) }
    }

    /**
     * Вычисление кандидата на следующий трек в очереди.
     */
    fun calculateNextCandidate(
        activeId: String?,
        isWaveMode: Boolean,
        nextWaveTrack: FullTrackInfo?,
        loadedTracks: List<FullTrackInfo>,
        searchTracks: List<FullTrackInfo>,
        isTrackDisliked: (String) -> Boolean = { false },
        isTrackDislikedInfo: ((FullTrackInfo) -> Boolean)? = null
    ): FullTrackInfo? {
        if (isWaveMode) {
            return nextWaveTrack
        }

        val dislikedCheck: (FullTrackInfo) -> Boolean = isTrackDislikedInfo ?: { isTrackDisliked(it.id) }

        // 1. Проверяем историю вперед
        if (forwardHistory.isNotEmpty()) {
            val candidateId = forwardHistory.lastOrNull { !isSameTrackId(it, activeId) }
            if (candidateId != null) {
                val foundLoaded = loadedTracks.firstOrNull { isSameTrack(it, candidateId) && !dislikedCheck(it) }
                if (foundLoaded != null) return foundLoaded
                val foundSearch = searchTracks.firstOrNull { isSameTrack(it, candidateId) && !dislikedCheck(it) }
                if (foundSearch != null) return foundSearch
            }
        }

        // 2. Текущий плейлист (loadedTracks)
        if (loadedTracks.isNotEmpty()) {
            val allowedLoaded = loadedTracks.filterNot(dislikedCheck)
            if (allowedLoaded.isNotEmpty()) {
                if (isShuffleEnabled) {
                    val candidates = getShuffleCandidatesFromAllowed(activeId, allowedLoaded)
                    val existing = plannedNextTrack
                    if (existing != null && candidates.any { isSameTrack(it, existing.id) }) {
                        return existing
                    }
                    return candidates.randomOrNull() ?: allowedLoaded.firstOrNull { !isSameTrack(it, activeId) }
                } else {
                    val currentIndex = if (activeId != null) allowedLoaded.indexOfFirst { isSameTrack(it, activeId) } else -1
                    if (currentIndex != -1) {
                        for (i in (currentIndex + 1) until allowedLoaded.size) {
                            if (!isSameTrack(allowedLoaded[i], activeId)) return allowedLoaded[i]
                        }
                    }
                    if (currentIndex == -1 || repeatMode == RepeatMode3.ALL) {
                        val candidate = allowedLoaded.firstOrNull { !isSameTrack(it, activeId) }
                        if (candidate != null) return candidate
                    }
                }
            }
        }

        // 3. Результаты поиска
        if (searchTracks.isNotEmpty()) {
            val allowedSearch = searchTracks.filterNot(dislikedCheck)
            if (allowedSearch.isNotEmpty()) {
                if (isShuffleEnabled) {
                    val candidates = getShuffleCandidatesFromAllowed(activeId, allowedSearch)
                    val existing = plannedNextTrack
                    if (existing != null && candidates.any { isSameTrack(it, existing.id) }) {
                        return existing
                    }
                    return candidates.randomOrNull() ?: allowedSearch.firstOrNull { !isSameTrack(it, activeId) }
                } else {
                    val currentIndex = if (activeId != null) allowedSearch.indexOfFirst { isSameTrack(it, activeId) } else -1
                    if (currentIndex != -1) {
                        for (i in (currentIndex + 1) until allowedSearch.size) {
                            if (!isSameTrack(allowedSearch[i], activeId)) return allowedSearch[i]
                        }
                    }
                    val candidate = allowedSearch.firstOrNull { !isSameTrack(it, activeId) }
                    if (candidate != null) return candidate
                }
            }
        }

        return null
    }

    /**
     * Выбрать следующий трек из списка треков (с учетом шаффла или последовательного порядка).
     */
    fun getNextFromList(
        activeId: String?,
        tracks: List<FullTrackInfo>,
        isTrackDisliked: (String) -> Boolean = { false },
        isTrackDislikedInfo: ((FullTrackInfo) -> Boolean)? = null
    ): FullTrackInfo? {
        val dislikedCheck: (FullTrackInfo) -> Boolean = isTrackDislikedInfo ?: { isTrackDisliked(it.id) }
        val allowed = tracks.filterNot(dislikedCheck)
        if (allowed.isEmpty()) return null
        if (isShuffleEnabled) {
            val candidates = getShuffleCandidatesFromAllowed(activeId, allowed)
            return (plannedNextTrack?.takeIf { pt -> candidates.any { isSameTrack(it, pt.id) } })
                ?: candidates.randomOrNull()
                ?: allowed.first()
        } else {
            val currentIndex = if (activeId != null) allowed.indexOfFirst { isSameTrack(it, activeId) } else -1
            return if (currentIndex != -1 && currentIndex < allowed.size - 1) {
                allowed[currentIndex + 1]
            } else {
                allowed.first()
            }
        }
    }

    /**
     * Выбрать предыдущий трек из списка треков (последовательный порядок или возврат к последнему).
     */
    fun getPrevFromList(
        activeId: String?,
        tracks: List<FullTrackInfo>,
        isTrackDisliked: (String) -> Boolean = { false },
        isTrackDislikedInfo: ((FullTrackInfo) -> Boolean)? = null
    ): FullTrackInfo? {
        val dislikedCheck: (FullTrackInfo) -> Boolean = isTrackDislikedInfo ?: { isTrackDisliked(it.id) }
        val allowed = tracks.filterNot(dislikedCheck)
        if (allowed.isEmpty()) return null
        val currentIndex = if (activeId != null) allowed.indexOfFirst { isSameTrack(it, activeId) } else -1
        return if (currentIndex > 0) {
            allowed[currentIndex - 1]
        } else {
            allowed.last()
        }
    }
}
