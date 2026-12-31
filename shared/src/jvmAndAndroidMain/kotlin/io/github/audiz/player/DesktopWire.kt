package io.github.audiz.player

import kotlinx.serialization.encodeToString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InterfaceAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate

@Serializable
internal data class DesktopAdvertisement(val nonce: String, val id: String, val name: String, val port: Int)

internal val desktopJson = Json { ignoreUnknownKeys = true }

internal class DesktopWire(input: DataInputStream, output: DataOutputStream) {
    private val source = input
    private val sink = output

    fun read(): String {
        val size = source.readInt()
        require(size in 1..524288)
        return ByteArray(size).also(source::readFully).decodeToString()
    }

    fun write(message: String) {
        val bytes = message.encodeToByteArray()
        require(bytes.size in 1..524288)
        sink.writeInt(bytes.size)
        sink.write(bytes)
        sink.flush()
    }

    inline fun <reified T> receive(): T = desktopJson.decodeFromString(read())
    inline fun <reified T> send(value: T) = write(desktopJson.encodeToString(value))
}

internal fun desktopNonce() = ByteArray(16).also(SecureRandom()::nextBytes).hex()

internal fun desktopPairingCode(certificate: X509Certificate, nonce: String, challenge: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(certificate.encoded)
    digest.update(nonce.encodeToByteArray())
    return digest.digest(challenge.encodeToByteArray()).take(8).toByteArray().hex().chunked(4).joinToString(" ")
}

private fun ByteArray.hex() = joinToString("") { "%02X".format(it.toInt() and 255) }

internal fun InterfaceAddress.containsIpv4(peer: InetAddress): Boolean {
    val local = address as? Inet4Address ?: return false
    if (peer !is Inet4Address || networkPrefixLength !in 1..32) return false
    val bits = networkPrefixLength.toInt()
    val a = local.address
    val b = peer.address
    return (0 until (bits + 7) / 8).all { i ->
        val mask = 255 shl (8 - (bits - 8 * i).coerceIn(0, 8))
        ((a[i].toInt() xor b[i].toInt()) and mask) == 0
    }
}
