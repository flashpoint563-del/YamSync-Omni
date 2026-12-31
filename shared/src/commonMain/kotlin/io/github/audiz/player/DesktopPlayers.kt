package io.github.audiz.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.audiz.models.FullTrackInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlin.time.TimeSource

internal const val DESKTOP_DISCOVERY_PORT = 43786
internal const val DESKTOP_DISCOVERY_PROTOCOL = "OMNI-LAN-1"
internal const val DESKTOP_QUEUE_LIMIT = 200

internal data class DesktopEndpoint(
    val id: String,
    val name: String,
    val address: String,
    val port: Int,
    val network: Long = 0
) {
    val device get() = PlaybackDevice(DeviceType.DESKTOP, id, name)
}

@Serializable
internal data class DesktopRequest(
    val action: String,
    val trackId: String? = null,
    val position: Long = 0,
    val paused: Boolean = false,
    val direction: Int = 0,
    val volume: Float = 0f,
    val tracks: List<FullTrackInfo> = emptyList(),
    val index: Int = 0,
    val seeds: List<String> = emptyList(),
    val title: String? = null,
    val first: Boolean = false
)

@Serializable
internal data class DesktopState(
    val track: FullTrackInfo? = null,
    val artist: String = "",
    val playing: Boolean = false,
    val duration: Long = 0,
    val position: Long = 0,
    val queue: List<FullTrackInfo> = emptyList(),
    val index: Int = -1,
    val volume: Float = 0f,
    val canNext: Boolean = false,
    val canPrevious: Boolean = false,
    val wave: Boolean = false
)

@Serializable
internal data class DesktopReply(val accepted: Boolean, val state: DesktopState? = null)

internal interface DesktopLink {
    suspend fun exchange(request: DesktopRequest): DesktopReply
    fun close()
}

internal expect fun discoverDesktopPlayers(): Flow<List<DesktopEndpoint>>
internal expect suspend fun openDesktopLink(endpoint: DesktopEndpoint, confirm: suspend (String) -> Boolean): DesktopLink
internal expect suspend fun hostDesktopPlayer(
    state: () -> DesktopState,
    execute: suspend (DesktopRequest) -> Boolean,
    approve: suspend (String) -> Boolean
)

internal class DesktopPlayers {
    var endpoints by mutableStateOf(emptyList<DesktopEndpoint>())
    var pairingCode by mutableStateOf<String?>(null)
        private set
    var pairingDevice by mutableStateOf<PlaybackDevice?>(null)
        private set

    private var pairingAnswer by mutableStateOf<CompletableDeferred<Boolean>?>(null)
    val canAnswerPairing get() = pairingAnswer != null

    fun answerPairing(confirmed: Boolean) {
        pairingAnswer?.complete(confirmed)
        pairingAnswer = null
    }

    private val pairing = Mutex()
    private val connections = mutableStateMapOf<String, Connection>()

    private class Connection(val endpoint: DesktopEndpoint, val link: DesktopLink) {
        val lock = Mutex()
        var snapshot by mutableStateOf<DesktopState?>(null)
        var sampledAt = TimeSource.Monotonic.markNow()

        fun update(state: DesktopState) {
            sampledAt = TimeSource.Monotonic.markNow()
            snapshot = state
        }
    }

    val connectedDevices get() = connections.values.map { it.endpoint.device }

    fun state(device: PlaybackDevice): DesktopState? = connections[device.id]?.snapshot

    fun session(device: PlaybackDevice): PlaybackSession {
        val link = connections[device.id] ?: return PlaybackSession(device, connected = false)
        val state = link.snapshot ?: return PlaybackSession(device, connected = false)
        val time = link.sampledAt
        return PlaybackSession(
            device, state.track, state.artist, state.playing, state.duration,
            position = {
                val position = state.position + if (state.playing) time.elapsedNow().inWholeMilliseconds else 0
                position.coerceIn(0, state.duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
            },
            queue = state.queue, index = state.index, volume = state.volume,
            canNext = state.canNext, canPrevious = state.canPrevious,
            desktopConnection = link
        )
    }

    suspend fun connect(device: PlaybackDevice): Boolean = pairing.withLock {
        if (state(device) != null) return true
        val endpoint = endpoints.firstOrNull { it.id == device.id } ?: return false
        pairingDevice = device
        try {
            val link = openDesktopLink(endpoint) { code ->
                val answer = CompletableDeferred<Boolean>()
                pairingAnswer = answer
                pairingCode = code
                try {
                    answer.await()
                } finally {
                    if (pairingAnswer === answer) pairingAnswer = null
                }
            }
            try {
                val state = link.exchange(DesktopRequest("state")).state ?: return false
                connections[device.id] = Connection(endpoint, link).also { it.update(state) }
                true
            } finally {
                if (connections[device.id]?.link !== link) link.close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        } finally {
            pairingCode = null
            pairingDevice = null
            pairingAnswer = null
        }
    }

    suspend fun send(device: PlaybackDevice, request: DesktopRequest): Boolean {
        val live = connections[device.id] ?: return false
        return live.lock.withLock {
            if (connections[device.id] !== live) return false
            try {
                val reply = live.link.exchange(request)
                reply.state?.let(live::update)
                reply.accepted
            } catch (e: CancellationException) {
                disconnect(live)
                throw e
            } catch (_: Exception) {
                disconnect(live)
                false
            }
        }
    }

    private fun disconnect(connection: Connection) {
        if (connections[connection.endpoint.id] !== connection) return
        connections.remove(connection.endpoint.id)
        endpoints = endpoints.filterNot { it.id == connection.endpoint.id }
        connection.link.close()
    }

    fun close() {
        answerPairing(false)
        connections.values.toList().forEach(::disconnect)
    }
}
