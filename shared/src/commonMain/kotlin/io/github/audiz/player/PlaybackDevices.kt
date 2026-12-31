package io.github.audiz.player

import androidx.compose.runtime.*
import io.github.audiz.api.*
import io.github.audiz.loadAppConfig
import io.github.audiz.saveAppConfig
import io.github.audiz.models.FullTrackInfo
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

internal enum class DeviceType { LOCAL, TV, STATION, DESKTOP }

internal data class PlaybackDevice(val type: DeviceType, val id: String, val name: String) {
    companion object {
        val local = PlaybackDevice(DeviceType.LOCAL, "local", "Этот телефон")
        fun tv(tv: YnisonTv) = PlaybackDevice(DeviceType.TV, tv.id, tv.name)
        fun station(station: Station) = PlaybackDevice(DeviceType.STATION, station.id, station.name)
    }
}

internal data class PlaybackSession(
    val device: PlaybackDevice,
    val track: FullTrackInfo? = null,
    val artist: String = "",
    val playing: Boolean = false,
    val duration: Long = 0,
    val position: () -> Long = { 0L },
    val queue: List<FullTrackInfo> = emptyList(),
    val index: Int = -1,
    val volume: Float? = null,
    val canNext: Boolean = false,
    val canPrevious: Boolean = false,
    val connected: Boolean = true,
    val tv: YnisonSnapshot? = null,
    val speaker: SpeakerState? = null,
    val desktopConnection: Any? = null
) {
    val trackId get() = track?.id
    val paused get() = !playing
    val canSeek get() = connected && duration > 0 && (device.type != DeviceType.STATION || speaker?.canSeek == true)
    val canTransfer get() = connected && (trackId?.toLongOrNull() ?: 0L) > 0

    fun sameTrack(other: PlaybackSession) = connected && other.connected &&
        device.type == other.device.type && device.id == other.device.id && trackId == other.trackId &&
        (!trackId.isNullOrBlank() || track?.title == other.track?.title) &&
        tv?.connection === other.tv?.connection && speaker?.connection === other.speaker?.connection && desktopConnection === other.desktopConnection

    fun confirmedBy(target: PlaybackSession): Boolean =
        canTransfer && target.connected && target.playing && target.trackId == trackId &&
            (target.device.type != device.type || target.device.id != device.id)

    fun shouldPauseAfterTransfer(live: PlaybackSession, target: PlaybackSession): Boolean =
        playing && live.playing && sameTrack(live) && confirmedBy(target) &&
            !(device.type == DeviceType.TV && target.device.type == DeviceType.TV)
}

internal data class StationStatus(val station: Station, val speaker: SpeakerState? = null, val checking: Boolean = true)

/** One active controller. Discovery and observation never activate or pause a renderer. */
internal class PlaybackDevices(
    private val loadSelection: (String) -> String? = ::loadAppConfig,
    private val saveSelection: (String, String) -> Unit = ::saveAppConfig
) {
    private var accountKey: String? = null
    private var explicit by mutableStateOf<PlaybackDevice?>(null)
    var selected by mutableStateOf(PlaybackDevice.local)
        private set
    var dialogs by mutableIntStateOf(0)
    var generation by mutableIntStateOf(0)
    var destination by mutableStateOf<PlaybackDevice?>(null)
    var message by mutableStateOf<String?>(null)
        private set
    val stations = mutableStateMapOf<String, StationStatus>()
    val remote get() = selected.type != DeviceType.LOCAL
    val station get() = selected.type == DeviceType.STATION

    fun reset() {
        accountKey = null
        explicit = null
        selected = PlaybackDevice.local
        destination = null
        stations.clear()
        message = null
    }

    fun restore(uid: String, stationsSupported: Boolean) {
        val key = "playback_device_$uid"
        accountKey = key
        if (explicit != null) {
            choose(selected)
            return
        }
        val saved = loadSelection(key) ?: return
        val fields = saved.split('|', limit = 3)
        if (fields.size != 3 || fields[1].isBlank()) return
        val type = DeviceType.entries.firstOrNull { it.name == fields[0] } ?: return
        if (type == DeviceType.DESKTOP || (type == DeviceType.STATION && !stationsSupported)) return
        selected = PlaybackDevice(type, fields[1], fields[2])
        explicit = selected
    }

    fun discover(snapshot: YnisonSnapshot?, playingHere: Boolean) {
        if (explicit != null || destination != null) return
        if (playingHere) {
            selected = PlaybackDevice.local
        } else if (snapshot?.active != null && snapshot.trackId != null && !remote) {
            selected = PlaybackDevice.tv(requireNotNull(snapshot.active))
        }
    }

    fun choose(device: PlaybackDevice) {
        selected = device
        explicit = device
        if (device.type != DeviceType.DESKTOP) {
            accountKey?.let { saveSelection(it, "${device.type}|${device.id}|${device.name}") }
        }
    }

    fun selectedTv(snapshot: YnisonSnapshot?): YnisonSnapshot? = snapshot?.takeIf {
        selected.type == DeviceType.TV && it.active?.id == selected.id && it.trackId != null
    }

    suspend fun confirm(
        id: String, source: SpeakerState, timeout: Long = 5000,
        matches: (SpeakerState) -> Boolean
    ): SpeakerState? = withTimeoutOrNull(timeout) {
        snapshotFlow { stations[id]?.speaker }.first { state ->
            state == null || state.connection !== source.connection || (state !== source && matches(state))
        }?.takeIf { it.connection === source.connection }
    }

    suspend fun pauseForTimer(id: String, finishTrack: Boolean): Boolean {
        val initial = stations[id]?.speaker ?: return false
        var live = initial
        while (finishTrack && live.playing && live.duration > 0) {
            val remaining = live.duration - live.position()
            if (remaining <= 850) break
            delay(minOf(1000L, remaining - 850))
            live = stations[id]?.speaker ?: return false
            if (live.connection !== initial.connection || live.trackId != initial.trackId) return false
        }
        if (!live.playing) return true
        return live.pause() && confirm(id, live) { !it.playing } != null
    }

    suspend fun observeStations(directory: StationDirectory, retained: () -> Set<String>) = coroutineScope {
        if (!directory.supported) return@coroutineScope
        val jobs = mutableMapOf<String, Job>()
        snapshotFlow {
            val wanted = retained() + setOfNotNull(
                selected.takeIf { station }?.id,
                destination?.takeIf { it.type == DeviceType.STATION }?.id
            )
            Triple(dialogs > 0, wanted, generation)
        }.collectLatest { (all, wanted) ->
            for (id in jobs.keys.toList()) {
                if (!all && id !in wanted) {
                    jobs.remove(id)?.cancelAndJoin()
                    stations.remove(id)
                }
            }
            if (!all && wanted.isEmpty()) return@collectLatest
            while (isActive) {
                if (stations.isEmpty()) message = "Поиск Яндекс Станций…"
                val devices = try {
                    withTimeoutOrNull(9000) { directory.devices() }
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    null
                }
                if (devices != null) {
                    message = null
                    for (id in jobs.keys.toList()) {
                        if (devices.none { it.id == id }) {
                            jobs.remove(id)?.cancelAndJoin()
                            stations.remove(id)
                        }
                    }
                    for (device in devices.filter { all || it.id in wanted }) {
                        val id = device.id
                        val previous = stations[id]
                        if (jobs[id]?.isActive == true && previous?.speaker != null &&
                            previous.station.sameEndpoint(device)) continue
                        jobs.remove(id)?.cancelAndJoin()
                        stations[id] = StationStatus(device)
                        jobs[id] = launch {
                            try {
                                if (device.hasEndpoint) directory.observe(device).collect { state ->
                                    ensureActive()
                                    stations[id] = StationStatus(device, state, false)
                                }
                            } catch (e: Exception) {
                                currentCoroutineContext().ensureActive()
                            } finally {
                                if (isActive) stations[id] = StationStatus(device, checking = false)
                            }
                        }
                    }
                } else message = "Не удалось обновить Яндекс Станции"
                // Retry failed selected endpoints promptly, even if the socket drops
                // just after the directory has been checked.
                if (wanted.isEmpty()) {
                    delay(60_000)
                } else {
                    withTimeoutOrNull(60_000) {
                        snapshotFlow { wanted.any { stations[it]?.speaker == null } }.first { it }
                        delay(10_000)
                    }
                }
            }
        }
    }
}
