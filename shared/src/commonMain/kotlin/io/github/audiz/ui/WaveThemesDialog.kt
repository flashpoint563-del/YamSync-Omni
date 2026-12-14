package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Forest
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.SentimentDissatisfied
import androidx.compose.material.icons.filled.SentimentVerySatisfied
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.audiz.wave.WaveManager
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

private enum class WaveLanguage(val label: String, val seed: String?) {
    ANY("Любой", null),
    RUSSIAN("На русском", "settingLanguage:russian"),
    FOREIGN("Иностранный", "settingLanguage:not-russian"),
    INSTRUMENTAL("Без слов", "settingLanguage:without-words");

    fun applyTo(theme: ThematicWavePreset?): ThematicWavePreset? {
        val languageSeed = seed ?: return theme
        val title = theme?.title ?: "Персональная"
        return ThematicWavePreset(
            title = "$title · $label",
            seeds = (theme?.seeds ?: listOf("user:onyourwave")) + languageSeed
        )
    }
}

@Composable
internal fun WaveThemesDialog(viewModel: SearchViewModel, onDismiss: () -> Unit) {
    val recent = viewModel.recentThematicWaves.take(3)
    val categories = remember(viewModel) {
        mapOf(
            "Жанры" to viewModel.thematicWavePresets,
            "Настроение" to WaveManager.MOOD_PRESETS,
            "Занятия" to WaveManager.ACTIVITY_PRESETS
        )
    }
    var category by rememberSaveable { mutableStateOf("Жанры") }
    var language by rememberSaveable {
        mutableStateOf(WaveLanguage.entries.firstOrNull { it.seed != null && it.seed in viewModel.currentWaveSeeds } ?: WaveLanguage.ANY)
    }
    val catalog = categories.getValue(category)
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
                val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
                val headerBackdrop = remember { HeaderBackdropState() }
                val outerPad = if (compact) 14.dp else 18.dp
                CompositionLocalProvider(LocalHeaderBackdrop provides headerBackdrop) {
                    FloatingBarsLayout(
                        modifier = Modifier.fillMaxSize(),
                        topBar = {
                            GlassFloatingDialogHeader(
                                title = "Темы волны",
                                subtitle = "Выберите тему, чтобы слушать волну",
                                icon = Icons.Filled.Waves,
                                contentPadding = PaddingValues(
                                    start = outerPad,
                                    end = outerPad,
                                    top = outerPad,
                                    bottom = 10.dp
                                ),
                                trailingContent = {
                                    IconButton(
                                        enabled = !viewModel.isWaveLoading,
                                        onClick = {
                                            viewModel.resetToDefaultWave()
                                            onDismiss()
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = "Сбросить настройки Моей волны"
                                        )
                                    }
                                },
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
                                item(key = "language") {
                                    Column {
                                        GlassSectionHeader(title = "Язык треков")
                                        androidx.compose.foundation.lazy.LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            WaveLanguage.entries.forEach { option ->
                                                item(key = option.name) {
                                                    FilterChip(
                                                        selected = language == option,
                                                        onClick = { language = option },
                                                        label = { Text(option.label) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                item(key = "personal") {
                                    WaveThemeItem(
                                        title = "Персональная",
                                        subtitle = "Под ваш вкус",
                                        theme = language.applyTo(null),
                                        viewModel = viewModel,
                                        shape = ConnectedShapes.Card.single,
                                        modifier = Modifier.animatedListItem(this, allowPlacement = !listState.isScrollInProgress),
                                        onDismiss = onDismiss
                                    )
                                }
                                if (recent.isNotEmpty()) {
                                    item(key = "recent_header") {
                                        GlassSectionHeader(
                                            title = "Недавно слушали",
                                            modifier = Modifier
                                                .padding(top = 8.dp, bottom = 4.dp)
                                                .animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                                        )
                                    }
                                    itemsIndexed(recent, key = { _, it -> "recent_${it.seeds.joinToString()}" }) { idx, theme ->
                                        WaveThemeItem(
                                            title = theme.title,
                                            theme = theme,
                                            viewModel = viewModel,
                                            shape = ConnectedShapes.Card.inColumn(idx, recent.size),
                                            modifier = Modifier.animatedListItem(this, allowPlacement = !listState.isScrollInProgress),
                                            onDismiss = onDismiss
                                        )
                                    }
                                }
                                item(key = "catalog_header") {
                                    androidx.compose.foundation.lazy.LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        categories.keys.forEach { name ->
                                            item(key = name) {
                                                FilterChip(
                                                    selected = category == name,
                                                    onClick = { category = name },
                                                    label = { Text(name) }
                                                )
                                            }
                                        }
                                    }
                                }
                                itemsIndexed(catalog, key = { _, it -> "catalog_${it.seeds.joinToString()}" }) { idx, theme ->
                                    WaveThemeItem(
                                        title = theme.title,
                                        theme = language.applyTo(theme),
                                        viewModel = viewModel,
                                        shape = ConnectedShapes.Card.inColumn(idx, catalog.size),
                                        modifier = Modifier.animatedListItem(this, allowPlacement = !listState.isScrollInProgress),
                                        onDismiss = onDismiss
                                    )
                                }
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

private val waveThemeIcons = mapOf(
    "genre:rock" to Icons.Filled.ElectricBolt,
    "genre:pop" to Icons.Filled.Star,
    "genre:pop-rock" to Icons.Filled.Bolt,
    "genre:rap" to Icons.Filled.Mic,
    "genre:electronic" to Icons.Filled.GraphicEq,
    "genre:metal" to Icons.Filled.Build,
    "genre:jazz" to Icons.Filled.MusicNote,
    "genre:indie" to Icons.Filled.Explore,
    "genre:punk" to Icons.Filled.FlashOn,
    "genre:lofi" to Icons.Filled.Headphones,
    "genre:classical" to Icons.Filled.Piano,
    "genre:rnb" to Icons.Filled.Favorite,
    "genre:folk" to Icons.Filled.Forest,
    "genre:soundtrack" to Icons.Filled.Movie,
    "genre:disco" to Icons.Filled.Celebration,
    "genre:blues" to Icons.Filled.WaterDrop,
    "genre:alternative" to Icons.Filled.AltRoute,
    "genre:ambient" to Icons.Filled.Cloud,
    "genre:reggae" to Icons.Filled.WbSunny,
    "genre:synthpop" to Icons.Filled.Keyboard,
    "genre:funk" to Icons.Filled.Album,
    "mood:calm" to Icons.Filled.Spa,
    "mood:energetic" to Icons.Filled.LocalFireDepartment,
    "mood:happy" to Icons.Filled.SentimentVerySatisfied,
    "mood:sad" to Icons.Filled.SentimentDissatisfied,
    "activity:study-background" to Icons.Filled.MenuBook,
    "activity:workout" to Icons.Filled.FitnessCenter,
    "activity:road-trip" to Icons.Filled.DirectionsCar,
    "activity:fall-asleep" to Icons.Filled.Bedtime
)

@Composable
private fun WaveThemeItem(
    title: String,
    subtitle: String? = null,
    theme: ThematicWavePreset?,
    viewModel: SearchViewModel,
    shape: CornerBasedShape = RoundedCornerShape(14.dp),
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit
) {
    val themeIcon = theme?.seeds?.firstNotNullOfOrNull(waveThemeIcons::get) ?: Icons.Filled.Waves
    val selected = viewModel.isWaveMode && viewModel.currentWaveSeeds == theme?.seeds.orEmpty()
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    if (isDejaVu) {
        Row(
            modifier = modifier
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
                        imageVector = themeIcon,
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
    val itemShape = animateCornersAsState(shape)
    val containerColor by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.065f),
        animationSpec = FluidMotion.defaultTween(160),
        label = "waveThemeBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.13f),
        animationSpec = FluidMotion.defaultTween(160),
        label = "waveThemeBorder"
    )

    Row(
        modifier = modifier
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
                imageVector = themeIcon,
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
