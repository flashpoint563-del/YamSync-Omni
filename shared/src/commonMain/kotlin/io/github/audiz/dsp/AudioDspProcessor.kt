package io.github.audiz.dsp

import kotlin.math.*

/**
 * Независимый инстанс фильтров DSP для обработки одного аудиопотока.
 * Каждый плеер/процессор должен иметь свой собственный [AudioDspProcessor],
 * чтобы фильтры разных треков не смешивались и не вызывали треск во время кроссфейда.
 */
class AudioDspProcessor {
    private var sampleRate: Float = 44100f

    private val hpfFilter = BiquadFilter()
    private val bandFilters = Array(10) { BiquadFilter() }
    private val lpfFilter = BiquadFilter()
    private val viperBassDsp = ViperBassDsp()
    private val dynamicBassDsp = DynamicBassDsp()
    private var envState = 0f

    private var lastStateHash = 0

    private fun smoothLimit(x: Float): Float {
        val t = 0.90f
        val ax = abs(x)
        if (ax <= t) return x
        val sign = if (x >= 0f) 1f else -1f
        return sign * (t + (1f - t) * tanh((ax - t) / (1f - t)))
    }

    fun setSampleRate(rate: Float) {
        if (rate <= 8000f) return
        if (rate != sampleRate) {
            sampleRate = rate
            lastStateHash = 0
        }
    }

    private fun updateFromState(state: EqualizerEngine.State) {
        val currentHash = state.hashCode() xor sampleRate.hashCode()
        if (currentHash == lastStateHash) return
        lastStateHash = currentHash

        if (!state.isEnabled && !state.viperBassEnabled && !state.dynBassEnabled) {
            hpfFilter.setBypass()
            for (f in bandFilters) f.setBypass()
            lpfFilter.setBypass()
            viperBassDsp.setBand1(0, 60f, 0f)
            dynamicBassDsp.setPresetAndGain(0, 0f)
            return
        }

        hpfFilter.configureHighPass(sampleRate, state.hpfHz)

        val gains = state.gains
        for (i in 0..9) {
            val freq = EqualizerEngine.STANDARD_FREQUENCIES[i]
            val gain = gains[i]
            bandFilters[i].configurePeaking(sampleRate, freq, gain)
        }

        lpfFilter.configureLowPass(sampleRate, state.lpfHz)

        viperBassDsp.setSampleRate(sampleRate)
        if (state.viperBassEnabled) {
            viperBassDsp.setBand1(state.viperBassMode, state.viperBassCutoffHz, state.viperBassGainDb)
        } else {
            viperBassDsp.setBand1(0, 60f, 0f)
        }

        dynamicBassDsp.setSampleRate(sampleRate)
        if (state.dynBassEnabled) {
            dynamicBassDsp.setPresetAndGain(state.dynBassPreset, state.dynBassGainPct)
        } else {
            dynamicBassDsp.setPresetAndGain(0, 0f)
        }
    }

    fun processPcm(buffer: ByteArray, bytesRead: Int, state: EqualizerEngine.State, channelCount: Int = 2, sampleBytes: Int = 2) {
        updateFromState(state)

        if (!state.isEnabled && !state.viperBassEnabled && !state.dynBassEnabled) return

        require(sampleBytes == 2 || sampleBytes == 3)
        val scale = if (sampleBytes == 3) 8388608 else 32768
        fun readSample(offset: Int): Float {
            val high = offset + sampleBytes - 1
            var value = buffer[high].toInt()
            for (index in high - 1 downTo offset) {
                value = (value shl 8) or (buffer[index].toInt() and 255)
            }
            return value / scale.toFloat()
        }

        fun writeSample(offset: Int, sample: Float) {
            val value = (sample * (scale - 1)).roundToInt().coerceIn(-scale, scale - 1)
            for (index in 0 until sampleBytes) {
                buffer[offset + index] = (value shr (8 * index)).toByte()
            }
        }

        if (channelCount <= 1) {
            var i = 0
            while (i + sampleBytes <= bytesRead) {
                var s = readSample(i)

                if (state.isEnabled) {
                    s = hpfFilter.processLeft(s)
                    for (k in 0..9) {
                        s = bandFilters[k].processLeft(s)
                    }
                    s = lpfFilter.processLeft(s)
                }

                if (state.viperBassEnabled) {
                    s = viperBassDsp.processSample(s, 0)
                }

                if (state.dynBassEnabled) {
                    s = dynamicBassDsp.processStereo(s, s).first
                }

                if (state.limiterEnabled) {
                    val attackCoef = exp(-1.0f / (0.0005f * sampleRate))
                    val releaseCoef = exp(-1.0f / (0.080f * sampleRate))
                    val peak = abs(s)
                    envState = if (peak > envState) {
                        attackCoef * envState + (1.0f - attackCoef) * peak
                    } else {
                        releaseCoef * envState + (1.0f - releaseCoef) * peak
                    }
                    if (envState > 0.92f) {
                        s *= 0.92f / envState
                    }
                    s = smoothLimit(s)
                }

                writeSample(i, s)
                i += sampleBytes
            }
            return
        }

        var i = 0
        while (i + 2 * sampleBytes <= bytesRead) {
            var l = readSample(i)
            var r = readSample(i + sampleBytes)

            if (state.isEnabled) {
                // 1. Срез НЧ (HPF)
                l = hpfFilter.processLeft(l)
                r = hpfFilter.processRight(r)

                // 2. 10 полос эквалайзера
                for (k in 0..9) {
                    val filter = bandFilters[k]
                    l = filter.processLeft(l)
                    r = filter.processRight(r)
                }

                // 3. Срез ВЧ (LPF)
                l = lpfFilter.processLeft(l)
                r = lpfFilter.processRight(r)
            }

            if (state.viperBassEnabled) {
                l = viperBassDsp.processSample(l, 0)
                r = viperBassDsp.processSample(r, 1)
            }

            if (state.dynBassEnabled) {
                val stereo = dynamicBassDsp.processStereo(l, r)
                l = stereo.first
                r = stereo.second
            }

            // Защита от клипинга (Peak Limiter & Soft-Knee Clipper)
            if (state.limiterEnabled) {
                val attackCoef = exp(-1.0f / (0.0005f * sampleRate))
                val releaseCoef = exp(-1.0f / (0.080f * sampleRate))

                val peak = maxOf(abs(l), abs(r))
                if (peak > envState) {
                    envState = attackCoef * envState + (1.0f - attackCoef) * peak
                } else {
                    envState = releaseCoef * envState + (1.0f - releaseCoef) * peak
                }

                if (envState > 0.92f) {
                    val envGain = 0.92f / envState
                    l *= envGain
                    r *= envGain
                }

                l = smoothLimit(l)
                r = smoothLimit(r)
            }

            // Ограничение амплитуды (soft clamp)
            writeSample(i, l)
            writeSample(i + sampleBytes, r)
            i += 2 * sampleBytes
        }
    }
}
