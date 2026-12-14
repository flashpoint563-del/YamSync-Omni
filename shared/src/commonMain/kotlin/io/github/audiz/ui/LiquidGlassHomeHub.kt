package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import io.github.audiz.DispatcherIO
import kotlinx.coroutines.withContext
import io.github.audiz.SearchViewModel
import io.github.audiz.TracksListOrigin
import io.github.audiz.isPlatformPickerSupported
import io.github.audiz.models.CustomMediaSource
import io.github.audiz.models.LastPlaybackSession
import io.github.audiz.models.LocalPlaylist
import io.github.audiz.models.PersonalPlaylistItemData
import io.github.audiz.models.effectiveCoverUri
import io.github.audiz.pickDirectory
import io.github.audiz.sync.YamSyncConnectionState
import kotlin.math.max

/**
 * 🍏 Главный экран в стиле Apple Music (Bento Liquid Glass):
 * - Фоновое живое амбиент-свечение, которое преломляется через оптические стеклянные плитки.
 * - Крупный заголовок «Главная» (Large Title) в эстетике iOS.
 * - Асимметричная Bento-сетка: Hero-плитка «Моя Волна» + цветные стеклянные виджеты быстрого доступа.
 * - Контекстный блок «Продолжить воспроизведение» сразу под Bento-сеткой.
 * - Чистые постеры персональных подборок «Для вас сегодня» и локальная медиатека с добавлением папок.
 */
@Composable
fun LiquidGlassHomeHub(
    viewModel: SearchViewModel,
    onOpenMediaLibrary: () -> Unit,
    onOpenDevices: () -> Unit,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 120.dp,
    modifier: Modifier = Modifier
) {
    val backdropHazeState = remember { HazeState() }
    val isDarkTheme = isAppThemeDark()
    val accentPalette = LocalLiquidAccentPalette.current

    val isWaveActive = viewModel.isWaveMode && (viewModel.playerIsPlaying || viewModel.playerIsPaused)
    val ambientCoverUri = if (isWaveActive) {
        viewModel.activeWaveTrack?.effectiveCoverUri ?: viewModel.playerCoverUri
    } else {
        viewModel.playerCoverUri
    }
    val ambientCoverBitmap = rememberCoverBitmap(ambientCoverUri, size = 128)
    val ambientPalette by produceState(
        initialValue = CoverImageLoader.getCachedPalette(ambientCoverUri),
        ambientCoverBitmap,
        ambientCoverUri
    ) {
        value = CoverImageLoader.getCachedPalette(ambientCoverUri)
            ?: withContext(DispatcherIO) { extractAmbilightPalette(ambientCoverBitmap, ambientCoverUri) }
    }

    val targetPrimaryGlow = ambientPalette?.left?.takeIf { it != Color.Transparent }
        ?: accentPalette.ambientPrimary
    val targetSecondaryGlow = ambientPalette?.right?.takeIf { it != Color.Transparent }
        ?: accentPalette.ambientSecondary
    val targetTertiaryGlow = ambientPalette?.center?.takeIf { it != Color.Transparent }
        ?: accentPalette.ambientTertiary

    val primaryGlow by animateColorAsState(
        targetValue = targetPrimaryGlow,
        animationSpec = tween(durationMillis = 700),
        label = "homeAmbientPrimary"
    )
    val secondaryGlow by animateColorAsState(
        targetValue = targetSecondaryGlow,
        animationSpec = tween(durationMillis = 700),
        label = "homeAmbientSecondary"
    )
    val tertiaryGlow by animateColorAsState(
        targetValue = targetTertiaryGlow,
        animationSpec = tween(durationMillis = 700),
        label = "homeAmbientTertiary"
    )

    Box(modifier = modifier.fillMaxSize()) {
        // ==================================================
        // 0. ОПТИЧЕСКАЯ ПОДЛОЖКА (ИСТОЧНИК ДЛЯ HAZE / AGSL ПРЕЛОМЛЕНИЯ)
        // ==================================================
        LiquidHomeAmbientBackdrop(
            primaryGlow = primaryGlow,
            secondaryGlow = secondaryGlow,
            tertiaryGlow = tertiaryGlow,
            isDarkTheme = isDarkTheme,
            modifier = Modifier
                .matchParentSize()
                .hazeSource(state = backdropHazeState)
        )

        // ==================================================
        // 1. ОСНОВНОЙ ПРОКРУЧИВАЕМЫЙ BENTO-КОНТЕНТ
        // ==================================================
        val columnModifier = Modifier.contentColumn(960.dp)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // 1. Заголовок страницы (Large Title)
            item(key = "header") {
                Row(
                    modifier = columnModifier
                        .padding(top = topPadding)
                        .padding(horizontal = 4.dp)
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Главная",
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 32.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // 2. Асимметричная Bento-сетка: «Моя Волна» + «Быстрый доступ»
            item(key = "hero") {
                BentoHeroAndQuickSection(
                    viewModel = viewModel,
                    primaryGlow = primaryGlow,
                    secondaryGlow = secondaryGlow,
                    backdropHazeState = backdropHazeState,
                    isDarkTheme = isDarkTheme,
                    onOpenMediaLibrary = onOpenMediaLibrary,
                    onOpenDevices = onOpenDevices,
                    modifier = columnModifier
                )
            }

            // 3. Продолжить воспроизведение (поднято сразу под Bento-сетку)
            val lastSession = viewModel.playbackSessionManager.currentSession
            if (lastSession != null && !viewModel.playerIsPlaying) {
                item(key = "resume") {
                    LiquidResumeSessionCard(
                        session = lastSession,
                        backdropHazeState = backdropHazeState,
                        isDarkTheme = isDarkTheme,
                        onResume = { viewModel.resumeLastSession(lastSession) },
                        modifier = columnModifier
                    )
                }
            }

            // 4. Персональные подборки
            if (viewModel.personalPlaylists.isNotEmpty()) {
                item(key = "personal") {
                    LiquidPersonalPlaylistsSection(
                        items = viewModel.personalPlaylists,
                        onSelect = { item ->
                            val playlist = item.playlist!!
                            if (playlist.playlistUuid.isNotBlank()) {
                                viewModel.loadPlaylistByUuid(playlist.playlistUuid, item.displayTitle)
                            } else {
                                viewModel.loadPlaylistTracks(playlist.uid, playlist.kind, item.displayTitle)
                            }
                        },
                        modifier = columnModifier
                    )
                }
            }

            // 5. Мои папки и локальные плейлисты
            if (viewModel.localPlaylists.isNotEmpty() || viewModel.customMediaSources.isNotEmpty() || isPlatformPickerSupported) {
                item(key = "local") {
                    LiquidLocalLibrarySection(
                        localPlaylists = viewModel.localPlaylists,
                        customSources = viewModel.customMediaSources,
                        backdropHazeState = backdropHazeState,
                        isDarkTheme = isDarkTheme,
                        onOpenLocalPlaylist = { viewModel.openLocalPlaylist(it) },
                        onOpenFolder = { path, name, src ->
                            viewModel.openFolderPlaylist(path, name, src, isRecursive = true, origin = TracksListOrigin.HOME)
                        },
                        onAddFolder = {
                            val picked = pickDirectory()
                            if (!picked.isNullOrBlank()) {
                                viewModel.addCustomSource(picked)
                            }
                        },
                        onOpenMediaLibrary = onOpenMediaLibrary,
                        modifier = columnModifier
                    )
                }
            }
        }
    }
}

// ============================================================================
// 🌌 ЖИВОЕ АМБИЕНТ-СВЕЧЕНИЕ ЗА СТЕКЛЯННОЙ BENTO-СЕТКОЙ
// ============================================================================

@Composable
private fun LiquidHomeAmbientBackdrop(
    primaryGlow: Color,
    secondaryGlow: Color,
    tertiaryGlow: Color,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val primaryAlpha = if (isDarkTheme) 0.28f else 0.18f
    val secondaryAlpha = if (isDarkTheme) 0.22f else 0.14f
    val accentAlpha = if (isDarkTheme) 0.14f else 0.09f

    Spacer(modifier.drawWithCache {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@drawWithCache onDrawBehind {}

        val primaryCenter = Offset(w * 0.24f, h * 0.18f)
        val secondaryCenter = Offset(w * 0.78f, h * 0.24f)
        val accentCenter = Offset(w * 0.50f, h * 0.44f)
        val primaryRadius = max(w * 0.62f, 220f)
        val secondaryRadius = max(w * 0.56f, 200f)
        val accentRadius = w * 0.55f
        val primary = Brush.radialGradient(
            listOf(primaryGlow.copy(alpha = primaryAlpha), primaryGlow.copy(alpha = primaryAlpha * 0.35f), Color.Transparent),
            primaryCenter, primaryRadius
        )
        val secondary = Brush.radialGradient(
            listOf(secondaryGlow.copy(alpha = secondaryAlpha), secondaryGlow.copy(alpha = secondaryAlpha * 0.3f), Color.Transparent),
            secondaryCenter, secondaryRadius
        )
        val accent = Brush.radialGradient(
            listOf(tertiaryGlow.copy(alpha = accentAlpha), Color.Transparent), accentCenter, accentRadius
        )
        onDrawBehind {
            drawCircle(primary, primaryRadius, primaryCenter)
            drawCircle(secondary, secondaryRadius, secondaryCenter)
            drawCircle(accent, accentRadius, accentCenter)
        }
    })
}

// ============================================================================
// 🪟 БАЗОВАЯ ПЛИТКА BENTO LIQUID GLASS (С РЕАЛЬНЫМ ОПТИЧЕСКИМ ПРЕЛОМЛЕНИЕМ)
// ============================================================================

@Composable
private fun BentoGlassTile(
    backdropHazeState: HazeState,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    tintColor: Color? = null,
    tintAlpha: Float = if (isDarkTheme) 0.16f else 0.11f,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.968f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "bentoPressScale"
    )
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .liquidGlassOpticalSurface(
                cornerRadius = cornerRadius,
                variant = LiquidGlassVariant.OPTICAL_GLASS,
                isDarkTheme = isDarkTheme,
                hazeState = backdropHazeState,
                captureScale = 0.6f
            )
            .then(
                if (tintColor != null) {
                    Modifier.background(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                tintColor.copy(alpha = tintAlpha),
                                tintColor.copy(alpha = tintAlpha * 0.25f),
                                Color.Transparent
                            )
                        ),
                        shape = shape
                    )
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .pointerHoverIcon(PointerIcon.Hand),
        content = content
    )
}

// ============================================================================
// 🧩 АСИММЕТРИЧНАЯ BENTO-СЕТКА: «МОЯ ВОЛНА» + «БЫСТРЫЙ ДОСТУП»
// ============================================================================

@Composable
private fun BentoHeroAndQuickSection(
    viewModel: SearchViewModel,
    primaryGlow: Color,
    secondaryGlow: Color,
    backdropHazeState: HazeState,
    isDarkTheme: Boolean,
    onOpenMediaLibrary: () -> Unit,
    onOpenDevices: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showThemes by remember { mutableStateOf(false) }

    val syncState = viewModel.yamSyncManager.connectionState
    val (devicesStatusColor, devicesSubtitle) = when (syncState) {
        is YamSyncConnectionState.Connected -> Color(0xFF2DD881) to syncState.peer.name
        is YamSyncConnectionState.Syncing -> Color(0xFF2DD881) to "Синхр..."
        is YamSyncConnectionState.Hosting -> Color(0xFFF59E0B) to "Ожидание"
        is YamSyncConnectionState.Connecting -> Color(0xFFF59E0B) to "Связь..."
        is YamSyncConnectionState.Disconnected -> Color.White.copy(alpha = if (isDarkTheme) 0.40f else 0.35f) to "Wi-Fi синхронизация"
    }

    val likesCount = viewModel.likedTrackIds.size
    val likesSubtitle = if (likesCount > 0) "$likesCount треков" else "Любимые треки"

    BoxWithConstraints(modifier = modifier) {
        val isWide = maxWidth >= 680.dp

        if (isWide) {
            // 💻 Десктоп / Планшет: 3-колоночная Bento-композиция
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                BentoWaveHeroCard(
                    viewModel = viewModel,
                    primaryGlow = primaryGlow,
                    secondaryGlow = secondaryGlow,
                    backdropHazeState = backdropHazeState,
                    isDarkTheme = isDarkTheme,
                    onOpenThemes = { showThemes = true },
                    modifier = Modifier
                        .weight(1.42f)
                        .fillMaxHeight()
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val accentPalette = LocalLiquidAccentPalette.current
                    BentoPrimaryActionTile(
                        title = "Скачанное",
                        subtitle = "Офлайн-треки",
                        icon = Icons.Filled.Download,
                        accentColor = accentPalette.offlineAccent,
                        backdropHazeState = backdropHazeState,
                        isDarkTheme = isDarkTheme,
                        onClick = { viewModel.loadDownloadedTracksPlaylist() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                    BentoPrimaryActionTile(
                        title = "Мне нравится",
                        subtitle = likesSubtitle,
                        icon = Icons.Filled.Favorite,
                        accentColor = accentPalette.favoriteAccent,
                        backdropHazeState = backdropHazeState,
                        isDarkTheme = isDarkTheme,
                        onClick = { viewModel.loadLikesPlaylist() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1.12f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val accentPalette = LocalLiquidAccentPalette.current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BentoCompactTile(
                            title = "Медиатека",
                            icon = Icons.Filled.LibraryMusic,
                            accentColor = accentPalette.libraryAccent,
                            backdropHazeState = backdropHazeState,
                            isDarkTheme = isDarkTheme,
                            onClick = onOpenMediaLibrary,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        BentoCompactTile(
                            title = "История",
                            icon = Icons.Filled.History,
                            accentColor = accentPalette.historyAccent,
                            backdropHazeState = backdropHazeState,
                            isDarkTheme = isDarkTheme,
                            onClick = { viewModel.loadHistory() },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }

                    BentoPrimaryActionTile(
                        title = "Устройства",
                        subtitle = devicesSubtitle,
                        icon = Icons.Filled.Devices,
                        accentColor = accentPalette.syncAccent,
                        statusDotColor = devicesStatusColor,
                        backdropHazeState = backdropHazeState,
                        isDarkTheme = isDarkTheme,
                        onClick = onOpenDevices,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }
            }
        } else {
            // 📱 Мобильный экран: асимметричный верх (Волна + 2 плитки) и сбалансированный нижний док из 3 плиток
            val accentPalette = LocalLiquidAccentPalette.current
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(216.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoWaveHeroCard(
                        viewModel = viewModel,
                        primaryGlow = primaryGlow,
                        secondaryGlow = secondaryGlow,
                        backdropHazeState = backdropHazeState,
                        isDarkTheme = isDarkTheme,
                        onOpenThemes = { showThemes = true },
                        modifier = Modifier
                            .weight(1.22f)
                            .fillMaxHeight()
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        BentoPrimaryActionTile(
                            title = "Скачанное",
                            subtitle = "Офлайн-треки",
                            icon = Icons.Filled.Download,
                            accentColor = accentPalette.offlineAccent,
                            backdropHazeState = backdropHazeState,
                            isDarkTheme = isDarkTheme,
                            onClick = { viewModel.loadDownloadedTracksPlaylist() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                        BentoPrimaryActionTile(
                            title = "Мне нравится",
                            subtitle = likesSubtitle,
                            icon = Icons.Filled.Favorite,
                            accentColor = accentPalette.favoriteAccent,
                            backdropHazeState = backdropHazeState,
                            isDarkTheme = isDarkTheme,
                            onClick = { viewModel.loadLikesPlaylist() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                    }
                }

                // Нижний ряд из 3 стеклянных плиток — без одиноких висячих кнопок
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BentoCompactTile(
                        title = "Медиатека",
                        icon = Icons.Filled.LibraryMusic,
                        accentColor = accentPalette.libraryAccent,
                        backdropHazeState = backdropHazeState,
                        isDarkTheme = isDarkTheme,
                        onClick = onOpenMediaLibrary,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    BentoCompactTile(
                        title = "История",
                        icon = Icons.Filled.History,
                        accentColor = accentPalette.historyAccent,
                        backdropHazeState = backdropHazeState,
                        isDarkTheme = isDarkTheme,
                        onClick = { viewModel.loadHistory() },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    BentoCompactTile(
                        title = "Устройства",
                        subtitle = if (syncState !is YamSyncConnectionState.Disconnected) devicesSubtitle else null,
                        icon = Icons.Filled.Devices,
                        accentColor = accentPalette.syncAccent,
                        statusDotColor = devicesStatusColor,
                        backdropHazeState = backdropHazeState,
                        isDarkTheme = isDarkTheme,
                        onClick = onOpenDevices,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }

    if (showThemes) {
        WaveThemesDialog(viewModel = viewModel, onDismiss = { showThemes = false })
    }
}

// ============================================================================
// 🌊 HERO-ПЛИТКА «МОЯ ВОЛНА» (С ДИНАМИЧЕСКОЙ ОБЛОЖКОЙ И КНОПКОЙ ТЕМ)
// ============================================================================

@Composable
private fun BentoWaveHeroCard(
    viewModel: SearchViewModel,
    primaryGlow: Color,
    secondaryGlow: Color,
    backdropHazeState: HazeState,
    isDarkTheme: Boolean,
    onOpenThemes: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPlayingWave = viewModel.isWaveMode && viewModel.playerIsPlaying && !viewModel.playerIsPaused
    val isWaveActive = viewModel.isWaveMode && (viewModel.playerIsPlaying || viewModel.playerIsPaused)
    val activeTrack = viewModel.activeWaveTrack
    val waveCoverUri = if (isWaveActive) (activeTrack?.effectiveCoverUri ?: viewModel.playerCoverUri) else null
    val waveCoverBitmap = rememberCoverBitmap(waveCoverUri, size = 300)

    val handleWaveClick = {
        if (isWaveActive) {
            viewModel.togglePlayPauseWave()
        } else {
            viewModel.selectWaveTheme()
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "waveHeroScale"
    )

    val heroTitle = if (isWaveActive && !viewModel.currentWaveTitle.isNullOrBlank()) {
        viewModel.currentWaveTitle!!
    } else {
        "Бесконечный поток"
    }

    val heroSubtitle = if (isWaveActive && activeTrack != null) {
        val artists = activeTrack.artists.joinToString { it.name }
        if (artists.isNotBlank()) "${activeTrack.title} • $artists" else activeTrack.title
    } else {
        "Персональный микс под ваш вкус"
    }

    val accentPalette = LocalLiquidAccentPalette.current
    val heroShape = RoundedCornerShape(22.dp)
    val meshGradient = if (isWaveActive) {
        Brush.linearGradient(
            colors = listOf(
                primaryGlow.copy(alpha = 0.85f),
                secondaryGlow.copy(alpha = 0.85f)
            )
        )
    } else if (accentPalette.isMulticolor) {
        Brush.linearGradient(
            colors = listOf(
                accentPalette.waveStart.copy(alpha = 0.92f),
                Color(0xFFE11D48).copy(alpha = 0.86f),
                accentPalette.waveEnd.copy(alpha = 0.86f),
                accentPalette.ambientTertiary.copy(alpha = 0.78f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                accentPalette.waveStart.copy(alpha = 0.90f),
                accentPalette.waveEnd.copy(alpha = 0.82f)
            )
        )
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .liquidGlassOpticalSurface(
                cornerRadius = 22.dp,
                variant = LiquidGlassVariant.OPTICAL_GLASS,
                isDarkTheme = isDarkTheme,
                hazeState = backdropHazeState,
                captureScale = 0.6f
            )
            .then(
                if (waveCoverBitmap == null) {
                    Modifier.background(
                        brush = meshGradient,
                        shape = heroShape
                    )
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = handleWaveClick
            )
            .pointerHoverIcon(PointerIcon.Hand)
    ) {
        // Если волна играет — показываем чистую обложку активного трека с нейтральным затемнением для читаемости
        if (waveCoverBitmap != null) {
            Image(
                bitmap = waveCoverBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(heroShape)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(heroShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.16f),
                                Color.Black.copy(alpha = 0.44f),
                                Color.Black.copy(alpha = 0.76f)
                            )
                        )
                    )
            )
        }

        val heroSurfaceColor = when {
            waveCoverBitmap != null -> Color(0xFF14141A)
            isWaveActive -> primaryGlow
            else -> accentPalette.waveStart
        }
        val contrast = remember(heroSurfaceColor) {
            resolveContrastContentPalette(heroSurfaceColor)
        }
        val titleShadow = if (contrast.useTextShadow) {
            Shadow(color = Color.Black.copy(alpha = 0.28f), offset = Offset(0f, 1.5f), blurRadius = 5f)
        } else null

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Верхний ряд: бейдж «МОЯ ВОЛНА» и индикатор загрузки
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = contrast.badgeBackground,
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(0.5.dp, contrast.badgeBorder)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Waves,
                            contentDescription = null,
                            tint = contrast.primaryContent,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "МОЯ ВОЛНА",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp,
                                fontSize = 9.5.sp
                            ),
                            color = contrast.primaryContent,
                            maxLines = 1
                        )
                    }
                }

                if (viewModel.isWaveLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = contrast.primaryContent,
                        strokeWidth = 2.dp
                    )
                }
            }

            // Нижний блок: заголовок, активный трек/описание и панель управления
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = heroTitle,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 19.sp,
                            lineHeight = 22.sp,
                            color = contrast.primaryContent,
                            shadow = titleShadow
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = heroSubtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = contrast.secondaryContent,
                            fontSize = 11.5.sp,
                            lineHeight = 14.sp
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Стеклянная кнопка выбора темы волны
                    Surface(
                        color = contrast.badgeBackground,
                        shape = RoundedCornerShape(100.dp),
                        border = BorderStroke(0.75.dp, contrast.badgeBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .clickable(onClick = onOpenThemes)
                            .pointerHoverIcon(PointerIcon.Hand)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Все темы",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                ),
                                color = contrast.primaryContent
                            )
                            Icon(
                                imageVector = Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = contrast.primaryContent,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    // Круглая кнопка Play/Pause
                    val playInteraction = remember { MutableInteractionSource() }
                    val playPressed by playInteraction.collectIsPressedAsState()
                    val playScale by animateFloatAsState(
                        targetValue = if (playPressed) 0.90f else 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "wavePlayScale"
                    )
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .graphicsLayer {
                                scaleX = playScale
                                scaleY = playScale
                            }
                            .shadow(
                                elevation = 8.dp,
                                shape = CircleShape,
                                spotColor = Color.Black.copy(alpha = 0.35f)
                            )
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(
                                interactionSource = playInteraction,
                                indication = null,
                                onClick = handleWaveClick
                            )
                            .pointerHoverIcon(PointerIcon.Hand),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlayingWave) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Слушать",
                            tint = Color.Black,
                            modifier = Modifier.size(25.dp)
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
// 🎯 ПЛИТКИ BENTO ДЛЯ БЫСТРОГО ДОСТУПА
// ============================================================================

@Composable
private fun BentoPrimaryActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    backdropHazeState: HazeState,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    statusDotColor: Color? = null
) {
    BentoGlassTile(
        backdropHazeState = backdropHazeState,
        isDarkTheme = isDarkTheme,
        onClick = onClick,
        cornerRadius = 18.dp,
        tintColor = accentColor,
        tintAlpha = if (isDarkTheme) 0.18f else 0.12f,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = if (isDarkTheme) 0.24f else 0.16f))
                        .border(0.75.dp, accentColor.copy(alpha = 0.38f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (statusDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(statusDotColor)
                            .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BentoCompactTile(
    title: String,
    icon: ImageVector,
    accentColor: Color,
    backdropHazeState: HazeState,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    statusDotColor: Color? = null
) {
    BentoGlassTile(
        backdropHazeState = backdropHazeState,
        isDarkTheme = isDarkTheme,
        onClick = onClick,
        cornerRadius = 18.dp,
        tintColor = accentColor,
        tintAlpha = if (isDarkTheme) 0.14f else 0.10f,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = if (isDarkTheme) 0.22f else 0.15f))
                        .border(0.75.dp, accentColor.copy(alpha = 0.34f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }

                if (statusDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusDotColor)
                    )
                }
            }

            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// ============================================================================
// 🕒 ПРОДОЛЖИТЬ ВОСПРОИЗВЕДЕНИЕ (OPTICAL GLASS BANNER)
// ============================================================================

@Composable
private fun LiquidResumeSessionCard(
    session: LastPlaybackSession,
    backdropHazeState: HazeState,
    isDarkTheme: Boolean,
    onResume: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentPalette = LocalLiquidAccentPalette.current
    BentoGlassTile(
        backdropHazeState = backdropHazeState,
        isDarkTheme = isDarkTheme,
        onClick = onResume,
        cornerRadius = 18.dp,
        tintColor = accentPalette.primary,
        tintAlpha = if (isDarkTheme) 0.13f else 0.08f,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(accentPalette.tintContainer)
                    .border(0.75.dp, accentPalette.tintBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                    contentDescription = null,
                    tint = accentPalette.primary,
                    modifier = Modifier.size(21.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Продолжить: ${session.title ?: "Последний плейлист"}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!session.lastTrackTitle.isNullOrBlank()) {
                    Text(
                        text = "${session.lastTrackTitle}${if (!session.lastArtistName.isNullOrBlank()) " • ${session.lastArtistName}" else ""}",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(accentPalette.tintContainer)
                    .border(
                        width = 0.75.dp,
                        color = accentPalette.tintBorder,
                        shape = RoundedCornerShape(100.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Слушать",
                        tint = accentPalette.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Слушать",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

// ============================================================================
// ✨ ПЕРСОНАЛЬНЫЕ ПОДБОРКИ («ДЛЯ ВАС СЕГОДНЯ» — ЧИСТЫЕ ПОСТЕРЫ APPLE MUSIC)
// ============================================================================

@Composable
private fun LiquidPersonalPlaylistsSection(
    items: List<PersonalPlaylistItemData>,
    onSelect: (PersonalPlaylistItemData) -> Unit,
    modifier: Modifier = Modifier
) {
    val visibleItems = items.filter { it.playlist?.canOpen == true }
    if (visibleItems.isEmpty()) return
    val listState = rememberLazyListState()

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Для вас сегодня",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        LazyRow(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            items(visibleItems, key = { it.playlist!!.stableKey }) { item ->
                val playlist = item.playlist!!
                val coverBitmap = rememberCoverBitmap(playlist.cover?.uri, size = 300)
                val interactionSource = remember { MutableInteractionSource() }
                val isPressed by interactionSource.collectIsPressedAsState()
                val pressScale by animateFloatAsState(
                    targetValue = if (isPressed) 0.965f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "personalPosterScale"
                )

                Column(
                    modifier = Modifier
                        .width(156.dp)
                        .graphicsLayer {
                            scaleX = pressScale
                            scaleY = pressScale
                        }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = { onSelect(item) }
                        )
                        .pointerHoverIcon(PointerIcon.Hand)
                ) {
                    Box(
                        modifier = Modifier
                            .size(156.dp)
                            .shadow(
                                elevation = 14.dp,
                                shape = RoundedCornerShape(18.dp),
                                spotColor = Color.Black.copy(alpha = 0.42f)
                            )
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        Color(0xFF9D4EDD).copy(alpha = 0.65f),
                                        Color(0xFFFA2D48).copy(alpha = 0.55f)
                                    )
                                )
                            )
                            .border(
                                width = 1.dp,
                                brush = Brush.verticalGradient(
                                    listOf(
                                        Color.White.copy(alpha = 0.42f),
                                        Color.White.copy(alpha = 0.08f)
                                    )
                                ),
                                shape = RoundedCornerShape(18.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (coverBitmap != null) {
                            Image(
                                bitmap = coverBitmap,
                                contentDescription = item.displayTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(42.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = item.displayTitle,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = item.displayDescription,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// ============================================================================
// 📂 МОИ ПАПКИ И ЛОКАЛЬНЫЕ ПЛЕЙЛИСТЫ В СТИЛЕ BENTO LIQUID GLASS
// ============================================================================

@Composable
private fun LiquidLocalLibrarySection(
    localPlaylists: List<LocalPlaylist>,
    customSources: List<CustomMediaSource>,
    backdropHazeState: HazeState,
    isDarkTheme: Boolean,
    onOpenLocalPlaylist: (LocalPlaylist) -> Unit,
    onOpenFolder: (path: String, name: String, src: CustomMediaSource?) -> Unit,
    onAddFolder: () -> Unit,
    onOpenMediaLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentPalette = LocalLiquidAccentPalette.current
    val listState = rememberLazyListState()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Мои папки и плейлисты",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Все >",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = accentPalette.primary
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenMediaLibrary)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        LazyRow(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            items(customSources, key = { it.id }) { src ->
                LiquidLibraryItemCard(
                    title = src.name,
                    subtitle = src.path.substringAfterLast('/').substringAfterLast('\\').ifBlank { "Папка" },
                    icon = Icons.Filled.Folder,
                    accentColor = Color(0xFF38BDF8),
                    backdropHazeState = backdropHazeState,
                    isDarkTheme = isDarkTheme,
                    onClick = { onOpenFolder(src.path, src.name, src) }
                )
            }
            items(localPlaylists, key = { it.id }) { playlist ->
                LiquidLibraryItemCard(
                    title = playlist.title,
                    subtitle = "${playlist.trackPaths.size} треков",
                    icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                    accentColor = Color(0xFFA78BFA),
                    backdropHazeState = backdropHazeState,
                    isDarkTheme = isDarkTheme,
                    onClick = { onOpenLocalPlaylist(playlist) }
                )
            }
            if (isPlatformPickerSupported) {
                item(key = "add_folder_tile") {
                    LiquidLibraryItemCard(
                        title = "Добавить папку",
                        subtitle = "Локальная музыка",
                        icon = Icons.Filled.Add,
                        accentColor = Color(0xFF2DD4BF),
                        backdropHazeState = backdropHazeState,
                        isDarkTheme = isDarkTheme,
                        onClick = onAddFolder
                    )
                }
            }
        }
    }
}

@Composable
private fun LiquidLibraryItemCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    backdropHazeState: HazeState,
    isDarkTheme: Boolean,
    onClick: () -> Unit
) {
    BentoGlassTile(
        backdropHazeState = backdropHazeState,
        isDarkTheme = isDarkTheme,
        onClick = onClick,
        cornerRadius = 18.dp,
        tintColor = accentColor,
        tintAlpha = if (isDarkTheme) 0.14f else 0.09f,
        modifier = Modifier
            .width(146.dp)
            .height(112.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = if (isDarkTheme) 0.22f else 0.15f))
                    .border(0.75.dp, accentColor.copy(alpha = 0.36f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
