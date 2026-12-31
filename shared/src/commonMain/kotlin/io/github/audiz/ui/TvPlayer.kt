package io.github.audiz.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import io.github.audiz.player.DeviceType
import io.github.audiz.player.PlaybackDevice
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
import io.github.audiz.PhoneOutput
import io.github.audiz.PhoneOutputKind
import io.github.audiz.phoneOutputs
import io.github.audiz.SearchViewModel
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
    onDevices: () -> Unit,
    addToPlaylist: (FullTrackInfo) -> Unit
): Pair<PlayerBarState, PlayerBarActions> {
    val outputs = vm.audioPlayer.phoneOutputs
    val hasAccessories = outputs?.items?.any { it.kind != PhoneOutputKind.PHONE } == true
    val phone = if (hasAccessories) local.copy(localOutputIcon = outputs?.selected?.icon()) else local
    if (token.isBlank() && !vm.isDesktopSelected) {
        return phone to if (outputs != null) actions.copy(onDevices = onDevices) else actions
    }
    if (visible && token.isNotBlank()) {
        DisposableEffect(vm) {
            vm.visibleTvPlayers++
            onDispose { vm.visibleTvPlayers-- }
        }
    }
    val current = vm.remoteSession ?: return phone to actions.copy(onDevices = onDevices)
    val tv = current.tv
    val station = current.device.type == DeviceType.STATION
    val trackId = current.trackId.orEmpty()
    val info = current.track?.takeIf { it.title.isNotBlank() && trackId.isNotBlank() }
    val frame = tv ?: current.speaker ?: current.takeIf { vm.isDesktopSelected }
    val position = remember(frame) { mutableLongStateOf(current.position()) }
    LaunchedEffect(frame) {
        while (!current.paused && (current.duration == 0L || position.longValue < current.duration)) {
            delay(250)
            position.longValue = current.position()
        }
    }
    fun send(command: TvCommand) = vm.sendRemote(current, command)
    val state = PlayerBarState(
        trackTitle = when {
            !current.connected -> "Нет связи с устройством"
            else -> current.track?.title?.takeIf { it.isNotBlank() } ?: current.device.name
        },
        artistName = current.artist.ifBlank { current.device.name },
        trackId = trackId.takeIf { it.isNotBlank() },
        artistIds = info?.artists?.map { it.id }.orEmpty(),
        isPlaying = current.playing,
        isPaused = current.paused,
        currentPositionMs = if (local.isMobile) 0 else position.longValue,
        durationMs = current.duration,
        volume = current.volume ?: 0f,
        hasTrackCandidate = true,
        isWave = vm.tvWaveActive,
        waveTitle = vm.waveTileTitle,
        isQueueOpen = vm.trackListCoordinator.isTvQueue && vm.isTracksListVisible,
        coverUri = current.track?.effectiveCoverUri,
        isMobile = local.isMobile,
        designStyle = local.designStyle,
        playerSnow = local.playerSnow,
        inkFrameRate = local.inkFrameRate,
        inkQuality = local.inkQuality,
        playerBackgroundStyle = local.playerBackgroundStyle,
        isLyricsVisible = local.isLyricsVisible && info != null,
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
        isTv = true,
        isStation = station,
        isDesktop = vm.isDesktopSelected,
        canSeek = current.canSeek
    )
    // Keep navigation and gestures, but never send local track actions for the TV's track.
    return state to PlayerBarActions(
        onDevices = onDevices,
        onPlayPause = { if (current.connected) send(TvCommand.Pause(current.playing)) else onDevices() },
        onStop = { send(TvCommand.Pause(true)) },
        onSeek = { send(TvCommand.Seek(it)) },
        onNext = if (current.canNext) ({ send(TvCommand.Skip(1)) }) else null,
        onPrev = when {
            current.canPrevious -> ({ send(TvCommand.Skip(-1)) })
            current.canSeek -> ({ send(TvCommand.Seek(0)) })
            else -> null
        },
        onSwipePrev = if (current.canPrevious) ({ send(TvCommand.Skip(-1)) }) else null,
        onVolumeChange = { send(TvCommand.Volume(it)) },
        positionStateProvider = { position.longValue },
        livePositionProvider = { current.position() },
        onOpenQueue = actions.onOpenQueue.takeIf { current.queue.isNotEmpty() },
        onOpenWaveThemes = actions.onOpenWaveThemes.takeIf { current.connected },
        onResetWave = actions.onResetWave.takeIf { current.connected },
        onToggleFavorite = info?.let { track ->
            {
                val album = track.albums.firstOrNull()?.id
                if (state.isFavorite) vm.unlikeYandexTrack(trackId, album, state.trackTitle, state.artistName)
                else vm.likeYandexTrack(trackId, album, state.trackTitle, state.artistName, state.coverUri)
            }
        },
        onToggleLyrics = actions.onToggleLyrics.takeIf { info != null },
        onRetryLyrics = actions.onRetryLyrics,
        onOpenSleepTimer = actions.onOpenSleepTimer.takeIf { current.connected },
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
internal fun PlaybackDevicesDialog(vm: SearchViewModel, local: PlayerBarState, dismiss: () -> Unit) {
    val signedIn = vm.currentAccessToken.isNotBlank()
    if (signedIn) DisposableEffect(vm) {
        vm.devices.dialogs++
        onDispose { vm.devices.dialogs-- }
    }
    var showOffline by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<PlaybackDevice?>(null) }
    val outputs = vm.audioPlayer.phoneOutputs
    val ports = outputs?.items.orEmpty()
    val hasAccessories = ports.any { it.kind != PhoneOutputKind.PHONE }
    var expandedOutput by remember { mutableStateOf<PhoneOutput?>(null) }
    val devices = vm.devices
    val snapshot = vm.tvSnapshot
    val current = vm.selectedSession
    val selected = current.device
    val desktops = vm.desktops.endpoints.map { it.device }.filterNot { it.id == selected.id && vm.isDesktopSelected }
    val pairingCode = vm.desktops.pairingCode
    val pairingDevice = vm.desktops.pairingDevice
    val listState = rememberLazyListState()
    val tvs = snapshot?.televisions.orEmpty().filterNot { selected.type == DeviceType.TV && it.id == selected.id }
    val online = tvs.filter { it.online }
    val offline = tvs.filterNot { it.online }
    val stations = devices.stations.values.filterNot { selected.type == DeviceType.STATION && it.station.id == selected.id }
    val available = stations.filter { it.checking || it.speaker != null }
    val unavailable = stations.filter { !it.checking && it.speaker == null }
    val offlineCount = offline.size + unavailable.size
    val atEnd = current.tv?.atQueueEnd() == true
    val title = current.track?.title.orEmpty()
    val artist = current.artist
    val cover = current.track?.effectiveCoverUri
    val palette = remember(cover) { CoverImageLoader.getCachedPalette(cover) }
    val color = palette?.center ?: palette?.left ?: MaterialTheme.colorScheme.primary
    val accent = if (color.luminance() < 0.25f) lerp(color, Color.White, 0.52f) else color
    val retro = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val textColor = if (retro) DejaVuColors.TextPrimary else Color.White
    val phoneName = if (local.isMobile) "Этот телефон" else "Этот компьютер"

    val busy = devices.destination != null || pairingDevice != null
    fun toggle(device: PlaybackDevice, output: PhoneOutput? = null) {
        expanded = if (device == expanded && output == expandedOutput) null else device
        expandedOutput = output
    }
    fun prepareOutput(): Boolean {
        val output = expandedOutput ?: return true
        return outputs?.select(output) == true
    }
    val controls: @Composable (PlaybackDevice, Boolean) -> Unit = { device, canConnect ->
        if (expanded == device) {
            val buttons = remember(device) { BringIntoViewRequester() }
            LaunchedEffect(buttons) {
                withFrameNanos { }
                buttons.bringIntoView()
            }
            Column(Modifier.fillMaxWidth().bringIntoViewRequester(buttons), horizontalAlignment = Alignment.CenterHorizontally) {
                if (canConnect) {
                    TextButton(enabled = !busy, onClick = {
                        if (prepareOutput()) {
                            if (device.type == DeviceType.DESKTOP) vm.connectDesktop(device, dismiss)
                            else {
                                vm.connectDevice(device)
                                dismiss()
                            }
                        }
                    }) {
                        Text("Подключиться")
                    }
                }
                if (current.canTransfer) {
                    if (device.type == DeviceType.STATION) {
                        Text("Переносится текущий трек без очереди", color = textColor, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(enabled = !busy, onClick = { if (prepareOutput()) vm.transferPlayback(device) }) {
                        Text(if (devices.destination == device) "Переносим…" else "Перенести воспроизведение")
                    }
                }
            }
        }
    }
    LaunchedEffect(selected) { expanded = null }
    LaunchedEffect(ports) {
        if (expanded == PlaybackDevice.local) {
            expanded = null
            expandedOutput = null
        }
    }
    PlayerSelectionDialog(
        title = "Устройства воспроизведения",
        subtitle = when {
            pairingCode != null -> "Подтвердите совпадение кода на обоих устройствах"
            pairingDevice != null -> "Подключаемся к ${pairingDevice.name}…"
            devices.destination != null -> "Переносим на ${devices.destination?.name}"
            else -> "Выберите, где слушать"
        },
        icon = Icons.Filled.Devices,
        listState = listState,
        onDismiss = {
            vm.cancelDesktopPairing()
            dismiss()
        },
        onVolumeKey = if (current.speaker?.volume != null || vm.isDesktopSelected) vm::handleStationVolume else null,
        trailingContent = {
            IconButton(enabled = !busy, onClick = {
                devices.generation++
                if (signedIn) vm.refreshTvDevices()
            }) {
                Icon(Icons.Filled.Refresh, "Обновить список устройств")
            }
        }
    ) {
        if (devices.remote || !hasAccessories) {
            item("activeHeader") {
                GlassSectionHeader(when {
                    atEnd -> "Конец очереди"
                    !current.connected -> "Нет связи"
                    current.playing -> "Сейчас играет"
                    current.track != null && (devices.remote || local.isPaused) -> "На паузе"
                    else -> "Выбрано"
                })
            }
            item("active") {
                PlayerSelectionCard(
                    title = if (devices.remote) selected.name else phoneName,
                    subtitle = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" · ")
                        .ifBlank {
                        when {
                            !current.connected -> "Ожидание подключения"
                            vm.isDesktopSelected -> "Omni на компьютере"
                            devices.remote -> "Яндекс Музыка"
                            else -> "Локальный плеер"
                        }
                    },
                    icon = selected.icon(),
                    selected = true,
                    playing = current.playing,
                    accent = accent,
                    onClick = dismiss
                ) {
                    if (vm.stationQueue != null) {
                        Text("Очередь на телефоне · требуется связь со Станцией",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall, color = textColor)
                    }
                    if (atEnd && vm.tvWaveActive) {
                        TextButton(onClick = { vm.setTvPlaying(true); dismiss() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text("Продолжить волну")
                        }
                    }
                    if (devices.remote) current.volume?.let { volume ->
                        key(selected) {
                            Box(Modifier.padding(horizontal = 14.dp)) {
                                TvVolume(volume, { vm.sendRemote(current, TvCommand.Volume(it)) }, textColor)
                            }
                        }
                    }
                }
            }
        }
        if (hasAccessories) {
            item("outputsHeader") { DeviceHeading("На этом устройстве") }
            itemsIndexed(ports, key = { _, output -> "output-${output.id}" }) { index, output ->
                val phone = PlaybackDevice.local
                val active = !devices.remote && outputs?.selected == output
                val open = expanded == phone && expandedOutput == output
                PlayerSelectionCard(
                    title = output.title(phoneName),
                    subtitle = output.subtitle(),
                    icon = output.icon(),
                    selected = active,
                    shape = ConnectedShapes.Card.inColumn(index, ports.size),
                    enabled = !busy,
                    accent = accent,
                    playing = active && current.playing,
                    trailingIcon = when {
                        active -> Icons.Filled.Check
                        !devices.remote -> Icons.Filled.PlayArrow
                        open -> Icons.Filled.ExpandLess
                        else -> Icons.Filled.ExpandMore
                    },
                    onClick = {
                        when {
                            devices.remote -> toggle(phone, output)
                            active -> dismiss()
                            else -> outputs?.select(output)
                        }
                    }
                ) {
                    if (open) controls(phone, true)
                }
            }
        } else if (devices.remote) {
            item("localHeader") { DeviceHeading("На этом устройстве") }
            item("phone") {
                val phone = PlaybackDevice.local
                PlayerSelectionCard(
                    phoneName, if (local.isPlaying && !local.isPaused) local.trackTitle else "Локальный плеер",
                    phone.icon(), selected = false, enabled = !busy,
                    trailingIcon = if (expanded == phone) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    onClick = { toggle(phone) }
                ) { controls(phone, true) }
            }
        }
        if (desktops.isNotEmpty()) {
            item("desktopHeader") { DeviceHeading("Компьютеры") }
            itemsIndexed(desktops, key = { _, pc -> "desktop-${pc.id}" }) { index, pc ->
                val playback = vm.desktops.state(pc)
                PlayerSelectionCard(
                    title = pc.name,
                    subtitle = playback?.track?.title?.takeIf { it.isNotBlank() } ?: "В локальной сети",
                    icon = pc.icon(),
                    selected = false,
                    enabled = !busy,
                    shape = ConnectedShapes.Card.inColumn(index, desktops.size),
                    playing = playback?.playing == true,
                    trailingIcon = if (expanded == pc) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    onClick = { toggle(pc) }
                ) { controls(pc, true) }
            }
        }
        if (!signedIn) return@PlayerSelectionDialog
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
                val device = PlaybackDevice.tv(tv)
                val active = snapshot?.active?.id == tv.id && snapshot?.trackId != null
                PlayerSelectionCard(
                    tv.name, when {
                        !active -> "Нет активного сеанса"
                        snapshot?.paused == true -> "На паузе"
                        else -> snapshot?.title.orEmpty().ifBlank { "Сейчас играет" }
                    },
                    device.icon(), selected = false, shape = ConnectedShapes.Card.inColumn(index, online.size),
                    enabled = !busy && (active || current.canTransfer),
                    trailingIcon = if (expanded == device) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    onClick = { toggle(device) }
                ) { controls(device, active) }
            }
        }
        if (available.isNotEmpty() || devices.message != null) {
            item("stationHeader") { DeviceHeading("Яндекс Станции") }
            devices.message?.let { message ->
                item("stationHint") { Text(message, style = MaterialTheme.typography.bodySmall, color = textColor) }
            }
            itemsIndexed(available, key = { _, row -> "station-${row.station.id}" }) { index, row ->
                val device = PlaybackDevice.station(row.station)
                val speaker = row.speaker
                PlayerSelectionCard(
                    device.name, speaker?.title?.ifBlank { if (speaker.playing) "Сейчас играет" else "В ожидании" }
                        ?: "Подключение…",
                    device.icon(), selected = false, shape = ConnectedShapes.Card.inColumn(index, available.size),
                    enabled = !busy && speaker != null, playing = speaker?.playing == true,
                    trailingIcon = if (expanded == device) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    onClick = { toggle(device) }
                ) {
                    if (speaker != null && expanded == device) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            IconButton(enabled = !busy && speaker.canPrevious, onClick = { speaker.previous() }) {
                                Icon(Icons.Filled.SkipPrevious, "Предыдущий")
                            }
                            IconButton(enabled = !busy, onClick = { speaker.togglePlayback() }) {
                                if (speaker.playing) Icon(Icons.Filled.Pause, "Пауза")
                                else Icon(Icons.Filled.PlayArrow, "Продолжить")
                            }
                            IconButton(enabled = !busy && speaker.canNext, onClick = { speaker.next() }) {
                                Icon(Icons.Filled.SkipNext, "Следующий")
                            }
                        }
                        controls(device, true)
                    }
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
    if (pairingCode != null) {
        AlertDialog(
            onDismissRequest = { vm.cancelDesktopPairing() },
            title = { Text("Сопряжение с компьютером") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (vm.desktops.canAnswerPairing) "Сверьте код с тем, что показан на ПК."
                        else "Ожидаем подтверждения на ПК…")
                    Text(pairingCode, style = MaterialTheme.typography.titleMedium)
                }
            },
            confirmButton = {
                if (vm.desktops.canAnswerPairing) {
                    TextButton(onClick = { vm.desktops.answerPairing(true) }) { Text("Коды совпали") }
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.cancelDesktopPairing() }) { Text("Отмена") }
            }
        )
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

private fun PhoneOutput.title(phoneName: String) = when (kind) {
    PhoneOutputKind.PHONE -> phoneName
    PhoneOutputKind.WIRED, PhoneOutputKind.USB -> "Проводные наушники"
    PhoneOutputKind.BLUETOOTH -> name.ifBlank { "Bluetooth-аудио" }
    PhoneOutputKind.BLUETOOTH_SPEAKER -> name.ifBlank { "Bluetooth-колонка" }
}

private fun PhoneOutput.subtitle() = when (kind) {
    PhoneOutputKind.PHONE -> "Встроенный динамик"
    PhoneOutputKind.WIRED -> "3,5 мм"
    PhoneOutputKind.USB -> "USB-C"
    PhoneOutputKind.BLUETOOTH, PhoneOutputKind.BLUETOOTH_SPEAKER -> "Bluetooth"
}

private fun PhoneOutput.icon() = when (kind) {
    PhoneOutputKind.PHONE -> Icons.Filled.Smartphone
    PhoneOutputKind.BLUETOOTH_SPEAKER -> Icons.Filled.Speaker
    else -> Icons.Filled.Headphones
}

private fun PlaybackDevice.icon() = when (type) {
    DeviceType.LOCAL -> Icons.Filled.Smartphone
    DeviceType.DESKTOP -> Icons.Filled.Computer
    DeviceType.TV -> Icons.Filled.Tv
    DeviceType.STATION -> Icons.Filled.Speaker
}

@Composable
internal fun TvVolume(volume: Float, changeVolume: (Float) -> Unit, tint: Color) {
    var preview by remember { mutableStateOf<Float?>(null) }
    val value = preview ?: volume
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.VolumeUp, "Громкость устройства", tint = tint)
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
