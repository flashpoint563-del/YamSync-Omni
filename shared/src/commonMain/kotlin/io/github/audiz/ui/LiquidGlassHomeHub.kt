package io.github.audiz.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.audiz.SearchViewModel
import io.github.audiz.TracksListOrigin
import io.github.audiz.isPlatformPickerSupported
import io.github.audiz.models.CustomMediaSource
import io.github.audiz.models.LastPlaybackSession
import io.github.audiz.models.LocalPlaylist
import io.github.audiz.models.PersonalPlaylistItemData
import io.github.audiz.pickDirectory
import io.github.audiz.sync.YamSyncConnectionState

/**
 * 🍏 Главный экран в стиле Apple Music (Liquid Glass):
 * - Крупный заголовок «Главная» (Large Title) в эстетике iOS.
 * - Вертикальный герой-постер «Моя Волна» (Featured Card) с сочным градиентом и воспроизведением.
 * - Чистые постеры персональных подборок без тяжелых серых контейнеров вокруг.
 * - Минималистичные стеклянные капсулы быстрого доступа.
 * - Чистый, воздушный лейаут с сохранением всех 100% функций.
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
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        // ==================================================
        // 1. ЗАГОЛОВОК СТРАНИЦЫ (iOS LARGE TITLE)
        // ==================================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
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

        // ==================================================
        // 2. ВЕРТИКАЛЬНЫЕ ГЕРОЙ-ПОСТЕРЫ: «МОЯ ВОЛНА» (FEATURED HERO CARDS)
        // ==================================================
        LiquidWaveHeroSection(
            viewModel = viewModel,
            modifier = Modifier.fillMaxWidth()
        )

        // ==================================================
        // 3. СЕКЦИЯ: БЫСТРЫЙ ДОСТУП (СТЕКЛЯННЫЕ КАПСУЛЫ)
        // ==================================================
        LiquidQuickAccessSection(
            viewModel = viewModel,
            onOpenMediaLibrary = onOpenMediaLibrary,
            onOpenDevices = onOpenDevices,
            modifier = Modifier.fillMaxWidth()
        )

        // ==================================================
        // 4. ПРОДОЛЖИТЬ ВОСПРОИЗВЕДЕНИЕ (ЕСЛИ ЕСТЬ СЕССИЯ)
        // ==================================================
        val lastSession = viewModel.playbackSessionManager.currentSession
        if (lastSession != null && !viewModel.playerIsPlaying) {
            LiquidResumeSessionCard(
                session = lastSession,
                onResume = { viewModel.resumeLastSession(lastSession) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // ==================================================
        // 5. ПЕРСОНАЛЬНЫЕ ПОДБОРКИ (ЧИСТЫЕ ПОСТЕРЫ APPLE MUSIC)
        // ==================================================
        if (viewModel.personalPlaylists.isNotEmpty()) {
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
                modifier = Modifier.fillMaxWidth()
            )
        }

        // ==================================================
        // 6. МОИ ПАПКИ И ЛОКАЛЬНЫЕ ПЛЕЙЛИСТЫ
        // ==================================================
        if (viewModel.localPlaylists.isNotEmpty() || viewModel.customMediaSources.isNotEmpty() || isPlatformPickerSupported) {
            LiquidLocalLibrarySection(
                localPlaylists = viewModel.localPlaylists,
                customSources = viewModel.customMediaSources,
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
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

// ============================================================================
// 🌊 ГЕРОЙ-ПОСТЕР «МОЯ ВОЛНА» (FEATURED HERO POSTER)
// ============================================================================

@Composable
private fun LiquidWaveHeroSection(
    viewModel: SearchViewModel,
    modifier: Modifier = Modifier
) {
    var showThemes by remember { mutableStateOf(false) }
    val isPlayingWave = viewModel.isWaveMode && viewModel.playerIsPlaying && !viewModel.playerIsPaused
    val isWaveActive = viewModel.isWaveMode && (viewModel.playerIsPlaying || viewModel.playerIsPaused)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Подборка для вас",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Все темы >",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = LiquidGlassTokens.LiquidAccentPink
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showThemes = true }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        val handleWaveClick = {
            if (isWaveActive) {
                viewModel.togglePlayPauseWave()
            } else {
                viewModel.selectWaveTheme()
            }
        }

        // Крупный вертикальный постер «Моя Волна» в стиле Apple Music Featured Card
        GlassBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp),
            shape = RoundedCornerShape(22.dp),
            style = GlassStyle.FLOATING_ISLAND,
            tintColor = Color(0xFFFA2D48),
            interactivePress = true,
            onClick = handleWaveClick
        ) {
            // Атмосферный градиент-подложка Apple Music Fluid Mesh
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFFFA2D48).copy(alpha = 0.90f),
                                Color(0xFFE11D48).copy(alpha = 0.85f),
                                Color(0xFF7C3AED).copy(alpha = 0.80f),
                                Color(0xFF2563EB).copy(alpha = 0.75f)
                            )
                        )
                    )
            )
            // Внутренний оверлей с контентом и кнопкой
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Верхний ряд: Бейдж «Яндекс Музыка» + Индикатор волны
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(100.dp),
                        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.3f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Waves,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "МОЯ ВОЛНА",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    fontSize = 10.sp
                                ),
                                color = Color.White
                            )
                        }
                    }

                    if (viewModel.isWaveLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    }
                }

                // Нижний блок: Крупный текст и большая круглая кнопка Play
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Бесконечный поток",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 23.sp,
                                color = Color.White
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Персональный микс треков под ваш музыкальный вкус",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Круглая кнопка Play/Pause в стиле Glass Material
                    GlassBox(
                        modifier = Modifier.size(54.dp),
                        shape = CircleShape,
                        style = GlassStyle.FLOATING_ISLAND,
                        borderWidth = 1.dp,
                        tintColor = Color.White,
                        interactivePress = true,
                        onClick = handleWaveClick
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlayingWave) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = "Слушать",
                                tint = Color.Black,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showThemes) {
        WaveThemesDialog(viewModel = viewModel, onDismiss = { showThemes = false })
    }
}

// ============================================================================
// ⚡ СЕКЦИЯ БЫСТРОГО ДОСТУПА: МИНИМАЛИСТИЧНЫЕ СТЕКЛЯННЫЕ КАПСУЛЫ
// ============================================================================

@Composable
private fun LiquidQuickAccessSection(
    viewModel: SearchViewModel,
    onOpenMediaLibrary: () -> Unit,
    onOpenDevices: () -> Unit,
    modifier: Modifier = Modifier
) {
    val syncState = viewModel.yamSyncManager.connectionState
    val devicesStatusColor = when (syncState) {
        is YamSyncConnectionState.Connected, is YamSyncConnectionState.Syncing -> Color(0xFF2DD881)
        is YamSyncConnectionState.Hosting, is YamSyncConnectionState.Connecting -> Color(0xFFF59E0B)
        is YamSyncConnectionState.Disconnected -> Color.White.copy(alpha = 0.35f)
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Быстрый доступ",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        // Ряд 1: Скачанное + Мне нравится
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LiquidGlassPillButton(
                title = "Скачанное",
                icon = Icons.Filled.Download,
                iconTint = Color(0xFF10B981),
                onClick = { viewModel.loadDownloadedTracksPlaylist() },
                modifier = Modifier.weight(1f)
            )
            LiquidGlassPillButton(
                title = "Мне нравится",
                icon = Icons.Filled.Favorite,
                iconTint = LiquidGlassTokens.LiquidAccentPink,
                onClick = { viewModel.loadLikesPlaylist() },
                modifier = Modifier.weight(1f)
            )
        }

        // Ряд 2: Медиатека + История
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LiquidGlassPillButton(
                title = "Медиатека",
                icon = Icons.Filled.LibraryMusic,
                iconTint = Color(0xFF38BDF8),
                onClick = onOpenMediaLibrary,
                modifier = Modifier.weight(1f)
            )
            LiquidGlassPillButton(
                title = "История",
                icon = Icons.Filled.History,
                iconTint = Color(0xFFF59E0B),
                onClick = { viewModel.loadHistory() },
                modifier = Modifier.weight(1f)
            )
        }

        // Ряд 3: Устройства YamSync
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LiquidGlassPillButton(
                title = "Устройства YamSync",
                icon = Icons.Filled.Devices,
                iconTint = Color(0xFF2DD4BF),
                statusDotColor = devicesStatusColor,
                onClick = onOpenDevices,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun LiquidGlassPillButton(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    statusDotColor: Color? = null
) {
    GlassBox(
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(14.dp),
        style = GlassStyle.REGULAR,
        interactivePress = true,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (statusDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusDotColor)
                )
            }
        }
    }
}

// ============================================================================
// 🕒 ПРОДОЛЖИТЬ ВОСПРОИЗВЕДЕНИЕ (APPLE MUSIC RECENTS BANNER)
// ============================================================================

@Composable
private fun LiquidResumeSessionCard(
    session: LastPlaybackSession,
    onResume: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassBox(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        style = GlassStyle.REGULAR,
        interactivePress = true,
        onClick = onResume
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(LiquidGlassTokens.LiquidAccentPink.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                    contentDescription = null,
                    tint = LiquidGlassTokens.LiquidAccentPink,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Продолжить: ${session.title ?: "Последний плейлист"}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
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
                    .background(LiquidGlassTokens.LiquidAccentPink.copy(alpha = 0.20f))
                    .border(
                        width = 0.75.dp,
                        color = LiquidGlassTokens.LiquidAccentPink.copy(alpha = 0.45f),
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
                        tint = LiquidGlassTokens.LiquidAccentPink,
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
// ✨ ПЕРСОНАЛЬНЫЕ ПОДБОРКИ (ЧИСТЫЕ ПОСТЕРЫ APPLE MUSIC БЕЗ СЕРЫХ РАМОК)
// ============================================================================

@Composable
private fun LiquidPersonalPlaylistsSection(
    items: List<PersonalPlaylistItemData>,
    onSelect: (PersonalPlaylistItemData) -> Unit,
    modifier: Modifier = Modifier
) {
    val visibleItems = items.filter { it.playlist?.canOpen == true }
    val listState = rememberLazyListState()

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Вы недавно слушали",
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

                Column(
                    modifier = Modifier
                        .width(155.dp)
                        .clickable { onSelect(item) }
                        .pointerHoverIcon(PointerIcon.Hand)
                ) {
                    // ЧИСТАЯ ОБЛОЖКА БЕЗ СЕРОЙ РАМКИ ВОКРУГ
                    Box(
                        modifier = Modifier
                            .size(155.dp)
                            .shadow(elevation = 12.dp, shape = RoundedCornerShape(16.dp), spotColor = Color.Black.copy(alpha = 0.45f))
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        Color(0xFF9D4EDD).copy(alpha = 0.6f),
                                        Color(0xFFFA2D48).copy(alpha = 0.5f)
                                    )
                                )
                            )
                            .border(
                                width = 1.dp,
                                brush = Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.05f))
                                ),
                                shape = RoundedCornerShape(16.dp)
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
// 📂 МОИ ПАПКИ И ЛОКАЛЬНЫЕ ПЛЕЙЛИСТЫ В СТИЛЕ APPLE MUSIC
// ============================================================================

@Composable
private fun LiquidLocalLibrarySection(
    localPlaylists: List<LocalPlaylist>,
    customSources: List<CustomMediaSource>,
    onOpenLocalPlaylist: (LocalPlaylist) -> Unit,
    onOpenFolder: (path: String, name: String, src: CustomMediaSource?) -> Unit,
    onAddFolder: () -> Unit,
    onOpenMediaLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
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
                    color = LiquidGlassTokens.LiquidAccentPink
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenMediaLibrary)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        // Горизонтальный скролл карточек папок/плейлистов
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            items(customSources, key = { it.id }) { src ->
                LiquidFolderCard(
                    title = src.name,
                    subtitle = src.path.substringAfterLast('/').ifBlank { "Папка" },
                    onClick = { onOpenFolder(src.path, src.name, src) }
                )
            }
            items(localPlaylists, key = { it.id }) { playlist ->
                LiquidPlaylistCard(
                    title = playlist.title,
                    subtitle = "${playlist.trackPaths.size} треков",
                    onClick = { onOpenLocalPlaylist(playlist) }
                )
            }
        }
    }
}

@Composable
private fun LiquidFolderCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    GlassBox(
        modifier = Modifier
            .width(140.dp)
            .height(110.dp),
        shape = RoundedCornerShape(16.dp),
        style = GlassStyle.REGULAR,
        tintColor = Color(0xFF38BDF8).copy(alpha = 0.20f),
        interactivePress = true,
        onClick = onClick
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
                    .background(Color(0xFF38BDF8).copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Folder,
                    contentDescription = null,
                    tint = Color(0xFF38BDF8),
                    modifier = Modifier.size(20.dp)
                )
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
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

@Composable
private fun LiquidPlaylistCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    GlassBox(
        modifier = Modifier
            .width(140.dp)
            .height(110.dp),
        shape = RoundedCornerShape(16.dp),
        style = GlassStyle.REGULAR,
        tintColor = Color(0xFFA78BFA).copy(alpha = 0.20f),
        interactivePress = true,
        onClick = onClick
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
                    .background(Color(0xFFA78BFA).copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                    contentDescription = null,
                    tint = Color(0xFFA78BFA),
                    modifier = Modifier.size(20.dp)
                )
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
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
