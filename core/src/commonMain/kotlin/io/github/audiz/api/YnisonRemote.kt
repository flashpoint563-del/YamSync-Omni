package io.github.audiz.api

import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlin.random.Random

/** Scoped to a visible player, remote media session or running TV timer. Commands never survive reconnection or a change of target. */
class YnisonRemote(private val repository: MusicRepository, private val now: () -> Long) {
    private val service = YnisonService(repository.context.client)
    private val controller = YnisonService.generateUuid()
    private val state = MutableStateFlow<YnisonSnapshot?>(null)
    val snapshots = state.asStateFlow()
    private val sessionLock = Mutex()
    private var pendingCommands: Channel<Pair<YnisonSnapshot, TvCommand>>? = null

    private var knownDuration: Pair<String, Long>? = null

    fun rememberDuration(id: String, ms: Long) {
        if (ms <= 0 || state.value?.trackId != id) return
        knownDuration = id to ms
        state.value = state.value?.withDuration(id, ms)
    }

    fun send(snapshot: YnisonSnapshot, command: TvCommand) {
        trySend(snapshot, command)
    }

    fun trySend(snapshot: YnisonSnapshot, command: TvCommand): Boolean {
        if (state.value !== snapshot) return false
        return pendingCommands?.trySend(snapshot to command)?.isSuccess == true
    }

    suspend fun observe() = sessionLock.withLock {
        knownDuration = null
        var backoff = 1000L
        while (currentCoroutineContext().isActive) {
            val channel = Channel<Pair<YnisonSnapshot, TvCommand>>(16, BufferOverflow.DROP_OLDEST)
            try {
                val token = repository.getAccessToken().takeIf { it.isNotBlank() } ?: return
                val uid = repository.getUserId() ?: error("No account")
                val redirect = service.getRedirect(token, uid, controller, Random.nextLong(1, Long.MAX_VALUE).toString())
                    ?: error("No redirect")
                service.stateSocket(token, uid, controller, redirect, remote = true) {
                    coroutineScope {
                        val connection = Any()
                        val writer = launch {
                            for ((source, command) in channel) {
                                val latest = state.value ?: continue
                                if (source.active?.id != latest.active?.id) continue
                                if (source.trackId != latest.trackId) continue
                                val editsCurrentQueue = command is TvCommand.EditQueue || command is TvCommand.StartQueue
                                if (editsCurrentQueue &&
                                    (source.queueIds != latest.queueIds || source.queueIndex != latest.queueIndex)) continue
                                val resolved = if (command is TvCommand.Skip) {
                                    val target = latest.queueTracks.getOrNull(latest.queueIndex + command.direction) ?: continue
                                    val duration = withTimeoutOrNull(2000) { metadata(target.id)?.durationMs } ?: 0
                                    val current = state.value ?: continue
                                    if (current.queueIds != latest.queueIds || current.queueIndex != latest.queueIndex ||
                                        current.active?.id != latest.active?.id || current.paused != latest.paused) continue
                                    command.copy(durationMs = duration)
                                } else command
                                val request = latest.request(resolved, controller, now()) ?: continue
                                this@stateSocket.send(Frame.Text(request.toString()))
                            }
                        }
                        try {
                            pendingCommands = channel
                            while (isActive) {
                                val frame = if (state.value == null) {
                                    withTimeout(12_000) { incoming.receive() }
                                } else incoming.receive()
                                if (frame !is Frame.Text) continue
                                val snapshot = YnisonSnapshot.parse(frame.readText(), connection) ?: continue
                                val known = knownDuration
                                state.value = if (known == null) snapshot else snapshot.withDuration(known.first, known.second)
                                if (snapshot.duration > 0) snapshot.trackId?.let { knownDuration = it to snapshot.duration }
                                backoff = 1000L
                            }
                        } finally {
                            writer.cancel()
                        }
                    }
                }
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
            } finally {
                channel.cancel()
                pendingCommands = null
                state.value = null
            }
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(30000L)
        }
    }

    // A timer belongs to the TV selected at start, even if the UI is hidden.
    suspend fun pauseForTimer(target: String, finishTrack: Boolean): Boolean {
        var current = withTimeoutOrNull(12_000) { snapshots.first { it != null } } ?: return false
        if (current.active?.id != target) return false
        val track = current.trackId ?: return false
        if (finishTrack) {
            while (!current.paused && current.trackId == track && current.duration > 0) {
                val remaining = current.duration - current.position()
                if (remaining <= 150) break
                delay(remaining.coerceAtMost(500))
                current = withTimeoutOrNull(12_000) { snapshots.first { it != null } } ?: return false
                if (current.active?.id != target) return false
            }
        }
        if (current.paused) return true
        send(current, TvCommand.Pause(true))
        return withTimeoutOrNull(6000) {
            snapshots.first { it?.active?.id == target && it.paused }
        } != null
    }

    suspend fun metadata(id: String) = try {
        repository.getTracksDetails(listOf(id)).result.firstOrNull()
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        null
    }
}
