package io.github.audiz.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.audiz.wave.WaveManager
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.audiz.SearchViewModel
import io.github.audiz.models.ThematicWavePreset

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
    PlayerSelectionDialog(
        title = "Темы волны",
        subtitle = "Выберите тему, чтобы слушать волну",
        icon = Icons.Filled.Waves,
        listState = listState,
        onDismiss = onDismiss,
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
        }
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
    PlayerSelectionCard(
        title = title,
        subtitle = subtitle,
        icon = themeIcon,
        selected = selected,
        shape = shape,
        modifier = modifier,
        enabled = !viewModel.isWaveLoading,
        onClick = {
            viewModel.selectWaveTheme(theme)
            onDismiss()
        }
    )
}
