package io.github.audiz.ui

import io.github.audiz.getPlatform
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Lyrics
import io.github.audiz.models.TrackLyrics
import io.github.audiz.models.TrackOrigin
import io.github.audiz.player.LocalTrackResolution
import io.github.audiz.ui.dejavu.DejaVuMiniPlayerBar
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.togetherWith
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 📦 Данные состояния нижнего плеера
 */
data class PlayerBarState(
    val trackTitle: String = "Выберите трек",
    val artistName: String = "",
    val trackId: String? = null,
    val artistIds: List<Long> = emptyList(),
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bitrate: Int? = null,
    val audioFormat: String? = null,
    val sampleRateHz: Int? = null,
    val channelCount: Int? = null,
    val volume: Float = 1f,
    val isShuffle: Boolean = false,
    val repeatMode: RepeatMode3 = RepeatMode3.OFF,
    val trackOrigin: TrackOrigin = TrackOrigin.YANDEX_ONLINE,
    val isNextLoading: Boolean = false,
    val isPrevLoading: Boolean = false,
    val isPlayLoading: Boolean = false,
    val isRecordToDisk: Boolean = false,
    val isSavingToDisk: Boolean = false,
    val isSharing: Boolean = false,
    val isFavorite: Boolean = false,
    val isDisliked: Boolean = false,
    val isInPlaylist: Boolean = false,
    val playlistCount: Int = 0,
    val isConfigActive: Boolean = false,
    val isEqualizerActive: Boolean = false,
    val hasTrackCandidate: Boolean = false,
    val isWave: Boolean = false,
    val waveTitle: String? = null,
    val playlistTitle: String? = null,
    val coverUri: String? = null,
    val isMobile: Boolean = false,
    val isQueueOpen: Boolean = false,
    val isDownloadedOrLocal: Boolean = false,
    val designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    val lastTrackChange: io.github.audiz.player.TrackChange? = null,
    val playerSnow: Boolean = false,
    val inkFrameRate: InkFrameRate = InkFrameRate.FPS_60,
    val inkQuality: InkQuality = InkQuality.HIGH,
    val playerBackgroundStyle: PlayerBackgroundStyle = PlayerBackgroundStyle.SILK,
    val isLyricsVisible: Boolean = false,
    val lyrics: TrackLyrics? = null,
    val isLyricsLoading: Boolean = false,
    val lyricsError: String? = null,
    val isSleepTimerActive: Boolean = false,
    val sleepTimerRemainingSeconds: Long = 0L,
    val sleepTimerWaitingForTrackEnd: Boolean = false,
    val activeLocalMatch: LocalTrackResolution? = null,
    val isLocalSubstituted: Boolean = false,
    val isTv: Boolean = false,
    val isStation: Boolean = false,
    val isDesktop: Boolean = false,
    val localOutputIcon: ImageVector? = null,
    val canSeek: Boolean = true,
)

/**
 * ⚡ Действия и колбэки нижнего плеера
 */
data class PlayerBarActions(
    val onVolumeChange: (Float) -> Unit = {},
    val onPlayPause: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onSeek: (Long) -> Unit = {},
    val onToggleShuffle: (() -> Unit)? = null,
    val onToggleRepeat: (() -> Unit)? = null,
    val onNext: (() -> Unit)? = null,
    val onPrev: (() -> Unit)? = null,
    val onSwipePrev: (() -> Unit)? = null,
    val onConfigClick: (() -> Unit)? = null,
    val onToggleRecordToDisk: (() -> Unit)? = null,
    val onShareTrack: (() -> Unit)? = null,
    val onAddToPlaylist: (() -> Unit)? = null,
    val onToggleFavorite: (() -> Unit)? = null,
    val onToggleDislike: (() -> Unit)? = null,
    val onOpenEqualizer: (() -> Unit)? = null,
    val onOpenQueue: (() -> Unit)? = null,
    val onToggleLyrics: (() -> Unit)? = null,
    val onRetryLyrics: (() -> Unit)? = null,
    val onOpenSleepTimer: (() -> Unit)? = null,
    val livePositionProvider: (() -> Long)? = null,
    val positionStateProvider: (() -> Long)? = null,
    val onExpandMobilePlayer: (() -> Unit)? = null,
    val onDragExpandMobilePlayer: ((Float) -> Unit)? = null,
    val onDragExpandEnd: (() -> Unit)? = null,
    val onDragExpandEndWithVelocity: ((Float) -> Unit)? = null,
    val onResetWave: (() -> Unit)? = null,
    val onOpenWaveThemes: (() -> Unit)? = null,
    val onOpenArtist: (() -> Unit)? = null,
    val onOpenAlbum: (() -> Unit)? = null,
    val onSelectTrackSource: (() -> Unit)? = null,
    val onDevices: (() -> Unit)? = null,
)

/**
 * 🎵 Панель аудиоплеера внизу экрана:
 * - На мобильных (iOS / Android): компактный мини-плеер с крупными кнопками 44-48 dp.
 * - На десктопе (Linux, macOS, Windows): полноразмерная панель со всеми регуляторами и возможностью ультракомпактного окна.
 */
@Composable
fun PlayerBar(
    state: PlayerBarState,
    actions: PlayerBarActions,
    modifier: Modifier = Modifier,
    morphProgress: Float = 0f,
    morphProgressProvider: (() -> Float)? = null,
    collapsedTravelPx: Float = 0f
) {
    if (state.isMobile) {
        if (state.designStyle == AppDesignStyle.DEJA_VU) {
            Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                SleepTimerCapsule(state, actions, Modifier) { morphProgressProvider?.invoke() ?: morphProgress }
                DejaVuMiniPlayerBar(
                    state = state,
                    actions = actions,
                    onExpand = { actions.onExpandMobilePlayer?.invoke() },
                    morphProgress = morphProgress,
                    morphProgressProvider = morphProgressProvider,
                    collapsedTravelPx = collapsedTravelPx
                )
            }
        } else {
            LiquidGlassMiniPlayerBar(
                state = state,
                actions = actions,
                onExpand = { actions.onExpandMobilePlayer?.invoke() },
                modifier = modifier,
                morphProgress = morphProgress,
                morphProgressProvider = morphProgressProvider,
                collapsedTravelPx = collapsedTravelPx
            )
        }
    } else {
        DesktopPlayerBar(
            state = state,
            actions = actions,
            modifier = modifier
        )
    }
}

/**
 * 🖥️ Десктопная панель аудиоплеера (сохраняет 100% функционала и компактный вид на ПК)
 */
@Composable
fun DesktopPlayerBar(
    state: PlayerBarState,
    actions: PlayerBarActions,
    modifier: Modifier = Modifier
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableStateOf(0f) }
    val displayPosition = if (isDragging && state.durationMs > 0) (dragProgress * state.durationMs).toLong() else state.currentPositionMs
    val coverBitmap = rememberCoverBitmap(state.coverUri, 200)

    val barContent: @Composable () -> Unit = {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val containerWidth = maxWidth
            val horizontalPadding = if (containerWidth < 240.dp) 4.dp else 16.dp
            Column(
                modifier = Modifier.padding(start = horizontalPadding, end = horizontalPadding, top = 6.dp, bottom = 8.dp)
            ) {
                // 🎵 1. Название трека и исполнитель выше всего остального (на 100% ширины)
                if (containerWidth >= 140.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (coverBitmap != null) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                tonalElevation = 2.dp,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Image(
                                    bitmap = coverBitmap,
                                    contentDescription = "Обложка трека",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        if (state.isPaused) {
                            Icon(
                                imageVector = Icons.Filled.Pause,
                                contentDescription = "Пауза",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        } else if (state.isPlaying) {
                            NowPlayingIndicator(isPlaying = true)
                        } else {
                            ContentTypeIcon(ContentType.TRACK, modifier = Modifier.size(16.dp))
                        }
                        
                        androidx.compose.animation.AnimatedContent(
                            targetState = Pair(state.trackTitle, state.artistName),
                            transitionSpec = {
                                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(400)) togetherWith 
                                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(400))
                            },
                            modifier = Modifier.weight(1f, fill = false)
                        ) { (title, artist) ->
                            val fullTitle = if (artist.isNotBlank()) "$artist — $title" else title
                            BouncingMarqueeText(
                                text = fullTitle,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        val aiStatus = io.github.audiz.ai.rememberTrackAiStatus(state.trackId, state.artistIds)
                        if (aiStatus.hasAny) {
                            AiContentBadge(
                                description = if (aiStatus.isAiTrack && aiStatus.isAiArtist) {
                                    "ИИ-трек и ИИ-исполнитель (Slopless)"
                                } else if (aiStatus.isAiTrack) {
                                    "Трек создан с помощью ИИ (Slopless)"
                                } else {
                                    "ИИ-исполнитель (Slopless)"
                                },
                                compact = true
                            )
                        }
                        val sourceStatus = io.github.audiz.censor.rememberTrackSourceStatus(
                            trackId = state.trackId,
                            title = state.trackTitle,
                            artist = state.artistName,
                            activeLocalMatch = state.activeLocalMatch
                        )
                        if (sourceStatus.hasBadge) {
                            TrackSourceBadge(
                                status = sourceStatus,
                                compact = true,
                                onClick = actions.onSelectTrackSource
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))
                }

                // ⏱ 2. Таймер воспроизведения слева, сохранение на диск и качество справа
                if (containerWidth >= 240.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Таймер воспроизведения и кнопка эквалайзера справа от него
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${formatTime(displayPosition)} / ${formatTime(state.durationMs)}",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )

                            if (actions.onOpenEqualizer != null) {
                                IconButton(
                                    onClick = { actions.onOpenEqualizer.invoke() },
                                    modifier = Modifier
                                        .size(24.dp)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = "Эквалайзер и срезы частот",
                                        tint = if (state.isEqualizerActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            if (actions.onOpenQueue != null) {
                                IconButton(
                                    onClick = { actions.onOpenQueue.invoke() },
                                    modifier = Modifier
                                        .size(24.dp)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                        contentDescription = "Очередь воспроизведения",
                                        tint = if (state.isQueueOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            if (actions.onToggleLyrics != null) {
                                IconButton(
                                    onClick = { actions.onToggleLyrics.invoke() },
                                    modifier = Modifier
                                        .size(24.dp)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                ) {
                                    Icon(
                                        imageVector = if (state.isLyricsVisible) Icons.Filled.Lyrics else Icons.Outlined.Lyrics,
                                        contentDescription = if (state.isLyricsVisible) "Скрыть текст песни" else "Текст песни",
                                        tint = if (state.isLyricsVisible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            if (actions.onOpenSleepTimer != null) {
                                IconButton(
                                    onClick = { actions.onOpenSleepTimer.invoke() },
                                    modifier = Modifier
                                        .size(24.dp)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Bedtime,
                                        contentDescription = "Таймер сна",
                                        tint = if (state.isSleepTimerActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            if (actions.onSelectTrackSource != null && state.hasTrackCandidate && state.trackOrigin != TrackOrigin.LOCAL_FILE) {
                                val desktopSourceStatus = io.github.audiz.censor.rememberTrackSourceStatus(
                                    trackId = state.trackId,
                                    title = state.trackTitle,
                                    artist = state.artistName,
                                    activeLocalMatch = state.activeLocalMatch
                                )
                                IconButton(
                                    onClick = { actions.onSelectTrackSource.invoke() },
                                    modifier = Modifier
                                        .size(24.dp)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoFixHigh,
                                        contentDescription = "Источник воспроизведения",
                                        tint = if (desktopSourceStatus.isOverridden || desktopSourceStatus.hasBadge) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }

                        // Справа: кнопка поделиться + кнопка сохранения на диск (слева от качества) + качество воспроизведения
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (actions.onShareTrack != null) {
                                ShareTrackButton(
                                    isSharing = state.isSharing,
                                    size = 28.dp,
                                    onClick = { actions.onShareTrack.invoke() }
                                )
                            }

                            if (actions.onAddToPlaylist != null) {
                                val canAddToPlaylist = state.hasTrackCandidate || (state.trackTitle.isNotBlank() && state.trackTitle != "Выберите трек")
                                AddToPlaylistPlayerButton(
                                    size = 28.dp,
                                    enabled = canAddToPlaylist,
                                    isInPlaylist = state.isInPlaylist,
                                    playlistCount = state.playlistCount,
                                    onClick = { actions.onAddToPlaylist.invoke() }
                                )
                            }

                            if (actions.onToggleRecordToDisk != null) {
                                RecordToDiskButton(
                                    isSaved = state.isRecordToDisk,
                                    isSaving = state.isSavingToDisk,
                                    size = 28.dp,
                                    onClick = { actions.onToggleRecordToDisk.invoke() }
                                )
                            }

                            if ((state.bitrate != null && state.bitrate > 0) || !state.audioFormat.isNullOrBlank()) {
                                QualityChip(
                                    bitrateKbps = state.bitrate ?: 0,
                                    audioFormat = state.audioFormat,
                                    size = 28.dp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))
                }

                // 🎚 3. Прогресс-бар (Slider с поддержкой плавного перетаскивания)
                if (containerWidth >= 80.dp) {
                    val progress = if (isDragging) {
                        dragProgress
                    } else if (state.durationMs > 0) {
                        (state.currentPositionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    ThinSlider(
                        value = progress,
                        onValueChange = { newProgress ->
                            isDragging = true
                            dragProgress = newProgress
                        },
                        onValueChangeFinished = { finalFraction ->
                            if (state.durationMs > 0) {
                                actions.onSeek((finalFraction * state.durationMs).toLong())
                            }
                            isDragging = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        barHeight = 5.dp,
                        touchTargetHeight = 14.dp
                    )

                    Spacer(modifier = Modifier.height(4.dp))
                }

                // 🔘 4. Нижняя строка: Повтор (слева при наличии), Кнопки управления (по центру), Громкость (в правом углу)
                val centerSpacing = if (containerWidth < 360.dp) 3.dp else 6.dp
                val standardButtonSize = if (containerWidth < 240.dp) 28.dp else 36.dp
                val showSideControls = containerWidth >= 460.dp

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (showSideControls) Arrangement.SpaceBetween else Arrangement.Center
                ) {
                    // Слева: симметричный слот с кнопкой повтора (скрыта в Моей Волне)
                    if (showSideControls) {
                        Box(
                            modifier = Modifier.weight(1f, fill = false),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (!state.isWave && actions.onToggleRepeat != null) {
                                RepeatButton(
                                    mode = state.repeatMode,
                                    size = standardButtonSize,
                                    onClick = { actions.onToggleRepeat.invoke() }
                                )
                            } else {
                                Spacer(modifier = Modifier.size(standardButtonSize))
                            }
                        }
                    }

                    // По центру: Кнопки управления (Shuffle, Repeat на узких экранах, Prev, Play/Pause, Next, Settings, Dislike, Like)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(centerSpacing)
                    ) {
                        if (!state.isWave && containerWidth >= 300.dp) {
                            GhostIconButton(
                                icon = Icons.Filled.Shuffle,
                                contentDescription = "Shuffle",
                                size = standardButtonSize,
                                contentColor = if (state.isShuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                onClick = { actions.onToggleShuffle?.invoke() }
                            )
                            if (!showSideControls && actions.onToggleRepeat != null && containerWidth >= 340.dp) {
                                RepeatButton(
                                    mode = state.repeatMode,
                                    size = standardButtonSize,
                                    onClick = { actions.onToggleRepeat.invoke() }
                                )
                            }
                        }

                        if (containerWidth >= 180.dp) {
                            OutlineIconButton(
                                icon = Icons.Filled.SkipPrevious,
                                contentDescription = "Previous",
                                size = standardButtonSize,
                                isLoading = state.isPrevLoading,
                                onClick = { actions.onPrev?.invoke() }
                            )
                        }

                        FilledIconButton(
                            icon = if (state.isPlaying && !state.isPaused) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPlaying && !state.isPaused) "Pause" else "Play",
                            size = if (containerWidth < 120.dp) 32.dp else 52.dp,
                            isLoading = state.isPlayLoading,
                            onClick = actions.onPlayPause
                        )

                        if (containerWidth >= 180.dp) {
                            OutlineIconButton(
                                icon = Icons.Filled.SkipNext,
                                contentDescription = "Next",
                                size = standardButtonSize,
                                isLoading = state.isNextLoading,
                                onClick = { actions.onNext?.invoke() }
                            )
                        }

                        if (containerWidth >= 340.dp) {
                            if (actions.onDevices != null) {
                                OutlineIconButton(
                                    icon = if (state.isDesktop) Icons.Filled.Computer else if (state.isStation) Icons.Filled.Speaker else Icons.Filled.Tv,
                                    contentDescription = "Устройства воспроизведения",
                                    size = standardButtonSize,
                                    onClick = actions.onDevices
                                )
                            }
                            OutlineIconButton(
                                icon = Icons.Filled.Settings,
                                contentDescription = "Settings",
                                size = standardButtonSize,
                                borderColor = if (state.isConfigActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                contentColor = if (state.isConfigActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = if (state.isConfigActive) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), CircleShape) else Modifier,
                                onClick = { actions.onConfigClick?.invoke() }
                            )
                        }

                        if (containerWidth >= 380.dp) {
                            if (state.trackOrigin != TrackOrigin.LOCAL_FILE) {
                                DislikeButton(
                                    isDisliked = state.isDisliked,
                                    size = standardButtonSize,
                                    onClick = { actions.onToggleDislike?.invoke() }
                                )
                            }
                            FavoriteButton(
                                isFavorite = state.isFavorite,
                                size = standardButtonSize,
                                onClick = { actions.onToggleFavorite?.invoke() }
                            )
                        }
                    }

                    // В правом углу: Регулятор громкости
                    if (showSideControls) {
                        Box(
                            modifier = Modifier.weight(1f, fill = false),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            DesktopVolumeControl(
                                volume = state.volume,
                                onVolumeChange = actions.onVolumeChange,
                                buttonSize = standardButtonSize
                            )
                        }
                    }
                }
            }
        }
    }

    GlassBox(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        style = GlassStyle.FLOATING_ISLAND,
        useHaze = true
    ) {
        barContent()
    }
}

internal fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = (totalSeconds % 60).toString().padStart(2, '0')
    return "$minutes:$seconds"
}
