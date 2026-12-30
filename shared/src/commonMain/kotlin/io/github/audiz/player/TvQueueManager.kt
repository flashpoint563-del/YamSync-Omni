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
    private var owner: String? = null
    private var expected = emptyList<String>()
    private var cursor = -1
    private var window by mutableStateOf<TvQueueWindow?>(null)
    fun tracks(snapshot: YnisonSnapshot) = window?.tracks ?: snapshot.queueTracks
    fun index(snapshot: YnisonSnapshot) = (window?.offset ?: 0) + snapshot.queueIndex
    private var radioId by mutableStateOf<String?>(null)
    var title by mutableStateOf<String?>(null)
        private set
    var seeds by mutableStateOf<List<String>?>(null)
        private set
    val needsConnection get() = radioId != null || window?.let { it.size < it.tracks.size } == true
    private val details = mutableMapOf<String, FullTrackInfo>()

    fun reset() {
        startJob?.cancel()
        clearSource()
        details.clear()
    }

    private fun clearSource() {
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
        if (edits.isLocked) return
        if (owner == null) return
        if (owner != state.active?.id || state.queueIndex !in state.queueIds.indices) return clearSource()
        if (state.queueIds != expected) {
            val adjusted = window?.reconcile(state.queueIds) ?: return clearSource()
            window = adjusted
            expected = state.queueIds
        }
        if (state.queueIndex < cursor) upNext.reset()
        else upNext.state.pending.take(state.queueIndex - cursor).forEach { upNext.remove(it.key) }
        cursor = state.queueIndex
        val pending = upNext.state.pending.map { it.track.id }
        if (pending.isNotEmpty() && expected.drop(cursor + 1).take(pending.size) != pending) upNext.reset()
        val page = window
        if (page != null && page.needsMove(cursor) && refillJob?.isActive != true) {
            refillJob = scope.launch {
                delay(500)
                edits.withLock {
                    val current = selected() ?: return@withLock
                    if (current.queueIds != expected || window != page || !page.needsMove(current.queueIndex)) return@withLock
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
                        cursor = index
                    } else notify("Не удалось продолжить плейлист на ТВ")
                }
            }
            return
        }
        val session = radioId ?: return
        if (state.queueTracks.size - cursor > 5 || refillJob?.isActive == true || state.paused) return
        refillJob = scope.launch {
            try {
                // Let the TV finish publishing its initial queue before appending a Rotor batch.
                delay(2000)
                val live = selected() ?: return@launch
                if (live.active?.id != owner || live.queueIds != expected || live.paused) return@launch
                val remaining = live.queueTracks.drop(live.queueIndex).map { track ->
                    val album = details[track.id]?.albums?.firstOrNull()?.id ?: 0
                    "${track.id}:$album"
                }
                val batch = repository.getRotorNextTracks(session, emptyList(), remaining)
                val tracks = wave.filteredTracks(batch).filterNot { it.id in expected }
                if (tracks.isEmpty()) return@launch
                edits.withLock {
                    val current = selected() ?: return@withLock
                    if (radioId == session && current.active?.id == owner && current.queueIds == expected) {
                        edit(current, expected.size, emptyList(), tracks)
                    }
                }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                notify("Не удалось продолжить волну на ТВ")
            }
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
        val page = window ?: return false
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
                    if (latest.active?.id != current.active?.id) return@launch
                    remote.send(latest, TvCommand.StartQueue(page.page, target))
                    val accepted = withTimeoutOrNull(8000) {
                        remote.snapshots.first { it?.active?.id == current.active?.id && it != null &&
                            it.queueIds == ids && it.queueIndex == target && !it.paused }
                    } ?: error("Unconfirmed queue")
                    clearSource()
                    window = page
                    owner = accepted.active?.id
                    expected = ids
                    cursor = accepted.queueIndex
                    details.clear()
                    tracks.filter { it.artists.isNotEmpty() }.associateByTo(details) { it.id }
                    title = name
                    seeds = sourceSeeds
                    radioId = source.session
                }
                remote.snapshots.value?.let(::onSnapshot)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                notify("Не удалось запустить «$name» на ТВ")
            }
        }
    }

    fun changePending(action: UpNextQueue.() -> Unit) {
        val device = selected()?.active?.id ?: return
        scope.launch {
            edits.withLock {
                val current = remote.snapshots.value ?: return@withLock
                if (current.active?.id != device || selected()?.active?.id != device) return@withLock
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

    private suspend fun edit(current: YnisonSnapshot, offset: Int, remove: List<String>, tracks: List<FullTrackInfo>): Boolean {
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
            remote.snapshots.first { it != null && it.active?.id == current.active?.id && it.queueIds == wanted }
        }
        if (ack == null) {
            notify("ТВ не подтвердил изменение очереди")
            return false
        }
        owner = current.active?.id
        window = window?.edit(offset, remove.size, tracks)
        expected = wanted
        cursor = current.queueIndex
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
