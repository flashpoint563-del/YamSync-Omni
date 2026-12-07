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
    private var sampleRateHz: Int = -1
    private var channelCount: Int = 2
    private var tempByteArray = ByteArray(0)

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
        if (srChanged || chChanged || onAudioFormatConfigured != null) {
            onAudioFormatConfigured?.invoke(inputAudioFormat.sampleRate, ch)
        }

        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val buffer = replaceOutputBuffer(remaining)
        buffer.order(ByteOrder.LITTLE_ENDIAN)

        if (tempByteArray.size < remaining) {
            tempByteArray = ByteArray(remaining)
        }
        inputBuffer.get(tempByteArray, 0, remaining)

        // Используем собственный изолированный dspProcessor с актуальным состоянием настроек
        val currentState = equalizerEngine.state.value
        dspProcessor.processPcm(tempByteArray, remaining, currentState, channelCount)

        // Отправляем на визуализацию
        audioVisualizer.processPcmChunk(tempByteArray, remaining, channelCount)

        buffer.put(tempByteArray, 0, remaining)
        buffer.flip()
    }
}
