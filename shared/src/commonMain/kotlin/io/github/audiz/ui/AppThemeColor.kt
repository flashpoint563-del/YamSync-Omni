package io.github.audiz.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * 🎨 Предустановленные варианты акцентного цвета приложения.
 * По умолчанию используется [MULTICOLOR] — разноцветная палитра с отдельными акцентами для разделов.
 */
enum class AppAccentColor(
    val key: String,
    val title: String,
    val previewColor: Color,
    val secondaryColor: Color,
    val primaryDark: Color,
    val onPrimaryDark: Color,
    val primaryContainerDark: Color,
    val onPrimaryContainerDark: Color,
    val primaryLight: Color,
    val onPrimaryLight: Color,
    val primaryContainerLight: Color,
    val onPrimaryContainerLight: Color
) {
    MULTICOLOR(
        key = "multicolor",
        title = "Разноцветный",
        previewColor = Color(0xFFFA2D48),
        secondaryColor = Color(0xFF9D4EDD),
        primaryDark = Color(0xFFFF375F),
        onPrimaryDark = Color(0xFFFFFFFF),
        primaryContainerDark = Color(0xFF6B1020),
        onPrimaryContainerDark = Color(0xFFFFD9DF),
        primaryLight = Color(0xFFE11D48),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFFFE4E6),
        onPrimaryContainerLight = Color(0xFF3B0011)
    ),
    CRIMSON(
        key = "crimson",
        title = "Алый",
        previewColor = Color(0xFFFA2D48),
        secondaryColor = Color(0xFF9D4EDD),
        primaryDark = Color(0xFFFF5C72),
        onPrimaryDark = Color(0xFFFFFFFF),
        primaryContainerDark = Color(0xFF6B1020),
        onPrimaryContainerDark = Color(0xFFFFD9DF),
        primaryLight = Color(0xFFE11D48),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFFFE4E6),
        onPrimaryContainerLight = Color(0xFF3B0011)
    ),
    CORAL(
        key = "coral",
        title = "Коралл",
        previewColor = Color(0xFFFB7185),
        secondaryColor = Color(0xFFF43F5E),
        primaryDark = Color(0xFFFB7185),
        onPrimaryDark = Color(0xFF4C0018),
        primaryContainerDark = Color(0xFF700027),
        onPrimaryContainerDark = Color(0xFFFFD9DF),
        primaryLight = Color(0xFFE11D48),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFFFE4E6),
        onPrimaryContainerLight = Color(0xFF3B0011)
    ),
    ORANGE(
        key = "orange",
        title = "Оранжевый",
        previewColor = Color(0xFFFB923C),
        secondaryColor = Color(0xFFFA2D48),
        primaryDark = Color(0xFFFB923C),
        onPrimaryDark = Color(0xFF4E1D00),
        primaryContainerDark = Color(0xFF712D00),
        onPrimaryContainerDark = Color(0xFFFFDCC5),
        primaryLight = Color(0xFFEA580C),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFFFEDD5),
        onPrimaryContainerLight = Color(0xFF381000)
    ),
    YANDEX(
        key = "yandex",
        title = "Жёлтый",
        previewColor = Color(0xFFFFCC00),
        secondaryColor = Color(0xFFFB923C),
        primaryDark = Color(0xFFFFCC00),
        onPrimaryDark = Color(0xFF241A00),
        primaryContainerDark = Color(0xFF574300),
        onPrimaryContainerDark = Color(0xFFFFE088),
        primaryLight = Color(0xFFD99400),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFFFE799),
        onPrimaryContainerLight = Color(0xFF2E2000)
    ),
    LIME(
        key = "lime",
        title = "Лайм",
        previewColor = Color(0xFFA3E635),
        secondaryColor = Color(0xFF10B981),
        primaryDark = Color(0xFFA3E635),
        onPrimaryDark = Color(0xFF1A2E05),
        primaryContainerDark = Color(0xFF3F6212),
        onPrimaryContainerDark = Color(0xFFECFCCB),
        primaryLight = Color(0xFF65A30D),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFECFCCB),
        onPrimaryContainerLight = Color(0xFF1A2E05)
    ),
    EMERALD(
        key = "emerald",
        title = "Изумруд",
        previewColor = Color(0xFF2DD881),
        secondaryColor = Color(0xFF0EA5E9),
        primaryDark = Color(0xFF2DD881),
        onPrimaryDark = Color(0xFF00381E),
        primaryContainerDark = Color(0xFF00522E),
        onPrimaryContainerDark = Color(0xFF67F8A7),
        primaryLight = Color(0xFF059669),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFA7F3D0),
        onPrimaryContainerLight = Color(0xFF002111)
    ),
    TEAL(
        key = "teal",
        title = "Бирюзовый",
        previewColor = Color(0xFF2DD4BF),
        secondaryColor = Color(0xFF38BDF8),
        primaryDark = Color(0xFF2DD4BF),
        onPrimaryDark = Color(0xFF042F2E),
        primaryContainerDark = Color(0xFF115E59),
        onPrimaryContainerDark = Color(0xFFCCFBF1),
        primaryLight = Color(0xFF0D9488),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFCCFBF1),
        onPrimaryContainerLight = Color(0xFF042F2E)
    ),
    CYAN(
        key = "cyan",
        title = "Лазурный",
        previewColor = Color(0xFF38BDF8),
        secondaryColor = Color(0xFF6366F1),
        primaryDark = Color(0xFF38BDF8),
        onPrimaryDark = Color(0xFF00354A),
        primaryContainerDark = Color(0xFF004D6A),
        onPrimaryContainerDark = Color(0xFFBAE6FD),
        primaryLight = Color(0xFF0284C7),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFE0F2FE),
        onPrimaryContainerLight = Color(0xFF001E2B)
    ),
    INDIGO(
        key = "indigo",
        title = "Индиго",
        previewColor = Color(0xFF818CF8),
        secondaryColor = Color(0xFFA855F7),
        primaryDark = Color(0xFF818CF8),
        onPrimaryDark = Color(0xFF1E1B4B),
        primaryContainerDark = Color(0xFF3730A3),
        onPrimaryContainerDark = Color(0xFFE0E7FF),
        primaryLight = Color(0xFF4F46E5),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFE0E7FF),
        onPrimaryContainerLight = Color(0xFF1E1B4B)
    ),
    PURPLE(
        key = "purple",
        title = "Фиолетовый",
        previewColor = Color(0xFFD0BCFF),
        secondaryColor = Color(0xFFEC4899),
        primaryDark = Color(0xFFD0BCFF),
        onPrimaryDark = Color(0xFF381E72),
        primaryContainerDark = Color(0xFF4F378B),
        onPrimaryContainerDark = Color(0xFFEADDFF),
        primaryLight = Color(0xFF6750A4),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFEADDFF),
        onPrimaryContainerLight = Color(0xFF21005D)
    ),
    FUCHSIA(
        key = "fuchsia",
        title = "Пурпурный",
        previewColor = Color(0xFFE879F9),
        secondaryColor = Color(0xFF818CF8),
        primaryDark = Color(0xFFE879F9),
        onPrimaryDark = Color(0xFF4A044E),
        primaryContainerDark = Color(0xFF86198F),
        onPrimaryContainerDark = Color(0xFFFAE8FF),
        primaryLight = Color(0xFFC026D3),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFFAE8FF),
        onPrimaryContainerLight = Color(0xFF4A044E)
    ),
    PINK(
        key = "pink",
        title = "Розовый",
        previewColor = Color(0xFFF472B6),
        secondaryColor = Color(0xFFA855F7),
        primaryDark = Color(0xFFF472B6),
        onPrimaryDark = Color(0xFF500724),
        primaryContainerDark = Color(0xFF9D174D),
        onPrimaryContainerDark = Color(0xFFFCE7F3),
        primaryLight = Color(0xFFDB2777),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFFCE7F3),
        onPrimaryContainerLight = Color(0xFF500724)
    ),
    SILVER(
        key = "silver",
        title = "Серебро",
        previewColor = Color(0xFF94A3B8),
        secondaryColor = Color(0xFF64748B),
        primaryDark = Color(0xFFCBD5E1),
        onPrimaryDark = Color(0xFF0F172A),
        primaryContainerDark = Color(0xFF334155),
        onPrimaryContainerDark = Color(0xFFF1F5F9),
        primaryLight = Color(0xFF475569),
        onPrimaryLight = Color(0xFFFFFFFF),
        primaryContainerLight = Color(0xFFE2E8F0),
        onPrimaryContainerLight = Color(0xFF0F172A)
    );

    val isMulticolor: Boolean
        get() = this == MULTICOLOR

    companion object {
        val selectableSwatches: List<AppAccentColor>
            get() = entries.filter { it != MULTICOLOR }

        fun fromKey(key: String): AppAccentColor {
            val trimmed = key.trim()
            if (trimmed.isEmpty() ||
                trimmed.equals("multicolor", ignoreCase = true) ||
                trimmed.equals("multi", ignoreCase = true) ||
                trimmed.equals("default", ignoreCase = true) ||
                trimmed.equals("none", ignoreCase = true) ||
                trimmed.equals("off", ignoreCase = true) ||
                trimmed.equals("disabled", ignoreCase = true)
            ) {
                return MULTICOLOR
            }
            val normalized = if (trimmed.equals("ruby", ignoreCase = true)) "coral" else trimmed
            return entries.firstOrNull { it.key.equals(normalized, ignoreCase = true) } ?: MULTICOLOR
        }
    }
}

/**
 * Единая палитра акцентов для Liquid Glass:
 * в режиме [AppAccentColor.MULTICOLOR] задаёт отдельные фирменные цвета по смысловым ролям разделов,
 * а при выборе однотонного свотча синхронизирует все роли в единую гамму.
 */
@Immutable
data class LiquidAccentPalette(
    val accent: AppAccentColor,
    val isAccentEnabled: Boolean,
    val primary: Color,
    val secondary: Color,
    val onSolid: Color,
    val tintContainer: Color,
    val tintBorder: Color,
    val badgeGradientStart: Color,
    val badgeGradientEnd: Color,
    val ambientPrimary: Color,
    val ambientSecondary: Color,
    val isMulticolor: Boolean = false,
    val ambientTertiary: Color = secondary,
    val favoriteAccent: Color = primary,
    val offlineAccent: Color = primary,
    val libraryAccent: Color = primary,
    val historyAccent: Color = primary,
    val syncAccent: Color = primary,
    val popularStart: Color = primary,
    val popularEnd: Color = secondary,
    val waveStart: Color = badgeGradientStart,
    val waveEnd: Color = badgeGradientEnd
)

fun buildLiquidAccentPalette(
    isDark: Boolean,
    accent: AppAccentColor
): LiquidAccentPalette {
    val primary = if (isDark) accent.primaryDark else accent.primaryLight
    val onSolid = if (primary.luminance() > 0.52f) Color(0xFF0F172A) else Color.White

    if (accent.isMulticolor) {
        return LiquidAccentPalette(
            accent = accent,
            isAccentEnabled = true,
            primary = primary,
            secondary = accent.secondaryColor,
            onSolid = Color.White,
            tintContainer = primary.copy(alpha = if (isDark) 0.18f else 0.12f),
            tintBorder = primary.copy(alpha = if (isDark) 0.42f else 0.34f),
            badgeGradientStart = Color(0xFFFA2D48).copy(alpha = if (isDark) 0.84f else 0.90f),
            badgeGradientEnd = Color(0xFF9D4EDD).copy(alpha = if (isDark) 0.80f else 0.84f),
            ambientPrimary = Color(0xFFFA2D48),
            ambientSecondary = Color(0xFF7C3AED),
            isMulticolor = true,
            ambientTertiary = Color(0xFF38BDF8),
            favoriteAccent = if (isDark) Color(0xFFFF375F) else Color(0xFFE11D48),
            offlineAccent = if (isDark) Color(0xFF2DD881) else Color(0xFF059669),
            libraryAccent = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7),
            historyAccent = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706),
            syncAccent = if (isDark) Color(0xFF2DD4BF) else Color(0xFF0D9488),
            popularStart = Color(0xFFFF6B35),
            popularEnd = Color(0xFFFA2D48),
            waveStart = Color(0xFFFA2D48),
            waveEnd = Color(0xFF7C3AED)
        )
    }

    return LiquidAccentPalette(
        accent = accent,
        isAccentEnabled = true,
        primary = primary,
        secondary = accent.secondaryColor,
        onSolid = onSolid,
        tintContainer = primary.copy(alpha = if (isDark) 0.18f else 0.12f),
        tintBorder = primary.copy(alpha = if (isDark) 0.42f else 0.34f),
        badgeGradientStart = primary.copy(alpha = if (isDark) 0.78f else 0.85f),
        badgeGradientEnd = accent.secondaryColor.copy(alpha = if (isDark) 0.72f else 0.78f),
        ambientPrimary = accent.previewColor,
        ambientSecondary = accent.secondaryColor,
        isMulticolor = false,
        ambientTertiary = accent.secondaryColor,
        favoriteAccent = primary,
        offlineAccent = primary,
        libraryAccent = primary,
        historyAccent = primary,
        syncAccent = primary,
        popularStart = primary,
        popularEnd = accent.secondaryColor,
        waveStart = accent.previewColor,
        waveEnd = accent.secondaryColor
    )
}

val LocalLiquidAccentPalette = compositionLocalOf {
    buildLiquidAccentPalette(isDark = true, accent = AppAccentColor.MULTICOLOR)
}

/**
 * Генерирует адаптированную цветовую схему Material 3 на основе выбранного акцентного цвета.
 */
fun buildAppColorScheme(isDark: Boolean, accent: AppAccentColor): ColorScheme {
    val baseScheme = if (isDark) darkColorScheme() else lightColorScheme()
    return if (isDark) {
        baseScheme.copy(
            primary = accent.primaryDark,
            onPrimary = accent.onPrimaryDark,
            primaryContainer = accent.primaryContainerDark,
            onPrimaryContainer = accent.onPrimaryContainerDark,
            inversePrimary = accent.primaryLight,
        )
    } else {
        baseScheme.copy(
            primary = accent.primaryLight,
            onPrimary = accent.onPrimaryLight,
            primaryContainer = accent.primaryContainerLight,
            onPrimaryContainer = accent.onPrimaryContainerLight,
            inversePrimary = accent.primaryDark,
        )
    }
}
