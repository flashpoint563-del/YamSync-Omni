package io.github.audiz.dsp

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LeadingSilenceFilterTest {

    private fun pcm16LeStereoFrame(left: Short = 10_000, right: Short = -10_000): ByteArray {
        return byteArrayOf(
            (left.toInt() and 0xFF).toByte(),
            ((left.toInt() shr 8) and 0xFF).toByte(),
            (right.toInt() and 0xFF).toByte(),
            ((right.toInt() shr 8) and 0xFF).toByte()
        )
    }

    private fun readPcm16LeSample(buf: ByteArray, byteIndex: Int): Short {
        return ((buf[byteIndex].toInt() and 0xFF) or (buf[byteIndex + 1].toInt() shl 8)).toShort()
    }

    @Test
    fun `pcm16 LE skips leading silence, keeps pre-roll, applies fade-in, and disarms`() {
        val filter = LeadingSilenceFilter()
        // sampleRateHz is coerced to >= 8000: 10 ms pre-roll = 80 frames; 4 ms fade-in = 32 frames
        filter.reset(armed = true, sampleRateHz = 8000, channelCount = 2)

        // Chunk 1: 4000 silent frames (0.5 s) -> entire chunk skipped
        val silentChunk = ByteArray(4000 * 4)
        assertEquals(silentChunk.size, filter.processPcm16Le(silentChunk, silentChunk.size))
        assertTrue(filter.isActive)
        assertEquals(4000L, filter.skippedFrames)
        assertEquals(500L, filter.skippedMs)

        // Chunk 2: 400 silent frames + 200 audible frames (amplitude 10000)
        val totalFrames2 = 600
        val chunk2 = ByteArray(totalFrames2 * 4)
        val audibleFrame = pcm16LeStereoFrame()
        for (f in 400 until totalFrames2) {
            audibleFrame.copyInto(chunk2, f * 4)
        }

        val startOffset = filter.processPcm16Le(chunk2, chunk2.size)
        // Audible starts at frame 400; 10ms pre-roll at 8000 Hz = 80 frames -> startFrame = 320
        assertEquals(320 * 4, startOffset)
        assertFalse(filter.isActive)
        assertEquals(4320L, filter.skippedFrames)
        assertEquals(540L, filter.skippedMs)

        // Fade-in ramps up gently from startOffset without clipping
        val firstSample = abs(readPcm16LeSample(chunk2, startOffset).toInt())
        val lastSample = abs(readPcm16LeSample(chunk2, chunk2.size - 4).toInt())
        assertTrue(firstSample < 10_000)
        assertEquals(10_000, lastSample)

        // Once disarmed, subsequent silent chunks (e.g. mid-track artistic pauses) are untouched
        val midTrackSilence = ByteArray(1000 * 4)
        assertEquals(0, filter.processPcm16Le(midTrackSilence, midTrackSilence.size))
    }

    @Test
    fun `pcm16 ShortArray skips leading silence and respects max 15s cap`() {
        val filter = LeadingSilenceFilter()
        filter.reset(armed = true, sampleRateHz = 8000, channelCount = 2)

        // Feed 16 seconds of total silence (128,000 frames in chunks of 8,000 frames)
        val chunkFrames = 8000
        val silentShorts = ShortArray(chunkFrames * 2)
        var lastReturn = 0
        repeat(16) {
            lastReturn = filter.processPcm16Shorts(silentShorts, silentShorts.size)
        }

        // At 15s cap (120,000 frames = 15 * 8000), filter disarms and stops skipping
        assertFalse(filter.isActive)
        assertEquals(120_000L, filter.skippedFrames)
        assertEquals(15_000L, filter.skippedMs)
        assertEquals(0, lastReturn)
    }

    @Test
    fun `pcm16 ShortArray skips partial silent intro and disarms`() {
        val filter = LeadingSilenceFilter()
        filter.reset(armed = true, sampleRateHz = 8000, channelCount = 1)

        val buf = ShortArray(1000)
        for (i in 200 until 1000) {
            buf[i] = 8000
        }
        val offset = filter.processPcm16Shorts(buf, buf.size)
        // 8000 Hz mono: 10ms pre-roll = 80 samples -> 200 - 80 = 120
        assertEquals(120, offset)
        assertFalse(filter.isActive)
        assertEquals(120L, filter.skippedFrames)
    }

    @Test
    fun `disarm disables filter immediately`() {
        val filter = LeadingSilenceFilter()
        filter.reset(armed = true, sampleRateHz = 44100, channelCount = 2)
        filter.disarm()
        val buf = ByteArray(4096)
        assertEquals(0, filter.processPcm16Le(buf, buf.size))
        assertEquals(0L, filter.skippedFrames)
    }

    @Test
    fun `audioVisualizer detects tail silence after audible audio and resets cleanly`() {
        val originalTimeProvider = AudioVisualizer.timeProvider
        try {
            var now = 10_000L
            AudioVisualizer.timeProvider = { now }
            AudioVisualizer.reset()

            // Silent before any audible signal -> false
            assertFalse(AudioVisualizer.isSilenceDetectedInTail(175_000L, 180_000L))

            // Audible sample reported
            AudioVisualizer.reportAudibleSampleLevel(0.4f)

            // Not in tail yet -> false even after 2s of silence
            now += 2_000L
            assertFalse(AudioVisualizer.isSilenceDetectedInTail(120_000L, 180_000L))

            // In tail (180s - 15s = 165s), after >= 900ms silence -> true
            assertTrue(AudioVisualizer.isSilenceDetectedInTail(166_000L, 180_000L))

            // If audible signal returns (e.g. quiet outro resumes), silence resets
            AudioVisualizer.reportAudibleSampleLevel(0.2f)
            now += 400L
            assertFalse(AudioVisualizer.isSilenceDetectedInTail(167_000L, 180_000L))

            now += 600L
            assertTrue(AudioVisualizer.isSilenceDetectedInTail(168_000L, 180_000L))

            AudioVisualizer.reset()
            assertFalse(AudioVisualizer.isSilenceDetectedInTail(175_000L, 180_000L))
        } finally {
            AudioVisualizer.timeProvider = originalTimeProvider
            AudioVisualizer.reset()
        }
    }
}
