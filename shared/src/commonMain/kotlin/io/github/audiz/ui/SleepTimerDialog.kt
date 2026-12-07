package io.github.audiz.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.audiz.player.SleepTimerMath
import io.github.audiz.player.SleepTimerState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * ⏰ Диалог настройки «Таймера сна» с непрерывным 3-витковым спиральным слайдером (1..180 мин).
 */
@Composable
fun SleepTimerDialog(
    state: SleepTimerState,
    onStartTimer: (minutes: Int, finishAtEndOfTrack: Boolean) -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedMinutes by remember {
        mutableIntStateOf(
            if (state.isActive && state.remainingSeconds > 0L) {
                ((state.remainingSeconds + 59L) / 60L).toInt().coerceIn(SleepTimerMath.MIN_MINUTES, SleepTimerMath.MAX_MINUTES)
            } else {
                SleepTimerMath.clampMinutes(state.durationMinutes)
            }
        )
    }
    var finishAtEndOfTrack by remember { mutableStateOf(state.finishAtEndOfTrack) }
    val isDarkTheme = isAppThemeDark()

    BackHandler(onBack = onDismiss)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            val dialogModifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .heightIn(max = (maxHeight - 16.dp).coerceAtLeast(360.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )

            val scrollState = rememberScrollState()
            val headerBackdrop = remember { HeaderBackdropState() }
            AppDialogSurface(
                modifier = dialogModifier,
                isDarkTheme = isDarkTheme
            ) {
                CompositionLocalProvider(LocalHeaderBackdrop provides headerBackdrop) {
                    FloatingBarsLayout(
                        modifier = Modifier.fillMaxWidth(),
                        wrapContentHeight = true,
                        topBar = {
                            GlassFloatingDialogHeader(
                                title = "Таймер сна",
                                subtitle = "1 мин — 3 часа (шаг 1 мин)",
                                icon = Icons.Filled.Bedtime,
                                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
                                onDismiss = onDismiss
                            )
                        }
                    ) { topHeight, _ ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            TrackHeaderBackdrop(scrollState)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(scrollState)
                                    .padding(start = 20.dp, end = 20.dp, top = topHeight + 6.dp, bottom = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                // Активный статус таймера (если уже запущен)
                                if (state.isActive) {
                                    GlassSectionCard(
                                        cornerRadius = 16.dp,
                                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.40f),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text(
                                                    text = if (state.waitingForTrackEnd) {
                                                        "Ожидание конца трека"
                                                    } else {
                                                        "Осталось ${SleepTimerMath.formatCountdown(state.remainingSeconds)}"
                                                    },
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                                if (state.finishAtEndOfTrack && !state.waitingForTrackEnd) {
                                                    Text(
                                                        text = "Затем доиграет текущий трек",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = Color.White.copy(alpha = 0.72f)
                                                    )
                                                }
                                            }
                                            GlassTextAction(
                                                onClick = {
                                                    onCancelTimer()
                                                    onDismiss()
                                                },
                                                contentColor = MaterialTheme.colorScheme.error
                                            ) {
                                                Text("Отключить")
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(16.dp))
                                }

                                // 🌀 Спиральный круговой слайдер (1..180 мин, каждый час добавляет внешний виток)
                                SpiralSleepTimerPicker(
                                    minutes = selectedMinutes,
                                    onMinutesChange = { selectedMinutes = it },
                                    modifier = Modifier
                                        .size(252.dp)
                                )

                                Spacer(modifier = Modifier.height(16.dp))

                                // Переключатель «До конца трека»
                                GlassSectionCard(
                                    cornerRadius = 16.dp,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    GlassToggleRow(
                                        title = "До конца трека",
                                        subtitle = "Не обрывать песню на середине",
                                        checked = finishAtEndOfTrack,
                                        onCheckedChange = { finishAtEndOfTrack = it }
                                    )
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                // Кнопка «Запустить»
                                GlassPrimaryButton(
                                    onClick = {
                                        onStartTimer(selectedMinutes, finishAtEndOfTrack)
                                        onDismiss()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text(
                                        text = if (state.isActive) "Обновить таймер" else "Запустить",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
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
 * 🌀 Интерактивный спиральный круговой регулятор времени сна (1..180 мин).
 * - 1 полный оборот = 60 минут.
 * - Каждый новый час плавно наматывается снаружи от предыдущего витка.
 */
@Composable
private fun SpiralSleepTimerPicker(
    minutes: Int,
    onMinutesChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val currentMinutes by rememberUpdatedState(minutes)
    val currentOnChange by rememberUpdatedState(onMinutesChange)

    val accentPalette = LocalLiquidAccentPalette.current
    val accentColor = accentPalette.primary
    val accentSecondary = accentPalette.secondary
    val accentPink = accentPalette.primary

    Box(
        modifier = modifier
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val half = min(cx, cy)
                    val rStart = half * 0.42f
                    val rEnd = half * 0.90f
                    val pitch = (rEnd - rStart) / SleepTimerMath.MAX_TURNS.toFloat()

                    val dx0 = down.position.x - cx
                    val dy0 = down.position.y - cy
                    if (hypot(dx0, dy0) < rStart * 0.45f) {
                        return@awaitEachGesture
                    }
                    down.consume()

                    val initialMin = SleepTimerMath.tapToMinutes(dx0, dy0, rStart, pitch)
                    var lastEmitted = currentMinutes
                    if (initialMin != lastEmitted) {
                        lastEmitted = initialMin
                        currentOnChange(initialMin)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    var continuousMinutes = initialMin.toFloat()
                    var prevAngle = SleepTimerMath.touchToAngleRadians(dx0, dy0)

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()

                        val dx = change.position.x - cx
                        val dy = change.position.y - cy
                        if (hypot(dx, dy) < 8f) continue

                        val newAngle = SleepTimerMath.touchToAngleRadians(dx, dy)
                        continuousMinutes = SleepTimerMath.applyDragAngleDelta(
                            currentMinutes = continuousMinutes,
                            previousAngleRad = prevAngle,
                            newAngleRad = newAngle
                        )
                        prevAngle = newAngle

                        val snapped = SleepTimerMath.clampMinutes(continuousMinutes.roundToInt())
                        if (snapped != lastEmitted) {
                            lastEmitted = snapped
                            currentOnChange(snapped)
                            if (snapped % 15 == 0 || snapped == 1 || snapped == 180) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val half = min(cx, cy)
            val rStart = half * 0.42f
            val rEnd = half * 0.90f
            val pitch = (rEnd - rStart) / SleepTimerMath.MAX_TURNS.toFloat()
            val strokeWidthPx = (pitch * 0.46f).coerceIn(7.dp.toPx(), 12.dp.toPx())

            // Неактивный фон полной 3-витковой спирали (0..180 мин)
            val totalSteps = 270
            val bgPath = Path()
            for (i in 0..totalSteps) {
                val t = (i / totalSteps.toFloat()) * SleepTimerMath.MAX_TURNS
                val theta = t * (2f * PI.toFloat()) - (PI.toFloat() / 2f)
                val r = SleepTimerMath.spiralRadius(t, rStart, pitch)
                val x = cx + r * cos(theta)
                val y = cy + r * sin(theta)
                if (i == 0) bgPath.moveTo(x, y) else bgPath.lineTo(x, y)
            }
            drawPath(
                path = bgPath,
                color = Color.White.copy(alpha = 0.14f),
                style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
            )

            // Деления-ориентиры на каждые 15 минут
            for (turn in 0 until SleepTimerMath.MAX_TURNS) {
                for (q in 0 until 4) {
                    val t = turn + q * 0.25f
                    val theta = t * (2f * PI.toFloat()) - (PI.toFloat() / 2f)
                    val r = SleepTimerMath.spiralRadius(t, rStart, pitch)
                    drawCircle(
                        color = if (q == 0) Color.White.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.24f),
                        radius = if (q == 0) 2.5.dp.toPx() else 1.5.dp.toPx(),
                        center = Offset(cx + r * cos(theta), cy + r * sin(theta))
                    )
                }
            }

            // Активная дуга спирали до выбранного времени
            val activeTurns = SleepTimerMath.minutesToTurns(minutes)
            val activeSteps = (activeTurns * 90f).roundToInt().coerceAtLeast(2)
            val activePath = Path()
            var endPoint = Offset(cx, cy - rStart)
            for (i in 0..activeSteps) {
                val t = (i / activeSteps.toFloat()) * activeTurns
                val theta = t * (2f * PI.toFloat()) - (PI.toFloat() / 2f)
                val r = SleepTimerMath.spiralRadius(t, rStart, pitch)
                val x = cx + r * cos(theta)
                val y = cy + r * sin(theta)
                if (i == 0) activePath.moveTo(x, y) else activePath.lineTo(x, y)
                if (i == activeSteps) endPoint = Offset(x, y)
            }

            drawPath(
                path = activePath,
                brush = Brush.sweepGradient(
                    colors = listOf(accentColor, accentSecondary, accentPink, accentColor),
                    center = Offset(cx, cy)
                ),
                style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
            )

            // Ореол и ползунок на конце активного витка спирали
            drawCircle(
                color = accentColor.copy(alpha = 0.34f),
                radius = strokeWidthPx * 1.15f,
                center = endPoint
            )
            drawCircle(
                color = Color.White,
                radius = strokeWidthPx * 0.68f,
                center = endPoint
            )
            drawCircle(
                color = accentColor,
                radius = strokeWidthPx * 0.36f,
                center = endPoint
            )
        }

        // Показание времени в центре внутренней окружности
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = SleepTimerMath.formatDurationMinutes(minutes),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            Text(
                text = "$minutes мин",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.60f)
            )
        }
    }
}
