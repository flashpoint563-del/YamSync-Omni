package io.github.audiz.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.audiz.SearchViewModel
import io.github.audiz.models.ThematicWavePreset
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.WinampLcdBox
import io.github.audiz.ui.dejavu.winampOutsetBevel

@Composable
internal fun WaveThemesDialog(viewModel: SearchViewModel, onDismiss: () -> Unit) {
    val recent = viewModel.recentThematicWaves.take(3)
    val recentSeeds = recent.map { it.seeds }.toSet()
    val catalog = viewModel.thematicWavePresets.filterNot { it.seeds in recentSeeds }
    val listState = rememberLazyListState()
    val isDarkTheme = isAppThemeDark()
    BackHandler(onBack = onDismiss)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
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
                .heightIn(max = 640.dp)
                .fillMaxHeight(0.9f)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
            val bodyContent: @Composable () -> Unit = {
                Column(Modifier.fillMaxSize().padding(if (compact) 14.dp else 18.dp)) {
                    GlassDialogHeader(
                        title = "Темы волны",
                        subtitle = "Выберите тему, чтобы слушать волну",
                        icon = Icons.Filled.Waves,
                        onDismiss = onDismiss
                    )
                    Spacer(Modifier.height(10.dp))
                    GlassDivider()
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        LazyColumn(
                            Modifier.fillMaxSize().padding(end = 8.dp),
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            item(key = "personal") {
                                WaveThemeItem(
                                    title = "Персональная",
                                    subtitle = "Под ваш вкус",
                                    theme = null,
                                    viewModel = viewModel,
                                    onDismiss = onDismiss
                                )
                            }
                            if (recent.isNotEmpty()) {
                                item(key = "recent_header") {
                                    GlassSectionHeader(
                                        title = "Недавно слушали",
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }
                                items(recent, key = { "recent_${it.seeds.joinToString()}" }) { theme ->
                                    WaveThemeItem(title = theme.title, theme = theme, viewModel = viewModel, onDismiss = onDismiss)
                                }
                            }
                            item(key = "catalog_header") {
                                GlassSectionHeader(
                                    title = "Все жанры",
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            items(catalog, key = { "genre_${it.seeds.joinToString()}" }) { theme ->
                                WaveThemeItem(title = theme.title, theme = theme, viewModel = viewModel, onDismiss = onDismiss)
                            }
                        }
                        PlatformScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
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
private fun WaveThemeItem(
    title: String,
    subtitle: String? = null,
    theme: ThematicWavePreset?,
    viewModel: SearchViewModel,
    onDismiss: () -> Unit
) {
    val selected = viewModel.isWaveMode && viewModel.currentWaveSeeds == theme?.seeds.orEmpty()
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    if (isDejaVu) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(DejaVuShapes.ControlShape)
                .winampOutsetBevel(
                    bevelWidth = 1.5.dp,
                    surfaceColor = if (selected) DejaVuColors.PlaylistSelectedBg else DejaVuColors.ChassisElevated,
                    lightColor = if (selected) DejaVuColors.LcdCyan.copy(alpha = 0.6f) else DejaVuColors.BevelLight,
                    darkColor = DejaVuColors.BevelDark
                )
                .clickable(enabled = !viewModel.isWaveLoading, role = Role.Button) {
                    viewModel.selectWaveTheme(theme)
                    onDismiss()
                }
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            WinampLcdBox(modifier = Modifier.size(32.dp), showDotGrid = false) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Waves,
                        contentDescription = null,
                        tint = if (selected) DejaVuColors.LcdAmber else DejaVuColors.LcdGreen,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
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
            WinampLcdBox(modifier = Modifier.size(28.dp), showDotGrid = false) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (selected) Icons.Filled.Check else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = if (selected) DejaVuColors.LcdGreenBright else DejaVuColors.LcdAmber,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        return
    }

    val accent = MaterialTheme.colorScheme.primary
    val itemShape = RoundedCornerShape(14.dp)
    val containerColor = if (selected) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.065f)
    val borderColor = if (selected) accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.13f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(itemShape)
            .background(containerColor, itemShape)
            .border(BorderStroke(0.75.dp, borderColor), itemShape)
            .clickable(enabled = !viewModel.isWaveLoading, role = Role.Button) {
                viewModel.selectWaveTheme(theme)
                onDismiss()
            }
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(if (selected) accent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Waves,
                contentDescription = null,
                tint = if (selected) accent else Color.White.copy(alpha = 0.72f),
                modifier = Modifier.size(17.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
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
                    color = Color.White.copy(alpha = 0.64f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(if (selected) accent else Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (selected) Icons.Filled.Check else Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.80f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
