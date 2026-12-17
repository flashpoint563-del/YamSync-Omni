package io.github.audiz.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.YandexCookieService
import io.github.audiz.core.BuildInfo
import io.github.audiz.isPlatformPickerSupported
import io.github.audiz.launchDirectoryPicker
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.WinampLcdBox
import io.github.audiz.ui.dejavu.WinampLedDot
import io.github.audiz.ui.dejavu.winampOutsetBevel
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

private val SettingsMatteCardBg = Color.White.copy(alpha = 0.085f)
private val SettingsMatteCardPressedBg = Color.White.copy(alpha = 0.145f)
private val SettingsMatteButtonBg = Color.White.copy(alpha = 0.11f)
private val SettingsMatteBorder = Color.White.copy(alpha = 0.16f)
private val SettingsMatteSubtitleColor = Color.White.copy(alpha = 0.76f)
private val SettingsMatteIconMutedColor = Color.White.copy(alpha = 0.76f)

private fun settingsMatteSelectedBg(accent: Color): Color =
    accent.copy(alpha = 0.24f)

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
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val uriHandler = LocalUriHandler.current

    var currentPage by remember { mutableStateOf(SettingsPage.MAIN) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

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
        if (page != SettingsPage.MAIN) {
            isSearchActive = false
            searchQuery = ""
        }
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
    val rootPage = currentPage == SettingsPage.MAIN && !isSearchActive

    PredictiveBackHandler(
        enabled = visible,
        onProgressChange = { event ->
            if (!committing && event.inProgress) {
                settling?.cancel()
                gestureStarted = true
                edgeSign = if (event.isFromLeftEdge) 1f else -1f
                progress = event.progress / 3f
            } else if (!committing && event.progress == 0f && progress > 0f) {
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
                        animate(progress, 1f, animationSpec = tween(180)) { value, _ ->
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

    val mainScrollState = rememberScrollState()
    val mainListState = rememberLazyListState()

    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = FluidMotion.fadeIn,
        exit = FluidMotion.fadeOut,
        modifier = modifier.fillMaxSize()
    ) {
        var dragOffsetY by remember { mutableStateOf(0f) }
        val animatedOffsetY by animateFloatAsState(targetValue = dragOffsetY)

        LaunchedEffect(visible) {
            if (visible) {
                progress = 0f
                committing = false
            } else {
                dragOffsetY = 0f
                currentPage = SettingsPage.MAIN
                isSearchActive = false
                searchQuery = ""
            }
        }

        val isDarkTheme = isAppThemeDark()
        val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f * (if (rootPage) 1f - progress else 1f)))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { dismissAll() },
            contentAlignment = Alignment.Center
        ) {
            val isCompact = maxWidth < 450.dp
            val horizontalCardPadding = if (isCompact) 8.dp else 16.dp
            val horizontalContentPadding = if (isCompact) 12.dp else 16.dp
            val endContentPadding = if (isCompact) 10.dp else 14.dp
            val cardModifier = Modifier
                .contentColumn(LiquidGlassTokens.DialogMaxWidth)
                .fillMaxHeight()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = horizontalCardPadding)
                .padding(top = 8.dp, bottom = 8.dp)
                .offset { IntOffset(0, animatedOffsetY.toInt()) }
                .graphicsLayer {
                    if (rootPage) {
                        translationX = size.width * edgeSign * progress
                        scaleX = 1f - 0.02f * progress
                        scaleY = scaleX
                    }
                }
                .animateEnterExit(
                    enter = FluidMotion.dialogEnter,
                    exit = FluidMotion.dialogExit
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { /* Предотвращаем закрытие при клике по самой карточке */ }

            val settingsBody: @Composable () -> Unit = {
                val headerBackdrop = remember { HeaderBackdropState() }
                CompositionLocalProvider(LocalHeaderBackdrop provides headerBackdrop) {
                    val headerDragModifier = Modifier.pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onVerticalDrag = { change, dragAmount ->
                                if (dragAmount > 0 || dragOffsetY > 0) {
                                    dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                    change.consume()
                                }
                            },
                            onDragEnd = {
                                if (dragOffsetY > 100f) {
                                    dismissAll()
                                }
                                dragOffsetY = 0f
                            },
                            onDragCancel = {
                                dragOffsetY = 0f
                            }
                        )
                    }
                    FloatingBarsLayout(
                        modifier = Modifier.fillMaxSize(),
                        topBar = {
                            GlassFloatingDialogHeader(
                                title = currentPage.title,
                                icon = if (currentPage == SettingsPage.MAIN) Icons.Filled.Settings else null,
                                showDragHandle = true,
                                contentPadding = if (isDejaVu) {
                                    PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp)
                                } else {
                                    PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp)
                                },
                                modifier = headerDragModifier,
                                leadingContent = if (currentPage != SettingsPage.MAIN) {
                                    {
                                        GlassIconAction(
                                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Назад в настройки",
                                            size = 34.dp,
                                            containerColor = SettingsMatteButtonBg,
                                            borderColor = SettingsMatteBorder,
                                            onClick = { navigateTo(SettingsPage.MAIN) }
                                        )
                                    }
                                } else null,
                                trailingContent = {
                                    if (currentPage == SettingsPage.MAIN) {
                                        GlassIconAction(
                                            icon = if (isSearchActive) Icons.Filled.Close else Icons.Filled.Search,
                                            contentDescription = if (isSearchActive) "Закрыть поиск" else "Поиск по настройкам",
                                            size = 32.dp,
                                            tint = if (isSearchActive) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.92f),
                                            containerColor = if (isSearchActive) {
                                                settingsMatteSelectedBg(MaterialTheme.colorScheme.primary)
                                            } else {
                                                SettingsMatteButtonBg
                                            },
                                            borderColor = if (isSearchActive) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                            } else {
                                                SettingsMatteBorder
                                            },
                                            onClick = {
                                                if (isSearchActive) {
                                                    isSearchActive = false
                                                    searchQuery = ""
                                                    focusManager.clearFocus()
                                                    keyboardController?.hide()
                                                } else {
                                                    isSearchActive = true
                                                }
                                            }
                                        )
                                    }
                                },
                                onDismiss = { dismissAll() },
                                extraContent = {
                                    ListRowFold(visible = isSearchActive && currentPage == SettingsPage.MAIN) {
                                        Column(Modifier.graphicsLayer { alpha = 1f - progress }) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            GlassTextField(
                                                value = searchQuery,
                                                onValueChange = { searchQuery = it },
                                                placeholder = "Поиск: кроссфейд, тема, папка, версия...",
                                                singleLine = true,
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Filled.Search,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                },
                                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                                    {
                                                        GlassIconAction(
                                                            icon = Icons.Filled.Close,
                                                            contentDescription = "Очистить запрос",
                                                            size = 26.dp,
                                                            containerColor = SettingsMatteButtonBg,
                                                            borderColor = SettingsMatteBorder,
                                                            onClick = { searchQuery = "" }
                                                        )
                                                    }
                                                } else null
                                            )
                                        }
                                    }
                                }
                            )
                        }
                    ) { topHeight, _ ->
                        val movingPage = currentPage != SettingsPage.MAIN || (isSearchActive && searchQuery.isNotBlank())
                        if (movingPage && progress > 0f) {
                            LazyColumn(
                                state = mainListState,
                                modifier = Modifier.fillMaxSize().drawWithContent {
                                    val exposed = size.width * progress
                                    val left = if (edgeSign > 0f) 0f else size.width - exposed
                                    clipRect(left = left, right = left + exposed) { this@drawWithContent.drawContent() }
                                },
                                userScrollEnabled = false,
                                contentPadding = PaddingValues(
                                    start = horizontalContentPadding, end = endContentPadding,
                                    top = topHeight + 8.dp, bottom = 20.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                settingsMainHub(state, actions, isDejaVu) {}
                            }
                        }
                        AnimatedContent(
                            targetState = currentPage,
                            transitionSpec = {
                                if (isDejaVu || skipPageTransition) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    val forward = targetState != SettingsPage.MAIN
                                    sharedAxisZEnter(forward = forward) togetherWith sharedAxisZExit(forward = forward)
                                }
                            },
                            label = "settingsPageTransition",
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                if (movingPage) translationX = size.width * edgeSign * progress
                            }
                        ) { page ->
                            if (page == SettingsPage.MAIN && (!isSearchActive || searchQuery.isBlank())) {
                                val isDejaVuStyle = state.appDesignStyle == AppDesignStyle.DEJA_VU ||
                                    LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
                                Box(modifier = Modifier.fillMaxSize()) {
                                    if (page == currentPage) TrackHeaderBackdrop(mainListState)
                                    LazyColumn(
                                        state = mainListState,
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(
                                            start = horizontalContentPadding,
                                            end = endContentPadding,
                                            top = topHeight + 8.dp,
                                            bottom = 20.dp
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        settingsMainHub(state, actions, isDejaVuStyle) { navigateTo(it) }
                                    }
                                    PlatformScrollbar(
                                        state = mainListState,
                                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                                            .padding(top = topHeight + 4.dp, bottom = 4.dp)
                                    )
                                }
                                return@AnimatedContent
                            }

                            val pageScrollState = if (page == SettingsPage.MAIN) {
                                mainScrollState
                            } else {
                                rememberScrollState()
                            }

                            Box(modifier = Modifier.fillMaxSize()) {
                                if (page == currentPage) {
                                    TrackHeaderBackdrop(pageScrollState)
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(pageScrollState)
                                        .padding(
                                            start = horizontalContentPadding,
                                            end = endContentPadding,
                                            top = topHeight + 8.dp,
                                            bottom = 20.dp
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    when (page) {
                                        SettingsPage.MAIN -> SettingsSearchResults(
                                            query = searchQuery,
                                            onNavigate = { targetPage -> navigateTo(targetPage) }
                                        )
                                        SettingsPage.APPEARANCE -> SettingsAppearancePage(
                                            state = state,
                                            actions = actions
                                        )
                                        SettingsPage.PLAYBACK -> SettingsPlaybackPage(
                                            state = state,
                                            actions = actions
                                        )
                                        SettingsPage.STORAGE -> SettingsStoragePage(
                                            state = state,
                                            actions = actions
                                        )
                                        SettingsPage.ACCOUNT -> SettingsAccountPage(
                                            state = state,
                                            actions = actions,
                                            uriHandler = uriHandler
                                        )
                                        SettingsPage.DEBUG -> SettingsDebugPage(
                                            state = state,
                                            actions = actions
                                        )
                                        SettingsPage.ABOUT -> SettingsAboutPage(
                                            state = state,
                                            actions = actions,
                                            onDismiss = { dismissAll() }
                                        )
                                    }
                                }

                                PlatformScrollbar(
                                    state = pageScrollState,
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .fillMaxHeight()
                                        .padding(top = topHeight + 4.dp, bottom = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            AppDialogSurface(
                modifier = cardModifier,
                isDarkTheme = isDarkTheme,
                animateEntrance = false
            ) {
                settingsBody()
            }
        }
    }
}

// ============================================================================
// ГЛАВНЫЙ ХАБ НАСТРОЕК (В СТИЛЕ MORPHE)
// ============================================================================

private fun LazyListScope.settingsMainHub(
    state: SettingsState,
    actions: SettingsActions,
    isDejaVuStyle: Boolean,
    onNavigate: (SettingsPage) -> Unit
) {
    val selectedAccent = AppAccentColor.fromKey(state.accentColor)
    val themeSummary = if (isDejaVuStyle) {
        "Ретро Winamp 2.x"
    } else {
        val themeText = if (state.appTheme == "Light") "Светлая" else "Тёмная"
        "$themeText • ${selectedAccent.title}"
    }
    val crossfadeSummary = if (state.crossfadeSeconds == 0) {
        "Стык (0 сек)"
    } else {
        "Кроссфейд ${state.crossfadeSeconds} сек"
    }
    val playbackSummary = buildString {
        append(crossfadeSummary)
        if (state.skipTrackSilence) append(" • Пропуск тишины")
        append(" • 10 полос EQ и срезы")
    }
    val qualitySummary = when (state.selectedQuality) {
        "2" -> "High (FLAC / HQ)"
        "3" -> "Сбалансированное"
        else -> "Low"
    }
    val pathSummary = state.musicStoragePath.ifBlank { "Папка по умолчанию" }
    val accountSummary = when {
        state.currentAccessToken.isBlank() -> "Токен не задан • Гостевой режим"
        state.hasPlusSubscription == true -> "Яндекс Плюс активен • Ynison"
        state.hasPlusSubscription == false -> "Базовый аккаунт • Ynison"
        else -> "Авторизован • Проверка Плюс..."
    }

    // 1. Общие / Внешний вид
    item(key = "settings-header-0") {
        GlassSectionHeader(
            title = "Общие",
            icon = Icons.Filled.Palette
        )
    }
    item(key = "settings-section-0") {
        Column(verticalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)) {
            SettingsNavRow(
                title = "Внешний вид",
                subtitle = "${state.appDesignStyle.title} • $themeSummary",
                icon = Icons.Filled.Palette,
                shape = ConnectedShapes.Card.single,
                onClick = { onNavigate(SettingsPage.APPEARANCE) }
            )
        }
    }

    // 2. Воспроизведение и звук (гибрид быстрых переключателей и подраздела DSP)
    item(key = "settings-header-1") {
        GlassSectionHeader(
            title = "Воспроизведение и звук",
            icon = Icons.Filled.PlayArrow
        )
    }
    item(key = "settings-section-1") {
        Column(verticalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)) {
            SettingsToggleCardRow(
                title = "Сохранение лайков",
                subtitle = "Автоматически скачивать треки при добавлении в «Мне нравится»",
                icon = Icons.Filled.Favorite,
                checked = state.isRecordToDiskActive,
                shape = ConnectedShapes.Card.inColumn(0, 3),
                onCheckedChange = actions.onToggleRecordToDisk
            )
            SettingsToggleCardRow(
                title = "Метки ИИ-музыки",
                subtitle = "Показывать бейдж у ИИ-треков и исполнителей (база Slopless)",
                icon = Icons.Filled.AutoAwesome,
                checked = state.showAiLabels,
                shape = ConnectedShapes.Card.inColumn(1, 3),
                badge = { AiContentBadge(compact = true) },
                onCheckedChange = actions.onSaveShowAiLabels
            )
            SettingsNavRow(
                title = "Кроссфейд, эквалайзер и ViPER DSP",
                subtitle = playbackSummary,
                icon = Icons.Filled.GraphicEq,
                shape = ConnectedShapes.Card.inColumn(2, 3),
                onClick = { onNavigate(SettingsPage.PLAYBACK) }
            )
        }
    }

    // 3. Хранилище и загрузки
    item(key = "settings-header-2") {
        GlassSectionHeader(
            title = "Хранилище и загрузки",
            icon = Icons.Filled.FolderOpen
        )
    }
    item(key = "settings-section-2") {
        Column(verticalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)) {
            SettingsNavRow(
                title = "Загрузки и память",
                subtitle = "Качество: $qualitySummary • $pathSummary",
                icon = Icons.Filled.FolderOpen,
                shape = ConnectedShapes.Card.single,
                onClick = { onNavigate(SettingsPage.STORAGE) }
            )
        }
    }

    // 4. Аккаунт и диагностика
    item(key = "settings-header-3") {
        GlassSectionHeader(
            title = "Аккаунт и система",
            icon = Icons.Filled.Person
        )
    }
    item(key = "settings-section-3") {
        Column(verticalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)) {
            SettingsNavRow(
                title = "Аккаунт Яндекс и Ynison",
                subtitle = accountSummary,
                icon = Icons.Filled.Person,
                shape = ConnectedShapes.Card.inColumn(0, 2),
                onClick = { onNavigate(SettingsPage.ACCOUNT) }
            )
            SettingsNavRow(
                title = "Отладка и логи",
                subtitle = if (state.isUiWatchdogActive) {
                    "Журнал событий • Watchdog (>100 мс) активен"
                } else {
                    "Просмотр журнала работы приложения и Watchdog"
                },
                icon = Icons.Filled.Description,
                shape = ConnectedShapes.Card.inColumn(1, 2),
                onClick = { onNavigate(SettingsPage.DEBUG) }
            )
        }
    }

    // 5. О приложении (как в Morphe)
    item(key = "settings-header-4") {
        GlassSectionHeader(
            title = "О приложении",
            icon = Icons.Filled.Info
        )
    }
    item(key = "settings-section-4") {
        Column(verticalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)) {
            SettingsNavRow(
                title = "YamSync Omni",
                subtitle = if (state.availableUpdate != null) {
                    "Версия ${state.appVersion} • Доступна ${state.availableUpdate.version}"
                } else {
                    "Версия ${state.appVersion}"
                },
                shape = ConnectedShapes.Card.single,
                leadingContent = { OmniBrandIconBadge(size = 34.dp) },
                badge = if (state.availableUpdate != null) {
                    {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = settingsMatteSelectedBg(MaterialTheme.colorScheme.primary),
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = "Обновление",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                maxLines = 1
                            )
                        }
                    }
                } else null,
                onClick = { onNavigate(SettingsPage.ABOUT) }
            )
        }
    }
}

@Composable
private fun SettingsSearchResults(
    query: String,
    onNavigate: (SettingsPage) -> Unit
) {
    val results = remember(query) { filterSettingsSearchEntries(query) }

    GlassSectionHeader(
        title = if (results.isEmpty()) "Результаты поиска" else "Найдено: ${results.size}",
        icon = Icons.Filled.Search
    )

    if (results.isEmpty()) {
        SettingsMatteCard(contentPadding = PaddingValues(16.dp)) {
            Text(
                text = "Ничего не найдено",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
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

    Column(verticalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)) {
        results.forEachIndexed { index, entry ->
            SettingsNavRow(
                title = entry.title,
                subtitle = entry.subtitle,
                icon = iconForSettingsPage(entry.page),
                shape = ConnectedShapes.Card.inColumn(index, results.size),
                badge = {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SettingsMatteButtonBg,
                        border = BorderStroke(0.5.dp, SettingsMatteBorder)
                    ) {
                        Text(
                            text = entry.page.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.86f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                },
                onClick = { onNavigate(entry.page) }
            )
        }
    }
}

private fun iconForSettingsPage(page: SettingsPage): ImageVector = when (page) {
    SettingsPage.MAIN -> Icons.Filled.Settings
    SettingsPage.APPEARANCE -> Icons.Filled.Palette
    SettingsPage.PLAYBACK -> Icons.Filled.PlayArrow
    SettingsPage.STORAGE -> Icons.Filled.FolderOpen
    SettingsPage.ACCOUNT -> Icons.Filled.Person
    SettingsPage.DEBUG -> Icons.Filled.Description
    SettingsPage.ABOUT -> Icons.Filled.Info
}

// ============================================================================
// ПОДРАЗДЕЛ 1: ВНЕШНИЙ ВИД (СГРУППИРОВАННЫЙ КАК В MORPHE)
// ============================================================================

@Composable
private fun SettingsAppearancePage(
    state: SettingsState,
    actions: SettingsActions
) {
    val isDejaVuStyle = state.appDesignStyle == AppDesignStyle.DEJA_VU ||
        LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU

    GlassSectionHeader(
        title = "Тема и стиль",
        icon = Icons.Filled.Palette
    )

    // Карточка 1: Тема оформления и Стиль оформления
    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        if (!isDejaVuStyle) {
            Text(
                text = "Режим темы",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(6.dp))
            GlassSegmentedControl(
                labels = listOf("Светлая", "Тёмная"),
                selectedIndex = if (state.appTheme == "Light") 0 else 1,
                containerColor = SettingsMatteButtonBg,
                borderColor = SettingsMatteBorder,
                onSelect = { idx ->
                    actions.onSaveTheme(if (idx == 0) "Light" else "Dark")
                }
            )
            Spacer(modifier = Modifier.height(12.dp))
            GlassDivider()
            Spacer(modifier = Modifier.height(10.dp))
        }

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
            color = SettingsMatteSubtitleColor
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (isDejaVuStyle) 8.dp else LiquidGlassTokens.SegmentGap)
        ) {
            AppDesignStyle.entries.forEachIndexed { styleIndex, style ->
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
                                } else Modifier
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
                                        color = if (isSelected) DejaVuColors.LcdAmber else DejaVuColors.TextPrimary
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
                    val cardShape = animateCornersAsState(
                        if (isSelected) RoundedCornerShape(16.dp)
                        else ConnectedShapes.SmallCard.inRow(styleIndex, AppDesignStyle.entries.size)
                    )
                    val cardBg by animateColorAsState(
                        targetValue = when {
                            isSelected -> settingsMatteSelectedBg(MaterialTheme.colorScheme.primary)
                            !isAvailable -> Color.White.copy(alpha = 0.05f)
                            else -> SettingsMatteButtonBg
                        },
                        animationSpec = tween(160),
                        label = "designCardBg$styleIndex"
                    )
                    val cardBorder by animateColorAsState(
                        targetValue = when {
                            isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.80f)
                            !isAvailable -> Color.White.copy(alpha = 0.10f)
                            else -> SettingsMatteBorder
                        },
                        animationSpec = tween(160),
                        label = "designCardBorder$styleIndex"
                    )
                    Surface(
                        shape = cardShape,
                        color = cardBg,
                        border = BorderStroke(
                            width = if (isSelected) 1.25.dp else 0.75.dp,
                            color = cardBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .alpha(if (isAvailable) 1f else 0.55f)
                            .clip(cardShape)
                            .then(
                                if (isAvailable) {
                                    Modifier
                                        .clickable { actions.onSaveDesignStyle(style) }
                                        .pointerHoverIcon(PointerIcon.Hand)
                                } else Modifier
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
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isSelected) {
                                    GlassCheckCircle(checked = true, size = 18.dp)
                                } else if (!isAvailable) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color.White.copy(alpha = 0.12f)
                                    ) {
                                        Text(
                                            text = "Скоро",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.78f),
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
                                color = SettingsMatteSubtitleColor
                            )
                        }
                    }
                }
            }
        }
    }

    SettingsToggleCardRow(
        title = "Снег на фоне",
        subtitle = "Снежинки падают за обложкой. При переключении трека их подхватывает ветер.",
        checked = state.playerSnow,
        onCheckedChange = actions.onSavePlayerSnow
    )

    if (!isDejaVuStyle) {
        // Карточка 2: Стиль фона плеера
        SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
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
                color = SettingsMatteSubtitleColor
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)
            ) {
                PlayerBackgroundStyle.entries.forEachIndexed { bgIdx, bgStyle ->
                    val isSelected = state.playerBackgroundStyle == bgStyle
                    val bgCardShape = animateCornersAsState(
                        if (isSelected) RoundedCornerShape(16.dp)
                        else ConnectedShapes.SmallCard.inRow(bgIdx, PlayerBackgroundStyle.entries.size)
                    )
                    val bgCardColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            settingsMatteSelectedBg(MaterialTheme.colorScheme.primary)
                        } else {
                            SettingsMatteButtonBg
                        },
                        animationSpec = tween(160),
                        label = "bgStyleBg$bgIdx"
                    )
                    val bgCardBorder by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.80f)
                        } else {
                            SettingsMatteBorder
                        },
                        animationSpec = tween(160),
                        label = "bgStyleBorder$bgIdx"
                    )
                    Surface(
                        shape = bgCardShape,
                        color = bgCardColor,
                        border = BorderStroke(
                            width = if (isSelected) 1.25.dp else 0.75.dp,
                            color = bgCardBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clip(bgCardShape)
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
                                color = SettingsMatteSubtitleColor
                            )
                        }
                    }
                }
            }
        }

        // Карточка 3: Цветовой акцент (как на 4-м скриншоте Morphe)
        SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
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
                    text = "Цвет акцента",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = selectedAccent.previewColor.copy(alpha = 0.24f),
                    border = BorderStroke(
                        0.75.dp,
                        selectedAccent.previewColor.copy(alpha = 0.60f)
                    )
                ) {
                    Text(
                        text = selectedAccent.title,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selectedAccent.isMulticolor) {
                            Color.White.copy(alpha = 0.96f)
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
                color = SettingsMatteSubtitleColor
            )
            Spacer(modifier = Modifier.height(8.dp))
            GlassSelectionRow(
                title = "Разноцветный (по умолчанию)",
                subtitle = "Сбалансированные цветные акценты для каждого раздела",
                selected = selectedAccent.isMulticolor,
                unselectedColor = SettingsMatteButtonBg,
                selectedColor = settingsMatteSelectedBg(MaterialTheme.colorScheme.primary),
                unselectedBorderColor = SettingsMatteBorder,
                onClick = { actions.onSaveAccentColor(AppAccentColor.MULTICOLOR.key) },
                leadingContent = {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .border(
                                width = if (selectedAccent.isMulticolor) 1.5.dp else 0.75.dp,
                                color = Color.White.copy(alpha = if (selectedAccent.isMulticolor) 0.80f else 0.30f),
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
                                                color = if (isSelected) accent.previewColor else Color.White.copy(alpha = 0.24f),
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
                                        color = if (isSelected) Color.White else SettingsMatteSubtitleColor,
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

    // Карточка 4: Вид интерфейса
    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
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
            containerColor = SettingsMatteButtonBg,
            borderColor = SettingsMatteBorder,
            onSelect = { idx ->
                actions.onSaveUiMode(if (idx == 1) "desktop" else "mobile")
            }
        )
    }
}

// ============================================================================
// ПОДРАЗДЕЛ 2: ВОСПРОИЗВЕДЕНИЕ И ЗВУК
// ============================================================================

@Composable
private fun SettingsPlaybackPage(
    state: SettingsState,
    actions: SettingsActions
) {
    GlassSectionHeader(
        title = "Поведение и маркировка",
        icon = Icons.Filled.PlayArrow
    )
    Column(verticalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)) {
        SettingsToggleCardRow(
            title = "Сохранение лайков",
            subtitle = "Автоматически скачивать треки при добавлении в «Мне нравится»",
            icon = Icons.Filled.Favorite,
            checked = state.isRecordToDiskActive,
            shape = ConnectedShapes.Card.inColumn(0, 3),
            onCheckedChange = actions.onToggleRecordToDisk
        )
        SettingsToggleCardRow(
            title = "Метки ИИ-музыки",
            subtitle = "Показывать бейдж у треков и исполнителей, созданных с помощью ИИ (база Slopless)",
            icon = Icons.Filled.AutoAwesome,
            checked = state.showAiLabels,
            shape = ConnectedShapes.Card.inColumn(1, 3),
            badge = { AiContentBadge(compact = true) },
            onCheckedChange = actions.onSaveShowAiLabels
        )
        SettingsToggleCardRow(
            title = "Пропускать ИИ-треки в Моей волне",
            subtitle = "Автоматически пропускать треки и исполнителей, размеченных как ИИ в базе Slopless",
            icon = Icons.Filled.SkipNext,
            checked = state.skipAiTracksInWave,
            shape = ConnectedShapes.Card.inColumn(2, 3),
            onCheckedChange = actions.onSaveSkipAiTracksInWave
        )
    }

    GlassSectionHeader(
        title = "Подмена и обход ограничений",
        icon = Icons.Filled.FolderOpen
    )
    Column(verticalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)) {
        SettingsToggleCardRow(
            title = "Разблокировка треков и обложек (FckCensor)",
            subtitle = "Восстанавливает цензурные метаданные, скрытые релизы и аудиопоток из базы FckCensor",
            icon = Icons.Filled.MusicNote,
            checked = state.enableCensorBypass,
            shape = ConnectedShapes.Card.inColumn(0, 4),
            onCheckedChange = actions.onSaveEnableCensorBypass
        )
        SettingsToggleCardRow(
            title = "Приоритет своих папок и плейлистов",
            subtitle = "Если трек найден в «Моих папках и плейлистах», воспроизводить локальный файл вместо потока",
            icon = Icons.Filled.FolderOpen,
            checked = state.prioritizeCustomLocalSources,
            shape = ConnectedShapes.Card.inColumn(1, 4),
            onCheckedChange = actions.onSavePrioritizeCustomLocalSources
        )
        SettingsToggleCardRow(
            title = "Нечёткое сопоставление треков",
            subtitle = "Учитывать отличия в символах, ё/е, скобках (Explicit/feat.) и цензурных масках со *",
            icon = Icons.Filled.Tune,
            checked = state.fuzzyLocalMatching,
            shape = ConnectedShapes.Card.inColumn(2, 4),
            onCheckedChange = actions.onSaveFuzzyLocalMatching
        )
        SettingsToggleCardRow(
            title = "Индикаторы источников и подмен",
            subtitle = "Компактные бейджи (ЛОК / FCK / ЯНД) в списках треков и плеере",
            icon = Icons.Filled.AutoFixHigh,
            checked = state.showSourceBadges,
            shape = ConnectedShapes.Card.inColumn(3, 4),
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
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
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
                tint = if (state.isCensorBypassRefreshing) Color.White.copy(alpha = 0.5f) else MaterialTheme.colorScheme.primary,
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
        GlassDivider()
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Дисклеймер: разблокировка метаданных, обложек, текстов и аудиопотоков основана на открытой базе FkCensorData (github.com/fcensor-data/FkCensorData, включает оригинальную FckCensorData от @Hazzz895) и проекте F_ckCensor (@S4YN3X). Потоки предоставляются «как есть», без передачи вашего токена Яндекса; при совпадении трека в «Моих папках и плейлистах» приоритет отдаётся вашим локальным файлам.",
            style = MaterialTheme.typography.bodySmall,
            color = SettingsMatteSubtitleColor.copy(alpha = 0.85f)
        )
    }

    GlassSectionHeader(
        title = "Аудио-движок и DSP",
        icon = Icons.Filled.GraphicEq
    )
    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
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
                "Мгновенный стык: переход к следующему треку без плавного наложения."
            } else {
                "Радио-сведение: плавное наложение следующего трека за ${state.crossfadeSeconds} сек до конца."
            },
            style = MaterialTheme.typography.bodySmall,
            color = SettingsMatteSubtitleColor
        )
        Spacer(modifier = Modifier.height(6.dp))
        GlassSlider(
            value = state.crossfadeSeconds.toFloat(),
            onValueChange = { actions.onSaveCrossfade(it.roundToInt()) },
            valueRange = 0f..12f,
            steps = 11
        )
    }

    SettingsToggleCardRow(
        title = "Пропускать тишину в начале и конце трека",
        subtitle = "Срезает тихие вступления и длинные затишья в концовках, ускоряя переход",
        icon = Icons.Filled.GraphicEq,
        checked = state.skipTrackSilence,
        shape = ConnectedShapes.Card.single,
        onCheckedChange = actions.onSaveSkipTrackSilence
    )

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = "Эквалайзер и срезы частот",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "10 полос, фильтры Low-Cut (HPF) и High-Cut (LPF), ViPER Bass & Limiter",
            style = MaterialTheme.typography.bodySmall,
            color = SettingsMatteSubtitleColor
        )
        Spacer(modifier = Modifier.height(10.dp))
        val isDejaVuForDsp = state.appDesignStyle == AppDesignStyle.DEJA_VU ||
            LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
        val dspButtons = listOf(
            Triple(0, Icons.Default.Tune, "Эквалайзер"),
            Triple(1, Icons.Default.GraphicEq, "Срезы"),
            Triple(2, Icons.Default.Waves, "ViPER DSP")
        )
        if (isDejaVuForDsp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                dspButtons.forEach { (tabIdx, icon, label) ->
                    GlassSecondaryButton(
                        onClick = { actions.onOpenEqualizer?.invoke(tabIdx) },
                        cornerRadius = 11.dp,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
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
                    }
                }
            }
        } else {
            ButtonGroupRow(modifier = Modifier.fillMaxWidth()) {
                dspButtons.forEachIndexed { idx, (tabIdx, icon, label) ->
                    val interactionSource = remember { MutableInteractionSource() }
                    GlassSecondaryButton(
                        onClick = { actions.onOpenEqualizer?.invoke(tabIdx) },
                        shape = ConnectedShapes.Pill.inRow(idx, dspButtons.size),
                        interactionSource = interactionSource,
                        containerColor = SettingsMatteButtonBg,
                        borderColor = SettingsMatteBorder,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        modifier = Modifier.buttonGroupItem(interactionSource)
                    ) {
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
}

// ============================================================================
// ПОДРАЗДЕЛ 3: ЗАГРУЗКИ И ПАМЯТЬ
// ============================================================================

@Composable
private fun SettingsStoragePage(
    state: SettingsState,
    actions: SettingsActions
) {
    GlassSectionHeader(
        title = "Качество и директория",
        icon = Icons.Filled.FolderOpen
    )

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = "Качество скачивания",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)) {
            val selectedBg = settingsMatteSelectedBg(MaterialTheme.colorScheme.primary)
            GlassSelectionRow(
                title = "Low",
                subtitle = "Экономия места и быстрое скачивание",
                selected = state.selectedQuality == "1",
                shape = ConnectedShapes.Card.inColumn(0, 3),
                unselectedColor = SettingsMatteButtonBg,
                selectedColor = selectedBg,
                unselectedBorderColor = SettingsMatteBorder,
                onClick = { actions.onSaveQuality("1") }
            )
            GlassSelectionRow(
                title = "Сбалансированное",
                subtitle = "Высокое качество с меньшим расходом трафика, чем FLAC",
                selected = state.selectedQuality == "3",
                shape = ConnectedShapes.Card.inColumn(1, 3),
                unselectedColor = SettingsMatteButtonBg,
                selectedColor = selectedBg,
                unselectedBorderColor = SettingsMatteBorder,
                onClick = { actions.onSaveQuality("3") }
            )
            GlassSelectionRow(
                title = "High",
                subtitle = "Максимальное качество аудио (FLAC / HQ)",
                selected = state.selectedQuality == "2",
                shape = ConnectedShapes.Card.inColumn(2, 3),
                unselectedColor = SettingsMatteButtonBg,
                selectedColor = selectedBg,
                unselectedBorderColor = SettingsMatteBorder,
                onClick = { actions.onSaveQuality("2") }
            )
        }
    }

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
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
    }

    GlassSectionHeader(
        title = "Хранилище и кеш",
        icon = Icons.Filled.DeleteSweep
    )

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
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

// ============================================================================
// ПОДРАЗДЕЛ 4: АККАУНТ ЯНДЕКС И YNISON
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAccountPage(
    state: SettingsState,
    actions: SettingsActions,
    uriHandler: UriHandler
) {
    GlassSectionHeader(
        title = "Авторизация Яндекс Музыки",
        icon = Icons.Filled.Person
    )

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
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
                containerColor = SettingsMatteButtonBg,
                borderColor = SettingsMatteBorder,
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
    }

    GlassSectionHeader(
        title = "Синхронизация Волны",
        icon = Icons.Filled.Waves
    )

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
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
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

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
}

// ============================================================================
// ПОДРАЗДЕЛ 5: ОТЛАДКА И ЛОГИ
// ============================================================================

@Composable
private fun SettingsDebugPage(
    state: SettingsState,
    actions: SettingsActions
) {
    GlassSectionHeader(
        title = "Диагностика и журналы",
        icon = Icons.Filled.Description
    )

    Column(verticalArrangement = Arrangement.spacedBy(LiquidGlassTokens.SegmentGap)) {
        SettingsNavRow(
            title = "Открыть журнал логов",
            subtitle = "Просмотр и копирование журнала работы приложения",
            icon = Icons.Filled.Description,
            shape = ConnectedShapes.Card.inColumn(0, 2),
            onClick = { actions.onOpenLogs?.invoke() }
        )
        SettingsToggleCardRow(
            title = "Детектор лагов UI (Watchdog)",
            subtitle = "Записывать в лог стек вызовов потоков при зависаниях интерфейса (>100 мс)",
            icon = Icons.Filled.Tune,
            checked = state.isUiWatchdogActive,
            shape = ConnectedShapes.Card.inColumn(1, 2),
            onCheckedChange = actions.onToggleUiWatchdog
        )
    }
}

// ============================================================================
// ПОДРАЗДЕЛ 6: О ПРИЛОЖЕНИИ (В СТИЛЕ MORPHE)
// ============================================================================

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
                color = Color.White,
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
                Color.White
            }
        )
        Spacer(modifier = Modifier.height(12.dp))
        GlassDivider()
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
                        fontWeight = FontWeight.SemiBold,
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
                color = Color.White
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
    GlassSectionHeader(
        title = "Ссылки проекта",
        icon = Icons.Filled.Code
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Широкая верхняя строка: Поставить звезду + копирование ссылки
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AboutLinkTile(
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
                tint = if (isOmniCopied) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.90f),
                containerColor = SettingsMatteButtonBg,
                borderColor = SettingsMatteBorder,
                onClick = { copyUrl(SettingsAboutUrls.OMNI_GITHUB) }
            )
        }

        // Двухколоночная сетка ссылок (как в Morphe)
        SETTINGS_ABOUT_LINKS.chunked(2).forEach { rowLinks ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowLinks.forEach { link ->
                    AboutLinkTile(
                        title = link.title,
                        subtitle = link.subtitle,
                        icon = aboutLinkIcon(link.id),
                        onClick = { openUrl(link.url, isProjectStar = link.id == "github_omni") },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowLinks.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }

    // Блок про оригинальный YamSync и благодарности
    GlassSectionHeader(
        title = "Происхождение и благодарности",
        icon = Icons.Filled.History
    )

    SettingsMatteCard(contentPadding = PaddingValues(14.dp)) {
        Text(
            text = "YamSync Omni является самостоятельным форком оригинального проекта YamSync (автор — @audiz). Последняя синхронизация с upstream выполнена на версии ${SettingsAboutUrls.UPSTREAM_SYNC_VERSION}.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.84f)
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
                tint = if (isUpstreamCopied) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.90f),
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
            fontWeight = FontWeight.SemiBold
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

// ============================================================================
// MORPHE-СТИЛЬ СТРОК НАСТРОЕК И ПЛИТОК ССЫЛОК (LIQUID GLASS + DEJA VU)
// ============================================================================

@Composable
private fun SettingsMatteCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        GlassSectionCard(
            modifier = modifier,
            cornerRadius = cornerRadius,
            contentPadding = contentPadding,
            content = content
        )
        return
    }

    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = SettingsMatteCardBg,
        border = BorderStroke(0.75.dp, SettingsMatteBorder),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsRowTitleWithBadge(
    title: String,
    style: TextStyle,
    fontWeight: FontWeight,
    color: Color,
    badge: (@Composable () -> Unit)?
) {
    if (badge == null) {
        Text(
            text = title,
            style = style,
            fontWeight = fontWeight,
            color = color
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = style,
                fontWeight = fontWeight,
                color = color,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                badge()
            }
        }
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    shape: Shape = ConnectedShapes.Card.single,
    leadingContent: (@Composable () -> Unit)? = null,
    badge: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    if (isDejaVu) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(DejaVuShapes.ControlShape)
                .winampOutsetBevel(
                    bevelWidth = 1.5.dp,
                    surfaceColor = DejaVuColors.ChassisSurface
                )
                .clickable(role = Role.Button, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (leadingContent != null) {
                leadingContent()
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = DejaVuColors.LcdAmber,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                SettingsRowTitleWithBadge(
                    title = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = DejaVuColors.TextPrimary,
                    badge = badge
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = DejaVuColors.TextSecondary
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = DejaVuColors.LcdAmber,
                modifier = Modifier.size(20.dp)
            )
        }
        return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.985f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "settingsNavScale"
    )
    val resolvedShape = if (shape is CornerBasedShape) animateCornersAsState(shape) else shape

    Surface(
        shape = resolvedShape,
        color = if (isPressed) SettingsMatteCardPressedBg else SettingsMatteCardBg,
        border = BorderStroke(0.75.dp, SettingsMatteBorder),
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .clip(resolvedShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .pointerHoverIcon(PointerIcon.Hand)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (leadingContent != null) {
                leadingContent()
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                SettingsRowTitleWithBadge(
                    title = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    badge = badge
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = SettingsMatteSubtitleColor
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = SettingsMatteIconMutedColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SettingsToggleCardRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    checked: Boolean,
    shape: Shape = ConnectedShapes.Card.single,
    badge: (@Composable () -> Unit)? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    if (isDejaVu) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(DejaVuShapes.ControlShape)
                .winampOutsetBevel(
                    bevelWidth = 1.5.dp,
                    surfaceColor = DejaVuColors.ChassisSurface
                )
                .clickable { onCheckedChange(!checked) }
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = DejaVuColors.LcdAmber,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                SettingsRowTitleWithBadge(
                    title = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = DejaVuColors.TextPrimary,
                    badge = badge
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = DejaVuColors.TextSecondary
                    )
                }
            }
            GlassToggle(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
        return
    }

    val resolvedShape = if (shape is CornerBasedShape) animateCornersAsState(shape) else shape
    Surface(
        shape = resolvedShape,
        color = SettingsMatteCardBg,
        border = BorderStroke(0.75.dp, SettingsMatteBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(resolvedShape)
            .clickable { onCheckedChange(!checked) }
            .pointerHoverIcon(PointerIcon.Hand)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                SettingsRowTitleWithBadge(
                    title = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    badge = badge
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = SettingsMatteSubtitleColor
                    )
                }
            }
            GlassToggle(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}

@Composable
private fun AboutLinkTile(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    trailingIcon: ImageVector? = null
) {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    if (isDejaVu) {
        Row(
            modifier = modifier
                .heightIn(min = 46.dp)
                .clip(DejaVuShapes.ControlShape)
                .winampOutsetBevel(
                    bevelWidth = 1.5.dp,
                    surfaceColor = DejaVuColors.ChassisSurface
                )
                .clickable(role = Role.Button, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = DejaVuColors.LcdAmber,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = DejaVuTypography.ButtonLabel,
                    color = DejaVuColors.TextPrimary
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = DejaVuColors.TextSecondary
                    )
                }
            }
            if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = DejaVuColors.LcdAmber,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "aboutTileScale"
    )
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = if (isPressed) SettingsMatteCardPressedBg else SettingsMatteButtonBg,
        border = BorderStroke(0.75.dp, SettingsMatteBorder),
        modifier = modifier
            .heightIn(min = 46.dp)
            .scale(scale)
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .pointerHoverIcon(PointerIcon.Hand)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(19.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = SettingsMatteSubtitleColor
                    )
                }
            }
            if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = SettingsMatteIconMutedColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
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
            .border(0.75.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(corner)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.MusicNote,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.54f)
        )
    }
}
