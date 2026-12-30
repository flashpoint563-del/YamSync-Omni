package io.github.audiz.player

import androidx.compose.runtime.*
import io.github.audiz.api.MusicRepository
import io.github.audiz.api.TvCommand
import io.github.audiz.api.YnisonRemote
import io.github.audiz.api.YnisonSnapshot
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.resolvedYandexTrackId
import io.github.audiz.wave.WaveManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Observe a TV queue until the user selects a source. For a phone source the TV receives one page at a time. */
internal class TvQueueManager(
    private val scope: CoroutineScope,
    private val remote: YnisonRemote,
    private val repository: MusicRepository,
    private val wave: WaveManager,
    private val selected: () -> YnisonSnapshot?,
    private val notify: (String) -> Unit
) {
    val upNext = UpNextQueue()
    private val edits = Mutex()
    private var startJob: Job? = null
    private var refillJob: Job? = null
    private var mismatchJob: Job? = null
    private var pendingSnapshot: Job? = null
    private var failedAt: Pair<List<String>, Int>? = null
    private var owner by mutableStateOf<String?>(null)
    private var expected by mutableStateOf(emptyList<String>())
    private var cursor = -1
    private var window by mutableStateOf<TvQueueWindow?>(null)
    private fun matchingWindow(snapshot: YnisonSnapshot) = window?.takeIf {
        snapshot.active?.id == owner && snapshot.queueIds == expected
    }

    fun tracks(snapshot: YnisonSnapshot) = matchingWindow(snapshot)?.tracks ?: snapshot.queueTracks
    fun index(snapshot: YnisonSnapshot) = (matchingWindow(snapshot)?.offset ?: 0) + snapshot.queueIndex
    private var radioId by mutableStateOf<String?>(null)
    var title by mutableStateOf<String?>(null)
        private set
    var seeds by mutableStateOf<List<String>?>(null)
        private set
    val needsConnection get() = seeds != null || window?.let { it.size < it.tracks.size } == true
    private val details = mutableMapOf<String, FullTrackInfo>()

    fun cancelSelection() {
        startJob?.cancel()
    }

    fun rebind(previous: YnisonSnapshot, current: YnisonSnapshot) {
        if (previous.active?.id == owner && current.queueIds == expected && current.trackId == previous.trackId) {
            mismatchJob?.cancel()
            owner = current.active?.id
        }
    }

    suspend fun transfer(
        target: YnisonSnapshot,
        tracks: List<FullTrackInfo>,
        index: Int,
        position: Long,
        name: String,
        sourceSeeds: List<String>?,
        session: String?
    ): Boolean = edits.withLock {
        val page = TvQueueWindow.around(tracks, index)
        val localIndex = index - page.offset
        val ids = page.page.map { it.id }
        val command = TvCommand.StartQueue(page.page, localIndex, startMs = position)
        if (!remote.trySend(target, command)) return@withLock false
        val accepted = remote.snapshots.first {
            it?.connection !== target.connection || it.active?.id != target.active?.id || (it !== target &&
                it.queueIds == ids && it.queueIndex == localIndex && !it.paused)
        } ?: return@withLock false
        if (accepted.connection !== target.connection || accepted.active?.id != target.active?.id) return@withLock false
        adopt(accepted, page, name, sourceSeeds, session)
        true
    }

    private fun adopt(
        accepted: YnisonSnapshot, page: TvQueueWindow, name: String,
        sourceSeeds: List<String>?, session: String?
    ) {
        clearSource("selection")
        window = page
        owner = accepted.active?.id
        expected = accepted.queueIds
        cursor = accepted.queueIndex
        details.clear()
        page.tracks.filter { it.artists.isNotEmpty() }.associateByTo(details) { it.id }
        title = name
        seeds = sourceSeeds
        radioId = session
        log("accepted wave=${seeds != null} session=${radioId != null}")
    }

    fun reset() {
        startJob?.cancel()
        clearSource("account")
        details.clear()
    }

    private fun log(event: String) {
        io.github.audiz.util.AppLogger.i("TvQueue", "$event size=${expected.size} index=$cursor")
    }

    private fun clearSource(reason: String) {
        if (owner != null) log("reset=$reason")
        mismatchJob?.cancel()
        failedAt = null
        refillJob?.cancel()
        radioId = null
        title = null
        seeds = null
        upNext.reset()
        owner = null
        expected = emptyList()
        cursor = -1
        window = null
    }

    fun onSnapshot(state: YnisonSnapshot) {
        if (edits.isLocked) {
            // Coalesce frames received during an edit. The last one can already be
            // the next track, a trimmed page, or a switch to another renderer.
            if (pendingSnapshot?.isActive != true) {
                pendingSnapshot = scope.launch {
                    edits.withLock { /* wait for the pending acknowledgement */ }
                    yield()
                    pendingSnapshot = null
                    remote.snapshots.value?.let(::onSnapshot)
                }
            }
            return
        }
        if (owner == null) return
        // Ynison may publish a partial state or the preceding queue during a handoff.
        // Never send a refill until the device and track list match again.
        val mismatch = when {
            state.active == null -> "missing-device"
            state.active?.id != owner -> "device-changed"
            state.queueIndex !in state.queueIds.indices -> "invalid-index"
            state.queueIds != expected -> "queue-changed"
            else -> null
        }
        if (mismatch != null) {
            if (mismatchJob?.isActive == true) return
            log("checking=$mismatch received=${state.queueIds.size} index=${state.queueIndex}")
            mismatchJob = scope.launch {
                delay(3000)
                edits.withLock {
                    val live = remote.snapshots.value ?: return@withLock
                    val device = live.active ?: return@withLock
                    if (device.id != owner) return@withLock clearSource("device-changed")
                    if (live.queueIndex !in live.queueIds.indices || live.queueIds == expected) return@withLock
                    val adjusted = window?.reconcile(live.queueIds) ?: return@withLock clearSource("queue-changed")
                    log("reconciled received=${live.queueIds.size}")
                    window = adjusted
                    expected = live.queueIds
                }
                remote.snapshots.value?.let(::onSnapshot)
            }
            return
        }
        mismatchJob?.cancel()
        if (state.queueIndex < cursor) upNext.reset()
        else upNext.state.pending.take(state.queueIndex - cursor).forEach { upNext.remove(it.key) }
        cursor = state.queueIndex
        val pending = upNext.state.pending.map { it.track.id }
        if (pending.isNotEmpty() && expected.drop(cursor + 1).take(pending.size) != pending) upNext.reset()
        if (remote.snapshots.value?.active?.id != owner) return
        val page = window
        if (page != null && page.needsMove(cursor) && refillJob?.isActive != true) {
            refillJob = scope.launch {
                delay(500)
                edits.withLock {
                    val current = remote.snapshots.value ?: return@withLock
                    if (current.active?.id != owner || current.queueIds != expected ||
                        window != page || !page.needsMove(current.queueIndex)) return@withLock
                    val nextPage = page.move(current.queueIndex)
                    if (nextPage.offset == page.offset && nextPage.size == page.size) return@withLock
                    val index = page.offset + current.queueIndex - nextPage.offset
                    val ids = nextPage.page.map { it.id }
                    remote.send(current, TvCommand.StartQueue(nextPage.page, index, preservePosition = true))
                    val ack = withTimeoutOrNull(6000) {
                        remote.snapshots.first { it?.active?.id == owner && it?.queueIds == ids }
                    }
                    if (ack != null) {
                        window = nextPage
                        expected = ids
                        cursor = ack.queueIndex
                        log("page confirmed")
                    } else {
                        log("page timeout")
                        notify("Не удалось продолжить очередь на ТВ")
                    }
                }
            }
            return
        }
        val source = seeds ?: return
        if (state.atQueueEnd() || state.paused || state.queueIds.size - cursor > 5 || refillJob?.isActive == true) return
        if (failedAt == (expected to cursor)) return
        refillJob = scope.launch {
            val device = owner
            val original = expected
            fun current() = remote.snapshots.value?.takeIf {
                it.active?.id == device && it.queueIds == original && expected == original &&
                    !it.paused && it.queueIds.size - it.queueIndex <= 5 && !it.atQueueEnd()
            }
            for (attempt in 1..3) {
                delay(1000L * attempt)
                val live = current() ?: return@launch
                try {
                    val session = radioId?.takeIf { it.isNotBlank() }
                    val batch = if (session == null || attempt == 3) {
                        repository.createRotorSession(source.ifEmpty { listOf("user:onyourwave") })
                    } else {
                        val remaining = live.queueIds.drop(live.queueIndex).map { id ->
                            "$id:${details[id]?.albums?.firstOrNull()?.id ?: 0}"
                        }
                        repository.getRotorNextTracks(session, emptyList(), remaining)
                    }
                    val tracks = wave.filteredTracks(batch).filterNot { it.id in original }
                    log("refill attempt=$attempt new=${tracks.size} terminated=${batch.terminated}")
                    if (tracks.isEmpty()) continue
                    edits.withLock {
                        val latest = current() ?: return@launch
                        if (edit(latest, original.size, emptyList(), tracks, silent = true)) {
                            radioId = when {
                                batch.terminated -> null
                                attempt == 3 -> batch.radioSessionId
                                else -> batch.radioSessionId ?: session
                            }
                            failedAt = null
                            log("refill confirmed")
                            return@launch
                        }
                    }
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    log("refill attempt=$attempt error=${e::class.simpleName}")
                }
            }
            val live = current() ?: return@launch
            failedAt = original to live.queueIndex
            notify("Не удалось пополнить волну. Повторим при смене трека")
        }
    }

    fun startPlaylist(
        current: YnisonSnapshot, name: String, tracks: List<FullTrackInfo>, ids: List<String>,
        selectedId: String, shuffle: Boolean
    ) {
        val list = playlist(tracks, ids)
        if (list.none { it.id == selectedId }) {
            notify("Для этого трека нет версии Яндекс Музыки")
            return
        }
        val skipped = maxOf(tracks.size, ids.size) - list.size
        if (skipped > 0) notify("Без идентификатора Яндекс Музыки пропущено треков: $skipped")
        start(current, name, null) {
            val ordered = if (shuffle) {
                val picked = list.first { it.id == selectedId }
                listOf(picked) + (list - picked).shuffled()
            } else list
            Selection(ordered, ordered.indexOfFirst { it.id == selectedId })
        }
    }

    fun selectOutsidePage(current: YnisonSnapshot, id: String): Boolean {
        val page = matchingWindow(current) ?: return false
        if (id in current.queueIds) return false
        val index = page.tracks.indexOfFirst { it.id == id }
        if (index < 0) return false
        start(current, title ?: "Очередь", seeds) { Selection(page.tracks, index, radioId) }
        return true
    }

    fun startWave(current: YnisonSnapshot, name: String?, seeds: List<String>) {
        start(current, name ?: "Моя волна", seeds) {
            val response = repository.createRotorSession(seeds.ifEmpty { listOf("user:onyourwave") })
            Selection(wave.filteredTracks(response), 0, response.radioSessionId)
        }
    }

    private data class Selection(val tracks: List<FullTrackInfo>, val index: Int, val session: String? = null)

    fun resumeWave(current: YnisonSnapshot, index: Int) {
        val tracks = wave.waveTracks.toList()
        if (index !in tracks.indices) return
        start(current, wave.currentWaveTitle ?: "Моя волна", wave.currentWaveSeeds) {
            Selection(tracks, index, wave.waveRadioSessionId)
        }
    }

    private fun start(current: YnisonSnapshot, name: String, sourceSeeds: List<String>?, make: suspend () -> Selection) {
        startJob?.cancel()
        startJob = scope.launch {
            try {
                val source = make()
                val track = source.tracks.getOrNull(source.index) ?: error("Empty queue")
                val tracks = source.tracks.toMutableList()
                if (track.durationMs <= 0) remote.metadata(track.id)?.let { tracks[source.index] = it }
                val page = TvQueueWindow.around(tracks, source.index)
                val target = source.index - page.offset
                val ids = page.page.map { it.id }
                edits.withLock {
                    val latest = selected() ?: return@launch
                    if (latest.connection !== current.connection || latest.active?.id != current.active?.id) return@launch
                    remote.send(latest, TvCommand.StartQueue(page.page, target))
                    val accepted = withTimeoutOrNull(8000) {
                        remote.snapshots.first { it?.connection === current.connection && it.active?.id == current.active?.id &&
                            it.queueIds == ids && it.queueIndex == target && !it.paused }
                    } ?: error("Unconfirmed queue")
                    adopt(accepted, page, name, sourceSeeds, source.session)
                }
                remote.snapshots.value?.let(::onSnapshot)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                notify("Не удалось запустить «$name» на ТВ")
            }
        }
    }

    fun changePending(action: UpNextQueue.() -> Unit) {
        val source = selected() ?: return
        val device = source.active?.id ?: return
        scope.launch {
            edits.withLock {
                val current = remote.snapshots.value ?: return@withLock
                if (current.connection !== source.connection || current.active?.id != device || selected()?.active?.id != device) return@withLock
                val before = upNext.state
                val next = UpNextQueue().apply { restore(before); action() }
                val tracks = next.state.pending.map { it.track }
                if (tracks.any { it.id.toLongOrNull() == null }) {
                    notify("Локальный файл нельзя добавить в очередь ТВ")
                    return@withLock
                }
                if (edit(current, current.queueIndex + 1, before.pending.map { it.track.id }, tracks)) {
                    upNext.restore(next.state)
                    notify("Очередь ТВ обновлена")
                }
            }
        }
    }

    private suspend fun edit(current: YnisonSnapshot, offset: Int, remove: List<String>, tracks: List<FullTrackInfo>, silent: Boolean = false): Boolean {
        val ids = current.queueIds
        if (ids.drop(offset).take(remove.size) != remove) {
            upNext.reset()
            notify("Очередь ТВ изменилась. Повторите действие")
            return false
        }
        val wanted = ids.take(offset) + tracks.map { it.id } + ids.drop(offset + remove.size)
        if (wanted == ids) return true
        remote.send(current, TvCommand.EditQueue(offset, remove, tracks))
        val ack = withTimeoutOrNull(6000) {
            remote.snapshots.first { it?.connection === current.connection && it.active?.id == current.active?.id && it.queueIds == wanted }
        }
        if (ack == null) {
            log("edit timeout wanted=${wanted.size}")
            if (!silent) notify("ТВ не подтвердил изменение очереди")
            return false
        }
        owner = current.active?.id
        window = window?.edit(offset, remove.size, tracks)
        expected = wanted
        cursor = ack.queueIndex
        tracks.associateByTo(details) { it.id }
        return true
    }

    suspend fun enrich(tracks: List<FullTrackInfo>, index: Int, publish: (List<FullTrackInfo>) -> Unit) {
        val ids = tracks.map { it.id }.distinct().filterNot { it in details || it.isBlank() }
        val chunks = ids.chunked(100).sortedBy { if (tracks.getOrNull(index)?.id in it) 0 else 1 }
        fun update() = publish(tracks.map { details[it.id] ?: it })
        update()
        for (chunk in chunks) {
            try {
                val result = repository.getTracksDetails(chunk).result
                currentCoroutineContext().ensureActive()
                result.associateByTo(details) { it.id }
                update()
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
            }
        }
    }

    companion object {
        internal fun playlist(tracks: List<FullTrackInfo>, ids: List<String>): List<FullTrackInfo> {
            val ordered = if (ids.size > tracks.size) {
                val byId = tracks.associateBy { it.id }
                ids.map { raw -> byId[raw] ?: byId[raw.substringBefore(':')] ?: FullTrackInfo(id = raw) }
            } else tracks
            return ordered.mapNotNull { track ->
                val id = track.resolvedYandexTrackId() ?: track.id.substringBefore(':')
                if ((id.toLongOrNull() ?: 0L) <= 0L) null else track.copy(id = id)
            }
        }
    }
}
