package io.github.audiz.ui.sync

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.audiz.acquireSyncScreenWakeLock
import io.github.audiz.models.YamSyncDiffState
import io.github.audiz.sync.YamSyncManager
import io.github.audiz.ui.BackHandler
import io.github.audiz.ui.GlassDivider
import io.github.audiz.ui.GlassDragHandle
import io.github.audiz.ui.GlassSegmentedControl
import io.github.audiz.ui.LiquidGlassDarkThemeOverlay
import io.github.audiz.ui.LiquidGlassTokens
import io.github.audiz.ui.LiquidGlassVariant
import io.github.audiz.ui.isAppThemeDark
import io.github.audiz.ui.liquidGlassOpticalSurface

/**
 * ⚡ Главный диалог управления P2P Wi-Fi синхронизацией YamSync
 */
@Composable
fun YamSyncDialog(
    syncManager: YamSyncManager,
    @Suppress("UNUSED_PARAMETER") designStyle: io.github.audiz.ui.AppDesignStyle = io.github.audiz.ui.AppDesignStyle.LIQUID_GLASS,
    onDismiss: () -> Unit
) {
    val keepScreenAwake = syncManager.isConnected
    DisposableEffect(keepScreenAwake) {
        val release = if (keepScreenAwake) acquireSyncScreenWakeLock() else ({})
        onDispose { release() }
    }

    BackHandler(enabled = true, onBack = onDismiss)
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
                .padding(horizontal = 12.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            val isCompact = maxWidth < 600.dp
            val dialogWidth = if (isCompact) maxWidth else minOf(maxWidth - 24.dp, 580.dp)
            val dialogHeight = if (isCompact) maxHeight else minOf(maxHeight - 24.dp, 680.dp)

            val isDarkTheme = isAppThemeDark()

            val dialogContent: @Composable () -> Unit = {
                var selectedTabIndex by remember { mutableIntStateOf(0) }

                Column(modifier = Modifier.fillMaxSize()) {
                    GlassDragHandle()

                    // 1. Шапка: устройство и статус соединения
                    YamSyncDialogHeader(syncManager = syncManager, onDismiss = onDismiss)

                    // 2. Вкладки: Связь • Плейлисты • Треки
                    val playlistsCount = syncManager.playlistDiffs.count { it.state != YamSyncDiffState.IDENTICAL }
                    val tracksCount = syncManager.missingFiles.size
                    GlassSegmentedControl(
                        labels = listOf(
                            "Связь",
                            if (playlistsCount > 0) "Плейлисты · $playlistsCount" else "Плейлисты",
                            if (tracksCount > 0) "Треки · $tracksCount" else "Треки"
                        ),
                        selectedIndex = selectedTabIndex,
                        onSelect = { selectedTabIndex = it },
                        weightByLength = true,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    GlassDivider()

                    // 3. Содержимое активной вкладки
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (selectedTabIndex) {
                            0 -> YamSyncPairingTab(syncManager = syncManager, isCompact = isCompact)
                            1 -> YamSyncPlaylistsTab(syncManager = syncManager)
                            2 -> YamSyncFilesTab(syncManager = syncManager)
                        }
                    }
                }
            }

            val innerModifier = Modifier
                .width(dialogWidth)
                .height(dialogHeight)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )

            LiquidGlassDarkThemeOverlay {
                Box(
                    modifier = innerModifier.liquidGlassOpticalSurface(
                        cornerRadius = LiquidGlassTokens.DialogCornerRadius,
                        variant = LiquidGlassVariant.DARK_LIQUID_GLASS,
                        isDarkTheme = isDarkTheme
                    )
                ) {
                    dialogContent()
                }
            }
        }
    }
}
