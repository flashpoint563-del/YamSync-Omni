package io.github.audiz.backend

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import io.github.audiz.dsp.AudioVisualizer
import io.github.audiz.dsp.EqualizerEngine
import io.github.audiz.dsp.LeadingSilenceFilter
import io.github.audiz.dsp.PcmGainProcessor
import java.io.InputStream
import io.github.audiz.volumeToGain
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.sound.sampled.*

/**
 * 🚀 Аудио-бэкенд потокового декодирования через FFmpeg с выводом через JavaSound SourceDataLine.
 * Обеспечивает:
 * - Бесшовный кроссфейд (радио-сведение) двух потоков в реальном времени
 * - Программный эквалайзер EqualizerEngine
 * - Потоковый спектроанализатор AudioVisualizer
 * - Регулировку громкости без артефактов через PcmGainProcessor
 * - Отслеживание порога окончания трека (onNearEnd)
 */
class FfmpegAudioPumpBackend(
    private val callback: AudioBackendCallback
) : AudioBackend {

    companion object {
        private val processCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2))
    }

    override val name: String = "JFLAC / FFmpeg + JavaSound"

    override fun isAvailable(): Boolean = true

    class AudioSession(
        val id: Long,
        @Volatile var seekPosMs: Long = 0L,
        @Volatile var lineStartMicrosecondPosition: Long = -1L,
        @Volatile var proc: Process? = null,
        @Volatile var thread: Thread? = null,
        @Volatile var isEofReached: Boolean = false,
        @Volatile var isClosed: Boolean = false,
        @Volatile var isFadingOut: Boolean = false,
        @Volatile var crossfadeDurationMs: Long = 0L,
        @Volatile var fadeStartTimeNano: Long = 0L,
        @Volatile var fadeDurationNano: Long = 0L,
        @Volatile var nearEndTriggered: Boolean = false
    ) {
        @Volatile var format: AudioFormat? = null
        @Volatile var input: InputStream? = null
        @Volatile var failure: String? = null
        var fadeStream: AudioInputStream? = null
        val pcmQueue = LinkedBlockingQueue<ByteArray>(96)

        fun close() {
            if (isClosed) return
            isClosed = true
            pcmQueue.clear()
            input?.let { stream -> processCleanupScope.launch { runCatching { stream.close() } } }
            try { thread?.interrupt() } catch (_: Exception) {}
            proc?.let { process ->
                processCleanupScope.launch {
                    try { process.destroyForcibly() }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) {}
                    try { process.inputStream.close() }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) {}
                }
            }
        }
    }

    @Volatile private var activeSession: AudioSession? = null
    @Volatile private var fadingSession: AudioSession? = null
    @Volatile private var currentSessionId: Long = 0L

    @Volatile private var javaSoundLine: SourceDataLine? = null
    @Volatile private var isPumpRunning: Boolean = false
    private val pumpLock = Any()

    @Volatile private var isPlayingState: Boolean = false
    @Volatile private var isPausedState: Boolean = false
    @Volatile private var currentVolume: Float = 1f
    @Volatile private var durationMs: Long = 0L
    @Volatile private var currentPositionMs: Long = 0L

    @Volatile private var nearEndThresholdMs: Long = 0L
    @Volatile private var nearEndExpectedDurationMs: Long = 0L
    @Volatile private var leadingSilenceSkipArmed: Boolean = false

    override fun setLeadingSilenceSkipArmed(armed: Boolean) {
        leadingSilenceSkipArmed = armed
    }

    override fun play(
        source: PlaybackSource,
        sessionId: Long,
        seekPosMs: Long,
        crossfadeMs: Long
    ) {
        currentSessionId = sessionId
        val flac = source.isFlac()
        val ffmpeg = if (flac) null else FfmpegUtils.getFfmpegPath()
        if (!flac && ffmpeg == null) {
            callback.onError(sessionId, "ffmpeg not found", canFallback = false)
            return
        }

        val sourceStr = when (source) {
            is PlaybackSource.Url -> source.url
            is PlaybackSource.LocalFile -> source.file.absolutePath
        }

        val session = AudioSession(
            id = sessionId,
            seekPosMs = seekPosMs,
            crossfadeDurationMs = crossfadeMs
        )

        val outgoingSession = activeSession
        val outgoingFading = fadingSession

        if (crossfadeMs > 0L && outgoingSession != null && !outgoingSession.isClosed) {
            outgoingFading?.close()
            fadingSession = outgoingSession
            outgoingSession.isFadingOut = true
            outgoingSession.crossfadeDurationMs = crossfadeMs
            activeSession = session
            println("FfmpegAudioPumpBackend: 📻 Кроссфейд (${crossfadeMs}мс) между сессиями ${outgoingSession.id} -> ${session.id}")
        } else {
            activeSession = session
            fadingSession = null
            outgoingSession?.close()
            outgoingFading?.close()
            try { javaSoundLine?.flush() } catch (_: Exception) {}
        }

        isPlayingState = true
        isPausedState = false
        currentPositionMs = seekPosMs

        val shouldSkipLeadingSilence = leadingSilenceSkipArmed && seekPosMs == 0L

        ensureAudioPumpRunning()

        Thread {
            if (sessionId != currentSessionId || session.isClosed) return@Thread
            var proc: Process? = null
            try {
                val silenceFilter = LeadingSilenceFilter().apply {
                    reset(armed = shouldSkipLeadingSilence, sampleRateHz = 44100, channelCount = 2)
                }

                fun emitChunk(rawChunk: ByteArray) {
                    val chunkToPush = if (silenceFilter.isActive) {
                        val bits = checkNotNull(session.format).sampleSizeInBits
                        val view = rawChunk.pcm16(bits)
                        val startOffset = silenceFilter.processPcm16Le(view, view.size) / 2 * (bits / 8)
                        if (startOffset >= rawChunk.size) {
                            return
                        }
                        if (!silenceFilter.isActive && silenceFilter.skippedMs > 0L) {
                            session.seekPosMs += silenceFilter.skippedMs
                            if (session.id == currentSessionId) {
                                currentPositionMs = session.seekPosMs
                            }
                        }
                        if (startOffset > 0) rawChunk.copyOfRange(startOffset, rawChunk.size) else rawChunk
                    } else {
                        rawChunk
                    }
                    while (!session.isClosed && !Thread.currentThread().isInterrupted) {
                        if (session.pcmQueue.offer(chunkToPush, 100, TimeUnit.MILLISECONDS)) break
                    }
                }

                if (flac) {
                    source.openAudioStream().use { input ->
                        session.input = input
                        if (session.isClosed) return@Thread
                        decodeFlac(input, seekPosMs, { format, length ->
                            session.format = format
                            silenceFilter.reset(shouldSkipLeadingSilence, format.sampleRate.toInt(), format.channels)
                            if (session === activeSession) {
                                if (length > 0) durationMs = length
                                callback.onStreamFormat(sessionId, format.sampleRate.toInt(), format.channels)
                            }
                        }, ::emitChunk)
                    }
                    return@Thread
                }
                session.format = AudioFormat(44100f, 16, 2, true, false)
                val args = mutableListOf(checkNotNull(ffmpeg), "-v", "error", "-nostdin", "-vn", "-sn")
                if (seekPosMs > 0L) {
                    args.addAll(listOf("-ss", String.format(java.util.Locale.US, "%.3f", seekPosMs / 1000.0)))
                }
                if (sourceStr.startsWith("http://", ignoreCase = true) || sourceStr.startsWith("https://", ignoreCase = true)) {
                    args.addAll(listOf("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5"))
                }
                args.addAll(listOf("-i", sourceStr, "-f", "s16le", "-ar", "44100", "-ac", "2", "-"))

                val pb = ProcessBuilder(args)
                pb.redirectError(ProcessBuilder.Redirect.DISCARD)
                proc = pb.start()
                session.proc = proc

                val inStream = proc.inputStream
                val buffer = ByteArray(4096)
                var offset = 0
                while (!Thread.currentThread().isInterrupted && !session.isClosed && (session == activeSession || session == fadingSession)) {
                    val bytesRead = inStream.read(buffer, offset, buffer.size - offset)
                    if (bytesRead == -1) {
                        if (offset > 0) {
                            val alignedLen = offset - (offset % 4)
                            if (alignedLen > 0) {
                                emitChunk(buffer.copyOf(alignedLen))
                            }
                        }
                        break
                    }
                    offset += bytesRead
                    if (offset == buffer.size) {
                        val chunk = buffer.clone()
                        offset = 0
                        emitChunk(chunk)
                    }
                }
                session.isEofReached = true
            } catch (e: Exception) {
                if (sessionId == currentSessionId && session == activeSession) {
                    session.failure = if (source is PlaybackSource.Url) {
                        "Audio stream failed: ${e.javaClass.simpleName}"
                    } else {
                        e.message ?: e.javaClass.simpleName
                    }
                }
            } finally {
                session.isEofReached = true
                try { proc?.destroyForcibly() } catch (_: Exception) {}
            }
        }.apply {
            isDaemon = true
            name = "AudioPlayer-PcmDecoder-$sessionId"
            session.thread = this
            start()
        }
    }

    private var lineInputFormat: AudioFormat? = null

    @Synchronized
    private fun ensureSharedLine(audioFormat: AudioFormat): SourceDataLine? {
        val existing = javaSoundLine
        if (existing != null && existing.isOpen && lineInputFormat?.matches(audioFormat) == true) {
            try {
                if (!existing.isActive) existing.start()
            } catch (_: Exception) {}
            return existing
        }
        existing?.close()
        javaSoundLine = null
        AudioVisualizer.pcmAnalyzer.setSampleRate(audioFormat.sampleRate)
        EqualizerEngine.setSampleRate(audioFormat.sampleRate)
        lineInputFormat = audioFormat
        val nativeLine = openLine(audioFormat)
        if (nativeLine != null || audioFormat.sampleSizeInBits != 24) return nativeLine
        return openLine(AudioFormat(audioFormat.sampleRate, 16, audioFormat.channels, true, false))
    }

    private fun openLine(audioFormat: AudioFormat): SourceDataLine? {
        val bufferSize = audioFormat.sampleRate.toInt() / 5 * audioFormat.frameSize
        val info = DataLine.Info(SourceDataLine::class.java, audioFormat)

        var line: SourceDataLine? = null
        try {
            line = AudioSystem.getLine(info) as SourceDataLine
            line.open(audioFormat, bufferSize)
            line.start()
            javaSoundLine = line
            return line
        } catch (_: Exception) {
            try { line?.close() } catch (_: Exception) {}
        }

        try {
            for (mixerInfo in AudioSystem.getMixerInfo()) {
                try {
                    val mixer = AudioSystem.getMixer(mixerInfo)
                    if (mixer.isLineSupported(info)) {
                        val mLine = mixer.getLine(info) as SourceDataLine
                        mLine.open(audioFormat, bufferSize)
                        mLine.start()
                        javaSoundLine = mLine
                        return mLine
                    }
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}

        return null
    }

    private fun ensureAudioPumpRunning() {
        if (isPumpRunning) return
        synchronized(pumpLock) {
            if (isPumpRunning) return
            isPumpRunning = true
            Thread({
                audioPumpLoop()
            }, "AudioPlayer-JvmPump").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun failSession(session: AudioSession, message: String) {
        if (session !== activeSession) return
        stop()
        callback.onError(session.id, message, canFallback = false)
    }

    private fun SourceDataLine.render(chunk: ByteArray, bits: Int) {
        if (EqualizerEngine.isEnabled) {
            EqualizerEngine.processPcm(chunk, chunk.size, format.channels, bits / 8)
        }
        val view = chunk.pcm16(bits)
        analyzePcmChunk(view, view.size, format.channels)
        if (bits == 24) chunk.mix24(volumeToGain(currentVolume))
        else PcmGainProcessor.applyGain(chunk, chunk.size, currentVolume)
        val output = if (format.sampleSizeInBits == bits) chunk else chunk.pcm16(bits)
        write(output, 0, output.size)
    }

    private fun AudioSession.readFade(target: AudioFormat, length: Int): ByteArray? {
        val source = format ?: return null
        // Keep the converter across blocks so the resampler retains its fractional position.
        val stream = fadeStream ?: run {
            val queue = object : InputStream() {
                var chunk = ByteArray(0)
                var offset = 0

                override fun read(): Int = error("Expected a PCM block")

                override fun read(bytes: ByteArray, start: Int, count: Int): Int {
                    if (offset == chunk.size) {
                        chunk = pcmQueue.poll(20, TimeUnit.MILLISECONDS) ?: return -1
                        offset = 0
                    }
                    val size = minOf(count, chunk.size - offset)
                    chunk.copyInto(bytes, start, offset, offset + size)
                    offset += size
                    return size
                }
            }
            val pcm = AudioInputStream(queue, source, AudioSystem.NOT_SPECIFIED.toLong())
            if (!AudioSystem.isConversionSupported(target, source)) {
                close()
                return null
            }
            AudioSystem.getAudioInputStream(target, pcm).also { fadeStream = it }
        }
        val chunk = stream.readNBytes(length)
        if (chunk.isEmpty()) close()
        return chunk.takeIf { it.isNotEmpty() }
    }

    private fun audioPumpLoop() {
        while (isPumpRunning) {
            if (isPausedState) {
                try { Thread.sleep(20) } catch (_: Exception) {}
                continue
            }

            val active = activeSession
            val fading = fadingSession

            if (active == null) {
                try { Thread.sleep(20) } catch (_: Exception) {}
                continue
            }

            val error = active.failure
            if (error != null) {
                failSession(active, error)
                continue
            }
            val buffering = active.lineStartMicrosecondPosition < 0 && active.pcmQueue.size < 6 && !active.isEofReached
            val output = if (buffering && fading != null && !fading.isClosed) fading else active
            val format = output.format
            if (format == null) {
                Thread.sleep(10)
                continue
            }
            val line = ensureSharedLine(format)
            if (line == null) {
                failSession(active, "Unsupported audio output: $format")
                continue
            }
            if (fading != null && output === fading) {
                val fadingChunk = fading.pcmQueue.poll(20, TimeUnit.MILLISECONDS)
                if (fadingChunk != null) {
                    line.render(fadingChunk, format.sampleSizeInBits)
                } else if (fading.isEofReached && fading.pcmQueue.isEmpty()) {
                    fading.close()
                    fadingSession = null
                }
                continue
            }

            if (active !== activeSession) continue
            val activeChunk = active.pcmQueue.poll()

            if (activeChunk != null) {
                if (active.lineStartMicrosecondPosition < 0L) {
                    active.lineStartMicrosecondPosition = line.microsecondPosition
                    callback.onPlaybackStarted(active.id)
                    if (active.crossfadeDurationMs > 0L) {
                        val nowNano = System.nanoTime()
                        active.fadeStartTimeNano = nowNano
                        active.fadeDurationNano = active.crossfadeDurationMs * 1_000_000L
                        if (fading != null && !fading.isClosed) {
                            fading.fadeStartTimeNano = nowNano
                            fading.fadeDurationNano = active.fadeDurationNano
                        }
                    }
                }

                val startNano = active.fadeStartTimeNano
                val durNano = active.fadeDurationNano
                val elapsedNano = if (startNano > 0L) System.nanoTime() - startNano else 0L

                if (durNano > 0L && elapsedNano < durNano) {
                    val p = (elapsedNano.toDouble() / durNano.toDouble()).coerceIn(0.0, 1.0)
                    val gainActive = kotlin.math.sin(p * (kotlin.math.PI / 2)).toFloat().coerceIn(0f, 1f)
                    val gainFading = kotlin.math.cos(p * (kotlin.math.PI / 2)).toFloat().coerceIn(0f, 1f)

                    val fadingChunk = if (fading != null && !fading.isClosed) {
                        fading.readFade(format, activeChunk.size)
                    } else null

                    if (format.sampleSizeInBits == 24) {
                        activeChunk.mix24(gainActive, fadingChunk, gainFading)
                    } else if (fadingChunk != null) {
                        PcmGainProcessor.mixPcm(
                            activeChunk, activeChunk.size,
                            fadingChunk, fadingChunk.size,
                            gainActive, gainFading
                        )
                    } else {
                        PcmGainProcessor.applyGainDirect(activeChunk, activeChunk.size, gainActive)
                    }

                    if (fading != null && fading.isClosed) {
                        fading.close()
                        fadingSession = null
                    }
                } else if (fading != null) {
                    fading.close()
                    fadingSession = null
                }

                if (active !== activeSession) continue
                line.render(activeChunk, format.sampleSizeInBits)

                if (active.id == currentSessionId) {
                    val elapsedMs = (line.microsecondPosition - active.lineStartMicrosecondPosition) / 1000L
                    val currentPos = (active.seekPosMs + elapsedMs).coerceAtLeast(0L)
                    currentPositionMs = currentPos

                    val expectedDur = nearEndExpectedDurationMs.takeIf { it > 0 } ?: durationMs
                    val threshold = nearEndThresholdMs
                    if (!active.nearEndTriggered && expectedDur > 6000L && threshold > 0L && currentPos >= (expectedDur - threshold)) {
                        active.nearEndTriggered = true
                        try {
                            callback.onNearEnd(active.id)
                        } catch (_: Exception) {}
                    }
                }

            } else if (active.isEofReached && active.pcmQueue.isEmpty()) {
                if (active !== activeSession || active.failure != null) continue
                fading?.close()
                fadingSession = null
                val finishedSessionId = active.id
                active.close()
                activeSession = null
                isPlayingState = false
                currentPositionMs = durationMs
                try { line.drain() } catch (_: Exception) {}
                if (finishedSessionId == currentSessionId) {
                    try {
                        callback.onCompletion(finishedSessionId)
                    } catch (_: Exception) {}
                }
            } else if (fading != null && !fading.isClosed) {
                val fadingChunk = fading.readFade(format, 1024 * format.frameSize)
                if (fadingChunk != null) {
                    if (fading.fadeDurationNano > 0L) {
                        val elapsedNano = System.nanoTime() - fading.fadeStartTimeNano
                        val durNano = fading.fadeDurationNano
                        if (durNano > 0L && elapsedNano < durNano) {
                            val p = (elapsedNano.toDouble() / durNano.toDouble()).coerceIn(0.0, 1.0)
                            val gainFading = kotlin.math.cos(p * (kotlin.math.PI / 2)).toFloat().coerceIn(0f, 1f)
                            if (format.sampleSizeInBits == 24) fadingChunk.mix24(gainFading)
                            else PcmGainProcessor.applyGainDirect(fadingChunk, fadingChunk.size, gainFading)
                        }
                    }
                    line.render(fadingChunk, format.sampleSizeInBits)
                } else if (fading.isEofReached && fading.pcmQueue.isEmpty()) {
                    fading.close()
                    fadingSession = null
                }
            } else {
                try { Thread.sleep(10) } catch (_: Exception) {}
            }
        }
    }

    override fun pause() {
        isPausedState = true
        isPlayingState = false
        AudioVisualizer.reset()
    }

    override fun resume(resumePosMs: Long) {
        val session = activeSession
        val line = javaSoundLine
        if (session != null && session.lineStartMicrosecondPosition >= 0 && line != null && line.isOpen) {
            session.seekPosMs = resumePosMs
            session.lineStartMicrosecondPosition = line.microsecondPosition
        }
        currentPositionMs = resumePosMs
        isPlayingState = true
        isPausedState = false
    }

    override fun stop() {
        fadingSession?.close()
        fadingSession = null
        activeSession?.close()
        activeSession = null
        AudioVisualizer.reset()

        try {
            javaSoundLine?.stop()
            javaSoundLine?.flush()
        } catch (_: Exception) {}

        isPlayingState = false
        isPausedState = false
        currentPositionMs = 0L
    }

    override fun seekTo(positionMs: Long) {
        leadingSilenceSkipArmed = false
        currentPositionMs = positionMs
        AudioVisualizer.clearDelayQueue()
    }

    override fun setVolume(volume: Float) {
        currentVolume = volume.coerceIn(0f, 1f)
    }

    override fun getDurationMs(): Long = durationMs

    fun setDurationMs(dur: Long) {
        durationMs = dur
    }

    override fun getCurrentPositionMs(): Long {
        if (isPausedState) return currentPositionMs

        val session = activeSession
        val line = javaSoundLine
        if (session != null && line != null && line.isOpen) {
            val startPos = session.lineStartMicrosecondPosition
            if (startPos >= 0L) {
                val elapsedMs = (line.microsecondPosition - startPos) / 1000L
                val pos = (session.seekPosMs + elapsedMs).coerceAtLeast(0L)
                currentPositionMs = pos
                return pos
            }
            return session.seekPosMs
        }
        return currentPositionMs
    }

    override fun isPlaying(): Boolean = isPlayingState && !isPausedState

    override fun updateNearEndThreshold(thresholdMs: Long, expectedDurationMs: Long) {
        nearEndThresholdMs = thresholdMs
        nearEndExpectedDurationMs = expectedDurationMs
    }

    override fun release() {
        stop()
        isPumpRunning = false
        try {
            javaSoundLine?.close()
        } catch (_: Exception) {}
        javaSoundLine = null
    }
}
