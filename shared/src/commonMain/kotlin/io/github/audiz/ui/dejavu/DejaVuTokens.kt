package io.github.audiz.ui.dejavu

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.Font
import yandexmusicdownloader.shared.generated.resources.Res
import yandexmusicdownloader.shared.generated.resources.pix_cyrillic

/**
 * 🎛️ Дизайн-токены стиля "Deja Vu" (аутентичная эстетика классического Winamp 2.x,
 * адаптированная под сенсорное управление и современные экраны смартфонов).
 */
@Immutable
object DejaVuColors {
    // 1. Металлический корпус (Deep Indigo-Slate Winamp Chassis)
    val ChassisDeep = Color(0xFF141624)
    val ChassisSurface = Color(0xFF1E2034)
    val ChassisElevated = Color(0xFF282B44)
    val ChassisPressed = Color(0xFF161828)

    // 2. 3D-фаски корпуса
    val BevelLight = Color(0xFF565B82)
    val BevelSoftLight = Color(0xFF3E4366)
    val BevelDark = Color(0xFF0C0D18)
    val BevelDeepShadow = Color(0xFF05060C)

    // 3. Титульная полоса (Winamp Titlebar + золотисто-оливковые рёбра)
    val TitleBarBackground = Color(0xFF1C1E32)
    val TitleBarInactiveBackground = Color(0xFF232536)
    val TitleRibHighlight = Color(0xFFD5BC6B)
    val TitleRibMid = Color(0xFF9E8440)
    val TitleRibShadow = Color(0xFF473A18)
    val TitleText = Color(0xFFF1F4FF)
    val TitleTextInactive = Color(0xFF9AA3C2)

    // 4. Контрастные стальные серебристые кнопки (Transport, SHUFFLE, REPEAT, EQ, PL)
    val SilverTop = Color(0xFFD7DCE7)
    val SilverMid = Color(0xFFB5BCCB)
    val SilverBottom = Color(0xFF8F97AB)
    val SilverPressedTop = Color(0xFF7D8599)
    val SilverPressedBottom = Color(0xFFACB4C5)
    val SilverEdgeLight = Color(0xFFF3F6FB)
    val SilverEdgeShadow = Color(0xFF383E50)
    val SilverGlyph = Color(0xFF181C29)
    val SilverGlyphMuted = Color(0xFF4D546B)
    val SilverEngravedFill = Color(0xFFC3C9D8)
    val SilverEngravedOutline = Color(0xFF242836)

    // 5. LCD-экраны (чёрный фон + фосфорные сегменты)
    val LcdBackground = Color(0xFF050708)
    val LcdSubGrid = Color(0xFF13241B)
    val LcdUnlitSegment = Color(0xFF0D1E14)
    val LcdPlaylistBackground = Color(0xFF030405)

    val LcdGreenBright = Color(0xFF00FF44)
    val LcdGreen = Color(0xFF00E038)
    val LcdGreenDim = Color(0xFF174F25)
    val LcdGreenMuted = Color(0xFF5FA874)

    val LcdAmber = Color(0xFFFFE047)
    val LcdAmberDim = Color(0xFF5C4E14)
    val LcdRed = Color(0xFFFF3B30)
    val LcdCyan = Color(0xFF38BDF8)

    // 6. Спектральный градиент (снизу вверх: зелёный -> салатовый -> жёлтый -> красный)
    val SpectrumLow = Color(0xFF00E640)
    val SpectrumMid = Color(0xFF9BFF29)
    val SpectrumHigh = Color(0xFFFFD833)
    val SpectrumPeak = Color(0xFFFF3326)
    val SpectrumPeakCap = Color(0xFFEAFCEB)

    // 7. Ползунки (Brass POSBAR & Golden EQ)
    val BrassTop = Color(0xFFF7E297)
    val BrassMid = Color(0xFFD7B252)
    val BrassBottom = Color(0xFF8C6B23)
    val BrassNotch = Color(0xFF3E2D08)

    val EqTrackYellowTop = Color(0xFFFFE44D)
    val EqTrackYellowBottom = Color(0xFFD8A81E)
    val EqCurveYellow = Color(0xFFFFE047)

    // 8. Текст и выделение в списке треков (Playlist Editor)
    val TextPrimary = Color(0xFFE7ECF8)
    val TextSecondary = Color(0xFF9FA8C7)
    val PlaylistTrackGreen = Color(0xFF00E63A)
    val PlaylistSelectedBg = Color(0xFF122C5E)
    val PlaylistActiveText = Color(0xFFFFFFFF)
    val PlaylistCurrentAccent = Color(0xFFFFE047)

    // 9. Светодиоды (LED indicators)
    val LedGreenOn = Color(0xFF00FF4C)
    val LedGreenGlow = Color(0x6600FF4C)
    val LedAmberOn = Color(0xFFFFCC00)
    val LedAmberGlow = Color(0x55FFCC00)
    val LedOff = Color(0xFF28352C)
}

@Immutable
object DejaVuShapes {
    val WindowCorner: Dp = 0.dp
    val WindowShape: Shape = RoundedCornerShape(WindowCorner)
    val ControlCorner: Dp = 0.dp
    val ControlShape: Shape = RoundedCornerShape(ControlCorner)
    val LcdCorner: Dp = 0.dp
    val LcdShape: Shape = RoundedCornerShape(LcdCorner)
}

@Immutable
object DejaVuDimens {
    /** Минимальная комфортная зона касания на смартфоне при сохранении ретро-формфактора */
    val MinTouchTarget: Dp = 44.dp
    val TransportButtonHeight: Dp = 48.dp
    val MiniButtonSize: Dp = 42.dp
    val TitleBarHeight: Dp = 28.dp
    val SliderTouchHeight: Dp = 44.dp
    val EqSliderTouchWidth: Dp = 36.dp
}

@Composable
fun rememberDejaVuPixelFontFamily(): FontFamily {
    val fRegular = Font(Res.font.pix_cyrillic, weight = FontWeight.Normal)
    val fMedium = Font(Res.font.pix_cyrillic, weight = FontWeight.Medium)
    val fSemiBold = Font(Res.font.pix_cyrillic, weight = FontWeight.SemiBold)
    val fBold = Font(Res.font.pix_cyrillic, weight = FontWeight.Bold)
    return remember(fRegular) {
        FontFamily(fRegular, fMedium, fSemiBold, fBold)
    }
}

@Immutable
object DejaVuTypography {
    val TitleBar: TextStyle
        @Composable
        get() = TextStyle(
            fontFamily = rememberDejaVuPixelFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            letterSpacing = 1.sp,
        )

    val LcdTicker: TextStyle
        @Composable
        get() = TextStyle(
            fontFamily = rememberDejaVuPixelFontFamily(),
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
        )

    val LcdBadge: TextStyle
        @Composable
        get() = TextStyle(
            fontFamily = rememberDejaVuPixelFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp,
            lineHeight = 13.sp,
            fontFeatureSettings = "tnum",
        )

    val ButtonLabel: TextStyle
        @Composable
        get() = TextStyle(
            fontFamily = rememberDejaVuPixelFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp,
            lineHeight = 13.sp,
            letterSpacing = 0.4.sp,
        )

    val PlaylistRow: TextStyle
        @Composable
        get() = TextStyle(
            fontFamily = rememberDejaVuPixelFontFamily(),
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            fontFeatureSettings = "tnum",
        )

    val SectionHeader: TextStyle
        @Composable
        get() = TextStyle(
            fontFamily = rememberDejaVuPixelFontFamily(),
            fontWeight = FontWeight.Bold,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            letterSpacing = 0.8.sp,
        )
}

/**
 * Выпуклая 3D-рамка классического Winamp-модуля (светлый верх/лево, тёмный низ/право).
 */
fun Modifier.winampOutsetBevel(
    bevelWidth: Dp = 1.5.dp,
    surfaceColor: Color = DejaVuColors.ChassisSurface,
    lightColor: Color = DejaVuColors.BevelLight,
    darkColor: Color = DejaVuColors.BevelDark,
    metallicGradient: Boolean = true
): Modifier = this.drawBehind {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return@drawBehind
    val bw = bevelWidth.toPx().coerceAtMost(minOf(w, h) / 3f)

    if (metallicGradient) {
        val topSheen = lerp(surfaceColor, Color.White, 0.045f)
        val bottomShade = lerp(surfaceColor, Color.Black, 0.14f)
        drawRect(
            brush = Brush.verticalGradient(
                0f to topSheen,
                0.28f to surfaceColor,
                1f to bottomShade
            )
        )
    } else {
        drawRect(color = surfaceColor)
    }

    // Верхняя и левая светлые грани
    drawRect(color = lightColor, topLeft = Offset.Zero, size = Size(w, bw))
    drawRect(color = lightColor, topLeft = Offset.Zero, size = Size(bw, h))

    // Нижняя и правая тёмные грани
    drawRect(color = darkColor, topLeft = Offset(0f, h - bw), size = Size(w, bw))
    drawRect(color = darkColor, topLeft = Offset(w - bw, 0f), size = Size(bw, h))
}

/**
 * Тонкая вдавленная внутренняя рамка-жёлоб на корпусе Winamp (без заливки фона).
 */
fun Modifier.winampInnerGroove(
    bevelWidth: Dp = 1.dp,
    topLeftShadow: Color = DejaVuColors.BevelDark,
    bottomRightHighlight: Color = DejaVuColors.BevelSoftLight
): Modifier = this.drawBehind {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return@drawBehind
    val bw = bevelWidth.toPx().coerceAtMost(minOf(w, h) / 4f)

    drawRect(color = topLeftShadow, topLeft = Offset.Zero, size = Size(w, bw))
    drawRect(color = topLeftShadow, topLeft = Offset.Zero, size = Size(bw, h))
    drawRect(color = bottomRightHighlight, topLeft = Offset(0f, h - bw), size = Size(w, bw))
    drawRect(color = bottomRightHighlight, topLeft = Offset(w - bw, 0f), size = Size(bw, h))
}

/**
 * Вдавленная 3D-рамка для LCD-дисплеев, полей ввода, канавок слайдеров и списков треков.
 */
fun Modifier.winampInsetLcd(
    bevelWidth: Dp = 1.5.dp,
    backgroundColor: Color = DejaVuColors.LcdBackground,
    topLeftShadow: Color = DejaVuColors.BevelDeepShadow,
    bottomRightHighlight: Color = DejaVuColors.BevelSoftLight,
    showDotGrid: Boolean = false
): Modifier = this.drawWithCache {
    val w = size.width
    val h = size.height
    val bw = if (w > 0f && h > 0f) bevelWidth.toPx().coerceAtMost(minOf(w, h) / 3f) else 0f
    val step = 3.dp.toPx().coerceAtLeast(3f)
    val dot = 1.dp.toPx().coerceIn(1f, step * 0.42f)
    val gap = (step - dot).coerceAtLeast(1f)
    val dotEffectEven = if (showDotGrid && w > 0f && h > 0f) {
        PathEffect.dashPathEffect(floatArrayOf(dot, gap), 0f)
    } else null
    val dotEffectOdd = if (showDotGrid && w > 0f && h > 0f) {
        PathEffect.dashPathEffect(floatArrayOf(dot, gap), step * 0.5f)
    } else null

    onDrawBehind {
        if (w <= 0f || h <= 0f) return@onDrawBehind

        drawRect(color = backgroundColor)

        if (dotEffectEven != null && dotEffectOdd != null) {
            var y = bw + step * 0.5f
            var rowIdx = 0
            while (y < h - bw) {
                drawLine(
                    color = DejaVuColors.LcdSubGrid,
                    start = Offset(bw + dot * 0.5f, y),
                    end = Offset(w - bw, y),
                    strokeWidth = dot,
                    pathEffect = if ((rowIdx and 1) == 0) dotEffectEven else dotEffectOdd
                )
                y += step
                rowIdx++
            }
        }

        // Внутренняя тень сверху и слева
        drawRect(color = topLeftShadow, topLeft = Offset.Zero, size = Size(w, bw))
        drawRect(color = topLeftShadow, topLeft = Offset.Zero, size = Size(bw, h))

        // Внутренний блик снизу и справа
        drawRect(color = bottomRightHighlight, topLeft = Offset(0f, h - bw), size = Size(w, bw))
        drawRect(color = bottomRightHighlight, topLeft = Offset(w - bw, 0f), size = Size(bw, h))
    }
}

/**
 * Серебристая 3D-поверхность клавиш Winamp с переключением фаски при нажатии.
 */
fun Modifier.winampSilverBevel(
    pressed: Boolean = false,
    bevelWidth: Dp = 1.5.dp
): Modifier = this.drawBehind {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return@drawBehind
    val bw = bevelWidth.toPx().coerceAtMost(minOf(w, h) / 3f)

    val brush = if (pressed) {
        Brush.verticalGradient(listOf(DejaVuColors.SilverPressedTop, DejaVuColors.SilverPressedBottom))
    } else {
        Brush.verticalGradient(listOf(DejaVuColors.SilverTop, DejaVuColors.SilverMid, DejaVuColors.SilverBottom))
    }
    drawRect(brush = brush)

    val topLeft = if (pressed) DejaVuColors.SilverEdgeShadow else DejaVuColors.SilverEdgeLight
    val bottomRight = if (pressed) DejaVuColors.SilverEdgeLight else DejaVuColors.SilverEdgeShadow

    drawRect(color = topLeft, topLeft = Offset.Zero, size = Size(w, bw))
    drawRect(color = topLeft, topLeft = Offset.Zero, size = Size(bw, h))
    drawRect(color = bottomRight, topLeft = Offset(0f, h - bw), size = Size(w, bw))
    drawRect(color = bottomRight, topLeft = Offset(w - bw, 0f), size = Size(bw, h))
}
