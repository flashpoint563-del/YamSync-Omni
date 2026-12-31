package io.github.audiz.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.audiz.SearchViewModel
import io.github.audiz.ui.dejavu.WinampPanel

@Composable
fun UpNextDialog(viewModel: SearchViewModel, onOpenPlaylist: () -> Unit, onDismiss: () -> Unit) {
    val state = viewModel.upNextState
    val isDarkTheme = isAppThemeDark()
    val listState = rememberLazyListState()
    BackHandler(onBack = onDismiss)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            val compact = maxWidth < 540.dp
            val outerPad = if (compact) 14.dp else 18.dp
            val dialogModifier = Modifier.widthIn(max = LiquidGlassTokens.DialogMaxWidth).fillMaxWidth().heightIn(max = maxHeight * 0.9f)
            val bodyContent: @Composable () -> Unit = {
                val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
                val headerBackdrop = remember { HeaderBackdropState() }
                val listResizing = remember { ListRowResizing() }
                CompositionLocalProvider(
                    LocalHeaderBackdrop provides headerBackdrop,
                    LocalListRowResizing provides listResizing
                ) {
                    FloatingBarsLayout(
                        modifier = Modifier.fillMaxWidth(),
                        wrapContentHeight = true,
                        topBar = {
                            GlassFloatingDialogHeader(
                                title = "Далее · ${state.pending.size}",
                                subtitle = "Сейчас: ${viewModel.remoteSession?.track?.title ?: viewModel.playerTrackTitle.ifBlank { "Ничего не играет" }}",
                                icon = Icons.AutoMirrored.Filled.QueueMusic,
                                contentPadding = PaddingValues(start = outerPad, end = outerPad, top = outerPad, bottom = 10.dp),
                                onDismiss = onDismiss
                            )
                        }
                    ) { topHeight, _ ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = outerPad, end = outerPad, top = topHeight + 6.dp, bottom = outerPad),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (state.pending.isEmpty()) {
                                GlassSectionCard(
                                    cornerRadius = 16.dp,
                                    contentPadding = PaddingValues(16.dp)
                                ) {
                                    Text(
                                        text = "Очередь пуста",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Добавляйте треки через «Добавить в плейлист» — они сыграют сразу после текущего трека.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.66f)
                                    )
                                }
                            } else {
                                Text(
                                    text = "Треки очереди играют по порядку",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.58f),
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                TrackHeaderBackdrop(listState)
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.weight(1f, fill = false),
                                    verticalArrangement = Arrangement.spacedBy(if (isDejaVu) 6.dp else LiquidGlassTokens.SegmentGap)
                                ) {
                                    itemsIndexed(state.pending, key = { _, entry -> entry.key }) { index, entry ->
                                        val aiStatus = io.github.audiz.ai.rememberTrackAiStatus(entry.track)
                                        val sourceStatus = io.github.audiz.censor.rememberTrackSourceStatus(entry.track)
                                        val localOnSelectSource = io.github.audiz.censor.LocalOnSelectTrackSource.current
                                        val itemModifier = Modifier
                                            .fillMaxWidth()
                                            .animatedListItem(this, allowPlacement = !listState.isScrollInProgress)
                                        val rowContent: @Composable () -> Unit = {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Text(
                                                            entry.track.title,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = Color.White,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false)
                                                        )
                                                        if (aiStatus.isAiTrack) {
                                                            AiContentBadge(compact = true)
                                                        }
                                                        if (sourceStatus.hasBadge) {
                                                            TrackSourceBadge(
                                                                status = sourceStatus,
                                                                compact = true,
                                                                onClick = localOnSelectSource?.let { cb -> { cb(entry.track) } }
                                                            )
                                                        }
                                                    }
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        Text(
                                                            entry.track.artists.joinToString { it.name },
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = Color.White.copy(alpha = 0.68f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false)
                                                        )
                                                        if (aiStatus.isAiArtist) {
                                                            AiContentBadge(description = "ИИ-исполнитель (Slopless)", compact = true)
                                                        }
                                                    }
                                                }
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    GlassIconAction(
                                                        icon = Icons.Default.ArrowUpward,
                                                        contentDescription = "Раньше",
                                                        size = 30.dp,
                                                        enabled = index > 0,
                                                        onClick = { viewModel.moveUpNext(entry.key, -1) }
                                                    )
                                                    GlassIconAction(
                                                        icon = Icons.Default.ArrowDownward,
                                                        contentDescription = "Позже",
                                                        size = 30.dp,
                                                        enabled = index < state.pending.lastIndex,
                                                        onClick = { viewModel.moveUpNext(entry.key, 1) }
                                                    )
                                                    GlassIconAction(
                                                        icon = Icons.Default.Close,
                                                        contentDescription = "Удалить из очереди",
                                                        size = 30.dp,
                                                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.9f),
                                                        onClick = { viewModel.removeFromUpNext(entry.key) }
                                                    )
                                                }
                                            }
                                        }
                                        if (isDejaVu) {
                                            WinampPanel(
                                                modifier = itemModifier,
                                                elevated = true,
                                                bevelWidth = 1.5.dp
                                            ) {
                                                rowContent()
                                            }
                                        } else {
                                            val rowShape = animateCornersAsState(ConnectedShapes.Card.inColumn(index, state.pending.size))
                                            Surface(
                                                shape = rowShape,
                                                color = Color.White.copy(alpha = 0.065f),
                                                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.13f)),
                                                modifier = itemModifier
                                            ) {
                                                rowContent()
                                            }
                                        }
                                    }
                                }
                            }

                            GlassDivider()
                            Text(
                                "Затем: ${viewModel.upNextContinuationTitle.ifBlank { "исходный плейлист" }}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.66f)
                            )
                            if (isDejaVu) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GlassDangerButton(
                                        onClick = viewModel::clearUpNext,
                                        enabled = state.pending.isNotEmpty()
                                    ) {
                                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Очистить очередь", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (viewModel.hasPlaybackQueue) {
                                        GlassSecondaryButton(onClick = onOpenPlaylist) {
                                            Text("Исходный плейлист", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            } else {
                                val hasQueue = viewModel.hasPlaybackQueue
                                val count = if (hasQueue) 2 else 1
                                ButtonGroupRow(modifier = Modifier.fillMaxWidth()) {
                                    val clearInteraction = remember { MutableInteractionSource() }
                                    GlassDangerButton(
                                        onClick = viewModel::clearUpNext,
                                        enabled = state.pending.isNotEmpty(),
                                        shape = ConnectedShapes.Pill.inRow(0, count),
                                        interactionSource = clearInteraction,
                                        modifier = Modifier.buttonGroupItem(clearInteraction, enabled = state.pending.isNotEmpty())
                                    ) {
                                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Очистить очередь", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (hasQueue) {
                                        val openInteraction = remember { MutableInteractionSource() }
                                        GlassSecondaryButton(
                                            onClick = onOpenPlaylist,
                                            shape = ConnectedShapes.Pill.inRow(1, count),
                                            interactionSource = openInteraction,
                                            modifier = Modifier.buttonGroupItem(openInteraction)
                                        ) {
                                            Text("Исходный плейлист", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            AppDialogSurface(
                modifier = dialogModifier,
                isDarkTheme = isDarkTheme
            ) {
                bodyContent()
            }
        }
    }
}
