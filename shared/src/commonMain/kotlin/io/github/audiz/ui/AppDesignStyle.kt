package io.github.audiz.ui

/**
 * 🎨 Доступные стили оформления (дизайн-системы) приложения.
 */
enum class AppDesignStyle(
    val key: String,
    val title: String,
    val description: String,
    val isAvailable: Boolean = true
) {
    LIQUID_GLASS(
        key = "liquid_glass",
        title = "Liquid Glass",
        description = "Глянцевый дизайн с матовым стеклом, мягкими скруглениями и глубиной",
        isAvailable = true
    ),
    DEJA_VU(
        key = "deja_vu",
        title = "Deja Vu",
        description = "Новый стиль интерфейса — скоро появится",
        isAvailable = false
    );

    companion object {
        fun fromKey(key: String?): AppDesignStyle {
            val matched = entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
            return if (matched != null && matched.isAvailable) matched else LIQUID_GLASS
        }
    }
}
