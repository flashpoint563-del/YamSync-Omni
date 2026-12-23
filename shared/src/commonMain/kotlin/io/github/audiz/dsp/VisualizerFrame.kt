package io.github.audiz.dsp

import io.github.audiz.synchronized

/** All indicators driven by the same frame clock share one read-only physics snapshot. */
internal class DisplayFrames(count: Int, private val source: Source) {
    fun interface Source {
        fun advance(dt: Float): VisualizerFrame
    }

    val resting = VisualizerFrame(
        FloatArray(count) { VisualizerConstants.RESTING_LEVEL },
        FloatArray(count) { VisualizerConstants.RESTING_LEVEL }
    )
    private var lastTimeNs = Long.MIN_VALUE
    private var frame = resting

    fun at(timeNs: Long, initialDt: Float): VisualizerFrame = synchronized(this) {
        if (timeNs != lastTimeNs) {
            // A newly attached indicator may have a different ticker interval.
            val dt = if (lastTimeNs != Long.MIN_VALUE && timeNs > lastTimeNs &&
                timeNs - lastTimeNs <= 50_000_000L
            ) (timeNs - lastTimeNs) / 1_000_000_000f else initialDt
            frame = source.advance(dt.coerceIn(.005f, .05f))
            lastTimeNs = timeNs
        }
        frame
    }

    fun reset() = synchronized(this) {
        lastTimeNs = Long.MIN_VALUE
        frame = resting
    }

    // Pausing one view must not clear the delay queue of another visible indicator.
    fun fade(previous: VisualizerFrame, dt: Float): VisualizerFrame {
        val floor = VisualizerConstants.RESTING_LEVEL
        val levels = FloatArray(previous.levels.size) { i ->
            val level = previous.levels[i]
            maxOf(floor, level - (level - floor) * (dt * 8f))
        }
        return VisualizerFrame(levels, resting.peakCaps)
    }
}

/**
 * 📦 Кадр спектрального визуализатора Winamp Pro для отрисовки в UI
 * @property levels Текущие высоты столбиков (0.0 .. 1.0)
 * @property peakCaps Парящие пиковые засечки (Peak Caps) (0.0 .. 1.0)
 */
data class VisualizerFrame(
    val levels: FloatArray,
    val peakCaps: FloatArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VisualizerFrame) return false
        if (!levels.contentEquals(other.levels)) return false
        return peakCaps.contentEquals(other.peakCaps)
    }

    override fun hashCode(): Int {
        var result = levels.contentHashCode()
        result = 31 * result + peakCaps.contentHashCode()
        return result
    }
}

/**
 * ⚙️ Общие базовые константы спектральной баллистики и визуализации
 */
internal object VisualizerConstants {
    const val RESTING_LEVEL = 0.15f

    // 5-полосная и 25-полосная студийная баллистика Winamp Pro
    const val BAR_HOLD_SEC = 0.060f       // 60 мс фиксация удара бочки/баса
    const val BAR_GRAVITY = 4.2f          // Ускорение падения столбиков (g ≈ 4.2 / s²)
    const val PEAK_CAP_HOLD_SEC = 0.280f  // 280 мс парение пиковой засечки
    const val PEAK_CAP_GRAVITY = 2.8f     // Ускорение падения пиковой засечки

    // Базовые границы адаптивной физики (Медленный темп <-> Быстрый темп)
    const val SLOW_BAR_HOLD_SEC = 0.055f    // Мягкое удержание на плавных частях
    const val FAST_BAR_HOLD_SEC = 0.024f    // Аккуратная отсечка на ритме
    const val SLOW_BAR_ATTACK_SEC = 0.032f  // Плавный подъём на спокойной музыке без резких рывков
    const val FAST_BAR_ATTACK_SEC = 0.018f  // Отзывчивый, но мягкий отклик на бите (без мгновенного скачка за 1 кадр)
    const val SLOW_BAR_RELEASE_SEC = 0.21f  // Плавное затухание без дёрганья
    const val FAST_BAR_RELEASE_SEC = 0.115f // Сбалансированный возврат между ударами

    const val SLOW_PEAK_HOLD_SEC = 0.300f   // Парение пиковых засечек на медленном темпе
    const val FAST_PEAK_HOLD_SEC = 0.180f   // Сброс засечек на активном бите
    const val SLOW_PEAK_GRAVITY = 1.90f
    const val FAST_PEAK_GRAVITY = 3.60f

    // 🎛️ 25 частотных полос (22.5 Гц .. 17.0 кГц, логарифмическая шкала Winamp Pro)
    val FREQ_RANGES_25 = arrayOf(
        22.5f to 29.3f,      // 0: ~26 Гц (Суб-бас)
        29.3f to 38.2f,      // 1: ~33 Гц
        38.2f to 49.8f,      // 2: ~44 Гц
        49.8f to 65.0f,      // 3: ~57 Гц (Бочка / Kick)
        65.0f to 84.7f,      // 4: ~74 Гц
        84.7f to 110.4f,     // 5: ~97 Гц
        110.4f to 143.9f,    // 6: ~126 Гц (Бас-гитара)
        143.9f to 187.6f,    // 7: ~164 Гц
        187.6f to 244.6f,    // 8: ~214 Гц
        244.6f to 318.8f,    // 9: ~279 Гц (Теплота / Низкая середина)
        318.8f to 415.6f,    // 10: ~364 Гц
        415.6f to 541.8f,    // 11: ~475 Гц
        541.8f to 706.2f,    // 12: ~619 Гц (Вокал / Тело)
        706.2f to 920.6f,    // 13: ~806 Гц
        920.6f to 1200.1f,   // 14: ~1.05 кГц
        1200.1f to 1564.4f,  // 15: ~1.37 кГц
        1564.4f to 2039.3f,  // 16: ~1.79 кГц (Разборчивость)
        2039.3f to 2658.4f,  // 17: ~2.33 кГц
        2658.4f to 3465.3f,  // 18: ~3.03 кГц (Атака малого барабана)
        3465.3f to 4517.2f,  // 19: ~3.96 кГц
        4517.2f to 5888.5f,  // 20: ~5.16 кГц (Яркость)
        5888.5f to 7676.0f,  // 21: ~6.72 кГц
        7676.0f to 10006.1f, // 22: ~8.76 кГц (Хай-хеты)
        10006.1f to 13043.6f,// 23: ~11.4 кГц (Тарелки)
        13043.6f to 17000.0f // 24: ~14.9 кГц (Воздух, выше типичного среза MP3/AAC не пустует)
    )
}
