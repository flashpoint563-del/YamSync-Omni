package io.github.audiz.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.YandexCookieService
import io.github.audiz.isPlatformPickerSupported
import io.github.audiz.launchDirectoryPicker
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.WinampLedDot
import io.github.audiz.ui.dejavu.winampOutsetBevel
import kotlin.math.roundToInt

/**
 * 📦 Данные состояния настроек
 */
data class SettingsState(
    val isRecordToDiskActive: Boolean = false,
    val selectedQuality: String = "2",
    val appTheme: String = "Dark",
    val appDesignStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    val playerBackgroundStyle: PlayerBackgroundStyle = PlayerBackgroundStyle.SILK,
    val accentColor: String = "none",
    val musicStoragePath: String = "",
    val currentAccessToken: String = "",
    val authStatusMessage: String? = null,
    val isFetchingYnison: Boolean = false,
    val ynisonWaveSessionId: String? = null,
    val ynisonHost: String? = null,
    val ynisonError: String? = null,
    val storageStatusMessage: String? = null,
    val uiMode: String = "mobile",
    val crossfadeSeconds: Int = 3,
    val isUiWatchdogActive: Boolean = false,
    val hasPlusSubscription: Boolean? = null,
    val showAiLabels: Boolean = true,
)

/**
 * ⚡ Действия и колбэки панели настроек
 */
data class SettingsActions(
    val onClose: () -> Unit = {},
    val onToggleRecordToDisk: (Boolean) -> Unit = {},
    val onSaveQuality: (String) -> Unit = {},
    val onSaveTheme: (String) -> Unit = {},
    val onSaveDesignStyle: (AppDesignStyle) -> Unit = {},
    val onSavePlayerBackgroundStyle: (PlayerBackgroundStyle) -> Unit = {},
    val onSaveAccentColor: (String) -> Unit = {},
    val onSaveMusicPath: (String) -> Unit = {},
    val onSaveToken: (token: String, onComplete: (Boolean) -> Unit) -> Unit = { _, _ -> },
    val onClearAuthStatus: () -> Unit = {},
    val onFetchYnisonSession: () -> Unit = {},
    val onClearPlaylistsCache: () -> Unit = {},
    val onClearAllDownloadedMusic: () -> Unit = {},
    val onOpenEqualizer: ((initialTab: Int) -> Unit)? = null,
    val onOpenLogs: (() -> Unit)? = null,
    val onSaveUiMode: (String) -> Unit = {},
    val onSaveCrossfade: (Int) -> Unit = {},
    val onToggleUiWatchdog: (Boolean) -> Unit = {},
    val onRefreshPlusSubscription: () -> Unit = {},
    val onSaveShowAiLabels: (Boolean) -> Unit = {},
    val onProjectOpened: () -> Unit = {},
)

/**
 * ⚙️ Модальная панель (шторка) настроек приложения (Option 2: iOS / Apple Music Glass Sheets)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(
    visible: Boolean,
    state: SettingsState,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val uriHandler = LocalUriHandler.current
    val clipboardManager = LocalClipboardManager.current

    // 🔙 Системная кнопка "Назад" на Android закрывает настройки
    BackHandler(enabled = visible) {
        focusManager.clearFocus()
        keyboardController?.hide()
        actions.onClose()
    }

    val settingsScrollState = rememberScrollState()

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize()
    ) {
        var dragOffsetY by remember { mutableStateOf(0f) }
        val animatedOffsetY by animateFloatAsState(targetValue = dragOffsetY)

        LaunchedEffect(visible) {
            if (!visible) {
                dragOffsetY = 0f
            }
        }

        val isDarkTheme = isAppThemeDark()

        // 🔲 Полупрозрачный фон (scrim), клик по которому закрывает настройки
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    actions.onClose()
                }
        ) {
            val isCompact = maxWidth < 450.dp
            val horizontalCardPadding = if (isCompact) 8.dp else 16.dp
            val horizontalContentPadding = if (isCompact) 12.dp else 16.dp
            val endContentPadding = if (isCompact) 10.dp else 14.dp
            val cardModifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = horizontalCardPadding)
                .padding(top = 8.dp, bottom = 8.dp)
                .offset { IntOffset(0, animatedOffsetY.toInt()) }
                .animateEnterExit(
                    enter = slideInVertically { it / 2 },
                    exit = slideOutVertically { it / 2 }
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { /* Предотвращаем закрытие при клике по самой карточке */ }

            val settingsBody: @Composable () -> Unit = {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 🔝 Фиксированная шапка с Drag Handle, иконкой, кнопкой закрытия и свайпом вниз
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onVerticalDrag = { change, dragAmount ->
                                        if (dragAmount > 0 || dragOffsetY > 0) {
                                            dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                            change.consume()
                                        }
                                    },
                                    onDragEnd = {
                                        if (dragOffsetY > 100f) {
                                            focusManager.clearFocus()
                                            keyboardController?.hide()
                                            actions.onClose()
                                        }
                                        dragOffsetY = 0f
                                    },
                                    onDragCancel = {
                                        dragOffsetY = 0f
                                    }
                                )
                            }
                            .then(
                                if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
                                    Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp)
                                } else {
                                    Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)
                                }
                            )
                    ) {
                        GlassDialogHeader(
                            title = "Настройки",
                            icon = Icons.Filled.Settings,
                            showDragHandle = true,
                            onDismiss = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                actions.onClose()
                            }
                        )
                    }
                    GlassDivider()

                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(settingsScrollState)
                                .padding(
                                    start = horizontalContentPadding,
                                    end = endContentPadding,
                                    top = 12.dp,
                                    bottom = 18.dp
                                ),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // ==========================================
                            // 🎵 СЕКЦИЯ 1: Воспроизведение и звук
                            // ==========================================
                            GlassSectionHeader(
                                title = "Воспроизведение",
                                icon = Icons.Filled.PlayArrow
                            )
                            GlassSectionCard(
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                // 💾 Автоскачивание лайкнутых треков
                                GlassToggleRow(
                                    title = "Сохранение лайков",
                                    subtitle = "Автоматически скачивать треки при добавлении в «Мне нравится»",
                                    checked = state.isRecordToDiskActive,
                                    onCheckedChange = { actions.onToggleRecordToDisk(it) }
                                )

                                Spacer(modifier = Modifier.height(10.dp))
                                GlassDivider()
                                Spacer(modifier = Modifier.height(10.dp))

                                // 🤖 Маркировка ИИ-контента (Slopless)
                                GlassToggleRow(
                                    title = "Метки ИИ-музыки",
                                    subtitle = "Показывать бейдж у треков и исполнителей, созданных с помощью ИИ (база Slopless)",
                                    checked = state.showAiLabels,
                                    onCheckedChange = { actions.onSaveShowAiLabels(it) },
                                    badge = { AiContentBadge(compact = true) }
                                )

                                Spacer(modifier = Modifier.height(10.dp))
                                GlassDivider()
                                Spacer(modifier = Modifier.height(10.dp))

                                // 📻 Плавный переход (Кроссфейд)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Плавный переход между треками",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (state.crossfadeSeconds == 0) "Выкл (стык)" else "${state.crossfadeSeconds} сек",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        softWrap = false,
                                        maxLines = 1
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (state.crossfadeSeconds == 0) {
                                        "Умный стык: отрезает тишину в конце трека и переключает мгновенно."
                                    } else {
                                        "Радио-сведение: плавное наложение следующего трека за ${state.crossfadeSeconds} сек до конца."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                GlassSlider(
                                    value = state.crossfadeSeconds.toFloat(),
                                    onValueChange = { actions.onSaveCrossfade(it.roundToInt()) },
                                    valueRange = 0f..12f,
                                    steps = 11
                                )

                                Spacer(modifier = Modifier.height(8.dp))
                                GlassDivider()
                                Spacer(modifier = Modifier.height(10.dp))

                                // 🎛️ Эквалайзер и срезы частот
                                Text(
                                    text = "Эквалайзер и срезы частот",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "10 полос, фильтры Low-Cut (HPF) и High-Cut (LPF)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                val isDejaVuForDsp = state.appDesignStyle == AppDesignStyle.DEJA_VU ||
                                    LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val dspButtons = listOf(
                                        Triple(0, Icons.Default.Tune, "Эквалайзер"),
                                        Triple(1, Icons.Default.GraphicEq, "Срезы"),
                                        Triple(2, Icons.Default.Waves, "ViPER DSP")
                                    )
                                    dspButtons.forEach { (tabIdx, icon, label) ->
                                        GlassSecondaryButton(
                                            onClick = { actions.onOpenEqualizer?.invoke(tabIdx) },
                                            cornerRadius = 11.dp,
                                            contentPadding = if (isDejaVuForDsp) {
                                                PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                                            } else {
                                                PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            if (isDejaVuForDsp) {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Text(
                                                        label,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        style = DejaVuTypography.ButtonLabel.copy(fontSize = 10.sp)
                                                    )
                                                }
                                            } else {
                                                Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    label,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // ==========================================
                            // 🎨 СЕКЦИЯ 2: Внешний вид
                            // ==========================================
                            GlassSectionHeader(
                                title = "Внешний вид",
                                icon = Icons.Filled.Palette
                            )
                            GlassSectionCard(
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                val isDejaVuStyle = state.appDesignStyle == AppDesignStyle.DEJA_VU ||
                                    LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU

                                if (!isDejaVuStyle) {
                                    Text(
                                        text = "Тема оформления",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    GlassSegmentedControl(
                                        labels = listOf("Светлая", "Тёмная"),
                                        selectedIndex = if (state.appTheme == "Light") 0 else 1,
                                        onSelect = { idx ->
                                            actions.onSaveTheme(if (idx == 0) "Light" else "Dark")
                                        }
                                    )

                                    Spacer(modifier = Modifier.height(12.dp))
                                    GlassDivider()
                                    Spacer(modifier = Modifier.height(10.dp))
                                }

                                // 💎 Стиль оформления (Дизайн-система)
                                Text(
                                    text = "Стиль оформления",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Оформление интерфейса приложения",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AppDesignStyle.entries.forEach { style ->
                                        val isAvailable = style.isAvailable
                                        val isSelected = isAvailable && state.appDesignStyle == style
                                        if (isDejaVuStyle) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .alpha(if (isAvailable) 1f else 0.55f)
                                                    .clip(DejaVuShapes.ControlShape)
                                                    .winampOutsetBevel(
                                                        bevelWidth = 1.5.dp,
                                                        surfaceColor = if (isSelected) DejaVuColors.PlaylistSelectedBg else DejaVuColors.ChassisSurface,
                                                        lightColor = if (isSelected) DejaVuColors.LcdCyan.copy(alpha = 0.65f) else DejaVuColors.BevelLight,
                                                        darkColor = DejaVuColors.BevelDark
                                                    )
                                                    .then(
                                                        if (isAvailable) {
                                                            Modifier
                                                                .clickable { actions.onSaveDesignStyle(style) }
                                                                .pointerHoverIcon(PointerIcon.Hand)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                            modifier = Modifier.weight(1f, fill = false)
                                                        ) {
                                                            WinampLedDot(active = isSelected, size = 6.dp)
                                                            Text(
                                                                text = style.title,
                                                                style = MaterialTheme.typography.labelLarge,
                                                                fontWeight = FontWeight.Bold,
                                                                color = if (isSelected) DejaVuColors.LcdAmber else DejaVuColors.TextPrimary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                        if (isSelected) {
                                                            GlassCheckCircle(checked = true, size = 18.dp)
                                                        }
                                                    }
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        text = style.description,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = DejaVuColors.TextSecondary
                                                    )
                                                }
                                            }
                                        } else {
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = when {
                                                    isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                                    !isAvailable -> Color.White.copy(alpha = 0.03f)
                                                    else -> Color.White.copy(alpha = 0.06f)
                                                },
                                                border = BorderStroke(
                                                    width = if (isSelected) 1.25.dp else 0.75.dp,
                                                    color = when {
                                                        isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                                                        !isAvailable -> Color.White.copy(alpha = 0.08f)
                                                        else -> Color.White.copy(alpha = 0.14f)
                                                    }
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .alpha(if (isAvailable) 1f else 0.55f)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .then(
                                                        if (isAvailable) {
                                                            Modifier
                                                                .clickable { actions.onSaveDesignStyle(style) }
                                                                .pointerHoverIcon(PointerIcon.Hand)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Text(
                                                            text = style.title,
                                                            style = MaterialTheme.typography.labelLarge,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                            color = Color.White,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false)
                                                        )
                                                        if (isSelected) {
                                                            GlassCheckCircle(checked = true, size = 18.dp)
                                                        } else if (!isAvailable) {
                                                            Surface(
                                                                shape = RoundedCornerShape(6.dp),
                                                                color = Color.White.copy(alpha = 0.10f)
                                                            ) {
                                                                Text(
                                                                    text = "Скоро",
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = Color.White.copy(alpha = 0.72f),
                                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                                    maxLines = 1
                                                                )
                                                            }
                                                        }
                                                    }
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        text = style.description,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = Color.White.copy(alpha = 0.65f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (!isDejaVuStyle) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    GlassDivider()
                                    Spacer(modifier = Modifier.height(10.dp))

                                    // 🌊 Стиль фона полноэкранного плеера
                                    Text(
                                        text = "Стиль фона плеера",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Эффект перетекания цветов обложки при воспроизведении",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.65f)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        PlayerBackgroundStyle.entries.forEach { bgStyle ->
                                            val isSelected = state.playerBackgroundStyle == bgStyle
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                                } else {
                                                    Color.White.copy(alpha = 0.06f)
                                                },
                                                border = BorderStroke(
                                                    width = if (isSelected) 1.25.dp else 0.75.dp,
                                                    color = if (isSelected) {
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                                                    } else {
                                                        Color.White.copy(alpha = 0.14f)
                                                    }
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .clickable { actions.onSavePlayerBackgroundStyle(bgStyle) }
                                                    .pointerHoverIcon(PointerIcon.Hand)
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Text(
                                                            text = bgStyle.title,
                                                            style = MaterialTheme.typography.labelLarge,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                            color = Color.White,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false)
                                                        )
                                                        if (isSelected) {
                                                            GlassCheckCircle(checked = true, size = 18.dp)
                                                        }
                                                    }
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        text = bgStyle.description,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = Color.White.copy(alpha = 0.65f)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))
                                    GlassDivider()
                                    Spacer(modifier = Modifier.height(10.dp))

                                    // 🎨 Цветовой акцент
                                    val selectedAccent = AppAccentColor.fromKey(state.accentColor)
                                    val multicolorBrush = remember {
                                        Brush.sweepGradient(
                                            colors = listOf(
                                                Color(0xFFFA2D48),
                                                Color(0xFFFF9F0A),
                                                Color(0xFF2DD881),
                                                Color(0xFF38BDF8),
                                                Color(0xFF9D4EDD),
                                                Color(0xFFFA2D48)
                                            )
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Цветовой акцент",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = selectedAccent.previewColor.copy(alpha = 0.22f),
                                            border = BorderStroke(
                                                0.75.dp,
                                                selectedAccent.previewColor.copy(alpha = 0.55f)
                                            )
                                        ) {
                                            Text(
                                                text = selectedAccent.title,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (selectedAccent.isMulticolor) {
                                                    Color.White.copy(alpha = 0.94f)
                                                } else {
                                                    selectedAccent.previewColor
                                                },
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "По умолчанию разноцветный — каждый раздел использует собственный цветовой акцент; при выборе цвета интерфейс окрашивается в единый тон",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.65f)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    GlassSelectionRow(
                                        title = "Разноцветный (по умолчанию)",
                                        subtitle = "Сбалансированные цветные акценты для каждого раздела",
                                        selected = selectedAccent.isMulticolor,
                                        onClick = { actions.onSaveAccentColor(AppAccentColor.MULTICOLOR.key) },
                                        leadingContent = {
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .border(
                                                        width = if (selectedAccent.isMulticolor) 1.5.dp else 0.75.dp,
                                                        color = Color.White.copy(alpha = if (selectedAccent.isMulticolor) 0.75f else 0.24f),
                                                        shape = CircleShape
                                                    )
                                                    .padding(3.dp)
                                                    .background(multicolorBrush, CircleShape)
                                            )
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                        val columns = if (maxWidth >= 420.dp) 5 else 4
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            AppAccentColor.selectableSwatches.chunked(columns).forEach { rowItems ->
                                                Row(modifier = Modifier.fillMaxWidth()) {
                                                    rowItems.forEach { accent ->
                                                        val isSelected = accent == selectedAccent
                                                        val checkTint = if (accent.previewColor.luminance() > 0.55f) {
                                                            Color(0xFF0F172A)
                                                        } else {
                                                            Color.White
                                                        }
                                                        Column(
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .clickable {
                                                                    val nextKey = if (isSelected) AppAccentColor.MULTICOLOR.key else accent.key
                                                                    actions.onSaveAccentColor(nextKey)
                                                                }
                                                                .pointerHoverIcon(PointerIcon.Hand)
                                                                .padding(vertical = 4.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally,
                                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(42.dp)
                                                                    .border(
                                                                        width = if (isSelected) 2.dp else 0.75.dp,
                                                                        color = if (isSelected) accent.previewColor else Color.White.copy(alpha = 0.18f),
                                                                        shape = CircleShape
                                                                    )
                                                                    .padding(4.dp)
                                                                    .background(
                                                                        Brush.linearGradient(
                                                                            listOf(accent.previewColor, accent.secondaryColor)
                                                                        ),
                                                                        CircleShape
                                                                    ),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                if (isSelected) {
                                                                    Icon(
                                                                        imageVector = Icons.Filled.Check,
                                                                        contentDescription = null,
                                                                        tint = checkTint,
                                                                        modifier = Modifier.size(18.dp)
                                                                    )
                                                                }
                                                            }
                                                            Text(
                                                                text = accent.title,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.65f),
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                    repeat(columns - rowItems.size) { Spacer(modifier = Modifier.weight(1f)) }
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                GlassDivider()
                                Spacer(modifier = Modifier.height(10.dp))

                                // 📱 Вид интерфейса
                                Text(
                                    text = "Вид интерфейса",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                GlassSegmentedControl(
                                    labels = listOf("Мобильный", "ПК"),
                                    selectedIndex = if (state.uiMode == "desktop") 1 else 0,
                                    onSelect = { idx ->
                                        actions.onSaveUiMode(if (idx == 1) "desktop" else "mobile")
                                    }
                                )
                            }

                            // ==========================================
                            // 📂 СЕКЦИЯ 3: Загрузки и память
                            // ==========================================
                            GlassSectionHeader(
                                title = "Загрузки и память",
                                icon = Icons.Filled.FolderOpen
                            )
                            GlassSectionCard(
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                // 🎚️ Качество скачивания
                                Text(
                                    text = "Качество скачивания",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    GlassSelectionRow(
                                        title = "Low",
                                        subtitle = "Экономия места и быстрое скачивание",
                                        selected = state.selectedQuality == "1",
                                        onClick = { actions.onSaveQuality("1") }
                                    )
                                    GlassSelectionRow(
                                        title = "High",
                                        subtitle = "Максимальное качество аудио (FLAC / HQ)",
                                        selected = state.selectedQuality == "2",
                                        onClick = { actions.onSaveQuality("2") }
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                GlassDivider()
                                Spacer(modifier = Modifier.height(10.dp))

                                // 📂 Папка загрузки
                                Text(
                                    text = "Папка загрузки",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(6.dp))

                                var pathInput by remember(state.musicStoragePath) {
                                    mutableStateOf(state.musicStoragePath)
                                }
                                var pathSaved by remember { mutableStateOf(false) }

                                GlassTextField(
                                    value = pathInput,
                                    onValueChange = { pathInput = it; pathSaved = false },
                                    label = "Путь",
                                    singleLine = true,
                                    trailingIcon = if (isPlatformPickerSupported) {
                                        {
                                            GlassIconAction(
                                                icon = Icons.Filled.FolderOpen,
                                                contentDescription = "Выбрать папку",
                                                size = 28.dp,
                                                onClick = {
                                                    launchDirectoryPicker { picked ->
                                                        if (!picked.isNullOrBlank()) {
                                                            pathInput = picked
                                                            actions.onSaveMusicPath(picked)
                                                            pathSaved = true
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    } else null
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (isPlatformPickerSupported) {
                                        GlassSecondaryButton(
                                            onClick = {
                                                launchDirectoryPicker { picked ->
                                                    if (!picked.isNullOrBlank()) {
                                                        pathInput = picked
                                                        actions.onSaveMusicPath(picked)
                                                        pathSaved = true
                                                    }
                                                }
                                            },
                                            cornerRadius = 12.dp,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Обзор...", maxLines = 1, softWrap = false)
                                        }
                                    }
                                    GlassPrimaryButton(
                                        onClick = {
                                            actions.onSaveMusicPath(pathInput)
                                            pathSaved = true
                                        },
                                        enabled = pathInput.isNotBlank() && pathInput != state.musicStoragePath,
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Сохранить путь", maxLines = 1, softWrap = false)
                                    }
                                    if (pathSaved) {
                                        Text(
                                            text = "✅ Сохранено!",
                                            color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.align(Alignment.CenterVertically)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                GlassDivider()
                                Spacer(modifier = Modifier.height(10.dp))

                                // 🗑️ Управление хранилищем и кешем
                                Text(
                                    text = "Управление хранилищем и кешем",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(8.dp))

                                var showDeleteAllConfirmation by remember { mutableStateOf(false) }

                                FlowRow(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GlassSecondaryButton(
                                        onClick = { actions.onClearPlaylistsCache() },
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteSweep,
                                            contentDescription = null,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Очистить кеш плейлистов")
                                    }

                                    GlassDangerButton(
                                        onClick = { showDeleteAllConfirmation = true },
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteForever,
                                            contentDescription = null,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Удалить все скачанные треки")
                                    }
                                }

                                if (state.storageStatusMessage != null) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = state.storageStatusMessage,
                                        color = if (state.storageStatusMessage.startsWith("✅")) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        },
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }

                                if (showDeleteAllConfirmation) {
                                    AppAlertDialog(
                                        onDismissRequest = { showDeleteAllConfirmation = false },
                                        title = { Text("Удаление всей музыки") },
                                        text = {
                                            Text("Вы действительно хотите удалить все скачанные аудиофайлы из папки хранения музыки? Это действие нельзя отменить.")
                                        },
                                        confirmButton = {
                                            GlassDangerButton(
                                                onClick = {
                                                    showDeleteAllConfirmation = false
                                                    actions.onClearAllDownloadedMusic()
                                                },
                                                solid = true
                                            ) {
                                                Text("Удалить всё")
                                            }
                                        },
                                        dismissButton = {
                                            GlassSecondaryButton(onClick = { showDeleteAllConfirmation = false }) {
                                                Text("Отмена")
                                            }
                                        }
                                    )
                                }
                            }

                            // ==========================================
                            // 🔑 СЕКЦИЯ 4: Аккаунт Яндекс и Ynison
                            // ==========================================
                            GlassSectionHeader(
                                title = "Аккаунт Яндекс и Ynison",
                                icon = Icons.Filled.Person
                            )
                            GlassSectionCard(
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                Text(
                                    text = "Авторизация в Яндекс Музыке (OAuth)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "1. Нажмите кнопку, чтобы открыть страницу авторизации в Яндекс в браузере.\n2. После подтверждения доступа скопируйте ссылку из адресной строки (или access_token) и вставьте ниже:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                                Spacer(modifier = Modifier.height(8.dp))

                                var tokenInput by remember(state.currentAccessToken) {
                                    mutableStateOf(state.currentAccessToken)
                                }

                                GlassPrimaryButton(
                                    onClick = { uriHandler.openUri(YandexCookieService.OAUTH_AUTH_URL) },
                                    cornerRadius = 12.dp,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
                                ) {
                                    Text("🌐 1. Получить токен в браузере")
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                GlassTextField(
                                    value = tokenInput,
                                    onValueChange = {
                                        tokenInput = it
                                        actions.onClearAuthStatus()
                                    },
                                    label = "OAuth access_token или ссылка из адресной строки",
                                    placeholder = "https://music.yandex.ru/#access_token=AQAAAA... или AQAAAA...",
                                    singleLine = false,
                                    maxLines = 3
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GlassSecondaryButton(
                                        onClick = {
                                            actions.onSaveToken(tokenInput) { success ->
                                                if (success) {
                                                    tokenInput = state.currentAccessToken
                                                }
                                            }
                                        },
                                        enabled = tokenInput.isNotBlank(),
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Text("💾 2. Сохранить токен", maxLines = 1, softWrap = false)
                                    }

                                    if (state.authStatusMessage != null) {
                                        Text(
                                            text = state.authStatusMessage,
                                            color = if (state.authStatusMessage.startsWith("✅")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.align(Alignment.CenterVertically)
                                        )
                                    }
                                }

                                // 👑 Статус подписки Яндекс Плюс
                                if (state.currentAccessToken.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    val badgeColor = when (state.hasPlusSubscription) {
                                        true -> Color(0xFF4CAF50)
                                        false -> Color(0xFFFFA000)
                                        null -> Color.White.copy(alpha = 0.72f)
                                    }
                                    val badgeIcon = when (state.hasPlusSubscription) {
                                        true -> "👑"
                                        false -> "⚠️"
                                        null -> "⏳"
                                    }
                                    val badgeTitle = when (state.hasPlusSubscription) {
                                        true -> "Подписка Яндекс Плюс активна"
                                        false -> "Подписка Яндекс Плюс не активна"
                                        null -> "Проверка подписки Яндекс Плюс..."
                                    }
                                    val badgeSubtitle = when (state.hasPlusSubscription) {
                                        true -> "Доступны персональные рекомендации и все стили Волны"
                                        false -> "Базовый режим: доступны чарты и стандартная Моя Волна"
                                        null -> "Запрашиваем статус аккаунта в Яндекс Музыке..."
                                    }

                                    GlassSectionCard(
                                        cornerRadius = 12.dp,
                                        containerColor = badgeColor.copy(alpha = 0.12f),
                                        borderColor = badgeColor.copy(alpha = 0.35f),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = badgeIcon,
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = badgeTitle,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = badgeColor
                                                )
                                                Text(
                                                    text = badgeSubtitle,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = Color.White.copy(alpha = 0.72f)
                                                )
                                            }
                                            GlassIconAction(
                                                icon = Icons.Filled.Refresh,
                                                contentDescription = "Обновить статус подписки",
                                                size = 32.dp,
                                                tint = badgeColor,
                                                containerColor = badgeColor.copy(alpha = 0.14f),
                                                borderColor = badgeColor.copy(alpha = 0.30f),
                                                onClick = { actions.onRefreshPlusSubscription() }
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                GlassDivider()
                                Spacer(modifier = Modifier.height(10.dp))

                                // 🌊 Блок Ynison WebSocket (Моя Волна)
                                Text(
                                    text = "🌊 Ynison WebSocket (Моя Волна)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Служба реального времени для синхронизации очереди и управления устройствами.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                                Spacer(modifier = Modifier.height(8.dp))

                                FlowRow(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    GlassSecondaryButton(
                                        onClick = { actions.onFetchYnisonSession() },
                                        enabled = !state.isFetchingYnison && state.currentAccessToken.isNotBlank(),
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Text(if (state.isFetchingYnison) "⏳ Подключение..." else "🔄 Запросить Ynison Session")
                                    }

                                    if (state.ynisonWaveSessionId != null) {
                                        SelectionContainer(modifier = Modifier.align(Alignment.CenterVertically)) {
                                            Text(
                                                text = "ID: ${state.ynisonWaveSessionId}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }

                                // ⚠️ Ошибка подключения к Ynison хосту
                                if (!state.ynisonError.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    val err = MaterialTheme.colorScheme.error
                                    GlassSectionCard(
                                        cornerRadius = 12.dp,
                                        containerColor = err.copy(alpha = 0.14f),
                                        borderColor = err.copy(alpha = 0.42f),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text("⚠️", style = MaterialTheme.typography.labelMedium)
                                            Text(
                                                text = "Сбой соединения с сервером Ynison",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = err
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        SelectionContainer {
                                            Text(
                                                text = state.ynisonError,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color.White.copy(alpha = 0.85f)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "🛡️ Активирован резервный режим Rotor (Моя Волна продолжает играть без сбоев)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                } else if (state.ynisonWaveSessionId != null && !state.ynisonHost.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Подключено к хосту: ${state.ynisonHost}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.65f)
                                    )
                                }
                            }

                            // ==========================================
                            // 📋 СЕКЦИЯ 5: Поддержка и отладка
                            // ==========================================
                            GlassSectionHeader(
                                title = "Поддержка и отладка",
                                icon = Icons.Filled.Description
                            )
                            GlassSectionCard(
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                Text(
                                    text = "Поддержать проект",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Звезда на GitHub помогает развитию Omni",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                                Spacer(modifier = Modifier.height(8.dp))

                                var copiedLink by remember { mutableStateOf(false) }
                                var projectOpenFailed by remember { mutableStateOf(false) }
                                if (projectOpenFailed) {
                                    Text(
                                        text = "Не удалось открыть браузер. Попробуйте ещё раз.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    GlassSecondaryButton(
                                        onClick = {
                                            try {
                                                uriHandler.openUri(io.github.audiz.support.PROJECT_GITHUB_URL)
                                                projectOpenFailed = false
                                                actions.onProjectOpened()
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                projectOpenFailed = true
                                            }
                                        },
                                        cornerRadius = 12.dp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                                        modifier = Modifier.weight(1f).heightIn(min = 40.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.StarBorder,
                                            contentDescription = null,
                                            tint = Color(0xFFFF922B),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Поставить звезду",
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }

                                    GlassIconAction(
                                        icon = if (copiedLink) Icons.Filled.Check else Icons.Filled.ContentCopy,
                                        contentDescription = "Скопировать ссылку",
                                        size = 40.dp,
                                        tint = if (copiedLink) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(io.github.audiz.support.PROJECT_GITHUB_URL))
                                            copiedLink = true
                                        }
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                GlassDivider()
                                Spacer(modifier = Modifier.height(10.dp))

                                Text(
                                    text = "Отладка и логи",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Просмотр и копирование журнала работы приложения",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                GlassSecondaryButton(
                                    onClick = { actions.onOpenLogs?.invoke() },
                                    cornerRadius = 12.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Description,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Открыть журнал логов", maxLines = 1)
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                GlassDivider()
                                Spacer(modifier = Modifier.height(8.dp))

                                GlassToggleRow(
                                    title = "Детектор лагов UI (Watchdog)",
                                    subtitle = "Записывать в лог стек вызовов потоков при зависаниях интерфейса (>100мс)",
                                    checked = state.isUiWatchdogActive,
                                    onCheckedChange = actions.onToggleUiWatchdog
                                )
                            }
                        }

                        PlatformScrollbar(
                            state = settingsScrollState,
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp)
                        )
                    }
                }
            }
            AppDialogSurface(
                modifier = cardModifier,
                isDarkTheme = isDarkTheme
            ) {
                settingsBody()
            }
        }
    }
}
