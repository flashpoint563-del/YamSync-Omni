package io.github.audiz.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.withContext
import io.github.audiz.DispatcherIO
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription as iconDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import io.github.audiz.models.TrackOrigin
import io.github.audiz.player.SleepTimerMath
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 💎 Полноэкранный плеер в стиле Liquid Glass (Apple Music inspired):
 * - Полное сохранение 100% имеющихся кнопок, жестов, логики и действий.
 * - Фоновый живой градиент (Fluid Ambient Mesh) на основе палитры обложки.
 * - Интерактивное «дыхание» и масштабирование обложки (100% при Play, 86% при Pause).
 * - Бесшовный морфинг из капли жидкого стекла мини-плеера при вытягивании вверх/вниз.
 */
@Composable
fun LiquidGlassFullPlayerSheet(
    state: PlayerBarState,
    actions: PlayerBarActions,
    onDismiss: () -> Unit,
    initialYOffsetPx: Float = 0f,
    enableBackHandler: Boolean = true,
    morphProgress: Float = 1f,
    morphProgressProvider: (() -> Float)? = null,
    expandBounceRatio: Float = 0f,
    expandBounceRatioProvider: (() -> Float)? = null,
    collapsedBottomMarginPx: Float = 0f,
    collapsedHorizontalInsetPx: Float = 0f,
    collapsedHeightPx: Float = 0f,
    @Suppress("UNUSED_PARAMETER")
    dialogHazeState: HazeState? = null,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = enableBackHandler, onBack = onDismiss)

    val coroutineScope = rememberCoroutineScope()
    var dragOffsetY by remember { mutableStateOf(0f) }
    val animatedOffsetY = remember { Animatable(initialYOffsetPx) }

    LaunchedEffect(initialYOffsetPx) {
        if (initialYOffsetPx > 0f) {
            animatedOffsetY.snapTo(initialYOffsetPx)
        } else if (animatedOffsetY.value > 0f) {
            animatedOffsetY.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
        }
    }

    // 🎨 Загрузка обложки и расчет Ambilight-палитры
    val coverBitmap = rememberCoverBitmap(state.coverUri, 1000)
    val ambilightPalette by produceState(
        extractAmbilightPalette(null, state.coverUri),
        coverBitmap,
        state.coverUri
    ) {
        value = CoverImageLoader.getCachedPalette(state.coverUri)
            ?: withContext(DispatcherIO) { extractAmbilightPalette(coverBitmap, state.coverUri) }
    }
    var showSecondaryActions by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        showSecondaryActions = true
    }

    val currentActions by rememberUpdatedState(actions)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    // 🎵 Мягкое дыхание обложки: 1.0f при проигрывании, 0.95f на паузе (без укачивающего скачка)
    val playPauseScale by animateFloatAsState(
        targetValue = if (state.isPlaying && !state.isPaused) 1.0f else 0.95f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "coverPlayPauseScale"
    )

    // 💨 Жесты свайпа обложки (горизонтально: треки, вертикально: закрытие, тап: пауза/воспроизведение)
    val coverOffsetX = remember { Animatable(0f) }
    val coverGestureModifier = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val pointerId = down.id
            var totalDragX = 0f
            var totalDragY = 0f
            var dragDirection = 0 // 0 = undecided, 1 = horizontal track swipe, 2 = vertical dismiss
            val touchSlop = viewConfiguration.touchSlop
            var isAnyChangeConsumed = false

            do {
                val event = awaitPointerEvent()
                val pointerChange = event.changes.firstOrNull { it.id == pointerId } ?: break
                if (pointerChange.isConsumed) {
                    isAnyChangeConsumed = true
                }

                if (pointerChange.pressed) {
                    val dragAmount = pointerChange.positionChange()
                    totalDragX += dragAmount.x
                    totalDragY += dragAmount.y

                    if (dragDirection == 0) {
                        val absX = abs(totalDragX)
                        val absY = abs(totalDragY)
                        if (absX > touchSlop || absY > touchSlop) {
                            if (absX > absY * 1.15f) {
                                dragDirection = 1
                            } else {
                                dragDirection = 2
                            }
                        }
                    }

                    if (dragDirection == 1) {
                        pointerChange.consume()
                        coroutineScope.launch {
                            coverOffsetX.snapTo(coverOffsetX.value + dragAmount.x)
                        }
                    }
                } else {
                    break
                }
            } while (true)

            if (dragDirection == 1) {
                val currentOffset = coverOffsetX.value
                val widthPx = size.width.toFloat().coerceAtLeast(1f)
                val swipeThreshold = widthPx * 0.22f

                val swipePrevAction = currentActions.onSwipePrev ?: currentActions.onPrev
                if (currentOffset < -swipeThreshold && currentActions.onNext != null) {
                    coroutineScope.launch {
                        coverOffsetX.animateTo(-widthPx * 1.2f, tween(120, easing = LinearEasing))
                        coverOffsetX.snapTo(widthPx * 1.2f)
                        currentActions.onNext?.invoke()
                        delay(40L)
                        coverOffsetX.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
                    }
                } else if (currentOffset > swipeThreshold && swipePrevAction != null) {
                    coroutineScope.launch {
                        coverOffsetX.animateTo(widthPx * 1.2f, tween(120, easing = LinearEasing))
                        coverOffsetX.snapTo(-widthPx * 1.2f)
                        swipePrevAction.invoke()
                        delay(40L)
                        coverOffsetX.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
                    }
                } else {
                    coroutineScope.launch {
                        coverOffsetX.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
                    }
                }
            } else if (dragDirection == 0) {
                val absX = abs(totalDragX)
                val absY = abs(totalDragY)
                if (absX < touchSlop && absY < touchSlop && !isAnyChangeConsumed) {
                    currentActions.onPlayPause()
                }
            }
        }
    }

    val dismissDragModifier = Modifier.pointerInput(Unit) {
        val velocityTracker = VelocityTracker()
        detectVerticalDragGestures(
            onDragStart = {
                velocityTracker.resetTracking()
            },
            onVerticalDrag = { change, dragAmount ->
                velocityTracker.addPosition(change.uptimeMillis, change.position)
                if (currentActions.onDragExpandMobilePlayer != null) {
                    currentActions.onDragExpandMobilePlayer?.invoke(dragAmount)
                    change.consume()
                } else if (dragAmount > 0f || dragOffsetY > 0f) {
                    dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                    change.consume()
                }
            },
            onDragEnd = {
                val velocityY = velocityTracker.calculateVelocity().y
                if (currentActions.onDragExpandEndWithVelocity != null) {
                    currentActions.onDragExpandEndWithVelocity?.invoke(velocityY)
                } else if (currentActions.onDragExpandEnd != null) {
                    currentActions.onDragExpandEnd?.invoke()
                } else if (dragOffsetY > 120f || velocityY > 550f) {
                    currentOnDismiss()
                } else {
                    coroutineScope.launch {
                        animatedOffsetY.snapTo(dragOffsetY)
                        dragOffsetY = 0f
                        animatedOffsetY.animateTo(0f, tween(150, easing = FastOutSlowInEasing))
                    }
                }
            },
            onDragCancel = {
                val velocityY = velocityTracker.calculateVelocity().y
                if (currentActions.onDragExpandEndWithVelocity != null) {
                    currentActions.onDragExpandEndWithVelocity?.invoke(velocityY)
                } else if (currentActions.onDragExpandEnd != null) {
                    currentActions.onDragExpandEnd?.invoke()
                } else {
                    dragOffsetY = 0f
                }
            }
        )
    }

    val isDark = MaterialTheme.colorScheme.surface.let {
        (it.red * 0.299f + it.green * 0.587f + it.blue * 0.114f) < 0.5f
    }
    val contentColor = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
    val subtitleColor = if (isDark) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
    val secondaryIconTint = if (isDark) Color.White.copy(alpha = 0.80f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
    val tertiaryIconTint = if (isDark) Color.White.copy(alpha = 0.65f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val dragHandleColor = if (isDark) Color.White.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.25f)
    val coverGlassBorder = if (isDark) {
        listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.08f))
    } else {
        listOf(Color.White.copy(alpha = 0.90f), Color.Black.copy(alpha = 0.08f))
    }

    val isTrackPlaying = state.isPlaying && !state.isPaused
    val accentPalette = LocalLiquidAccentPalette.current
    val primaryFallback = MaterialTheme.colorScheme.primary
    val tertiaryFallback = MaterialTheme.colorScheme.tertiary
    val animatedAmbilightLeft by animateColorAsState(
        targetValue = ambilightPalette?.left ?: primaryFallback,
        animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing)
    )
    val animatedAmbilightCenter by animateColorAsState(
        targetValue = ambilightPalette?.center ?: ambilightPalette?.left ?: tertiaryFallback,
        animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing)
    )
    val animatedAmbilightRight by animateColorAsState(
        targetValue = ambilightPalette?.right ?: accentPalette.secondary,
        animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing)
    )
    val primaryAccent = animatedAmbilightCenter
    val controlAccent = accentPalette.primary

    val sheetBgHazeState = remember { HazeState() }
    val sheetFallbackBg = if (isDark) Color(0xFF101014) else Color(0xFFF7F7FA)

    val latestStaticMorph by rememberUpdatedState(morphProgress)
    val latestStaticBounce by rememberUpdatedState(expandBounceRatio)
    val readProgress: () -> Float = remember(morphProgressProvider) {
        { (morphProgressProvider?.invoke() ?: latestStaticMorph).coerceIn(0f, 1f) }
    }
    val readBounce: () -> Float = remember(expandBounceRatioProvider) {
        { (expandBounceRatioProvider?.invoke() ?: latestStaticBounce).coerceIn(-0.12f, 0.04f) }
    }
    val isMorphing by remember { derivedStateOf { readProgress() < 0.995f } }
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val fullWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val fullHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val fullWidthDp = maxWidth
        val fullHeightDp = maxHeight

        val miniHeightPx = if (collapsedHeightPx > 0f) collapsedHeightPx else with(density) { 68.5.dp.toPx() }
        val miniBottomMarginPx = if (collapsedBottomMarginPx > 0f) collapsedBottomMarginPx else with(density) { 24.dp.toPx() }
        val miniHorizInsetPx = if (collapsedHorizontalInsetPx > 0f) collapsedHorizontalInsetPx else with(density) { 14.dp.toPx() }
        val dropletTopYProvider: () -> Float = remember(fullHeightPx, miniHeightPx, miniBottomMarginPx) {
            {
                val p = readProgress()
                computeDropletTopY(p, fullHeightPx, miniHeightPx, miniBottomMarginPx) +
                    dragOffsetY + animatedOffsetY.value
            }
        }

        LiquidMorphShell(
            readProgress = readProgress,
            isDark = isDark,
            fullWidthPx = fullWidthPx,
            fullHeightPx = fullHeightPx,
            miniHeightPx = miniHeightPx,
            miniBottomMarginPx = miniBottomMarginPx,
            miniHorizInsetPx = miniHorizInsetPx,
            dragOffsetYProvider = { dragOffsetY },
            animatedOffsetYProvider = { animatedOffsetY.value },
            dismissDragModifier = dismissDragModifier,
            sheetFallbackBg = sheetFallbackBg,
            borderColors = coverGlassBorder
        ) {
            val animatedPlayGlow by animateFloatAsState(
                targetValue = if (isTrackPlaying) 1f else 0.84f,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                label = "playGlowStrength"
            )
            val animatedLyricsGlow by animateFloatAsState(
                targetValue = if (state.isLyricsVisible) 0.58f else 1f,
                animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
                label = "lyricsGlowStrength"
            )
            val lyricsProgress by animateFloatAsState(
                targetValue = if (state.isLyricsVisible) 1f else 0f,
                animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                label = "lyricsProgress"
            )
            val ink = state.playerBackgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER
            val limits = rememberInkLimits()
            var coverLayout by remember { mutableStateOf<LayoutCoordinates?>(null) }
            var backgroundLayout by remember { mutableStateOf<LayoutCoordinates?>(null) }
            var coverReady by remember(state.coverUri, coverBitmap, state.isLyricsVisible, ink) {
                mutableStateOf(false)
            }
            LaunchedEffect(state.coverUri, coverBitmap, state.isLyricsVisible, ink) {
                if (ink && !state.isLyricsVisible && coverBitmap != null && isOpaqueInkCover(coverBitmap)) {
                    kotlinx.coroutines.delay(500)
                    coverReady = true
                }
            }
            val backgroundFps = if (limits.capFrames || state.isQueueOpen || isMorphing || state.isLyricsVisible)
                InkFrameRate.FPS_30 else state.inkFrameRate
            val meshMotionState = rememberLiquidMeshMotionState(
                isPlaying = isTrackPlaying,
                isActiveProvider = {
                    (!isMorphing || readProgress() > 0.04f) && limits.visible && !state.isConfigActive
                },
                resetKey = state.coverUri,
                inkFrameRate = backgroundFps,
                backgroundStyle = state.playerBackgroundStyle
            )
            val scene = InkScene(
                budget = {
                    val visible = when {
                        state.isQueueOpen -> .25f
                        isMorphing -> .30f
                        else -> 1f - .60f * lyricsProgress
                    }
                    visible * minOf(limits.scale, meshMotionState.loadScale.value)
                },
                opaqueBounds = {
                    val bg = backgroundLayout
                    val art = coverLayout
                    if (coverReady && bg != null && art != null && bg.isAttached && art.isAttached &&
                        readProgress() >= .999f && readBounce() == 0f && coverOffsetX.value == 0f &&
                        playPauseScale == 1f && lyricsProgress == 0f) {
                        val rect = bg.localBoundingBoxOf(art, clipBounds = false)
                        val margin = with(density) { 16.dp.toPx() }
                        rect.deflate(margin).takeUnless { it.isEmpty }
                    } else null
                }
            )
            val meshColor1 = ambilightPalette?.topLeft ?: ambilightPalette?.dominant1 ?: ambilightPalette?.left
            val meshColor2 = ambilightPalette?.topRight ?: ambilightPalette?.dominant2 ?: ambilightPalette?.right
            val meshColor3 = ambilightPalette?.bottomLeft ?: ambilightPalette?.dominant3 ?: ambilightPalette?.left
            val meshColor4 = ambilightPalette?.bottomRight ?: ambilightPalette?.center ?: ambilightPalette?.right

            // 🎨 Живой Liquid Mesh фон: стартует как продолжение 9 зон обложки и движется вместе с шторкой
            val backgroundPlacement = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = readProgress()
                        val morphing = p < 0.999f
                        alpha = if (morphing) smoothStep01(0.04f, 0.48f, p) else 1f
                        translationY = if (morphing) dropletTopYProvider() else 0f
                    }
            Box(modifier = backgroundPlacement.hazeSource(state = sheetBgHazeState)) {
                CompositionLocalProvider(LocalInkScene provides scene) {
                    LiquidMeshBackground(
                        color1 = meshColor1,
                        color2 = meshColor2,
                        color3 = meshColor3,
                        isPlaying = isTrackPlaying,
                        isDark = isDark,
                        isActiveProvider = { !isMorphing || readProgress() > 0.04f },
                        color4 = meshColor4,
                        meshColors = ambilightPalette?.meshColors.orEmpty(),
                        fluidAccents = ambilightPalette?.fluidAccents.orEmpty(),
                        resetKey = state.coverUri,
                        patternSeedKey = Triple(state.coverUri, state.trackTitle, state.artistName),
                        reversePour = state.lastTrackChange?.source == io.github.audiz.TrackPlaySource.PREV,
                        motionState = meshMotionState,
                        inkQuality = state.inkQuality,
                        intensityProvider = { 1f - lyricsProgress * 0.24f },
                        lyricsProgressProvider = { lyricsProgress },
                        backgroundStyle = state.playerBackgroundStyle,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val bf = if (readProgress() < 0.999f) 0f else readBounce()
                                val s = 1.06f - bf * 0.14f
                                scaleX = s
                                scaleY = s
                                translationY = bf * 64.dp.toPx()
                            }
                            .onGloballyPositioned { backgroundLayout = it }
                    )
                }

                // Мягкий Ambilight-ореол без вспышек (только для стиля «Шёлк», чтобы не замутнять «Жидкие краски»)
                if (state.playerBackgroundStyle != PlayerBackgroundStyle.FLUID_GLITTER) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val bf = if (readProgress() < 0.999f) 0f else readBounce()
                                if (bf != 0f) {
                                    translationY = bf * 64.dp.toPx()
                                }
                            }
                            .drawBehind {
                                val w = size.width.coerceAtLeast(1f)
                                val h = size.height.coerceAtLeast(1f)
                                val baseDim = kotlin.math.min(w, h) * 0.88f
                                val dragFrac = (coverOffsetX.value / w).coerceIn(-1f, 1f)
                                val shiftX = dragFrac * baseDim * 0.14f * (1f - lyricsProgress)
                                val phase = meshMotionState.phase
                                val energy = meshMotionState.energy
                                val fb = meshMotionState.flowBlend
                                val smoothEnvelope = 0.90f + 0.10f * energy * fb
                                val glowRadius = baseDim * 0.80f
                                val glowStrength = animatedPlayGlow * animatedLyricsGlow * smoothEnvelope
                                val centerX = w * 0.50f
                                val centerY = h * 0.38f

                                fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

                                val leftCenter = Offset(
                                    centerX + baseDim * lerpF(-0.26f, 0.28f * sin(phase * 0.52f) - 0.12f, fb) + shiftX,
                                    centerY + baseDim * lerpF(0.16f, 0.22f * cos(phase * 0.44f) + 0.08f, fb)
                                )
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            animatedAmbilightLeft.copy(
                                                alpha = ((if (isDark) 0.24f else 0.15f) * glowStrength).coerceAtMost(0.32f)
                                            ),
                                            Color.Transparent
                                        ),
                                        center = leftCenter,
                                        radius = glowRadius
                                    ),
                                    radius = glowRadius,
                                    center = leftCenter
                                )
                                val rightCenter = Offset(
                                    centerX + baseDim * lerpF(0.28f, 0.28f * cos(phase * 0.48f + 1.1f) + 0.12f, fb) + shiftX,
                                    centerY + baseDim * lerpF(-0.16f, 0.22f * sin(phase * 0.39f + 0.6f) - 0.08f, fb)
                                )
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            animatedAmbilightRight.copy(
                                                alpha = ((if (isDark) 0.22f else 0.14f) * glowStrength).coerceAtMost(0.30f)
                                            ),
                                            Color.Transparent
                                        ),
                                        center = rightCenter,
                                        radius = glowRadius
                                    ),
                                    radius = glowRadius,
                                    center = rightCenter
                                )
                                val midCenter = Offset(
                                    centerX + baseDim * 0.14f * cos(phase * 0.62f + 2.2f) * fb + shiftX,
                                    centerY + baseDim * lerpF(0.04f, 0.16f * sin(phase * 0.55f + 1.0f), fb)
                                )
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            animatedAmbilightCenter.copy(
                                                alpha = ((if (isDark) 0.18f else 0.10f) * glowStrength).coerceAtMost(0.24f)
                                            ),
                                            Color.Transparent
                                        ),
                                        center = midCenter,
                                        radius = glowRadius * 0.86f
                                    ),
                                    radius = glowRadius * 0.86f,
                                    center = midCenter
                                )
                            }
                    )
                }
                if (!ink && state.playerSnow && limits.visible && !state.isConfigActive) {
                    PlayerSnowBackground(state.lastTrackChange, backgroundFps, state.inkQuality, Modifier.fillMaxSize())
                }
            }

            // 💎 Полноэкранный интерфейс зафиксирован в полном размере, чтобы не пересчитывать лэйаут на каждом кадре
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .requiredSize(fullWidthDp, fullHeightDp)
                    .graphicsLayer {
                        val p = readProgress()
                        val morphing = p < 0.999f
                        val bf = if (morphing) 0f else readBounce()
                        val contentAlpha = if (morphing) smoothStep01(0.08f, 0.44f, p) else 1f
                        val contentScale = if (morphing) (0.92f + 0.08f * smoothStep01(0.04f, 0.50f, p)) else 1f
                        val contentOffsetY = if (morphing) 12.dp.toPx() * (1f - smoothStep01(0.04f, 0.46f, p)) else 0f
                        val dropletOffsetY = if (morphing) dropletTopYProvider() else 0f
                        alpha = contentAlpha
                        scaleX = contentScale * (1f + bf * 0.03f)
                        scaleY = contentScale * (1f - bf * 0.12f)
                        translationY = dropletOffsetY + contentOffsetY + bf * 135.dp.toPx()
                        transformOrigin = TransformOrigin(0.5f, 0.22f)
                    }
            ) {
            val isNarrow = fullWidthDp < 360.dp
            val isVeryNarrow = fullWidthDp < 300.dp
            val horizontalPadding = when {
                isVeryNarrow -> 12.dp
                isNarrow -> 16.dp
                else -> 24.dp
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = horizontalPadding)
                    .padding(top = 8.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // ==========================================
                // 1. ВЕРХНЯЯ ШАПКА: Drag Handle + Навигация
                // ==========================================
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 4.dp, bottom = 12.dp)
                            .size(width = 40.dp, height = 4.5.dp)
                            .background(
                                dragHandleColor,
                                CircleShape
                            )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Свернуть плеер",
                                tint = secondaryIconTint,
                                modifier = Modifier.size(32.dp)
                            )
                        }

                        val isThematicWave = state.isWave && !state.waveTitle.isNullOrBlank() && !state.waveTitle.equals("Моя Волна", ignoreCase = true)
                        val contextLabel = when {
                            isThematicWave -> "МОЯ ВОЛНА • ${state.waveTitle}"
                            state.isWave -> "МОЯ ВОЛНА"
                            !state.playlistTitle.isNullOrBlank() -> state.playlistTitle
                            else -> "СЕЙЧАС ИГРАЕТ"
                        }

                        // 💎 Стеклянный статус-бейдж в шапке (тап по «Моей Волне» открывает Темы волны)
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val waveBadgeIconTint = ensureContrastAccentTint(
                                accent = animatedAmbilightLeft,
                                isDark = isDark,
                                fallback = primaryFallback
                            )
                            Box(
                                modifier = Modifier
                                    .wrapContentWidth()
                                    .liquidGlassOpticalSurface(
                                        cornerRadius = 100.dp,
                                        variant = LiquidGlassVariant.CLEAR_GLASS,
                                        isDarkTheme = isDark,
                                        hazeState = sheetBgHazeState,
                                        refractionScale = 0.9f,
                                        captureScale = 0.5f
                                    )
                                    .background(
                                        if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.40f)
                                    )
                                    .border(
                                        width = 0.75.dp,
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                animatedAmbilightLeft.copy(alpha = if (isDark) 0.24f else 0.30f),
                                                Color.White.copy(alpha = if (isDark) 0.22f else 0.55f),
                                                animatedAmbilightRight.copy(alpha = if (isDark) 0.24f else 0.30f)
                                            )
                                        ),
                                        shape = CircleShape
                                    )
                                    .then(
                                        if (state.isWave && actions.onOpenWaveThemes != null) {
                                            Modifier
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                    onClick = { actions.onOpenWaveThemes.invoke() }
                                                )
                                                .pointerHoverIcon(PointerIcon.Hand)
                                        } else {
                                            Modifier
                                        }
                                    )
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(
                                        start = 12.dp,
                                        end = if (isThematicWave && actions.onResetWave != null) 7.dp else 12.dp,
                                        top = 6.dp,
                                        bottom = 6.dp
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (state.isWave) Icons.Filled.Waves else Icons.Filled.GraphicEq,
                                        contentDescription = null,
                                        tint = if (state.isWave) waveBadgeIconTint else contentColor.copy(alpha = 0.82f),
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = contextLabel.uppercase(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 1.0.sp,
                                            fontSize = 11.5.sp
                                        ),
                                        color = contentColor.copy(alpha = 0.92f),
                                        maxLines = 1,
                                        overflow = if (state.isWave) TextOverflow.Clip else TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false).then(
                                            if (state.isWave) Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 24.dp) else Modifier
                                        )
                                    )
                                    if (isThematicWave && actions.onResetWave != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(if (isDark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.10f))
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                    onClick = { actions.onResetWave.invoke() }
                                                )
                                                .pointerHoverIcon(PointerIcon.Hand),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Сбросить к обычной волне",
                                                tint = contentColor,
                                                modifier = Modifier.size(11.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (actions.onConfigClick != null) {
                            IconButton(
                                onClick = { actions.onConfigClick.invoke() },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = "Настройки",
                                    tint = secondaryIconTint,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.size(44.dp))
                        }
                    }
                }

            var scrubPreviewPositionMs by remember(state.trackId, state.durationMs) { mutableStateOf<Long?>(null) }

            // ==========================================
            // 2. ЦЕНТР: Обложка Apple Music с Ambilight-ореолом ИЛИ синхронизированный текст песни
            // ==========================================
            Box(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = state.isLyricsVisible,
                    transitionSpec = {
                        (fadeIn(tween(320, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(tween(280, easing = FastOutSlowInEasing)))
                            .using(SizeTransform(clip = false) { _, _ -> tween(320, easing = FastOutSlowInEasing) })
                    },
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth()
                ) { showLyrics ->
                    if (showLyrics) {
                        SyncedLyricsPanel(
                            lyrics = state.lyrics,
                            isLoading = state.isLyricsLoading,
                            errorMessage = state.lyricsError,
                            currentPositionMs = state.currentPositionMs,
                            isPlaying = isTrackPlaying,
                            isPaused = state.isPaused,
                            livePositionProvider = actions.livePositionProvider,
                            positionStateProvider = actions.positionStateProvider,
                            scrubPositionProvider = { scrubPreviewPositionMs },
                            onSeek = actions.onSeek,
                            onRetry = actions.onRetryLyrics,
                            contentColor = contentColor,
                            subtitleColor = subtitleColor,
                            accentColor = primaryAccent,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .fillMaxWidth(0.88f)
                                    .graphicsLayer {
                                        val bf = if (isMorphing) 0f else readBounce()
                                        val bounceCoverScale = 1f - bf * 0.10f
                                        scaleX = playPauseScale * bounceCoverScale
                                        scaleY = playPauseScale * bounceCoverScale
                                        translationX = coverOffsetX.value
                                        translationY = bf * 40.dp.toPx()
                                        val widthPx = size.width
                                        val dragFraction = if (widthPx > 0f) (coverOffsetX.value / widthPx).coerceIn(-1f, 1f) else 0f
                                        rotationZ = dragFraction * 4.5f
                                        rotationY = dragFraction * 12f
                                        cameraDistance = 16f * density.density
                                        alpha = 1f - (abs(dragFraction) * 0.20f).coerceIn(0f, 0.3f)
                                    }
                                    .onGloballyPositioned { coverLayout = it }
                                    .then(coverGestureModifier),
                                contentAlignment = Alignment.Center
                            ) {
                                // Сама обложка с оптическим стеклянным кантом 24 dp и кроссфейдом при смене трека
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.04f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AnimatedContent(
                                        targetState = state.coverUri,
                                        transitionSpec = {
                                            (fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                                                scaleIn(initialScale = 0.94f, animationSpec = tween(420, easing = FastOutSlowInEasing))) togetherWith
                                                (fadeOut(tween(320, easing = FastOutSlowInEasing)) +
                                                    scaleOut(targetScale = 1.03f, animationSpec = tween(320, easing = FastOutSlowInEasing)))
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    ) { targetUri ->
                                        val slotBitmap = rememberCoverBitmap(targetUri, 1000)
                                        if (slotBitmap != null) {
                                            Image(
                                                bitmap = slotBitmap,
                                                contentDescription = "Обложка трека",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(
                                                        Brush.linearGradient(
                                                            colors = listOf(
                                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)
                                                            )
                                                        )
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.MusicNote,
                                                    contentDescription = "Музыка",
                                                    tint = Color.White.copy(alpha = 0.8f),
                                                    modifier = Modifier.size(72.dp)
                                                )
                                            }
                                        }
                                    }

                                    // Оптический верхний блик и кант физической стеклянной карточки
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    0.0f to Color.White.copy(alpha = if (isDark) 0.16f else 0.30f),
                                                    0.18f to Color.Transparent,
                                                    0.85f to Color.Transparent,
                                                    1.0f to Color.Black.copy(alpha = if (isDark) 0.18f else 0.06f)
                                                )
                                            )
                                            .border(
                                                width = 1.dp,
                                                brush = Brush.verticalGradient(coverGlassBorder),
                                                shape = RoundedCornerShape(24.dp)
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ==========================================
            // 3. ИНФОРМАЦИЯ О ТРЕКЕ: Заголовок + Артист + Лайк
            // ==========================================
            val fullPlayerAiStatus = io.github.audiz.ai.rememberTrackAiStatus(state.trackId, state.artistIds)
            val fullPlayerSourceStatus = io.github.audiz.censor.rememberTrackSourceStatus(
                trackId = state.trackId,
                title = state.trackTitle,
                artist = state.artistName,
                activeLocalMatch = state.activeLocalMatch
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                AnimatedContent(
                    targetState = Pair(state.trackTitle, state.artistName),
                    transitionSpec = {
                        fadeIn(tween(350)) togetherWith fadeOut(tween(350))
                    },
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                ) { (title, artist) ->
                    val openTrackDetails = actions.onOpenAlbum?.takeIf { state.hasTrackCandidate }
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (openTrackDetails != null) {
                                    Modifier
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = { openTrackDetails() }
                                        )
                                        .pointerHoverIcon(PointerIcon.Hand)
                                } else {
                                    Modifier
                                }
                            )
                            .padding(vertical = 2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BouncingMarqueeText(
                                text = title,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 22.sp,
                                    color = contentColor
                                ),
                                enableCopy = openTrackDetails == null,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (fullPlayerAiStatus.isAiTrack) {
                                AiContentBadge(
                                    description = "Трек создан с помощью ИИ (Slopless)",
                                    onPlayerSurface = true
                                )
                            }
                            if (fullPlayerSourceStatus.hasBadge) {
                                TrackSourceBadge(
                                    status = fullPlayerSourceStatus,
                                    onPlayerSurface = true,
                                    onClick = actions.onSelectTrackSource
                                )
                            } else if (actions.onSelectTrackSource != null &&
                                state.hasTrackCandidate &&
                                state.trackOrigin != TrackOrigin.LOCAL_FILE
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoFixHigh,
                                    contentDescription = "Выбрать источник воспроизведения",
                                    tint = subtitleColor.copy(alpha = 0.72f),
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .clickable(onClick = actions.onSelectTrackSource)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (artist.isNotBlank()) artist else "Яндекс Музыка",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = subtitleColor,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 16.sp
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (fullPlayerAiStatus.isAiArtist) {
                                AiContentBadge(
                                    description = "ИИ-исполнитель (Slopless)",
                                    onPlayerSurface = true,
                                    compact = true
                                )
                            }
                            if (openTrackDetails != null) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Открыть альбом и исполнителей",
                                    tint = subtitleColor.copy(alpha = 0.72f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Кнопки «Дизлайк» (левее лайка, скрыта для локальных файлов) и «Мне нравится»
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (state.trackOrigin != TrackOrigin.LOCAL_FILE && actions.onToggleDislike != null) {
                        IconButton(
                            onClick = actions.onToggleDislike,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.isDisliked) MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
                                    else Color.Transparent
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Filled.HeartBroken,
                                contentDescription = if (state.isDisliked) "Убрать дизлайк" else "Дизлайк",
                                tint = if (state.isDisliked) MaterialTheme.colorScheme.error else secondaryIconTint,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    if (actions.onToggleFavorite != null) {
                        IconButton(
                            onClick = actions.onToggleFavorite,
                            modifier = Modifier
                                .size(48.dp)
                                .liquidGlassOpticalSurface(
                                    cornerRadius = 100.dp,
                                    variant = LiquidGlassVariant.CLEAR_GLASS,
                                    isDarkTheme = isDark,
                                    hazeState = sheetBgHazeState,
                                    refractionScale = 1.15f
                                )
                                .clip(CircleShape)
                                .background(if (state.isFavorite) accentPalette.tintContainer else Color.Transparent)
                        ) {
                            Icon(
                                imageVector = if (state.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = if (state.isFavorite) "Удалить из «Мне нравится»" else "В «Мне нравится»",
                                tint = if (state.isFavorite) controlAccent else secondaryIconTint,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }

            // ==========================================
            // 4. КАСТОМНЫЙ СТЕКЛЯННЫЙ СКРАББЕР ПРОГРЕССА (изолирован от корневой композиции листа)
            // ==========================================
            LiquidGlassProgressSection(
                positionProvider = actions.positionStateProvider ?: { state.currentPositionMs },
                durationMs = state.durationMs,
                bitrate = state.bitrate,
                audioFormat = state.audioFormat,
                isDark = isDark,
                primaryAccent = primaryAccent,
                accentLeft = animatedAmbilightLeft,
                accentRight = animatedAmbilightRight,
                contentColor = contentColor,
                subtitleColor = subtitleColor,
                onSeek = actions.onSeek,
                onScrubPreviewPositionChange = { scrubPreviewPositionMs = it }
            )

            // ==========================================
            // 5. ОСНОВНЫЕ КНОПКИ ВОСПРОИЗВЕДЕНИЯ (Стеклянная линза Play/Pause + ореол Next/Prev)
            // ==========================================
            val playButtonSize = if (isNarrow) 64.dp else 74.dp
            val skipButtonSize = if (isNarrow) 48.dp else 54.dp
            val sideSlotButtonSize = if (isNarrow) 40.dp else 44.dp
            val controlsSpacing = if (isNarrow) 12.dp else 20.dp

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = if (isNarrow) 4.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Левый слот (Перемешать — везде, кроме Моей Волны)
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    if (!state.isWave && actions.onToggleShuffle != null) {
                        LiquidGlassTransportButton(
                            icon = Icons.Filled.Shuffle,
                            contentDescription = "Случайный порядок",
                            tint = if (state.isShuffle) controlAccent else tertiaryIconTint,
                            haloColor = if (state.isShuffle) controlAccent else contentColor,
                            buttonSize = sideSlotButtonSize,
                            iconSize = 24.dp,
                            onClick = { actions.onToggleShuffle.invoke() }
                        )
                    } else {
                        Spacer(modifier = Modifier.size(sideSlotButtonSize))
                    }
                }

                // ЦЕНТРАЛЬНЫЙ БЛОК: Предыдущий + Play/Pause + Следующий
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(controlsSpacing)
                ) {
                    LiquidGlassTransportButton(
                        icon = Icons.Filled.SkipPrevious,
                        contentDescription = "Предыдущий",
                        tint = if (actions.onPrev != null) contentColor.copy(alpha = 0.92f) else contentColor.copy(alpha = 0.3f),
                        haloColor = primaryAccent,
                        enabled = actions.onPrev != null,
                        buttonSize = skipButtonSize,
                        iconSize = 38.dp,
                        onClick = { actions.onPrev?.invoke() }
                    )

                    LiquidGlassPlayPauseLensButton(
                        isPlaying = isTrackPlaying,
                        isDark = isDark,
                        contentColor = contentColor,
                        accentColor = primaryAccent,
                        accentLeft = animatedAmbilightLeft,
                        accentRight = animatedAmbilightRight,
                        hazeState = sheetBgHazeState,
                        size = playButtonSize,
                        onClick = actions.onPlayPause
                    )

                    LiquidGlassTransportButton(
                        icon = Icons.Filled.SkipNext,
                        contentDescription = "Следующий",
                        tint = if (actions.onNext != null) contentColor.copy(alpha = 0.92f) else contentColor.copy(alpha = 0.3f),
                        haloColor = primaryAccent,
                        enabled = actions.onNext != null,
                        buttonSize = skipButtonSize,
                        iconSize = 38.dp,
                        onClick = { actions.onNext?.invoke() }
                    )
                }

                // Правый слот (Повтор — везде, кроме Моей Волны)
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    if (!state.isWave && actions.onToggleRepeat != null) {
                        val repeatActive = state.repeatMode != RepeatMode3.OFF
                        LiquidGlassTransportButton(
                            icon = if (state.repeatMode == RepeatMode3.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            contentDescription = when (state.repeatMode) {
                                RepeatMode3.OFF -> "Повтор выключен"
                                RepeatMode3.ALL -> "Повтор плейлиста"
                                RepeatMode3.ONE -> "Повтор трека"
                            },
                            tint = if (repeatActive) controlAccent else tertiaryIconTint,
                            haloColor = if (repeatActive) controlAccent else contentColor,
                            buttonSize = sideSlotButtonSize,
                            iconSize = 24.dp,
                            onClick = { actions.onToggleRepeat.invoke() }
                        )
                    } else {
                        Spacer(modifier = Modifier.size(sideSlotButtonSize))
                    }
                }
            }

            // ==========================================
            // 6. СТРОКА ДЕЙСТВИЙ (Тактильный масштаб + точки-индикаторы активных состояний)
            // ==========================================
            val actionButtonSize = if (isNarrow) 38.dp else 44.dp
            val actionIconSize = if (isNarrow) 20.dp else 23.dp
            val defaultActionTint = secondaryIconTint

            if (!showSecondaryActions) {
                Spacer(modifier = Modifier.height(actionButtonSize + 8.dp))
            } else Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .liquidGlassOpticalSurface(
                            cornerRadius = 100.dp,
                            variant = LiquidGlassVariant.CLEAR_GLASS,
                            isDarkTheme = isDark,
                            hazeState = sheetBgHazeState,
                            refractionScale = 0.9f,
                            captureScale = 0.45f
                        )
                        .background(
                            if (isDark) Color(0xFF14141A).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.34f),
                            shape = LiquidGlassTokens.PillShape
                        )
                        .border(
                            width = 0.75.dp,
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    animatedAmbilightLeft.copy(alpha = if (isDark) 0.22f else 0.28f),
                                    Color.White.copy(alpha = if (isDark) 0.16f else 0.45f),
                                    animatedAmbilightRight.copy(alpha = if (isDark) 0.22f else 0.28f)
                                )
                            ),
                            shape = LiquidGlassTokens.PillShape
                        )
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1. Очередь воспроизведения
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        LiquidActionBarButton(
                            icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                            contentDescription = "Очередь",
                            tint = if (state.isQueueOpen) controlAccent else defaultActionTint,
                            isActive = state.isQueueOpen,
                            indicatorColor = controlAccent,
                            buttonSize = actionButtonSize,
                            iconSize = actionIconSize,
                            onClick = {
                                actions.onOpenQueue?.invoke()
                                onDismiss()
                            }
                        )
                    }

                    // 2. Эквалайзер (ViPER DSP)
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        LiquidActionBarButton(
                            icon = Icons.Default.Tune,
                            contentDescription = "Эквалайзер",
                            tint = if (state.isEqualizerActive) controlAccent else defaultActionTint,
                            isActive = state.isEqualizerActive,
                            indicatorColor = controlAccent,
                            buttonSize = actionButtonSize,
                            iconSize = actionIconSize,
                            onClick = { actions.onOpenEqualizer?.invoke() }
                        )
                    }

                    // 3. Скачать / Сохранить на диск / Удалить файл
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (state.isSavingToDisk) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(actionIconSize),
                                color = controlAccent,
                                strokeWidth = 2.dp
                            )
                        } else {
                            LiquidActionBarButton(
                                icon = if (state.isRecordToDisk) Icons.Filled.CloudDone else Icons.Outlined.CloudDownload,
                                contentDescription = if (state.trackOrigin == TrackOrigin.LOCAL_FILE) {
                                    "Удалить файл с устройства"
                                } else if (state.isLocalSubstituted && state.trackOrigin != TrackOrigin.YANDEX_DOWNLOADED) {
                                    "Источник воспроизведения (ЛОК)"
                                } else if (state.isRecordToDisk) {
                                    "Удалить с диска"
                                } else {
                                    "Скачать"
                                },
                                tint = if (state.isRecordToDisk) controlAccent else defaultActionTint,
                                isActive = state.isRecordToDisk,
                                indicatorColor = controlAccent,
                                enabled = actions.onToggleRecordToDisk != null,
                                buttonSize = actionButtonSize,
                                iconSize = actionIconSize,
                                onClick = { actions.onToggleRecordToDisk?.invoke() }
                            )
                        }
                    }

                    // 4. Добавить в плейлист
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        LiquidActionBarButton(
                            icon = if (state.isInPlaylist) Icons.Filled.PlaylistAddCheck else Icons.Filled.PlaylistAdd,
                            contentDescription = "Плейлисты",
                            tint = if (state.isInPlaylist) controlAccent else defaultActionTint,
                            isActive = state.isInPlaylist,
                            indicatorColor = controlAccent,
                            enabled = actions.onAddToPlaylist != null,
                            buttonSize = actionButtonSize,
                            iconSize = actionIconSize,
                            onClick = { actions.onAddToPlaylist?.invoke() }
                        )
                    }

                    // 5. Таймер сна
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        LiquidActionBarButton(
                            icon = if (state.isSleepTimerActive) Icons.Filled.Bedtime else Icons.Outlined.Bedtime,
                            contentDescription = "Таймер сна",
                            tint = if (state.isSleepTimerActive) controlAccent else defaultActionTint,
                            isActive = state.isSleepTimerActive,
                            indicatorColor = controlAccent,
                            enabled = actions.onOpenSleepTimer != null,
                            buttonSize = actionButtonSize,
                            iconSize = actionIconSize,
                            onClick = { actions.onOpenSleepTimer?.invoke() }
                        )
                    }

                    // 6. Текст песни (синхронизированный по таймингу)
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        LiquidActionBarButton(
                            icon = if (state.isLyricsVisible) Icons.Filled.Lyrics else Icons.Outlined.Lyrics,
                            contentDescription = if (state.isLyricsVisible) "Скрыть текст" else "Текст песни",
                            tint = if (state.isLyricsVisible) controlAccent else defaultActionTint,
                            isActive = state.isLyricsVisible,
                            indicatorColor = controlAccent,
                            enabled = actions.onToggleLyrics != null,
                            buttonSize = actionButtonSize,
                            iconSize = actionIconSize,
                            onClick = { actions.onToggleLyrics?.invoke() }
                        )
                    }
                }

                // ⏰ Стеклянная капсула с остатком таймера сна над иконкой месяца
                var sleepCapsuleHeightPx by remember { mutableIntStateOf(0) }
                var lastTimerLabel by remember { mutableStateOf("") }
                val timerText = if (state.isSleepTimerActive) {
                    val current = if (state.sleepTimerWaitingForTrackEnd) {
                        "До конца"
                    } else {
                        SleepTimerMath.formatCountdown(state.sleepTimerRemainingSeconds)
                    }
                    lastTimerLabel = current
                    current
                } else {
                    lastTimerLabel
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.isSleepTimerActive && timerText.isNotEmpty(),
                    enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.86f, animationSpec = tween(200)),
                    exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.86f, animationSpec = tween(150)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                        .offset { IntOffset(0, -sleepCapsuleHeightPx - 2.dp.roundToPx()) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Spacer(modifier = Modifier.weight(4f))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .wrapContentWidth(unbounded = true)
                                .onSizeChanged { sleepCapsuleHeightPx = it.height },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .liquidGlassOpticalSurface(
                                        cornerRadius = 100.dp,
                                        variant = LiquidGlassVariant.CLEAR_GLASS,
                                        isDarkTheme = isDark,
                                        hazeState = sheetBgHazeState,
                                        refractionScale = 0.85f,
                                        captureScale = 0.45f
                                    )
                                    .background(
                                        if (isDark) Color(0xFF14141A).copy(alpha = 0.28f) else Color.White.copy(alpha = 0.46f),
                                        shape = CircleShape
                                    )
                                    .border(
                                        width = 0.75.dp,
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                accentPalette.tintBorder,
                                                Color.White.copy(alpha = if (isDark) 0.24f else 0.62f),
                                                animatedAmbilightRight.copy(alpha = if (isDark) 0.28f else 0.34f)
                                            )
                                        ),
                                        shape = CircleShape
                                    )
                                    .then(
                                        if (actions.onOpenSleepTimer != null) {
                                            Modifier
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                    onClick = { actions.onOpenSleepTimer.invoke() }
                                                )
                                                .pointerHoverIcon(PointerIcon.Hand)
                                        } else {
                                            Modifier
                                        }
                                    )
                            ) {
                                Text(
                                    text = timerText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = contentColor.copy(alpha = 0.95f),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.5.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        }

        // 🌊 Содержимое мини-плеера в верхней части капли на начальной стадии вытягивания
        val isMiniRowVisible by remember { derivedStateOf { readProgress() < 0.26f } }
        if (isMiniRowVisible) {
            val miniContentColor = if (isDark) Color.White else Color(0xFF0F172A)
            val miniSubtitleColor = if (isDark) Color.White.copy(alpha = 0.72f) else Color(0xFF334155)
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = with(density) { miniHorizInsetPx.toDp() })
                    .graphicsLayer {
                        val p = readProgress()
                        val miniAlpha = 1f - smoothStep01(0.01f, 0.22f, p)
                        val miniScale = 1f - 0.03f * smoothStep01(0.01f, 0.24f, p)
                        val miniDriftY = 8.dp.toPx() * smoothStep01(0.01f, 0.24f, p)
                        alpha = miniAlpha
                        scaleX = miniScale
                        scaleY = miniScale
                        translationY = dropletTopYProvider() + miniDriftY
                    }
            ) {
                LiquidGlassMiniPlayerRowContent(
                    state = state,
                    actions = actions,
                    onExpand = {},
                    isDarkTheme = isDark,
                    contentColor = miniContentColor,
                    subtitleColor = miniSubtitleColor,
                    interactive = false
                )
            }
        }
        }
    }
}

private data class DropletMetrics(
    val topY: Float,
    val bottomY: Float,
    val horizInsetPx: Float,
    val cornerDp: Float
)

private data class DropletClipShape(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cornerPx: Float
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        return Outline.Rounded(
            RoundRect(
                left = left,
                top = top,
                right = right.coerceAtLeast(left + 1f),
                bottom = bottom.coerceAtLeast(top + 1f),
                cornerRadius = CornerRadius(cornerPx, cornerPx)
            )
        )
    }
}

private fun computeDropletTopY(
    p: Float,
    fullHeightPx: Float,
    miniHeightPx: Float,
    miniBottomMarginPx: Float
): Float {
    val collapsedBottomY = (fullHeightPx - miniBottomMarginPx).coerceIn(miniHeightPx, fullHeightPx)
    val collapsedTopY = (collapsedBottomY - miniHeightPx).coerceAtLeast(0f)
    return collapsedTopY * (1f - p)
}

private fun computeDropletCornerDp(p: Float): Float {
    val swellDp = sin((p / 0.28f).coerceIn(0f, 1f) * PI).toFloat() * 5f
    return ((22f * (1f - smoothStep01(0.14f, 0.72f, p))) + swellDp * (1f - smoothStep01(0.24f, 0.68f, p))).coerceAtLeast(0f)
}

private fun computeDropletMetrics(
    p: Float,
    fullWidthPx: Float,
    fullHeightPx: Float,
    miniHeightPx: Float,
    miniBottomMarginPx: Float,
    miniHorizInsetPx: Float,
    densityScale: Float
): DropletMetrics {
    val collapsedBottomY = (fullHeightPx - miniBottomMarginPx).coerceIn(miniHeightPx, fullHeightPx)
    val collapsedTopY = (collapsedBottomY - miniHeightPx).coerceAtLeast(0f)

    val topY = collapsedTopY * (1f - p)
    val bottomExpand = smoothStep01(0.02f, 0.42f, p)
    val bottomY = collapsedBottomY + (fullHeightPx - collapsedBottomY) * bottomExpand

    val pinchPx = sin((p / 0.16f).coerceIn(0f, 1f) * PI).toFloat() * (2f * densityScale)
    val baseInsetPx = miniHorizInsetPx * (1f - smoothStep01(0.04f, 0.46f, p))
    val horizInsetPx = (baseInsetPx + pinchPx).coerceIn(0f, fullWidthPx * 0.2f)

    return DropletMetrics(
        topY = topY,
        bottomY = bottomY,
        horizInsetPx = horizInsetPx,
        cornerDp = computeDropletCornerDp(p)
    )
}

@Composable
private fun LiquidMorphShell(
    readProgress: () -> Float,
    isDark: Boolean,
    fullWidthPx: Float,
    fullHeightPx: Float,
    miniHeightPx: Float,
    miniBottomMarginPx: Float,
    miniHorizInsetPx: Float,
    dragOffsetYProvider: () -> Float,
    animatedOffsetYProvider: () -> Float,
    dismissDragModifier: Modifier,
    sheetFallbackBg: Color,
    borderColors: List<Color>,
    content: @Composable BoxScope.() -> Unit
) {
    val densityScale = LocalDensity.current.density
    val isOpticalDropletVisible by remember { derivedStateOf { readProgress() < 0.52f } }

    // Важно: корневой Box с dismissDragModifier и дочерний Box с content всегда остаются
    // в одних и тех же слотах дерева композиции, чтобы переход isMorphing (false <-> true)
    // в начале свайпа вниз не отменял pointerInput-жест на первом пикселе движения.
    Box(modifier = dismissDragModifier.fillMaxSize()) {
        if (isOpticalDropletVisible) {
            Box(
                modifier = Modifier
                    .layout { measurable, _ ->
                        val p = readProgress()
                        if (p >= 0.50f) {
                            measurable.measure(Constraints.fixed(0, 0))
                            layout(0, 0) {}
                        } else {
                            val m = computeDropletMetrics(
                                p = p,
                                fullWidthPx = fullWidthPx,
                                fullHeightPx = fullHeightPx,
                                miniHeightPx = miniHeightPx,
                                miniBottomMarginPx = miniBottomMarginPx,
                                miniHorizInsetPx = miniHorizInsetPx,
                                densityScale = densityScale
                            )
                            val extraY = dragOffsetYProvider() + animatedOffsetYProvider()
                            val w = (fullWidthPx - 2f * m.horizInsetPx).roundToInt().coerceAtLeast(1)
                            val h = (m.bottomY - m.topY).roundToInt().coerceAtLeast(miniHeightPx.roundToInt())
                            val placeable = measurable.measure(Constraints.fixed(w, h))
                            layout(w, h) {
                                placeable.placeRelative(m.horizInsetPx.roundToInt(), (m.topY + extraY).roundToInt())
                            }
                        }
                    }
                    .graphicsLayer {
                        val p = readProgress()
                        alpha = if (p < 0.50f) 1f - smoothStep01(0.40f, 0.50f, p) else 0f
                    }
                    .liquidGlassOpticalSurface(
                        cornerRadius = 22.dp,
                        variant = LiquidGlassVariant.CLEAR_GLASS,
                        isDarkTheme = isDark,
                        cornerRadiusProvider = { computeDropletCornerDp(readProgress()).dp },
                        refractionScaleProvider = {
                            val p = readProgress()
                            val stretchBell = sin((p / 0.50f).coerceIn(0f, 1f) * PI).toFloat()
                            1f + stretchBell * 0.36f
                        }
                    )
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = readProgress()
                    val extraY = dragOffsetYProvider() + animatedOffsetYProvider()
                    if (p < 0.999f) {
                        val m = computeDropletMetrics(
                            p = p,
                            fullWidthPx = fullWidthPx,
                            fullHeightPx = fullHeightPx,
                            miniHeightPx = miniHeightPx,
                            miniBottomMarginPx = miniBottomMarginPx,
                            miniHorizInsetPx = miniHorizInsetPx,
                            densityScale = densityScale
                        )
                        shape = DropletClipShape(
                            left = m.horizInsetPx,
                            top = m.topY + extraY,
                            right = fullWidthPx - m.horizInsetPx,
                            bottom = m.bottomY + extraY,
                            cornerPx = m.cornerDp * densityScale
                        )
                        clip = true
                        translationY = 0f
                    } else {
                        clip = false
                        translationY = extraY
                    }
                }
                .drawWithContent {
                    val p = readProgress()
                    val extraY = dragOffsetYProvider() + animatedOffsetYProvider()
                    if (p >= 0.999f) {
                        drawRect(sheetFallbackBg)
                        drawContent()
                    } else {
                        val m = if (p >= 0.38f) {
                            computeDropletMetrics(
                                p = p,
                                fullWidthPx = fullWidthPx,
                                fullHeightPx = fullHeightPx,
                                miniHeightPx = miniHeightPx,
                                miniBottomMarginPx = miniBottomMarginPx,
                                miniHorizInsetPx = miniHorizInsetPx,
                                densityScale = densityScale
                            )
                        } else null

                        if (m != null) {
                            val top = m.topY + extraY
                            val w = (fullWidthPx - 2f * m.horizInsetPx).coerceAtLeast(1f)
                            val h = (m.bottomY - m.topY).coerceAtLeast(1f)
                            val cr = m.cornerDp * densityScale
                            val bgAlpha = smoothStep01(0.38f, 0.48f, p)
                            drawRoundRect(
                                color = sheetFallbackBg.copy(alpha = bgAlpha),
                                topLeft = Offset(m.horizInsetPx, top),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(cr, cr)
                            )
                        }

                        drawContent()

                        if (m != null) {
                            val top = m.topY + extraY
                            val w = (fullWidthPx - 2f * m.horizInsetPx).coerceAtLeast(1f)
                            val h = (m.bottomY - m.topY).coerceAtLeast(1f)
                            val cr = m.cornerDp * densityScale
                            val borderAlpha = smoothStep01(0.38f, 0.50f, p)
                            drawRoundRect(
                                brush = Brush.verticalGradient(borderColors),
                                topLeft = Offset(m.horizInsetPx, top),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(cr, cr),
                                alpha = borderAlpha,
                                style = Stroke(width = 1.dp.toPx())
                            )
                        }
                    }
                },
            content = content
        )
    }
}

@Composable
private fun LiquidGlassProgressSection(
    positionProvider: () -> Long,
    durationMs: Long,
    bitrate: Int?,
    audioFormat: String?,
    isDark: Boolean,
    primaryAccent: Color,
    accentLeft: Color,
    accentRight: Color,
    contentColor: Color,
    subtitleColor: Color,
    onSeek: (Long) -> Unit,
    onScrubPreviewPositionChange: ((Long?) -> Unit)? = null
) {
    var isDraggingScrubber by remember { mutableStateOf(false) }
    var scrubberProgress by remember { mutableFloatStateOf(0f) }

    val displaySeconds by remember(positionProvider, durationMs) {
        derivedStateOf {
            val ms = if (isDraggingScrubber && durationMs > 0L) {
                (scrubberProgress * durationMs).toLong()
            } else {
                positionProvider()
            }
            (ms.coerceAtLeast(0L)) / 1000L
        }
    }

    val timeLabelScale by animateFloatAsState(
        targetValue = if (isDraggingScrubber) 1.08f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        LiquidGlassScrubber(
            progressProvider = {
                if (isDraggingScrubber) {
                    scrubberProgress
                } else if (durationMs > 0L) {
                    (positionProvider().toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
            },
            durationMs = durationMs,
            isDragging = isDraggingScrubber,
            isDark = isDark,
            accentColor = primaryAccent,
            accentLeft = accentLeft,
            accentRight = accentRight,
            contentColor = contentColor,
            onScrubStart = { fraction ->
                isDraggingScrubber = true
                scrubberProgress = fraction
                onScrubPreviewPositionChange?.invoke(
                    if (durationMs > 0L) (fraction * durationMs).toLong().coerceIn(0L, durationMs) else null
                )
            },
            onScrubChange = { fraction ->
                scrubberProgress = fraction
                onScrubPreviewPositionChange?.invoke(
                    if (durationMs > 0L) (fraction * durationMs).toLong().coerceIn(0L, durationMs) else null
                )
            },
            onScrubEnd = { fraction ->
                val targetMs = (fraction * durationMs).toLong().coerceIn(0L, durationMs)
                onSeek(targetMs)
                onScrubPreviewPositionChange?.invoke(null)
                isDraggingScrubber = false
            },
            onScrubCancel = {
                onScrubPreviewPositionChange?.invoke(null)
                isDraggingScrubber = false
            },
            modifier = Modifier.fillMaxWidth()
        )

        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
        ) {
            Text(
                text = formatTime(displaySeconds * 1000L),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (isDraggingScrubber) FontWeight.Bold else FontWeight.Medium,
                    fontFeatureSettings = "tnum"
                ),
                color = if (isDraggingScrubber) contentColor else subtitleColor,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        scaleX = timeLabelScale
                        scaleY = timeLabelScale
                    }
            )

            val qualityLabel = formatAudioQualityLabel(bitrate, audioFormat)
            if (qualityLabel != null) {
                Text(
                    text = qualityLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = subtitleColor.copy(alpha = 0.7f),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            Text(
                text = formatTime(durationMs),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (isDraggingScrubber) FontWeight.Bold else FontWeight.Medium,
                    fontFeatureSettings = "tnum"
                ),
                color = if (isDraggingScrubber) contentColor.copy(alpha = 0.9f) else subtitleColor,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .graphicsLayer {
                        scaleX = timeLabelScale
                        scaleY = timeLabelScale
                    }
            )
        }
    }
}

/**
 * 🎚️ Кастомный стеклянный скраббер прогресса (Apple Music style):
 * - В покое — тонкая полупрозрачная капсула (5 dp) без круглого ползунка.
 * - При касании и перемотке плавно «надувается» до 11 dp со стеклянным кантом и свечением на срезе.
 */
@Composable
private fun LiquidGlassScrubber(
    progressProvider: () -> Float,
    durationMs: Long,
    isDragging: Boolean,
    isDark: Boolean,
    accentColor: Color,
    accentLeft: Color,
    accentRight: Color,
    contentColor: Color,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onScrubCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val currentOnStart by rememberUpdatedState(onScrubStart)
    val currentOnChange by rememberUpdatedState(onScrubChange)
    val currentOnEnd by rememberUpdatedState(onScrubEnd)
    val currentOnCancel by rememberUpdatedState(onScrubCancel)

    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 11.dp else 5.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
    )
    val trackInactiveColor = if (isDark) Color.White.copy(alpha = 0.20f) else Color.Black.copy(alpha = 0.12f)
    val contrastedAccentLeft = ensureContrastAccentTint(accentLeft, isDark, accentColor)
    val contrastedAccentRight = ensureContrastAccentTint(accentRight, isDark, accentColor)
    val fillEndColor = if (isDragging) {
        if (isDark) Color.White.copy(alpha = 0.96f) else contrastedAccentLeft.copy(alpha = 0.92f)
    } else {
        lerp(contentColor, contrastedAccentLeft, 0.24f).copy(alpha = 0.92f)
    }
    val fillStartColor = contentColor.copy(alpha = if (isDragging) 0.86f else 0.74f)

    Box(
        modifier = modifier
            .height(30.dp)
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(durationMs) {
                if (durationMs <= 0L) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pointerId = down.id
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    var latestFraction = (down.position.x / width).coerceIn(0f, 1f)
                    down.consume()
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnStart(latestFraction)

                    var finishedCleanly = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            change.consume()
                            finishedCleanly = true
                            break
                        }
                        change.consume()
                        latestFraction = (change.position.x / width).coerceIn(0f, 1f)
                        currentOnChange(latestFraction)
                    }

                    if (finishedCleanly) {
                        currentOnEnd(latestFraction)
                    } else {
                        currentOnCancel()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .clip(CircleShape)
                .background(trackInactiveColor)
                .drawBehind {
                    val clampedProgress = progressProvider().coerceIn(0f, 1f)
                    val fillW = size.width * clampedProgress
                    if (clampedProgress > 0.002f && fillW > 0.5f) {
                        val corner = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(fillStartColor, fillEndColor),
                                startX = 0f,
                                endX = fillW
                            ),
                            topLeft = Offset.Zero,
                            size = Size(fillW, size.height),
                            cornerRadius = corner
                        )
                    }
                }
                .border(
                    width = if (isDragging) 0.95.dp else 0.7.dp,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            contrastedAccentLeft.copy(alpha = if (isDragging) 0.58f else if (isDark) 0.28f else 0.34f),
                            contrastedAccentRight.copy(alpha = if (isDragging) 0.58f else if (isDark) 0.22f else 0.28f)
                        )
                    ),
                    shape = CircleShape
                )
        )
    }
}

/**
 * 💎 Оптическая стеклянная линза Play / Pause с пружинным сжатием и плавным морфом иконки.
 */
@Composable
private fun LiquidGlassPlayPauseLensButton(
    isPlaying: Boolean,
    isDark: Boolean,
    contentColor: Color,
    accentColor: Color,
    accentLeft: Color,
    accentRight: Color,
    hazeState: HazeState,
    size: Dp,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (isPressed) 0.34f else 0.14f,
        animationSpec = tween(160)
    )

    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = glowAlpha), Color.Transparent)
                    ),
                    radius = this.size.maxDimension * 0.72f
                )
            }
            .liquidGlassOpticalSurface(
                cornerRadius = 100.dp,
                variant = LiquidGlassVariant.CLEAR_GLASS,
                isDarkTheme = isDark,
                hazeState = hazeState,
                refractionScale = if (isPressed) 1.38f else 1.08f,
                captureScale = 0.5f
            )
            .background(
                Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.08f))
                    } else {
                        listOf(Color.White.copy(alpha = 0.65f), Color.White.copy(alpha = 0.32f))
                    }
                )
            )
            .border(
                width = 0.75.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        accentLeft.copy(alpha = if (isDark) 0.26f else 0.32f),
                        Color.White.copy(alpha = if (isDark) 0.22f else 0.58f),
                        accentRight.copy(alpha = if (isDark) 0.24f else 0.28f)
                    )
                ),
                shape = CircleShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = isPlaying,
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(initialScale = 0.65f, animationSpec = tween(200, easing = FastOutSlowInEasing))) togetherWith
                    (fadeOut(tween(130)) + scaleOut(targetScale = 0.65f, animationSpec = tween(130)))
            }
        ) { playing ->
            Icon(
                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "Пауза" else "Воспроизведение",
                tint = contentColor,
                modifier = Modifier.size(42.dp)
            )
        }
    }
}

/**
 * ✨ Кнопка транспорта (Prev / Next / Shuffle) с пружинным откликом и мягким ореолом при нажатии.
 */
@Composable
private fun LiquidGlassTransportButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    haloColor: Color,
    buttonSize: Dp,
    iconSize: Dp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.84f else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = Spring.StiffnessMedium)
    )
    val haloAlpha by animateFloatAsState(
        targetValue = if (isPressed) 0.28f else 0f,
        animationSpec = tween(140)
    )

    Box(
        modifier = Modifier
            .size(buttonSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                if (haloAlpha > 0.005f) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(haloColor.copy(alpha = haloAlpha), Color.Transparent)
                        ),
                        radius = size.maxDimension * 0.68f
                    )
                }
            }
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * 🔘 Кнопка нижней панели действий с тактильным откликом и светящейся точкой активного состояния.
 */
@Composable
private fun LiquidActionBarButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    isActive: Boolean,
    indicatorColor: Color,
    buttonSize: Dp,
    iconSize: Dp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.82f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)
    )
    val pressGlowAlpha by animateFloatAsState(
        targetValue = if (isPressed) 0.16f else 0f,
        animationSpec = tween(120)
    )
    val dotScale by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)
    )

    Box(
        modifier = Modifier
            .size(buttonSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(tint.copy(alpha = pressGlowAlpha))
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center
    ) {
        val iconTint by animateColorAsState(tint, tween(180))
        Crossfade(
            targetState = icon,
            modifier = Modifier.size(iconSize).semantics { iconDescription = contentDescription },
            animationSpec = tween(180)
        ) { vector ->
            Icon(
                imageVector = vector,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 3.dp)
                .size(4.dp)
                .graphicsLayer {
                    scaleX = dotScale
                    scaleY = dotScale
                    alpha = dotScale
                }
                .clip(CircleShape)
                .background(indicatorColor)
        )
    }
}

/**
 * 🎯 Подтягивает насыщенность и перцептивную яркость акцентного цвета для иконок/обводок,
 * чтобы символ «Моей Волны» и тонкие акценты не сливались ни на светлой, ни на тёмной теме.
 */
private fun ensureContrastAccentTint(
    accent: Color,
    isDark: Boolean,
    fallback: Color
): Color {
    var r = accent.red
    var g = accent.green
    var b = accent.blue
    val maxC = maxOf(r, g, b)
    val minC = minOf(r, g, b)
    val chroma = maxC - minC

    if (chroma < 0.12f) {
        val blend = ((0.12f - chroma) / 0.12f).coerceIn(0f, 1f) * 0.55f
        r += (fallback.red - r) * blend
        g += (fallback.green - g) * blend
        b += (fallback.blue - b) * blend
    } else if (chroma < 0.48f) {
        val avg = (r + g + b) / 3f
        val satBoost = 1.35f
        r = (avg + (r - avg) * satBoost).coerceIn(0f, 1f)
        g = (avg + (g - avg) * satBoost).coerceIn(0f, 1f)
        b = (avg + (b - avg) * satBoost).coerceIn(0f, 1f)
    }

    val luma = 0.299f * r + 0.587f * g + 0.114f * b
    if (isDark) {
        val targetMinLuma = 0.68f
        if (luma < targetMinLuma) {
            val t = ((targetMinLuma - luma) / (1f - luma).coerceAtLeast(0.05f)).coerceIn(0f, 0.85f)
            r += (1f - r) * t
            g += (1f - g) * t
            b += (1f - b) * t
        }
    } else {
        val targetMaxLuma = 0.36f
        if (luma > targetMaxLuma) {
            val scale = (targetMaxLuma / luma.coerceAtLeast(0.01f)).coerceIn(0.25f, 1f)
            r *= scale
            g *= scale
            b *= scale
        }
    }

    return Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), 1f)
}
