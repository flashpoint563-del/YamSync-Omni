package io.github.audiz.api

import kotlin.math.roundToInt

/** Bits per millisecond are numerically equal to decimal kilobits per second. */
fun averageBitrateKbps(bytes: Long?, durationMs: Double?): Int? {
    if (bytes == null || bytes <= 0 || durationMs == null || durationMs <= 0) return null
    return (bytes * 8.0 / durationMs).takeIf { it in 0.5..Int.MAX_VALUE.toDouble() }?.roundToInt()
}
