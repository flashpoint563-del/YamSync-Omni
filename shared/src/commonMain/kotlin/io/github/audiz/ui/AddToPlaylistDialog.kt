package io.github.audiz.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import io.github.audiz.AppConfigKeys
import io.github.audiz.SearchViewModel
import io.github.audiz.isPlatformPickerSupported
import io.github.audiz.loadAppConfig
import io.github.audiz.pickSaveFile
import io.github.audiz.sanitizeKeepSpaces
import io.github.audiz.saveAppConfig
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.models.PlaylistInfo
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.WinampLcdBox
import io.github.audiz.ui.dejavu.winampOutsetBevel

/**
 * 📂 Диалог добавления трека в персональный плейлист:
 * - 💾 Локальные (Оффлайн) — добавление на диск (с автоскачиванием)
 * - ☁️ Яндекс Музыка — добавление в облачный плейлист аккаунта
 * - 📁 Сохранить как... — сохранение файла в любую папку через системное окно
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddToPlaylistDialog(
    track: FullTrackInfo,
    viewModel: SearchViewModel,
    onDismiss: () -> Unit
) {
    val tabs = remember {
        if (isPlatformPickerSupported) {
            listOf("Локальные", "Яндекс", "Файл")
        } else {
            listOf("Локальные", "Яндекс")
        }
    }
    val initialTab = remember {
        val saved = loadAppConfig(AppConfigKeys.LAST_ADD_TO_PLAYLIST_TAB)?.toIntOrNull() ?: 0
        saved.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
    }
    var selectedTab by remember { mutableStateOf(initialTab) }

    var isCreatingLocal by remember { mutableStateOf(false) }
    var newLocalTitle by remember { mutableStateOf("") }

    var isCreatingYandex by remember { mutableStateOf(false) }
    var newYandexTitle by remember { mutableStateOf("") }

    var isSavingToFile by remember { mutableStateOf(false) }
    val defaultFileName = remember(track) {
        val cleanArtist = track.artists.joinToString(", ") { it.name }.trim()
        val cleanTitle = track.title.trim()
        val raw = if (cleanArtist.isNotEmpty()) "$cleanArtist — $cleanTitle" else cleanTitle
        val clean = sanitizeKeepSpaces(raw)
        if (clean.endsWith(".mp3", ignoreCase = true)) clean else "$clean.mp3"
    }

    var isActionInProgress by remember { mutableStateOf(false) }
    val yandexPlaylistsWithTrack = remember { mutableStateMapOf<Long, Boolean>() }

    val localListState = rememberLazyListState()
    val yandexListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var dragOffsetY by remember { mutableStateOf(0f) }
    val animatedOffsetY = remember { Animatable(0f) }

    val isDarkTheme = isAppThemeDark()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = 8.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            val isCompact = maxWidth < 380.dp
            val horizontalPadding = if (isCompact) 10.dp else 12.dp

            val sheetModifier = Modifier
                .widthIn(max = LiquidGlassTokens.DialogMaxWidth)
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .fillMaxHeight()
                .offset { IntOffset(0, (dragOffsetY + animatedOffsetY.value).roundToInt()) }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )

            val sheetBody: @Composable () -> Unit = {
                val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
                val headerBackdrop = remember { HeaderBackdropState() }
                val listResizing = remember { ListRowResizing() }
                val fileTabScrollState = rememberScrollState()
                val headerDragModifier = Modifier.pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { change, dragAmount ->
                            if (dragAmount > 0 || dragOffsetY > 0) {
                                dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                change.consume()
                            }
                        },
                        onDragEnd = {
                            if (dragOffsetY > 80f) {
                                onDismiss()
                            } else {
                                coroutineScope.launch {
                                    animatedOffsetY.snapTo(dragOffsetY)
                                    dragOffsetY = 0f
                                    animatedOffsetY.animateTo(0f, tween(150, easing = FastOutSlowInEasing))
                                }
                            }
                        },
                        onDragCancel = {
                            dragOffsetY = 0f
                        }
                    )
                }

                CompositionLocalProvider(
                    LocalHeaderBackdrop provides headerBackdrop,
                    LocalListRowResizing provides listResizing
                ) {
                    FloatingBarsLayout(
                        modifier = Modifier.fillMaxSize(),
                        topBar = {
                            GlassFloatingDialogHeader(
                                title = "Добавить в плейлист",
                                subtitle = "${track.artists.joinToString { it.name }} — ${track.title}",
                                icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                                showDragHandle = true,
                                contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 8.dp),
                                modifier = headerDragModifier,
                                onDismiss = onDismiss
                            ) {
                                Spacer(modifier = Modifier.height(10.dp))

                                if (isDejaVu) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        maxItemsInEachRow = 2
                                    ) {
                                        QueueActionRow(
                                            title = "Следующим",
                                            icon = Icons.Filled.SkipNext,
                                            highlighted = true,
                                            modifier = Modifier.weight(1f),
                                            onClick = { viewModel.addToUpNext(track, first = true); onDismiss() }
                                        )
                                        QueueActionRow(
                                            title = "В очередь",
                                            icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                                            modifier = Modifier.weight(1f),
                                            onClick = { viewModel.addToUpNext(track); onDismiss() }
                                        )
                                    }
                                } else {
                                    ButtonGroupRow(modifier = Modifier.fillMaxWidth()) {
                                        val nextInteraction = remember { MutableInteractionSource() }
                                        val queueInteraction = remember { MutableInteractionSource() }
                                        QueueActionRow(
                                            title = "Следующим",
                                            icon = Icons.Filled.SkipNext,
                                            highlighted = true,
                                            shape = ConnectedShapes.Pill.inRow(0, 2),
                                            interactionSource = nextInteraction,
                                            modifier = Modifier.buttonGroupItem(nextInteraction),
                                            onClick = { viewModel.addToUpNext(track, first = true); onDismiss() }
                                        )
                                        QueueActionRow(
                                            title = "В очередь",
                                            icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                                            shape = ConnectedShapes.Pill.inRow(1, 2),
                                            interactionSource = queueInteraction,
                                            modifier = Modifier.buttonGroupItem(queueInteraction),
                                            onClick = { viewModel.addToUpNext(track); onDismiss() }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))

                                // Переключатель вкладок: Локальные / Яндекс Музыка
                                GlassSegmentedControl(
                                    labels = tabs,
                                    selectedIndex = selectedTab,
                                    onSelect = { index ->
                                        selectedTab = index
                                        saveAppConfig(AppConfigKeys.LAST_ADD_TO_PLAYLIST_TAB, index.toString())
                                    }
                                )
                            }
                        }
                    ) { topHeight, _ ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = horizontalPadding, end = horizontalPadding, top = topHeight + 4.dp, bottom = 10.dp)
                        ) {

                if (selectedTab == 0) {
                    // ==================== 💾 ВКЛАДКА: ЛОКАЛЬНЫЕ ПЛЕЙЛИСТЫ ====================
                    PlaylistSectionHeader(
                        title = "Локальные плейлисты",
                        onCreate = { isCreatingLocal = !isCreatingLocal }
                    )
                    if (isCreatingLocal) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassTextField(
                                value = newLocalTitle,
                                onValueChange = { newLocalTitle = it },
                                placeholder = "Название плейлиста",
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            GlassIconAction(
                                icon = Icons.Filled.Check,
                                contentDescription = "Создать",
                                size = 40.dp,
                                enabled = newLocalTitle.isNotBlank(),
                                tint = MaterialTheme.colorScheme.primary,
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.40f),
                                onClick = {
                                    if (newLocalTitle.isNotBlank()) {
                                        val created = viewModel.createLocalPlaylist(newLocalTitle)
                                        viewModel.addTrackToLocalPlaylist(created.id, track)
                                        onDismiss()
                                    }
                                }
                            )
                        }
                    }

                Spacer(modifier = Modifier.height(6.dp))

                if (viewModel.localPlaylists.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "У вас пока нет локальных плейлистов.\nСоздайте первый!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        TrackHeaderBackdrop(localListState)
                        LazyColumn(
                            state = localListState,
                            modifier = Modifier
                                .fillMaxSize().padding(end = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(if (isDejaVu) 6.dp else LiquidGlassTokens.SegmentGap)
                        ) {
                            itemsIndexed(viewModel.localPlaylists, key = { index, playlist -> "local_${playlist.id}_$index" }) { index, playlist ->
                                val isAlreadyIn = viewModel.isTrackInLocalPlaylist(playlist, track)
                                val rowShape = animateCornersAsState(
                                    if (isDejaVu) RoundedCornerShape(0.dp)
                                    else ConnectedShapes.Card.inColumn(index, viewModel.localPlaylists.size)
                                )
                                val rowBg by animateColorAsState(
                                    targetValue = if (isAlreadyIn) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    } else {
                                        Color.White.copy(alpha = 0.065f)
                                    },
                                    animationSpec = FluidMotion.defaultTween(160),
                                    label = "addLocalBg$index"
                                )
                                val rowBorder by animateColorAsState(
                                    targetValue = if (isAlreadyIn) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                                    } else {
                                        Color.White.copy(alpha = 0.13f)
                                    },
                                    animationSpec = FluidMotion.defaultTween(160),
                                    label = "addLocalBorder$index"
                                )

                                Surface(
                                    shape = rowShape,
                                    color = rowBg,
                                    border = BorderStroke(0.75.dp, rowBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animatedListItem(this, allowPlacement = !localListState.isScrollInProgress)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable {
                                            if (isAlreadyIn) {
                                                viewModel.removeTrackFromLocalPlaylist(playlist.id, track)
                                            } else {
                                                viewModel.addTrackToLocalPlaylist(playlist.id, track)
                                                onDismiss()
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.LibraryMusic,
                                                contentDescription = null,
                                                tint = if (isAlreadyIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Column {
                                                Text(
                                                    text = playlist.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${playlist.trackCount} треков на диске",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        AnimatedRowPill(visible = isAlreadyIn, gap = 6.dp) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = "В плейлисте",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                GlassIconAction(
                                                    icon = Icons.Filled.DeleteOutline,
                                                    contentDescription = "Убрать из плейлиста",
                                                    size = 28.dp,
                                                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.9f),
                                                    onClick = {
                                                        viewModel.removeTrackFromLocalPlaylist(playlist.id, track)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        PlatformScrollbar(state = localListState, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Подсказка об автоскачивании
                if (!isCompact) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Filled.DownloadDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Если трека нет на диске, он автоматически скачается",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }
                } else if (selectedTab == 1) {
                    // ==================== ☁️ ВКЛАДКА: ЯНДЕКС МУЗЫКА ====================
                    PlaylistSectionHeader(
                        title = "Плейлисты Яндекс",
                        enabled = !isActionInProgress,
                        onCreate = { isCreatingYandex = !isCreatingYandex }
                    )
                    if (isCreatingYandex) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassTextField(
                                value = newYandexTitle,
                                onValueChange = { newYandexTitle = it },
                                placeholder = "Название плейлиста",
                                singleLine = true,
                                enabled = !isActionInProgress,
                                modifier = Modifier.weight(1f)
                            )
                            if (isActionInProgress) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp).padding(4.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                GlassIconAction(
                                    icon = Icons.Filled.Check,
                                    contentDescription = "Создать",
                                    size = 40.dp,
                                    enabled = newYandexTitle.isNotBlank() && !isActionInProgress,
                                    tint = MaterialTheme.colorScheme.primary,
                                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.40f),
                                    onClick = {
                                        if (newYandexTitle.isNotBlank()) {
                                            isActionInProgress = true
                                            viewModel.createYandexPlaylist(newYandexTitle) { created ->
                                                if (created != null) {
                                                    viewModel.addTrackToYandexPlaylist(created, track) {
                                                        isActionInProgress = false
                                                        onDismiss()
                                                    }
                                                } else {
                                                    isActionInProgress = false
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    if (viewModel.userPlaylists.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Плейлисты в аккаунте не найдены.\nНажмите «+», чтобы создать новый.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        Box(Modifier.fillMaxWidth().weight(1f)) {
                            TrackHeaderBackdrop(yandexListState)
                            LazyColumn(
                                state = yandexListState,
                                modifier = Modifier
                                    .fillMaxSize().padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(if (isDejaVu) 6.dp else LiquidGlassTokens.SegmentGap)
                            ) {
                                itemsIndexed(viewModel.userPlaylists, key = { index, playlist -> "ya_${playlist.kind ?: playlist.uid}_$index" }) { index, playlist ->
                                    val kind = playlist.kind
                                    val cleanTrackId = (track.realId?.ifBlank { null } ?: track.id).removePrefix("local:").substringBefore(":")
                                    val rawTrackId = track.id.removePrefix("local:").substringBefore(":")
                                    val isCachedInPlaylist = kind != null && viewModel.userPlaylistsTrackIds[kind]?.let { ids ->
                                        ids.contains(cleanTrackId) || ids.contains(rawTrackId) || ids.contains(track.id)
                                    } == true
                                    val isAlreadyIn = when (yandexPlaylistsWithTrack[kind]) {
                                        true -> true
                                        false -> false
                                        null -> isCachedInPlaylist
                                    }

                                    val isCleanIdNumeric = cleanTrackId.toLongOrNull() != null

                                    LaunchedEffect(kind, cleanTrackId) {
                                        if (kind != null && !isCachedInPlaylist && !yandexPlaylistsWithTrack.containsKey(kind)) {
                                            val details = viewModel.loadYandexPlaylistDetails(playlist)
                                            val hasTrack = details?.tracks?.any { item ->
                                                val itemCleanId = item.id.substringBefore(":")
                                                if (isCleanIdNumeric) {
                                                    itemCleanId == cleanTrackId
                                                } else {
                                                    item.title.isNotBlank() &&
                                                    item.title.equals(track.title, ignoreCase = true) &&
                                                    (track.artists.isEmpty() || track.artists.any { a ->
                                                        item.artist.contains(a.name, ignoreCase = true) || a.name.contains(item.artist, ignoreCase = true)
                                                    })
                                                }
                                            } == true
                                            yandexPlaylistsWithTrack[kind] = hasTrack
                                        }
                                    }

                                    val rowShape = animateCornersAsState(
                                        if (isDejaVu) RoundedCornerShape(0.dp)
                                        else ConnectedShapes.Card.inColumn(index, viewModel.userPlaylists.size)
                                    )
                                    val rowBg by animateColorAsState(
                                        targetValue = if (isAlreadyIn) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                        } else {
                                            Color.White.copy(alpha = 0.065f)
                                        },
                                        animationSpec = FluidMotion.defaultTween(160),
                                        label = "addYaBg$index"
                                    )
                                    val rowBorder by animateColorAsState(
                                        targetValue = if (isAlreadyIn) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                                        } else {
                                            Color.White.copy(alpha = 0.13f)
                                        },
                                        animationSpec = FluidMotion.defaultTween(160),
                                        label = "addYaBorder$index"
                                    )

                                    Surface(
                                        shape = rowShape,
                                        color = rowBg,
                                        border = BorderStroke(0.75.dp, rowBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .animatedListItem(this, allowPlacement = !yandexListState.isScrollInProgress)
                                            .pointerHoverIcon(if (isActionInProgress) PointerIcon.Default else PointerIcon.Hand)
                                            .clickable(enabled = !isActionInProgress) {
                                                isActionInProgress = true
                                                if (isAlreadyIn) {
                                                    viewModel.removeTrackFromYandexPlaylist(playlist, track) { success ->
                                                        isActionInProgress = false
                                                        if (success && kind != null) {
                                                            yandexPlaylistsWithTrack[kind] = false
                                                        }
                                                    }
                                                } else {
                                                    viewModel.addTrackToYandexPlaylist(playlist, track) { success ->
                                                        isActionInProgress = false
                                                        if (success && kind != null) {
                                                            yandexPlaylistsWithTrack[kind] = true
                                                            onDismiss()
                                                        }
                                                    }
                                                }
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Cloud,
                                                    contentDescription = null,
                                                    tint = if (isAlreadyIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Column {
                                                    Text(
                                                        text = playlist.title,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${playlist.trackCount} треков в облаке",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }

                                            AnimatedRowPill(visible = isAlreadyIn, gap = 6.dp) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = "В плейлисте",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                    GlassIconAction(
                                                        icon = Icons.Filled.DeleteOutline,
                                                        contentDescription = "Убрать из плейлиста",
                                                        size = 28.dp,
                                                        enabled = !isActionInProgress,
                                                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.9f),
                                                        onClick = {
                                                            isActionInProgress = true
                                                            viewModel.removeTrackFromYandexPlaylist(playlist, track) { success ->
                                                                isActionInProgress = false
                                                                if (success && kind != null) {
                                                                    yandexPlaylistsWithTrack[kind] = false
                                                                }
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                            }
                            PlatformScrollbar(state = yandexListState, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Подсказка об облачной синхронизации
                    if (!isCompact) Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudDone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Трек мгновенно появится в вашем аккаунте Яндекс Музыки",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                } else if (selectedTab == 2) {
                    // ==================== 📁 ВКЛАДКА: СОХРАНИТЬ КАК (СИСТЕМНЫЙ ДИАЛОГ) ====================
                    TrackHeaderBackdrop(fileTabScrollState)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(fileTabScrollState)
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.34f),
                            contentPadding = PaddingValues(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                                Column {
                                    Text(
                                        text = "Системное окно сохранения файла",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Откроется окно проводника. Вы сможете выбрать любую папку и при необходимости изменить имя файла прямо в нём.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = "Имя файла по умолчанию:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = defaultFileName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        GlassPrimaryButton(
                            onClick = {
                                val savePath = pickSaveFile(defaultFileName)
                                if (!savePath.isNullOrBlank()) {
                                    isSavingToFile = true
                                    viewModel.saveTrackToFilePath(track, savePath) {
                                        isSavingToFile = false
                                        onDismiss()
                                    }
                                }
                            },
                            enabled = !isSavingToFile,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            if (isSavingToFile) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Сохранение...")
                            } else {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Выбрать папку и сохранить", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
            }
            }
            AppDialogSurface(
                modifier = sheetModifier,
                isDarkTheme = isDarkTheme
            ) {
                sheetBody()
            }
        }
    }
}

@Composable
private fun QueueActionRow(
    title: String,
    icon: ImageVector,
    highlighted: Boolean = false,
    shape: CornerBasedShape = RoundedCornerShape(14.dp),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        Row(
            modifier = modifier
                .clip(DejaVuShapes.ControlShape)
                .winampOutsetBevel(
                    bevelWidth = 1.5.dp,
                    surfaceColor = if (highlighted) DejaVuColors.PlaylistSelectedBg else DejaVuColors.ChassisElevated,
                    lightColor = if (highlighted) DejaVuColors.LcdCyan.copy(alpha = 0.6f) else DejaVuColors.BevelLight,
                    darkColor = DejaVuColors.BevelDark
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClick = onClick
                )
                .pointerHoverIcon(PointerIcon.Hand)
                .heightIn(min = 42.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WinampLcdBox(modifier = Modifier.size(24.dp), showDotGrid = false) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = if (highlighted) DejaVuColors.LcdAmber else DejaVuColors.LcdGreen,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) DejaVuColors.LcdAmber else DejaVuColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        return
    }

    val accent = MaterialTheme.colorScheme.primary
    val rowShape = animateCornersAsState(shape)
    val background = if (highlighted) {
        Modifier.background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.22f), accent.copy(alpha = 0.06f))))
    } else Modifier

    Row(
        modifier = modifier
            .clip(rowShape)
            .background(Color.White.copy(alpha = 0.065f))
            .then(background)
            .border(
                0.75.dp,
                if (highlighted) accent.copy(alpha = 0.40f) else Color.White.copy(alpha = 0.14f),
                rowShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .heightIn(min = 42.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier.size(24.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (highlighted) accent.copy(alpha = 0.18f)
                    else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PlaylistSectionHeader(title: String, enabled: Boolean = true, onCreate: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        GlassIconAction(
            icon = Icons.Filled.Add,
            contentDescription = "Создать плейлист",
            size = 34.dp,
            enabled = enabled,
            tint = MaterialTheme.colorScheme.primary,
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.34f),
            onClick = onCreate
        )
    }
}
