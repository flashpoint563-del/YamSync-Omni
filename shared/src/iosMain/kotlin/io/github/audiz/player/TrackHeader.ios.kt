package io.github.audiz.player

import kotlinx.cinterop.*
import platform.Foundation.*
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class)
internal actual fun readTrackHeader(path: String): TrackBitrate? {
    val file = NSFileHandle.fileHandleForReadingAtPath(path) ?: return null
    return try {
        AudioHeader(io.github.audiz.getFileSize(path)) { offset, count ->
            file.seekToFileOffset(offset.toULong())
            val data = file.readDataOfLength(count.toULong())
            if (data.length.toInt() != count) null else ByteArray(count).also { bytes ->
                bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
            }
        }.parse()
    } finally {
        file.closeFile()
    }
}
