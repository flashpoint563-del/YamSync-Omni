package io.github.audiz.ui.dejavu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.ai.rememberTrackAiStatus
import io.github.audiz.dsp.EqualizerEngine
import io.github.audiz.loadAppConfig
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.TrackOrigin
import io.github.audiz.player.PlaybackQueueManager
import io.github.audiz.saveAppConfig
import io.github.audiz.censor.rememberTrackSourceStatus
import io.github.audiz.ui.AiContentBadge
import io.github.audiz.ui.TrackSourceBadge
import io.github.audiz.ui.AppDropdownMenu
import io.github.audiz.ui.BackHandler
import io.github.audiz.ui.PlayerBarActions
import io.github.audiz.ui.PlayerBarState
import io.github.audiz.ui.RepeatMode3
import io.github.audiz.ui.SyncedLyricsPanel
import io.github.audiz.ui.rememberCoverBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

enum class DejaVuPlayerTab(val code: String) {
    ART("ART"),
    EQ("EQ"),
    PL("PL"),
    TXT("TXT")
}

/**
 * 🎛️ Полноэкранный мобильный плеер Deja Vu (Winamp Mobile Rack):
 * - Верхний цельный модуль Winamp Main (шапка, контекст волны/плейлиста, LCD-таймер, битрейт,
 *   25-полосный спектр, бегущая строка, латунный POSBAR, 4-кнопочная транспортная дека и LED-тумблеры).
 * - Нижний состыкованный модуль с вкладками [ ART ] [ EQ ] [ PL ] [ TXT ] без дублирующих шапок.
 * - Сворачивание свайпом вниз работает на всём верхнем модуле, панели вкладок, обложке [ ART ],
 *   а также при потягивании вниз с верхней границы списков [ PL ] и [ TXT ].
 */
@Composable
fun DejaVuFullPlayerSheet(
    state: PlayerBarState,
    actions: PlayerBarActions,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initialYOffsetPx: Float = 0f,
    enableBackHandler: Boolean = true,
    morphProgress: Float = 1f,
    morphProgressProvider: (() -> Float)? = null,
    queueTracks: List<FullTrackInfo> = emptyList(),
    onSelectQueueTrack: ((FullTrackInfo) -> Unit)? = null
) {
    BackHandler(enabled = enableBackHandler, onBack = onDismiss)

    val coroutineScope = rememberCoroutineScope()
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val animatedOffsetY = remember { Animatable(initialYOffsetPx) }

    LaunchedEffect(initialYOffsetPx) {
        if (initialYOffsetPx > 0f) {
            animatedOffsetY.snapTo(initialYOffsetPx)
        } else if (animatedOffsetY.value > 0f) {
            animatedOffsetY.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
        }
    }

    val currentActions by rememberUpdatedState(actions)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    fun handleVerticalDragStep(deltaY: Float) {
        if (currentActions.onDragExpandMobilePlayer != null) {
            currentActions.onDragExpandMobilePlayer?.invoke(deltaY)
        } else if (deltaY > 0f || dragOffsetY > 0f) {
            dragOffsetY = (dragOffsetY + deltaY).coerceAtLeast(0f)
        }
    }

    fun handleVerticalDragFinish(velocityY: Float) {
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
    }

    fun handleVerticalDragCancel(velocityY: Float) {
        if (currentActions.onDragExpandEndWithVelocity != null) {
            currentActions.onDragExpandEndWithVelocity?.invoke(velocityY)
        } else if (currentActions.onDragExpandEnd != null) {
            currentActions.onDragExpandEnd?.invoke()
        } else {
            dragOffsetY = 0f
        }
    }

    val dismissDragModifier = Modifier.pointerInput(Unit) {
        val velocityTracker = VelocityTracker()
        detectVerticalDragGestures(
            onDragStart = { velocityTracker.resetTracking() },
            onVerticalDrag = { change, dragAmount ->
                velocityTracker.addPosition(change.uptimeMillis, change.position)
                if (currentActions.onDragExpandMobilePlayer != null || dragAmount > 0f || dragOffsetY > 0f) {
                    handleVerticalDragStep(dragAmount)
                    change.consume()
                }
            },
            onDragEnd = {
                handleVerticalDragFinish(velocityTracker.calculateVelocity().y)
            },
            onDragCancel = {
                handleVerticalDragCancel(velocityTracker.calculateVelocity().y)
            }
        )
    }

    var isNestedPullDismissing by remember { mutableStateOf(false) }
    val pullDownDismissConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (isNestedPullDismissing && source == NestedScrollSource.UserInput && available.y != 0f) {
                    handleVerticalDragStep(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && consumed.y == 0f) {
                    isNestedPullDismissing = true
                    handleVerticalDragStep(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (isNestedPullDismissing) {
                    isNestedPullDismissing = false
                    handleVerticalDragFinish(available.y)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (isNestedPullDismissing) {
                    isNestedPullDismissing = false
                    handleVerticalDragFinish(available.y)
                }
                return Velocity.Zero
            }
        }
    }

    val latestStaticMorph by rememberUpdatedState(morphProgress)
    val readProgress: () -> Float = remember(morphProgressProvider) {
        { (morphProgressProvider?.invoke() ?: latestStaticMorph).coerceIn(0f, 1f) }
    }

    val eqState by EqualizerEngine.state.collectAsState()
    var activeTab by remember {
        mutableStateOf(if (state.isLyricsVisible) DejaVuPlayerTab.TXT else DejaVuPlayerTab.ART)
    }
    LaunchedEffect(state.isLyricsVisible) {
        if (state.isLyricsVisible && activeTab != DejaVuPlayerTab.TXT) {
            activeTab = DejaVuPlayerTab.TXT
        } else if (!state.isLyricsVisible && activeTab == DejaVuPlayerTab.TXT) {
            activeTab = DejaVuPlayerTab.ART
        }
    }
    LaunchedEffect(activeTab) {
        if (isNestedPullDismissing) {
            isNestedPullDismissing = false
            handleVerticalDragCancel(0f)
        }
    }

    fun selectTab(tab: DejaVuPlayerTab) {
        if (tab == DejaVuPlayerTab.TXT && !state.isLyricsVisible) {
            actions.onToggleLyrics?.invoke()
        } else if (tab != DejaVuPlayerTab.TXT && state.isLyricsVisible) {
            actions.onToggleLyrics?.invoke()
        }
        activeTab = tab
    }

    var showRemainingTime by remember { mutableStateOf(false) }
    var scrubPreviewPositionMs by remember(state.trackId, state.durationMs) { mutableStateOf<Long?>(null) }
    var visualizerMode by remember {
        mutableStateOf(
            loadAppConfig("dejavu_visualizer_mode")?.let { saved ->
                WinampVisualizerMode.entries.firstOrNull { it.name == saved }
            } ?: WinampVisualizerMode.SPECTRUM
        )
    }

    val isTrackPlaying = state.isPlaying && !state.isPaused
    val aiStatus = rememberTrackAiStatus(state.trackId, state.artistIds)

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val fullHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val isNarrow = maxWidth < 360.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = readProgress()
                    val slideY = if (p < 0.999f) (1f - p) * fullHeightPx else 0f
                    translationY = slideY + dragOffsetY + animatedOffsetY.value
                }
                .background(DejaVuColors.ChassisDeep)
                .pointerInput(Unit) {
                    // Поглощаем сквозные касания, чтобы не срабатывали клики под шторкой
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent()
                        }
                    }
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(
                        start = if (isNarrow) 8.dp else 10.dp,
                        end = if (isNarrow) 8.dp else 10.dp,
                        top = 6.dp,
                        bottom = 18.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // ==================================================
                // 1. ВЕРХНИЙ ЕДИНЫЙ БЛОК WINAMP MAIN (Шапка + Контекст + LCD + Дека)
                // ==================================================
                WinampPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(dismissDragModifier),
                    bevelWidth = 1.5.dp
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val titleBarHeight = 36.dp
                        val titleButtonSize = 26.dp
                        val titleTouchWidth = 36.dp
                        WinampTitleBar(
                            title = "OMNI",
                            barHeight = titleBarHeight,
                            actionButtonSize = titleButtonSize,
                            actionTouchWidth = titleTouchWidth,
                            minimizeIconSize = 19.dp,
                            onMinimize = onDismiss,
                            trailingContent = {
                                if (actions.onOpenSleepTimer != null) {
                                    WinampTitleIconButton(
                                        onClick = { actions.onOpenSleepTimer.invoke() },
                                        contentDescription = "Таймер сна",
                                        buttonSize = titleButtonSize,
                                        touchWidth = titleTouchWidth,
                                        touchHeight = titleBarHeight
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Bedtime,
                                            contentDescription = "Таймер сна",
                                            tint = if (state.isSleepTimerActive) Color(0xFFB36B00) else DejaVuColors.SilverGlyph,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                if (actions.onConfigClick != null) {
                                    WinampTitleIconButton(
                                        onClick = { actions.onConfigClick.invoke() },
                                        contentDescription = "Настройки",
                                        buttonSize = titleButtonSize,
                                        touchWidth = titleTouchWidth,
                                        touchHeight = titleBarHeight
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Settings,
                                            contentDescription = "Настройки",
                                            tint = DejaVuColors.SilverGlyph,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        )

                        // Полоса контекста волны / плейлиста
                        val isThematicWave = state.isWave && !state.waveTitle.isNullOrBlank() && !state.waveTitle.equals("Моя Волна", ignoreCase = true)
                        val contextLabel = when {
                            isThematicWave -> "ВОЛНА · ${state.waveTitle}"
                            state.isWave -> "МОЯ ВОЛНА"
                            !state.playlistTitle.isNullOrBlank() -> state.playlistTitle
                            else -> "ВОСПРОИЗВЕДЕНИЕ"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(DejaVuColors.ChassisPressed)
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (state.isWave && actions.onOpenWaveThemes != null) {
                                            Modifier
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                    onClick = { actions.onOpenWaveThemes.invoke() }
                                                )
                                                .pointerHoverIcon(PointerIcon.Hand)
                                        } else Modifier
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                WinampLedDot(
                                    active = isTrackPlaying,
                                    activeColor = if (state.isWave) DejaVuColors.LcdAmber else DejaVuColors.LedGreenOn,
                                    glowColor = if (state.isWave) DejaVuColors.LedAmberGlow else DejaVuColors.LedGreenGlow,
                                    size = 6.dp
                                )
                                if (state.isWave) {
                                    Icon(
                                        imageVector = Icons.Filled.Waves,
                                        contentDescription = null,
                                        tint = DejaVuColors.LcdAmber,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                                Text(
                                    text = contextLabel.uppercase(),
                                    style = DejaVuTypography.LcdBadge,
                                    color = if (state.isWave) DejaVuColors.LcdAmber else DejaVuColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (isThematicWave && actions.onResetWave != null) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(DejaVuShapes.ControlShape)
                                        .winampSilverBevel(pressed = false, bevelWidth = 1.dp)
                                        .clickable { actions.onResetWave.invoke() }
                                        .pointerHoverIcon(PointerIcon.Hand),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Сбросить тему волны",
                                        tint = DejaVuColors.SilverGlyph,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }

                        // Тонкая разделительная фаска между контекстной полосой и LCD-декой
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DejaVuColors.BevelDeepShadow))
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DejaVuColors.BevelSoftLight))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 7.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .winampInnerGroove(bevelWidth = 1.dp)
                                    .padding(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                // 1A. Единый LCD-дисплей (7-сегментный таймер + 25-полосный спектр)
                                val posProvider = actions.positionStateProvider ?: { state.currentPositionMs }
                                val displayPosMs = scrubPreviewPositionMs ?: posProvider().coerceAtLeast(0L)

                                WinampLcdBox(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(if (isNarrow) 80.dp else 86.dp),
                                    showDotGrid = true
                                ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(0.42f)
                                            .fillMaxHeight(),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = when {
                                                isTrackPlaying -> "PLAY"
                                                state.isPaused -> "PAUSE"
                                                else -> "STOP"
                                            },
                                            style = DejaVuTypography.LcdBadge.copy(fontSize = 10.sp),
                                            color = if (isTrackPlaying) DejaVuColors.LcdGreen else DejaVuColors.LcdAmber
                                        )

                                        WinampLcdTimer(
                                            positionMs = displayPosMs,
                                            durationMs = state.durationMs,
                                            isPlaying = state.isPlaying,
                                            isPaused = state.isPaused,
                                            showRemaining = showRemainingTime,
                                            onToggleMode = { showRemainingTime = !showRemainingTime },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f)
                                        )
                                    }

                                    Column(
                                        modifier = Modifier
                                            .weight(0.58f)
                                            .fillMaxHeight(),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        val isDspEnabled = eqState.viperBassEnabled || eqState.dynBassEnabled
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = if (state.isSleepTimerActive) Arrangement.SpaceBetween else Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (state.isSleepTimerActive) {
                                                WinampLcdSleepTimer(
                                                    remainingSeconds = state.sleepTimerRemainingSeconds,
                                                    waitingForTrackEnd = state.sleepTimerWaitingForTrackEnd,
                                                    onClick = actions.onOpenSleepTimer
                                                )
                                            }
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                // Фиксированный слот под DSP OFF/ON
                                                Box(
                                                    modifier = Modifier
                                                        .clickable { actions.onOpenEqualizer?.invoke() }
                                                        .pointerHoverIcon(PointerIcon.Hand),
                                                    contentAlignment = Alignment.CenterStart
                                                ) {
                                                    Text(
                                                        text = "DSP OFF",
                                                        style = DejaVuTypography.LcdBadge.copy(fontSize = 9.5.sp),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.alpha(0f)
                                                    )
                                                    Text(
                                                        text = if (isDspEnabled) "DSP ON" else "DSP OFF",
                                                        style = DejaVuTypography.LcdBadge.copy(
                                                            fontSize = 9.5.sp,
                                                            shadow = if (isDspEnabled) {
                                                                Shadow(
                                                                    color = DejaVuColors.LcdAmber.copy(alpha = 0.65f),
                                                                    offset = Offset.Zero,
                                                                    blurRadius = 8f
                                                                )
                                                            } else null
                                                        ),
                                                        color = if (isDspEnabled) DejaVuColors.LcdAmber else DejaVuColors.LcdGreenDim,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }

                                                // Фиксированный слот под EQ OFF/ON
                                                Box(
                                                    modifier = Modifier
                                                        .clickable { selectTab(DejaVuPlayerTab.EQ) }
                                                        .pointerHoverIcon(PointerIcon.Hand),
                                                    contentAlignment = Alignment.CenterStart
                                                ) {
                                                    Text(
                                                        text = "EQ OFF",
                                                        style = DejaVuTypography.LcdBadge.copy(fontSize = 9.5.sp),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.alpha(0f)
                                                    )
                                                    Text(
                                                        text = if (eqState.isEnabled) "EQ ON" else "EQ OFF",
                                                        style = DejaVuTypography.LcdBadge.copy(
                                                            fontSize = 9.5.sp,
                                                            shadow = if (eqState.isEnabled) {
                                                                Shadow(
                                                                    color = DejaVuColors.LcdAmber.copy(alpha = 0.65f),
                                                                    offset = Offset.Zero,
                                                                    blurRadius = 8f
                                                                )
                                                            } else null
                                                        ),
                                                        color = if (eqState.isEnabled) DejaVuColors.LcdAmber else DejaVuColors.LcdGreenDim,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }

                                        WinampSpectrumCanvas(
                                            isPlaying = isTrackPlaying,
                                            showPeakCaps = true,
                                            mode = visualizerMode,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f)
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                    onClick = {
                                                        val next = when (visualizerMode) {
                                                            WinampVisualizerMode.SPECTRUM -> WinampVisualizerMode.OSCILLOSCOPE
                                                            WinampVisualizerMode.OSCILLOSCOPE -> WinampVisualizerMode.OFF
                                                            WinampVisualizerMode.OFF -> WinampVisualizerMode.SPECTRUM
                                                        }
                                                        visualizerMode = next
                                                        saveAppConfig("dejavu_visualizer_mode", next.name)
                                                    }
                                                )
                                                .pointerHoverIcon(PointerIcon.Hand)
                                        )
                                    }
                                }
                            }

                            // 1B. Бегущая строка трека + длительность
                            val tickerText = if (state.artistName.isNotBlank()) {
                                "${state.artistName} — ${state.trackTitle}"
                            } else {
                                state.trackTitle
                            }
                            val durLabel = if (state.durationMs > 0L) formatWinampTime(state.durationMs) else null
                            WinampMarqueeLcd(
                                text = tickerText,
                                durationText = durLabel,
                                onClick = if (state.hasTrackCandidate && actions.onOpenAlbum != null) {
                                    { actions.onOpenAlbum.invoke() }
                                } else null,
                                modifier = Modifier.fillMaxWidth()
                            )

                            // 1B-2. Инсет-окошки телеметрии Winamp: жёстко фиксированные окна под kbps (4), kHz (3), формат (4), ИИ + mono / STEREO
                            val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.35f)
                            val kbpsText = state.bitrate?.takeIf { it > 0 }?.toString()?.take(4) ?: "---"
                            val khzText = state.sampleRateHz?.takeIf { it > 0 }?.let { (it / 1000).toString().take(3) } ?: "--"
                            val formatText = state.audioFormat
                                ?.trim()
                                ?.takeIf { it.isNotEmpty() }
                                ?.uppercase()
                                ?.take(4)
                                ?: "---"
                            val isAiMarked = aiStatus.isAiTrack || aiStatus.isAiArtist
                            val isMonoActive = state.hasTrackCandidate && state.channelCount == 1
                            val isStereoActive = state.hasTrackCandidate && (state.channelCount ?: 0) >= 2
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    WinampLcdBox(
                                        showDotGrid = false,
                                        bevelWidth = 1.dp,
                                        modifier = Modifier.width((40f * fontScale).dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 3.dp, vertical = 2.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = kbpsText,
                                                style = DejaVuTypography.LcdBadge.copy(fontSize = 10.5.sp),
                                                color = if (kbpsText == "---") DejaVuColors.LcdGreenMuted else DejaVuColors.LcdGreenBright,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                    Text(
                                        text = "kbps",
                                        style = DejaVuTypography.LcdBadge.copy(fontSize = 9.5.sp),
                                        color = DejaVuColors.TextSecondary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    WinampLcdBox(
                                        showDotGrid = false,
                                        bevelWidth = 1.dp,
                                        modifier = Modifier.width((30f * fontScale).dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 3.dp, vertical = 2.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = khzText,
                                                style = DejaVuTypography.LcdBadge.copy(fontSize = 10.5.sp),
                                                color = if (khzText == "--") DejaVuColors.LcdGreenMuted else DejaVuColors.LcdGreenBright,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                    Text(
                                        text = "kHz",
                                        style = DejaVuTypography.LcdBadge.copy(fontSize = 9.5.sp),
                                        color = DejaVuColors.TextSecondary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    WinampLcdBox(
                                        showDotGrid = false,
                                        bevelWidth = 1.dp,
                                        modifier = Modifier.width((41f * fontScale).dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 3.dp, vertical = 2.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = formatText,
                                                style = DejaVuTypography.LcdBadge.copy(fontSize = 10.5.sp),
                                                color = if (formatText == "---") DejaVuColors.LcdGreenMuted else DejaVuColors.LcdGreenBright,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                    AiContentBadge(
                                        active = isAiMarked,
                                        description = when {
                                            aiStatus.isAiTrack -> "Трек создан с помощью ИИ"
                                            aiStatus.isAiArtist -> "ИИ-исполнитель"
                                            else -> "ИИ-контент не обнаружен"
                                        },
                                        compact = true
                                    )
                                    val fullSourceStatus = rememberTrackSourceStatus(
                                        trackId = state.trackId,
                                        title = state.trackTitle,
                                        artist = state.artistName,
                                        activeLocalMatch = state.activeLocalMatch
                                    )
                                    if (fullSourceStatus.hasBadge) {
                                        TrackSourceBadge(
                                            status = fullSourceStatus,
                                            compact = true,
                                            onClick = actions.onSelectTrackSource
                                        )
                                    } else if (actions.onSelectTrackSource != null &&
                                        state.hasTrackCandidate &&
                                        state.trackOrigin != TrackOrigin.LOCAL_FILE
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(DejaVuShapes.LcdShape)
                                                .winampInsetLcd(
                                                    bevelWidth = 1.dp,
                                                    backgroundColor = DejaVuColors.LcdBackground,
                                                    showDotGrid = false
                                                )
                                                .clickable(onClick = actions.onSelectTrackSource)
                                                .pointerHoverIcon(PointerIcon.Hand)
                                                .padding(horizontal = 4.dp, vertical = 1.5.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "SRC",
                                                style = DejaVuTypography.LcdBadge.copy(fontSize = 9.5.sp),
                                                color = DejaVuColors.LcdGreenMuted,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }

                                val monoGlow by animateFloatAsState(
                                    targetValue = if (isMonoActive) 1f else 0f,
                                    animationSpec = tween(durationMillis = 180),
                                    label = "dejaVuMonoGlow"
                                )
                                val stereoGlow by animateFloatAsState(
                                    targetValue = if (isStereoActive) 1f else 0f,
                                    animationSpec = tween(durationMillis = 180),
                                    label = "dejaVuStereoGlow"
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = "mono",
                                        style = DejaVuTypography.LcdBadge.copy(
                                            fontSize = 10.sp,
                                            shadow = if (monoGlow > 0.01f) {
                                                Shadow(
                                                    color = DejaVuColors.LcdGreenBright.copy(alpha = 0.78f * monoGlow),
                                                    offset = Offset.Zero,
                                                    blurRadius = 10f * monoGlow
                                                )
                                            } else null
                                        ),
                                        color = lerp(DejaVuColors.LcdGreenDim, DejaVuColors.LcdGreenBright, monoGlow),
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "stereo",
                                        style = DejaVuTypography.LcdBadge.copy(
                                            fontSize = 10.sp,
                                            shadow = if (stereoGlow > 0.01f) {
                                                Shadow(
                                                    color = DejaVuColors.LcdGreenBright.copy(alpha = 0.78f * stereoGlow),
                                                    offset = Offset.Zero,
                                                    blurRadius = 10f * stereoGlow
                                                )
                                            } else null
                                        ),
                                        color = lerp(DejaVuColors.LcdGreenDim, DejaVuColors.LcdGreenBright, stereoGlow),
                                        maxLines = 1
                                    )
                                }
                            }

                            // 1C. Золото-латунный POSBAR перемотки
                            val durationMs = state.durationMs
                            val staticProgress = if (durationMs > 0L) {
                                ((scrubPreviewPositionMs ?: posProvider()).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                            } else 0f

                            WinampSeekBar(
                                progress = staticProgress,
                                progressProvider = {
                                    val targetMs = scrubPreviewPositionMs ?: posProvider()
                                    if (durationMs > 0L) (targetMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                                },
                                enabled = durationMs > 0L,
                                onSeekStart = { frac ->
                                    if (durationMs > 0L) {
                                        scrubPreviewPositionMs = (frac * durationMs).toLong()
                                    }
                                },
                                onSeekChange = { frac ->
                                    if (durationMs > 0L) {
                                        scrubPreviewPositionMs = (frac * durationMs).toLong()
                                    }
                                },
                                onSeekEnd = { frac ->
                                    if (durationMs > 0L) {
                                        actions.onSeek((frac * durationMs).toLong())
                                    }
                                    scrubPreviewPositionMs = null
                                }
                            )
                            }

                            // 1D. Серебристая транспортная дека (⏮ ⏯ ■ ⏭) с рельефным тиснением
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                WinampSilverButton(
                                    onClick = { actions.onPrev?.invoke() },
                                    enabled = actions.onPrev != null && !state.isPrevLoading,
                                    minHeight = DejaVuDimens.TransportButtonHeight,
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (state.isPrevLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = DejaVuColors.SilverGlyph, strokeWidth = 2.dp)
                                    } else {
                                        WinampTransportGlyph(
                                            type = WinampGlyphType.PREV,
                                            size = 20.dp
                                        )
                                    }
                                }

                                WinampSilverButton(
                                    onClick = actions.onPlayPause,
                                    enabled = !state.isPlayLoading,
                                    pressedHighlight = isTrackPlaying,
                                    minHeight = DejaVuDimens.TransportButtonHeight,
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.weight(1.15f)
                                ) {
                                    if (state.isPlayLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = DejaVuColors.SilverGlyph, strokeWidth = 2.dp)
                                    } else {
                                        WinampTransportGlyph(
                                            type = if (isTrackPlaying) WinampGlyphType.PAUSE else WinampGlyphType.PLAY,
                                            activeFillColor = if (isTrackPlaying) Color(0xFF198736) else null,
                                            size = 22.dp
                                        )
                                    }
                                }

                                WinampSilverButton(
                                    onClick = { actions.onStop() },
                                    enabled = state.isPlaying || state.isPaused,
                                    minHeight = DejaVuDimens.TransportButtonHeight,
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    WinampTransportGlyph(
                                        type = WinampGlyphType.STOP,
                                        size = 18.dp
                                    )
                                }

                                WinampSilverButton(
                                    onClick = { actions.onNext?.invoke() },
                                    enabled = actions.onNext != null && !state.isNextLoading,
                                    minHeight = DejaVuDimens.TransportButtonHeight,
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (state.isNextLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = DejaVuColors.SilverGlyph, strokeWidth = 2.dp)
                                    } else {
                                        WinampTransportGlyph(
                                            type = WinampGlyphType.NEXT,
                                            size = 20.dp
                                        )
                                    }
                                }
                            }

                            // 1E. Вторичный ряд действий: скачивание, добавление в плейлист, перемешивание, повтор, дизлайк, лайк
                            val compactPadding = PaddingValues(horizontal = 5.dp, vertical = 4.dp)
                            val secondaryHeight = 35.dp
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                WinampSilverButton(
                                    onClick = { actions.onToggleRecordToDisk?.invoke() },
                                    enabled = actions.onToggleRecordToDisk != null && !state.isSavingToDisk,
                                    minWidth = 36.dp,
                                    minHeight = secondaryHeight,
                                    contentPadding = compactPadding,
                                    modifier = Modifier.weight(0.85f)
                                ) {
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        WinampLedDot(
                                            active = state.isRecordToDisk,
                                            size = 6.dp,
                                            modifier = Modifier
                                                .align(Alignment.CenterStart)
                                                .padding(start = 4.dp)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.Center)
                                                .padding(start = 13.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (state.isSavingToDisk) {
                                                CircularProgressIndicator(modifier = Modifier.size(14.dp), color = DejaVuColors.SilverGlyph, strokeWidth = 2.dp)
                                            } else {
                                                Icon(
                                                    imageVector = if (state.isRecordToDisk) Icons.Filled.CloudDone else Icons.Filled.CloudDownload,
                                                    contentDescription = if (state.isLocalSubstituted && state.trackOrigin != TrackOrigin.YANDEX_DOWNLOADED) {
                                                        "Источник воспроизведения (ЛОК)"
                                                    } else {
                                                        "Сохранить на диск"
                                                    },
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                WinampLedToggleButton(
                                    label = if (state.playlistCount > 0) "PL:${state.playlistCount}" else "PL",
                                    iconContentDescription = "Добавить в плейлист",
                                    checked = state.isInPlaylist,
                                    pinLedLeft = true,
                                    icon = if (state.isInPlaylist) {
                                        Icons.AutoMirrored.Filled.PlaylistAddCheck
                                    } else {
                                        Icons.AutoMirrored.Filled.PlaylistAdd
                                    },
                                    enabled = actions.onAddToPlaylist != null,
                                    onClick = { actions.onAddToPlaylist?.invoke() },
                                    minWidth = 36.dp,
                                    minHeight = secondaryHeight,
                                    contentPadding = compactPadding,
                                    modifier = Modifier.weight(1.25f)
                                )

                                if (!state.isWave && actions.onToggleShuffle != null) {
                                    WinampLedToggleButton(
                                        label = "SHUF",
                                        checked = state.isShuffle,
                                        pinLedLeft = true,
                                        onClick = { actions.onToggleShuffle.invoke() },
                                        minWidth = 36.dp,
                                        minHeight = secondaryHeight,
                                        contentPadding = compactPadding,
                                        modifier = Modifier.weight(1.1f)
                                    )
                                }

                                if (!state.isWave && actions.onToggleRepeat != null) {
                                    val repeatLabel = when (state.repeatMode) {
                                        RepeatMode3.OFF -> "REP"
                                        RepeatMode3.ALL -> "ALL"
                                        RepeatMode3.ONE -> "1"
                                    }
                                    WinampLedToggleButton(
                                        label = repeatLabel,
                                        checked = state.repeatMode != RepeatMode3.OFF,
                                        pinLedLeft = true,
                                        onClick = { actions.onToggleRepeat.invoke() },
                                        minWidth = 36.dp,
                                        minHeight = secondaryHeight,
                                        contentPadding = compactPadding,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                if (state.trackOrigin != TrackOrigin.LOCAL_FILE && actions.onToggleDislike != null) {
                                    WinampChassisButton(
                                        onClick = { actions.onToggleDislike.invoke() },
                                        selected = state.isDisliked,
                                        minHeight = secondaryHeight,
                                        contentPadding = compactPadding,
                                        modifier = Modifier.weight(0.85f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.HeartBroken,
                                            contentDescription = "Дизлайк",
                                            tint = if (state.isDisliked) DejaVuColors.LcdRed else DejaVuColors.TextPrimary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }

                                WinampChassisButton(
                                    onClick = { actions.onToggleFavorite?.invoke() },
                                    enabled = actions.onToggleFavorite != null,
                                    selected = state.isFavorite,
                                    minHeight = secondaryHeight,
                                    contentPadding = compactPadding,
                                    modifier = Modifier.weight(0.85f)
                                ) {
                                    Box(
                                        modifier = if (state.isFavorite) {
                                            Modifier.drawBehind {
                                                val glowRadius = size.maxDimension * 0.95f
                                                drawCircle(
                                                    brush = Brush.radialGradient(
                                                        colors = listOf(
                                                            DejaVuColors.LcdRed.copy(alpha = 0.48f),
                                                            DejaVuColors.LcdRed.copy(alpha = 0.14f),
                                                            Color.Transparent
                                                        ),
                                                        radius = glowRadius
                                                    ),
                                                    radius = glowRadius
                                                )
                                            }
                                        } else Modifier,
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (state.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                            contentDescription = if (state.isFavorite) "Убрать лайк" else "Лайк",
                                            tint = if (state.isFavorite) DejaVuColors.LcdRed else DejaVuColors.TextPrimary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ==================================================
                // 2. НИЖНИЙ МОДУЛЬ WINAMP (Состыкованные вкладки + ART / EQ / PL / TXT)
                // ==================================================
                WinampPanel(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    bevelWidth = 1.5.dp
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Панель вкладок, пристыкованная к верхней кромке нижнего модуля
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(DejaVuColors.TitleBarBackground)
                                .then(dismissDragModifier)
                                .padding(horizontal = 5.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            DejaVuPlayerTab.entries.forEach { tab ->
                                val isSelected = activeTab == tab
                                WinampChassisButton(
                                    onClick = { selectTab(tab) },
                                    selected = isSelected,
                                    minHeight = 36.dp,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    WinampLedDot(
                                        active = isSelected,
                                        activeColor = DejaVuColors.LcdAmber,
                                        glowColor = DejaVuColors.LedAmberGlow,
                                        size = 5.dp
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = "[ ${tab.code} ]",
                                        color = if (isSelected) DejaVuColors.LcdAmber else DejaVuColors.TextPrimary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DejaVuColors.BevelDeepShadow))
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DejaVuColors.BevelSoftLight))

                        // Содержимое активного модуля без дублирующих шапок
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            AnimatedContent(
                                targetState = activeTab,
                                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
                                modifier = Modifier.fillMaxSize()
                            ) { tab ->
                                when (tab) {
                                    DejaVuPlayerTab.ART -> DejaVuArtModule(
                                        state = state,
                                        actions = actions,
                                        dismissDragModifier = dismissDragModifier,
                                        modifier = Modifier.fillMaxSize()
                                    )

                                    DejaVuPlayerTab.EQ -> DejaVuEqualizerModule(
                                        eqState = eqState,
                                        onOpenFullDsp = { actions.onOpenEqualizer?.invoke() },
                                        dismissDragModifier = dismissDragModifier,
                                        modifier = Modifier.fillMaxSize()
                                    )

                                    DejaVuPlayerTab.PL -> DejaVuPlaylistModule(
                                        state = state,
                                        queueTracks = queueTracks,
                                        onSelectTrack = onSelectQueueTrack,
                                        dismissDragModifier = dismissDragModifier,
                                        pullDownDismissConnection = pullDownDismissConnection,
                                        modifier = Modifier.fillMaxSize()
                                    )

                                    DejaVuPlayerTab.TXT -> DejaVuLyricsModule(
                                        state = state,
                                        actions = actions,
                                        scrubPositionProvider = { scrubPreviewPositionMs },
                                        dismissDragModifier = dismissDragModifier,
                                        pullDownDismissConnection = pullDownDismissConnection,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 🖼️ Нижний модуль [ ART ]: обложка в инсет-рамке Winamp со свайпом влево/вправо, свайпом вниз для сворачивания и тапом.
 */
@Composable
private fun DejaVuArtModule(
    state: PlayerBarState,
    actions: PlayerBarActions,
    dismissDragModifier: Modifier,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val currentActions by rememberUpdatedState(actions)
    val coverOffsetX = remember { Animatable(0f) }
    val isTrackPlaying = state.isPlaying && !state.isPaused
    val playScale by animateFloatAsState(
        targetValue = if (isTrackPlaying) 1f else 0.96f,
        animationSpec = tween(200),
        label = "dejaVuArtScale"
    )

    val swipeModifier = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val pointerId = down.id
            var totalDragX = 0f
            var totalDragY = 0f
            var decidedHorizontal = false
            val touchSlop = viewConfiguration.touchSlop

            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                if (!change.pressed) break
                val delta = change.positionChange()
                totalDragX += delta.x
                totalDragY += delta.y

                if (!decidedHorizontal && (abs(totalDragX) > touchSlop || abs(totalDragY) > touchSlop)) {
                    if (abs(totalDragX) > abs(totalDragY) * 1.15f) {
                        decidedHorizontal = true
                    } else {
                        // Отдаём вертикальный жест родительскому dismissDragModifier
                        break
                    }
                }

                if (decidedHorizontal) {
                    change.consume()
                    coroutineScope.launch {
                        coverOffsetX.snapTo(coverOffsetX.value + delta.x)
                    }
                }
            }

            if (decidedHorizontal) {
                val widthPx = size.width.toFloat().coerceAtLeast(1f)
                val threshold = widthPx * 0.22f
                val offset = coverOffsetX.value
                val prevAction = currentActions.onSwipePrev ?: currentActions.onPrev
                if (offset < -threshold && currentActions.onNext != null) {
                    coroutineScope.launch {
                        coverOffsetX.animateTo(-widthPx, tween(110, easing = LinearEasing))
                        coverOffsetX.snapTo(widthPx)
                        currentActions.onNext?.invoke()
                        delay(40.milliseconds)
                        coverOffsetX.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow))
                    }
                } else if (offset > threshold && prevAction != null) {
                    coroutineScope.launch {
                        coverOffsetX.animateTo(widthPx, tween(110, easing = LinearEasing))
                        coverOffsetX.snapTo(-widthPx)
                        prevAction.invoke()
                        delay(40.milliseconds)
                        coverOffsetX.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow))
                    }
                } else {
                    coroutineScope.launch {
                        coverOffsetX.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow))
                    }
                }
            } else if (abs(totalDragX) < touchSlop && abs(totalDragY) < touchSlop) {
                currentActions.onPlayPause()
            }
        }
    }

    Column(
        modifier = modifier
            .then(dismissDragModifier)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val coverBitmap = rememberCoverBitmap(state.coverUri, 900)
            WinampLcdBox(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                    .graphicsLayer {
                        scaleX = playScale
                        scaleY = playScale
                        translationX = coverOffsetX.value
                    }
                    .then(swipeModifier),
                showDotGrid = false,
                bevelWidth = 2.dp
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = "Обложка трека",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(2.dp)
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
                            modifier = Modifier.size(54.dp)
                        )
                    }
                }
            }
        }

        // Нижняя строка метаданных с быстрым переходом к артисту
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WinampLcdBox(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (state.hasTrackCandidate && actions.onOpenArtist != null) {
                            Modifier
                                .clickable { actions.onOpenArtist.invoke() }
                                .pointerHoverIcon(PointerIcon.Hand)
                        } else Modifier
                    ),
                showDotGrid = false
            ) {
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                    Text(
                        text = state.artistName.ifBlank { "Яндекс Музыка" },
                        style = DejaVuTypography.LcdTicker,
                        color = DejaVuColors.LcdAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = state.trackTitle,
                        style = DejaVuTypography.LcdBadge,
                        color = DejaVuColors.LcdGreen,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (state.hasTrackCandidate && actions.onOpenArtist != null) {
                WinampSilverButton(
                    onClick = { actions.onOpenArtist.invoke() },
                    minHeight = 40.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("ARTIST →")
                }
            }
        }
    }
}

/**
 * 🎚️ Нижний модуль [ EQ ]: встроенный 10-полосный эквалайзер Winamp с жёлтыми слотами и кривой АЧХ.
 */
@Composable
private fun DejaVuEqualizerModule(
    eqState: EqualizerEngine.State,
    onOpenFullDsp: () -> Unit,
    dismissDragModifier: Modifier,
    modifier: Modifier = Modifier
) {
    var presetsExpanded by remember { mutableStateOf(false) }
    val freqLabels = remember { listOf("31", "63", "125", "250", "500", "1K", "2K", "4K", "8K", "16K") }

    Column(
        modifier = modifier.padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Верхняя панель: ON, кривая АЧХ, Presets, DSP (поддерживает свайп вниз)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(dismissDragModifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            WinampLedToggleButton(
                label = "ON",
                checked = eqState.isEnabled,
                onClick = { EqualizerEngine.setEnabled(!eqState.isEnabled) },
                minHeight = 36.dp
            )

            WinampEqCurveDisplay(
                gains = eqState.gains,
                enabled = eqState.isEnabled,
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
            )

            Box {
                WinampSilverButton(
                    onClick = { presetsExpanded = true },
                    enabled = eqState.isEnabled,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = eqState.presetName.uppercase().take(10) + " ▾",
                        maxLines = 1
                    )
                }

                AppDropdownMenu(
                    expanded = presetsExpanded,
                    onDismissRequest = { presetsExpanded = false }
                ) {
                    EqualizerEngine.PRESETS.forEach { preset ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = preset.name,
                                    fontWeight = if (preset.name == eqState.presetName) FontWeight.Bold else FontWeight.Normal,
                                    color = if (preset.name == eqState.presetName) DejaVuColors.LcdAmber else Color.White
                                )
                            },
                            onClick = {
                                EqualizerEngine.applyPreset(preset)
                                presetsExpanded = false
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Сбросить (Flat)",
                                color = DejaVuColors.LcdGreenBright
                            )
                        },
                        onClick = {
                            EqualizerEngine.resetToFlat()
                            presetsExpanded = false
                        }
                    )
                }
            }

            WinampSilverButton(
                onClick = onOpenFullDsp,
                minHeight = 36.dp,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("DSP")
            }
        }

        // Область 10 вертикальных ползунков с жёлтыми канавками (без родительского драга)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .winampInsetLcd(
                    bevelWidth = 1.5.dp,
                    backgroundColor = DejaVuColors.ChassisPressed,
                    showDotGrid = false
                )
                .padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            val sliderTrackHeight = (maxHeight - 38.dp).coerceIn(72.dp, 200.dp)
            val fitsWithoutScroll = maxWidth >= 360.dp

            if (fitsWithoutScroll) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 0..9) {
                        WinampVerticalEqSlider(
                            gainDb = eqState.gains[i],
                            freqLabel = freqLabels[i],
                            enabled = eqState.isEnabled,
                            onGainChange = { EqualizerEngine.setBandGain(i, it) },
                            trackHeight = sliderTrackHeight,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 0..9) {
                        WinampVerticalEqSlider(
                            gainDb = eqState.gains[i],
                            freqLabel = freqLabels[i],
                            enabled = eqState.isEnabled,
                            onGainChange = { EqualizerEngine.setBandGain(i, it) },
                            trackHeight = sliderTrackHeight,
                            modifier = Modifier.width(36.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 📜 Нижний модуль [ PL ]: чёрный Playlist Editor с зелёными строками и выделением активного трека.
 */
@Composable
private fun DejaVuPlaylistModule(
    state: PlayerBarState,
    queueTracks: List<FullTrackInfo>,
    onSelectTrack: ((FullTrackInfo) -> Unit)?,
    dismissDragModifier: Modifier,
    pullDownDismissConnection: NestedScrollConnection,
    modifier: Modifier = Modifier
) {
    val activeIndex = remember(queueTracks, state.trackId) {
        val targetId = state.trackId
        if (targetId.isNullOrBlank()) -1
        else queueTracks.indexOfFirst { PlaybackQueueManager.isSameTrack(it, targetId) }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0 && queueTracks.isNotEmpty()) {
            listState.scrollToItem((activeIndex - 1).coerceAtLeast(0))
        }
    }

    Column(
        modifier = modifier
            .nestedScroll(pullDownDismissConnection)
            .then(dismissDragModifier)
            .padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        WinampLcdBox(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            backgroundColor = DejaVuColors.LcdPlaylistBackground,
            showDotGrid = false
        ) {
            if (queueTracks.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "ОЧЕРЕДЬ ПУСТА — ОТКРОЙТЕ ПЛЕЙЛИСТ ИЛИ ВОЛНУ",
                        style = DejaVuTypography.LcdBadge,
                        color = DejaVuColors.LcdGreenMuted
                    )
                }
            } else {
                val showScrollbar by remember {
                    derivedStateOf { listState.canScrollBackward || listState.canScrollForward }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = 4.dp,
                                top = 4.dp,
                                bottom = 4.dp,
                                end = if (showScrollbar) 14.dp else 4.dp
                            )
                    ) {
                        itemsIndexed(queueTracks, key = { idx, t -> "${idx}_${t.id}" }) { idx, track ->
                            val isCurrent = idx == activeIndex
                            val artistsText = track.artists.joinToString { it.name }
                            val label = if (artistsText.isNotBlank()) "$artistsText - ${track.title}" else track.title
                            val durText = if (track.durationMs > 0L) formatWinampTime(track.durationMs) else "--:--"

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 38.dp)
                                    .background(if (isCurrent) DejaVuColors.PlaylistSelectedBg else Color.Transparent)
                                    .then(
                                        if (onSelectTrack != null) {
                                            Modifier
                                                .clickable { onSelectTrack(track) }
                                                .pointerHoverIcon(PointerIcon.Hand)
                                        } else Modifier
                                    )
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}. $label",
                                    style = DejaVuTypography.PlaylistRow.copy(
                                        fontSize = 12.sp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                    ),
                                    color = if (isCurrent) DejaVuColors.PlaylistActiveText else DejaVuColors.PlaylistTrackGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = durText,
                                    style = DejaVuTypography.LcdBadge,
                                    color = if (isCurrent) DejaVuColors.PlaylistActiveText else DejaVuColors.LcdGreen,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    WinampScrollbar(
                        state = listState,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(2.dp)
                    )
                }
            }
        }

        // Нижняя панель статус-информации и быстрого перехода Winamp Playlist Editor
        val totalMs = remember(queueTracks) { queueTracks.sumOf { it.durationMs.coerceAtLeast(0L) } }
        val plCoroutineScope = rememberCoroutineScope()
        val posLabel = if (activeIndex >= 0) "${activeIndex + 1} / ${queueTracks.size}" else "0 / ${queueTracks.size}"
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (activeIndex >= 0) {
                WinampSilverButton(
                    onClick = {
                        plCoroutineScope.launch {
                            listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
                        }
                    },
                    minHeight = 32.dp,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("LOC")
                }
            }
            WinampLcdBox(
                modifier = Modifier.weight(1f).height(32.dp),
                showDotGrid = false
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = posLabel,
                        style = DejaVuTypography.LcdBadge,
                        color = DejaVuColors.LcdGreen
                    )
                    Text(
                        text = formatWinampTime(totalMs),
                        style = DejaVuTypography.LcdBadge,
                        color = DejaVuColors.LcdAmber
                    )
                }
            }
        }
    }
}

/**
 * 🎤 Нижний модуль [ TXT ]: синхронизированный текст песни в чёрном LCD-оформлении.
 */
@Composable
private fun DejaVuLyricsModule(
    state: PlayerBarState,
    actions: PlayerBarActions,
    scrubPositionProvider: (() -> Long?)?,
    dismissDragModifier: Modifier,
    pullDownDismissConnection: NestedScrollConnection,
    modifier: Modifier = Modifier
) {
    WinampLcdBox(
        modifier = modifier
            .nestedScroll(pullDownDismissConnection)
            .then(dismissDragModifier)
            .padding(7.dp),
        backgroundColor = DejaVuColors.LcdPlaylistBackground,
        showDotGrid = false
    ) {
        SyncedLyricsPanel(
            lyrics = state.lyrics,
            isLoading = state.isLyricsLoading,
            errorMessage = state.lyricsError,
            currentPositionMs = state.currentPositionMs,
            isPlaying = state.isPlaying && !state.isPaused,
            isPaused = state.isPaused,
            livePositionProvider = actions.livePositionProvider,
            positionStateProvider = actions.positionStateProvider,
            scrubPositionProvider = scrubPositionProvider,
            onSeek = actions.onSeek,
            onRetry = actions.onRetryLyrics,
            contentColor = DejaVuColors.LcdGreenBright,
            subtitleColor = DejaVuColors.LcdGreenMuted,
            accentColor = DejaVuColors.LcdAmber,
            fontFamily = rememberDejaVuPixelFontFamily(),
            syncedFontSize = 21.sp,
            unsyncedFontSize = 15.sp,
            modifier = Modifier.fillMaxSize()
        )
    }
}
