package io.github.audiz.player

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * ⏰ Состояние таймера сна аудиоплеера.
 */
data class SleepTimerState(
    val isActive: Boolean = false,
    val remainingSeconds: Long = 0L,
    val durationMinutes: Int = 30,
    val finishAtEndOfTrack: Boolean = false,
    val waitingForTrackEnd: Boolean = false
)

/**
 * 🌀 Математические расчёты для непрерывного 3-виткового спирального слайдера таймера сна (1..180 мин).
 * Каждый полный оборот (60 мин) добавляет внешний виток Архимедовой спирали.
 */
object SleepTimerMath {
    const val MIN_MINUTES = 1
    const val MAX_MINUTES = 180
    const val MINUTES_PER_TURN = 60
    const val MAX_TURNS = 3

    fun clampMinutes(minutes: Int): Int = minutes.coerceIn(MIN_MINUTES, MAX_MINUTES)

    fun minutesToTurns(minutes: Int): Float =
        minutes.coerceIn(0, MAX_MINUTES) / MINUTES_PER_TURN.toFloat()

    fun spiralRadius(turns: Float, rStart: Float, pitch: Float): Float =
        rStart + turns * pitch

    /**
     * Угол по часовой стрелке от 12 часов в радианах: [0, 2*PI).
     */
    fun touchToAngleRadians(dx: Float, dy: Float): Float {
        var angle = atan2(dx.toDouble(), (-dy).toDouble())
        if (angle < 0.0) angle += 2.0 * PI
        return angle.toFloat()
    }

    /**
     * Определяет значение минут (1..180) по точке касания относительно центра спирали.
     * Выбирает ближайший виток спирали к расстоянию от центра.
     */
    fun tapToMinutes(dx: Float, dy: Float, rStart: Float, pitch: Float): Int {
        val angle = touchToAngleRadians(dx, dy)
        val fractionInTurn = (angle / (2.0 * PI)).toFloat()
        val distance = hypot(dx, dy)

        var bestTurn = 0
        var bestDiff = Float.MAX_VALUE
        for (turn in 0 until MAX_TURNS) {
            val t = turn + fractionInTurn
            val r = spiralRadius(t, rStart, pitch)
            val diff = abs(distance - r)
            if (diff < bestDiff) {
                bestDiff = diff
                bestTurn = turn
            }
        }
        // Отдельно проверяем конец 3-го витка (около 180 минут у 12 часов)
        if (fractionInTurn <= 0.12f) {
            val endR = spiralRadius(MAX_TURNS.toFloat() + fractionInTurn, rStart, pitch)
            if (abs(distance - endR) < bestDiff) {
                return MAX_MINUTES
            }
        }

        val minutes = ((bestTurn + fractionInTurn) * MINUTES_PER_TURN).roundToInt()
        return clampMinutes(minutes)
    }

    /**
     * Непрерывно обновляет накопленные минуты при круговом перетаскивании через 12 часов
     * (переход на внешний или внутренний виток спирали).
     */
    fun applyDragAngleDelta(
        currentMinutes: Float,
        previousAngleRad: Float,
        newAngleRad: Float
    ): Float {
        var delta = (newAngleRad - previousAngleRad).toDouble()
        val twoPi = 2.0 * PI
        while (delta > PI) delta -= twoPi
        while (delta < -PI) delta += twoPi
        val deltaMinutes = (delta / twoPi).toFloat() * MINUTES_PER_TURN
        return (currentMinutes + deltaMinutes).coerceIn(MIN_MINUTES.toFloat(), MAX_MINUTES.toFloat())
    }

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
