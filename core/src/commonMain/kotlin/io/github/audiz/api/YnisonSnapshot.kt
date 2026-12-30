package io.github.audiz.api

import io.github.audiz.models.FullTrackInfo
import kotlinx.serialization.json.*
import kotlin.random.Random
import kotlin.time.TimeMark
import kotlin.time.TimeSource

data class YnisonTv(val id: String, val name: String, val online: Boolean, val volume: Float?)

sealed interface TvCommand {
    data class Pause(val paused: Boolean) : TvCommand
    data class Seek(val ms: Long) : TvCommand
    data class Play(val id: String, val title: String, val albumId: Long?, val durationMs: Long) : TvCommand
    data class StartQueue(
        val tracks: List<FullTrackInfo>,
        val index: Int,
        val preservePosition: Boolean = false,
        val startMs: Long = 0L
    ) : TvCommand
    data class EditQueue(
        val offset: Int,
        val removeIds: List<String>,
        val insert: List<FullTrackInfo>
    ) : TvCommand
    data class Skip(val direction: Int, val durationMs: Long = 0) : TvCommand
    data class Volume(val value: Float) : TvCommand
    data class Activate(val id: String) : TvCommand
}

private fun FullTrackInfo.playable() = buildJsonObject {
    put("playable_id", id)
    put("playable_type", "TRACK")
    put("title", title)
    put("from", "web-playlist")
    albums.firstOrNull()?.id?.takeIf { it > 0 }?.let { put("album_id_optional", it.toString()) }
    putJsonObject("track_info") {}
}

private fun JsonObject.obj(key: String) = this[key] as? JsonObject ?: JsonObject(emptyMap())
private fun JsonObject.value(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.with(key: String, value: JsonElement) = JsonObject(this + (key to value))

/** One authoritative snapshot. progress_ms already includes time since the last action. */
class YnisonSnapshot private constructor(
    private val root: JsonObject,
    private val received: TimeMark = TimeSource.Monotonic.markNow(),
    fallbackDuration: Long = 0L,
    val connection: Any = Any()
) {
    private val player = root.obj("player_state")
    private val status = player.obj("status")
    private val queue = player.obj("player_queue")
    private val items = queue["playable_list"] as? JsonArray ?: JsonArray(emptyList())
    private val index = queue.value("current_playable_index")?.toIntOrNull() ?: -1
    private val item = items.getOrNull(index) as? JsonObject
    val trackId = item?.value("playable_id")?.substringBefore(':')?.takeIf { it.isNotBlank() }
    val title = item?.value("title").orEmpty()
    val duration = status.value("duration_ms")?.toLongOrNull()?.takeIf { it > 0 } ?: fallbackDuration
    fun withDuration(id: String, ms: Long): YnisonSnapshot =
        if (trackId == id && duration == 0L && ms > 0) YnisonSnapshot(root, received, ms, connection) else this
    val paused = status.value("paused") != "false"
    private val progress = status.value("progress_ms")?.toLongOrNull() ?: 0L
    private val speed = status.value("playback_speed")?.toDoubleOrNull() ?: 1.0
    val isWave = queue.obj("queue")["wave_queue"] is JsonObject ||
        !queue.obj("adding_options_optional").obj("radio_options").value("session_id").isNullOrBlank()
    val queueIndex get() = index
    val queueTracks by lazy {
        items.map { entry ->
            val track = entry as? JsonObject
            val id = track?.value("playable_id")?.substringBefore(':').orEmpty()
            FullTrackInfo(id = id, title = track?.value("title").orEmpty().ifBlank { id })
        }
    }
    val queueIds by lazy { queueTracks.map { it.id } }
    val canNext = index >= 0 && index < items.lastIndex
    val canPrevious = index > 0
    val televisions = (root["devices"] as? JsonArray).orEmpty().mapNotNull { element ->
        val device = element as? JsonObject ?: return@mapNotNull null
        val info = device.obj("info")
        val id = info.value("device_id") ?: return@mapNotNull null
        if (info.value("type") !in setOf("WEB_TV", "ANDROID_TV", "TV") || device.value("is_shadow") == "true" ||
            device.obj("capabilities").value("can_be_player") == "false") return@mapNotNull null
        YnisonTv(
            id, info.value("title")?.takeIf { it.isNotBlank() } ?: info.value("app_name") ?: "TV",
            device.value("is_offline") != "true",
            (device.obj("volume_info").value("volume") ?: device.value("volume"))?.toFloatOrNull()?.coerceIn(0f, 1f)
        )
    }
    private val activeId = root.value("active_device_id_optional")
    val active = televisions.firstOrNull { it.id == activeId && it.online }

    fun position(elapsedMs: Long = received.elapsedNow().inWholeMilliseconds): Long {
        val delta = if (paused) 0L else (elapsedMs * speed).toLong()
        return (progress + delta).coerceIn(0L, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
    }

    fun atQueueEnd(elapsedMs: Long = received.elapsedNow().inWholeMilliseconds): Boolean =
        trackId != null && !canNext && duration > 0 && position(elapsedMs) >= duration

    fun remainingToQueueEnd(): Long? {
        if (paused || trackId == null || canNext || duration <= 0 || speed <= 0) return null
        return kotlin.math.ceil((duration - position()) / speed).toLong()
    }

    fun request(command: TvCommand, controller: String, now: Long): JsonObject? {
        val tv = active
        if (command !is TvCommand.Activate && tv == null) return null
        if (trackId == null && command !is TvCommand.Activate && command !is TvCommand.StartQueue) return null
        if (command is TvCommand.Activate && televisions.none { it.online && it.id == command.id }) return null
        if (command is TvCommand.Play && (command.id.toLongOrNull() ?: 0) <= 0L) return null
        if (command is TvCommand.Skip && (command.direction !in listOf(-1, 1) ||
                index + command.direction !in items.indices)) return null
        fun invalid(track: FullTrackInfo) = (track.id.toLongOrNull() ?: 0) <= 0
        if (command is TvCommand.StartQueue &&
            (command.index !in command.tracks.indices || command.tracks.any(::invalid) ||
                (command.preservePosition && command.tracks[command.index].id != trackId))) return null
        if (command is TvCommand.EditQueue &&
            (command.offset !in (index + 1)..items.size || command.insert.any(::invalid) ||
                queueIds.drop(command.offset).take(command.removeIds.size) != command.removeIds)) return null
        fun version() = buildJsonObject {
            put("device_id", controller)
            put("version", Random.nextLong(1, Long.MAX_VALUE).toString())
            put("timestamp_ms", now.toString())
        }
        fun updatedStatus(ms: Long, pause: Boolean) = status
            .with("duration_ms", JsonPrimitive(duration.toString()))
            .with("progress_ms", JsonPrimitive(ms.toString()))
            .with("paused", JsonPrimitive(pause))
            .with("version", version())

        return buildJsonObject {
            put("rid", YnisonService.generateUuid())
            put("player_action_timestamp_ms", now.toString())
            put("activity_interception_type", "DO_NOT_INTERCEPT_BY_DEFAULT")
            when (command) {
                is TvCommand.Activate -> {
                    putJsonObject("update_active_device") { put("device_id_optional", command.id) }
                }
                is TvCommand.Volume -> putJsonObject("update_volume_info") {
                    put("device_id", tv!!.id)
                    putJsonObject("volume_info") {
                        put("volume", command.value.coerceIn(0f, 1f))
                        put("version", version())
                    }
                }
                is TvCommand.StartQueue -> {
                    // A phone selection must not inherit the previous TV radio session or its recommendations.
                    val selected = command.tracks[command.index]
                    val replacement = buildJsonObject {
                        put("entity_type", "VARIOUS")
                        put("entity_id", "")
                        put("entity_context", "BASED_ON_ENTITY_BY_DEFAULT")
                        put("current_playable_index", command.index)
                        put("playable_list", JsonArray(command.tracks.map { it.playable() }))
                        putJsonObject("options") { put("repeat_mode", "NONE") }
                        put("version", version())
                    }
                    val start = if (command.preservePosition) updatedStatus(position(), paused)
                    else updatedStatus(command.startMs.coerceIn(0, selected.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE), false)
                        .with("duration_ms", JsonPrimitive(selected.durationMs.toString()))
                    putJsonObject("update_player_state") {
                        putJsonObject("player_state") {
                            put("player_queue", replacement)
                            put("status", start)
                        }
                    }
                }
                is TvCommand.EditQueue -> {
                    val list = items.toMutableList()
                    list.subList(command.offset, command.offset + command.removeIds.size).clear()
                    list.addAll(command.offset, command.insert.map { it.playable() })
                    val updated = queue.with("playable_list", JsonArray(list)).with("version", version())
                    putJsonObject("update_player_state") {
                        put("player_state", player.with("player_queue", updated)
                            .with("status", updatedStatus(position(), paused)))
                    }
                }
                is TvCommand.Play -> {
                    // Reuse a queued track, or insert just after the current item without
                    // borrowing its album, radio batch or recommendations.
                    val existing = items.indexOfFirst {
                        (it as? JsonObject)?.value("playable_id")?.substringBefore(':') == command.id
                    }
                    val target = if (existing >= 0) existing else index + 1
                    val list = if (existing >= 0) items else JsonArray(items.toMutableList().apply {
                        add(target, buildJsonObject {
                            put("playable_id", command.id)
                            put("playable_type", "TRACK")
                            put("title", command.title)
                            put("from", "web-search-track")
                            command.albumId?.takeIf { it > 0 }?.let { put("album_id_optional", it.toString()) }
                            putJsonObject("track_info") {}
                        })
                    })
                    val updated = queue.with("playable_list", list)
                        .with("current_playable_index", JsonPrimitive(target))
                        .with("version", version())
                    val start = updatedStatus(0, false)
                        .with("duration_ms", JsonPrimitive(command.durationMs.coerceAtLeast(0).toString()))
                    putJsonObject("update_player_state") {
                        put("player_state", player.with("player_queue", updated).with("status", start))
                    }
                }
                is TvCommand.Skip -> {
                    val target = index + command.direction
                    val nextQueue = queue.with("current_playable_index", JsonPrimitive(target))
                        .with("version", version())
                    putJsonObject("update_player_state") {
                        put("player_state", player.with("player_queue", nextQueue)
                            .with("status", updatedStatus(0, paused).with("duration_ms", JsonPrimitive(command.durationMs.toString()))))
                    }
                }
                is TvCommand.Pause, is TvCommand.Seek -> putJsonObject("update_playing_status") {
                    val ms = (command as? TvCommand.Seek)?.ms?.coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE) ?: position()
                    put("playing_status", updatedStatus(ms, (command as? TvCommand.Pause)?.paused ?: paused))
                }
            }
        }
    }

    companion object {
        fun parse(text: String, connection: Any = Any()): YnisonSnapshot? {
            val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
            return if ("devices" in root && "player_state" in root) YnisonSnapshot(root, connection = connection) else null
        }
    }
}
