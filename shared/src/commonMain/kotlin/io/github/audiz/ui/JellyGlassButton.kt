package io.github.audiz.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The hit target stays fixed while the glass and its contents move independently. */
@Composable
internal fun JellyGlassButton(
    description: String,
    buttonSize: Dp,
    onClick: () -> Unit,
    enabled: Boolean = true,
    haloColor: Color = Color.Transparent,
    lens: (@Composable BoxScope.() -> Unit)? = null,
    symbol: @Composable () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressure = remember { Animatable(0f) }
    var contact by remember { mutableStateOf(Offset.Zero) }
    val radiusPx = with(LocalDensity.current) { buttonSize.toPx() / 2f }
    LaunchedEffect(source, enabled, radiusPx) {
        pressure.snapTo(0f)
        if (!enabled) return@LaunchedEffect
        val scope = this
        source.interactions.collect { event ->
            when (event) {
                is PressInteraction.Press -> {
                    val point = event.pressPosition
                    contact = if (point.isSpecified) {
                        Offset(
                            (point.x / radiusPx - 1f).coerceIn(-1f, 1f),
                            (point.y / radiusPx - 1f).coerceIn(-1f, 1f)
                        )
                    } else Offset.Zero
                    // Finish even a very short tap before consuming its queued release.
                    pressure.animateTo(1f, tween(78))
                }
                is PressInteraction.Release -> scope.launch {
                    pressure.animateTo(0f, spring(dampingRatio = 0.39f, stiffness = 520f))
                }
                is PressInteraction.Cancel -> scope.launch { pressure.animateTo(0f, tween(115)) }
            }
        }
    }

    Box(
        Modifier.size(buttonSize)
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (lens != null) Box(
            Modifier.matchParentSize()
                .graphicsLayer {
                    val p = pressure.value
                    scaleX = 1f + 0.057f * p
                    scaleY = 1f - 0.115f * p
                    translationX = contact.x * p * size.width * 0.055f
                    translationY = contact.y * p * size.height * 0.055f
                }
                .drawBehind {
                    drawCircle(
                        Brush.radialGradient(listOf(haloColor.copy(alpha = 0.14f), Color.Transparent)),
                        radius = size.minDimension * 0.72f
                    )
                },
            content = lens
        )
        Box(Modifier.graphicsLayer {
            val p = pressure.value
            scaleX = 1f - 0.065f * p
            scaleY = 1f - 0.095f * p
            translationX = contact.x * p * size.width * 0.035f
            translationY = (1.3f + contact.y) * p * density
        }) { symbol() }
    }
}
