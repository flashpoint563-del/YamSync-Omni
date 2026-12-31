package io.github.audiz.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.github.audiz.AppContextHolder
import io.github.audiz.util.AppLogger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

private fun connectivity() =
    AppContextHolder.appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

internal actual fun discoverDesktopPlayers(): Flow<List<DesktopEndpoint>> = flow {
    val manager = connectivity()
    val seen = mutableMapOf<String, Pair<DesktopEndpoint, Long>>()
    var lastFailure: String? = null
    while (true) {
        val network = manager.lanNetworks().firstOrNull()
        if (network == null) {
            seen.clear()
        } else {
            seen.entries.removeAll { it.value.first.network != network.networkHandle }
            val addresses = manager.getLinkProperties(network)?.linkAddresses.orEmpty()
            val found = try {
                probe(network, addresses.mapNotNull { address ->
                    val ip = address.address as? Inet4Address ?: return@mapNotNull null
                    if (address.prefixLength !in 1..30) return@mapNotNull null
                    val broadcast = ip.address.mapIndexed { i, value ->
                        val hostBits = (8 - (address.prefixLength - i * 8)).coerceIn(0, 8)
                        (value.toInt() or ((1 shl hostBits) - 1)).toByte()
                    }.toByteArray()
                    InetAddress.getByAddress(broadcast)
                }.distinct())
            } catch (e: java.io.IOException) {
                val failure = e.message ?: e::class.simpleName
                if (failure != lastFailure) AppLogger.e("DesktopPlayback", "LAN discovery failed: $failure")
                lastFailure = failure
                emptyList()
            }
            val now = android.os.SystemClock.elapsedRealtime()
            for (endpoint in found) seen[endpoint.id] = endpoint to now
            seen.entries.removeAll { now - it.value.second > 5500 }
        }
        emit(seen.values.map { it.first }.sortedBy { it.name })
        delay(1500)
    }
}.flowOn(Dispatchers.IO)

@Suppress("DEPRECATION")
private fun ConnectivityManager.lanNetworks(): List<Network> =
    (listOfNotNull(activeNetwork) + allNetworks).distinct().filter { network ->
        val capabilities = getNetworkCapabilities(network) ?: return@filter false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
            (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }

private suspend fun probe(network: Network, broadcasts: List<InetAddress>): List<DesktopEndpoint> {
    if (broadcasts.isEmpty()) return emptyList()
    val nonce = desktopNonce()
    val request = "$DESKTOP_DISCOVERY_PROTOCOL $nonce".encodeToByteArray()
    val found = mutableMapOf<String, DesktopEndpoint>()
    DatagramSocket().use { socket ->
        socket.broadcast = true
        // A VPN can disallow selecting its underlying interface. In that case
        // honor the system's default route, including its access rules.
        try { network.bindSocket(socket) } catch (_: java.net.SocketException) { }
        val destinations = broadcasts + InetAddress.getByName("255.255.255.255")
        for (address in destinations.distinct()) {
            try {
                socket.send(DatagramPacket(request, request.size, address, DESKTOP_DISCOVERY_PORT))
            } catch (e: java.io.IOException) {
                if (address == destinations.first()) throw e
            }
        }
        socket.soTimeout = 150
        val end = android.os.SystemClock.elapsedRealtime() + 550
        while (android.os.SystemClock.elapsedRealtime() < end && found.size < 32) {
            currentCoroutineContext().ensureActive()
            val packet = DatagramPacket(ByteArray(1024), 1024)
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) {
                continue
            }
            if (packet.port != DESKTOP_DISCOVERY_PORT || packet.address !is Inet4Address) continue
            val reply = runCatching { desktopJson.decodeFromString<DesktopAdvertisement>(
                packet.data.decodeToString(endIndex = packet.length)
            ) }.getOrNull() ?: continue
            if (reply.nonce != nonce || reply.id.length != 32 || reply.name.length !in 1..80 ||
                reply.port !in 1024..65535) continue
            val ip = packet.address.hostAddress ?: continue
            found[reply.id] = DesktopEndpoint(reply.id, reply.name, ip, reply.port, network.networkHandle)
        }
    }
    return found.values.toList()
}

internal actual suspend fun openDesktopLink(
    endpoint: DesktopEndpoint,
    confirm: suspend (String) -> Boolean
): DesktopLink = coroutineScope {
    val raw = Socket()
    var tls: SSLSocket? = null
    var handedOff = false
    val closeOnCancel = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            if (!handedOff) runCatching { raw.close() }
        }
    }
    try {
        withContext(Dispatchers.IO) {
            val network = connectivity().lanNetworks().firstOrNull { it.networkHandle == endpoint.network }
                ?: error("Local network changed")
            try { network.bindSocket(raw) } catch (_: java.net.SocketException) { }
            raw.connect(InetSocketAddress(endpoint.address, endpoint.port), 2500)
            raw.soTimeout = 3500
            // The desktop certificate is verified out of band by comparing the pairing code.
            // No playback information or commands are sent until the user grants access.
            val trust = object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                    require(chain.size == 1)
                    chain.single().checkValidity()
                }
            }
            val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            val socket = (context.socketFactory.createSocket(raw, endpoint.address, endpoint.port, true) as SSLSocket)
            tls = socket
            socket.enabledProtocols = socket.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
            socket.startHandshake()
            val certificate = socket.session.peerCertificates.single() as X509Certificate
            val wire = DesktopWire(DataInputStream(socket.inputStream), DataOutputStream(socket.outputStream))
            val nonce = desktopNonce()
            wire.write("$DESKTOP_DISCOVERY_PROTOCOL $nonce")
            val challenge = wire.read()
            require(challenge.length == 32)
            val code = desktopPairingCode(certificate, nonce, challenge)
            check(withContext(Dispatchers.Main) { withTimeoutOrNull(28_000) { confirm(code) } } == true)
            socket.soTimeout = 32_000
            check(wire.read() == "approved")
            wire.write("confirmed")
            socket.soTimeout = 14_000
            AndroidDesktopLink(socket, wire)
        }.also { handedOff = true }
    } finally {
        closeOnCancel.cancel()
        if (!handedOff) runCatching { (tls ?: raw).close() }
    }
}

private class AndroidDesktopLink(private val socket: SSLSocket, private val wire: DesktopWire) : DesktopLink {
    override suspend fun exchange(request: DesktopRequest): DesktopReply = withContext(Dispatchers.IO) {
        wire.send(request)
        wire.receive()
    }

    override fun close() { runCatching { socket.close() } }
}

internal actual suspend fun hostDesktopPlayer(
    state: () -> DesktopState,
    execute: suspend (DesktopRequest) -> Boolean,
    approve: suspend (String) -> Boolean
) = Unit
