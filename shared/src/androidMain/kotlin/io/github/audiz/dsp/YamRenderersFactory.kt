package io.github.audiz.dsp

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

@OptIn(UnstableApi::class)
class YamRenderersFactory(
    context: Context,
    initialLeadingSilenceSkipArmed: Boolean = false,
    private val onTrackCreated: (android.media.AudioTrack) -> Unit,
    private val onAudioFormatConfigured: ((sampleRateHz: Int, channelCount: Int) -> Unit)? = null
) : DefaultRenderersFactory(context) {

    private val audioProcessor = YamAudioProcessor(onAudioFormatConfigured = onAudioFormatConfigured).apply {
        if (initialLeadingSilenceSkipArmed) {
            setLeadingSilenceSkipArmed(true)
        }
    }

    fun setLeadingSilenceSkipArmed(armed: Boolean) {
        audioProcessor.setLeadingSilenceSkipArmed(armed)
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        val bufferSizeProvider = DefaultAudioTrackBufferSizeProvider.Builder()
            .setMinPcmBufferDurationUs(120_000)
            .setMaxPcmBufferDurationUs(280_000)
            .setPcmBufferMultiplicationFactor(2)
            .build()

        val delegate = DefaultAudioSink.Builder(context)
            .setAudioTrackProvider { config, attributes, session ->
                DefaultAudioSink.AudioTrackProvider.DEFAULT
                    .getAudioTrack(config, attributes, session)
                    .also(onTrackCreated)
            }
            .setAudioProcessors(arrayOf(audioProcessor))
            .setAudioTrackBufferSizeProvider(bufferSizeProvider)
            .setEnableFloatOutput(false)
            .build()

        return object : ForwardingAudioSink(delegate) {
            private var lastReportedPtsUs: Long = C.TIME_UNSET

            override fun handleBuffer(
                buffer: ByteBuffer,
                presentationTimeUs: Long,
                encodedAccessUnitCount: Int
            ): Boolean {
                if (buffer.hasRemaining() && presentationTimeUs != lastReportedPtsUs) {
                    val heardPosUs = super.getCurrentPositionUs(false)
                    if (heardPosUs != CURRENT_POSITION_NOT_SET && presentationTimeUs > heardPosUs) {
                        val latencyUs = presentationTimeUs - heardPosUs
                        if (latencyUs in 10_000L..1_500_000L) {
                            lastReportedPtsUs = presentationTimeUs
                            AudioVisualizer.reportTotalOutputLatencyMs(latencyUs / 1000f)
                        }
                    }
                }
                return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            }

            override fun flush() {
                lastReportedPtsUs = C.TIME_UNSET
                super.flush()
            }

            override fun reset() {
                lastReportedPtsUs = C.TIME_UNSET
                super.reset()
            }
        }
    }
}
