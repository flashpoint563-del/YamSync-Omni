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
