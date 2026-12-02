package io.github.audiz.ui.dejavu

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import io.github.audiz.ui.WaveThemesDialog
import io.github.audiz.ui.rememberCoverBitmap

/**
 * 🎛️ Главный экран-хаб приложения в стиле "Deja Vu" (Winamp Rack):
 * - Рельефное тёмно-индиго шасси без размытия, золотистые рёбра заголовков, чёрные LCD-экраны.
 * - Крупные тактильные 3D-кнопки (≥ 44 dp) и адаптивная сетка для смартфонов и широких экранов.
 */
@Composable
fun DejaVuHomeHub(
    viewModel: SearchViewModel,
    onOpenMediaLibrary: () -> Unit,
    onOpenDevices: () -> Unit,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 120.dp,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    var showThemes by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DejaVuColors.ChassisDeep)
            .verticalScroll(scrollState)
            .padding(top = topPadding, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Заголовок-плашка главного экрана
        WinampPanel(modifier = Modifier.fillMaxWidth(), bevelWidth = 1.5.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WinampLedDot(
                        active = viewModel.playerIsPlaying && !viewModel.playerIsPaused,
                        size = 7.dp
                    )
                    Text(
                        text = "WINAMP HOME // ГЛАВНАЯ",
                        style = DejaVuTypography.TitleBar,
                        color = DejaVuColors.TitleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = if (viewModel.isWaveMode) "WAVE MODE" else "READY",
                    style = DejaVuTypography.LcdBadge,
                    color = if (viewModel.isWaveMode) DejaVuColors.LcdGreenBright else DejaVuColors.LcdAmber
                )
            }
        }

        // 2. Модуль «Моя Волна» + сетка быстрого доступа
        DejaVuWaveAndQuickSection(
            viewModel = viewModel,
            onOpenMediaLibrary = onOpenMediaLibrary,
            onOpenDevices = onOpenDevices,
            onOpenThemes = { showThemes = true },
            modifier = Modifier.fillMaxWidth()
        )

        // 3. Модуль «Продолжить воспроизведение»
        val lastSession = viewModel.playbackSessionManager.currentSession
        if (lastSession != null && !viewModel.playerIsPlaying) {
            DejaVuResumeSessionCard(
                session = lastSession,
                onResume = { viewModel.resumeLastSession(lastSession) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 4. Персональные подборки «Для вас сегодня»
        if (viewModel.personalPlaylists.isNotEmpty()) {
            DejaVuPersonalPlaylistsSection(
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

        // 5. Мои папки и локальные плейлисты
        if (viewModel.localPlaylists.isNotEmpty() || viewModel.customMediaSources.isNotEmpty() || isPlatformPickerSupported) {
            DejaVuLocalLibrarySection(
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

    if (showThemes) {
        WaveThemesDialog(viewModel = viewModel, onDismiss = { showThemes = false })
    }
}

@Composable
private fun DejaVuWaveAndQuickSection(
    viewModel: SearchViewModel,
    onOpenMediaLibrary: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenThemes: () -> Unit,
    modifier: Modifier = Modifier
) {
    val syncState = viewModel.yamSyncManager.connectionState
    val (devicesLedActive, devicesLedColor, devicesSubtitle) = when (syncState) {
        is YamSyncConnectionState.Connected -> Triple(true, DejaVuColors.LcdGreenBright, syncState.peer.name)
        is YamSyncConnectionState.Syncing -> Triple(true, DejaVuColors.LcdCyan, "Синхр...")
        is YamSyncConnectionState.Hosting -> Triple(true, DejaVuColors.LcdAmber, "Ожидание")
        is YamSyncConnectionState.Connecting -> Triple(true, DejaVuColors.LcdAmber, "Связь...")
        is YamSyncConnectionState.Disconnected -> Triple(false, DejaVuColors.LedOff, "Устройства")
    }

    val likesCount = viewModel.likedTrackIds.size
    val likesSubtitle = if (likesCount > 0) "$likesCount треков" else "Любимые"

    BoxWithConstraints(modifier = modifier) {
        val isWide = maxWidth >= 680.dp

        if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DejaVuWaveHeroModule(
                    viewModel = viewModel,
                    onOpenThemes = onOpenThemes,
                    modifier = Modifier
                        .weight(1.38f)
                        .fillMaxHeight()
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DejaVuQuickActionTile(
                        title = "МНЕ НРАВИТСЯ",
                        subtitle = likesSubtitle,
                        icon = Icons.Filled.Favorite,
                        accentColor = DejaVuColors.LcdRed,
                        onClick = { viewModel.loadLikesPlaylist() },
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )
                    DejaVuQuickActionTile(
                        title = "СКАЧАННОЕ",
                        subtitle = "Офлайн-треки",
                        icon = Icons.Filled.Download,
                        accentColor = DejaVuColors.LcdGreenBright,
                        onClick = { viewModel.loadDownloadedTracksPlaylist() },
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1.05f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DejaVuQuickCompactTile(
                            title = "МЕДИАТЕКА",
                            icon = Icons.Filled.LibraryMusic,
                            accentColor = DejaVuColors.LcdCyan,
                            onClick = onOpenMediaLibrary,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        DejaVuQuickCompactTile(
                            title = "ИСТОРИЯ",
                            icon = Icons.Filled.History,
                            accentColor = DejaVuColors.LcdAmber,
                            onClick = { viewModel.loadHistory() },
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                    DejaVuQuickActionTile(
                        title = "YAMSYNC",
                        subtitle = devicesSubtitle,
                        icon = Icons.Filled.Devices,
                        accentColor = DejaVuColors.LcdCyan,
                        ledActive = devicesLedActive,
                        ledColor = devicesLedColor,
                        onClick = onOpenDevices,
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DejaVuWaveHeroModule(
                    viewModel = viewModel,
                    onOpenThemes = onOpenThemes,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DejaVuQuickActionTile(
                        title = "МНЕ НРАВИТСЯ",
                        subtitle = likesSubtitle,
                        icon = Icons.Filled.Favorite,
                        accentColor = DejaVuColors.LcdRed,
                        onClick = { viewModel.loadLikesPlaylist() },
                        modifier = Modifier.weight(1f)
                    )
                    DejaVuQuickActionTile(
                        title = "СКАЧАННОЕ",
                        subtitle = "Офлайн-треки",
                        icon = Icons.Filled.Download,
                        accentColor = DejaVuColors.LcdGreenBright,
                        onClick = { viewModel.loadDownloadedTracksPlaylist() },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DejaVuQuickCompactTile(
                        title = "МЕДИАТЕКА",
                        icon = Icons.Filled.LibraryMusic,
                        accentColor = DejaVuColors.LcdCyan,
                        onClick = onOpenMediaLibrary,
                        modifier = Modifier.weight(1f)
                    )
                    DejaVuQuickCompactTile(
                        title = "ИСТОРИЯ",
                        icon = Icons.Filled.History,
                        accentColor = DejaVuColors.LcdAmber,
                        onClick = { viewModel.loadHistory() },
                        modifier = Modifier.weight(1f)
                    )
                    DejaVuQuickCompactTile(
                        title = "YAMSYNC",
                        subtitle = if (syncState !is YamSyncConnectionState.Disconnected) devicesSubtitle else null,
                        icon = Icons.Filled.Devices,
                        accentColor = DejaVuColors.LcdCyan,
                        ledActive = devicesLedActive,
                        ledColor = devicesLedColor,
                        onClick = onOpenDevices,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DejaVuWaveHeroModule(
    viewModel: SearchViewModel,
    onOpenThemes: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPlayingWave = viewModel.isWaveMode && viewModel.playerIsPlaying && !viewModel.playerIsPaused
    val isWaveActive = viewModel.isWaveMode && (viewModel.playerIsPlaying || viewModel.playerIsPaused)
    val activeTrack = viewModel.activeWaveTrack
    val waveCoverUri = if (isWaveActive) (activeTrack?.effectiveCoverUri ?: viewModel.playerCoverUri) else null
    val waveCoverBitmap = rememberCoverBitmap(waveCoverUri, size = 240)

    val handleWaveClick = {
        if (isWaveActive) {
            viewModel.togglePlayPauseWave()
        } else {
            viewModel.selectWaveTheme()
        }
    }

    val waveTitle = if (isWaveActive && !viewModel.currentWaveTitle.isNullOrBlank()) {
        viewModel.currentWaveTitle!!.uppercase()
    } else {
        "МОЯ ВОЛНА"
    }

    val lcdTickerText = if (isWaveActive && activeTrack != null) {
        val artists = activeTrack.artists.joinToString { it.name }
        if (artists.isNotBlank()) "$artists - ${activeTrack.title}" else activeTrack.title
    } else {
        "МОЯ ВОЛНА // БЕСКОНЕЧНЫЙ ПЕРСОНАЛЬНЫЙ ПОТОК"
    }

    WinampPanel(modifier = modifier, bevelWidth = 1.5.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            WinampTitleBar(
                title = waveTitle,
                trailingContent = if (viewModel.isWaveLoading) {
                    {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = DejaVuColors.LcdAmber,
                            strokeWidth = 1.5.dp
                        )
                    }
                } else null
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Центральный LCD-блок волны (обложка + спектр + строка трека)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Квадратная рамка обложки
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .winampInsetLcd(bevelWidth = 1.5.dp, showDotGrid = false)
                            .clickable(role = Role.Button, onClick = handleWaveClick)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .padding(2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (waveCoverBitmap != null) {
                            Image(
                                bitmap = waveCoverBitmap,
                                contentDescription = waveTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Waves,
                                contentDescription = null,
                                tint = DejaVuColors.LcdGreenBright,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        WinampSpectrumAnalyzer(
                            isPlaying = isPlayingWave,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp),
                            onClick = handleWaveClick
                        )

                        WinampMarqueeLcd(
                            text = lcdTickerText,
                            durationText = if (isWaveActive && activeTrack != null && activeTrack.durationMs > 0L) {
                                formatWinampTime(activeTrack.durationMs)
                            } else null,
                            onClick = handleWaveClick
                        )
                    }
                }

                // Сенсорная транспортная полоса волны
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WinampSilverButton(
                        onClick = handleWaveClick,
                        modifier = Modifier.weight(1.25f)
                    ) {
                        Icon(
                            imageVector = if (isPlayingWave) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlayingWave) "Пауза" else "Слушать",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isPlayingWave) "PAUSE" else "PLAY")
                    }

                    if (isWaveActive) {
                        WinampSilverButton(
                            onClick = { viewModel.playNextTrack() },
                            modifier = Modifier.widthIn(min = 52.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SkipNext,
                                contentDescription = "Следующий трек Волны",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    WinampChassisButton(
                        onClick = onOpenThemes,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("ВСЕ ТЕМЫ")
                        Spacer(modifier = Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DejaVuQuickActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ledActive: Boolean? = null,
    ledColor: Color = accentColor
) {
    WinampChassisButton(
        onClick = onClick,
        minHeight = 64.dp,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .winampInsetLcd(
                        bevelWidth = 1.dp,
                        backgroundColor = DejaVuColors.LcdBackground,
                        showDotGrid = false
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(17.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = DejaVuTypography.ButtonLabel.copy(fontSize = 10.5.sp),
                    color = DejaVuColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = DejaVuTypography.LcdBadge.copy(
                        fontWeight = FontWeight.Normal,
                        fontSize = 10.sp
                    ),
                    color = DejaVuColors.LcdGreenMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (ledActive != null) {
                WinampLedDot(
                    active = ledActive,
                    activeColor = ledColor,
                    size = 7.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = DejaVuColors.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun DejaVuQuickCompactTile(
    title: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    ledActive: Boolean? = null,
    ledColor: Color = accentColor
) {
    WinampChassisButton(
        onClick = onClick,
        minHeight = 68.dp,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .winampInsetLcd(
                            bevelWidth = 1.dp,
                            backgroundColor = DejaVuColors.LcdBackground,
                            showDotGrid = false
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (ledActive != null) {
                    WinampLedDot(
                        active = ledActive,
                        activeColor = ledColor,
                        size = 6.dp
                    )
                }
            }

            Text(
                text = title,
                style = DejaVuTypography.ButtonLabel.copy(fontSize = 9.5.sp),
                color = DejaVuColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = DejaVuTypography.LcdBadge.copy(
                        fontWeight = FontWeight.Normal,
                        fontSize = 9.sp
                    ),
                    color = DejaVuColors.LcdGreenMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DejaVuResumeSessionCard(
    session: LastPlaybackSession,
    onResume: () -> Unit,
    modifier: Modifier = Modifier
) {
    WinampPanel(modifier = modifier, bevelWidth = 1.5.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            WinampTitleBar(title = "RESUME SESSION // ПРОДОЛЖИТЬ")

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onResume)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WinampLcdBox(
                    modifier = Modifier.weight(1f),
                    showDotGrid = false
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = session.title ?: "Последний плейлист",
                            style = DejaVuTypography.LcdTicker,
                            color = DejaVuColors.LcdAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!session.lastTrackTitle.isNullOrBlank()) {
                            Text(
                                text = "${session.lastTrackTitle}${if (!session.lastArtistName.isNullOrBlank()) " — ${session.lastArtistName}" else ""}",
                                style = DejaVuTypography.LcdBadge.copy(fontWeight = FontWeight.Normal),
                                color = DejaVuColors.LcdGreenBright,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                WinampSilverButton(
                    onClick = onResume,
                    minHeight = 44.dp
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Слушать",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("PLAY")
                }
            }
        }
    }
}

@Composable
private fun DejaVuPersonalPlaylistsSection(
    items: List<PersonalPlaylistItemData>,
    onSelect: (PersonalPlaylistItemData) -> Unit,
    modifier: Modifier = Modifier
) {
    val visibleItems = items.filter { it.playlist?.canOpen == true }
    if (visibleItems.isEmpty()) return
    val listState = rememberLazyListState()

    WinampPanel(modifier = modifier, bevelWidth = 1.5.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            WinampTitleBar(title = "FOR YOU // ПОДБОРКИ ДНЯ")

            LazyRow(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                items(visibleItems, key = { it.playlist!!.stableKey }) { item ->
                    val playlist = item.playlist!!
                    val coverBitmap = rememberCoverBitmap(playlist.cover?.uri, size = 260)

                    Column(
                        modifier = Modifier
                            .width(138.dp)
                            .clip(DejaVuShapes.ControlShape)
                            .winampOutsetBevel(
                                bevelWidth = 1.5.dp,
                                surfaceColor = DejaVuColors.ChassisElevated
                            )
                            .clickable(role = Role.Button) { onSelect(item) }
                            .pointerHoverIcon(PointerIcon.Hand)
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .winampInsetLcd(bevelWidth = 1.dp, showDotGrid = false)
                                .padding(2.dp),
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
                                    tint = DejaVuColors.LcdAmber,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = item.displayTitle,
                                style = DejaVuTypography.PlaylistRow.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = DejaVuColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.displayDescription,
                                style = DejaVuTypography.LcdBadge.copy(
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 10.sp
                                ),
                                color = DejaVuColors.LcdGreenMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DejaVuLocalLibrarySection(
    localPlaylists: List<LocalPlaylist>,
    customSources: List<CustomMediaSource>,
    onOpenLocalPlaylist: (LocalPlaylist) -> Unit,
    onOpenFolder: (path: String, name: String, src: CustomMediaSource?) -> Unit,
    onAddFolder: () -> Unit,
    onOpenMediaLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()

    WinampPanel(modifier = modifier, bevelWidth = 1.5.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            WinampTitleBar(
                title = "WINAMP LIBRARY // ПАПКИ",
                trailingContent = {
                    Text(
                        text = "ВСЕ >",
                        style = DejaVuTypography.LcdBadge,
                        color = DejaVuColors.LcdAmber,
                        modifier = Modifier
                            .clip(DejaVuShapes.ControlShape)
                            .border(0.75.dp, DejaVuColors.BevelLight, DejaVuShapes.ControlShape)
                            .clickable(role = Role.Button, onClick = onOpenMediaLibrary)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            )

            LazyRow(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                items(customSources, key = { it.id }) { src ->
                    DejaVuLibraryItemCard(
                        title = src.name,
                        subtitle = src.path.substringAfterLast('/').substringAfterLast('\\').ifBlank { "Папка" },
                        icon = Icons.Filled.Folder,
                        accentColor = DejaVuColors.LcdAmber,
                        onClick = { onOpenFolder(src.path, src.name, src) }
                    )
                }
                items(localPlaylists, key = { it.id }) { playlist ->
                    DejaVuLibraryItemCard(
                        title = playlist.title,
                        subtitle = "${playlist.trackPaths.size} треков",
                        icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                        accentColor = DejaVuColors.LcdGreenBright,
                        onClick = { onOpenLocalPlaylist(playlist) }
                    )
                }
                if (isPlatformPickerSupported) {
                    item(key = "add_folder_tile") {
                        DejaVuLibraryItemCard(
                            title = "+ ПАПКА",
                            subtitle = "Добавить",
                            icon = Icons.Filled.Add,
                            accentColor = DejaVuColors.LcdCyan,
                            onClick = onAddFolder
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DejaVuLibraryItemCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit
) {
    WinampChassisButton(
        onClick = onClick,
        minHeight = 90.dp,
        contentPadding = PaddingValues(8.dp),
        modifier = Modifier.width(136.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .winampInsetLcd(
                        bevelWidth = 1.dp,
                        backgroundColor = DejaVuColors.LcdBackground,
                        showDotGrid = false
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(17.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = DejaVuTypography.PlaylistRow.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = DejaVuColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = DejaVuTypography.LcdBadge.copy(
                        fontWeight = FontWeight.Normal,
                        fontSize = 10.sp
                    ),
                    color = DejaVuColors.LcdGreenMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
