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

enum class InkFrameRate(val fps: Int) {
    FPS_30(30), FPS_60(60)
}

enum class InkQuality(val key: String, val title: String, val pixels: Int, val meshWidth: Int) {
    HIGH("high", "Высокое качество", 225_000, 36),
    BALANCED("balanced", "Сбалансированный", 150_000, 30),
    ECONOMY("economy", "Экономичный", 110_000, 25)
}

// Carry fractional deadlines across refreshes, including 60 fps on 90 Hz screens.
internal class BackgroundCadence {
    private var next = 0L
    fun reset() { next = 0L }

    fun accept(now: Long, rate: InkFrameRate): Boolean {
        if (now + 500_000L < next) return false
        val interval = 1_000_000_000L / rate.fps
        if (next == 0L || now - next >= interval) next = now
        next += interval
        return true
    }
}
