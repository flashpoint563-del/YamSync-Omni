package io.github.audiz.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import io.github.audiz.ui.dejavu.DejaVuColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import io.github.audiz.api.Station
import io.github.audiz.api.StationDirectory
import io.github.audiz.api.SpeakerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VolumeUp
import kotlin.math.roundToInt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.audiz.api.TvCommand
import io.github.audiz.SearchViewModel
import io.github.audiz.api.YnisonSnapshot
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.effectiveCoverUri
import kotlinx.coroutines.delay

@Composable
internal fun tvPlayer(
    vm: SearchViewModel,
    visible: Boolean,
    token: String,
    local: PlayerBarState,
    actions: PlayerBarActions,
    addToPlaylist: (FullTrackInfo) -> Unit
): Pair<PlayerBarState, PlayerBarActions> {
    if (token.isBlank()) return local to actions
    val remote = vm.tvRemote
    if (visible) {
        DisposableEffect(vm) {
            vm.visibleTvPlayers++
            onDispose { vm.visibleTvPlayers-- }
        }
    }
    val current = vm.tvSnapshot
    var showDevices by remember(token) { mutableStateOf(false) }
    val playingHere = local.isPlaying && !local.isPaused
    LaunchedEffect(playingHere) {
        if (playingHere) vm.localOnly = true
    }
    val tv = vm.selectedTv?.active
    if (showDevices && visible) {
        TvDialog(
            snapshot = current,
            selected = tv?.id,
            directory = vm.stations,
            local = local,
            tvTrack = vm.tvTrack,
            continueWave = if (vm.tvEnded && vm.tvWaveActive) ({ vm.setTvPlaying(true) }) else null,
            refresh = vm::refreshTvDevices,
            dismiss = { showDevices = false },
            changeVolume = { volume ->
                if (current != null) remote.send(current, TvCommand.Volume(volume))
            }
        ) { id ->
            if (id != null && playingHere) actions.onPlayPause()
            vm.localOnly = id == null
            if (id != null && current != null && current.active?.id != id) {
                remote.send(current, TvCommand.Activate(id))
            }
            showDevices = false
        }
    }
    val open: () -> Unit = { showDevices = true }
    if (tv == null || current == null) return local to actions.copy(onDevices = open)
    val trackId = current.trackId ?: return local to actions.copy(onDevices = open)
    val info = vm.tvTrack?.takeIf { it.title.isNotBlank() }
    val position = remember(current) { mutableLongStateOf(current.position()) }
    LaunchedEffect(current) {
        while (!current.paused && (current.duration == 0L || position.longValue < current.duration)) {
            delay(250)
            position.longValue = current.position()
        }
    }
    fun send(command: TvCommand) = remote.send(current, command)
    val state = PlayerBarState(
        trackTitle = info?.title ?: current.title.ifBlank { "Яндекс Музыка" },
        artistName = info?.artists?.joinToString { it.name }.orEmpty().ifBlank { tv.name },
        trackId = trackId,
        artistIds = info?.artists?.map { it.id }.orEmpty(),
        isPlaying = !current.paused && !vm.tvEnded,
        isPaused = current.paused || vm.tvEnded,
        currentPositionMs = if (local.isMobile) 0 else position.longValue,
        durationMs = current.duration,
        volume = tv.volume ?: 0f,
        hasTrackCandidate = true,
        isWave = vm.tvWaveActive,
        waveTitle = vm.waveTileTitle,
        isQueueOpen = vm.trackListCoordinator.isTvQueue && vm.isTracksListVisible,
        coverUri = info?.effectiveCoverUri,
        isMobile = local.isMobile,
        designStyle = local.designStyle,
        playerSnow = local.playerSnow,
        inkFrameRate = local.inkFrameRate,
        inkQuality = local.inkQuality,
        playerBackgroundStyle = local.playerBackgroundStyle,
        isLyricsVisible = local.isLyricsVisible,
        lyrics = local.lyrics,
        isLyricsLoading = local.isLyricsLoading,
        lyricsError = local.lyricsError,
        isSleepTimerActive = local.isSleepTimerActive,
        sleepTimerRemainingSeconds = local.sleepTimerRemainingSeconds,
        sleepTimerWaitingForTrackEnd = local.sleepTimerWaitingForTrackEnd,
        isRecordToDisk = info != null && vm.isTrackDownloaded(info.artists.joinToString { it.name }, info.title),
        isInPlaylist = info != null && vm.isTrackInAnyPlaylist(info),
        playlistCount = info?.let(vm::getTrackPlaylistsCount) ?: 0,
        isFavorite = info != null && vm.isTrackLiked(info),
        isTv = true
    )
    // Keep navigation and gestures, but never send local track actions for the TV's track.
    return state to PlayerBarActions(
        onDevices = open,
        onPlayPause = { vm.setTvPlaying(current.paused || vm.tvEnded) },
        onStop = { send(TvCommand.Pause(true)) },
        onSeek = { send(TvCommand.Seek(it)) },
        onNext = if (current.canNext) ({ send(TvCommand.Skip(1)) }) else null,
        onPrev = { send(if (current.canPrevious) TvCommand.Skip(-1) else TvCommand.Seek(0)) },
        onSwipePrev = if (current.canPrevious) ({ send(TvCommand.Skip(-1)) }) else null,
        onVolumeChange = { send(TvCommand.Volume(it)) },
        positionStateProvider = { position.longValue },
        livePositionProvider = { current.position() },
        onOpenQueue = actions.onOpenQueue,
        onOpenWaveThemes = actions.onOpenWaveThemes,
        onResetWave = actions.onResetWave,
        onToggleFavorite = info?.let { track ->
            {
                val album = track.albums.firstOrNull()?.id
                if (state.isFavorite) vm.unlikeYandexTrack(trackId, album, state.trackTitle, state.artistName)
                else vm.likeYandexTrack(trackId, album, state.trackTitle, state.artistName, state.coverUri)
            }
        },
        onToggleLyrics = actions.onToggleLyrics,
        onRetryLyrics = actions.onRetryLyrics,
        onOpenSleepTimer = actions.onOpenSleepTimer,
        onAddToPlaylist = info?.let { track -> { addToPlaylist(track) } },
        onToggleRecordToDisk = info?.takeUnless { state.isRecordToDisk }?.let { track ->
            { vm.downloadTrack(track.id, track.title, track.artists.joinToString { it.name }) }
        },
        onConfigClick = actions.onConfigClick,
        onExpandMobilePlayer = actions.onExpandMobilePlayer,
        onDragExpandMobilePlayer = actions.onDragExpandMobilePlayer,
        onDragExpandEnd = actions.onDragExpandEnd,
        onDragExpandEndWithVelocity = actions.onDragExpandEndWithVelocity
    )
}

@Composable
private fun TvDialog(
    snapshot: YnisonSnapshot?,
    selected: String?,
    directory: StationDirectory,
    local: PlayerBarState,
    tvTrack: FullTrackInfo?,
    continueWave: (() -> Unit)?,
    refresh: () -> Unit,
    dismiss: () -> Unit,
    changeVolume: (Float) -> Unit,
    select: (String?) -> Unit
) {
    var generation by remember { mutableIntStateOf(0) }
    var showOffline by remember { mutableStateOf(false) }
    var expandedStation by remember(generation) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val activeTv = snapshot?.active?.takeIf { it.id == selected }
    val tvs = snapshot?.televisions.orEmpty().filter { it.id != selected }
    val online = tvs.filter { it.online }
    val offline = tvs.filterNot { it.online }
    val stations = key(directory, generation) { rememberStationList(directory) }
    val available = stations.rows.filter { it.checking || it.speaker != null }
    val unavailable = stations.rows.filter { !it.checking && it.speaker == null }
    val offlineCount = offline.size + unavailable.size
    val isTv = activeTv != null
    val paused = if (isTv) snapshot?.paused == true else local.isPaused
    // A renderer can keep reporting "playing" after it has exhausted the queue.
    val atEnd = isTv && snapshot != null && !snapshot.canNext && snapshot.duration > 0 &&
        snapshot.position() >= snapshot.duration
    val playing = if (isTv) !paused && !atEnd else local.isPlaying && !paused
    val title = if (isTv) tvTrack?.title.orEmpty() else local.trackTitle
    val artist = if (isTv) tvTrack?.artists?.joinToString { it.name }.orEmpty() else local.artistName
    val trackId = if (isTv) snapshot?.trackId else local.trackId
    val cover = if (isTv) tvTrack?.effectiveCoverUri else local.coverUri
    val palette = remember(cover) { CoverImageLoader.getCachedPalette(cover) }
    val color = palette?.center ?: palette?.left ?: MaterialTheme.colorScheme.primary
    val accent = if (color.luminance() < 0.25f) lerp(color, Color.White, 0.52f) else color
    val retro = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val textColor = if (retro) DejaVuColors.TextPrimary else Color.White
    val phoneName = if (local.isMobile) "Этот телефон" else "Этот компьютер"

    PlayerSelectionDialog(
        title = "Устройства воспроизведения",
        subtitle = "Выберите, где слушать",
        icon = Icons.Filled.Devices,
        listState = listState,
        onDismiss = dismiss,
        trailingContent = {
            IconButton(onClick = { generation++; refresh() }) {
                Icon(Icons.Filled.Refresh, "Обновить список устройств")
            }
        }
    ) {
        item("activeHeader") {
            GlassSectionHeader(when {
                atEnd -> "Конец очереди"
                paused -> "На паузе"
                playing -> "Сейчас играет"
                else -> "Выбрано"
            })
        }
        item("active") {
            PlayerSelectionCard(
                title = activeTv?.name ?: phoneName,
                subtitle = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" · ")
                    .ifBlank { if (isTv) "Яндекс Музыка" else "Локальный плеер" },
                icon = if (isTv) Icons.Filled.Tv else Icons.Filled.Smartphone,
                selected = true,
                playing = playing,
                accent = accent,
                onClick = dismiss
            ) {
                if (continueWave != null) {
                    TextButton(onClick = { continueWave(); dismiss() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Продолжить волну")
                    }
                }
                activeTv?.volume?.let { volume ->
                    key(activeTv.id) {
                        Box(Modifier.padding(horizontal = 14.dp)) { TvVolume(volume, changeVolume, textColor) }
                    }
                }
            }
        }
        if (isTv) {
            item("localHeader") { DeviceHeading("На этом устройстве") }
            item("phone") {
                PlayerSelectionCard(
                    phoneName, "Локальный плеер", Icons.Filled.Smartphone, selected = false,
                    trailingIcon = Icons.Filled.ChevronRight, onClick = { select(null) }
                )
            }
        }
        if (online.isNotEmpty() || snapshot == null || snapshot.televisions.isEmpty()) {
            item("tvHeader") { DeviceHeading("Телевизоры") }
            if (online.isEmpty()) {
                item("tvHint") {
                    Text(
                        if (snapshot == null) "Подключение к Яндекс Музыке…" else "Запустите Яндекс Музыку на ТВ через Кинопоиск.",
                        style = MaterialTheme.typography.bodySmall, color = textColor
                    )
                }
            }
            itemsIndexed(online, key = { _, tv -> "tv-${tv.id}" }) { index, tv ->
                val active = snapshot?.active?.id == tv.id
                PlayerSelectionCard(
                    tv.name, when {
                        !active -> "Переключить воспроизведение"
                        snapshot?.paused == true -> "На паузе"
                        else -> "Сейчас играет"
                    },
                    Icons.Filled.Tv, selected = false, shape = ConnectedShapes.Card.inColumn(index, online.size),
                    trailingIcon = Icons.Filled.ChevronRight, onClick = { select(tv.id) }
                )
            }
        }
        if (available.isNotEmpty() || stations.message != null) {
            item("stationHeader") { DeviceHeading("Яндекс Станции") }
            stations.message?.let { message ->
                item("stationHint") { Text(message, style = MaterialTheme.typography.bodySmall, color = textColor) }
            }
            itemsIndexed(available, key = { _, row -> "station-${row.station.id}" }) { index, row ->
                val expanded = expandedStation == row.station.id
                StationRow(row, trackId, expanded, ConnectedShapes.Card.inColumn(index, available.size)) {
                    expandedStation = if (expanded) null else row.station.id
                }
            }
        }
        if (offlineCount > 0) {
            item("offlineHeader") {
                GlassSectionHeader(
                    title = "Недоступны · $offlineCount",
                    modifier = Modifier.clickable { showOffline = !showOffline }.heightIn(min = 48.dp),
                    trailing = {
                        Icon(if (showOffline) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            if (showOffline) "Свернуть" else "Развернуть", tint = textColor)
                    }
                )
            }
            if (showOffline) {
                itemsIndexed(offline, key = { _, tv -> "offline-tv-${tv.id}" }) { index, tv ->
                    OfflineDevice(tv.name, true, index, offlineCount)
                }
                itemsIndexed(unavailable, key = { _, row -> "offline-station-${row.station.id}" }) { index, row ->
                    OfflineDevice(row.station.name, false, index + offline.size, offlineCount)
                }
            }
        }
    }
}

@Composable
private fun DeviceHeading(title: String) {
    GlassSectionHeader(title, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
}

@Composable
private fun OfflineDevice(name: String, tv: Boolean, index: Int, count: Int) {
    PlayerSelectionCard(
        title = name,
        subtitle = if (tv) "Недоступен в Яндекс Музыке" else "Нет подключения по Wi-Fi",
        icon = if (tv) Icons.Filled.Tv else Icons.Filled.Speaker,
        selected = false,
        enabled = false,
        shape = ConnectedShapes.Card.inColumn(index, count),
        trailingIcon = Icons.Filled.CloudOff,
        onClick = {}
    )
}

private data class StationStatus(val station: Station, val speaker: SpeakerState? = null, val checking: Boolean = true)
private data class StationList(val rows: List<StationStatus> = emptyList(), val message: String? = null)

// Keep discovery scoped to the dialog, even when a row scrolls out of the lazy list.
@Composable
private fun rememberStationList(directory: StationDirectory): StationList {
    if (!directory.supported) return StationList()
    var stations by remember { mutableStateOf<List<Station>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(directory) {
        try {
            stations = directory.devices()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    if (failed) return StationList(message = "Не удалось загрузить Яндекс Станции")
    val devices = stations ?: return StationList(message = "Поиск Яндекс Станций…")
    val rows = devices.map { station ->
        key(station.id) {
            var state by remember { mutableStateOf<SpeakerState?>(null) }
            var checking by remember { mutableStateOf(true) }
            LaunchedEffect(station) {
                try {
                    if (station.hasEndpoint) directory.observe(station).collect { state = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A speaker on a different network can still be listed on the account.
                } finally {
                    checking = false
                    state = null
                }
            }
            LaunchedEffect(station) {
                delay(6000)
                checking = false
            }
            StationStatus(station, state, checking)
        }
    }
    return StationList(rows)
}

@Composable
private fun StationRow(
    row: StationStatus,
    trackId: String?,
    expanded: Boolean,
    shape: CornerBasedShape,
    toggle: () -> Unit
) {
    val speaker = row.speaker
    PlayerSelectionCard(
        title = row.station.name,
        subtitle = speaker?.title?.ifBlank { if (speaker.playing) "Сейчас играет" else "Управление колонкой" }
            ?: "Подключение…",
        icon = Icons.Filled.Speaker,
        selected = false,
        enabled = speaker != null,
        playing = speaker?.playing == true,
        shape = shape,
        trailingIcon = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
        onClick = toggle
    ) {
        if (expanded && speaker != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                IconButton(onClick = { speaker.previous() }) { Icon(Icons.Filled.SkipPrevious, "Предыдущий") }
                IconButton(onClick = { speaker.togglePlayback() }) {
                    if (speaker.playing) Icon(Icons.Filled.Pause, "Пауза") else Icon(Icons.Filled.PlayArrow, "Продолжить")
                }
                IconButton(onClick = { speaker.next() }) { Icon(Icons.Filled.SkipNext, "Следующий") }
            }
            if (trackId != null && (trackId.toLongOrNull() ?: 0L) > 0L) {
                TextButton(onClick = { speaker.playTrack(trackId) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Включить текущий трек на Станции")
                }
            }
        }
    }
}

@Composable
internal fun TvVolume(volume: Float, changeVolume: (Float) -> Unit, tint: Color) {
    var preview by remember { mutableStateOf<Float?>(null) }
    val value = preview ?: volume
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.VolumeUp, "Громкость телевизора", tint = tint)
        Slider(
            value = value,
            onValueChange = { preview = it },
            onValueChangeFinished = {
                preview?.let(changeVolume)
                preview = null
            },
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
        )
        Text("${(100 * value).roundToInt()}%", color = tint)
    }
}
