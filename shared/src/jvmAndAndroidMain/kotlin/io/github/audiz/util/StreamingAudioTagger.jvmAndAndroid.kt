package io.github.audiz.util

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile

/**
 * Потоковый теггер аудиофайлов без загрузки всего файла в оперативную память.
 * Использует чистые конструкторы тегов из [AudioMetadataTagger], копируя аудиопоток
 * чанками по 64 КБ. Исключает OutOfMemoryError при сохранении крупных HQ/FLAC файлов.
 */
object StreamingAudioTagger {
    private const val COPY_BUFFER_SIZE = 64 * 1024
    private const val MAX_IN_MEMORY_MOOV_BYTES = 32L * 1024L * 1024L

    fun tagAudioFileToOutput(
        sourceFile: File,
        destFile: File,
        extension: String,
        title: String?,
        artist: String?,
        album: String? = null,
        year: String? = null,
        coverBytes: ByteArray? = null
    ) {
        destFile.parentFile?.mkdirs()
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            copyFileStreaming(sourceFile, destFile)
            return
        }

        val header = readHeaderBytes(sourceFile, 16)
        val ext = extension.lowercase().trimStart('.')

        val tagged = try {
            when {
                AudioMetadataTagger.isFlacHeader(header) -> {
                    tagFlacStreaming(sourceFile, destFile, title, artist, album, year, coverBytes)
                }
                AudioMetadataTagger.isMp4Header(header) -> {
                    tagMp4Streaming(sourceFile, destFile, title, artist, album, year, coverBytes)
                }
                AudioMetadataTagger.isMp3Header(header) || ext == "mp3" -> {
                    tagId3v2Streaming(sourceFile, destFile, title, artist, album, year, coverBytes)
                }
                ext == "flac" -> {
                    tagFlacStreaming(sourceFile, destFile, title, artist, album, year, coverBytes)
                }
                else -> {
                    tagId3v2Streaming(sourceFile, destFile, title, artist, album, year, coverBytes)
                }
            }
        } catch (e: Exception) {
            println("StreamingAudioTagger: ⚠️ Ошибка потокового тегирования: ${e.message}")
            false
        }

        if (!tagged) {
            copyFileStreaming(sourceFile, destFile)
        }
    }

    private fun tagId3v2Streaming(
        sourceFile: File,
        destFile: File,
        title: String?,
        artist: String?,
        album: String?,
        year: String?,
        coverBytes: ByteArray?
    ): Boolean {
        val id3Bytes = AudioMetadataTagger.buildId3v2TagBytes(title, artist, album, year, coverBytes)
        if (id3Bytes.isEmpty()) return false

        val fileLen = sourceFile.length()
        val first10 = readHeaderBytes(sourceFile, 10)
        val oldHeaderSize = AudioMetadataTagger.parseOldId3v2TagSize(first10)
        val audioOffset = if (oldHeaderSize >= 10 && oldHeaderSize.toLong() <= fileLen) {
            oldHeaderSize.toLong()
        } else {
            0L
        }

        BufferedInputStream(FileInputStream(sourceFile), COPY_BUFFER_SIZE).use { input ->
            if (audioOffset > 0L && !skipExact(input, audioOffset)) {
                return false
            }
            BufferedOutputStream(FileOutputStream(destFile), COPY_BUFFER_SIZE).use { output ->
                output.write(id3Bytes)
                copyRemaining(input, output)
            }
        }
        return true
    }

    private fun tagFlacStreaming(
        sourceFile: File,
        destFile: File,
        title: String?,
        artist: String?,
        album: String?,
        year: String?,
        coverBytes: ByteArray?
    ): Boolean {
        class FlacBlock(val type: Int, val payload: ByteArray)

        BufferedInputStream(FileInputStream(sourceFile), COPY_BUFFER_SIZE).use { input ->
            val magic = ByteArray(4)
            if (!readExact(input, magic, 4) || !AudioMetadataTagger.isFlacHeader(magic)) {
                return false
            }

            val preservedBlocks = mutableListOf<FlacBlock>()
            var isLast = false
            val blockHeader = ByteArray(4)

            while (!isLast) {
                if (!readExact(input, blockHeader, 4)) return false
                val b0 = blockHeader[0].toInt() and 0xFF
                isLast = (b0 and 0x80) != 0
                val blockType = b0 and 0x7F
                val blockLen = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                    ((blockHeader[2].toInt() and 0xFF) shl 8) or
                    (blockHeader[3].toInt() and 0xFF)

                // Пропускаем старые VORBIS_COMMENT (4) и PICTURE (6), не выделяя память под старую обложку
                if (blockType == 4 || blockType == 6) {
                    if (!skipExact(input, blockLen.toLong())) return false
                } else {
                    val payload = ByteArray(blockLen)
                    if (!readExact(input, payload, blockLen)) return false
                    preservedBlocks.add(FlacBlock(blockType, payload))
                }
            }

            val newBlocks = mutableListOf<FlacBlock>()
            val streamInfo = preservedBlocks.firstOrNull { it.type == 0 }
            if (streamInfo != null) {
                newBlocks.add(streamInfo)
            }
            for (b in preservedBlocks) {
                if (b.type != 0) newBlocks.add(b)
            }

            val commentPayload = AudioMetadataTagger.buildFlacVorbisComment(title, artist, album, year)
            newBlocks.add(FlacBlock(4, commentPayload))

            if (coverBytes != null && coverBytes.isNotEmpty()) {
                newBlocks.add(FlacBlock(6, AudioMetadataTagger.buildFlacPicture(coverBytes)))
            }

            BufferedOutputStream(FileOutputStream(destFile), COPY_BUFFER_SIZE).use { output ->
                output.write('f'.code)
                output.write('L'.code)
                output.write('a'.code)
                output.write('C'.code)

                for (i in newBlocks.indices) {
                    val block = newBlocks[i]
                    val isLastBlock = (i == newBlocks.lastIndex)
                    val headerB0 = (block.type and 0x7F) or (if (isLastBlock) 0x80 else 0)
                    val len = block.payload.size
                    output.write(headerB0)
                    output.write((len ushr 16) and 0xFF)
                    output.write((len ushr 8) and 0xFF)
                    output.write(len and 0xFF)
                    output.write(block.payload)
                }

                // input сейчас находится ровно на начале аудиофреймов FLAC
                copyRemaining(input, output)
            }
        }
        return true
    }

    private fun tagMp4Streaming(
        sourceFile: File,
        destFile: File,
        title: String?,
        artist: String?,
        album: String?,
        year: String?,
        coverBytes: ByteArray?
    ): Boolean {
        RandomAccessFile(sourceFile, "r").use { raf ->
            val fileLen = raf.length()
            val headerBuf = ByteArray(16)
            var pos = 0L
            var moovOffset = -1L
            var moovSize = -1L
            var moovHeaderSize = 8
            var mdatOffset = -1L

            while (pos + 8L <= fileLen) {
                raf.seek(pos)
                if (!readExactRaf(raf, headerBuf, 0, 8)) break
                val sizeRaw = AudioMetadataTagger.readInt32Be(headerBuf, 0).toLong() and 0xFFFFFFFFL
                val type = headerBuf.decodeToString(startIndex = 4, endIndex = 8)
                val (boxSize, hdrSize) = when (sizeRaw) {
                    1L -> {
                        if (pos + 16L > fileLen) break
                        if (!readExactRaf(raf, headerBuf, 8, 8)) break
                        AudioMetadataTagger.readInt64Be(headerBuf, 8) to 16
                    }
                    0L -> (fileLen - pos) to 8
                    else -> sizeRaw to 8
                }
                if (boxSize < hdrSize.toLong() || pos + boxSize > fileLen) break

                if (type == "moov" && moovOffset == -1L) {
                    moovOffset = pos
                    moovSize = boxSize
                    moovHeaderSize = hdrSize
                } else if (type == "mdat" && mdatOffset == -1L) {
                    mdatOffset = pos
                }
                pos += boxSize
            }

            if (moovOffset < 0L || moovSize <= moovHeaderSize.toLong() || moovSize > MAX_IN_MEMORY_MOOV_BYTES) {
                return false
            }

            val oldMoovBytes = ByteArray(moovSize.toInt())
            raf.seek(moovOffset)
            if (!readExactRaf(raf, oldMoovBytes, 0, oldMoovBytes.size)) {
                return false
            }

            val hasMdatAfterMoov = mdatOffset >= 0L && moovOffset < mdatOffset
            val newMoovBytes = AudioMetadataTagger.rebuildM4aMoovBox(
                oldMoovBytes = oldMoovBytes,
                oldMoovHeaderSize = moovHeaderSize,
                hasMdatAfterMoov = hasMdatAfterMoov,
                title = title,
                artist = artist,
                album = album,
                year = year,
                coverBytes = coverBytes
            )

            BufferedOutputStream(FileOutputStream(destFile), COPY_BUFFER_SIZE).use { output ->
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                if (moovOffset > 0L) {
                    raf.seek(0L)
                    copyRafBytes(raf, output, moovOffset, buffer)
                }
                output.write(newMoovBytes)
                val afterMoov = moovOffset + moovSize
                if (afterMoov < fileLen) {
                    raf.seek(afterMoov)
                    copyRafBytes(raf, output, fileLen - afterMoov, buffer)
                }
            }
        }
        return true
    }

    private fun copyFileStreaming(sourceFile: File, destFile: File) {
        BufferedInputStream(FileInputStream(sourceFile), COPY_BUFFER_SIZE).use { input ->
            BufferedOutputStream(FileOutputStream(destFile), COPY_BUFFER_SIZE).use { output ->
                copyRemaining(input, output)
            }
        }
    }

    private fun readHeaderBytes(file: File, maxLen: Int): ByteArray {
        val len = minOf(maxLen.toLong(), file.length()).toInt().coerceAtLeast(0)
        if (len == 0) return ByteArray(0)
        val buf = ByteArray(len)
        FileInputStream(file).use { input ->
            var total = 0
            while (total < len) {
                val read = input.read(buf, total, len - total)
                if (read <= 0) break
                total += read
            }
            return if (total == len) buf else buf.copyOf(total)
        }
    }

    private fun readExact(input: InputStream, dest: ByteArray, length: Int): Boolean {
        var total = 0
        while (total < length) {
            val read = input.read(dest, total, length - total)
            if (read < 0) return false
            total += read
        }
        return true
    }

    private fun skipExact(input: InputStream, bytesToSkip: Long): Boolean {
        var remaining = bytesToSkip
        val scratch = ByteArray(minOf(COPY_BUFFER_SIZE.toLong(), bytesToSkip).toInt().coerceAtLeast(1))
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val toRead = minOf(remaining, scratch.size.toLong()).toInt()
                val read = input.read(scratch, 0, toRead)
                if (read < 0) return false
                remaining -= read
            }
        }
        return true
    }

    private fun copyRemaining(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read > 0) {
                output.write(buffer, 0, read)
            }
        }
    }

    private fun readExactRaf(raf: RandomAccessFile, dest: ByteArray, offset: Int, length: Int): Boolean {
        var total = 0
        while (total < length) {
            val read = raf.read(dest, offset + total, length - total)
            if (read < 0) return false
            total += read
        }
        return true
    }

    private fun copyRafBytes(raf: RandomAccessFile, output: OutputStream, byteCount: Long, buffer: ByteArray) {
        var remaining = byteCount
        while (remaining > 0L) {
            val toRead = minOf(remaining, buffer.size.toLong()).toInt()
            val read = raf.read(buffer, 0, toRead)
            if (read <= 0) break
            output.write(buffer, 0, read)
            remaining -= read
        }
    }
}
