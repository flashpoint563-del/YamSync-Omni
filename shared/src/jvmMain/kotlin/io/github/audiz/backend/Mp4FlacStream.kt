package io.github.audiz.backend

import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.SequenceInputStream
import java.nio.ByteBuffer

// The streaming service puts FLAC frames in MP4 chunks interleaved with fragment headers.
// Only the movie index is buffered. Chunk offsets are absolute in the original response.
private const val MAX_INDEX_BYTES = 16 * 1024 * 1024

private fun ByteBuffer.boxes(type: String, start: Int = 0): Sequence<ByteBuffer> = sequence {
    var offset = start
    while (offset <= limit() - 8) {
        val size = getInt(offset)
        require(size in 8..(limit() - offset)) { "Invalid MP4 box" }
        if (getInt(offset + 4) == fourCC(type)) yield(slice(offset + 8, size - 8))
        offset += size
    }
}

private fun fourCC(type: String) = ByteBuffer.wrap(type.toByteArray(Charsets.US_ASCII)).int

private class FlacTrack(val table: ByteBuffer, val config: ByteBuffer, val indexEnd: Long)

private fun DataInputStream.flacTrack(): FlacTrack? {
    var position = 0L
    while (position < MAX_INDEX_BYTES) {
        val size = readInt()
        val type = readInt()
        if (size < 8 || size > MAX_INDEX_BYTES - position) return null
        position += size
        if (type != fourCC("moov")) {
            if (type == fourCC("mdat")) return null
            skipNBytes((size - 8).toLong())
            continue
        }
        val movie = ByteBuffer.wrap(ByteArray(size - 8).also { readFully(it) })
        val tables = movie.boxes("trak").flatMap { it.boxes("mdia") }
            .flatMap { it.boxes("minf") }.flatMap { it.boxes("stbl") }
        for (table in tables) {
            val config = table.boxes("stsd").flatMap { it.boxes("fLaC", 8) }
                .flatMap { it.boxes("dfLa", 28) }.firstOrNull() ?: continue
            return FlacTrack(table, config, position)
        }
        return null
    }
    return null
}

internal fun File.hasMp4FlacTrack(): Boolean = try {
    inputStream().buffered().use { DataInputStream(it).flacTrack() != null }
} catch (_: java.io.IOException) {
    false
} catch (_: IllegalArgumentException) {
    false
}

internal fun InputStream.flacFrames(): InputStream {
    val input = DataInputStream(buffered())
    input.mark(8)
    input.readInt()
    val mp4 = input.readInt() == fourCC("ftyp")
    input.reset()
    if (!mp4) return input
    val track = requireNotNull(input.flacTrack()) { "Missing MP4 FLAC track" }
    val config = track.config
    require(config.remaining() >= 42)
    // Replace the FullBox version/flags with the native FLAC marker.
    config.putInt(0, fourCC("fLaC"))
    val header = ByteArray(config.remaining()).also { config.get(it) }
    return SequenceInputStream(header.inputStream(), FlacChunks(input, track))
}

private class FlacChunks(private val input: DataInputStream, track: FlacTrack) : InputStream() {
    private val offsets = track.table.boxes("stco").firstOrNull()
    private val positions = offsets ?: track.table.boxes("co64").first()
    private val sizes = track.table.boxes("stsz").first()
    private val mapping = track.table.boxes("stsc").first()
    private var position = track.indexEnd
    private var chunk = 0
    private var sample = 0
    private var entry = 0
    private var remaining = 0L

    private fun nextChunk(): Boolean {
        if (chunk >= positions.getInt(4)) return false
        val offset = if (offsets != null) {
            positions.getInt(8 + chunk * 4).toLong() and 0xffffffffL
        } else {
            positions.getLong(8 + chunk * 8)
        }
        require(offset >= position) { "Non-sequential FLAC chunks" }
        input.skipNBytes(offset - position)
        position = offset
        chunk++
        // stsc groups consecutive chunks with the same sample count (one-based).
        if (entry + 1 < mapping.getInt(4) && mapping.getInt(8 + (entry + 1) * 12) == chunk) entry++
        val count = mapping.getInt(12 + entry * 12)
        require(count > 0 && count <= sizes.getInt(8) - sample)
        val fixedSize = sizes.getInt(4)
        if (fixedSize > 0) {
            remaining = fixedSize.toLong() * count
        } else {
            repeat(count) { remaining += sizes.getInt(12 + (sample + it) * 4) }
        }
        sample += count
        require(remaining > 0)
        return true
    }

    override fun read(bytes: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (remaining == 0L && !nextChunk()) return -1
        val read = input.read(bytes, off, minOf(remaining, len.toLong()).toInt())
        if (read < 0) throw EOFException("Incomplete MP4 audio chunk")
        remaining -= read
        position += read
        return read
    }

    override fun read(): Int {
        val byte = ByteArray(1)
        return if (read(byte, 0, 1) < 0) -1 else byte[0].toInt() and 255
    }

    override fun close() = input.close()
}
