package io.github.audiz.player

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshotFlow
import io.github.audiz.api.MusicRepository
import io.github.audiz.api.SpeakerState
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.wave.WaveManager
import io.github.audiz.util.AppLogger
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

// Some speakers send an idle frame several seconds before the reported duration.
// An unrelated track outside this interval always returns control to the speaker.
internal fun stationEndTransition(deltaMs: Long?, playing: Boolean, trackId: String?, position: Long): StationTransition {
    if (deltaMs == null || deltaMs !in -6000L..4500L) return StationTransition.RELEASE
    if (!playing || trackId == null || position > 3500) return StationTransition.WAIT
    return StationTransition.ADVANCE
}

internal enum class StationTransition { RELEASE, WAIT, ADVANCE }

internal data class StationQueue(
    val connection: Any,
    val title: String,
    val tracks: List<FullTrackInfo>,
    val index: Int,
    val seeds: List<String>? = null,
    val radioId: String? = null,
    val inserts: UpNextState = UpNextState()
) {
    val current get() = tracks[index]
    val canNext get() = index < tracks.lastIndex || inserts.pending.isNotEmpty()
    val ordered get() = if (inserts.pending.isEmpty()) tracks else
        tracks.take(index + 1) + inserts.pending.map { it.track } + tracks.drop(index + 1)

    fun edit(action: UpNextQueue.() -> Unit): StationQueue {
        val updated = UpNextQueue().apply { restore(inserts); action() }
        return copy(inserts = updated.state)
    }

    /** Reordering across the insertion boundary makes the new order explicit. */
    fun reorder(from: Int, to: Int?): StationQueue {
        val list = ordered.toMutableList()
        if (from <= index || from !in list.indices) return this
        if (to != null && (to <= index || to !in list.indices || from == to)) return this
        val lastInsert = index + inserts.pending.size
        if (from <= lastInsert && (to == null || to <= lastInsert)) {
            val key = inserts.pending[from - index - 1].key
            return edit { if (to == null) remove(key) else move(key, to - from) }
        }
        val track = list.removeAt(from)
        if (to != null) list.add(to, track)
        if (from > lastInsert && (to == null || to > lastInsert)) {
            repeat(inserts.pending.size) { list.removeAt(index + 1) }
            return copy(tracks = list)
        }
        return copy(tracks = list, inserts = inserts.copy(pending = emptyList()))
    }

    fun select(position: Int): StationQueue? {
        if (position !in ordered.indices) return null
        if (position <= index || inserts.pending.isEmpty()) return copy(index = position)
        val count = minOf(position - index, inserts.pending.size)
        val consumed = inserts.pending.take(count).map { it.track }
        return copy(
            tracks = tracks.take(index + 1) + consumed + tracks.drop(index + 1),
            inserts = inserts.copy(pending = inserts.pending.drop(count)),
            index = position
        )
    }
}

/** Glagol accepts one track at a time. Only explicit starts create a phone-controlled queue. */
internal class StationQueues(
    private val scope: CoroutineScope,
    private val devices: PlaybackDevices,
    private val repository: MusicRepository,
    private val wave: WaveManager,
    private val notify: (String) -> Unit
) {
    private val queues = mutableStateMapOf<String, StationQueue>()
    private val commands = mutableStateMapOf<String, Job>()
    private val watchers = mutableMapOf<String, Job>()
    private val seekEnds = mutableMapOf<String, TimeMark>()
    private val refills = mutableMapOf<String, Job>()
    val retainedIds get() = queues.keys.toSet() + commands.keys
    private fun speaker(id: String) = devices.stations[id]?.speaker
    fun queueFor(id: String, state: SpeakerState) = queues[id]?.takeIf { it.matches(state) }
    val selected get() = if (devices.station) queues[devices.selected.id] else null

    fun reset() {
        retainedIds.forEach(::release)
    }

    // A seek into the last seconds can go straight to the next track without a progress frame.
    // Use this hint only when the speaker reports an actual transition.
    fun noteSeek(id: String, live: SpeakerState, position: Long) {
        seekEnds.remove(id)
        val remaining = live.duration - position.coerceIn(0, live.duration)
        if (live.playing && remaining <= 6000 && queueFor(id, live) != null) {
            seekEnds[id] = TimeSource.Monotonic.markNow() + remaining.milliseconds
        }
    }

    fun release(id: String) {
        seekEnds.remove(id)
        commands.remove(id)?.cancel()
        watchers.remove(id)?.cancel()
        refills.remove(id)?.cancel()
        queues.remove(id)
    }

    fun edit(action: UpNextQueue.() -> Unit) {
        val id = devices.selected.id
        val queue = selected ?: return notify("Запустите плейлист или волну со смартфона")
        if (id in commands) return notify("Дождитесь переключения трека")
        queues[id] = queue.edit(action)
    }

    fun reorder(queue: StationQueue, from: Int, to: Int?) {
        val id = devices.selected.id
        if (selected !== queue || id in commands) return
        val updated = queue.reorder(from, to)
        queues[id] = updated
        if (updated.tracks !== queue.tracks) refill(id, updated)
    }

    fun select(index: Int) {
        val queue = selected ?: return
        val next = queue.select(index) ?: return
        play(devices.selected.id, queue) { next }
    }

    fun startList(
        name: String,
        tracks: List<FullTrackInfo>,
        index: Int,
        shuffle: Boolean = false,
        seeds: List<String>? = null,
        radioId: String? = null
    ) {
        val picked = tracks.getOrNull(index) ?: return notify("Трек недоступен на Станции")
        val ordered = if (shuffle) listOf(picked) + (tracks - picked).shuffled() else tracks
        play(devices.selected.id) {
            StationQueue(it.connection, name, ordered, if (shuffle) 0 else index, seeds, radioId)
        }
    }

    fun startWave(name: String?, seeds: List<String>) {
        play(devices.selected.id) { source ->
            val batch = repository.createRotorSession(seeds.ifEmpty { listOf("user:onyourwave") })
            val tracks = wave.filteredTracks(batch)
            check(tracks.isNotEmpty())
            StationQueue(source.connection, name ?: "Моя волна", tracks, 0, seeds, batch.radioSessionId)
        }
    }

    private fun play(
        id: String,
        previous: StationQueue? = null,
        transition: SpeakerState? = null,
        make: suspend (SpeakerState) -> StationQueue
    ) {
        val source = speaker(id) ?: return notify("Нет связи со Станцией")
        if (id in commands) return
        if (previous != null && !previous.matches(source) && source !== transition) return release(id)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val next = withTimeoutOrNull(15000) { make(source) } ?: error("No queue")
                val live = speaker(id) ?: return@launch
                if (live.connection !== source.connection || live.trackId != source.trackId) return@launch
                if (transition != null && !live.playing) return@launch
                val track = next.current.id
                if (previous == null && (track.toLongOrNull() ?: 0L) <= 0L) {
                    notify("Этот трек недоступен на Станции")
                    return@launch
                }
                check(live.playTrack(track))
                val accepted = devices.confirm(id, live, 10000) {
                    it.playing && it.trackId == track
                }
                if (accepted == null) {
                    notify("Станция не подтвердила запуск трека")
                    if (previous != null) release(id)
                    return@launch
                }
                AppLogger.i("StationQueue", "confirmed index=${next.index} size=${next.tracks.size}")
                queues[id] = next
                watch(id)
                if (previous == null && (next.canNext || next.seeds != null)) {
                    notify("Очередь на телефоне. Оставьте приложение подключённым к Станции")
                }
                refill(id, next)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                notify("Не удалось запустить трек на Станции")
                if (previous != null) release(id)
            } finally {
                if (commands[id] === coroutineContext.job) commands.remove(id)
            }
        }
        commands[id] = job
        job.start()
    }

    private fun StationQueue.matches(state: SpeakerState) =
        connection === state.connection && current.id == state.trackId

    private fun watch(id: String) {
        seekEnds.remove(id)
        watchers.remove(id)?.cancel()
        watchers[id] = scope.launch {
            var deadline: TimeMark? = null
            snapshotFlow { if (id in commands) null else queues[id] to speaker(id) }
                .collectLatest { pair ->
                    val (queue, live) = pair ?: return@collectLatest
                    if (queue == null || live == null || queue.connection !== live.connection) {
                        release(id)
                        return@collectLatest
                    }
                    if (queue.matches(live)) {
                        if (live.duration <= 0) return@collectLatest
                        val remaining = live.duration - live.position()
                        if (!live.playing) {
                            // A brief paused frame can also be emitted between tracks.
                            if (remaining > 6000) deadline = null
                            return@collectLatest
                        }
                        deadline = TimeSource.Monotonic.markNow() + remaining.milliseconds
                        delay((remaining - 350).coerceAtLeast(0))
                    } else {
                        val seekDelta = seekEnds[id]?.elapsedNow()?.inWholeMilliseconds
                        val delta = seekDelta?.takeIf { it <= 4500 } ?: deadline?.elapsedNow()?.inWholeMilliseconds
                        val transition = stationEndTransition(delta, live.playing, live.trackId, live.position())
                        AppLogger.i("StationQueue", "transition delta=$delta action=$transition")
                        if (transition != StationTransition.ADVANCE) {
                            // collectLatest cancels this grace period on the next frame.
                            if (transition == StationTransition.WAIT || live.trackId == null) delay(3500)
                            release(id)
                            return@collectLatest
                        }
                    }
                    if (queues[id] !== queue || speaker(id) !== live || id in commands) return@collectLatest
                    val next = queue.select(queue.index + 1)
                    if (next != null) {
                        AppLogger.i("StationQueue", "advance index=${next.index}")
                        play(id, queue, live) { next }
                    } else if (queue.tracks.size > 1 || queue.seeds != null) {
                        if (!live.pause()) notify("Не удалось остановить Станцию в конце очереди")
                    }
                }
        }
    }

    private fun refill(id: String, queue: StationQueue) {
        val seeds = queue.seeds ?: return
        if (queue.tracks.size - queue.index > 4) return
        refills.remove(id)?.cancel()
        refills[id] = scope.launch {
            val recent = queue.tracks.takeLast(50).map { it.id }.toSet()
            for (attempt in 1..3) {
                try {
                    val session = queue.radioId
                    val batch = if (session.isNullOrBlank() || attempt == 3) {
                        repository.createRotorSession(seeds.ifEmpty { listOf("user:onyourwave") })
                    } else {
                        val remaining = queue.tracks.drop(queue.index).map {
                            "${it.id}:${it.albums.firstOrNull()?.id ?: 0}"
                        }
                        repository.getRotorNextTracks(session, emptyList(), remaining)
                    }
                    val tracks = wave.filteredTracks(batch).filterNot { it.id in recent }
                    val current = queues[id] ?: return@launch
                    if (current.tracks !== queue.tracks || current.index != queue.index) return@launch
                    if (tracks.isNotEmpty() && id !in commands) {
                        val trim = (current.index - 50).coerceAtLeast(0)
                        queues[id] = current.copy(
                            tracks = current.tracks.drop(trim) + tracks,
                            index = current.index - trim,
                            radioId = if (batch.terminated) null else batch.radioSessionId ?: session
                        )
                        return@launch
                    }
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                }
                delay(1000L * attempt)
            }
            notify("Не удалось пополнить волну на Станции")
        }
    }
}
