package io.github.audiz.api

import java.net.Proxy
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.*
import okhttp3.*

private class StationTrust(private val pinned: X509Certificate) : X509TrustManager {
    override fun getAcceptedIssuers() = arrayOf(pinned)
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
        throw CertificateException("Client certificates not supported")
    }
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        if (chain.firstOrNull() != pinned) throw CertificateException("Unexpected speaker certificate")
    }
}

internal actual val stationControlSupported = true

internal actual fun Station.connect(token: String): Flow<SpeakerState> = callbackFlow {
    require(hasEndpoint)
    val pinned = CertificateFactory.getInstance("X.509")
        .generateCertificate(requireNotNull(certificate).byteInputStream()) as X509Certificate
    val trust = StationTrust(pinned)
    val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
    val client = OkHttpClient.Builder()
        .sslSocketFactory(tls.socketFactory, trust)
        .hostnameVerifier { address, session -> address == host && session.peerCertificates.firstOrNull() == pinned }
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(3, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()
    val request = Request.Builder().url("wss://$host:$port/").build()
    fun WebSocket.command(command: String, trackId: String? = null) = send(buildJsonObject {
        put("conversationToken", token)
        put("id", UUID.randomUUID().toString())
        put("sentTime", System.currentTimeMillis())
        putJsonObject("payload") {
            put("command", command)
            if (command == "setVolume") {
                put("volume", requireNotNull(trackId).toFloat())
            } else if (command == "rewind") {
                put("position", requireNotNull(trackId).toDouble())
            } else if (trackId != null) {
                put("type", "track")
                put("id", trackId)
            }
        }
    }.toString())
    val connection = Any()
    val socket = client.newWebSocket(request, object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.command("ping")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val result = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
            val state = result["state"] as? JsonObject ?: return
            val player = state["playerState"] as? JsonObject
            val title = (player?.get("title") as? JsonPrimitive)?.contentOrNull.orEmpty()
            val playing = (state["playing"] as? JsonPrimitive)?.booleanOrNull == true
            fun field(key: String) = player?.get(key) as? JsonPrimitive
            fun millis(key: String) = ((field(key)?.doubleOrNull ?: 0.0) * 1000).toLong().coerceAtLeast(0)
            val id = field("id")?.contentOrNull?.substringBefore(':')?.takeIf {
                field("type")?.contentOrNull.equals("track", ignoreCase = true) && (it.toLongOrNull() ?: 0L) > 0
            }
            val cover = ((player?.get("extra") as? JsonObject)?.get("coverURI") as? JsonPrimitive)
                ?.contentOrNull?.removePrefix("https://")?.takeIf { it.startsWith("avatars.yandex.net/") ||
                    it.startsWith("avatars.mds.yandex.net/") }
            trySend(SpeakerState(
                playing, title, id, field("subtitle")?.contentOrNull.orEmpty(),
                millis("duration"), millis("progress"), (state["volume"] as? JsonPrimitive)?.floatOrNull,
                field("hasNext")?.booleanOrNull == true, field("hasPrev")?.booleanOrNull == true, connection, cover
            ) { command, value -> webSocket.command(command, value) })
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { channel.close() }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { channel.close() }
    })
    awaitClose { socket.cancel() }
}
