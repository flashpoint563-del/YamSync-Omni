package io.github.audiz.player

/**
 * ⏰ Состояние таймера сна аудиоплеера.
 */
data class SleepTimerState(
    val isActive: Boolean = false,
    val remainingSeconds: Long = 0L,
    val durationMinutes: Int = SleepTimerMath.DEFAULT_MINUTES,
    val finishAtEndOfTrack: Boolean = false,
    val waitingForTrackEnd: Boolean = false,
    val totalSeconds: Long = durationMinutes * 60L
)

object SleepTimerMath {
    const val MIN_MINUTES = 1
    const val MAX_MINUTES = 180
    const val DEFAULT_MINUTES = 30

    fun clampMinutes(minutes: Int): Int = minutes.coerceIn(MIN_MINUTES, MAX_MINUTES)

    fun restoredMinutes(value: String?): Int =
        value?.toIntOrNull()?.let(::clampMinutes) ?: DEFAULT_MINUTES

    fun formatDurationMinutes(minutes: Int): String {
        val clamped = clampMinutes(minutes)
        val hours = clamped / 60
        val mins = clamped % 60
        return when {
            hours == 0 -> "$mins мин"
            mins == 0 -> "$hours ч"
            else -> "$hours ч $mins мин"
        }
    }

    fun formatCountdown(remainingSeconds: Long): String {
        val total = remainingSeconds.coerceAtLeast(0L)
        val hours = total / 3600L
        val mins = (total % 3600L) / 60L
        val secs = total % 60L
        return if (hours > 0L) {
            "$hours:${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
        } else {
            "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
        }
    }
}
