package io.github.audiz.player

import kotlinx.serialization.encodeToString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.math.BigInteger
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

internal actual fun discoverDesktopPlayers() = flowOf(emptyList<DesktopEndpoint>())

internal actual suspend fun openDesktopLink(endpoint: DesktopEndpoint, confirm: suspend (String) -> Boolean): DesktopLink =
    error("Desktop player control is available on Android")

internal actual suspend fun hostDesktopPlayer(
    state: () -> DesktopState,
    execute: suspend (DesktopRequest) -> Boolean,
    approve: suspend (String) -> Boolean
) = withContext(Dispatchers.IO) {
    val (context, certificate) = desktopTls()
    val address = InetAddress.getByName("0.0.0.0")
    val name = (System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME") ?: "Этот ПК").take(72)
    val id = desktopNonce()
    (context.serverSocketFactory.createServerSocket() as SSLServerSocket).use { server ->
        server.bind(InetSocketAddress(address, 0), 8)
        server.enabledProtocols = server.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
        server.soTimeout = 400
        DatagramSocket(null).use { discovery ->
            discovery.bind(InetSocketAddress(address, DESKTOP_DISCOVERY_PORT))
            discovery.soTimeout = 400
            coroutineScope {
                launch { advertiseDesktop(discovery, id, "Omni · $name", server.localPort) }
                val slots = Semaphore(4)
                val pairing = Semaphore(1)
                while (isActive) {
                    val socket = try {
                        server.accept() as SSLSocket
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    if (!localPeer(socket.inetAddress) || !slots.tryAcquire()) {
                        socket.close()
                        continue
                    }
                    launch {
                        try {
                            socket.use {
                                serveDesktop(it, certificate, pairing, state, execute, approve)
                            }
                        } catch (_: IOException) {
                            // A remote peer disconnected or timed out.
                        } catch (_: IllegalArgumentException) {
                            // Ignore malformed protocol messages.
                        } finally {
                            slots.release()
                        }
                    }
                }
            }
        }
    }
}

private suspend fun advertiseDesktop(socket: DatagramSocket, id: String, name: String, port: Int) {
    val prefix = "$DESKTOP_DISCOVERY_PROTOCOL "
    while (true) {
        currentCoroutineContext().ensureActive()
        val packet = DatagramPacket(ByteArray(96), 96)
        try {
            socket.receive(packet)
        } catch (_: SocketTimeoutException) {
            continue
        }
        val text = packet.data.decodeToString(endIndex = packet.length)
        if (!text.startsWith(prefix) || !localPeer(packet.address)) continue
        val nonce = text.removePrefix(prefix)
        if (nonce.length != 32 || nonce.any { it !in '0'..'9' && it !in 'A'..'F' }) continue
        val reply = desktopJson.encodeToString(DesktopAdvertisement(nonce, id, name, port)).encodeToByteArray()
        try {
            socket.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
        } catch (_: IOException) {
            // The network may have changed between receive and send.
        }
    }
}

private fun localPeer(peer: InetAddress): Boolean = peer is Inet4Address && !peer.isLoopbackAddress &&
    NetworkInterface.getNetworkInterfaces().toList().any { network ->
        network.isUp && !network.isLoopback && network.interfaceAddresses.any { it.containsIpv4(peer) }
    }

private suspend fun serveDesktop(
    socket: SSLSocket,
    certificate: X509Certificate,
    pairing: Semaphore,
    state: () -> DesktopState,
    execute: suspend (DesktopRequest) -> Boolean,
    approve: suspend (String) -> Boolean
) {
    socket.soTimeout = 3500
    socket.startHandshake()
    val wire = DesktopWire(DataInputStream(socket.inputStream), DataOutputStream(socket.outputStream))
    val hello = wire.read()
    val prefix = "$DESKTOP_DISCOVERY_PROTOCOL "
    require(hello.startsWith(prefix) && hello.length == prefix.length + 32)
    if (!pairing.tryAcquire()) return
    val approved = try {
        val challenge = desktopNonce()
        wire.write(challenge)
        val code = desktopPairingCode(certificate, hello.removePrefix(prefix), challenge)
        withContext(Dispatchers.Main) { withTimeoutOrNull(28_000) { approve(code) } == true }
    } finally {
        pairing.release()
    }
    wire.write(if (approved) "approved" else "denied")
    if (!approved) return
    socket.soTimeout = 32_000
    if (wire.read() != "confirmed") return
    socket.soTimeout = 4500
    while (true) {
        currentCoroutineContext().ensureActive()
        val request = wire.receive<DesktopRequest>()
        val reply = withContext(Dispatchers.Main) {
            val accepted = request.action == "state" || withTimeoutOrNull(10_000) { execute(request) } == true
            DesktopReply(accepted, state())
        }
        wire.send(reply)
    }
}

private fun desktopTls(): Pair<SSLContext, X509Certificate> {
    val random = SecureRandom()
    val key = KeyPairGenerator.getInstance("EC").apply { initialize(256, random) }.generateKeyPair()
    val name = X500Name("CN=Omni local playback")
    val now = System.currentTimeMillis()
    val certificate = JcaX509CertificateConverter().getCertificate(
        JcaX509v3CertificateBuilder(
            name, BigInteger(128, random).setBit(127), Date(now - 86_400_000),
            Date(now + 31_536_000_000L), name, key.public
        ).build(JcaContentSignerBuilder("SHA256withECDSA").build(key.private))
    )
    val password = desktopNonce().toCharArray()
    val keys = KeyStore.getInstance("PKCS12").apply {
        load(null, null)
        setKeyEntry("omni", key.private, password, arrayOf(certificate))
    }
    val factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, password) }
    return SSLContext.getInstance("TLS").apply { init(factory.keyManagers, null, random) } to certificate
}
