package io.github.audiz.dsp

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 🔇 Детектор и обрезчик тишины в начале аудиотрека (16-bit PCM).
 *
 * Работает только на старте трека до первого слышимого сигнала (или до лимита [DEFAULT_MAX_SKIP_MS]),
 * после чего деактивируется, чтобы не затрагивать художественные паузы внутри композиции.
 */
class LeadingSilenceFilter(
    private val silenceThresholdPcm16: Int = DEFAULT_SILENCE_THRESHOLD_PCM16,
    private val maxSkipMs: Long = DEFAULT_MAX_SKIP_MS,
    private val preRollMs: Int = DEFAULT_PRE_ROLL_MS,
    private val fadeInMs: Int = DEFAULT_FADE_IN_MS
) {
    companion object {
        /** ~ -42.7 dBFS (из 32768): отсекает цифровую тишину и шум кодирования, сохраняя тихие вступления. */
        const val DEFAULT_SILENCE_THRESHOLD_PCM16 = 240
        const val DEFAULT_MAX_SKIP_MS = 15_000L
        const val DEFAULT_PRE_ROLL_MS = 10
        const val DEFAULT_FADE_IN_MS = 4
    }

    var isActive: Boolean = false
        private set

    var sampleRateHz: Int = 44100
        private set

    var channelCount: Int = 2
        private set

    var skippedFrames: Long = 0L
        private set

    val skippedMs: Long
        get() = if (sampleRateHz > 0) (skippedFrames * 1000L) / sampleRateHz else 0L

    private var maxSkipFrames: Long = (44100L * maxSkipMs) / 1000L

    fun reset(armed: Boolean, sampleRateHz: Int = 44100, channelCount: Int = 2) {
        val safeRate = sampleRateHz.coerceAtLeast(8000)
        val safeCh = channelCount.coerceIn(1, 2)
        this.isActive = armed
        this.sampleRateHz = safeRate
        this.channelCount = safeCh
        this.skippedFrames = 0L
        this.maxSkipFrames = (safeRate.toLong() * maxSkipMs) / 1000L
    }

    fun disarm() {
        isActive = false
    }

    /**
     * Анализирует 16-bit LE PCM чанк [buffer] длиной [length] байт.
     *
     * @return байтовое смещение, с которого нужно воспроизводить чанк.
     * Если весь чанк тихий, возвращает [length] (или выровненную длину полных фреймов >= length - frameBytes).
     */
    fun processPcm16Le(buffer: ByteArray, length: Int): Int {
        if (!isActive || length <= 0) return 0
        val frameBytes = channelCount * 2
        val alignedLen = length - (length % frameBytes)
        if (alignedLen <= 0) return 0

        var offset = 0
        while (offset < alignedLen) {
            if (skippedFrames >= maxSkipFrames) {
                isActive = false
                if (skippedFrames > 0L) {
                    applyFadeInPcm16Le(buffer, offset, alignedLen, frameBytes)
                }
                return offset
            }

            val isAudible = if (channelCount == 1) {
                val sample = ((buffer[offset].toInt() and 0xFF) or (buffer[offset + 1].toInt() shl 8)).toShort().toInt()
                abs(sample) > silenceThresholdPcm16
            } else {
                val left = ((buffer[offset].toInt() and 0xFF) or (buffer[offset + 1].toInt() shl 8)).toShort().toInt()
                val right = ((buffer[offset + 2].toInt() and 0xFF) or (buffer[offset + 3].toInt() shl 8)).toShort().toInt()
                abs(left) > silenceThresholdPcm16 || abs(right) > silenceThresholdPcm16
            }

            if (isAudible) {
                val audibleFrame = offset / frameBytes
                val preRollFrames = ((sampleRateHz.toLong() * preRollMs) / 1000L).toInt().coerceAtLeast(0)
                val startFrame = (audibleFrame - preRollFrames).coerceAtLeast(0)
                val startOffset = startFrame * frameBytes
                // Возвращаем в skippedFrames оставленный pre-roll из текущего чанка
                val retainedPreRoll = (audibleFrame - startFrame).toLong()
                skippedFrames = (skippedFrames - retainedPreRoll).coerceAtLeast(0L)
                val didSkip = skippedFrames > 0L
                isActive = false
                if (didSkip) {
                    applyFadeInPcm16Le(buffer, startOffset, alignedLen, frameBytes)
                }
                return startOffset
            }

            skippedFrames++
            offset += frameBytes
        }

        return length
    }

    /**
     * Вариант для буфера ShortArray (используется в JLayer MP3 декодере).
     * @return индекс элемента (кратный [channelCount]), с которого начинается слышимый сигнал, либо [length], если весь чанк тихий.
     */
    fun processPcm16Shorts(buffer: ShortArray, length: Int): Int {
        if (!isActive || length <= 0) return 0
        val ch = channelCount
        val alignedLen = length - (length % ch)
        if (alignedLen <= 0) return 0

        var offset = 0
        while (offset < alignedLen) {
            if (skippedFrames >= maxSkipFrames) {
                isActive = false
                if (skippedFrames > 0L) {
                    applyFadeInPcm16Shorts(buffer, offset, alignedLen, ch)
                }
                return offset
            }

            val isAudible = if (ch == 1) {
                abs(buffer[offset].toInt()) > silenceThresholdPcm16
            } else {
                abs(buffer[offset].toInt()) > silenceThresholdPcm16 ||
                    abs(buffer[offset + 1].toInt()) > silenceThresholdPcm16
            }

            if (isAudible) {
                val audibleFrame = offset / ch
                val preRollFrames = ((sampleRateHz.toLong() * preRollMs) / 1000L).toInt().coerceAtLeast(0)
                val startFrame = (audibleFrame - preRollFrames).coerceAtLeast(0)
                val startOffset = startFrame * ch
                val retainedPreRoll = (audibleFrame - startFrame).toLong()
                skippedFrames = (skippedFrames - retainedPreRoll).coerceAtLeast(0L)
                val didSkip = skippedFrames > 0L
                isActive = false
                if (didSkip) {
                    applyFadeInPcm16Shorts(buffer, startOffset, alignedLen, ch)
                }
                return startOffset
            }

            skippedFrames++
            offset += ch
        }

        return length
    }

    private fun applyFadeInPcm16Le(buffer: ByteArray, startOffset: Int, endOffset: Int, frameBytes: Int) {
        val fadeFrames = ((sampleRateHz.toLong() * fadeInMs) / 1000L).toInt().coerceAtLeast(1)
        val availableFrames = (endOffset - startOffset) / frameBytes
        val count = minOf(fadeFrames, availableFrames)
        if (count <= 0) return
        for (f in 0 until count) {
            val gain = (f + 1).toFloat() / count.toFloat()
            val pos = startOffset + f * frameBytes
            for (c in 0 until channelCount) {
                val idx = pos + c * 2
                val raw = ((buffer[idx].toInt() and 0xFF) or (buffer[idx + 1].toInt() shl 8)).toShort().toInt()
                val scaled = (raw * gain).roundToInt().coerceIn(-32768, 32767)
                buffer[idx] = (scaled and 0xFF).toByte()
                buffer[idx + 1] = ((scaled shr 8) and 0xFF).toByte()
            }
        }
    }

    private fun applyFadeInPcm16Shorts(buffer: ShortArray, startOffset: Int, endOffset: Int, ch: Int) {
        val fadeFrames = ((sampleRateHz.toLong() * fadeInMs) / 1000L).toInt().coerceAtLeast(1)
        val availableFrames = (endOffset - startOffset) / ch
        val count = minOf(fadeFrames, availableFrames)
        if (count <= 0) return
        for (f in 0 until count) {
            val gain = (f + 1).toFloat() / count.toFloat()
            val pos = startOffset + f * ch
            for (c in 0 until ch) {
                val idx = pos + c
                buffer[idx] = (buffer[idx] * gain).roundToInt().coerceIn(-32768, 32767).toShort()
            }
        }
    }
}
