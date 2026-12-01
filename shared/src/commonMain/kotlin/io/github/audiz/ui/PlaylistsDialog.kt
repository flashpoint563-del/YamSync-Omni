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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    onOpenSync: (() -> Unit)? = null
) {
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf(
        GlassSegmentOption("Локальные", icon = Icons.Filled.Folder),
        GlassSegmentOption("Яндекс", icon = Icons.Filled.Cloud)
    )

    var showCreateDialog by remember { mutableStateOf(false) }
    var showAddSourceDialog by remember { mutableStateOf(false) }
    var browsingFolderSource by remember(viewModel.activeBrowsedFolderSource) {
        mutableStateOf(viewModel.activeBrowsedFolderSource)
    }

    var playlistToRename by remember { mutableStateOf<LocalPlaylist?>(null) }
    var playlistToDelete by remember { mutableStateOf<LocalPlaylist?>(null) }
    var yandexPlaylistToRename by remember { mutableStateOf<PlaylistInfo?>(null) }

    val isDarkTheme = isAppThemeDark()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val bodyContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Верхняя шапка: переключается в режим Проводника по папке
                if (browsingFolderSource != null) {
                    val src = browsingFolderSource!!
                    GlassDialogHeader(
                        title = src.name,
                        subtitle = "Проводник по папкам и трекам",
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
                                    contentDescription = "Назад к медиатеке",
                                    size = 32.dp,
                                    onClick = {
                                        browsingFolderSource = null
                                        viewModel.activeBrowsedFolderSource = null
                                        viewModel.activeBrowsedFolderPath = null
                                    }
                                )
                            }
                        },
                        onDismiss = onDismiss
                    )
                } else {
                    GlassDialogHeader(
                        title = "Медиатека",
                        subtitle = "Локальные коллекции и Яндекс Музыка",
                        icon = Icons.Filled.LibraryMusic,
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
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    GlassSegmentedControl(
                        options = tabs,
                        selectedIndex = selectedTab,
                        onSelect = { selectedTab = it }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Контент вкладок или Проводника
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (browsingFolderSource != null) {
                        LocalFolderBrowserView(
                            viewModel = viewModel,
                            source = browsingFolderSource!!,
                            onBack = {
                                browsingFolderSource = null
                                viewModel.activeBrowsedFolderSource = null
                                viewModel.activeBrowsedFolderPath = null
                            },
                            onDismiss = onDismiss
                        )
                    } else {
                        when (selectedTab) {
                            0 -> LocalPlaylistsTab(
                                viewModel = viewModel,
                                onAddSourceClick = { showAddSourceDialog = true },
                                onOpenSource = {
                                    viewModel.openCustomSource(it)
                                    onDismiss()
                                },
                                onBrowseFolder = { browsingFolderSource = it },
                                onCreateClick = { showCreateDialog = true },
                                onRenameClick = { playlistToRename = it },
                                onDeleteClick = { playlistToDelete = it },
                                onOpenPlaylist = {
                                    viewModel.openLocalPlaylist(it, autoPlayFirst = true)
                                    onDismiss()
                                },
                                onOpenSync = onOpenSync,
                                onDismiss = onDismiss
                            )
                            1 -> YandexUserPlaylistsTab(
                                viewModel = viewModel,
                                onOpenPlaylist = {
                                    viewModel.loadPlaylist(it)
                                    onDismiss()
                                },
                                onRenameClick = { yandexPlaylistToRename = it },
                                onDismiss = onDismiss
                            )
                        }
                    }
                }
            }
        }
        LiquidGlassDarkThemeOverlay {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 12.dp)
                    .fillMaxHeight(0.92f)
                    .liquidGlassOpticalSurface(
                        cornerRadius = LiquidGlassTokens.DialogCornerRadius,
                        variant = LiquidGlassVariant.DARK_LIQUID_GLASS,
                        isDarkTheme = isDarkTheme
                    )
            ) {
                bodyContent()
            }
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
