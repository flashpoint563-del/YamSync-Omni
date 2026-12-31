package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.WinampLcdBox
import io.github.audiz.ui.dejavu.winampOutsetBevel

@Composable
internal fun PlayerSelectionDialog(
    title: String,
    subtitle: String,
    icon: ImageVector,
    listState: LazyListState,
    onDismiss: () -> Unit,
    trailingContent: @Composable RowScope.() -> Unit,
    onVolumeKey: ((Int, Boolean) -> Boolean)? = null,
    content: LazyListScope.() -> Unit
) {
    val isDarkTheme = isAppThemeDark()
    BackHandler(onBack = onDismiss)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val volumeKeys = if (onVolumeKey == null) Modifier else {
            val focus = remember { FocusRequester() }
            androidx.compose.runtime.LaunchedEffect(focus) { focus.requestFocus() }
            Modifier.onPreviewKeyEvent { event ->
                val direction = when (event.key) {
                    Key.VolumeUp -> 1
                    Key.VolumeDown -> -1
                    else -> return@onPreviewKeyEvent false
                }
                onVolumeKey(direction, event.type == KeyEventType.KeyDown)
            }.focusRequester(focus).focusable()
        }
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .then(volumeKeys)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            val compact = maxWidth < 540.dp
            val dialogModifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .heightIn(max = 712.dp)
                .fillMaxHeight(0.9f)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
            val bodyContent: @Composable () -> Unit = {
                val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
                val headerBackdrop = remember { HeaderBackdropState() }
                val outerPad = if (compact) 14.dp else 18.dp
                CompositionLocalProvider(LocalHeaderBackdrop provides headerBackdrop) {
                    FloatingBarsLayout(
                        modifier = Modifier.fillMaxSize().then(
                            if (isDejaVu) Modifier else Modifier.background(Color.Black.copy(alpha = 0.48f))
                        ),
                        topBar = {
                            GlassFloatingDialogHeader(
                                title = title,
                                titleMaxLines = 2,
                                subtitle = subtitle,
                                icon = icon,
                                contentPadding = PaddingValues(
                                    start = outerPad,
                                    end = outerPad,
                                    top = outerPad,
                                    bottom = 10.dp
                                ),
                                trailingContent = trailingContent,
                                onDismiss = onDismiss
                            )
                        }
                    ) { topHeight, _ ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = outerPad)
                        ) {
                            TrackHeaderBackdrop(listState)
                            LazyColumn(
                                Modifier.fillMaxSize().padding(end = 8.dp),
                                state = listState,
                                contentPadding = PaddingValues(top = topHeight + 8.dp, bottom = outerPad),
                                verticalArrangement = Arrangement.spacedBy(if (isDejaVu) 7.dp else LiquidGlassTokens.SegmentGap)
                            ) {
                                content()
                            }
                            PlatformScrollbar(
                                listState,
                                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = topHeight + 4.dp, bottom = 4.dp)
                            )
                        }
                    }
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

@Composable
internal fun PlayerSelectionCard(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    selected: Boolean,
    shape: CornerBasedShape = ConnectedShapes.Card.single,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailingIcon: ImageVector = if (selected) Icons.Filled.Check else Icons.Filled.PlayArrow,
    accent: Color = MaterialTheme.colorScheme.primary,
    playing: Boolean = false,
    onClick: () -> Unit,
    controls: (@Composable ColumnScope.() -> Unit)? = null
) {
    val retro = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val card = if (retro) {
        modifier.clip(DejaVuShapes.ControlShape).winampOutsetBevel(
            bevelWidth = 1.5.dp,
            surfaceColor = if (selected) DejaVuColors.PlaylistSelectedBg else DejaVuColors.ChassisElevated,
            lightColor = if (selected) DejaVuColors.LcdCyan.copy(alpha = 0.6f) else DejaVuColors.BevelLight,
            darkColor = DejaVuColors.BevelDark
        )
    } else {
        val corners = animateCornersAsState(shape)
        val background by animateColorAsState(
            if (selected) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.065f),
            FluidMotion.defaultTween(160), label = "selectionBg"
        )
        val border by animateColorAsState(
            if (selected) accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.13f),
            FluidMotion.defaultTween(160), label = "selectionBorder"
        )
        modifier.clip(corners).background(background, corners).border(BorderStroke(0.75.dp, border), corners)
    }
    Column(card.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .semantics { this.selected = selected }
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
                .padding(horizontal = if (retro) 10.dp else 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val tint = when {
                retro && selected -> DejaVuColors.LcdAmber
                retro -> DejaVuColors.LcdGreen
                selected -> accent
                else -> Color.White.copy(alpha = 0.72f)
            }
            SelectionIcon(retro, icon, tint, if (selected) accent.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.08f))
            Column(Modifier.weight(1f)) {
                Text(
                    title, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (!selected) FontWeight.Medium else if (retro) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (!retro) Color.White else if (selected) DejaVuColors.LcdAmber else DejaVuColors.TextPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle, style = MaterialTheme.typography.bodySmall,
                        color = if (retro) DejaVuColors.TextSecondary else Color.White.copy(alpha = 0.64f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (playing) NowPlayingIndicator(true, color = if (retro) DejaVuColors.LcdGreenBright else accent)
            SelectionIcon(
                retro, trailingIcon,
                tint = when {
                    retro && selected -> DejaVuColors.LcdGreenBright
                    retro -> DejaVuColors.LcdAmber
                    selected -> if (accent.luminance() > 0.4f) Color.Black else Color.White
                    else -> Color.White.copy(alpha = 0.8f)
                },
                background = if (selected) accent else Color.White.copy(alpha = 0.08f),
                trailing = true
            )
        }
        controls?.invoke(this)
    }
}

@Composable
private fun SelectionIcon(retro: Boolean, icon: ImageVector, tint: Color, background: Color, trailing: Boolean = false) {
    val size = Modifier.size(if (trailing) 28.dp else 32.dp)
    if (retro) {
        WinampLcdBox(modifier = size, showDotGrid = false) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(if (trailing) 15.dp else 16.dp), tint)
            }
        }
    } else {
        Box(size.background(background, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(if (trailing) 16.dp else 17.dp), tint)
        }
    }
}
