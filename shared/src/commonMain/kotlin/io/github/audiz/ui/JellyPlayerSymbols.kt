package io.github.audiz.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

// Keep the 24 × 24 Material viewport, including the original optical margins.
@Composable
private fun PlayerSymbol(size: Dp, draw: DrawScope.() -> Unit) {
    Canvas(Modifier.size(size)) {
        scale(this.size.minDimension / 24f, pivot = Offset.Zero, block = draw)
    }
}

@Composable
internal fun JellyPlayPauseSymbol(playing: Boolean, tint: Color) {
    val split by animateFloatAsState(
        if (playing) 1f else 0f,
        spring(dampingRatio = 0.57f, stiffness = 245f)
    )
    PlayerSymbol(42.dp) {
        val t = split.coerceIn(0f, 1f)
        val bulge = 4f * t * (1f - t)
        val gap = 2f * ((split - 0.32f) / 0.68f).coerceAtLeast(0f)
        val seam = 13f - t
        val left = 8f - 2f * split - 0.65f * bulge
        val right = 19f - t + 0.6f * bulge
        val neck = if (t <= 0.32f) {
            (42f / 11f) + (1.25f - 42f / 11f) * (t / 0.32f)
        } else {
            1.25f + 5.75f * ((t - 0.32f) / 0.68f)
        }
        val tip = 7f * t
        val round = 1.3f * bulge
        // Both halves share a waist until the two inner edges separate.
        val shape = Path().apply {
            moveTo(left, 5f + round)
            quadraticTo(left, 5f, left + round, 5f)
            val innerLeft = seam - gap
            val innerRight = seam + gap
            val shoulder = (7f + neck) * 0.5f - 1.5f * bulge
            val outer = (tip + neck) * 0.5f - 0.65f * bulge
            quadraticTo((left + innerLeft) / 2f, 12f - shoulder, innerLeft, 12f - neck)
            if (gap > 0f) {
                quadraticTo(innerLeft - bulge * gap, 12f, innerLeft, 12f + neck)
                quadraticTo((left + innerLeft) / 2f, 12f + shoulder, left + round, 19f)
                quadraticTo(left, 19f, left, 19f - round)
                close()
                moveTo(innerRight, 12f - neck)
            }
            quadraticTo((right + innerRight) / 2f, 12f - outer, right - round, 12f - tip)
            quadraticTo(right, 12f - tip, right, 12f - tip + round)
            lineTo(right, 12f + tip - round)
            quadraticTo(right, 12f + tip, right - round, 12f + tip)
            quadraticTo((right + innerRight) / 2f, 12f + outer, innerRight, 12f + neck)
            if (gap > 0f) {
                quadraticTo(innerRight + bulge * gap, 12f, innerRight, 12f - neck)
            } else {
                quadraticTo((left + innerLeft) / 2f, 12f + shoulder, left + round, 19f)
                quadraticTo(left, 19f, left, 19f - round)
            }
            close()
        }
        drawPath(shape, tint)
    }
}

@Composable
internal fun JellySkipButton(
    previous: Boolean,
    description: String,
    tint: Color,
    enabled: Boolean,
    buttonSize: Dp,
    onClick: () -> Unit
) {
    val impulse = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    JellyGlassButton(
        description, buttonSize, enabled = enabled,
        onClick = {
            onClick()
            scope.launch {
                // Repeated taps pulse the existing bridge instead of resetting the shape.
                val start = impulse.value
                impulse.animateTo(0f, keyframes {
                    durationMillis = 630
                    start at 0 using FastOutSlowInEasing
                    if (start > 0.65f) {
                        (start - 0.22f) at 105 using FastOutSlowInEasing
                    }
                    1f at 270 using CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
                    (-0.14f) at 525 using LinearOutSlowInEasing
                })
            }
        }
    ) {
        val outline = remember { Path() }
        PlayerSymbol(38.dp) {
            scale(if (previous) -1f else 1f, 1f, Offset(12f, 12f)) {
                outline.setSkipShape(impulse.value)
                drawPath(outline, tint)
            }
        }
    }
}

/** At rest the tip is at x=15 and the bar starts at x=16 in the Material viewport. */
private fun Path.setSkipShape(displacement: Float) {
    rewind()
    val approach = (displacement * 4f).coerceAtMost(1f)
    val absorbed = ((displacement - 0.25f) / 0.75f).coerceIn(0f, 1f)
    val back = 6f + 0.55f * approach + 1.65f * absorbed
    val height = 6f - 0.95f * absorbed
    val round = 0.8f * absorbed
    val neckX = 15f + approach - 2.6f * absorbed
    val neckY = 1.05f * absorbed
    val shoulderX = back + (neckX - back) / 3f
    val shoulderY = height * 2f / 3f
    val tangentX = neckX - (neckX - back) / 3f
    val tangentY = neckY + height * (1f - absorbed) / 3f

    moveTo(back, 12f - height + round)
    quadraticTo(back, 12f - height, back + round, 12f - height + round * 0.45f)
    cubicTo(shoulderX, 12f - shoulderY, tangentX, 12f - tangentY, neckX, 12f - neckY)

    // Once joined, trace the neck and the expanding bar as one continuous contour.
    // Reversing the same curve thins the bridge down to a point before it separates.
    if (absorbed > 0f) {
        cubicTo(16f, 12f - neckY, 16f, 9f, 16f, 6f)
        lineTo(18f, 6f)
        val swell = 2.2f * absorbed
        cubicTo(18f, 8.5f, 18f + swell, 9f, 18f + swell, 12f)
        cubicTo(18f + swell, 15f, 18f, 15.5f, 18f, 18f)
        lineTo(16f, 18f)
        cubicTo(16f, 15f, 16f, 12f + neckY, neckX, 12f + neckY)
    }
    cubicTo(tangentX, 12f + tangentY, shoulderX, 12f + shoulderY, back + round, 12f + height - round * 0.45f)
    quadraticTo(back, 12f + height, back, 12f + height - round)
    close()
    if (absorbed == 0f) {
        addRect(Rect(16f, 6f, 18f, 18f))
    }
}

@Composable
internal fun JellyShuffleSymbol(active: Boolean, inactiveTint: Color, accent: Color) {
    val progress by animateFloatAsState(if (active) 1f else 0f, tween(460))
    PlayerSymbol(24.dp) {
        val t = progress
        val wave = sin(PI.toFloat() * t)
        val reach = wave * (2f * t - 1f) * 2.5f
        val paint = Brush.horizontalGradient(
            0f to accent, 0.46f to accent, 0.54f to inactiveTint, 1f to inactiveTint,
            startX = 46f * t - 34f, endX = 46f * t - 10f
        )
        // Exchange the two tails while keeping the arrowheads readable.
        for (sign in -1..1 step 2) {
            val headY = 12f + sign * 6f
            val tailY = 12f + sign * (11f * wave - 7.5f)
            val endY = headY + sign * wave
            val ribbon = Path().apply {
                moveTo(4.5f, tailY)
                cubicTo(9f, tailY + sign * (4.5f - 9f * wave), 13f, 12f + sign * (1f - 6f * wave), 18f + reach, endY)
            }
            val arrow = Path().apply {
                moveTo(15f + reach, endY + 3f * sign)
                lineTo(21f + reach, endY + 3f * sign)
                lineTo(21f + reach, endY - 3f * sign)
                close()
            }
            if (sign == 1 && wave < 0.5f) {
                // Leave a narrow break under the rising ribbon, as in the resting icon.
                val gap = 2.85f * (1f - 2f * wave)
                val crossing = Path().apply {
                    moveTo(6f, 18f - gap)
                    lineTo(18f, 6f - gap)
                    lineTo(18f, 6f + gap)
                    lineTo(6f, 18f + gap)
                    close()
                }
                clipPath(crossing, ClipOp.Difference) {
                    drawPath(ribbon, paint, style = Stroke(2f))
                }
            } else {
                drawPath(ribbon, paint, style = Stroke(2f))
            }
            drawPath(arrow, paint)
        }
    }
}

@Composable
internal fun JellyRepeatSymbol(mode: RepeatMode3, inactiveTint: Color, accent: Color) {
    val turn = remember { Animatable(0f) }
    var previous by remember { mutableStateOf(mode) }
    LaunchedEffect(mode) {
        if (previous != mode) {
            previous = mode
            turn.animateTo(if (mode == RepeatMode3.OFF) -1f else 1f, tween(460))
            turn.snapTo(0f)
        }
    }
    val one by animateFloatAsState(
        if (mode == RepeatMode3.ONE) 1f else 0f, spring(dampingRatio = 0.53f, stiffness = 310f)
    )
    val active by animateFloatAsState(if (mode == RepeatMode3.OFF) 0f else 1f, tween(330))
    val measure = remember {
        val orbit = Path().apply {
            moveTo(6f, 6f)
            repeat(2) {
                lineTo(18f, 6f)
                lineTo(18f, 18f)
                lineTo(6f, 18f)
                lineTo(6f, 6f)
            }
        }
        PathMeasure().apply { setPath(orbit, false) }
    }
    PlayerSymbol(24.dp) {
        val pulse = abs(sin(PI.toFloat() * turn.value))
        val tint = lerp(inactiveTint, accent, active)
        val middle = Offset(12f, 12f)
        // The arrows are half a lap apart. Sample two laps to cross the seam.
        val head = 59f + 24f * turn.value
        val body = Path()
        measure.getSegment(head - 18f - 2f * pulse, head, body)
        val point = measure.getPosition(head)
        val tangent = (measure.getPosition(head + 1f) - measure.getPosition(head - 1f))
        val forward = tangent / tangent.getDistance()
        val normal = Offset(-forward.y, forward.x)
        val tip = Path().apply {
            (point + normal * 4f).let { moveTo(it.x, it.y) }
            (point + forward * 4f).let { lineTo(it.x, it.y) }
            (point - normal * 4f).let { lineTo(it.x, it.y) }
            close()
        }
        scale(1f + 0.065f * pulse, 1f - 0.04f * pulse, middle) {
            repeat(2) { index ->
                rotate(180f * index, middle) {
                    drawPath(body, tint, style = Stroke(2f))
                    drawPath(tip, tint)
                    if (pulse > 0f) {
                        drawPath(body, Brush.radialGradient(listOf(Color.White, Color.Transparent), point, 7f),
                            alpha = 0.62f * pulse, style = Stroke(2f))
                    }
                }
            }
        }
        if (one > 0f) {
            scale(one, middle) {
                val digit = Path().apply {
                    moveTo(10f, 10f)
                    lineTo(12f, 9f)
                    lineTo(13f, 9f)
                    lineTo(13f, 15f)
                    lineTo(11.5f, 15f)
                    lineTo(11.5f, 11f)
                    lineTo(10f, 11.6f)
                    close()
                }
                drawPath(digit, tint)
            }
        }
    }
}
