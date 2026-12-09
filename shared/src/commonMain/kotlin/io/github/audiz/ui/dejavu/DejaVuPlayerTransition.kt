package io.github.audiz.ui.dejavu

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.audiz.ui.PlayerBarActions
import io.github.audiz.ui.PlayerBarState
import kotlin.math.roundToInt

internal enum class DejaVuTransitionPart { TITLE, TIME, PREVIOUS, PLAY, NEXT }

internal val LocalDejaVuPlayerTransition = staticCompositionLocalOf<DejaVuPlayerTransition?> { null }

internal class DejaVuPlayerTransition(private val readProgress: () -> Float) {
    private val mini = mutableStateMapOf<DejaVuTransitionPart, Rect>()
    private val deck = mutableStateMapOf<DejaVuTransitionPart, Rect>()

    fun clearDeck() = deck.clear()

    fun anchor(modifier: Modifier, part: DejaVuTransitionPart, expanded: Boolean): Modifier =
        modifier
            .onGloballyPositioned { coordinates ->
                val position = coordinates.positionInRoot()
                val bounds = Rect(position, Size(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
                if (expanded) deck[part] = bounds else mini[part] = bounds
            }
            .graphicsLayer {
                alpha = if (mini[part] == null || deck[part] == null) {
                    1f
                } else if (expanded) {
                    arrival(readProgress())
                } else {
                    1f - departure(readProgress())
                }
            }

    private fun departure(progress: Float) = dejaVuPlayerReveal(progress, revealEnd = 0.06f)

    private fun arrival(progress: Float) = dejaVuPlayerReveal(progress - 0.43f, revealEnd = 0.15f)

    @Composable
    fun Overlay(state: PlayerBarState, actions: PlayerBarActions) {
        val isMoving by remember(this) { derivedStateOf { readProgress() > 0f && readProgress() < 0.58f } }
        if (!isMoving) return

        val parts = DejaVuTransitionPart.entries
        var rootPosition by remember { mutableStateOf(Offset.Zero) }
        Layout(
            modifier = Modifier.fillMaxSize().clearAndSetSemantics {}
                .onGloballyPositioned { rootPosition = it.positionInRoot() }
                .graphicsLayer {
                    val progress = readProgress()
                    alpha = departure(progress) * (1f - arrival(progress))
                },
            content = {
                for (part in parts) {
                    when (part) {
                        DejaVuTransitionPart.TITLE -> WinampLcdBox(
                            modifier = Modifier.fillMaxSize(),
                            bevelWidth = 1.dp,
                            showDotGrid = false
                        ) {
                            val title = if (state.artistName.isBlank()) state.trackTitle else
                                "${state.artistName} — ${state.trackTitle}"
                            Text(
                                title,
                                Modifier.align(Alignment.CenterStart).padding(horizontal = 5.dp),
                                color = DejaVuColors.LcdGreenBright,
                                style = DejaVuTypography.LcdTicker,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        DejaVuTransitionPart.TIME -> Box(
                            modifier = Modifier.fillMaxSize().clipToBounds(),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            val elapsed = actions.positionStateProvider?.invoke() ?: state.currentPositionMs
                            Text(
                                formatWinampTime(elapsed),
                                Modifier.padding(start = 3.dp),
                                color = DejaVuColors.LcdGreenBright,
                                style = DejaVuTypography.LcdTicker,
                                maxLines = 1
                            )
                        }
                        else -> {
                            val playing = state.isPlaying && !state.isPaused
                            val glyph = when (part) {
                                DejaVuTransitionPart.PREVIOUS -> WinampGlyphType.PREV
                                DejaVuTransitionPart.PLAY -> if (playing) WinampGlyphType.PAUSE else WinampGlyphType.PLAY
                                else -> WinampGlyphType.NEXT
                            }
                            Box(
                                modifier = Modifier.fillMaxSize().padding(vertical = 11.dp)
                                    .winampSilverBevel(pressed = part == DejaVuTransitionPart.PLAY && playing),
                                contentAlignment = Alignment.Center
                            ) {
                                WinampTransportGlyph(glyph, size = 18.dp)
                            }
                        }
                    }
                }
            }
        ) { measurables, constraints ->
            val progress = readProgress()
            val travel = dejaVuPlayerReveal(progress, revealEnd = 0.50f)
            val elements = measurables.mapIndexedNotNull { index, measurable ->
                val part = parts[index]
                val from = mini[part] ?: return@mapIndexedNotNull null
                val to = deck[part] ?: return@mapIndexedNotNull null
                val position = from.topLeft + (to.topLeft - from.topLeft) * travel
                val width = (from.width + (to.width - from.width) * travel).roundToInt().coerceAtLeast(0)
                val height = (from.height + (to.height - from.height) * travel).roundToInt().coerceAtLeast(0)
                position to measurable.measure(Constraints.fixed(width, height))
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                for ((position, placeable) in elements) {
                    val local = position - rootPosition
                    placeable.place(local.x.roundToInt(), local.y.roundToInt())
                }
            }
        }
    }
}
