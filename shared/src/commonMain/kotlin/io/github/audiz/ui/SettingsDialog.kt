package io.github.audiz.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.IconButton
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.YandexCookieService
import io.github.audiz.core.BuildInfo
import io.github.audiz.isPlatformPickerSupported
import io.github.audiz.launchDirectoryPicker
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.WinampLcdBox
import io.github.audiz.update.UpdateInfo
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

/**
 * 📦 Данные состояния настроек
 */
data class SettingsState(
    val isRecordToDiskActive: Boolean = false,
    val selectedQuality: String = "2",
    val appTheme: String = "Dark",
    val appDesignStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    val playerSnow: Boolean = false,
    val inkFrameRate: InkFrameRate = InkFrameRate.FPS_60,
    val inkQuality: InkQuality = InkQuality.HIGH,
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
    val skipTrackSilence: Boolean = false,
    val isUiWatchdogActive: Boolean = false,
    val hasPlusSubscription: Boolean? = null,
    val showAiLabels: Boolean = true,
    val skipAiTracksInWave: Boolean = false,
    val prioritizeCustomLocalSources: Boolean = true,
    val fuzzyLocalMatching: Boolean = true,
    val enableCensorBypass: Boolean = true,
    val isCensorBypassRefreshing: Boolean = false,
    val censorBypassStatus: String = "",
    val showSourceBadges: Boolean = true,
    val appVersion: String = BuildInfo.APP_VERSION,
    val availableUpdate: UpdateInfo? = null,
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
    val onSavePlayerSnow: (Boolean) -> Unit = {},
    val onSaveInkFrameRate: (InkFrameRate) -> Unit = {},
    val onSaveInkQuality: (InkQuality) -> Unit = {},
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
    val onSaveSkipTrackSilence: (Boolean) -> Unit = {},
    val onToggleUiWatchdog: (Boolean) -> Unit = {},
    val onRefreshPlusSubscription: () -> Unit = {},
    val onSaveShowAiLabels: (Boolean) -> Unit = {},
    val onSaveSkipAiTracksInWave: (Boolean) -> Unit = {},
    val onSavePrioritizeCustomLocalSources: (Boolean) -> Unit = {},
    val onSaveFuzzyLocalMatching: (Boolean) -> Unit = {},
    val onSaveEnableCensorBypass: (Boolean) -> Unit = {},
    val onRefreshCensorBypass: () -> Unit = {},
    val onSaveShowSourceBadges: (Boolean) -> Unit = {},
    val onProjectOpened: () -> Unit = {},
)

private val SettingsMatteCardBg @Composable get() = MaterialTheme.colorScheme.surface
private val SettingsMatteButtonBg @Composable get() = MaterialTheme.colorScheme.surfaceVariant
private val SettingsMatteBorder get() = Color.Transparent
private val SettingsMatteSubtitleColor @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

/**
 * ⚙️ Модальная панель настроек приложения со структурированным хабом разделов и подразделов
 */
@Composable
fun SettingsDialog(
    visible: Boolean,
    state: SettingsState,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible, modifier = modifier.fillMaxSize(),
        enter = EnterTransition.None, exit = ExitTransition.None) {
        SettingsContent(visible, state, actions)
    }
}

@Composable
private fun AnimatedVisibilityScope.SettingsContent(
    visible: Boolean, state: SettingsState, actions: SettingsActions
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val uriHandler = LocalUriHandler.current

    var currentPage by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    var isSearchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    fun dismissAll() {
        focusManager.clearFocus()
        keyboardController?.hide()
        actions.onClose()
    }

    var skipPageTransition by remember { mutableStateOf(false) }

    fun navigateTo(page: SettingsPage) {
        skipPageTransition = false
        focusManager.clearFocus()
        keyboardController?.hide()
        currentPage = page
    }

    fun handleBack(): Boolean = when {
        isSearchActive && currentPage == SettingsPage.MAIN -> {
            isSearchActive = false
            searchQuery = ""
            focusManager.clearFocus()
            keyboardController?.hide()
            true
        }
        currentPage != SettingsPage.MAIN -> {
            navigateTo(SettingsPage.MAIN)
            true
        }
        else -> false
    }

    // 🔙 Системная кнопка "Назад" на Android закрывает поиск -> подраздел -> настройки
    val backScope = rememberCoroutineScope()
    var progress by remember { mutableFloatStateOf(0f) }
    var edgeSign by remember { mutableFloatStateOf(1f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    var gestureStarted by remember(visible) { mutableStateOf(false) }
    var committing by remember { mutableStateOf(false) }

    PredictiveBackHandler(
        enabled = visible,
        onProgressChange = { event ->
            if (!committing && event.inProgress) {
                settling?.cancel()
                gestureStarted = true
                edgeSign = if (event.isFromLeftEdge) 1f else -1f
                progress = event.progress / 3f
            } else if (!committing && event.progress == 0f && gestureStarted) {
                gestureStarted = false
                settling?.cancel()
                settling = backScope.launch {
                    animate(progress, 0f, animationSpec = spring(dampingRatio = 1f)) { value, _ ->
                        progress = value
                    }
                }
            }
        },
        onBack = {
            if (!committing) {
                settling?.cancel()
                if (!gestureStarted) {
                    if (!handleBack()) dismissAll()
                } else {
                    gestureStarted = false
                    committing = true
                    settling = backScope.launch {
                        animate(progress, 1f, animationSpec = tween(260)) { value, _ ->
                            progress = value
                        }
                        val wasSection = currentPage != SettingsPage.MAIN
                        if (handleBack()) {
                            skipPageTransition = wasSection
                            progress = 0f
                            committing = false
                        } else {
                            dismissAll()
                        }
                    }
                }
            }
        }
    )
    androidx.compose.runtime.DisposableEffect(visible) {
        onDispose { settling?.cancel() }
    }

    val scheme = SettingsTokens.colors(isAppThemeDark(), state.accentColor)
    val mainScroll = rememberScrollState()
    val resultScroll = rememberScrollState()
    val sections = rememberSaveableStateHolder()
    val searching = searchQuery.isNotBlank()
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography.copy(
        bodyMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp),
        bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 18.sp)
    )) {
        Box(Modifier.fillMaxSize().background(scheme.background)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .semantics { paneTitle = "Настройки"; isTraversalGroup = true }
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
            contentAlignment = Alignment.TopCenter) {
            AnimatedContent(
                targetState = currentPage,
                transitionSpec = {
                    val sign = if (targetState == SettingsPage.MAIN) -1 else 1
                    if (skipPageTransition) EnterTransition.None togetherWith ExitTransition.None
                    else (slideInHorizontally(tween(300)) { sign * it / 3 } + fadeIn(tween(280))) togetherWith
                        (slideOutHorizontally(tween(300)) { -sign * it / 3 } + fadeOut(tween(250)))
                },
                modifier = Modifier.widthIn(max = 680.dp).fillMaxSize()
                    .animateEnterExit(
                        enter = fadeIn(tween(280)) + slideInVertically(tween(300)) { it / 12 },
                        exit = fadeOut(tween(250)) + slideOutVertically(tween(270)) { it / 12 }
                    ).graphicsLayer {
                    translationX = size.width * edgeSign * progress
                },
                label = "settingsPages"
            ) { page ->
                sections.SaveableStateProvider(page.name) {
                    val home = page == SettingsPage.MAIN
                    val scroll = if (!home) rememberScrollState() else if (searching) resultScroll else mainScroll
                    val threshold = with(LocalDensity.current) { 44.sp.toPx() }
                    val collapse by remember(scroll, threshold) {
                        derivedStateOf { (scroll.value / threshold).coerceIn(0f, 1f) }
                    }
                    Column(Modifier.fillMaxSize().background(scheme.background)) {
                        Box(Modifier.fillMaxWidth().background(scheme.surface.copy(alpha = 0.84f * collapse))
                            .padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                            Text(page.title, Modifier.padding(horizontal = 50.dp).graphicsLayer { alpha = collapse }
                                .clearAndSetSemantics {}, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(
                                onClick = { if (!handleBack()) dismissAll() },
                                modifier = Modifier.align(if (home) Alignment.CenterEnd else Alignment.CenterStart)
                                    .padding(vertical = 2.dp).background(scheme.surfaceVariant.copy(alpha = .8f), CircleShape)
                            ) {
                                Icon(if (home) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                                    if (!home) "Назад" else if (isSearchActive) "Закрыть поиск" else "Закрыть настройки",
                                    tint = scheme.onSurface)
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            Column(Modifier.fillMaxSize().verticalScroll(scroll)
                                .padding(horizontal = SettingsTokens.inset).padding(bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(page.title, Modifier.semantics { heading() }.graphicsLayer {
                                    alpha = 1f - collapse
                                    scaleX = 1f - .15f * collapse
                                    scaleY = scaleX
                                }, fontSize = SettingsTokens.title, lineHeight = 40.sp,
                                    fontWeight = FontWeight.Bold, color = scheme.onSurface)
                                when (page) {
                                    SettingsPage.MAIN -> {
                                        BasicTextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it; isSearchActive = true },
                                            singleLine = true,
                                            textStyle = TextStyle(color = scheme.onSurface, fontSize = 17.sp),
                                            cursorBrush = SolidColor(scheme.primary),
                                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                                .background(scheme.surfaceVariant.copy(alpha = .85f))
                                                .onFocusChanged { if (it.isFocused) isSearchActive = true }
                                                .semantics { contentDescription = "Поиск по настройкам" }
                                        ) { input ->
                                            Row(Modifier.heightIn(min = 48.dp).padding(start = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Filled.Search, null, tint = scheme.onSurfaceVariant)
                                                Box(Modifier.weight(1f).padding(8.dp)) {
                                                    if (searchQuery.isEmpty()) Text("Поиск", color = scheme.onSurfaceVariant, fontSize = 17.sp)
                                                    input()
                                                }
                                                if (searchQuery.isNotEmpty()) IconButton(onClick = { searchQuery = "" }) {
                                                    Icon(Icons.Filled.Close, "Очистить", tint = scheme.onSurfaceVariant)
                                                }
                                            }
                                        }
                                        if (searching) SettingsSearchResults(searchQuery, ::navigateTo)
                                        else SettingsMainHub(state, ::navigateTo)
                                    }
                                    SettingsPage.APPEARANCE -> SettingsAppearancePage(state, actions)
                                    SettingsPage.PLAYBACK -> SettingsPlaybackPage(state, actions)
                                    SettingsPage.DSP -> SettingsDspPage(actions)
                                    SettingsPage.STORAGE -> SettingsStoragePage(state, actions)
                                    SettingsPage.ACCOUNT -> SettingsAccountPage(state, actions, uriHandler)
                                    SettingsPage.DEBUG -> SettingsDebugPage(state, actions)
                                    SettingsPage.ABOUT -> SettingsAboutPage(state, actions, ::dismissAll)
                                }
                            }
                            PlatformScrollbar(state = scroll, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsMainHub(state: SettingsState, onNavigate: (SettingsPage) -> Unit) {
    @Composable
    fun link(page: SettingsPage, detail: String? = null) {
        SettingsNavRow(page.title, detail, iconForSettingsPage(page)) { onNavigate(page) }
    }
    SettingsSection("Персонализация")
    SettingsGroup { link(SettingsPage.APPEARANCE) }
    SettingsSection("Музыка")
    SettingsGroup {
        link(SettingsPage.PLAYBACK)
        SettingsDivider()
        link(SettingsPage.DSP)
        SettingsDivider()
        link(SettingsPage.STORAGE)
    }
    SettingsSection("Подключение")
    SettingsGroup { link(SettingsPage.ACCOUNT) }
    SettingsSection("Приложение")
    SettingsGroup {
        link(SettingsPage.DEBUG, if (state.isUiWatchdogActive) "Watchdog включён" else null)
        SettingsDivider()
        link(SettingsPage.ABOUT, state.availableUpdate?.let { "Доступна версия ${it.version}" } ?: state.appVersion)
    }
}

@Composable
private fun SettingsDspPage(actions: SettingsActions) {
    SettingsSection("Обработка звука")
    SettingsGroup {
        SettingsNavRow("Эквалайзер", "10 полос", Icons.Filled.Tune) { actions.onOpenEqualizer?.invoke(0) }
        SettingsDivider()
        SettingsNavRow("Срезы частот", "Фильтры HPF и LPF", Icons.Filled.GraphicEq) { actions.onOpenEqualizer?.invoke(1) }
        SettingsDivider()
        SettingsNavRow("ViPER DSP", "Бас и лимитер", Icons.Filled.Waves) { actions.onOpenEqualizer?.invoke(2) }
    }
}

@Composable
private fun SettingsSearchResults(
    query: String,
    onNavigate: (SettingsPage) -> Unit
) {
    val results = remember(query) { filterSettingsSearchEntries(query) }

    SettingsSection(if (results.isEmpty()) "Результаты поиска" else "Найдено: ${results.size}")

    if (results.isEmpty()) {
        SettingsMatteCard(contentPadding = PaddingValues(16.dp)) {
            Text(
                text = "Ничего не найдено",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Попробуйте: «кроссфейд», «тема», «акцент», «качество», «токен», «логи» или «версия».",
                style = MaterialTheme.typography.bodySmall,
                color = SettingsMatteSubtitleColor
            )
        }
        return
    }

    SettingsGroup {
        results.forEachIndexed { index, entry ->
            if (index > 0) SettingsDivider()
            SettingsNavRow(
                title = entry.title,
                subtitle = if (entry.page == SettingsPage.DSP) null else entry.page.title,
                icon = iconForSettingsPage(entry.page),
                onClick = { onNavigate(entry.page) }
            )
        }
    }
}

private fun iconForSettingsPage(page: SettingsPage): ImageVector = when (page) {
    SettingsPage.MAIN -> Icons.Filled.Settings
    SettingsPage.APPEARANCE -> Icons.Filled.Palette
    SettingsPage.PLAYBACK -> Icons.Filled.PlayArrow
    SettingsPage.DSP -> Icons.Filled.GraphicEq
    SettingsPage.STORAGE -> Icons.Filled.FolderOpen
    SettingsPage.ACCOUNT -> Icons.Filled.Person
    SettingsPage.DEBUG -> Icons.Filled.Description
    SettingsPage.ABOUT -> Icons.Filled.Info
}


@Composable
private fun SettingsAppearancePage(
    state: SettingsState,
    actions: SettingsActions
) {
    val isDejaVuStyle = state.appDesignStyle == AppDesignStyle.DEJA_VU ||
        LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU

    if (!isDejaVuStyle) {
        SettingsSection("Тема")
        SettingsGroup {
            SettingsChoice("Светлая", state.appTheme == "Light") { actions.onSaveTheme("Light") }
            SettingsDivider()
            SettingsChoice("Тёмная", state.appTheme != "Light") { actions.onSaveTheme("Dark") }
        }
    }
    SettingsSection("Стиль оформления")
    SettingsGroup {
        AppDesignStyle.entries.forEachIndexed { index, style ->
            if (index > 0) SettingsDivider()
            SettingsChoice(style.title, state.appDesignStyle == style,
                if (style.isAvailable) style.description else "Скоро", style.isAvailable) {
                actions.onSaveDesignStyle(style)
            }
        }
    }
    if (!isDejaVuStyle) {
        SettingsSection("Плеер")

        SettingsGroup {
            PlayerBackgroundStyle.entries.forEachIndexed { index, style ->
                if (index > 0) SettingsDivider()
                PlayerStyleChoice(
                    style = style,
                    selected = state.playerBackgroundStyle == style,
                    showSnow = state.playerSnow && style == PlayerBackgroundStyle.SILK,
                    frameRate = LocalInkLimits.current.frameRate(state.inkFrameRate),
                    quality = state.inkQuality
                ) {
                    actions.onSavePlayerBackgroundStyle(style)
                }
            }
        }
        if (state.playerBackgroundStyle == PlayerBackgroundStyle.SILK) {
            SettingsToggleCardRow(
                title = "Снег на фоне",
                subtitle = "Анимация за обложкой плеера",
                checked = state.playerSnow,
                onCheckedChange = actions.onSavePlayerSnow
            )
        }
        SettingsSection("Частота кадров")
        SettingsGroup {
            InkFrameRate.entries.forEachIndexed { index, rate ->
                val label = rate.fps?.let { "$it FPS" } ?: "Частота экрана"
                if (index > 0) SettingsDivider()
                SettingsChoice(label, state.inkFrameRate == rate) {
                    actions.onSaveInkFrameRate(rate)
                }
            }
        }
        SettingsSection("Качество фона")
        SettingsGroup {
            InkQuality.entries.forEachIndexed { index, quality ->
                if (index > 0) SettingsDivider()
                SettingsChoice(quality.title, state.inkQuality == quality) {
                    actions.onSaveInkQuality(quality)
                }
            }
        }
        SettingsSection("Цветовой акцент")
        SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
            val selectedAccent = AppAccentColor.fromKey(state.accentColor)

            MulticolorChoice(selectedAccent.isMulticolor) {
                actions.onSaveAccentColor(AppAccentColor.MULTICOLOR.key)
            }
            Spacer(modifier = Modifier.height(10.dp))
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val columns = (maxWidth / (78.dp * LocalDensity.current.fontScale)).toInt().coerceIn(2, 5)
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
                                                color = if (isSelected) accent.previewColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f),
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
                                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else SettingsMatteSubtitleColor,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                            repeat(columns - rowItems.size) { Spacer(modifier = Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }

    SettingsSection("Вид интерфейса")
    SettingsGroup {
        SettingsChoice("Мобильный", state.uiMode != "desktop") { actions.onSaveUiMode("mobile") }
        SettingsDivider()
        SettingsChoice("ПК", state.uiMode == "desktop") { actions.onSaveUiMode("desktop") }
    }
}


@Composable
private fun SettingsPlaybackPage(
    state: SettingsState,
    actions: SettingsActions
) {
    SettingsSection("Поведение и маркировка")
    SettingsGroup {
        SettingsToggleCardRow(
            title = "Метки ИИ-музыки",
            subtitle = "Отмечать ИИ-треки и исполнителей",
            icon = Icons.Filled.AutoAwesome,
            checked = state.showAiLabels,
            onCheckedChange = actions.onSaveShowAiLabels
        )
        SettingsDivider()
        SettingsToggleCardRow(
            title = "Пропускать ИИ-треки в Моей волне",
            subtitle = "По данным Slopless",
            icon = Icons.Filled.SkipNext,
            checked = state.skipAiTracksInWave,
            onCheckedChange = actions.onSaveSkipAiTracksInWave
        )
    }

    SettingsSection("Подмена и обход ограничений")
    SettingsGroup {
        SettingsToggleCardRow(
            title = "Разблокировка треков и обложек (FckCensor)",
            subtitle = "Метаданные, скрытые релизы и аудио из FckCensor",
            icon = Icons.Filled.MusicNote,
            checked = state.enableCensorBypass,
            onCheckedChange = actions.onSaveEnableCensorBypass
        )
        SettingsDivider()
        SettingsToggleCardRow(
            title = "Приоритет своих папок и плейлистов",
            subtitle = "Играть локальную копию, если она есть",
            icon = Icons.Filled.FolderOpen,
            checked = state.prioritizeCustomLocalSources,
            onCheckedChange = actions.onSavePrioritizeCustomLocalSources
        )
        SettingsDivider()
        SettingsToggleCardRow(
            title = "Нечёткое сопоставление треков",
            subtitle = "Игнорировать ё/е, пометки в скобках и маски со *",
            icon = Icons.Filled.Tune,
            checked = state.fuzzyLocalMatching,
            onCheckedChange = actions.onSaveFuzzyLocalMatching
        )
        SettingsDivider()
        SettingsToggleCardRow(
            title = "Индикаторы источников и подмен",
            subtitle = "ЛОК, FCK и ЯНД в списках и плеере",
            icon = Icons.Filled.AutoFixHigh,
            checked = state.showSourceBadges,
            badge = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TrackSourceBadge(
                        status = io.github.audiz.censor.TrackSourceStatus(
                            kind = io.github.audiz.censor.TrackSubstitutionKind.LOCAL_CUSTOM_FOLDER,
                            badgeLabel = "ЛОК"
                        ),
                        compact = true
                    )
                    TrackSourceBadge(
                        status = io.github.audiz.censor.TrackSourceStatus(
                            kind = io.github.audiz.censor.TrackSubstitutionKind.FCK_CENSOR_AUDIO,
                            badgeLabel = "FCK"
                        ),
                        compact = true
                    )
                }
            },
            onCheckedChange = actions.onSaveShowSourceBadges
        )
    }

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "База подмен FckCensor",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = state.censorBypassStatus.ifBlank { "Готово к синхронизации" },
                    style = MaterialTheme.typography.bodySmall,
                    color = SettingsMatteSubtitleColor
                )
            }
            GlassIconAction(
                icon = Icons.Filled.Refresh,
                contentDescription = "Обновить базу FckCensor",
                size = 36.dp,
                tint = if (state.isCensorBypassRefreshing) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f) else MaterialTheme.colorScheme.primary,
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.34f),
                onClick = {
                    if (!state.isCensorBypassRefreshing) {
                        actions.onRefreshCensorBypass()
                    }
                }
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        androidx.compose.material3.HorizontalDivider()
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Дисклеймер: разблокировка метаданных, обложек, текстов и аудиопотоков основана на открытой базе FkCensorData (github.com/fcensor-data/FkCensorData, включает оригинальную FckCensorData от @Hazzz895) и проекте F_ckCensor (@S4YN3X). Потоки предоставляются «как есть», без передачи вашего токена Яндекса; при совпадении трека в «Моих папках и плейлистах» приоритет отдаётся вашим локальным файлам.",
            style = MaterialTheme.typography.bodySmall,
            color = SettingsMatteSubtitleColor.copy(alpha = 0.85f)
        )
    }

    SettingsSection("Переходы между треками")
    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Плавный переход между треками",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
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
                "Мгновенный стык: переход к следующему треку без плавного наложения."
            } else {
                "Радио-сведение: плавное наложение следующего трека за ${state.crossfadeSeconds} сек до конца."
            },
            style = MaterialTheme.typography.bodySmall,
            color = SettingsMatteSubtitleColor
        )
        Spacer(modifier = Modifier.height(6.dp))
        androidx.compose.material3.Slider(
            value = state.crossfadeSeconds.toFloat(),
            onValueChange = { actions.onSaveCrossfade(it.roundToInt()) },
            valueRange = 0f..12f,
            steps = 11
        )
    }

    SettingsToggleCardRow(
        title = "Пропускать тишину в начале и конце трека",
        subtitle = "Сокращает паузы между треками",
        icon = Icons.Filled.GraphicEq,
        checked = state.skipTrackSilence,
        onCheckedChange = actions.onSaveSkipTrackSilence
    )

}

@Composable
private fun SettingsStoragePage(
    state: SettingsState,
    actions: SettingsActions
) {
    SettingsSection("Автозагрузка")
    SettingsToggleCardRow(
        title = "Сохранение лайков",
        subtitle = "Автоматически скачивать треки при добавлении в «Мне нравится»",
        icon = Icons.Filled.Favorite,
        checked = state.isRecordToDiskActive,
        onCheckedChange = actions.onToggleRecordToDisk
    )

    SettingsSection("Качество скачивания")
    SettingsGroup {
        downloadQualityOptions.forEachIndexed { index, option ->
            if (index > 0) SettingsDivider()
            SettingsChoice(option.title, state.selectedQuality == option.id, option.description) {
                actions.onSaveQuality(option.id)
            }
        }
    }

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = "Папка загрузки",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))

        var pathInput by remember(state.musicStoragePath) {
            mutableStateOf(state.musicStoragePath)
        }
        var pathSaved by remember { mutableStateOf(false) }

        SettingsInput(
            modifier = Modifier.fillMaxWidth(),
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
                        containerColor = SettingsMatteButtonBg,
                        borderColor = SettingsMatteBorder,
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
                    containerColor = SettingsMatteButtonBg,
                    borderColor = SettingsMatteBorder,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Обзор...")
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
                Text("Сохранить путь")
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
    }

    SettingsSection("Хранилище и кеш")

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = "Управление хранилищем и кешем",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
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
                containerColor = SettingsMatteButtonBg,
                borderColor = SettingsMatteBorder,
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
                    GlassSecondaryButton(
                        onClick = { showDeleteAllConfirmation = false },
                        containerColor = SettingsMatteButtonBg,
                        borderColor = SettingsMatteBorder
                    ) {
                        Text("Отмена")
                    }
                }
            )
        }
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAccountPage(
    state: SettingsState,
    actions: SettingsActions,
    uriHandler: UriHandler
) {
    SettingsSection("Авторизация Яндекс Музыки")

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = "Авторизация в Яндекс Музыке (OAuth)",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "1. Нажмите кнопку, чтобы открыть страницу авторизации в Яндекс в браузере.\n2. После подтверждения доступа скопируйте ссылку из адресной строки (или access_token) и вставьте ниже:",
            style = MaterialTheme.typography.bodySmall,
            color = SettingsMatteSubtitleColor
        )
        Spacer(modifier = Modifier.height(8.dp))

        var tokenInput by remember(state.currentAccessToken) {
            mutableStateOf(state.currentAccessToken)
        }
        var openAuthError by remember { mutableStateOf(false) }

        GlassPrimaryButton(
            onClick = {
                try {
                    uriHandler.openUri(YandexCookieService.OAUTH_AUTH_URL)
                    openAuthError = false
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    openAuthError = true
                }
            },
            cornerRadius = 12.dp,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
        ) {
            Text("🌐 1. Получить токен в браузере")
        }

        if (openAuthError) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Не удалось открыть браузер. Попробуйте ещё раз.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        SettingsInput(
            modifier = Modifier.fillMaxWidth(),
            value = tokenInput,
            onValueChange = {
                tokenInput = it
                actions.onClearAuthStatus()
            },
            label = "Токен или ссылка",
            placeholder = "https://music.yandex.ru/#access_token=…",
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
                containerColor = SettingsMatteButtonBg,
                borderColor = SettingsMatteBorder,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("💾 2. Сохранить токен")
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

        if (state.currentAccessToken.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            val badgeColor = when (state.hasPlusSubscription) {
                true -> Color(0xFF4CAF50)
                false -> Color(0xFFFFA000)
                null -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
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

            SettingsMatteCard(
                cornerRadius = 12.dp,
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
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                        )
                    }
                    GlassIconAction(
                        icon = Icons.Filled.Refresh,
                        contentDescription = "Обновить статус подписки",
                        size = 32.dp,
                        tint = badgeColor,
                        onClick = { actions.onRefreshPlusSubscription() }
                    )
                }
            }
        }
    }

    SettingsSection("Синхронизация Волны")

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = "🌊 Ynison WebSocket (Моя Волна)",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Служба реального времени для синхронизации очереди и управления устройствами.",
            style = MaterialTheme.typography.bodySmall,
            color = SettingsMatteSubtitleColor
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
                containerColor = SettingsMatteButtonBg,
                borderColor = SettingsMatteBorder,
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
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        if (!state.ynisonError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            val err = MaterialTheme.colorScheme.error
            SettingsMatteCard(
                cornerRadius = 12.dp,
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
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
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
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
            )
        }
    }
}


@Composable
private fun SettingsDebugPage(
    state: SettingsState,
    actions: SettingsActions
) {
    SettingsSection("Диагностика и журналы")

    SettingsGroup {
        SettingsNavRow(
            title = "Открыть журнал логов",
            subtitle = "Просмотр и копирование событий",
            icon = Icons.Filled.Description,
            onClick = { actions.onOpenLogs?.invoke() }
        )
        SettingsDivider()
        SettingsToggleCardRow(
            title = "Детектор лагов UI (Watchdog)",
            subtitle = "Записывать зависания дольше 100 мс",
            icon = Icons.Filled.Tune,
            checked = state.isUiWatchdogActive,
            onCheckedChange = actions.onToggleUiWatchdog
        )
    }
}


@Composable
private fun SettingsAboutPage(
    state: SettingsState,
    actions: SettingsActions,
    onDismiss: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val clipboardManager = LocalClipboardManager.current
    var openUrlError by remember { mutableStateOf<String?>(null) }
    var copiedUrl by remember { mutableStateOf<String?>(null) }

    fun openUrl(url: String, isProjectStar: Boolean = false) {
        try {
            uriHandler.openUri(url)
            openUrlError = null
            if (isProjectStar) {
                actions.onProjectOpened()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            openUrlError = "Не удалось открыть ссылку в браузере."
        }
    }

    fun copyUrl(url: String) {
        clipboardManager.setText(AnnotatedString(url))
        copiedUrl = url
    }

    // Hero-заголовок с иконкой и названием (как на 3-м скриншоте Morphe)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        OmniBrandIconBadge(size = 56.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "YamSync Omni",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Аудиоплеер и загрузчик",
                style = MaterialTheme.typography.bodySmall,
                color = SettingsMatteSubtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    // Карточка текущей версии (как в Morphe)
    SettingsMatteCard(contentPadding = PaddingValues(16.dp)) {
        Text(
            text = "Версия",
            style = MaterialTheme.typography.labelMedium,
            color = SettingsMatteSubtitleColor
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = state.appVersion,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
                DejaVuColors.LcdGreenBright
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
        Spacer(modifier = Modifier.height(12.dp))
        androidx.compose.material3.HorizontalDivider()
        Spacer(modifier = Modifier.height(10.dp))

        val update = state.availableUpdate
        if (update != null) {
            val installUpdate = io.github.audiz.update.rememberUpdateAction(update)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = installUpdate)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.SystemUpdateAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Обновить до ${update.version}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else {
            Text(
                text = "В актуальном состоянии",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }

    if (openUrlError != null) {
        Text(
            text = openUrlError!!,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }

    // Официальные ссылки (верхняя широкая CTA + 2-колоночная сетка)
    SettingsSection("Ссылки проекта")

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Широкая верхняя строка: Поставить звезду + копирование ссылки
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SettingsNavRow(
                title = "Поставить звезду на GitHub",
                icon = Icons.Filled.StarBorder,
                iconTint = Color(0xFFFF922B),
                onClick = { openUrl(SettingsAboutUrls.OMNI_GITHUB, isProjectStar = true) },
                trailingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                modifier = Modifier.weight(1f)
            )
            val isOmniCopied = copiedUrl == SettingsAboutUrls.OMNI_GITHUB
            GlassIconAction(
                icon = if (isOmniCopied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                contentDescription = "Скопировать ссылку на GitHub",
                size = 46.dp,
                tint = if (isOmniCopied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
                containerColor = SettingsMatteButtonBg,
                borderColor = SettingsMatteBorder,
                onClick = { copyUrl(SettingsAboutUrls.OMNI_GITHUB) }
            )
        }

        SettingsGroup {
            SETTINGS_ABOUT_LINKS.forEachIndexed { index, link ->
                if (index > 0) SettingsDivider()
                SettingsNavRow(link.title, link.subtitle, aboutLinkIcon(link.id)) {
                    openUrl(link.url, isProjectStar = link.id == "github_omni")
                }
            }
        }
    }

    // Блок про оригинальный YamSync и благодарности
    SettingsSection("Происхождение и благодарности")

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = "YamSync Omni является самостоятельным форком оригинального проекта YamSync (автор — @audiz). Последняя синхронизация с upstream выполнена на версии ${SettingsAboutUrls.UPSTREAM_SYNC_VERSION}.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.84f)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassSecondaryButton(
                onClick = { openUrl(SettingsAboutUrls.ORIGINAL_YAMSYNC) },
                cornerRadius = 12.dp,
                containerColor = SettingsMatteButtonBg,
                borderColor = SettingsMatteBorder,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                modifier = Modifier.weight(1f).heightIn(min = 40.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Оригинальный YamSync (@audiz)",
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                )
            }
            val isUpstreamCopied = copiedUrl == SettingsAboutUrls.ORIGINAL_YAMSYNC
            GlassIconAction(
                icon = if (isUpstreamCopied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                contentDescription = "Скопировать ссылку на оригинальный YamSync",
                size = 40.dp,
                tint = if (isUpstreamCopied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
                containerColor = SettingsMatteButtonBg,
                borderColor = SettingsMatteBorder,
                onClick = { copyUrl(SettingsAboutUrls.ORIGINAL_YAMSYNC) }
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Отдельная благодарность проектам FkCensorData / F_ckCensor (@S4YN3X) и FckCensor (@Hazzz895 — оригинальная база и потоки обхода цензуры), Slopless (база ИИ-треков) и RootlessViPER4Android (алгоритмы ViPER DSP).",
            style = MaterialTheme.typography.bodySmall,
            color = SettingsMatteSubtitleColor
        )
    }

    // Нижняя кнопка закрытия (как в Morphe)
    GlassSecondaryButton(
        onClick = onDismiss,
        cornerRadius = 18.dp,
        containerColor = SettingsMatteButtonBg,
        borderColor = SettingsMatteBorder,
        contentPadding = PaddingValues(vertical = 12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Закрыть",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun aboutLinkIcon(id: String): ImageVector = when (id) {
    "github_omni" -> Icons.Filled.Code
    "releases" -> Icons.Filled.Download
    "original_yamsync" -> Icons.Filled.History
    "slopless" -> Icons.Filled.AutoAwesome
    "fkcensor_data" -> Icons.Filled.AutoFixHigh
    "fckcensor" -> Icons.Filled.AutoFixHigh
    "fckcensor_legacy" -> Icons.Filled.History
    "viper_dsp" -> Icons.Filled.Waves
    "license" -> Icons.Filled.Description
    else -> Icons.AutoMirrored.Filled.OpenInNew
}


@Composable
internal fun SettingsMatteCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = SettingsMatteCardBg,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
private fun OmniBrandIconBadge(size: Dp) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        WinampLcdBox(
            modifier = Modifier.size(size),
            showDotGrid = false
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = null,
                    tint = DejaVuColors.LcdGreenBright,
                    modifier = Modifier.size(size * 0.56f)
                )
            }
        }
        return
    }

    val corner = (size.value * 0.28f).dp
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = 0.88f),
                        Color(0xFF7C3AED).copy(alpha = 0.88f)
                    )
                )
            )
            .border(0.75.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f), RoundedCornerShape(corner)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(size * 0.54f)
        )
    }
}


internal data class DownloadQualityOption(val id: String, val title: String, val description: String? = null)

internal val downloadQualityOptions = listOf(
    DownloadQualityOption("1", "Экономное", "Меньше трафика и места на диске"),
    DownloadQualityOption("3", "Сбалансированное"),
    DownloadQualityOption("2", "Максимальное", "FLAC / HQ")
)
