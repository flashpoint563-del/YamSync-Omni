package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.WinampChassisButton
import io.github.audiz.ui.dejavu.WinampLcdBox
import io.github.audiz.ui.dejavu.WinampLedDot
import io.github.audiz.ui.dejavu.WinampPanel
import io.github.audiz.ui.dejavu.WinampSilverButton
import io.github.audiz.ui.dejavu.WinampTitleBar
import io.github.audiz.ui.dejavu.winampInsetLcd
import io.github.audiz.ui.dejavu.winampOutsetBevel
import io.github.audiz.ui.dejavu.winampSilverBevel
import kotlin.math.roundToInt

/**
 * 🪟 Option 2 («iOS / Apple Music Glass Sheets»): единая дизайн-система элементов управления
 * для всех всплывающих окон, диалогов и модальных шторок.
 * В стиле [AppDesignStyle.DEJA_VU] автоматически рендерит элементы в эстетике Winamp 2.x.
 */

@Composable
fun GlassDragHandle(modifier: Modifier = Modifier) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.width(64.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .background(DejaVuColors.TitleRibMid)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .background(DejaVuColors.TitleRibShadow)
                )
            }
        }
        return
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.28f))
        )
    }
}

@Composable
fun GlassCloseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    contentDescription: String = "Закрыть"
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        WinampSilverButton(
            onClick = onClick,
            minHeight = size,
            contentPadding = PaddingValues(0.dp),
            modifier = modifier.size(size)
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = contentDescription,
                tint = DejaVuColors.SilverGlyph,
                modifier = Modifier.size(size * 0.52f)
            )
        }
        return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "glassCloseScale"
    )
    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.10f), CircleShape)
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = contentDescription,
            tint = Color.White.copy(alpha = 0.88f),
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

@Composable
fun GlassIconAction(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    enabled: Boolean = true,
    tint: Color = Color.White.copy(alpha = 0.88f),
    containerColor: Color = Color.White.copy(alpha = 0.09f),
    borderColor: Color = Color.White.copy(alpha = 0.15f)
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        WinampChassisButton(
            onClick = onClick,
            enabled = enabled,
            minHeight = size,
            contentPadding = PaddingValues(0.dp),
            modifier = modifier.size(size)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) DejaVuColors.TextPrimary else DejaVuColors.TextSecondary.copy(alpha = 0.5f),
                modifier = Modifier.size(size * 0.54f)
            )
        }
        return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.91f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "glassIconScale"
    )
    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(containerColor, CircleShape)
            .border(0.75.dp, borderColor, CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

@Composable
fun GlassDialogHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    subtitleColor: Color = Color.White.copy(alpha = 0.66f),
    showDragHandle: Boolean = false,
    leadingContent: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (RowScope.() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        val hasSubRow = !subtitle.isNullOrBlank() || leadingContent != null || trailingContent != null
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WinampTitleBar(
                title = title.uppercase(),
                leadingContent = if (!hasSubRow && icon != null) {
                    {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = DejaVuColors.LcdAmber,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                } else null,
                onClose = onDismiss
            )
            if (hasSubRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (leadingContent != null) {
                        leadingContent()
                    } else if (icon != null) {
                        WinampLcdBox(
                            modifier = Modifier.size(34.dp),
                            showDotGrid = false
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = DejaVuColors.LcdGreenBright,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    if (!subtitle.isNullOrBlank()) {
                        WinampLcdBox(
                            modifier = Modifier.weight(1f),
                            showDotGrid = false
                        ) {
                            Text(
                                text = subtitle,
                                style = DejaVuTypography.LcdBadge.copy(fontSize = 11.sp),
                                color = DejaVuColors.LcdGreen,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    if (trailingContent != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            content = trailingContent
                        )
                    }
                }
            }
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (showDragHandle) {
            GlassDragHandle()
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (leadingContent != null) {
                leadingContent()
            } else if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(iconTint.copy(alpha = 0.18f), CircleShape)
                        .border(0.75.dp, iconTint.copy(alpha = 0.34f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                trailingContent?.invoke(this)
                if (onDismiss != null) {
                    GlassCloseButton(onClick = onDismiss)
                }
            }
        }
    }
}

/**
 * Плавающая шапка диалога/шторки: в стиле Liquid Glass рисует за собой [HeaderBand],
 * который проявляется только при прокрутке контента под шапкой (без статичного разделителя в покое).
 * В стиле Deja Vu сохраняет рельефную разделительную канавку.
 */
@Composable
fun GlassFloatingDialogHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    subtitleColor: Color = Color.White.copy(alpha = 0.66f),
    showDragHandle: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    leadingContent: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (RowScope.() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val backdrop = LocalHeaderBackdrop.current

    if (isDejaVu) {
        Column(modifier = modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding)
            ) {
                GlassDialogHeader(
                    title = title,
                    subtitle = subtitle,
                    icon = icon,
                    iconTint = iconTint,
                    subtitleColor = subtitleColor,
                    showDragHandle = showDragHandle,
                    leadingContent = leadingContent,
                    trailingContent = trailingContent,
                    onDismiss = onDismiss
                )
                if (extraContent != null) {
                    extraContent()
                }
            }
            GlassDivider()
        }
        return
    }

    Box(modifier = modifier.fillMaxWidth()) {
        if (backdrop != null) {
            HeaderBand(
                scrolledPast = { backdrop.scrolledPastPx }
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding)
        ) {
            GlassDialogHeader(
                title = title,
                subtitle = subtitle,
                icon = icon,
                iconTint = iconTint,
                subtitleColor = subtitleColor,
                showDragHandle = showDragHandle,
                leadingContent = leadingContent,
                trailingContent = trailingContent,
                onDismiss = onDismiss
            )
            if (extraContent != null) {
                extraContent()
            }
        }
    }
}

@Composable
fun GlassDivider(modifier: Modifier = Modifier) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        Column(modifier = modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(DejaVuColors.BevelDark)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(DejaVuColors.BevelSoftLight)
            )
        }
        return
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(Color.White.copy(alpha = 0.10f))
    )
}

@Composable
fun GlassSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f, fill = false),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                WinampLedDot(active = true, activeColor = DejaVuColors.LedAmberOn, glowColor = DejaVuColors.LedAmberGlow, size = 6.dp)
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = DejaVuColors.LcdAmber,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = title.uppercase(),
                    style = DejaVuTypography.SectionHeader,
                    color = DejaVuColors.LcdAmber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            trailing?.invoke()
        }
        return
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                letterSpacing = 0.7.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.58f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun GlassSectionCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    containerColor: Color = Color.White.copy(alpha = 0.065f),
    borderColor: Color = Color.White.copy(alpha = 0.13f),
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        WinampPanel(
            modifier = modifier.fillMaxWidth(),
            elevated = true,
            bevelWidth = 1.5.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(contentPadding),
                content = content
            )
        }
        return
    }

    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun GlassToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        val thumbOffset by animateDpAsState(
            targetValue = if (checked) 24.dp else 2.dp,
            animationSpec = tween(durationMillis = 140),
            label = "dejaVuToggleThumb"
        )
        Box(
            modifier = modifier
                .width(50.dp)
                .height(28.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .clip(DejaVuShapes.ControlShape)
                .winampInsetLcd(
                    bevelWidth = 1.5.dp,
                    backgroundColor = if (checked) DejaVuColors.PlaylistSelectedBg else DejaVuColors.LcdBackground,
                    showDotGrid = false
                )
                .clickable(
                    enabled = enabled,
                    role = Role.Switch,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onCheckedChange(!checked) }
                )
                .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(width = 24.dp, height = 22.dp)
                    .clip(DejaVuShapes.ControlShape)
                    .winampSilverBevel(pressed = false, bevelWidth = 1.dp),
                contentAlignment = Alignment.Center
            ) {
                WinampLedDot(
                    active = checked,
                    size = 6.dp
                )
            }
        }
        return
    }

    val trackColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.18f),
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "glassToggleTrack"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.20f),
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "glassToggleBorder"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 23.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "glassToggleThumb"
    )

    Box(
        modifier = modifier
            .width(48.dp)
            .height(28.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(CircleShape)
            .background(trackColor, CircleShape)
            .border(0.75.dp, borderColor, CircleShape)
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onCheckedChange(!checked) }
            )
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.White, CircleShape)
                .border(0.5.dp, Color.Black.copy(alpha = 0.10f), CircleShape)
        )
    }
}

@Composable
fun GlassCheckCircle(
    checked: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val clickModifier = if (onClick != null) {
        Modifier
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
    } else Modifier

    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        Box(
            modifier = modifier
                .size(size)
                .alpha(if (enabled) 1f else 0.45f)
                .clip(DejaVuShapes.ControlShape)
                .winampInsetLcd(
                    bevelWidth = 1.dp,
                    backgroundColor = if (checked) DejaVuColors.PlaylistSelectedBg else DejaVuColors.LcdBackground,
                    showDotGrid = false
                )
                .then(clickModifier),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = DejaVuColors.LcdGreenBright,
                    modifier = Modifier.size(size * 0.68f)
                )
            }
        }
        return
    }

    val bgColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.06f),
        animationSpec = tween(150),
        label = "glassCheckBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.34f),
        animationSpec = tween(150),
        label = "glassCheckBorder"
    )

    Box(
        modifier = modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .border(if (checked) 0.dp else 1.5.dp, borderColor, CircleShape)
            .then(clickModifier),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(size * 0.64f)
            )
        }
    }
}

data class GlassSegmentOption(
    val label: String,
    val icon: ImageVector? = null,
    val showDot: Boolean = false
)

@Composable
fun GlassSegmentedControl(
    options: List<GlassSegmentOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    weightByLength: Boolean = false,
    height: Dp = 40.dp,
    containerColor: Color = Color.White.copy(alpha = 0.08f),
    borderColor: Color = Color.White.copy(alpha = 0.14f)
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = maxOf(height, 40.dp))
                .alpha(if (enabled) 1f else 0.45f)
                .clip(DejaVuShapes.ControlShape)
                .winampInsetLcd(
                    bevelWidth = 1.5.dp,
                    backgroundColor = DejaVuColors.ChassisDeep,
                    showDotGrid = false
                )
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEachIndexed { index, option ->
                val isSelected = index == selectedIndex
                val segWeight = if (weightByLength) option.label.length.coerceAtLeast(4).toFloat() else 1f
                WinampChassisButton(
                    onClick = { onSelect(index) },
                    enabled = enabled,
                    selected = isSelected,
                    minHeight = (height - 6.dp).coerceAtLeast(34.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    modifier = Modifier.weight(segWeight)
                ) {
                    WinampLedDot(active = isSelected, size = 5.dp)
                    Spacer(modifier = Modifier.width(5.dp))
                    if (option.icon != null) {
                        Icon(
                            imageVector = option.icon,
                            contentDescription = null,
                            tint = if (isSelected) DejaVuColors.LcdAmber else DejaVuColors.TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = option.label.uppercase(),
                        style = DejaVuTypography.ButtonLabel,
                        color = if (isSelected) DejaVuColors.LcdAmber else DejaVuColors.TextPrimary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (option.showDot) {
                        Spacer(modifier = Modifier.width(4.dp))
                        WinampLedDot(
                            active = true,
                            activeColor = DejaVuColors.LedAmberOn,
                            glowColor = DejaVuColors.LedAmberGlow,
                            size = 5.dp
                        )
                    }
                }
            }
        }
        return
    }

    val shape = RoundedCornerShape(14.dp)
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        shape = shape,
        color = containerColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .alpha(if (enabled) 1f else 0.45f)
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEachIndexed { index, option ->
                val isSelected = index == selectedIndex
                val targetCorner = if (isSelected) {
                    RoundedCornerShape(12.dp)
                } else {
                    ConnectedShapes.SmallCard.inRow(index, options.size)
                }
                val animShape = animateCornersAsState(targetCorner)
                val pillBg by animateColorAsState(
                    targetValue = if (isSelected) accent.copy(alpha = 0.24f) else Color.Transparent,
                    animationSpec = tween(160),
                    label = "segBg$index"
                )
                val pillBorder by animateColorAsState(
                    targetValue = if (isSelected) accent.copy(alpha = 0.52f) else Color.Transparent,
                    animationSpec = tween(160),
                    label = "segBorder$index"
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) Color.White else Color.White.copy(alpha = 0.68f),
                    animationSpec = tween(160),
                    label = "segText$index"
                )
                val segWeight = if (weightByLength) option.label.length.coerceAtLeast(4).toFloat() else 1f
                Box(
                    modifier = Modifier
                        .weight(segWeight)
                        .fillMaxHeight()
                        .clip(animShape)
                        .background(pillBg, animShape)
                        .then(
                            if (isSelected) Modifier.border(0.75.dp, pillBorder, animShape)
                            else Modifier
                        )
                        .clickable(
                            enabled = enabled,
                            role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(index) }
                        )
                        .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (option.icon != null) {
                            Icon(
                                imageVector = option.icon,
                                contentDescription = null,
                                tint = if (isSelected) accent else contentColor,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (option.showDot) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                        }
                    }
                }
            }
        }
    }
}

@kotlin.jvm.JvmName("GlassSegmentedControlFromLabels")
@Composable
fun GlassSegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    weightByLength: Boolean = false,
    height: Dp = 40.dp,
    containerColor: Color = Color.White.copy(alpha = 0.08f),
    borderColor: Color = Color.White.copy(alpha = 0.14f)
) {
    GlassSegmentedControl(
        options = labels.map { GlassSegmentOption(it) },
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        modifier = modifier,
        enabled = enabled,
        weightByLength = weightByLength,
        height = height,
        containerColor = containerColor,
        borderColor = borderColor
    )
}

@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestRange by rememberUpdatedState(valueRange)
    val latestSteps by rememberUpdatedState(steps)
    var trackWidthPx by remember { mutableStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging && enabled) 1.15f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "glassSliderThumbScale"
    )

    fun mapXToValue(xPx: Float): Float {
        val w = trackWidthPx.toFloat().coerceAtLeast(1f)
        val rawFraction = (xPx / w).coerceIn(0f, 1f)
        val snappedFraction = if (latestSteps > 0) {
            val segments = latestSteps + 1
            (rawFraction * segments).roundToInt().toFloat() / segments.toFloat()
        } else {
            rawFraction
        }
        return (latestRange.start + snappedFraction * (latestRange.endInclusive - latestRange.start))
            .coerceIn(latestRange.start, latestRange.endInclusive)
    }

    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val accent = MaterialTheme.colorScheme.primary
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(if (isDejaVu) 34.dp else 30.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .onSizeChanged { trackWidthPx = it.width }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    latestOnValueChange(mapXToValue(offset.x))
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { start ->
                        isDragging = true
                        latestOnValueChange(mapXToValue(start.x))
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        latestOnValueChange(mapXToValue(change.position.x))
                    }
                )
            }
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier),
        contentAlignment = Alignment.CenterStart
    ) {
        if (isDejaVu) {
            val thumbWidth = 24.dp
            val thumbHeight = 18.dp
            val usableWidth = (maxWidth - thumbWidth).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(9.dp)
                    .clip(DejaVuShapes.LcdShape)
                    .winampInsetLcd(
                        bevelWidth = 1.dp,
                        backgroundColor = DejaVuColors.LcdBackground,
                        showDotGrid = false
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(5.dp)
                    .padding(horizontal = 2.dp)
                    .background(DejaVuColors.LcdGreen)
            )
            Box(
                modifier = Modifier
                    .offset(x = usableWidth * fraction)
                    .size(width = thumbWidth, height = thumbHeight)
                    .clip(DejaVuShapes.ControlShape)
                    .winampSilverBevel(pressed = isDragging, bevelWidth = 1.5.dp)
            )
        } else {
            val thumbSize = 18.dp
            val usableWidth = (maxWidth - thumbSize).coerceAtLeast(0.dp)
            // Неактивный трек
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f))
            )
            // Активный трек
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            // Стеклянный белый бегунок
            Box(
                modifier = Modifier
                    .offset(x = usableWidth * fraction)
                    .size(thumbSize)
                    .scale(thumbScale)
                    .clip(CircleShape)
                    .background(Color.White, CircleShape)
                    .border(0.75.dp, Color.Black.copy(alpha = 0.15f), CircleShape)
            )
        }
    }
}

@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
    isError: Boolean = false,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    var isFocused by remember { mutableStateOf(false) }
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU

    if (isDejaVu) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else 0.55f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (!label.isNullOrBlank()) {
                Text(
                    text = label.uppercase(),
                    style = DejaVuTypography.SectionHeader.copy(fontSize = 10.sp),
                    color = when {
                        isError -> DejaVuColors.LcdRed
                        isFocused -> DejaVuColors.LcdAmber
                        else -> DejaVuColors.TextSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clip(DejaVuShapes.LcdShape)
                    .winampInsetLcd(
                        bevelWidth = 1.5.dp,
                        backgroundColor = DejaVuColors.LcdBackground,
                        topLeftShadow = if (isError) DejaVuColors.LcdRed else if (isFocused) DejaVuColors.LcdGreen else DejaVuColors.BevelDeepShadow,
                        showDotGrid = false
                    )
                    .padding(horizontal = 10.dp, vertical = if (singleLine) 8.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (leadingIcon != null) {
                    CompositionLocalProvider(LocalContentColor provides DejaVuColors.LcdGreenMuted) {
                        leadingIcon()
                    }
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (value.isEmpty() && !placeholder.isNullOrBlank()) {
                        Text(
                            text = placeholder,
                            style = DejaVuTypography.PlaylistRow,
                            color = DejaVuColors.LcdGreenDim,
                            maxLines = if (singleLine) 1 else maxLines,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        enabled = enabled,
                        singleLine = singleLine,
                        maxLines = maxLines,
                        textStyle = DejaVuTypography.PlaylistRow.copy(color = DejaVuColors.LcdGreenBright),
                        cursorBrush = SolidColor(DejaVuColors.LcdAmber),
                        visualTransformation = visualTransformation,
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isFocused = it.isFocused }
                    )
                }
                if (trailingIcon != null) {
                    CompositionLocalProvider(LocalContentColor provides DejaVuColors.LcdAmber) {
                        trailingIcon()
                    }
                }
            }
        }
        return
    }

    val accent = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> errorColor.copy(alpha = 0.80f)
            isFocused -> accent.copy(alpha = 0.72f)
            else -> Color.White.copy(alpha = 0.16f)
        },
        animationSpec = tween(150),
        label = "glassFieldBorder"
    )
    val bgColor by animateColorAsState(
        targetValue = if (isFocused) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(150),
        label = "glassFieldBg"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    isError -> errorColor
                    isFocused -> accent
                    else -> Color.White.copy(alpha = 0.68f)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(bgColor, RoundedCornerShape(14.dp))
                .border(if (isFocused || isError) 1.dp else 0.75.dp, borderColor, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = if (singleLine) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (leadingIcon != null) {
                CompositionLocalProvider(LocalContentColor provides Color.White.copy(alpha = 0.68f)) {
                    leadingIcon()
                }
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty() && !placeholder.isNullOrBlank()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.42f),
                        maxLines = if (singleLine) 1 else maxLines,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = singleLine,
                    maxLines = maxLines,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                    cursorBrush = SolidColor(accent),
                    visualTransformation = visualTransformation,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused }
                )
            }
            if (trailingIcon != null) {
                CompositionLocalProvider(LocalContentColor provides Color.White.copy(alpha = 0.78f)) {
                    trailingIcon()
                }
            }
        }
    }
}

@Composable
fun GlassPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 14.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        WinampSilverButton(
            onClick = onClick,
            enabled = enabled,
            minHeight = 40.dp,
            contentPadding = contentPadding,
            modifier = modifier,
            content = content
        )
        return
    }

    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.97f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "glassPrimaryScale"
    )
    val resolvedShape = if (shape is CornerBasedShape) animateCornersAsState(shape) else shape
    val container = MaterialTheme.colorScheme.primary
    val contentColor = MaterialTheme.colorScheme.onPrimary

    Row(
        modifier = modifier
            .scale(scale)
            .alpha(if (enabled) 1f else 0.42f)
            .heightIn(min = 40.dp)
            .clip(resolvedShape)
            .background(container, resolvedShape)
            .border(0.75.dp, Color.White.copy(alpha = 0.24f), resolvedShape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            ProvideTextStyle(
                MaterialTheme.typography.labelLarge.copy(
                    color = contentColor,
                    fontWeight = FontWeight.SemiBold
                )
            ) {
                content()
            }
        }
    }
}

@Composable
fun GlassSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 14.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    containerColor: Color = Color.White.copy(alpha = 0.09f),
    borderColor: Color = Color.White.copy(alpha = 0.16f),
    contentColor: Color = Color.White,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        WinampChassisButton(
            onClick = onClick,
            enabled = enabled,
            minHeight = 40.dp,
            contentPadding = contentPadding,
            modifier = modifier,
            content = content
        )
        return
    }

    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.97f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "glassSecScale"
    )
    val resolvedShape = if (shape is CornerBasedShape) animateCornersAsState(shape) else shape

    Row(
        modifier = modifier
            .scale(scale)
            .alpha(if (enabled) 1f else 0.42f)
            .heightIn(min = 38.dp)
            .clip(resolvedShape)
            .background(containerColor, resolvedShape)
            .border(0.75.dp, borderColor, resolvedShape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            ProvideTextStyle(
                MaterialTheme.typography.labelLarge.copy(
                    color = contentColor,
                    fontWeight = FontWeight.Medium
                )
            ) {
                content()
            }
        }
    }
}

@Composable
fun GlassDangerButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    solid: Boolean = false,
    cornerRadius: Dp = 14.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        val isPressed by interactionSource.collectIsPressedAsState()
        val surface = when {
            solid && isPressed -> Color(0xFF7A141D)
            solid -> Color(0xFF9E1B24)
            isPressed -> Color(0xFF311419)
            else -> Color(0xFF3E1920)
        }
        val textColor = if (solid) Color.White else Color(0xFFFF8A8A)
        Row(
            modifier = modifier
                .defaultMinSize(minHeight = 40.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .clip(DejaVuShapes.ControlShape)
                .winampOutsetBevel(
                    bevelWidth = 1.5.dp,
                    surfaceColor = surface,
                    lightColor = if (isPressed) DejaVuColors.BevelDark else Color(0xFFC45C66),
                    darkColor = if (isPressed) Color(0xFFC45C66) else DejaVuColors.BevelDeepShadow
                )
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                )
                .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
                .padding(contentPadding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides textColor) {
                ProvideTextStyle(DejaVuTypography.ButtonLabel.copy(color = textColor)) {
                    content()
                }
            }
        }
        return
    }

    val err = MaterialTheme.colorScheme.error
    GlassSecondaryButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        cornerRadius = cornerRadius,
        shape = shape,
        interactionSource = interactionSource,
        containerColor = if (solid) err else err.copy(alpha = 0.16f),
        borderColor = if (solid) Color.White.copy(alpha = 0.22f) else err.copy(alpha = 0.45f),
        contentColor = if (solid) MaterialTheme.colorScheme.onError else err,
        contentPadding = contentPadding,
        content = content
    )
}

@Composable
fun GlassTextAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = MaterialTheme.colorScheme.primary,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
    content: @Composable RowScope.() -> Unit
) {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val effectiveColor = if (isDejaVu) DejaVuColors.LcdGreenBright else contentColor
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.40f)
            .clip(if (isDejaVu) DejaVuShapes.ControlShape else RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides effectiveColor) {
            ProvideTextStyle(
                (if (isDejaVu) DejaVuTypography.ButtonLabel else MaterialTheme.typography.labelLarge).copy(
                    color = effectiveColor,
                    fontWeight = FontWeight.SemiBold
                )
            ) {
                content()
            }
        }
    }
}

@Composable
fun GlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        WinampChassisButton(
            onClick = onClick,
            enabled = enabled,
            selected = selected,
            minHeight = 32.dp,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = modifier
        ) {
            WinampLedDot(active = selected, size = 5.dp)
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = DejaVuTypography.ButtonLabel,
                color = if (selected) DejaVuColors.LcdAmber else DejaVuColors.TextPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
        return
    }

    val accent = MaterialTheme.colorScheme.primary
    val bg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
        animationSpec = tween(140),
        label = "glassChipBg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.13f),
        animationSpec = tween(140),
        label = "glassChipBorder"
    )
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.42f)
            .clip(shape)
            .background(bg, shape)
            .border(0.75.dp, border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.78f),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun GlassToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    badge: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                badge?.invoke()
            }
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.65f)
                )
            }
        }
        GlassToggle(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

@Composable
fun GlassSelectionRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    shape: Shape = RoundedCornerShape(12.dp),
    unselectedColor: Color = Color.White.copy(alpha = 0.055f),
    selectedColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
    unselectedBorderColor: Color = Color.White.copy(alpha = 0.11f),
    selectedBorderColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.48f),
    leadingContent: (@Composable () -> Unit)? = null
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(DejaVuShapes.ControlShape)
                .winampOutsetBevel(
                    bevelWidth = 1.5.dp,
                    surfaceColor = if (selected) DejaVuColors.PlaylistSelectedBg else DejaVuColors.ChassisSurface,
                    lightColor = if (selected) DejaVuColors.LcdCyan.copy(alpha = 0.6f) else DejaVuColors.BevelLight,
                    darkColor = DejaVuColors.BevelDark
                )
                .clickable(role = Role.RadioButton, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (leadingContent != null) {
                leadingContent()
                Spacer(modifier = Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) DejaVuColors.LcdAmber else DejaVuColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = DejaVuColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            GlassCheckCircle(checked = selected)
        }
        return
    }

    val bg by animateColorAsState(
        targetValue = if (selected) selectedColor else unselectedColor,
        animationSpec = tween(140),
        label = "glassSelBg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) selectedBorderColor else unselectedBorderColor,
        animationSpec = tween(140),
        label = "glassSelBorder"
    )
    val resolvedShape = if (shape is CornerBasedShape) animateCornersAsState(shape) else shape
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(resolvedShape)
            .background(bg, resolvedShape)
            .border(0.75.dp, border, resolvedShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (leadingContent != null) {
            leadingContent()
            Spacer(modifier = Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.62f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        GlassCheckCircle(checked = selected)
    }
}
