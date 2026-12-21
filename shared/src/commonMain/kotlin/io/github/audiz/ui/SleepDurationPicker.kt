package io.github.audiz.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.player.SleepTimerMath
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val presets = listOf(15, 30, 60, 120)

@Composable
internal fun SleepDurationPicker(minutes: Int, accent: Color, onChange: (Int) -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = minutes - 1)
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val tick = 10.dp
    val step = with(LocalDensity.current) { tick.roundToPx() }
    // Symmetric padding puts item zero at the pointer when the list is at rest.
    val position by remember(list, step) {
        derivedStateOf { 1f + list.firstVisibleItemIndex + list.firstVisibleItemScrollOffset.toFloat() / step }
    }
    var target by remember { mutableStateOf<Int?>(null) }
    val latestChange by rememberUpdatedState(onChange)
    LaunchedEffect(list, step) {
        snapshotFlow { SleepTimerMath.clampMinutes(position.roundToInt()) }.collect { value ->
            if (target == null && list.isScrollInProgress) {
                if (value % 5 == 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            if (target == null) latestChange(value)
        }
    }
    fun select(value: Int) {
        val next = SleepTimerMath.clampMinutes(value)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        target = next
        onChange(next)
        scope.launch {
            try {
                list.animateScrollToItem(next - 1)
            } finally {
                if (target == next) {
                    target = null
                    latestChange(SleepTimerMath.clampMinutes(position.roundToInt()))
                }
            }
        }
    }

    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, color = Color.White)
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(78.dp).clearAndSetSemantics {
            contentDescription = "Длительность в минутах"
            stateDescription = SleepTimerMath.formatDurationMinutes(minutes)
            progressBarRangeInfo = ProgressBarRangeInfo(
                minutes.toFloat(), 1f..SleepTimerMath.MAX_MINUTES.toFloat(), SleepTimerMath.MAX_MINUTES - 2
            )
            setProgress {
                select(it.roundToInt())
                true
            }
        }
    ) {
        LazyRow(
            state = list,
            flingBehavior = rememberSnapFlingBehavior(list),
            contentPadding = PaddingValues(horizontal = (maxWidth - tick) / 2),
            modifier = Modifier.fillMaxSize().pointerInput(step) {
                detectTapGestures { point ->
                    select((position + (point.x - size.width / 2f) / step).roundToInt())
                }
            }
        ) {
            items(SleepTimerMath.MAX_MINUTES) { Spacer(Modifier.width(tick).fillMaxHeight()) }
        }
        Canvas(Modifier.matchParentSize()) {
            val current = position
            val radius = (center.x / step).toInt() + 1
            val start = (current.toInt() - radius).coerceAtLeast(1)
            val end = (current.toInt() + radius).coerceAtMost(SleepTimerMath.MAX_MINUTES)
            val y = 31.dp.toPx()
            for (minute in start..end) {
                val x = center.x + (minute - current) * step
                val fade = ((center.x - abs(x - center.x)) / (size.width * .22f)).coerceIn(0f, 1f)
                val major = minute % 5 == 0 || minute == 1
                val half = if (major) 11.dp.toPx() else 5.dp.toPx()
                drawLine(Color.White.copy(alpha = fade * if (major) .78f else .32f),
                    Offset(x, y - half), Offset(x, y + half), 1.5.dp.toPx(), StrokeCap.Round)
                if (major) {
                    val label = measurer.measure(minute.toString(), labelStyle)
                    drawText(label, topLeft = Offset(x - label.size.width / 2f, 49.dp.toPx()), alpha = fade * .78f)
                }
            }
            drawCircle(Brush.radialGradient(listOf(accent.copy(.35f), Color.Transparent),
                Offset(center.x, y), 24.dp.toPx()), 24.dp.toPx(), Offset(center.x, y))
            drawLine(accent, Offset(center.x, 14.dp.toPx()), Offset(center.x, 47.dp.toPx()),
                3.dp.toPx(), StrokeCap.Round)
            drawCircle(accent, 3.dp.toPx(), Offset(center.x, 10.dp.toPx()))
        }
    }
    TimerPresets(minutes, accent, ::select)
}

@Composable
private fun TimerPresets(minutes: Int, accent: Color, select: (Int) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(CircleShape).background(Color.Black.copy(.19f))
            .border(1.dp, Color.White.copy(.09f), CircleShape).padding(3.dp)
    ) {
        val width = maxWidth / presets.size
        val index = presets.indexOf(minutes)
        var lastIndex by remember { mutableIntStateOf(index.coerceAtLeast(0)) }
        LaunchedEffect(index) { if (index >= 0) lastIndex = index }
        val destination = width * (if (index >= 0) index else lastIndex)
        val offset by animateDpAsState(destination, spring(.74f, 420f))
        val opacity by animateFloatAsState(if (index >= 0) 1f else 0f)
        Box(Modifier.offset(x = offset).width(width).height(44.dp)
            .graphicsLayer {
                scaleX = 1f + (abs((destination - offset).toPx()) / size.width).coerceAtMost(.24f)
                alpha = opacity
            }
            .background(Brush.verticalGradient(listOf(accent.copy(.42f), accent.copy(.18f))), CircleShape)
            .border(1.dp, accent.copy(.58f), CircleShape))
        Row {
            presets.forEach { value ->
                Box(Modifier.weight(1f).height(44.dp).clip(CircleShape)
                    .selectable(minutes == value, role = Role.RadioButton, onClick = { select(value) }),
                    contentAlignment = Alignment.Center) {
                    Text(SleepTimerMath.formatDurationMinutes(value), color = Color.White,
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
