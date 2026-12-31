package io.github.audiz.ui.dejavu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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

enum class DejaVuPlayerTab(val title: String) {
    ART("ОБЛОЖКА"),
    EQ("ЭКВАЛАЙЗЕР"),
    PL("ОЧЕРЕДЬ"),
    TXT("ТЕКСТ")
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
    onSelectQueueTrack: ((FullTrackInfo) -> Unit)? = null,
    collapsedTravelPx: Float? = null
) {
    BackHandler(enabled = enableBackHandler, onBack = onDismiss)
    val playerTransition = LocalDejaVuPlayerTransition.current
    DisposableEffect(playerTransition) {
        onDispose { playerTransition?.clearDeck() }
    }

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
    val queueListState = rememberLazyListState()
    var lastScrolledTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    var activeTab by rememberSaveable {
        mutableStateOf(if (state.isLyricsVisible) DejaVuPlayerTab.TXT else DejaVuPlayerTab.PL)
    }
    var secondaryDock by rememberSaveable { mutableStateOf<DejaVuPlayerTab?>(null) }
    LaunchedEffect(state.isLyricsVisible) {
        if (state.isLyricsVisible && activeTab != DejaVuPlayerTab.TXT) {
            secondaryDock = null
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
        secondaryDock = null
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
    var modeNotice by remember { mutableStateOf<String?>(null) }
    var previousShuffle by remember { mutableStateOf(state.isShuffle) }
    var previousRepeat by remember { mutableStateOf(state.repeatMode) }
    LaunchedEffect(state.isShuffle, state.repeatMode, state.isWave) {
        modeNotice = when {
            state.isWave -> null
            state.isShuffle != previousShuffle -> if (state.isShuffle) "Shuffle: on" else "Shuffle: off"
            state.repeatMode != previousRepeat -> state.repeatMode.deckNotice()
            else -> null
        }
        previousShuffle = state.isShuffle
        previousRepeat = state.repeatMode
        if (modeNotice != null) {
            delay(1800.milliseconds)
            modeNotice = null
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val fullHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val isNarrow = maxWidth < 360.dp
        val bottomDocked = state.isMobile && collapsedTravelPx != null
        val deckNeedsScroll = maxHeight < 500.dp
        val deckHeightLimit = maxHeight * 0.68f
        val inlineModes = maxWidth >= 420.dp
        val showSideBySide = maxWidth >= 820.dp && maxHeight >= 520.dp
        val visibleSecondaryDock = secondaryDock.takeIf { showSideBySide }
        val deckDetailsReveal = if (playerTransition != null) {
            Modifier.graphicsLayer {
                alpha = dejaVuPlayerReveal(readProgress() - 0.32f, revealEnd = 0.22f)
            }
        } else Modifier

        LaunchedEffect(showSideBySide) {
            if (!showSideBySide) secondaryDock = null
        }

        fun toggleDock(tab: DejaVuPlayerTab) {
            when {
                activeTab == tab -> selectTab(visibleSecondaryDock ?: DejaVuPlayerTab.ART)
                visibleSecondaryDock == tab -> secondaryDock = null
                showSideBySide && (activeTab == DejaVuPlayerTab.EQ || activeTab == DejaVuPlayerTab.PL) ->
                    secondaryDock = tab
                else -> selectTab(tab)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = readProgress()
                    val travel = collapsedTravelPx ?: fullHeightPx
                    val slide = if (bottomDocked) 0f else (1f - p) * travel
                    translationY = slide + dragOffsetY + animatedOffsetY.value
                    alpha = dejaVuPlayerReveal(p, revealEnd = 0.18f)
                }
                .drawWithContent {
                    if (bottomDocked) {
                        val top = ((1f - readProgress()) * (collapsedTravelPx ?: fullHeightPx))
                            .coerceIn(0f, size.height)
                        clipRect(top = top) { this@drawWithContent.drawContent() }
                    } else {
                        drawContent()
                    }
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
                        bottom = 26.dp
                    ),
                verticalArrangement = Arrangement.Top
            ) {
                val deck: @Composable () -> Unit = {
                    WinampPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (deckNeedsScroll) {
                                    Modifier.heightIn(max = deckHeightLimit).verticalScroll(rememberScrollState())
                                } else dismissDragModifier
                            ),
                        bevelWidth = 1.5.dp
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            val titleBarHeight = 48.dp
                            val titleButtonSize = 20.dp
                            val titleTouchWidth = 48.dp
                            WinampTitleBar(
                                title = "OMNI",
                                barHeight = titleBarHeight,
                                faceHeight = 26.dp,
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
                                    if (actions.onDevices != null) {
                                        WinampTitleIconButton(
                                            onClick = actions.onDevices,
                                            contentDescription = "Устройства воспроизведения",
                                            buttonSize = titleButtonSize,
                                            touchWidth = titleTouchWidth,
                                            touchHeight = titleBarHeight
                                        ) {
                                            Icon(if (state.isDesktop) Icons.Filled.Computer else if (state.isStation) Icons.Filled.Speaker else if (state.isTv) Icons.Filled.Tv else state.localOutputIcon ?: Icons.Filled.Smartphone, "Устройства воспроизведения",
                                                tint = if (state.isTv) Color(0xFFB36B00) else DejaVuColors.SilverGlyph,
                                                modifier = Modifier.size(16.dp))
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
                                    .padding(horizontal = 8.dp, vertical = if (state.isWave) 0.dp else 3.dp),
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
                                        overflow = if (state.isWave) TextOverflow.Clip else TextOverflow.Ellipsis,
                                        modifier = Modifier.then(
                                            if (state.isWave) Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 24.dp) else Modifier
                                        )
                                    )
                                }

                                if (isThematicWave && actions.onResetWave != null) {
                                    WinampTitleIconButton(
                                        onClick = actions.onResetWave,
                                        contentDescription = "Сбросить тему волны",
                                        buttonSize = 22.dp,
                                        touchWidth = 48.dp,
                                        touchHeight = 32.dp
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = null,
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
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                val posProvider = actions.positionStateProvider ?: { state.currentPositionMs }
                                val displayPosMs = scrubPreviewPositionMs ?: posProvider().coerceAtLeast(0L)
                                val tickerText = listOf(state.artistName, state.trackTitle)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" — ")
                                val durationText = state.durationMs.takeIf { it > 0L }?.let { formatWinampTime(it) }
                                val trackLine = if (durationText == null) tickerText else "$tickerText ($durationText)"
                                val kbps = state.bitrate?.takeIf { it > 0 }?.toString()
                                val khz = state.sampleRateHz?.takeIf { it > 0 }
                                    ?.let { (it / 1000.0).toString().removeSuffix(".0") } ?: "--"
                                val formatText = state.audioFormat?.trim()?.uppercase()
                                    ?.takeIf { it.isNotEmpty() } ?: "---"

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    WinampLcdBox(
                                        modifier = Modifier.weight(0.37f),
                                        bevelWidth = 1.dp,
                                        showDotGrid = false
                                    ) {
                                        Column(Modifier.padding(horizontal = 4.dp)) {
                                            WinampLcdTimer(
                                                positionMs = displayPosMs,
                                                durationMs = state.durationMs,
                                                isPlaying = state.isPlaying,
                                                isPaused = state.isPaused,
                                                showRemaining = showRemainingTime,
                                                onToggleMode = { showRemainingTime = !showRemainingTime },
                                                modifier = playerTransition?.anchor(
                                                    Modifier.height(32.dp), DejaVuTransitionPart.TIME, expanded = true
                                                ) ?: Modifier.height(32.dp)
                                            )
                                            WinampSpectrumCanvas(
                                                isPlaying = isTrackPlaying,
                                                showPeakCaps = true,
                                                mode = visualizerMode,
                                                deckStyle = true,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(36.dp)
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
                                                    .padding(top = 2.dp, bottom = 4.dp)
                                            )
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.weight(0.63f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .then(
                                                    actions.onOpenAlbum?.takeIf { state.hasTrackCandidate }?.let { openAlbum ->
                                                        Modifier.clickable(onClick = openAlbum).pointerHoverIcon(PointerIcon.Hand)
                                                    } ?: Modifier
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            WinampMarqueeLcd(
                                                text = modeNotice ?: trackLine,
                                                modifier = playerTransition?.anchor(
                                                    Modifier, DejaVuTransitionPart.TITLE, expanded = true
                                                ) ?: Modifier,
                                                showDotGrid = false
                                            )
                                        }
                                        val hasAudioSignal = state.hasTrackCandidate && (state.isPlaying || state.isPaused)
                                        val channelCount = state.channelCount ?: 0
                                        DejaVuMetadataRow(
                                            modifier = deckDetailsReveal,
                                            metadata = {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                    itemVerticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (kbps != null) DejaVuAudioMetadata(kbps, unit = "kbps", minWidth = 22.dp)
                                                    DejaVuAudioMetadata(khz, unit = "kHz", minWidth = 24.dp)
                                                    DejaVuAudioMetadata(formatText, minWidth = 26.dp)
                                                }
                                            },
                                            channels = {
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    DejaVuChannelIndicator("mono", active = hasAudioSignal && channelCount == 1)
                                                    DejaVuChannelIndicator("stereo", active = hasAudioSignal && channelCount >= 2)
                                                }
                                            }
                                        )
                                        if (state.isSleepTimerActive) {
                                            WinampLcdSleepTimer(
                                                remainingSeconds = state.sleepTimerRemainingSeconds,
                                                waitingForTrackEnd = state.sleepTimerWaitingForTrackEnd
                                            )
                                        }
                                    }
                                }

                                val isAiMarked = aiStatus.isAiTrack || aiStatus.isAiArtist
                                Row(
                                    modifier = deckDetailsReveal
                                        .fillMaxWidth()
                                        .padding(end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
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

                                    Spacer(Modifier.weight(1f))
                                    if (state.trackOrigin != TrackOrigin.LOCAL_FILE && actions.onToggleDislike != null) {
                                        DejaVuRatingButton(
                                            selected = state.isDisliked,
                                            description = if (state.isDisliked) "Убрать дизлайк" else "Дизлайк",
                                            onClick = actions.onToggleDislike,
                                            icon = { Icon(Icons.Filled.HeartBroken, contentDescription = null, modifier = Modifier.size(17.dp)) }
                                        )
                                    }
                                    if (actions.onToggleFavorite != null) {
                                        DejaVuRatingButton(
                                            selected = state.isFavorite,
                                            description = if (state.isFavorite) "Убрать лайк" else "Лайк",
                                            onClick = actions.onToggleFavorite,
                                            icon = {
                                                Icon(
                                                    if (state.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    DejaVuDockButton(
                                        label = "EQ",
                                        description = "Эквалайзер",
                                        selected = activeTab == DejaVuPlayerTab.EQ || visibleSecondaryDock == DejaVuPlayerTab.EQ,
                                        onClick = { toggleDock(DejaVuPlayerTab.EQ) }
                                    )
                                    DejaVuDockButton(
                                        label = "PL",
                                        description = "Очередь",
                                        selected = activeTab == DejaVuPlayerTab.PL || visibleSecondaryDock == DejaVuPlayerTab.PL,
                                        onClick = { toggleDock(DejaVuPlayerTab.PL) }
                                    )
                                }

                                // 1C. Золото-латунный POSBAR перемотки
                                val durationMs = state.durationMs
                                val staticProgress = if (durationMs > 0L) {
                                    ((scrubPreviewPositionMs ?: posProvider()).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                                } else 0f

                                WinampSeekBar(
                                    modifier = deckDetailsReveal,
                                    touchHeight = 48.dp,
                                    progress = staticProgress,
                                    progressProvider = {
                                        val targetMs = scrubPreviewPositionMs ?: posProvider()
                                        if (durationMs > 0L) (targetMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                                    },
                                    enabled = state.canSeek && durationMs > 0L,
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

                                if (!inlineModes) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Start
                                    ) {
                                        Row(deckDetailsReveal) { DejaVuDeckModeButtons(state, actions) }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(deckDetailsReveal) {
                                        DejaVuDeckMenu(
                                            state = state,
                                            actions = actions,
                                            onOpenCover = { selectTab(DejaVuPlayerTab.ART) },
                                            onOpenLyrics = { selectTab(DejaVuPlayerTab.TXT) }
                                        )
                                    }
                                    if (inlineModes) {
                                        Spacer(Modifier.width(8.dp))
                                        Row(deckDetailsReveal) { DejaVuDeckModeButtons(state, actions) }
                                    }
                                    Spacer(Modifier.weight(1f))

                                    WinampSilverButton(
                                        onClick = { actions.onPrev?.invoke() },
                                        enabled = actions.onPrev != null && !state.isPrevLoading,
                                        minHeight = 48.dp,
                                        faceVerticalInset = 10.dp,
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = (playerTransition?.anchor(
                                            Modifier.width(48.dp), DejaVuTransitionPart.PREVIOUS, expanded = true
                                        ) ?: Modifier.width(48.dp)).semantics {
                                            contentDescription = "Предыдущий трек"
                                        }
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
                                        minHeight = 48.dp,
                                        faceVerticalInset = 10.dp,
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = (playerTransition?.anchor(
                                            Modifier.width(48.dp), DejaVuTransitionPart.PLAY, expanded = true
                                        ) ?: Modifier.width(48.dp)).semantics {
                                            contentDescription = if (isTrackPlaying) "Пауза" else "Воспроизвести"
                                        }
                                    ) {
                                        if (state.isPlayLoading) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = DejaVuColors.SilverGlyph, strokeWidth = 2.dp)
                                        } else {
                                            WinampTransportGlyph(
                                                type = if (isTrackPlaying) WinampGlyphType.PAUSE else WinampGlyphType.PLAY,
                                                    size = 22.dp
                                            )
                                        }
                                    }

                                    WinampSilverButton(
                                        onClick = { actions.onStop() },
                                        enabled = state.isPlaying || state.isPaused,
                                        minHeight = 48.dp,
                                        faceVerticalInset = 10.dp,
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = deckDetailsReveal.width(48.dp).semantics {
                                            contentDescription = "Остановить"
                                        }
                                    ) {
                                        WinampTransportGlyph(
                                            type = WinampGlyphType.STOP,
                                            size = 18.dp
                                        )
                                    }

                                    WinampSilverButton(
                                        onClick = { actions.onNext?.invoke() },
                                        enabled = actions.onNext != null && !state.isNextLoading,
                                        minHeight = 48.dp,
                                        faceVerticalInset = 10.dp,
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = (playerTransition?.anchor(
                                            Modifier.width(48.dp), DejaVuTransitionPart.NEXT, expanded = true
                                        ) ?: Modifier.width(48.dp)).semantics {
                                            contentDescription = "Следующий трек"
                                        }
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
                            }
                        }
                    }

                }
                if (!bottomDocked) deck()

                val dockContent: @Composable (DejaVuPlayerTab, Modifier) -> Unit = { tab, paneModifier ->
                    WinampPanel(modifier = paneModifier, bevelWidth = 1.dp) {
                        Column(Modifier.fillMaxSize()) {
                            WinampTitleBar(
                                title = tab.title,
                                barHeight = if (tab == DejaVuPlayerTab.ART) 26.dp else 48.dp,
                                faceHeight = 26.dp,
                                actionButtonSize = 20.dp,
                                actionTouchWidth = 48.dp,
                                modifier = Modifier.then(dismissDragModifier),
                                onClose = if (tab == DejaVuPlayerTab.ART) null else {
                                    { if (tab == DejaVuPlayerTab.TXT) selectTab(DejaVuPlayerTab.ART) else toggleDock(tab) }
                                }
                            )
                            Box(Modifier.weight(1f).fillMaxWidth()) {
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
                                        listState = queueListState,
                                        lastScrolledTrackId = lastScrolledTrackId,
                                        onScrolledToTrack = { lastScrolledTrackId = it },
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
                if (visibleSecondaryDock != null) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        dockContent(DejaVuPlayerTab.EQ, Modifier.weight(1f).fillMaxHeight())
                        dockContent(DejaVuPlayerTab.PL, Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    dockContent(activeTab, Modifier.weight(1f).fillMaxWidth())
                }
                if (bottomDocked) deck()
            }
        }
    }
}

@Composable
private fun DejaVuChannelIndicator(label: String, active: Boolean) {
    Text(
        text = label,
        style = DejaVuTypography.LcdBadge.copy(
            shadow = if (active) Shadow(DejaVuColors.LcdGreenBright.copy(alpha = 0.9f), blurRadius = 9f) else null
        ),
        color = if (active) DejaVuColors.LcdGreenBright else DejaVuColors.LcdGreenMuted.copy(alpha = 0.75f),
        maxLines = 1,
        softWrap = false
    )
}

@Composable
private fun DejaVuMetadataRow(
    modifier: Modifier,
    metadata: @Composable () -> Unit,
    channels: @Composable () -> Unit
) {
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Box { metadata() }
            Box { channels() }
        }
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val audio = measurables[0].measure(loose)
        val channel = measurables[1].measure(loose)
        val gap = 4.dp.roundToPx()
        val width = constraints.maxWidth
        val wraps = audio.width + gap + channel.width > width
        val height = if (wraps) audio.height + gap + channel.height else maxOf(audio.height, channel.height)
        layout(width, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            audio.placeRelative(0, if (wraps) 0 else (height - audio.height) / 2)
            channel.placeRelative(width - channel.width, if (wraps) audio.height + gap else (height - channel.height) / 2)
        }
    }
}

@Composable
private fun DejaVuAudioMetadata(value: String, unit: String? = null, minWidth: Dp) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        WinampLcdBox(modifier = Modifier.widthIn(min = minWidth), showDotGrid = false, bevelWidth = 1.dp) {
            Text(
                text = value,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 3.dp, vertical = 2.dp),
                style = DejaVuTypography.LcdBadge,
                color = DejaVuColors.LcdGreen,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (unit != null) {
            Text(unit, style = DejaVuTypography.LcdBadge, color = DejaVuColors.TextSecondary, maxLines = 1)
        }
    }
}

private fun RepeatMode3.deckNotice(): String = when (this) {
    RepeatMode3.OFF -> "Repeat: off"
    RepeatMode3.ALL -> "Repeat: playlist"
    RepeatMode3.ONE -> "Repeat: one track"
}

@Composable
private fun DejaVuRatingButton(
    selected: Boolean,
    description: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    WinampSilverButton(
        onClick = onClick,
        pressedHighlight = selected,
        modifier = Modifier.width(48.dp).semantics {
            contentDescription = description
            this.selected = selected
        },
        minHeight = 48.dp,
        faceVerticalInset = 12.dp,
        contentPadding = PaddingValues(0.dp)
    ) {
        WinampLedDot(
            active = selected,
            activeColor = DejaVuColors.LcdRed,
            glowColor = DejaVuColors.LcdRed.copy(alpha = 0.35f),
            size = 4.dp
        )
        Spacer(Modifier.width(3.dp))
        icon()
    }
}

@Composable
private fun DejaVuDeckModeButtons(state: PlayerBarState, actions: PlayerBarActions) {
    val shuffleEnabled = !state.isWave && actions.onToggleShuffle != null
    val repeatEnabled = !state.isWave && actions.onToggleRepeat != null
    val shuffleActive = shuffleEnabled && state.isShuffle
    val repeatActive = repeatEnabled && state.repeatMode != RepeatMode3.OFF

    WinampSilverButton(
        onClick = { actions.onToggleShuffle?.invoke() },
        enabled = shuffleEnabled,
        pressedHighlight = shuffleActive,
        modifier = Modifier.width(78.dp).semantics {
            contentDescription = "Перемешивание"
            selected = shuffleActive
        },
        minHeight = 48.dp,
        faceVerticalInset = 12.dp,
        contentPadding = PaddingValues(0.dp)
    ) {
        WinampLedDot(active = shuffleActive, size = 4.dp)
        Spacer(Modifier.width(3.dp))
        Text("SHUFFLE", maxLines = 1, overflow = TextOverflow.Clip)
    }

    WinampSilverButton(
        onClick = { actions.onToggleRepeat?.invoke() },
        enabled = repeatEnabled,
        pressedHighlight = repeatActive,
        modifier = Modifier.width(48.dp).semantics {
            contentDescription = state.repeatMode.deckNotice()
            selected = repeatActive
        },
        minHeight = 48.dp,
        faceVerticalInset = 12.dp,
        contentPadding = PaddingValues(0.dp)
    ) {
        WinampLedDot(active = repeatActive, size = 4.dp)
        Spacer(Modifier.width(3.dp))
        Icon(
            imageVector = if (state.repeatMode == RepeatMode3.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
            contentDescription = null,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun DejaVuDockButton(
    label: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    WinampSilverButton(
        onClick = onClick,
        pressedHighlight = selected,
        modifier = Modifier.width(48.dp).semantics {
            contentDescription = description
            this.selected = selected
        },
        minHeight = 48.dp,
        faceVerticalInset = 12.dp,
        contentPadding = PaddingValues(0.dp)
    ) {
        WinampLedDot(active = selected, size = 4.dp)
        Spacer(Modifier.width(3.dp))
        Text(label, maxLines = 1)
    }
}

@Composable
private fun DejaVuDeckMenu(
    state: PlayerBarState,
    actions: PlayerBarActions,
    onOpenCover: () -> Unit,
    onOpenLyrics: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        WinampSilverButton(
            onClick = { expanded = true },
            minHeight = 48.dp,
            faceVerticalInset = 10.dp,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.width(48.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.MoreHoriz,
                contentDescription = "Действия плеера",
                modifier = Modifier.size(20.dp)
            )
        }

        AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            val dismiss = { expanded = false }
            actions.onToggleRecordToDisk?.let { save ->
                DejaVuDeckMenuItem(
                    label = when {
                        state.isSavingToDisk -> "Сохранение на диск…"
                        state.isLocalSubstituted && state.trackOrigin != TrackOrigin.YANDEX_DOWNLOADED ->
                            "Источник воспроизведения (локальный)"
                        state.isRecordToDisk -> "Сохранено на диск"
                        else -> "Сохранить на диск"
                    },
                    dismiss = dismiss,
                    enabled = !state.isSavingToDisk,
                    onClick = save
                )
            }
            actions.onAddToPlaylist?.let { add ->
                DejaVuDeckMenuItem(
                    label = if (state.playlistCount > 0) "Плейлисты (${state.playlistCount})"
                        else "Добавить в плейлист",
                    dismiss = dismiss,
                    onClick = add
                )
            }
            actions.onToggleFavorite?.let { favorite ->
                DejaVuDeckMenuItem(if (state.isFavorite) "Убрать лайк" else "Лайк", dismiss, onClick = favorite)
            }
            if (state.trackOrigin != TrackOrigin.LOCAL_FILE) {
                actions.onToggleDislike?.let { dislike ->
                    DejaVuDeckMenuItem(if (state.isDisliked) "Убрать дизлайк" else "Дизлайк", dismiss, onClick = dislike)
                }
            }
            DejaVuDeckMenuItem("Обложка", dismiss, onClick = onOpenCover)
            DejaVuDeckMenuItem("Текст песни", dismiss, onClick = onOpenLyrics)
            actions.onOpenEqualizer?.let { dsp ->
                DejaVuDeckMenuItem("Настройки DSP", dismiss, onClick = dsp)
            }
        }
    }
}

@Composable
private fun DejaVuDeckMenuItem(
    label: String,
    dismiss: () -> Unit,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label) },
        modifier = Modifier.heightIn(min = 48.dp),
        enabled = enabled,
        onClick = {
            dismiss()
            onClick()
        }
    )
}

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
                    .aspectRatio(1f)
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
                minHeight = 48.dp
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
                    minHeight = 48.dp,
                    faceVerticalInset = 10.dp,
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
                minHeight = 48.dp,
                faceVerticalInset = 10.dp,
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
            val sliderTrackHeight = (maxHeight - 38.dp).coerceIn(0.dp, 200.dp)
            val fitsWithoutScroll = maxWidth >= DejaVuDimens.EqSliderTouchWidth * freqLabels.size

            val sliderScroll = rememberScrollState()
            Row(
                modifier = Modifier.fillMaxSize().then(
                    if (fitsWithoutScroll) Modifier else Modifier.horizontalScroll(sliderScroll)
                ),
                horizontalArrangement = if (fitsWithoutScroll) Arrangement.SpaceEvenly else Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                freqLabels.forEachIndexed { index, label ->
                    WinampVerticalEqSlider(
                        gainDb = eqState.gains[index],
                        freqLabel = label,
                        enabled = eqState.isEnabled,
                        onGainChange = { EqualizerEngine.setBandGain(index, it) },
                        trackHeight = sliderTrackHeight,
                        modifier = if (fitsWithoutScroll) Modifier.weight(1f)
                            else Modifier.width(DejaVuDimens.EqSliderTouchWidth)
                    )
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
    listState: LazyListState,
    lastScrolledTrackId: String?,
    onScrolledToTrack: (String) -> Unit,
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
    LaunchedEffect(activeIndex, state.trackId) {
        val trackId = state.trackId
        if (activeIndex >= 0 && trackId != null && trackId != lastScrolledTrackId) {
            listState.scrollToItem((activeIndex - 1).coerceAtLeast(0))
            onScrolledToTrack(trackId)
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
                        text = "Очередь пуста",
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
                                    .heightIn(min = 48.dp)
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
                                    style = DejaVuTypography.PlaylistRow.copy(fontSize = 12.sp),
                                    color = if (isCurrent) DejaVuColors.PlaylistActiveText else DejaVuColors.PlaylistTrackGreen,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                    modifier = Modifier.widthIn(min = 48.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    if (showScrollbar) {
                        WinampScrollbar(
                            state = listState,
                            modifier = Modifier.align(Alignment.CenterEnd).padding(2.dp)
                        )
                    }
                }
            }
        }

        // Нижняя панель статус-информации и быстрого перехода Winamp Playlist Editor
        val totalMs = queueTracks.sumOf { it.durationMs.coerceAtLeast(0L) }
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
                    minHeight = 48.dp,
                    faceVerticalInset = 10.dp,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("К треку")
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
