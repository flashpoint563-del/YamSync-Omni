package io.github.audiz.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object SettingsTokens {
    val inset = 16.dp
    val group = RoundedCornerShape(18.dp)
    val rowHeight = 52.dp
    val spacing = 24.dp
    val title = 34.sp
    val body = 17.sp
    val secondary = 14.sp

    @Composable
    fun colors(dark: Boolean, accent: String): ColorScheme {
        val primary = if (AppAccentColor.fromKey(accent) == AppAccentColor.MULTICOLOR)
            Color(0xFFFA2D55) else MaterialTheme.colorScheme.primary
        return MaterialTheme.colorScheme.copy(
            primary = primary,
            background = if (dark) Color.Black else Color(0xFFF2F2F7),
            surface = if (dark) Color(0xFF1C1C1E) else Color.White,
            surfaceVariant = if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA),
            outlineVariant = if (dark) Color(0xFF38383A) else Color(0xFFC6C6C8),
            onSurface = if (dark) Color(0xFFF5F5F7) else Color(0xFF1C1C1E),
            onSurfaceVariant = if (dark) Color(0xFF98989F) else Color(0xFF636366)
        )
    }
}

@Composable
internal fun SettingsSection(title: String) {
    Text(title, Modifier.padding(start = SettingsTokens.inset, top = SettingsTokens.spacing - 8.dp)
        .semantics { heading() }, color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal)
}

@Composable
internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(SettingsTokens.group)
        .background(MaterialTheme.colorScheme.surface), content = content)
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(start = if (LocalDensity.current.fontScale >= 1.3f) 16.dp else 52.dp), thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun SettingsNavRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    trailingIcon: ImageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
    onClick: () -> Unit
) {
    SettingsRow(title, subtitle, icon, modifier.clickable(role = Role.Button, onClick = onClick), iconTint) {
        Icon(trailingIcon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun SettingsToggleCardRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    checked: Boolean,
    badge: (@Composable () -> Unit)? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val modifier = Modifier.toggleable(checked, role = Role.Switch) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onCheckedChange(it)
    }
    SettingsRow(title, subtitle, icon, modifier, MaterialTheme.colorScheme.primary, badge) {
        val position by animateFloatAsState(if (checked) 1f else 0f,
            spring(dampingRatio = 0.78f, stiffness = 520f), label = "settingsSwitch")
        Box(Modifier.size(46.dp, 28.dp).background(
            if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
            CircleShape
        ).padding(2.dp)) {
            Box(Modifier.offset(x = 18.dp * position).size(24.dp).background(Color.White, CircleShape))
        }
    }
}

@Composable
private fun SettingsRow(
    title: String, subtitle: String?, icon: ImageVector?, modifier: Modifier,
    iconTint: Color, badge: (@Composable () -> Unit)? = null,
    transparent: Boolean = false, trailing: @Composable () -> Unit
) {
    val largeText = LocalDensity.current.fontScale >= 1.3f
    Row(Modifier.fillMaxWidth().clip(SettingsTokens.group).background(if (transparent) Color.Transparent else MaterialTheme.colorScheme.surface)
        .then(modifier).heightIn(min = SettingsTokens.rowHeight)
        .padding(horizontal = SettingsTokens.inset, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (icon != null && !largeText) Icon(icon, null, Modifier.size(24.dp), tint = iconTint)
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = SettingsTokens.body,
                fontWeight = FontWeight.Normal, lineHeight = 22.sp)
            badge?.invoke()
            if (!subtitle.isNullOrBlank()) Text(subtitle,
                color = if (transparent) MaterialTheme.colorScheme.onSurface.copy(alpha = .85f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = SettingsTokens.secondary, lineHeight = 18.sp)
        }
        trailing()
    }
}

@Composable
internal fun SettingsChoice(
    title: String, selected: Boolean, subtitle: String? = null,
    enabled: Boolean = true, onClick: () -> Unit
) {
    SettingsRow(title, subtitle, null,
        Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        MaterialTheme.colorScheme.primary) {
        if (selected) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun SettingsInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    maxLines: Int = 1,
    placeholder: String = "",
    trailingIcon: (@Composable () -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    Text(label, color = scheme.onSurfaceVariant, fontSize = SettingsTokens.secondary)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.padding(top = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceVariant).semantics { contentDescription = label },
        singleLine = singleLine,
        maxLines = maxLines,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary)
    ) { input ->
        Row(Modifier.heightIn(min = SettingsTokens.rowHeight).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(placeholder, color = scheme.onSurfaceVariant)
                input()
            }
            trailingIcon?.invoke()
        }
    }
}

@Composable
internal fun MulticolorChoice(selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val wheel = remember {
        Brush.sweepGradient(listOf(Color(0xFFFF375F), Color(0xFFFF9F0A), Color(0xFFFFD60A),
            Color(0xFF30D158), Color(0xFF64D2FF), Color(0xFF5856D6), Color(0xFFBF5AF2), Color(0xFFFF375F)))
    }
    Row(Modifier.fillMaxWidth().clip(shape).background(colors.surfaceVariant)
        .border(1.dp, if (selected) colors.primary else colors.onSurfaceVariant.copy(alpha = .55f), shape)
        .selectable(selected, role = Role.RadioButton, onClick = onClick)
        .heightIn(min = SettingsTokens.rowHeight).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).background(wheel, CircleShape).padding(7.dp)
            .background(colors.surfaceVariant, CircleShape))
        Text("Разноцветный", Modifier.weight(1f), color = colors.onSurface,
            fontSize = SettingsTokens.body, fontWeight = FontWeight.Medium)
        if (selected) Icon(Icons.Filled.Check, null, tint = colors.primary)
    }
}

@Composable
internal fun PlayerStyleChoice(
    style: PlayerBackgroundStyle,
    selected: Boolean,
    showSnow: Boolean,
    frameRate: InkFrameRate,
    quality: InkQuality,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var inViewport by remember(selected) { mutableStateOf(false) }
    val visibility = if (selected) Modifier.onGloballyPositioned {
        // Include the scroll container's clip, even when the row is behind the header.
        inViewport = !it.boundsInWindow().isEmpty
    } else Modifier
    Box(Modifier.fillMaxWidth().then(visibility).clip(SettingsTokens.group).background(colors.surface)) {
        if (selected) {
            val windowVisible = LocalInkLimits.current.visible
            val previewActive = { windowVisible && inViewport }
            val dark = isAppThemeDark()
            val ink = style == PlayerBackgroundStyle.FLUID_GLITTER
            LiquidMeshBackground(
                color1 = if (ink) Color(0xFF04CEE2) else Color(0xFF6354FF),
                color2 = if (ink) Color(0xFF093896) else Color(0xFFFF537C),
                color3 = if (ink) Color(0xFF0053BA) else Color(0xFF25C6CA),
                color4 = if (ink) Color(0xFF00D6CB) else Color(0xFFFFA547),
                isPlaying = true,
                isDark = dark,
                inkFrameRate = frameRate, inkQuality = quality,
                backgroundStyle = style, resetKey = style.key, preview = true,
                isActiveProvider = previewActive,
                modifier = Modifier.matchParentSize().alpha(if (!dark) .27f else if (ink) .48f else .38f)
            )
            if (showSnow) {
                PlayerSnowBackground(
                    change = null, frameRate = frameRate, quality = quality,
                    isActiveProvider = previewActive,
                    modifier = Modifier.matchParentSize().alpha(if (dark) .55f else .38f)
                )
            }
        }
        SettingsRow(style.title, style.description, null,
            Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
            colors.primary, transparent = selected) {
            if (selected) Icon(Icons.Filled.Check, null, tint = colors.onSurface)
        }
    }
}
