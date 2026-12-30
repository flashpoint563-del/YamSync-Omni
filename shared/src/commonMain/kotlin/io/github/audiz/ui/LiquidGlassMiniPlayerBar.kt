package io.github.audiz.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.tanh

internal fun smoothStep01(edge0: Float, edge1: Float, x: Float): Float {
    if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * 💎 Мини-плеер в стиле Apple Music (Liquid Glass):
 * - Живой реактивный стеклянный остров (Вариант 2): горизонтальный свайп упруго тянет весь остров
 *   как каплю жидкого стекла с оптическим искажением и выплывающей капсулой ⏮ / ⏭.
 * - Вертикальное вытягивание вверх плавно отрывает и превращает остров в полноэкранный плеер.
 */
@Composable
fun LiquidGlassMiniPlayerBar(
    state: PlayerBarState,
    actions: PlayerBarActions,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    morphProgress: Float = 0f,
    morphProgressProvider: (() -> Float)? = null,
    collapsedTravelPx: Float = 0f
) {
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    val currentActions by rememberUpdatedState(actions)
    val currentOnExpand by rememberUpdatedState(onExpand)

    val rawDragXAnim = remember { Animatable(0f) }
    var islandWidthPx by remember { mutableFloatStateOf(0f) }
    var lastSwitchDirection by remember { mutableIntStateOf(0) } // -1 = Next, +1 = Prev, 0 = Crossfade
    var switchTriggerSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(state.trackTitle, state.artistName, state.coverUri) {
        if (lastSwitchDirection != 0) {
            delay(450L)
            lastSwitchDirection = 0
        }
    }

    LaunchedEffect(switchTriggerSeq) {
        if (switchTriggerSeq > 0) {
            delay(2500L)
            lastSwitchDirection = 0
        }
    }

    val thresholdPx = max(islandWidthPx * 0.19f, with(density) { 68.dp.toPx() })
    val rawDragX = rawDragXAnim.value
    val canTriggerDirection = when {
        rawDragX < 0f -> actions.onNext != null
        rawDragX > 0f -> actions.onPrev != null
        else -> true
    }

    val maxPullPx = with(density) { (if (canTriggerDirection) 52.dp else 20.dp).toPx() }
    val visualOffsetX = if (rawDragX != 0f) {
        maxPullPx * tanh((rawDragX / (maxPullPx * 1.65f)).toDouble()).toFloat()
    } else 0f

    val pullTension = (abs(visualOffsetX) / maxPullPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val isThresholdReached = rawDragX != 0f && abs(rawDragX) >= thresholdPx && canTriggerDirection

    val stretchScaleX = 1f + pullTension * 0.018f
    val squashScaleY = 1f - pullTension * 0.024f
    val tiltDegrees = (visualOffsetX / maxPullPx.coerceAtLeast(1f)) * 1.15f
    val dynamicCornerRadius = LiquidGlassTokens.MiniPlayerCornerRadius + (4.dp * pullTension)
    val dynamicRefractionScale = 1f + pullTension * 0.55f

    val islandGestureModifier = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val pointerId = down.id
            var totalX = 0f
            var totalY = 0f
            var dragDirection = 0 // 0 = undecided, 1 = horizontal track swipe, 2 = vertical expand/bounce
            var thresholdCrossed = false
            val touchSlop = viewConfiguration.touchSlop
            val velocityTracker = VelocityTracker()
            velocityTracker.addPosition(down.uptimeMillis, down.position)

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == pointerId } ?: break

                if (!change.pressed) {
                    if (dragDirection != 0) {
                        change.consume()
                    }
                    break
                }

                velocityTracker.addPosition(change.uptimeMillis, change.position)
                val delta = change.positionChange()
                totalX += delta.x
                totalY += delta.y

                if (dragDirection == 0) {
                    val absX = abs(totalX)
                    val absY = abs(totalY)
                    if (absX > touchSlop || absY > touchSlop) {
                        dragDirection = if (absX > absY * 1.1f) 1 else 2
                    }
                }

                if (dragDirection == 1) {
                    change.consume()
                    val newRawX = rawDragXAnim.value + delta.x
                    coroutineScope.launch {
                        rawDragXAnim.snapTo(newRawX)
                    }

                    val activeThreshold = max(size.width * 0.19f, with(density) { 68.dp.toPx() })
                    val canTrigger = if (newRawX < 0f) currentActions.onNext != null else currentActions.onPrev != null
                    val nowCrossed = canTrigger && abs(newRawX) >= activeThreshold
                    if (nowCrossed && !thresholdCrossed) {
                        thresholdCrossed = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    } else if (!nowCrossed && thresholdCrossed) {
                        thresholdCrossed = false
                    }
                } else if (dragDirection == 2) {
                    change.consume()
                    val effectiveDeltaY = if (totalY > 0f && delta.y > 0f) delta.y * 0.35f else delta.y
                    if (currentActions.onDragExpandMobilePlayer != null) {
                        currentActions.onDragExpandMobilePlayer?.invoke(effectiveDeltaY)
                    } else if (totalY < -12f) {
                        currentOnExpand()
                    }
                }
            }

            if (dragDirection == 1) {
                val finalRawX = rawDragXAnim.value
                val activeThreshold = max(size.width * 0.19f, with(density) { 68.dp.toPx() })
                if (finalRawX <= -activeThreshold && currentActions.onNext != null) {
                    lastSwitchDirection = -1
                    switchTriggerSeq++
                    currentActions.onNext?.invoke()
                    coroutineScope.launch {
                        rawDragXAnim.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = 0.50f,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    }
                } else if (finalRawX >= activeThreshold && currentActions.onPrev != null) {
                    lastSwitchDirection = 1
                    switchTriggerSeq++
                    currentActions.onPrev?.invoke()
                    coroutineScope.launch {
                        rawDragXAnim.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = 0.50f,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    }
                } else {
                    coroutineScope.launch {
                        rawDragXAnim.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = 0.62f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }
                }
            } else if (dragDirection == 2) {
                val velocityY = velocityTracker.calculateVelocity().y
                if (currentActions.onDragExpandEndWithVelocity != null) {
                    currentActions.onDragExpandEndWithVelocity?.invoke(velocityY)
                } else if (currentActions.onDragExpandEnd != null) {
                    currentActions.onDragExpandEnd?.invoke()
                } else if (totalY < -40f) {
                    currentOnExpand()
                }
            }
        }
    }

    val isDarkTheme = isAppThemeDark()
    val effectiveVariant = LiquidGlassVariant.CLEAR_GLASS

    val contentColor = if (isDarkTheme) Color.White else Color(0xFF0F172A)
    val subtitleColor = if (isDarkTheme) Color.White.copy(alpha = 0.72f) else Color(0xFF334155)

    val isThematicWave = state.isWave && !state.waveTitle.isNullOrBlank() && !state.waveTitle.equals("Моя Волна", ignoreCase = true)
    val waveLabel = if (isThematicWave) "Моя Волна • ${state.waveTitle}" else "Моя Волна"

    val latestStaticMorph by rememberUpdatedState(morphProgress)
    val readMorphProgress: () -> Float = { morphProgressProvider?.invoke() ?: latestStaticMorph }
    val isHiddenForMorph by remember {
        derivedStateOf { readMorphProgress() > 0.001f }
    }

    val capsuleSurface = Modifier
        .graphicsLayer {
            val mp = readMorphProgress()
            val visibility = 1f - smoothStep01(0f, 0.14f, mp)
            translationX = visualOffsetX * 0.25f
            translationY = -collapsedTravelPx * mp * 0.45f
            rotationZ = tiltDegrees * 0.45f
            scaleX = 0.9f + 0.1f * visibility
            scaleY = scaleX
            alpha = visibility
        }
        .liquidGlassOpticalSurface(
            cornerRadius = 100.dp,
            variant = effectiveVariant,
            isDarkTheme = isDarkTheme
        )

    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (state.isTv && actions.onDevices != null) {
                Box(
                    Modifier.padding(start = 2.dp, end = 4.dp, bottom = 6.dp)
                        .then(capsuleSurface)
                        .clickable(enabled = !isHiddenForMorph, onClick = actions.onDevices)
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (state.isStation) Icons.Filled.Speaker else Icons.Filled.Tv, "Устройства воспроизведения", Modifier.size(16.dp), tint = contentColor)
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = state.isWave,
                enter = fadeIn(tween(220)) + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(180)) + shrinkVertically(shrinkTowards = Alignment.Bottom)
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = 2.dp, bottom = 6.dp)
                        .widthIn(max = 137.5.dp)
                        .wrapContentWidth()
                        .then(capsuleSurface)
                        .clickable(
                            enabled = !isHiddenForMorph,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { actions.onOpenWaveThemes?.invoke() ?: onExpand() }
                        )
                        .pointerHoverIcon(PointerIcon.Hand)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(
                            start = 10.dp,
                            end = if (isThematicWave && actions.onResetWave != null) 6.dp else 10.dp,
                            top = 7.dp,
                            bottom = 7.dp
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Waves,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = waveLabel,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                color = contentColor
                            ),
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false).basicMarquee(iterations = Int.MAX_VALUE, velocity = 24.dp)
                        )
                        if (isThematicWave && actions.onResetWave != null) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(contentColor.copy(alpha = if (isDarkTheme) 0.18f else 0.12f))
                                    .clickable(
                                        enabled = !isHiddenForMorph,
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { actions.onResetWave.invoke() }
                                    )
                                    .pointerHoverIcon(PointerIcon.Hand),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Сбросить к персональной Волне",
                                    tint = contentColor,
                                    modifier = Modifier.size(10.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            SleepTimerCapsule(state, actions, Modifier, capsuleSurface, readMorphProgress)
        }

        Box(
            modifier = Modifier.fillMaxWidth()
        ) {
            // 💎 Основной стеклянный остров мини-плеера
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { islandWidthPx = it.width.toFloat() }
                    .then(islandGestureModifier)
                    .graphicsLayer {
                        alpha = if (isHiddenForMorph) 0f else 1f
                        translationX = visualOffsetX
                        scaleX = stretchScaleX
                        scaleY = squashScaleY
                        rotationZ = tiltDegrees
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                    }
                    .liquidGlassOpticalSurface(
                        cornerRadius = dynamicCornerRadius,
                        variant = effectiveVariant,
                        isDarkTheme = isDarkTheme,
                        refractionScale = dynamicRefractionScale
                    )
                    .clickable(
                        enabled = !isHiddenForMorph,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onExpand
                    )
                    .pointerHoverIcon(PointerIcon.Hand)
            ) {
                LiquidGlassMiniPlayerRowContent(
                    state = state,
                    actions = actions,
                    onExpand = onExpand,
                    isDarkTheme = isDarkTheme,
                    contentColor = contentColor,
                    subtitleColor = subtitleColor,
                    internalParallaxX = visualOffsetX * 0.28f,
                    switchDirection = lastSwitchDirection,
                    onNextButtonClick = {
                        lastSwitchDirection = -1
                        switchTriggerSeq++
                        actions.onNext?.invoke()
                    },
                    interactive = !isHiddenForMorph
                )
            }

            // 💧 Выплывающая капля-подсказка (⏮ / ⏭) в открывшемся сбоку кармане (поверх по Z-order, не перекрывается островом)
            val orbAppear = (abs(visualOffsetX) / with(density) { 26.dp.toPx() }).coerceIn(0f, 1f)
            val orbPopScale by animateFloatAsState(
                targetValue = if (isThresholdReached) 1.16f else 0.90f,
                animationSpec = spring(dampingRatio = 0.48f, stiffness = Spring.StiffnessMedium)
            )
            if (!isHiddenForMorph && orbAppear > 0.02f) {
                val accentPalette = LocalLiquidAccentPalette.current
                val isNextOrb = visualOffsetX < 0f
                val orbAlign = if (isNextOrb) Alignment.CenterEnd else Alignment.CenterStart
                val orbIcon = if (isNextOrb) Icons.Filled.SkipNext else Icons.Filled.SkipPrevious
                val orbScale = (0.35f + 0.65f * orbAppear) * orbPopScale
                val orbSlideShift = with(density) { 12.dp.toPx() } * (1f - orbAppear) * (if (isNextOrb) 1f else -1f)
                val orbAlpha = (orbAppear * 1.25f).coerceIn(0f, 1f) * (if (canTriggerDirection) 1f else 0.35f)
                val orbTint = if (isThresholdReached) {
                    accentPalette.primary
                } else {
                    contentColor.copy(alpha = if (isDarkTheme) 0.92f else 0.88f)
                }

                Box(
                    modifier = Modifier
                        .align(orbAlign)
                        .size(40.dp)
                        .graphicsLayer {
                            scaleX = orbScale
                            scaleY = orbScale
                            translationX = orbSlideShift
                            alpha = orbAlpha
                        }
                        .liquidGlassOpticalSurface(
                            cornerRadius = 100.dp,
                            variant = effectiveVariant,
                            isDarkTheme = isDarkTheme,
                            refractionScale = if (isThresholdReached) 1.45f else 1.15f
                        )
                        .background(
                            if (isThresholdReached) {
                                accentPalette.tintContainer
                            } else {
                                Color.Transparent
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = orbIcon,
                        contentDescription = null,
                        tint = orbTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

/**
 * Внутреннее содержимое мини-плеера (обложка, заголовок/артист, Play/Next, прогресс-бар).
 * Переиспользуется и в мини-плеере, и в верхней части растягивающейся капли LiquidGlassFullPlayerSheet
 * для бесшовного перехода без скачков и дублирования стекла.
 */
@Composable
internal fun LiquidGlassMiniPlayerRowContent(
    state: PlayerBarState,
    actions: PlayerBarActions,
    onExpand: () -> Unit,
    isDarkTheme: Boolean,
    contentColor: Color,
    subtitleColor: Color,
    internalParallaxX: Float = 0f,
    switchDirection: Int = 0,
    onNextButtonClick: (() -> Unit)? = actions.onNext,
    interactive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val coverBitmap = rememberCoverBitmap(state.coverUri, 200)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Анимация смены трека (обложка + название) с учётом направления свайпа/нажатия Next
            AnimatedContent(
                targetState = Triple(state.trackTitle, state.artistName, state.coverUri),
                transitionSpec = {
                    if (switchDirection != 0) {
                        val enterOffset: (Int) -> Int = { w ->
                            if (switchDirection < 0) w / 3 else -w / 3
                        }
                        val exitOffset: (Int) -> Int = { w ->
                            if (switchDirection < 0) -w / 3 else w / 3
                        }
                        (slideInHorizontally(
                            animationSpec = tween(260, easing = FastOutSlowInEasing),
                            initialOffsetX = enterOffset
                        ) + fadeIn(tween(220)) + scaleIn(
                            initialScale = 0.93f,
                            animationSpec = tween(240)
                        )) togetherWith (slideOutHorizontally(
                            animationSpec = tween(220, easing = FastOutSlowInEasing),
                            targetOffsetX = exitOffset
                        ) + fadeOut(tween(180)) + scaleOut(
                            targetScale = 0.93f,
                            animationSpec = tween(200)
                        ))
                    } else {
                        fadeIn(tween(300)) togetherWith fadeOut(tween(260))
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        translationX = internalParallaxX
                    }
            ) { (title, artist, _) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val accentPalette = LocalLiquidAccentPalette.current
                    // 🎨 Обложка альбома слева: тап по ней ставит на паузу / запускает трек
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .shadow(4.dp, RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        accentPalette.badgeGradientStart,
                                        accentPalette.badgeGradientEnd
                                    )
                                )
                            )
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable(
                                enabled = interactive,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = actions.onPlayPause
                            )
                            .pointerHoverIcon(PointerIcon.Hand),
                        contentAlignment = Alignment.Center
                    ) {
                        if (coverBitmap != null) {
                            Image(
                                bitmap = coverBitmap,
                                contentDescription = "Обложка трека (нажмите для паузы/воспроизведения)",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (state.isPlaying && !state.isPaused && interactive) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.25f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    NowPlayingIndicator(
                                        isPlaying = true,
                                        color = Color.White,
                                        maxHeight = 14.dp
                                    )
                                }
                            }
                        } else if (state.isPlaying && !state.isPaused && interactive) {
                            NowPlayingIndicator(
                                isPlaying = true,
                                color = Color.White,
                                maxHeight = 16.dp
                            )
                        } else if (state.isPaused) {
                            Icon(
                                imageVector = Icons.Filled.Pause,
                                contentDescription = "Пауза",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.MusicNote,
                                contentDescription = "Музыка",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // 📝 Название трека и артист
                    Column(
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(
                                enabled = interactive,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onExpand
                            )
                            .pointerHoverIcon(PointerIcon.Hand)
                    ) {
                        BouncingMarqueeText(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = contentColor
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            enableCopy = false
                        )
                        val displaySubtitle = artist.ifBlank { "Яндекс Музыка" }
                        val miniAiStatus = io.github.audiz.ai.rememberTrackAiStatus(state.trackId, state.artistIds)
                        val miniSourceStatus = io.github.audiz.censor.rememberTrackSourceStatus(
                            trackId = state.trackId,
                            title = state.trackTitle,
                            artist = state.artistName,
                            activeLocalMatch = state.activeLocalMatch
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = displaySubtitle,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = subtitleColor
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (miniAiStatus.hasAny) {
                                AiContentBadge(
                                    description = if (miniAiStatus.isAiTrack) {
                                        "Трек создан с помощью ИИ (Slopless)"
                                    } else {
                                        "ИИ-исполнитель (Slopless)"
                                    },
                                    onPlayerSurface = true,
                                    compact = true
                                )
                            }
                            if (miniSourceStatus.hasBadge) {
                                TrackSourceBadge(
                                    status = miniSourceStatus,
                                    onPlayerSurface = true,
                                    compact = true
                                )
                            }
                        }
                    }
                }
            }

            // 🔘 Кнопки Play/Pause и Next
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = actions.onPlayPause,
                    enabled = interactive,
                    modifier = Modifier
                        .size(46.dp)
                        .pointerHoverIcon(PointerIcon.Hand)
                ) {
                    Icon(
                        imageVector = if (state.isPlaying && !state.isPaused) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (state.isPlaying && !state.isPaused) "Пауза" else "Воспроизведение",
                        tint = contentColor,
                        modifier = Modifier.size(32.dp)
                    )
                }

                IconButton(
                    onClick = { onNextButtonClick?.invoke() },
                    enabled = interactive && actions.onNext != null,
                    modifier = Modifier
                        .size(42.dp)
                        .pointerHoverIcon(PointerIcon.Hand)
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = "Следующий",
                        tint = if (actions.onNext != null) contentColor.copy(alpha = if (isDarkTheme) 0.90f else 0.85f) else contentColor.copy(alpha = 0.25f),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        // ⏱ Тонкая встроенная полоска прогресса (2.5 dp) без рекомпозиций и layout-проходов
        val accentPalette = LocalLiquidAccentPalette.current
        val progressBg = if (isDarkTheme) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
        val progressFillColors = remember(isDarkTheme, accentPalette.primary) {
            if (isDarkTheme) {
                if (accentPalette.isAccentEnabled) {
                    listOf(accentPalette.primary.copy(alpha = 0.88f), accentPalette.primary)
                } else {
                    listOf(Color.White.copy(alpha = 0.85f), Color.White)
                }
            } else {
                listOf(accentPalette.primary.copy(alpha = 0.85f), accentPalette.primary)
            }
        }
        val positionProvider = actions.positionStateProvider
        val durationMs = state.durationMs
        val staticPosMs = state.currentPositionMs

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .height(2.5.dp)
        ) {
            val corner = CornerRadius(size.height * 0.5f, size.height * 0.5f)
            drawRoundRect(
                color = progressBg,
                size = size,
                cornerRadius = corner
            )
            if (!interactive) return@Canvas
            val posMs = positionProvider?.invoke() ?: staticPosMs
            val fraction = if (durationMs > 0L) (posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
            val fillW = size.width * fraction
            if (fillW > 0.5f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(colors = progressFillColors, startX = 0f, endX = fillW),
                    topLeft = Offset.Zero,
                    size = Size(fillW, size.height),
                    cornerRadius = corner
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
    }
}
