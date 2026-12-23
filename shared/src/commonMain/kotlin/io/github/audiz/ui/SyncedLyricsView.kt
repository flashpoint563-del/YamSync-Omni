package io.github.audiz.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.audiz.loadAppConfig
import io.github.audiz.saveAppConfig
import kotlin.math.roundToInt
import io.github.audiz.SearchViewModel
import io.github.audiz.currentTimeMillis
import io.github.audiz.models.LrcParser
import io.github.audiz.models.LyricLine
import io.github.audiz.models.TrackLyrics
import kotlinx.coroutines.delay

/**
 * 🎤 Панель отображения синхронизированного (LRC) или обычного текста песни.
 * Оптимизирована по ресурсам: высокочастотный опрос позиции (~85 мс) работает
 * только когда панель видна, трек синхронизирован и воспроизведение не на паузе,
 * а список перестраивается только при смене активной строки.
 */
@Composable
fun SyncedLyricsPanel(
    lyrics: TrackLyrics?,
    isLoading: Boolean,
    errorMessage: String?,
    currentPositionMs: Long,
    isPlaying: Boolean,
    isPaused: Boolean,
    livePositionProvider: (() -> Long)?,
    onSeek: (Long) -> Unit,
    onRetry: (() -> Unit)?,
    contentColor: Color,
    subtitleColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier,
    centeredText: Boolean = false,
    positionStateProvider: (() -> Long)? = null,
    scrubPositionProvider: (() -> Long?)? = null,
    fontFamily: FontFamily? = null,
    syncedFontSize: TextUnit = 26.sp,
    unsyncedFontSize: TextUnit = 18.sp
) {
    val isObscured = LocalBackdropObscured.current
    val isSynced = lyrics?.isSynced == true && lyrics.lines.isNotEmpty()
    val currentLiveProvider by rememberUpdatedState(livePositionProvider)
    val currentStateProvider by rememberUpdatedState(positionStateProvider)
    val currentPosFallback by rememberUpdatedState(currentPositionMs)

    fun readBestPositionMs(): Long {
        val live = currentLiveProvider?.invoke()
        if (live != null && live >= 0L) return live
        val statePos = currentStateProvider?.invoke()
        if (statePos != null && statePos >= 0L) return statePos
        return currentPosFallback.coerceAtLeast(0L)
    }

    var livePosMs by remember(lyrics?.trackKey) {
        mutableLongStateOf(readBestPositionMs())
    }

    // Синхронизируем позицию при паузе, возобновлении или перемотке (в т.ч. когда currentPositionMs == 0L на мобильных)
    LaunchedEffect(lyrics?.trackKey, isPlaying, isPaused, positionStateProvider, isObscured) {
        if (isObscured) return@LaunchedEffect
        val provider = positionStateProvider ?: return@LaunchedEffect
        snapshotFlow { provider() }
            .collect { statePos ->
                val resolved = if (isPlaying && !isPaused) {
                    currentLiveProvider?.invoke()?.takeIf { it >= 0L } ?: statePos
                } else {
                    val live = currentLiveProvider?.invoke()?.takeIf { it >= 0L }
                    if (statePos > 0L) statePos else (live ?: statePos)
                }
                if (resolved >= 0L) {
                    livePosMs = resolved
                }
            }
    }

    LaunchedEffect(currentPositionMs, isPlaying, isPaused, lyrics?.trackKey, positionStateProvider, isObscured) {
        if (isObscured || positionStateProvider != null) return@LaunchedEffect
        val resolved = currentLiveProvider?.invoke()?.takeIf { it >= 0L } ?: currentPositionMs
        if (resolved >= 0L) {
            livePosMs = resolved
        }
    }

    val hasWordTimings = remember(lyrics) { lyrics?.lines?.any { it.words.isNotEmpty() } == true }
    LaunchedEffect(isSynced, isPlaying, isPaused, lyrics?.trackKey, hasWordTimings, livePositionProvider, isObscured) {
        if (isObscured || !isSynced || !isPlaying || isPaused || livePositionProvider == null) return@LaunchedEffect
        while (true) {
            val pos = livePositionProvider()
            if (pos >= 0L) {
                livePosMs = pos
            }
            delay(if (hasWordTimings) 24L else 85L)
        }
    }

    // Синхронизация позиции во время скраббинга полосы прогресса
    LaunchedEffect(isSynced, lyrics?.trackKey, scrubPositionProvider, isObscured) {
        if (isObscured || !isSynced || scrubPositionProvider == null) return@LaunchedEffect
        snapshotFlow { scrubPositionProvider() }
            .collect { scrubPos ->
                if (scrubPos != null && scrubPos >= 0L) {
                    livePosMs = scrubPos
                } else if (scrubPos == null) {
                    val resolved = readBestPositionMs()
                    if (resolved >= 0L) {
                        livePosMs = resolved
                    }
                }
            }
    }

    val lines = lyrics?.lines.orEmpty()
    val isScrubbing by remember(scrubPositionProvider, isSynced) {
        derivedStateOf { isSynced && scrubPositionProvider?.invoke() != null }
    }
    val route = if (isSynced) lyricsAudioRoute() else ""
    val delayKey = "lyrics_output_delay_ms_$route"
    var delayMs by remember(delayKey) {
        mutableIntStateOf(loadAppConfig(delayKey)?.toIntOrNull()?.coerceIn(-1000, 1000) ?: 0)
    }
    val displayPosition = remember(lyrics?.trackKey, scrubPositionProvider, delayKey) {
        derivedStateOf { scrubPositionProvider?.invoke() ?: (livePosMs - delayMs) }
    }
    val activeLineIndex by remember(lines, isSynced, displayPosition) {
        derivedStateOf {
            if (!isSynced) {
                -1
            } else {
                val pos = displayPosition.value
                LrcParser.findActiveLineIndex(lines, pos)
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        when {
            isLoading -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(32.dp),
                        strokeWidth = 2.5.dp,
                        color = accentColor
                    )
                    Text(
                        text = "Загрузка текста...",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = fontFamily,
                            fontWeight = FontWeight.Medium
                        ),
                        color = subtitleColor
                    )
                }
            }

            lyrics?.isInstrumental == true -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = subtitleColor.copy(alpha = 0.7f),
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = "Инструментальная композиция",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = fontFamily,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = contentColor,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "В этом треке нет слов",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = fontFamily),
                        color = subtitleColor,
                        textAlign = TextAlign.Center
                    )
                }
            }

            lyrics == null || lines.isEmpty() -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lyrics,
                        contentDescription = null,
                        tint = subtitleColor.copy(alpha = 0.65f),
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = errorMessage ?: "Текст для этого трека не найден",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = fontFamily,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = contentColor.copy(alpha = 0.9f),
                        textAlign = TextAlign.Center
                    )
                    if (onRetry != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(contentColor.copy(alpha = 0.10f))
                                .border(0.75.dp, contentColor.copy(alpha = 0.18f), CircleShape)
                                .clickable(onClick = onRetry)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Повторить",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = fontFamily),
                                color = contentColor
                            )
                        }
                    }
                }
            }

            else -> {
                val listState = rememberLazyListState()
                var manualScrollPauseUntilMs by remember(lyrics.trackKey) { mutableLongStateOf(0L) }
                var isUserDragging by remember(lyrics.trackKey) { mutableStateOf(false) }
                var forceScrollNonce by remember(lyrics.trackKey) { mutableIntStateOf(0) }

                // Определяем только реальную ручную прокрутку (тач-жесты / колесо мыши / тачпад),
                // не реагируя на программный animateScrollToItem.
                val manualScrollDetector = remember(lyrics.trackKey) {
                    object : NestedScrollConnection {
                        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                            if (source == NestedScrollSource.UserInput && available.y != 0f) {
                                manualScrollPauseUntilMs = currentTimeMillis() + 3500L
                            }
                            return Offset.Zero
                        }

                        override suspend fun onPreFling(available: Velocity): Velocity {
                            if (available.y != 0f) {
                                manualScrollPauseUntilMs = currentTimeMillis() + 3500L
                            }
                            return Velocity.Zero
                        }
                    }
                }

                LaunchedEffect(listState, lyrics.trackKey) {
                    isUserDragging = false
                    listState.interactionSource.interactions.collect { interaction ->
                        when (interaction) {
                            is DragInteraction.Start -> {
                                isUserDragging = true
                                manualScrollPauseUntilMs = currentTimeMillis() + 3500L
                            }
                            is DragInteraction.Stop, is DragInteraction.Cancel -> {
                                isUserDragging = false
                                manualScrollPauseUntilMs = currentTimeMillis() + 3500L
                            }
                        }
                    }
                }

                // Haptic-отклик при перескакивании на другую строку во время скраббинга
                val haptic = LocalHapticFeedback.current
                var wasScrubbing by remember(lyrics.trackKey) { mutableStateOf(false) }
                var lastScrubHapticLineIndex by remember(lyrics.trackKey) { mutableIntStateOf(-2) }
                var lastScrubHapticTimeMs by remember(lyrics.trackKey) { mutableLongStateOf(0L) }

                LaunchedEffect(isScrubbing, activeLineIndex, isSynced, lyrics.trackKey) {
                    if (!isSynced || !isScrubbing) {
                        wasScrubbing = false
                        lastScrubHapticLineIndex = -2
                        return@LaunchedEffect
                    }
                    if (!wasScrubbing) {
                        wasScrubbing = true
                        lastScrubHapticLineIndex = activeLineIndex
                        lastScrubHapticTimeMs = currentTimeMillis()
                    } else if (activeLineIndex != lastScrubHapticLineIndex) {
                        lastScrubHapticLineIndex = activeLineIndex
                        val now = currentTimeMillis()
                        if (now - lastScrubHapticTimeMs >= 25L) {
                            lastScrubHapticTimeMs = now
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }

                // Автоскролл: удерживаем активную строку второй сверху (под предыдущей строкой)
                LaunchedEffect(activeLineIndex, isSynced, isScrubbing, lyrics.trackKey, forceScrollNonce) {
                    if (!isSynced) return@LaunchedEffect
                    if (isScrubbing) {
                        isUserDragging = false
                        manualScrollPauseUntilMs = 0L
                        val topAnchorIndex = if (activeLineIndex < 0) 0 else findTopAnchorIndex(lines, activeLineIndex)
                        listState.scrollToItem(
                            index = topAnchorIndex,
                            scrollOffset = 0
                        )
                        return@LaunchedEffect
                    }
                    if (activeLineIndex < 0) {
                        listState.scrollToItem(0)
                        return@LaunchedEffect
                    }
                    while (isUserDragging || currentTimeMillis() < manualScrollPauseUntilMs) {
                        val remainingMs = if (isUserDragging) {
                            100L
                        } else {
                            (manualScrollPauseUntilMs - currentTimeMillis()).coerceIn(50L, 500L)
                        }
                        delay(remainingMs)
                    }
                    val topAnchorIndex = findTopAnchorIndex(lines, activeLineIndex)
                    listState.animateScrollToItem(
                        index = topAnchorIndex,
                        scrollOffset = 0
                    )
                }

                val edgeFadeBrush = remember {
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.015f to Color.Black,
                        0.88f to Color.Black,
                        1.0f to Color.Transparent
                    )
                }

                var delayControlsVisible by remember { mutableStateOf(false) }
                BackHandler(enabled = delayControlsVisible) { delayControlsVisible = false }

                Box(modifier = Modifier.fillMaxSize()) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize().clipToBounds()) {
                        val bottomPad = if (isSynced) (maxHeight - 56.dp).coerceAtLeast(120.dp) else 24.dp

                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                top = 12.dp,
                                bottom = bottomPad,
                                start = 6.dp,
                                end = 6.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(if (isSynced) 10.dp else 10.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(manualScrollDetector)
                                .graphicsLayer {
                                    compositingStrategy = CompositingStrategy.Offscreen
                                }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = edgeFadeBrush,
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                        ) {
                            itemsIndexed(
                                items = lines,
                                key = { idx, line -> "${idx}_${line.timeMs}" }
                            ) { index, line ->
                                if (line.text.isEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                } else {
                                    val isActive = isSynced && index == activeLineIndex
                                    val isPast = isSynced && activeLineIndex >= 0 && index < activeLineIndex
                                    LyricLineRow(
                                        line = line,
                                        wordPosition = if (isActive && line.words.isNotEmpty()) displayPosition.value else null,
                                        isSynced = isSynced,
                                        isActive = isActive,
                                        isPast = isPast,
                                        contentColor = contentColor,
                                        subtitleColor = subtitleColor,
                                        centered = centeredText,
                                        fontFamily = fontFamily,
                                        syncedFontSize = syncedFontSize,
                                        unsyncedFontSize = unsyncedFontSize,
                                        onLongClick = if (isSynced) {
                                            {
                                                if (!delayControlsVisible) {
                                                    delayControlsVisible = true
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                }
                                            }
                                        } else null,
                                        onClick = if (isSynced && line.timeMs >= 0L) {
                                            {
                                                isUserDragging = false
                                                manualScrollPauseUntilMs = 0L
                                                livePosMs = line.timeMs
                                                forceScrollNonce++
                                                onSeek(line.timeMs)
                                            }
                                        } else null
                                    )
                                }
                            }

                            item(key = "lyrics_footer_badge") {
                                val badgeText = if (isSynced) {
                                    "${lyrics.source.label} • Нажмите на строку для перемотки"
                                } else {
                                    "${lyrics.source.label} • Текст без таймингов"
                                }
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = fontFamily,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = subtitleColor.copy(alpha = 0.65f),
                                    textAlign = if (centeredText) TextAlign.Center else TextAlign.Start,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 14.dp)
                                )
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = delayControlsVisible && isSynced,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                        enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 3 },
                        exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 3 }
                    ) {
                        Surface(
                            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(when {
                                        delayMs < 0 -> "На ${-delayMs} мс раньше"
                                        delayMs > 0 -> "На $delayMs мс позже"
                                        else -> "Без сдвига"
                                    })
                                    TextButton(onClick = { delayControlsVisible = false }) { Text("Готово") }
                                }
                                Slider(
                                    value = delayMs.toFloat(),
                                    onValueChange = { delayMs = (it / 10).roundToInt() * 10 },
                                    onValueChangeFinished = { saveAppConfig(delayKey, delayMs.toString()) },
                                    valueRange = -1000f..1000f
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricLineRow(
    line: LyricLine,
    wordPosition: Long?,
    isSynced: Boolean,
    isActive: Boolean,
    isPast: Boolean,
    contentColor: Color,
    subtitleColor: Color,
    centered: Boolean,
    fontFamily: FontFamily?,
    syncedFontSize: TextUnit,
    unsyncedFontSize: TextUnit,
    onLongClick: (() -> Unit)?,
    onClick: (() -> Unit)?
) {
    val targetColor = when {
        !isSynced -> contentColor.copy(alpha = 0.90f)
        isActive -> contentColor
        isPast -> subtitleColor.copy(alpha = 0.42f)
        else -> subtitleColor.copy(alpha = 0.66f)
    }
    val animatedColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "lyricColor"
    )
    val animatedScale by animateFloatAsState(
        targetValue = if (isActive) 1.00f else 0.82f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "lyricScale"
    )

    val rowModifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .then(
            if (onClick != null) {
                Modifier
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onLongClick = onLongClick,
                        onClick = onClick
                    )
                    .pointerHoverIcon(PointerIcon.Hand)
            } else {
                Modifier
            }
        )
        .padding(start = 6.dp, end = 6.dp, top = 5.dp, bottom = 3.dp)
        .graphicsLayer {
            if (isSynced) {
                scaleX = animatedScale
                scaleY = animatedScale
                transformOrigin = if (centered) TransformOrigin(0.5f, 0.5f) else TransformOrigin(0f, 0.5f)
            }
        }

    val wordHighlightColor = MaterialTheme.colorScheme.primary
    val highlightedText = if (wordPosition == null || line.words.isEmpty()) {
        androidx.compose.ui.text.AnnotatedString(line.text)
    } else {
        val highlights = line.words.mapIndexed { index, word ->
            val end = word.endMs ?: line.words.getOrNull(index + 1)?.startMs ?: Long.MAX_VALUE
            animateFloatAsState(
                targetValue = if (wordPosition >= word.startMs && wordPosition < end) 1f else 0f,
                animationSpec = tween(durationMillis = 65),
                label = "wordHighlight"
            ).value
        }
        androidx.compose.ui.text.buildAnnotatedString {
            line.words.forEachIndexed { index, word ->
                val highlight = highlights[index]
                val start = length
                append(word.text)
                if (highlight > 0f) {
                    addStyle(
                        androidx.compose.ui.text.SpanStyle(
                            color = androidx.compose.ui.graphics.lerp(animatedColor, wordHighlightColor, highlight)
                        ),
                        start,
                        length
                    )
                }
            }
        }
    }

    Text(
        text = highlightedText,
        style = MaterialTheme.typography.titleLarge.copy(
            fontFamily = fontFamily,
            fontSize = if (isSynced) syncedFontSize else unsyncedFontSize,
            lineHeight = if (isSynced) syncedFontSize * 1.32f else unsyncedFontSize * 1.44f,
            fontWeight = if (isActive || !isSynced) FontWeight.Bold else FontWeight.SemiBold
        ),
        color = animatedColor,
        textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        modifier = rowModifier
    )
}

/**
 * Возвращает индекс строки, которая должна оказаться на самом верху списка,
 * чтобы активная строка располагалась второй сверху (под предыдущей непустой строкой).
 */
internal fun findTopAnchorIndex(lines: List<LyricLine>, activeIndex: Int): Int {
    if (activeIndex <= 0 || lines.isEmpty()) return 0
    val clampedActive = activeIndex.coerceAtMost(lines.lastIndex)
    for (i in (clampedActive - 1) downTo 0) {
        if (lines[i].text.isNotEmpty()) {
            return i
        }
    }
    return 0
}

/**
 * 🖥️ Диалоговое окно с синхронизированным текстом песни для десктопа.
 */
@Composable
fun LyricsDialog(
    viewModel: SearchViewModel,
    onDismiss: () -> Unit
) {
    val isDarkTheme = isAppThemeDark()
    val title = viewModel.playerTrackTitle.ifBlank { "Текст песни" }
    val artist = viewModel.playerArtistName

    BackHandler(onBack = onDismiss)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            val dialogModifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .heightIn(min = 340.dp, max = (maxHeight * 0.85f).coerceAtLeast(360.dp))

            val bodyContent: @Composable () -> Unit = {
                val contentColor = MaterialTheme.colorScheme.onSurface
                val subtitleColor = MaterialTheme.colorScheme.onSurfaceVariant
                val accentColor = MaterialTheme.colorScheme.primary

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    GlassDialogHeader(
                        title = title,
                        subtitle = artist.ifBlank { null },
                        icon = Icons.Filled.Lyrics,
                        iconTint = accentColor,
                        onDismiss = onDismiss
                    )

                    GlassDivider(modifier = Modifier.padding(vertical = 10.dp))

                    SyncedLyricsPanel(
                        lyrics = viewModel.currentLyrics,
                        isLoading = viewModel.isLyricsLoading,
                        errorMessage = viewModel.lyricsError,
                        currentPositionMs = viewModel.playerPositionMs,
                        isPlaying = viewModel.playerIsPlaying,
                        isPaused = viewModel.playerIsPaused,
                        livePositionProvider = { viewModel.getLivePlaybackPositionMs() },
                        positionStateProvider = { viewModel.playerPositionMs },
                        onSeek = { ms -> viewModel.seekPlayer(ms) },
                        onRetry = { viewModel.retryLoadLyrics() },
                        contentColor = contentColor,
                        subtitleColor = subtitleColor,
                        accentColor = accentColor,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }

            AppDialogSurface(
                modifier = dialogModifier,
                isDarkTheme = isDarkTheme
            ) {
                bodyContent()
            }
        }
    }
}
