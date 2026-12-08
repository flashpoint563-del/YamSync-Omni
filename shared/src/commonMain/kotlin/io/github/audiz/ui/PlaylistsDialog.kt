package io.github.audiz.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.audiz.SearchViewModel
import io.github.audiz.models.LocalPlaylist
import io.github.audiz.models.PlaylistInfo
import io.github.audiz.ui.playlists.*

/**
 * 🗂️ Диалог медиатеки: управление персональными локальными плейлистами
 * и плейлистами из аккаунта Яндекс Музыки.
 */
@Composable
fun PlaylistsDialog(
    viewModel: SearchViewModel,
    onDismiss: () -> Unit,
    onOpenSync: (() -> Unit)? = null,
    selectedTab: Int = 0,
    onSelectTab: ((Int) -> Unit)? = null,
    tabSaveableStateHolder: SaveableStateHolder = rememberSaveableStateHolder(),
    folderScrollPositions: MutableMap<String, Pair<Int, Int>> = remember { mutableStateMapOf() }
) {
    var localSelectedTab by remember { mutableStateOf(selectedTab) }
    val activeTab = if (onSelectTab != null) selectedTab else localSelectedTab
    val setActiveTab: (Int) -> Unit = { idx ->
        if (onSelectTab != null) onSelectTab(idx) else localSelectedTab = idx
    }
    val tabs = listOf(
        GlassSegmentOption("Локальные", icon = Icons.Filled.Folder),
        GlassSegmentOption("Яндекс", icon = Icons.Filled.Cloud)
    )

    var showCreateDialog by remember { mutableStateOf(false) }
    var showAddSourceDialog by remember { mutableStateOf(false) }
    var browsingFolderSource by remember(viewModel.activeBrowsedFolderSource) {
        mutableStateOf(viewModel.activeBrowsedFolderSource)
    }
    var currentFolderPath by remember(browsingFolderSource, viewModel.activeBrowsedFolderPath) {
        val src = browsingFolderSource
        mutableStateOf(
            if (src != null) {
                viewModel.activeBrowsedFolderPath?.takeIf { it.startsWith(src.path) } ?: src.path
            } else ""
        )
    }
    var currentFolderParentPath by remember(browsingFolderSource) { mutableStateOf<String?>(null) }

    var playlistToRename by remember { mutableStateOf<LocalPlaylist?>(null) }
    var playlistToDelete by remember { mutableStateOf<LocalPlaylist?>(null) }
    var yandexPlaylistToRename by remember { mutableStateOf<PlaylistInfo?>(null) }

    val isDarkTheme = isAppThemeDark()

    val exitFolderBrowser: () -> Unit = {
        browsingFolderSource = null
        currentFolderParentPath = null
        viewModel.activeBrowsedFolderSource = null
        viewModel.activeBrowsedFolderPath = null
    }

    val handleDialogBack: () -> Unit = {
        val src = browsingFolderSource
        if (src != null) {
            val parent = currentFolderParentPath
            if (currentFolderPath != src.path && !parent.isNullOrBlank()) {
                currentFolderPath = parent
            } else {
                exitFolderBrowser()
            }
        } else {
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = handleDialogBack,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val bodyContent: @Composable () -> Unit = {
            val headerBackdrop = remember { HeaderBackdropState() }
            CompositionLocalProvider(LocalHeaderBackdrop provides headerBackdrop) {
                FloatingBarsLayout(
                    modifier = Modifier.fillMaxSize(),
                    topBar = {
                        // Верхняя шапка: переключается в режим Проводника по папке
                        if (browsingFolderSource != null) {
                            val src = browsingFolderSource!!
                            GlassFloatingDialogHeader(
                                title = src.name,
                                subtitle = "Проводник по папкам и трекам",
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
                                leadingContent = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        GlassIconAction(
                                            icon = Icons.Filled.Home,
                                            contentDescription = "Домой",
                                            size = 32.dp,
                                            onClick = {
                                                viewModel.resetBrowsedFolder()
                                                onDismiss()
                                            }
                                        )
                                        GlassIconAction(
                                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Назад",
                                            size = 32.dp,
                                            onClick = handleDialogBack
                                        )
                                    }
                                },
                                onDismiss = onDismiss
                            )
                        } else {
                            GlassFloatingDialogHeader(
                                title = "Медиатека",
                                subtitle = "Локальные коллекции и Яндекс Музыка",
                                icon = Icons.Filled.LibraryMusic,
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
                                trailingContent = {
                                    if (onOpenSync != null) {
                                        GlassIconAction(
                                            icon = Icons.Filled.Wifi,
                                            contentDescription = "Синхронизация YamSync",
                                            size = 32.dp,
                                            tint = MaterialTheme.colorScheme.primary,
                                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.34f),
                                            onClick = onOpenSync
                                        )
                                    }
                                },
                                onDismiss = onDismiss
                            ) {
                                Spacer(modifier = Modifier.height(10.dp))
                                GlassSegmentedControl(
                                    options = tabs,
                                    selectedIndex = activeTab,
                                    onSelect = setActiveTab
                                )
                                if (LocalAppDesignStyle.current == AppDesignStyle.LIQUID_GLASS &&
                                    activeTab == 1 && viewModel.currentAccessToken.isNotBlank() &&
                                    viewModel.userPlaylists.isNotEmpty()
                                ) {
                                    viewModel.activePlaylistDownloadProgress?.let { progress ->
                                        Spacer(modifier = Modifier.height(6.dp))
                                        CollectionDownloadPanel(
                                            progress = progress,
                                            onTogglePause = viewModel::togglePlaylistDownloadPause,
                                            onCancel = viewModel::cancelPlaylistDownload,
                                            containerColor = Color.Transparent
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { topHeight, _ ->
                    // Контент вкладок или Проводника
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp)
                    ) {
                        if (browsingFolderSource != null) {
                            LocalFolderBrowserView(
                                viewModel = viewModel,
                                source = browsingFolderSource!!,
                                currentPath = currentFolderPath.ifBlank { browsingFolderSource!!.path },
                                onCurrentPathChange = { currentFolderPath = it },
                                onParentPathChanged = { currentFolderParentPath = it },
                                scrollPositions = folderScrollPositions,
                                onBack = exitFolderBrowser,
                                onDismiss = onDismiss,
                                topPadding = topHeight + 4.dp
                            )
                        } else {
                            when (activeTab) {
                                0 -> tabSaveableStateHolder.SaveableStateProvider("playlists_local_tab") {
                                    LocalPlaylistsTab(
                                        viewModel = viewModel,
                                        onAddSourceClick = { showAddSourceDialog = true },
                                        onOpenSource = {
                                            viewModel.openCustomSource(it)
                                            onDismiss()
                                        },
                                        onBrowseFolder = { src ->
                                            currentFolderPath = src.path
                                            currentFolderParentPath = null
                                            browsingFolderSource = src
                                        },
                                        onCreateClick = { showCreateDialog = true },
                                        onRenameClick = { playlistToRename = it },
                                        onDeleteClick = { playlistToDelete = it },
                                        onOpenPlaylist = {
                                            viewModel.openLocalPlaylist(it, autoPlayFirst = true)
                                            onDismiss()
                                        },
                                        onOpenSync = onOpenSync,
                                        onDismiss = onDismiss,
                                        topPadding = topHeight + 4.dp
                                    )
                                }
                                1 -> tabSaveableStateHolder.SaveableStateProvider("playlists_yandex_tab") {
                                    YandexUserPlaylistsTab(
                                        viewModel = viewModel,
                                        onOpenPlaylist = {
                                            viewModel.loadPlaylist(it)
                                            onDismiss()
                                        },
                                        onRenameClick = { yandexPlaylistToRename = it },
                                        onDismiss = onDismiss,
                                        topPadding = topHeight + 4.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        AppDialogSurface(
            modifier = Modifier
                .contentColumn(LiquidGlassTokens.DialogMaxWidth)
                .padding(horizontal = 8.dp, vertical = 12.dp)
                .fillMaxHeight(0.92f),
            isDarkTheme = isDarkTheme
        ) {
            bodyContent()
        }
    }

    // Вспомогательные диалоговые окна действий с плейлистами и источниками
    if (showAddSourceDialog) {
        AddSourceDialog(
            viewModel = viewModel,
            onDismiss = { showAddSourceDialog = false }
        )
    }

    if (showCreateDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { title, desc ->
                viewModel.createLocalPlaylist(title, desc)
                showCreateDialog = false
            }
        )
    }

    playlistToRename?.let { pl ->
        RenameLocalPlaylistDialog(
            playlist = pl,
            onDismiss = { playlistToRename = null },
            onConfirm = { newTitle ->
                viewModel.renameLocalPlaylist(pl.id, newTitle)
                playlistToRename = null
            }
        )
    }

    playlistToDelete?.let { target ->
        DeletePlaylistConfirmDialog(
            playlist = target,
            onDismiss = { playlistToDelete = null },
            onConfirm = {
                viewModel.deleteLocalPlaylist(target.id, deleteDownloadedTracks = true)
                playlistToDelete = null
            }
        )
    }

    yandexPlaylistToRename?.let { pl ->
        RenameYandexPlaylistDialog(
            playlist = pl,
            onDismiss = { yandexPlaylistToRename = null },
            onConfirm = { newTitle ->
                viewModel.renameYandexPlaylist(pl, newTitle) { success ->
                    if (success) {
                        yandexPlaylistToRename = null
                    }
                }
            }
        )
    }
}
