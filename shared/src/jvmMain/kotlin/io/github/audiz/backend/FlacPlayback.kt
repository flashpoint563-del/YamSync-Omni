package io.github.audiz.backend

import org.jflac.FLACDecoder
import org.jflac.util.ByteData
import java.io.InputStream
import java.net.URI
import javax.sound.sampled.AudioFormat
import kotlin.math.roundToInt

internal fun PlaybackSource.isFlac(): Boolean = when (this) {
    is PlaybackSource.Url -> url.substringBefore('?').substringBefore('#').endsWith(".flac", true)
    is PlaybackSource.LocalFile -> FfmpegUtils.isFlacFile(file)
}

internal fun PlaybackSource.openAudioStream(): InputStream = when (this) {
    is PlaybackSource.LocalFile -> file.inputStream()
    is PlaybackSource.Url -> URI(url).toURL().openConnection().apply {
        connectTimeout = 10_000
        readTimeout = 20_000
    }.getInputStream()
}

internal fun decodeFlac(
    input: InputStream,
    seekMs: Long,
    onFormat: (AudioFormat, Long) -> Unit,
    emit: (ByteArray) -> Unit
) {
    val decoder = FLACDecoder(input.flacFrames().buffered())
    decoder.readMetadata()
    val info = requireNotNull(decoder.streamInfo)
    require(info.channels in 1..2 && info.bitsPerSample in listOf(16, 24)) {
        "Unsupported FLAC: ${info.bitsPerSample} bit, ${info.channels} channels"
    }
    val format = AudioFormat(info.sampleRate.toFloat(), info.bitsPerSample, info.channels, true, false)
    onFormat(format, info.totalSamples * 1000 / info.sampleRate)
    var skip = seekMs * info.sampleRate / 1000
    var pcm: ByteData? = null
    while (!Thread.currentThread().isInterrupted) {
        val frame = decoder.readNextFrame() ?: break
        val samples = frame.header.blockSize
        if (skip >= samples) {
            skip -= samples
            continue
        }
        pcm = decoder.decodeFrame(frame, pcm)
        // Bound each gain step during fades, regardless of the FLAC block size.
        var offset = skip.toInt() * format.frameSize
        while (offset < pcm.len) {
            val end = minOf(offset + 1024 * format.frameSize, pcm.len)
            emit(pcm.data.copyOfRange(offset, end))
            offset = end
        }
        skip = 0
    }
    check(decoder.samplesDecoded > 0 && (info.totalSamples == 0L || decoder.samplesDecoded >= info.totalSamples)) {
        "Incomplete FLAC stream"
    }
}

// The spectrum analyzer and silence detector consume a separate 16-bit view.
internal fun ByteArray.pcm16(bits: Int): ByteArray {
    if (bits == 16) return this
    val result = ByteArray(size / 3 * 2)
    var offset = 0
    for (i in indices step 3) {
        result[offset++] = this[i + 1]
        result[offset++] = this[i + 2]
    }
    return result
}

private fun ByteArray.sample24(i: Int): Int =
    (this[i + 2].toInt() shl 16) or ((this[i + 1].toInt() and 255) shl 8) or (this[i].toInt() and 255)

internal fun ByteArray.mix24(gain: Float, other: ByteArray? = null, otherGain: Float = 0f) {
    if (gain == 1f && other == null) return
    for (i in indices step 3) {
        val outgoing = if (other != null && i < other.size) other.sample24(i) else 0
        val value = (sample24(i) * gain + outgoing * otherGain).roundToInt().coerceIn(-8388608, 8388607)
        this[i] = value.toByte()
        this[i + 1] = (value shr 8).toByte()
        this[i + 2] = (value shr 16).toByte()
    }
}
