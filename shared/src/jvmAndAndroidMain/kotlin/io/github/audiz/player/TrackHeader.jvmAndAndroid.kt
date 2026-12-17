package io.github.audiz.player

import java.io.RandomAccessFile

internal actual fun readTrackHeader(path: String): TrackBitrate? = try {
    RandomAccessFile(path, "r").use { file ->
        AudioHeader(file.length()) { offset, count ->
            file.seek(offset)
            ByteArray(count).also { file.readFully(it) }
        }.parse()
    }
} catch (_: java.io.IOException) {
    null
} catch (_: SecurityException) {
    null
}
