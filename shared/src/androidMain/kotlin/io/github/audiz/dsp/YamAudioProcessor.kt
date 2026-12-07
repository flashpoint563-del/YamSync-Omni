package io.github.audiz.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class YamAudioProcessor(
    private val equalizerEngine: EqualizerEngine = EqualizerEngine,
    private val audioVisualizer: AudioVisualizer = AudioVisualizer,
    private val onAudioFormatConfigured: ((sampleRateHz: Int, channelCount: Int) -> Unit)? = null
) : BaseAudioProcessor() {

    // Собственный независимый процессор фильтров для этого плеера
    private val dspProcessor = AudioDspProcessor()
    private val leadingSilenceFilter = LeadingSilenceFilter()
    @Volatile
    private var pendingLeadingSilenceArm: Boolean = false
    @Volatile
    private var hasEmittedAudioForSession: Boolean = false
    private var sampleRateHz: Int = -1
    private var channelCount: Int = 2
    private var tempByteArray = ByteArray(0)

    fun setLeadingSilenceSkipArmed(armed: Boolean) {
        if (armed) {
            pendingLeadingSilenceArm = true
            hasEmittedAudioForSession = false
            if (sampleRateHz > 0) {
                leadingSilenceFilter.reset(armed = true, sampleRateHz = sampleRateHz, channelCount = channelCount)
                pendingLeadingSilenceArm = false
            }
        } else {
            pendingLeadingSilenceArm = false
            leadingSilenceFilter.disarm()
        }
    }

    override fun isActive(): Boolean {
        return true
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }

        val ch = inputAudioFormat.channelCount
        if (ch != 1 && ch != 2) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }

        val srChanged = sampleRateHz != inputAudioFormat.sampleRate
        val chChanged = channelCount != ch
        if (srChanged) {
            sampleRateHz = inputAudioFormat.sampleRate
            dspProcessor.setSampleRate(sampleRateHz.toFloat())
        }
        if (chChanged) {
            channelCount = ch
        }
        if (pendingLeadingSilenceArm && !hasEmittedAudioForSession) {
            leadingSilenceFilter.reset(armed = true, sampleRateHz = sampleRateHz, channelCount = channelCount)
            pendingLeadingSilenceArm = false
        }
        if (srChanged || chChanged || onAudioFormatConfigured != null) {
            onAudioFormatConfigured?.invoke(inputAudioFormat.sampleRate, ch)
        }

        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        if (tempByteArray.size < remaining) {
            tempByteArray = ByteArray(remaining)
        }
        inputBuffer.get(tempByteArray, 0, remaining)

        val startOffset = if (leadingSilenceFilter.isActive) {
            leadingSilenceFilter.processPcm16Le(tempByteArray, remaining)
        } else {
            0
        }
        if (startOffset >= remaining) {
            // Всё содержимое входного буфера — начальная тишина; не отправляем на выход AudioSink
            return
        }

        hasEmittedAudioForSession = true
        pendingLeadingSilenceArm = false

        val outLen = remaining - startOffset
        if (startOffset > 0) {
            tempByteArray.copyInto(tempByteArray, destinationOffset = 0, startIndex = startOffset, endIndex = remaining)
        }

        val buffer = replaceOutputBuffer(outLen)
        buffer.order(ByteOrder.LITTLE_ENDIAN)

        // Используем собственный изолированный dspProcessor с актуальным состоянием настроек
        val currentState = equalizerEngine.state.value
        dspProcessor.processPcm(tempByteArray, outLen, currentState, channelCount)

        // Отправляем на визуализацию
        audioVisualizer.processPcmChunk(tempByteArray, outLen, channelCount)

        buffer.put(tempByteArray, 0, outLen)
        buffer.flip()
    }
}
