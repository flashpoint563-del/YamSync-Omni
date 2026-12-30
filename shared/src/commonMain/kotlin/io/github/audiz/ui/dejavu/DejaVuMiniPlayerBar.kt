package io.github.audiz.ui.dejavu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.audiz.ai.rememberTrackAiStatus
import io.github.audiz.censor.rememberTrackSourceStatus
import io.github.audiz.ui.AiContentBadge
import io.github.audiz.ui.AppDropdownMenu
import io.github.audiz.ui.TrackSourceBadge
import io.github.audiz.ui.BouncingMarqueeText
import io.github.audiz.ui.PlayerBarActions
import io.github.audiz.ui.PlayerBarState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.tanh

internal fun dejaVuPlayerReveal(morphProgress: Float, revealEnd: Float = 0.36f): Float {
    val reveal = (morphProgress / revealEnd).coerceIn(0f, 1f)
    return reveal * reveal * (3f - 2f * reveal)
}

/** Свёрнутый плеер с дисплеем, транспортом и жестами в одной полосе. */
@Composable
fun DejaVuMiniPlayerBar(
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
    val waveLabel = if (isThematicWave) "Волна · ${state.waveTitle}" else "Моя Волна"
    val playerTransition = LocalDejaVuPlayerTransition.current
    val latestStaticMorph by rememberUpdatedState(morphProgress)
    val readMorphProgress: () -> Float = { morphProgressProvider?.invoke() ?: latestStaticMorph }
    val isMorphing by remember(morphProgressProvider) { derivedStateOf { readMorphProgress() > 0.001f } }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val showBadges = maxWidth >= 350.dp
        WinampPanel(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { barWidthPx = it.width.toFloat() }
                .then(gestureModifier)
                .graphicsLayer {
                    val progress = readMorphProgress().coerceIn(0f, 1f)
                    val reveal = dejaVuPlayerReveal(progress)
                    alpha = 1f - reveal * reveal
                    translationX = visualOffsetX
                    if (playerTransition == null) {
                        translationY = -minOf(collapsedTravelPx, 24.dp.toPx()) * reveal
                    }
                },
            bevelWidth = 1.dp
        ) {
            val positionProvider = actions.positionStateProvider ?: { state.currentPositionMs }
            val isTrackPlaying = state.isPlaying && !state.isPaused
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.isTv && actions.onDevices != null) {
                    WinampSilverButton(
                        onClick = actions.onDevices,
                        enabled = !isMorphing,
                        modifier = Modifier.width(48.dp),
                        minHeight = 48.dp,
                        faceVerticalInset = 12.dp,
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(if (state.isStation) Icons.Filled.Speaker else Icons.Filled.Tv, "Устройства воспроизведения", modifier = Modifier.size(16.dp))
                    }
                }
                if (state.isWave) {
                    var waveMenuOpen by remember { mutableStateOf(false) }
                    Box {
                        WinampSilverButton(
                            onClick = {
                                if (isMorphing) return@WinampSilverButton
                                if (isThematicWave && actions.onResetWave != null) {
                                    waveMenuOpen = true
                                } else {
                                    actions.onOpenWaveThemes?.invoke() ?: onExpand()
                                }
                            },
                            modifier = Modifier.width(48.dp),
                            minHeight = 48.dp,
                            faceVerticalInset = 12.dp,
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Icon(Icons.Filled.Waves, contentDescription = waveLabel, modifier = Modifier.size(16.dp))
                        }
                        AppDropdownMenu(expanded = waveMenuOpen, onDismissRequest = { waveMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(waveLabel) },
                                onClick = {
                                    waveMenuOpen = false
                                    actions.onOpenWaveThemes?.invoke() ?: onExpand()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Сбросить тему Волны") },
                                onClick = {
                                    waveMenuOpen = false
                                    actions.onResetWave?.invoke()
                                }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable(
                            enabled = !isMorphing,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = "Развернуть плеер",
                            onClick = onExpand
                        )
                        .pointerHoverIcon(PointerIcon.Hand),
                    contentAlignment = Alignment.Center
                ) {
                    WinampLcdBox(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 4.dp),
                        bevelWidth = 1.dp,
                        showDotGrid = false
                    ) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 3.dp)) {
                            AnimatedContent(
                                targetState = state.trackTitle to state.artistName,
                                modifier = playerTransition?.anchor(
                                    Modifier.fillMaxWidth(), DejaVuTransitionPart.TITLE, expanded = false
                                ) ?: Modifier.fillMaxWidth(),
                                transitionSpec = {
                                    val direction = lastSwitchDirection
                                    if (direction == 0) {
                                        fadeIn(tween(160)) togetherWith fadeOut(tween(140))
                                    } else {
                                        val offset: (Int) -> Int = { width -> direction * width / 3 }
                                        (slideInHorizontally(tween(220, easing = FastOutSlowInEasing), offset) + fadeIn()) togetherWith
                                            (slideOutHorizontally(tween(180)) { -offset(it) } + fadeOut())
                                    }
                                },
                                label = "DejaVuWindowshadeTrack"
                            ) { (title, artist) ->
                                BouncingMarqueeText(
                                    text = if (artist.isBlank()) title else "$artist — $title",
                                    style = DejaVuTypography.LcdTicker,
                                    color = DejaVuColors.LcdGreenBright,
                                    enableCopy = false,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                WinampLedDot(active = isTrackPlaying, size = 4.dp)
                                Text(
                                    text = formatWinampTime(positionProvider().coerceAtLeast(0L)),
                                    modifier = playerTransition?.anchor(
                                        Modifier, DejaVuTransitionPart.TIME, expanded = false
                                    ) ?: Modifier,
                                    style = DejaVuTypography.LcdBadge,
                                    color = DejaVuColors.LcdGreenMuted,
                                    maxLines = 1
                                )
                                if (showBadges) {
                                    val aiStatus = rememberTrackAiStatus(state.trackId, state.artistIds)
                                    if (aiStatus.isAiTrack || aiStatus.isAiArtist) {
                                        AiContentBadge(
                                            description = if (aiStatus.isAiTrack) "Трек создан с помощью ИИ" else "ИИ-исполнитель",
                                            compact = true
                                        )
                                    }
                                    val sourceStatus = rememberTrackSourceStatus(
                                        trackId = state.trackId,
                                        title = state.trackTitle,
                                        artist = state.artistName,
                                        activeLocalMatch = state.activeLocalMatch
                                    )
                                    if (sourceStatus.hasBadge) TrackSourceBadge(status = sourceStatus, compact = true)
                                }
                            }
                        }
                    }
                }

                WinampSilverButton(
                    onClick = {
                        if (isMorphing) return@WinampSilverButton
                        lastSwitchDirection = 1
                        switchTriggerSeq++
                        actions.onPrev?.invoke()
                    },
                    enabled = actions.onPrev != null && !state.isPrevLoading,
                    minHeight = 48.dp,
                    faceVerticalInset = 12.dp,
                    contentPadding = PaddingValues(0.dp),
                    modifier = (playerTransition?.anchor(
                        Modifier.width(48.dp), DejaVuTransitionPart.PREVIOUS, expanded = false
                    ) ?: Modifier.width(48.dp)).semantics {
                        contentDescription = "Предыдущий трек"
                }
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

                WinampSilverButton(
                    onClick = { if (!isMorphing) actions.onPlayPause() },
                    enabled = !state.isPlayLoading,
                    pressedHighlight = isTrackPlaying,
                    minHeight = 48.dp,
                    faceVerticalInset = 12.dp,
                    contentPadding = PaddingValues(0.dp),
                    modifier = (playerTransition?.anchor(
                        Modifier.width(48.dp), DejaVuTransitionPart.PLAY, expanded = false
                    ) ?: Modifier.width(48.dp)).semantics {
                        contentDescription = if (isTrackPlaying) "Пауза" else "Воспроизвести"
                }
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
                        if (isMorphing) return@WinampSilverButton
                        lastSwitchDirection = -1
                        switchTriggerSeq++
                        actions.onNext?.invoke()
                    },
                    enabled = actions.onNext != null && !state.isNextLoading,
                    minHeight = 48.dp,
                    faceVerticalInset = 12.dp,
                    contentPadding = PaddingValues(0.dp),
                    modifier = (playerTransition?.anchor(
                        Modifier.width(48.dp), DejaVuTransitionPart.NEXT, expanded = false
                    ) ?: Modifier.width(48.dp)).semantics {
                        contentDescription = "Следующий трек"
                }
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

            Box(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp)
                    .drawBehind {
                        val duration = state.durationMs
                        if (duration > 0L) {
                            val fraction = (positionProvider().toFloat() / duration).coerceIn(0f, 1f)
                            drawRect(DejaVuColors.BrassMid, Offset.Zero, Size(size.width * fraction, size.height))
                        }
                    }
            )
        }

        // Боковой индикатор свайпа трека (⏮ / ⏭)
        val orbAppear = (abs(visualOffsetX) / with(density) { 24.dp.toPx() }).coerceIn(0f, 1f)
        if (!isMorphing && orbAppear > 0.05f) {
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
