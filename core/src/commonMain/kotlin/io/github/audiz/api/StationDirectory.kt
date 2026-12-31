package io.github.audiz.api

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.*

class StationDirectory(private val context: ApiSessionContext) {
    private suspend fun request(path: String, station: Station? = null): String {
        val auth = requireNotNull(context.getAuthHeader())
        val response = context.client.get("https://quasar.yandex.net/glagol/$path") {
            header(HttpHeaders.Authorization, auth)
            if (station != null) {
                parameter("device_id", station.id)
                parameter("platform", station.platform)
            }
        }
        check(response.status.isSuccess())
        return response.bodyAsText()
    }

    val supported get() = stationControlSupported

    suspend fun devices(): List<Station> = parse(request("device_list"))

    suspend fun observe(station: Station): Flow<SpeakerState> {
        val response = request("token", station)
        val token = context.json.parseToJsonElement(response).jsonObject["token"]?.jsonPrimitive?.contentOrNull
        return station.connect(requireNotNull(token?.takeIf { it.isNotBlank() }))
    }

    companion object {
        private val models = setOf(
            "yandexstation", "yandexstation_2", "yandexstation_3", "yandexmax",
            "yandexmini", "yandexmini_2", "yandexmini_3", "yandexmicro",
            "yandexlite", "yandexlite_2", "cucumber", "orion"
        )
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        // Bind only the public certificate and routing data. Never log or cache the directory response.
        fun parse(body: String): List<Station> {
            val devices = json.parseToJsonElement(body).jsonObject.getValue("devices").jsonArray
            return devices.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val platform = obj["platform"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                if (platform !in models) return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Яндекс Станция" }
                val certificate = obj["glagol"]?.let { it as? JsonObject }
                    ?.get("security")?.let { it as? JsonObject }?.get("server_certificate")?.jsonPrimitive?.contentOrNull
                val network = (obj["networkInfo"] ?: obj["network_info"]) as? JsonObject
                val addresses = network?.get("ip_addresses") as? JsonArray
                val host = addresses?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.firstOrNull(::privateAddress)
                val port = network?.get("external_port")?.jsonPrimitive?.intOrNull ?: 1961
                Station(id, name, platform, certificate, host, port)
            }.distinctBy { it.id }
        }

        private fun privateAddress(value: String): Boolean {
            val parts = value.split('.')
            if (parts.size != 4 || parts.any { it.toIntOrNull() !in 0..255 || it.toInt().toString() != it }) return false
            return parts[0] == "10" || (parts[0] == "192" && parts[1] == "168") ||
                (parts[0] == "172" && parts[1].toInt() in 16..31)
        }
    }
}

class Station internal constructor(
    val id: String,
    val name: String,
    internal val platform: String,
    internal val certificate: String?,
    internal val host: String?,
    internal val port: Int
) {
    fun sameEndpoint(other: Station) = id == other.id && platform == other.platform &&
        certificate == other.certificate && host == other.host && port == other.port

    val hasEndpoint get() = host != null && !certificate.isNullOrBlank() && port in 1..65535
}

class SpeakerState internal constructor(
    val playing: Boolean,
    val title: String,
    val trackId: String?,
    val artist: String,
    val duration: Long,
    private val progress: Long,
    val volume: Float?,
    val canNext: Boolean,
    val canPrevious: Boolean,
    val connection: Any,
    val coverUri: String?,
    private val send: (String, String?) -> Boolean
) {
    private val received = kotlin.time.TimeSource.Monotonic.markNow()
    fun position(): Long {
        val elapsed = if (playing) received.elapsedNow().inWholeMilliseconds else 0L
        return (progress + elapsed).coerceIn(0L, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
    }

    val canSeek get() = trackId != null && duration > 0
    fun seek(ms: Long) = canSeek && send("rewind", (ms.coerceIn(0, duration) / 1000.0).toString())
    fun setVolume(value: Float) = send("setVolume", value.coerceIn(0f, 1f).toString())
    fun pause() = send("stop", null)
    fun previous() = send("prev", null)
    fun next() = send("next", null)
    fun togglePlayback() = send(if (playing) "stop" else "play", null)
    fun playTrack(id: String) = (id.toLongOrNull() ?: 0L) > 0L && send("playMusic", id)
}

internal expect val stationControlSupported: Boolean

internal expect fun Station.connect(token: String): Flow<SpeakerState>
