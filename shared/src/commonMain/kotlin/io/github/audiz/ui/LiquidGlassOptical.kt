package io.github.audiz.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
import dev.chrisbanes.haze.HazeState
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.WinampLcdBox
import io.github.audiz.ui.dejavu.WinampPanel
import io.github.audiz.ui.dejavu.WinampTitleBar
import io.github.audiz.ui.dejavu.winampOutsetBevel

/**
 * Текущий стиль дизайна приложения (передаётся из App.kt ко всем диалогам и всплывающим меню).
 */
val LocalAppDesignStyle = compositionLocalOf { AppDesignStyle.LIQUID_GLASS }

/**
 * Сигнализирует фоновым экранам/индикаторам, что они полностью перекрыты непрозрачным экраном
 * (например, развёрнутым полноэкранным плеером), чтобы приостанавливать фоновые декоративные тикеры.
 */
val LocalBackdropObscured = compositionLocalOf { false }

/**
 * Варианты оптического Liquid Glass:
 * - CLEAR_GLASS (A): максимальная прозрачность, минимальный blur, чёткое преломление краёв (мини-плеер).
 * - OPTICAL_GLASS (B): как Variant A, но с лёгкой матовостью (верхние шапки).
 * - DARK_LIQUID_GLASS (C): тёмное оптическое стекло с глубинным поглощением света и белым текстом (настройки, диалоги, меню).
 */
enum class LiquidGlassVariant(
    val shortCode: String,
    val title: String,
    val subtitle: String
) {
    CLEAR_GLASS(
        shortCode = "A",
        title = "Variant A — Clear Glass",
        subtitle = "Мин. blur • высокая прозрачность • чёткий край"
    ),
    OPTICAL_GLASS(
        shortCode = "B",
        title = "Variant B — Frosted Clear Glass",
        subtitle = "Как A, с лёгкой матовостью • для шапок"
    ),
    DARK_LIQUID_GLASS(
        shortCode = "C",
        title = "Variant C — Dark Liquid Glass",
        subtitle = "Тёмное стекло • поглощение • оптический объём"
    )
}

@Immutable
data class LiquidGlassOpticalConfig(
    val blurRadius: Dp,
    val refractionDepth: Dp,
    val bevelWidth: Dp,
    val innerMagnification: Float,
    val chromaticAberration: Float,
    val tintColor: Color,
    val tintAlpha: Float,
    val absorptionColor: Color,
    val specularStrength: Float,
    val outerShadowBlur: Dp,
    val outerShadowAlpha: Float,
    val lightAdaptiveTintMax: Float = 0f
)

fun resolveLiquidGlassConfig(
    variant: LiquidGlassVariant,
    isDarkTheme: Boolean
): LiquidGlassOpticalConfig = when (variant) {
    LiquidGlassVariant.CLEAR_GLASS -> LiquidGlassOpticalConfig(
        blurRadius = 3.dp,
        refractionDepth = 20.dp,
        bevelWidth = 22.dp,
        innerMagnification = 0.08f,
        chromaticAberration = 0.09f,
        tintColor = if (isDarkTheme) Color(0xFF14161D) else Color.White,
        tintAlpha = if (isDarkTheme) 0.06f else 0.05f,
        absorptionColor = if (isDarkTheme) Color(0xFFD8DCE6) else Color.White,
        specularStrength = if (isDarkTheme) 0.85f else 0.95f,
        outerShadowBlur = 10.dp,
        outerShadowAlpha = if (isDarkTheme) 0.30f else 0.08f,
        lightAdaptiveTintMax = if (isDarkTheme) 0f else 0.72f
    )

    // Вариант B: такой же как A, но с добавлением лёгкой матовости
    LiquidGlassVariant.OPTICAL_GLASS -> LiquidGlassOpticalConfig(
        blurRadius = 9.dp,
        refractionDepth = 20.dp,
        bevelWidth = 22.dp,
        innerMagnification = 0.08f,
        chromaticAberration = 0.09f,
        tintColor = if (isDarkTheme) Color(0xFF161820) else Color.White,
        tintAlpha = if (isDarkTheme) 0.14f else 0.18f,
        absorptionColor = if (isDarkTheme) Color(0xFFD4D9E6) else Color.White,
        specularStrength = if (isDarkTheme) 0.85f else 0.95f,
        outerShadowBlur = 10.dp,
        outerShadowAlpha = if (isDarkTheme) 0.30f else 0.08f,
        lightAdaptiveTintMax = if (isDarkTheme) 0f else 0.72f
    )

    LiquidGlassVariant.DARK_LIQUID_GLASS -> LiquidGlassOpticalConfig(
        blurRadius = 12.dp,
        refractionDepth = 26.dp,
        bevelWidth = 26.dp,
        innerMagnification = 0.12f,
        chromaticAberration = 0.13f,
        tintColor = Color(0xFF0A0C12),
        tintAlpha = 0.24f,
        absorptionColor = Color(0xFF6E7485),
        specularStrength = 0.95f,
        outerShadowBlur = 14.dp,
        outerShadowAlpha = if (isDarkTheme) 0.45f else 0.18f,
        lightAdaptiveTintMax = 0f
    )
}

@Composable
fun isAppThemeDark(): Boolean {
    val surface = MaterialTheme.colorScheme.surface
    return (surface.red * 0.299f + surface.green * 0.587f + surface.blue * 0.114f) < 0.5f
}

/**
 * Платформенный модификатор реального оптического Liquid Glass:
 * - Android 13+ (API 33+): AGSL RuntimeShader с SDF-нормалями, линзовым преломлением краёв,
 *   хроматической дисперсией и направленными бликами поверх живого фонового слоя.
 * - Остальные платформы / старые API: оптический blur fallback.
 */
expect fun Modifier.liquidGlassOpticalSurface(
    cornerRadius: Dp = LiquidGlassTokens.MiniPlayerCornerRadius,
    variant: LiquidGlassVariant = LiquidGlassVariant.OPTICAL_GLASS,
    isDarkTheme: Boolean = false,
    hazeState: HazeState? = null,
    refractionScale: Float = 1f,
    cornerRadiusProvider: (() -> Dp)? = null,
    refractionScaleProvider: (() -> Float)? = null,
    captureScale: Float = 1f
): Modifier

/**
 * Палитра MaterialTheme для модальных окон и меню в стиле Deja Vu (Winamp 2.x).
 */
@Composable
fun DejaVuThemeOverlay(
    content: @Composable () -> Unit
) {
    val dejaVuPalette = androidx.compose.runtime.remember {
        LiquidAccentPalette(
            accent = AppAccentColor.EMERALD,
            isAccentEnabled = true,
            primary = DejaVuColors.LcdGreen,
            secondary = DejaVuColors.LcdAmber,
            onSolid = DejaVuColors.SilverGlyph,
            tintContainer = DejaVuColors.PlaylistSelectedBg,
            tintBorder = DejaVuColors.BevelLight,
            badgeGradientStart = DejaVuColors.ChassisElevated,
            badgeGradientEnd = DejaVuColors.ChassisDeep,
            ambientPrimary = DejaVuColors.LcdGreen,
            ambientSecondary = DejaVuColors.LcdAmber
        )
    }

    val dejaVuScheme = darkColorScheme(
        primary = DejaVuColors.LcdGreen,
        onPrimary = DejaVuColors.SilverGlyph,
        primaryContainer = DejaVuColors.PlaylistSelectedBg,
        onPrimaryContainer = DejaVuColors.LcdAmber,
        secondary = DejaVuColors.LcdAmber,
        onSecondary = DejaVuColors.SilverGlyph,
        secondaryContainer = DejaVuColors.ChassisElevated,
        onSecondaryContainer = DejaVuColors.TextPrimary,
        tertiary = DejaVuColors.LcdCyan,
        background = DejaVuColors.ChassisDeep,
        onBackground = DejaVuColors.TextPrimary,
        surface = DejaVuColors.ChassisSurface,
        onSurface = DejaVuColors.TextPrimary,
        surfaceVariant = DejaVuColors.ChassisElevated,
        onSurfaceVariant = DejaVuColors.TextSecondary,
        surfaceContainerLowest = DejaVuColors.LcdBackground,
        surfaceContainerLow = DejaVuColors.ChassisDeep,
        surfaceContainer = DejaVuColors.ChassisSurface,
        surfaceContainerHigh = DejaVuColors.ChassisElevated,
        surfaceContainerHighest = DejaVuColors.ChassisElevated,
        outline = DejaVuColors.BevelLight,
        outlineVariant = DejaVuColors.BevelSoftLight,
        error = DejaVuColors.LcdRed,
        onError = Color.White,
        errorContainer = Color(0xFF4A1219),
        onErrorContainer = Color(0xFFFFE4E6)
    )

    MaterialTheme(colorScheme = dejaVuScheme) {
        CompositionLocalProvider(
            LocalContentColor provides DejaVuColors.TextPrimary,
            LocalLiquidAccentPalette provides dejaVuPalette
        ) {
            content()
        }
    }
}

/**
 * Обёртка MaterialTheme для окон, диалогов и всплывающих меню на тёмном стекле (Variant C):
 * в режиме Deja Vu автоматически переключается на палитру Winamp 2.x.
 */
@Composable
fun LiquidGlassDarkThemeOverlay(
    content: @Composable () -> Unit
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        DejaVuThemeOverlay(content = content)
        return
    }

    val current = MaterialTheme.colorScheme
    val currentPalette = LocalLiquidAccentPalette.current
    val overlayPalette = androidx.compose.runtime.remember(currentPalette) {
        buildLiquidAccentPalette(isDark = true, accent = currentPalette.accent)
    }
    val darkPrimary = overlayPalette.primary
    val darkOnPrimary = overlayPalette.onSolid
    val darkPrimaryContainer = if (overlayPalette.isAccentEnabled) {
        darkPrimary.copy(alpha = 0.24f)
    } else {
        Color.White.copy(alpha = 0.16f)
    }

    val glassColorScheme = darkColorScheme(
        primary = darkPrimary,
        onPrimary = darkOnPrimary,
        primaryContainer = darkPrimaryContainer,
        onPrimaryContainer = Color.White,
        secondary = darkPrimary,
        onSecondary = darkOnPrimary,
        secondaryContainer = Color.White.copy(alpha = 0.14f),
        onSecondaryContainer = Color.White,
        tertiary = current.tertiary,
        background = Color.Transparent,
        onBackground = Color.White,
        surface = Color(0xFF141720),
        onSurface = Color.White,
        surfaceVariant = Color(0xFF232836),
        onSurfaceVariant = Color.White.copy(alpha = 0.80f),
        surfaceContainerLowest = Color(0xFF10131A),
        surfaceContainerLow = Color(0xFF161922),
        surfaceContainer = Color(0xFF1C202B),
        surfaceContainerHigh = Color(0xFF222735),
        surfaceContainerHighest = Color(0xFF2A3040),
        outline = Color.White.copy(alpha = 0.34f),
        outlineVariant = Color.White.copy(alpha = 0.18f),
        error = Color(0xFFFF6B81),
        onError = Color.White,
        errorContainer = Color(0xFF7F1D1D),
        onErrorContainer = Color(0xFFFFE4E6)
    )

    MaterialTheme(colorScheme = glassColorScheme) {
        CompositionLocalProvider(
            LocalContentColor provides Color.White,
            LocalLiquidAccentPalette provides overlayPalette
        ) {
            content()
        }
    }
}

/**
 * Универсальный контейнер модального диалога/шторки:
 * - Liquid Glass: тёмное оптическое стекло Variant C.
 * - Deja Vu: рельефное 3D-шасси Winamp без размытия и скруглений.
 */
@Composable
fun AppDialogSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = LiquidGlassTokens.DialogCornerRadius,
    isDarkTheme: Boolean = isAppThemeDark(),
    animateEntrance: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        DejaVuThemeOverlay {
            WinampPanel(
                modifier = modifier,
                elevated = false,
                bevelWidth = 2.dp,
                content = content
            )
        }
    } else {
        val entranceProgress = remember {
            Animatable(if (animateEntrance) 0f else 1f)
        }
        LaunchedEffect(animateEntrance) {
            if (animateEntrance) {
                entranceProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween<Float>(
                        durationMillis = LiquidGlassTokens.ANIMATION_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                )
            } else {
                entranceProgress.snapTo(1f)
            }
        }
        LiquidGlassDarkThemeOverlay {
            Box(
                modifier = modifier
                    .graphicsLayer {
                        val p = entranceProgress.value
                        val s = LiquidGlassTokens.DIALOG_SCALE + (1f - LiquidGlassTokens.DIALOG_SCALE) * p
                        scaleX = s
                        scaleY = s
                        alpha = p
                    }
                    .liquidGlassOpticalSurface(
                        cornerRadius = cornerRadius,
                        variant = LiquidGlassVariant.DARK_LIQUID_GLASS,
                        isDarkTheme = isDarkTheme
                    ),
                content = content
            )
        }
    }
}

/**
 * Универсальное выпадающее меню:
 * - Liquid Glass: Variant C с белым текстом.
 * - Deja Vu: чёткое 3D-окно Winamp-шасси.
 */
@Composable
fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    properties: PopupProperties = PopupProperties(focusable = true),
    @Suppress("UNUSED_PARAMETER") shape: RoundedCornerShape = RoundedCornerShape(16.dp),
    cornerRadius: Dp = 16.dp,
    @Suppress("UNUSED_PARAMETER") containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    if (isDejaVu) {
        DejaVuThemeOverlay {
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = onDismissRequest,
                offset = offset,
                properties = properties,
                shape = DejaVuShapes.WindowShape,
                containerColor = DejaVuColors.ChassisSurface,
                tonalElevation = 0.dp,
                shadowElevation = 6.dp,
                modifier = modifier.winampOutsetBevel(
                    bevelWidth = 1.5.dp,
                    surfaceColor = DejaVuColors.ChassisSurface
                ),
                content = content
            )
        }
        return
    }

    val isDark = isAppThemeDark()
    LiquidGlassDarkThemeOverlay {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            offset = offset,
            properties = properties,
            shape = RoundedCornerShape(cornerRadius),
            containerColor = Color.Transparent,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = modifier.liquidGlassOpticalSurface(
                cornerRadius = cornerRadius,
                variant = LiquidGlassVariant.DARK_LIQUID_GLASS,
                isDarkTheme = isDark
            ),
            content = content
        )
    }
}

/**
 * Универсальный AlertDialog:
 * - Liquid Glass: Variant C с белым текстом.
 * - Deja Vu: окно Winamp с титульной полосой и рельефным корпусом.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties()
) {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val isDark = isAppThemeDark()
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = properties.dismissOnClickOutside,
            usePlatformDefaultWidth = false
        )
    ) {
        if (isDejaVu) {
            DejaVuThemeOverlay {
                WinampPanel(
                    modifier = modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .widthIn(min = 280.dp, max = 440.dp),
                    bevelWidth = 2.dp
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        WinampTitleBar(
                            title = "YAMSYNC",
                            onClose = onDismissRequest
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            if (icon != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    WinampLcdBox(
                                        modifier = Modifier.size(44.dp),
                                        showDotGrid = false
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            icon()
                                        }
                                    }
                                }
                            }
                            if (title != null) {
                                ProvideTextStyle(
                                    MaterialTheme.typography.titleMedium.copy(
                                        color = DejaVuColors.LcdAmber,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 8.dp),
                                        contentAlignment = if (icon != null) Alignment.Center else Alignment.CenterStart
                                    ) {
                                        title()
                                    }
                                }
                            }
                            if (text != null) {
                                ProvideTextStyle(
                                    MaterialTheme.typography.bodyMedium.copy(
                                        color = DejaVuColors.TextPrimary
                                    )
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 16.dp)
                                    ) {
                                        text()
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    dismissButton?.invoke()
                                    confirmButton()
                                }
                            }
                        }
                    }
                }
            }
            return@Dialog
        }

        val entranceProgress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            entranceProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween<Float>(
                    durationMillis = LiquidGlassTokens.ANIMATION_DURATION_MS,
                    easing = FastOutSlowInEasing
                )
            )
        }
        LiquidGlassDarkThemeOverlay {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .widthIn(min = 280.dp, max = 440.dp)
                    .graphicsLayer {
                        val p = entranceProgress.value
                        val s = LiquidGlassTokens.DIALOG_SCALE + (1f - LiquidGlassTokens.DIALOG_SCALE) * p
                        scaleX = s
                        scaleY = s
                        alpha = p
                    }
                    .liquidGlassOpticalSurface(
                        cornerRadius = LiquidGlassTokens.DialogCornerRadius,
                        variant = LiquidGlassVariant.DARK_LIQUID_GLASS,
                        isDarkTheme = isDark
                    )
                    .padding(24.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (icon != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(
                                        0.75.dp,
                                        Color.White.copy(alpha = 0.16f),
                                        androidx.compose.foundation.shape.CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                icon()
                            }
                        }
                    }
                    if (title != null) {
                        ProvideTextStyle(
                            MaterialTheme.typography.titleMedium.copy(
                                color = Color.White,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                            )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp),
                                contentAlignment = if (icon != null) Alignment.Center else Alignment.CenterStart
                            ) {
                                title()
                            }
                        }
                    }
                    if (text != null) {
                        ProvideTextStyle(
                            MaterialTheme.typography.bodyMedium.copy(
                                color = Color.White.copy(alpha = 0.84f)
                            )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 18.dp)
                            ) {
                                text()
                            }
                        }
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            dismissButton?.invoke()
                            confirmButton()
                        }
                    }
                }
            }
        }
    }
}
