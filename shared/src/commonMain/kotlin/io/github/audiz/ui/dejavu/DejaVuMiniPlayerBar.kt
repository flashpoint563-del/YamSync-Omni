package io.github.audiz.ui.dejavu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.ai.rememberTrackAiStatus
import io.github.audiz.censor.rememberTrackSourceStatus
import io.github.audiz.ui.AiContentBadge
import io.github.audiz.ui.TrackSourceBadge
import io.github.audiz.ui.BouncingMarqueeText
import io.github.audiz.ui.PlayerBarActions
import io.github.audiz.ui.PlayerBarState
import io.github.audiz.ui.rememberCoverBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.tanh

private fun fadeProgress(x: Float): Float {
    val t = (x / 0.14f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * 📼 Мобильный мини-плеер Deja Vu (Winamp Windowshade):
 * - Чёткий металлический корпус с 3D-фаской и тонкой LCD-полосой прогресса сверху.
 * - Инсет-LCD дисплей с бегущей строкой, таймером и 5-полосным мини-спектром.
 * - Три контрастные серебристые 3D-кнопки (⏮, ⏯, ⏭) и поддержка всех свайпов (вверх — развернуть, влево/вправо — трек).
 */
@Composable
fun DejaVuMiniPlayerBar(
    state: PlayerBarState,
    actions: PlayerBarActions,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    morphProgress: Float = 0f,
    morphProgressProvider: (() -> Float)? = null,
    @Suppress("UNUSED_PARAMETER") collapsedTravelPx: Float = 0f
) {
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    val currentActions by rememberUpdatedState(actions)
    val currentOnExpand by rememberUpdatedState(onExpand)

    val rawDragXAnim = remember { Animatable(0f) }
    var barWidthPx by remember { mutableFloatStateOf(0f) }
    var lastSwitchDirection by remember { mutableIntStateOf(0) }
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

    val thresholdPx = max(barWidthPx * 0.19f, with(density) { 68.dp.toPx() })
    val rawDragX = rawDragXAnim.value
    val canTriggerDirection = when {
        rawDragX < 0f -> actions.onNext != null
        rawDragX > 0f -> actions.onPrev != null
        else -> true
    }

    val maxPullPx = with(density) { (if (canTriggerDirection) 44.dp else 18.dp).toPx() }
    val visualOffsetX = if (rawDragX != 0f) {
        maxPullPx * tanh((rawDragX / (maxPullPx * 1.65f)).toDouble()).toFloat()
    } else 0f
    val isThresholdReached = rawDragX != 0f && abs(rawDragX) >= thresholdPx && canTriggerDirection

    val gestureModifier = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val pointerId = down.id
            var totalX = 0f
            var totalY = 0f
            var dragDirection = 0 // 0 = undecided, 1 = horizontal track swipe, 2 = vertical expand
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
                            animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium)
                        )
                    }
                } else if (finalRawX >= activeThreshold && currentActions.onPrev != null) {
                    lastSwitchDirection = 1
                    switchTriggerSeq++
                    currentActions.onPrev?.invoke()
                    coroutineScope.launch {
                        rawDragXAnim.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium)
                        )
                    }
                } else {
                    coroutineScope.launch {
                        rawDragXAnim.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow)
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

    val isThematicWave = state.isWave && !state.waveTitle.isNullOrBlank() && !state.waveTitle.equals("Моя Волна", ignoreCase = true)
    val waveLabel = if (isThematicWave) "ВОЛНА // ${state.waveTitle.uppercase()}" else "МОЯ ВОЛНА // STREAM"

    val latestStaticMorph by rememberUpdatedState(morphProgress)
    val readMorphProgress: () -> Float = { morphProgressProvider?.invoke() ?: latestStaticMorph }
    val isHiddenForMorph by remember { derivedStateOf { readMorphProgress() > 0.001f } }

    Column(modifier = modifier.fillMaxWidth()) {
        // Волна / тематический тюнер, пристыкованный козырьком сверху мини-плеера
        AnimatedVisibility(
            visible = state.isWave,
            enter = fadeIn(tween(220)) + expandVertically(expandFrom = Alignment.Bottom),
            exit = fadeOut(tween(180)) + shrinkVertically(shrinkTowards = Alignment.Bottom)
        ) {
            val visorShape = RoundedCornerShape(
                topStart = DejaVuShapes.WindowCorner,
                topEnd = DejaVuShapes.WindowCorner
            )
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        val mp = readMorphProgress()
                        val capsuleAlpha = 1f - fadeProgress(mp)
                        translationX = visualOffsetX
                        translationY = 0f
                        alpha = capsuleAlpha
                    }
                    .wrapContentWidth()
                    .clip(visorShape)
                    .winampOutsetBevel(bevelWidth = 1.5.dp, surfaceColor = DejaVuColors.ChassisElevated)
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(
                        start = 8.dp,
                        end = if (isThematicWave && actions.onResetWave != null) 6.dp else 8.dp,
                        top = 4.dp,
                        bottom = 4.dp
                    )
                ) {
                    WinampLedDot(active = state.isPlaying && !state.isPaused, size = 6.dp)
                    Icon(
                        imageVector = Icons.Filled.Waves,
                        contentDescription = null,
                        tint = DejaVuColors.LcdAmber,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = waveLabel,
                        style = DejaVuTypography.LcdBadge,
                        color = DejaVuColors.LcdGreenBright,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 220.dp)
                    )
                    if (isThematicWave && actions.onResetWave != null) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(DejaVuShapes.ControlShape)
                                .winampSilverBevel(pressed = false, bevelWidth = 1.dp)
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
                                tint = DejaVuColors.SilverGlyph,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isNarrow = maxWidth < 340.dp
            val showInlineMiniSpectrum = maxWidth >= 330.dp

            // Основной блок Windowshade
            WinampPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { barWidthPx = it.width.toFloat() }
                    .then(gestureModifier)
                    .graphicsLayer {
                        alpha = if (isHiddenForMorph) 0f else 1f
                        translationX = visualOffsetX
                    }
                    .clickable(
                        enabled = !isHiddenForMorph,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onExpand
                    )
                    .pointerHoverIcon(PointerIcon.Hand),
                elevated = false,
                bevelWidth = 1.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // Тонкая LCD-канавка прогресса сверху
                    val positionProvider = actions.positionStateProvider ?: { state.currentPositionMs }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .winampInsetLcd(bevelWidth = 0.8.dp, showDotGrid = false)
                            .drawBehind {
                                val pos = positionProvider().coerceAtLeast(0L)
                                val dur = state.durationMs
                                val frac = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
                                val w = (size.width - 2.dp.toPx()).coerceAtLeast(0f) * frac
                                if (w > 1f) {
                                    drawRect(
                                        color = DejaVuColors.LcdGreenBright,
                                        topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                                        size = Size(w, (size.height - 2.dp.toPx()).coerceAtLeast(1f))
                                    )
                                }
                            }
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Левое окошко: обложка в инсет-рамке (тап ставит паузу/воспроизведение)
                        val coverBitmap = rememberCoverBitmap(state.coverUri, 200)
                        WinampLcdBox(
                            modifier = Modifier
                                .size(46.dp)
                                .clickable(
                                    enabled = !isHiddenForMorph,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = actions.onPlayPause
                                )
                                .pointerHoverIcon(PointerIcon.Hand),
                            showDotGrid = false
                        ) {
                            if (coverBitmap != null) {
                                Image(
                                    bitmap = coverBitmap,
                                    contentDescription = "Обложка трека",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(1.5.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MusicNote,
                                        contentDescription = null,
                                        tint = DejaVuColors.LcdGreen,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        // Центральный LCD-экран Windowshade с анимацией смены трека
                        val aiStatus = rememberTrackAiStatus(state.trackId, state.artistIds)
                        val sourceStatus = rememberTrackSourceStatus(
                            trackId = state.trackId,
                            title = state.trackTitle,
                            artist = state.artistName,
                            activeLocalMatch = state.activeLocalMatch
                        )
                        AnimatedContent(
                            targetState = Triple(state.trackTitle, state.artistName, state.coverUri),
                            transitionSpec = {
                                if (lastSwitchDirection != 0) {
                                    val enterOffset: (Int) -> Int = { w -> if (lastSwitchDirection < 0) w / 3 else -w / 3 }
                                    val exitOffset: (Int) -> Int = { w -> if (lastSwitchDirection < 0) -w / 3 else w / 3 }
                                    (slideInHorizontally(tween(240, easing = FastOutSlowInEasing), enterOffset) + fadeIn(tween(200))) togetherWith
                                        (slideOutHorizontally(tween(200, easing = FastOutSlowInEasing), exitOffset) + fadeOut(tween(180)))
                                } else {
                                    fadeIn(tween(250)) togetherWith fadeOut(tween(220))
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { (title, artist, _) ->
                            val tickerText = if (artist.isNotBlank()) "$artist - $title" else title
                            val isTrackPlaying = state.isPlaying && !state.isPaused
                            val livePosMs = (actions.positionStateProvider?.invoke() ?: state.currentPositionMs).coerceAtLeast(0L)
                            val timeLabel = if (state.durationMs > 0L) {
                                "${formatWinampTime(livePosMs)}/${formatWinampTime(state.durationMs)}"
                            } else {
                                formatWinampTime(livePosMs)
                            }
                            val statusType = when {
                                isTrackPlaying -> WinampGlyphType.PLAY
                                state.isPaused -> WinampGlyphType.PAUSE
                                else -> WinampGlyphType.STOP
                            }
                            val statusColor = when {
                                isTrackPlaying -> DejaVuColors.LcdGreenBright
                                state.isPaused -> DejaVuColors.LcdAmber
                                else -> DejaVuColors.LcdGreenMuted
                            }
                            val timeColor = when {
                                isTrackPlaying -> DejaVuColors.LcdGreenBright
                                state.isPaused -> DejaVuColors.LcdGreen
                                else -> DejaVuColors.LcdGreenMuted
                            }

                            WinampLcdBox(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp),
                                showDotGrid = true
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (showInlineMiniSpectrum) {
                                        WinampMiniSpectrum(
                                            isPlaying = isTrackPlaying,
                                            modifier = Modifier.size(width = 24.dp, height = 34.dp)
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        BouncingMarqueeText(
                                            text = tickerText,
                                            style = DejaVuTypography.LcdTicker.copy(fontSize = 12.5.sp),
                                            color = DejaVuColors.LcdGreenBright,
                                            enableCopy = false,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Canvas(modifier = Modifier.size(8.5.dp)) {
                                                    val s = minOf(size.width, size.height)
                                                    when (statusType) {
                                                        WinampGlyphType.PLAY -> {
                                                            val path = Path().apply {
                                                                moveTo(0f, 0f)
                                                                lineTo(s, s / 2f)
                                                                lineTo(0f, s)
                                                                close()
                                                            }
                                                            drawPath(path, color = statusColor)
                                                        }
                                                        WinampGlyphType.PAUSE -> {
                                                            val barW = (s * 0.32f).coerceAtLeast(1.5f)
                                                            drawRect(
                                                                color = statusColor,
                                                                topLeft = Offset(s * 0.10f, 0f),
                                                                size = Size(barW, s)
                                                            )
                                                            drawRect(
                                                                color = statusColor,
                                                                topLeft = Offset(s * 0.58f, 0f),
                                                                size = Size(barW, s)
                                                            )
                                                        }
                                                        else -> {
                                                            drawRect(
                                                                color = statusColor,
                                                                topLeft = Offset.Zero,
                                                                size = Size(s, s)
                                                            )
                                                        }
                                                    }
                                                }
                                                Text(
                                                    text = timeLabel,
                                                    style = DejaVuTypography.LcdBadge.copy(fontSize = 10.5.sp),
                                                    color = timeColor,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                                if (aiStatus.isAiTrack || aiStatus.isAiArtist) {
                                                    AiContentBadge(
                                                        description = if (aiStatus.isAiTrack) "Трек создан с помощью ИИ" else "ИИ-исполнитель",
                                                        compact = true
                                                    )
                                                }
                                                if (sourceStatus.hasBadge) {
                                                    TrackSourceBadge(
                                                        status = sourceStatus,
                                                        compact = true
                                                    )
                                                }
                                            }
                                            state.bitrate?.takeIf { it > 0 }?.let { kbps ->
                                                Text(
                                                    text = "${kbps}k",
                                                    style = DejaVuTypography.LcdBadge.copy(fontSize = 10.sp),
                                                    color = DejaVuColors.LcdGreen,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Правые серебристые кнопки транспорта Winamp
                        val btnWidth = if (isNarrow) 34.dp else 38.dp
                        val btnHeight = 44.dp
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            WinampSilverButton(
                                onClick = {
                                    lastSwitchDirection = 1
                                    switchTriggerSeq++
                                    actions.onPrev?.invoke()
                                },
                                enabled = !isHiddenForMorph && actions.onPrev != null && !state.isPrevLoading,
                                minHeight = btnHeight,
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(width = btnWidth, height = btnHeight)
                            ) {
                                if (state.isPrevLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = DejaVuColors.SilverGlyph,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    WinampTransportGlyph(
                                        type = WinampGlyphType.PREV,
                                        size = 16.dp
                                    )
                                }
                            }

                            val isTrackPlaying = state.isPlaying && !state.isPaused
                            WinampSilverButton(
                                onClick = actions.onPlayPause,
                                enabled = !isHiddenForMorph && !state.isPlayLoading,
                                pressedHighlight = isTrackPlaying,
                                minHeight = btnHeight,
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(width = btnWidth, height = btnHeight)
                            ) {
                                if (state.isPlayLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = DejaVuColors.SilverGlyph,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    WinampTransportGlyph(
                                        type = if (isTrackPlaying) WinampGlyphType.PAUSE else WinampGlyphType.PLAY,
                                        activeFillColor = if (isTrackPlaying) Color(0xFF198736) else null,
                                        size = 18.dp
                                    )
                                }
                            }

                            WinampSilverButton(
                                onClick = {
                                    lastSwitchDirection = -1
                                    switchTriggerSeq++
                                    actions.onNext?.invoke()
                                },
                                enabled = !isHiddenForMorph && actions.onNext != null && !state.isNextLoading,
                                minHeight = btnHeight,
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(width = btnWidth, height = btnHeight)
                            ) {
                                if (state.isNextLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = DejaVuColors.SilverGlyph,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    WinampTransportGlyph(
                                        type = WinampGlyphType.NEXT,
                                        size = 16.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Боковой индикатор свайпа трека (⏮ / ⏭)
            val orbAppear = (abs(visualOffsetX) / with(density) { 24.dp.toPx() }).coerceIn(0f, 1f)
            if (!isHiddenForMorph && orbAppear > 0.05f) {
                val isNext = visualOffsetX < 0f
                val align = if (isNext) Alignment.CenterEnd else Alignment.CenterStart
                Box(
                    modifier = Modifier
                        .align(align)
                        .size(38.dp)
                        .graphicsLayer { alpha = orbAppear * (if (canTriggerDirection) 1f else 0.35f) }
                        .clip(DejaVuShapes.ControlShape)
                        .winampSilverBevel(pressed = isThresholdReached, bevelWidth = 1.5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    WinampTransportGlyph(
                        type = if (isNext) WinampGlyphType.NEXT else WinampGlyphType.PREV,
                        activeFillColor = if (isThresholdReached) Color(0xFF198736) else null,
                        size = 18.dp
                    )
                }
            }
        }
    }
}
