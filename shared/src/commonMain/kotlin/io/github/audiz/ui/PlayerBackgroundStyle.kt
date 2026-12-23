package io.github.audiz.ui

/**
 * 🎨 Доступные стили живого фона полноэкранного плеера.
 */
enum class PlayerBackgroundStyle(
    val key: String,
    val title: String,
    val description: String,
) {
    SILK(
        key = "silk",
        title = "Шёлк",
        description = "Плавное мягкое перетекание оттенков обложки",
    ),
    FLUID_GLITTER(
        key = "fluid_glitter",
        title = "Жидкие краски",
        description = "Мраморные потоки краски с мерцающими блёстками",
    );

    companion object {
        fun fromKey(key: String?): PlayerBackgroundStyle {
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: SILK
        }
    }
}

enum class InkFrameRate(val key: String, val fps: Int?) {
    FPS_30("30", 30),
    FPS_60("60", 60),
    DISPLAY("display", null);

    internal val fixedIntervalNs = fps?.let { 1_000_000_000L / it }

    companion object {
        fun fromKey(key: String?): InkFrameRate = entries.firstOrNull { it.key == key } ?: FPS_60
    }
}

enum class InkQuality(val key: String, val title: String, val pixels: Int, val meshWidth: Int) {
    HIGH("high", "Высокое качество", 225_000, 36),
    BALANCED("balanced", "Сбалансированный", 150_000, 30),
    ECONOMY("economy", "Экономичный", 110_000, 25)
}

// Carry fractional deadlines across refreshes, including 60 fps on 90 Hz screens.
internal class BackgroundCadence {
    private var next = 0L
    private var previous = Long.MIN_VALUE
    private var lastRate: InkFrameRate? = null

    fun reset() {
        previous = Long.MIN_VALUE
        next = 0L
    }

    // Zero marks a skipped frame or a new time origin after suspension.
    fun elapsedNs(now: Long, rate: InkFrameRate): Long {
        val elapsed = now - previous
        if (previous == Long.MIN_VALUE || elapsed > 250_000_000L || elapsed < 0L) {
            previous = now
            next = 0L
            return 0L
        }
        if (elapsed == 0L) return 0L
        if (rate != lastRate) {
            lastRate = rate
            next = 0L
        }
        val interval = rate.fixedIntervalNs
        if (interval != null) {
            if (now + 500_000L < next) return 0L
            if (next == 0L || now - next >= interval) next = now
            next += interval
        }
        previous = now
        return elapsed
    }
}
