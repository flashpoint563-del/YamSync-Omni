package io.github.audiz.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.audiz.DispatcherIO
import io.github.audiz.ui.dejavu.WinampSilverButton
import io.github.audiz.currentTimeMillis
import io.github.audiz.localClockTime
import io.github.audiz.player.SleepTimerMath
import io.github.audiz.player.SleepTimerState
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun SleepTimerDialog(
    state: SleepTimerState,
    coverUri: String?,
    onRememberDuration: (Int) -> Unit,
    onStartTimer: (Int, Boolean) -> Unit,
    onExtend: (Int) -> Unit,
    onFinishTrackChange: (Boolean) -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    var minutes by rememberSaveable { mutableIntStateOf(state.durationMinutes) }
    var finishTrack by rememberSaveable { mutableStateOf(state.finishAtEndOfTrack) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val running = state.isActive && !editing
    val dismiss = {
        if (!state.isActive) onRememberDuration(minutes)
        onDismiss()
    }
    val bitmap = rememberCoverBitmap(coverUri)
    val palette by produceState(CoverImageLoader.getCachedPalette(coverUri), bitmap, coverUri) {
        value = CoverImageLoader.getCachedPalette(coverUri)
            ?: withContext(DispatcherIO) { extractAmbilightPalette(bitmap, coverUri) }
    }
    val coverColor = palette?.dominant1?.takeIf {
        maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) > .12f
    }
    val tint by animateColorAsState(coverColor ?: LocalLiquidAccentPalette.current.primary, tween(450))
    val accent = lerp(tint, Color.White, .55f)
    val threshold = with(LocalDensity.current) { 76.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    val shift by animateFloatAsState(drag, spring(.8f, 750f))
    BackHandler(onBack = dismiss)
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismiss
            ).padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            AppDialogSurface(
                modifier = Modifier.widthIn(max = 410.dp).fillMaxWidth()
                    .graphicsLayer {
                        translationY = shift
                        alpha = 1f - .28f * (shift / threshold).coerceIn(0f, 1f)
                    }
                    .clickable(remember { MutableInteractionSource() }, indication = null) {},
                cornerRadius = 32.dp
            ) {
                val scroll = rememberScrollState()
                Column(
                    Modifier.fillMaxWidth().drawBehind {
                        drawRect(Brush.radialGradient(
                            listOf(tint.copy(.36f), Color.Transparent),
                            Offset(size.width * .28f, size.height * .18f), size.width * .74f
                        ))
                    }.verticalScroll(scroll).draggable(
                        orientation = Orientation.Vertical,
                        enabled = scroll.maxValue == 0,
                        state = rememberDraggableState { drag = (drag + it).coerceAtLeast(0f) },
                        onDragStopped = { velocity ->
                            if (drag > threshold || (drag > threshold / 4 && velocity > 1100f)) dismiss()
                            drag = 0f
                        }
                    ).padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 20.dp)
                        .animateContentSize(spring(.86f, 480f)),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.width(32.dp).height(4.dp).background(Color.White.copy(.24f), CircleShape))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Таймер сна", Modifier.weight(1f), color = Color.White,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = dismiss) {
                            Box(Modifier.size(32.dp).background(Color.White.copy(.1f), CircleShape),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Close, "Закрыть", Modifier.size(18.dp), tint = Color.White)
                            }
                        }
                    }
                    TimerDisplay(state, running, minutes, finishTrack, accent)
                    Spacer(Modifier.height(12.dp))
                    AnimatedContent(
                        targetState = running,
                        transitionSpec = { (fadeIn(tween(190, 80)) + expandVertically()) togetherWith
                            (fadeOut(tween(100)) + shrinkVertically()) },
                        label = "Timer controls"
                    ) { active ->
                        if (active) {
                            CountdownControls(state, accent, onExtend, onFinishTrackChange, onEdit = {
                                minutes = state.durationMinutes
                                finishTrack = state.finishAtEndOfTrack
                                editing = true
                            }, onCancel = {
                                onCancelTimer()
                                onDismiss()
                            })
                        } else {
                            Column {
                                SleepDurationPicker(minutes, accent) { minutes = it }
                                Spacer(Modifier.height(12.dp))
                                GlassToggleRow("Доиграть трек", finishTrack, { finishTrack = it },
                                    subtitle = "Не прерывать песню, когда время выйдет")
                                Spacer(Modifier.height(12.dp))
                                GlassPrimaryButton(
                                    onClick = {
                                        onStartTimer(minutes, finishTrack)
                                        editing = false
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                    cornerRadius = 26.dp
                                ) {
                                    Text(if (state.isActive) "Перезапустить" else "Запустить", fontSize = 16.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimerDisplay(
    state: SleepTimerState,
    running: Boolean,
    minutes: Int,
    finishTrack: Boolean,
    accent: Color
) {
    val waiting = running && state.waitingForTrackEnd
    val seconds = if (running) state.remainingSeconds else minutes * 60L
    var now by remember { mutableLongStateOf(currentTimeMillis()) }
    LaunchedEffect(running) {
        while (!running) {
            now = currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val deadline = (if (running) currentTimeMillis() else now) + seconds * 1000L
    val clock = remember(deadline / 60_000L) { localClockTime(deadline) }
    val value = when {
        waiting -> "До конца трека"
        running -> SleepTimerMath.formatCountdown(seconds)
        else -> SleepTimerMath.formatDurationMinutes(minutes)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Box(Modifier.size(52.dp).drawBehind {
            drawCircle(Brush.radialGradient(listOf(accent.copy(.55f), Color.Transparent)))
            drawCircle(Color.White.copy(.93f), 2.dp.toPx(), Offset(size.width * .68f, size.height * .27f))
            drawCircle(accent, 1.dp.toPx(), Offset(size.width * .8f, size.height * .42f))
        }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Bedtime, null, Modifier.size(34.dp), tint = accent)
            Icon(Icons.Default.Bedtime, null, Modifier.offset((-1).dp, (-1).dp).size(32.dp), tint = Color.White.copy(.74f))
        }
        if (running && !waiting) {
            // Keep the hours column when crossing 1:00:00 so the moon and separators stay put.
            val digits = if (state.totalSeconds >= 3600 && seconds < 3600) "0:$value" else value
            CountdownDigits(digits)
        } else {
            // Keep the same columns and baseline throughout a drag, including 59 → 60.
            val selection = "${minutes / 60} ч ${(minutes % 60).toString().padStart(2, '0')} мин"
            Text(
                text = if (waiting) value else selection,
                modifier = Modifier.clearAndSetSemantics { contentDescription = value },
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (waiting) 24.sp else 34.sp,
                style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                maxLines = 1
            )
        }
    }
    Text(
        when {
            waiting -> "Музыка остановится после этого трека"
            (if (running) state.finishAtEndOfTrack else finishTrack) -> "Таймер до $clock · Затем доиграет трек"
            else -> "Остановка в $clock"
        },
        color = Color.White.copy(.74f), style = MaterialTheme.typography.bodyMedium
    )
}

@Composable
private fun CountdownDigits(value: String) {
    val style = MaterialTheme.typography.displaySmall.copy(
        color = Color.White,
        fontWeight = FontWeight.SemiBold,
        fontSize = 42.sp,
        fontFeatureSettings = "tnum",
        textAlign = TextAlign.Center
    )
    val measurer = rememberTextMeasurer(cacheSize = 10)
    val digitWidth = remember(measurer, style) {
        ('0'..'9').maxOf { measurer.measure(it.toString(), style).size.width }
    }
    val width = with(LocalDensity.current) { digitWidth.toDp() }
    Row(Modifier.clearAndSetSemantics { contentDescription = value }) {
        value.forEach { character ->
            if (character == ':') {
                Text(":", style = style)
            } else {
                Crossfade(
                    targetState = character,
                    modifier = Modifier.width(width),
                    animationSpec = tween(180, easing = LinearEasing),
                    label = "Countdown digit"
                ) { digit ->
                    Text(digit.toString(), Modifier.fillMaxWidth(), style = style, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun SleepTimerCapsule(
    state: PlayerBarState,
    actions: PlayerBarActions,
    modifier: Modifier,
    capsuleSurface: Modifier = Modifier,
    morphProgress: () -> Float
) {
    AnimatedVisibility(
        visible = state.isSleepTimerActive,
        modifier = modifier.padding(end = 2.dp).graphicsLayer {
            if (state.designStyle == AppDesignStyle.DEJA_VU) {
                alpha = 1f - smoothStep01(0f, .14f, morphProgress())
            }
        },
        enter = fadeIn(tween(220)) + expandVertically(expandFrom = Alignment.Bottom),
        exit = fadeOut(tween(180)) + shrinkVertically(shrinkTowards = Alignment.Bottom)
    ) {
        val label = if (state.sleepTimerWaitingForTrackEnd) "До конца трека"
            else SleepTimerMath.formatCountdown(state.sleepTimerRemainingSeconds)
        val open: () -> Unit = {
            if (morphProgress() < .01f) actions.onOpenSleepTimer?.invoke()
        }
        val dark = isAppThemeDark()
        val content: @Composable RowScope.() -> Unit = {
            Icon(Icons.Default.Bedtime, "Таймер сна", Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        if (state.designStyle == AppDesignStyle.DEJA_VU) {
            WinampSilverButton(onClick = open, modifier = Modifier.padding(bottom = 4.dp),
                minHeight = 30.dp, contentPadding = PaddingValues(horizontal = 10.dp), content = content)
        } else {
            CompositionLocalProvider(LocalContentColor provides if (dark) Color.White else Color(0xFF0F172A)) {
                Row(Modifier.padding(bottom = 6.dp)
                    .then(capsuleSurface)
                    .clickable(onClick = open).padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, content = content)
            }
        }
    }
}

@Composable
private fun CountdownControls(
    state: SleepTimerState,
    accent: Color,
    onExtend: (Int) -> Unit,
    onFinishTrackChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onCancel: () -> Unit
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!state.waitingForTrackEnd) {
            val progress by animateFloatAsState(
                state.remainingSeconds.toFloat() / state.totalSeconds.coerceAtLeast(1L), tween(500)
            )
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(.16f))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(accent, Color.White)), CircleShape))
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(5, 15).forEach { extra ->
                    OutlinedButton(
                        enabled = state.remainingSeconds + extra * 60L <= SleepTimerMath.MAX_MINUTES * 60L,
                        onClick = { onExtend(extra) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) { Text("+$extra мин") }
                }
            }
            Spacer(Modifier.height(8.dp))
            GlassToggleRow("Доиграть трек", state.finishAtEndOfTrack, onFinishTrackChange)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = onEdit, modifier = Modifier.weight(1f)) { Text("Изменить", color = Color.White) }
            GlassPrimaryButton(onClick = onCancel, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                cornerRadius = 24.dp) { Text("Отключить") }
        }
    }
}
