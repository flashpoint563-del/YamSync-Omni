package io.github.audiz.player

import io.github.audiz.api.averageBitrateKbps
import kotlin.math.roundToInt

internal data class TrackBitrate(
    val averageBps: Long? = null,
    val audioBytes: Long? = null,
    val exactMs: Double? = null,
    val apiKbps: Int? = null
) {
    fun resolve(fileBytes: Long?, durationMs: Long): Int? =
        averageBps?.takeIf { it > 0 }?.let { (it / 1000.0).roundToInt() }?.takeIf { it > 0 }
            ?: averageBitrateKbps(audioBytes, exactMs)
            ?: apiKbps?.takeIf { it > 0 }
            ?: averageBitrateKbps(fileBytes, exactMs ?: durationMs.toDouble())

    fun withHeader(header: TrackBitrate) = copy(
        averageBps = averageBps ?: header.averageBps,
        audioBytes = header.audioBytes ?: audioBytes,
        exactMs = header.exactMs ?: exactMs
    )
}

internal expect fun readTrackHeader(path: String): TrackBitrate?

internal fun parseTrackHeader(bytes: ByteArray, size: Long = bytes.size.toLong()) =
    AudioHeader(size) { offset, count ->
        if (offset + count > bytes.size) null
        else bytes.copyOfRange(offset.toInt(), offset.toInt() + count)
    }.parse()

// Read only structural fields. Skip artwork and media payloads by offset.
internal class AudioHeader(private val size: Long, private val read: (Long, Int) -> ByteArray?) {
    private fun number(at: Long, count: Int = 4): Long? =
        read(at, count)?.fold(0L) { n, b -> (n shl 8) or (b.toLong() and 255) }

    private fun tag(at: Long) = read(at, 4)?.decodeToString()

    fun parse(): TrackBitrate? = when {
        tag(0) == "fLaC" -> flac()
        tag(4) == "ftyp" -> mp4()
        else -> mp3()
    }

    private fun flac(): TrackBitrate? {
        if (number(5, 3) != 34L) return null
        val rate = (number(18, 3) ?: return null) shr 4
        val samples = (number(21, 5) ?: return null) and 0xfffffffffL
        if (rate == 0L || samples == 0L) return null
        var pos = 4L
        repeat(256) {
            val block = number(pos) ?: return null
            pos += 4 + (block and 0xffffff)
            if (pos >= size) return null
            if (block shr 31 != 0L) {
                return TrackBitrate(audioBytes = size - pos, exactMs = samples * 1000.0 / rate)
            }
        }
        return null
    }

    private fun mp3(): TrackBitrate? {
        var start = 0L
        if (tag(0)?.startsWith("ID3") == true) {
            val length = read(6, 4) ?: return null
            if (length.any { it < 0 }) return null
            start = 10 + length.fold(0L) { n, b -> (n shl 7) + b }
        }
        val frame = number(start)?.toInt() ?: return null
        if (frame ushr 21 != 2047 || (frame shr 17 and 3) != 1) return null
        val version = frame shr 19 and 3
        if (version == 1) return null
        val rate = listOf(44100, 48000, 32000).getOrNull(frame shr 10 and 3) ?: return null
        val mono = (frame shr 6 and 3) == 3
        val xing = start + 4 + if (version == 3) (if (mono) 17 else 32) else (if (mono) 9 else 17)
        if (tag(xing) !in listOf("Xing", "Info")) return null
        if (((number(xing + 4) ?: return null) and 3) != 3L) return null
        val frames = number(xing + 8)?.takeIf { it > 0 } ?: return null
        val bytes = number(xing + 12)?.takeIf { it in 1..size - start } ?: return null
        val samples = if (version == 0) 2304 else 1152
        return TrackBitrate(audioBytes = bytes, exactMs = frames * samples * 1000.0 / rate)
    }

    private fun mp4(): TrackBitrate? {
        var duration: Double? = null
        var average: Long? = null
        var payload = 0L
        var tracks = 0
        var audio = false
        var remaining = 512
        fun walk(from: Long, end: Long, depth: Int) {
            var pos = from
            while (depth < 10 && pos <= end - 8 && remaining-- > 0) {
                val length = number(pos) ?: return
                val type = tag(pos + 4) ?: return
                val body = pos + if (length == 1L) 16 else 8
                val span = when (length) {
                    0L -> end - pos
                    1L -> number(pos + 8, 8) ?: return
                    else -> length
                }
                if (span < body - pos || span > end - pos) return
                val next = pos + span
                when (type) {
                    "mdat" -> payload += next - body
                    "trak" -> {
                        tracks++
                        walk(body, next, depth + 1)
                    }
                    "moov", "mdia", "minf", "stbl" -> walk(body, next, depth + 1)
                    "stsd" -> walk(body + 8, next, depth + 1)
                    "mp4a", "fLaC", "alac", "Opus" -> walk(body + 28, next, depth + 1)
                    "btrt" -> average = number(body + 8)?.takeIf { it > 0 }
                    "hdlr" -> if (tag(body + 8) == "soun") audio = true
                    "mdhd" -> {
                        val wide = number(body, 1) == 1L
                        val scaleAt = body + if (wide) 20 else 12
                        val scale = number(scaleAt) ?: return
                        val ticks = number(scaleAt + 4, if (wide) 8 else 4) ?: return
                        if (scale > 0 && ticks > 0 && ticks != 0xffffffffL) duration = ticks * 1000.0 / scale
                    }
                }
                pos = next
            }
        }
        walk(0, size, 0)
        // A shared mdat can also contain video or another audio track.
        if (!audio || tracks != 1) return null
        return TrackBitrate(average, payload.takeIf { it > 0 }, duration)
    }
}
