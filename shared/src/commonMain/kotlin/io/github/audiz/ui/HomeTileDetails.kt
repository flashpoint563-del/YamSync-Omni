package io.github.audiz.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.audiz.*
import io.github.audiz.models.effectiveCoverUri
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive

@Composable
internal fun ExpandedHomeTile(
    viewModel: SearchViewModel, id: String, icon: ImageVector, accent: Color,
    subtitle: String, onClick: () -> Unit, modifier: Modifier, retro: Boolean
) {
    val path = viewModel.musicStoragePath.trim()
    val count = if (id == "likes") viewModel.likedTrackIds.size else 0
    val current = if (id == "history") viewModel.playerTrackId else null
    val tracks by produceState(emptyList<io.github.audiz.models.FullTrackInfo>(), id, path, count, current) {
        if (path.isBlank()) return@produceState
        value = withContext(DispatcherIO) {
            runCatching {
                when (id) {
                    "history", "likes" -> loadPlaylistTracksCache(path, id).take(4)
                    "downloads" -> loadFolderScanCache(path, path)
                    else -> emptyList()
                }
            }.getOrDefault(emptyList())
        }
    }
    val bytes by produceState<Long?>(null, tracks, id) {
        if (id != "downloads" || tracks.isEmpty()) return@produceState
        value = withContext(DispatcherIO) {
            tracks.sumOf { track ->
                ensureActive()
                runCatching { getFileSize(track.realId ?: track.id.removePrefix("local:")) }
                    .getOrDefault(0L).coerceAtLeast(0L)
            }
        }
    }
    val shape = RoundedCornerShape(if (retro) 5.dp else 22.dp)
    val fg = if (retro) Color.White else MaterialTheme.colorScheme.onSurface
    val background = if (retro) Color(0xff20252b) else MaterialTheme.colorScheme.surfaceContainer
    BoxWithConstraints(modifier.clip(shape).background(background).background(accent.copy(alpha = 0.08f))
        .border(1.dp, accent.copy(alpha = 0.28f), shape).clickable(onClick = onClick).padding(10.dp)) {
        val tall = maxHeight > 120.dp
        val wide = maxWidth > 158.dp
        val limit = if (maxHeight > 220.dp) 4 else if (tall) 3 else 1
        val info = when (id) {
            "downloads" -> if (tracks.isEmpty()) subtitle else "Треков — ${tracks.size}" +
                (bytes?.takeIf { it > 0 }?.let { " · ${it / 1048576} МБ" } ?: "")
            "likes" -> "Треков — $count"
            "devices" -> subtitle
            "history" -> if (tracks.isEmpty()) "Недавние треки" else ""
            else -> ""
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            if (wide) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(22.dp), tint = accent)
                Spacer(Modifier.width(6.dp))
                Text(homeTiles.getValue(id), color = fg, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            } else {
                Icon(icon, null, Modifier.size(24.dp), tint = accent)
                Text(homeTiles.getValue(id), color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 2)
            }
            if (info.isNotBlank()) Text(info, color = fg.copy(alpha = 0.78f),
                style = MaterialTheme.typography.bodySmall, maxLines = if (tall) 3 else 1, overflow = TextOverflow.Ellipsis)
            if (id == "history") for (track in tracks.take(limit)) {
                Text(track.title, color = fg, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (id == "likes" && tracks.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (track in tracks.take(if (wide) 4 else 2)) {
                        val image = rememberCoverBitmap(track.effectiveCoverUri, size = 128)
                        if (image != null) Image(image, null, Modifier.size(if (tall) 38.dp else 24.dp)
                            .clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
                    }
                }
            }
            if (id == "library") {
                val album = viewModel.playerAlbumId != null
                @Composable fun shortcut(label: String, click: () -> Unit) {
                    Text(label, Modifier.clickable(onClick = click).padding(vertical = 7.dp),
                        color = fg, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                if (wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    shortcut("Плейлисты", onClick)
                    if (album) shortcut("Альбом трека") { viewModel.openCurrentTrackAlbum() }
                } else {
                    shortcut("Плейлисты", onClick)
                    if (album) shortcut("Альбом трека") { viewModel.openCurrentTrackAlbum() }
                }
            }
        }
    }
}

@Composable
internal fun HomeWaveTile(viewModel: SearchViewModel, modifier: Modifier, themes: () -> Unit, retro: Boolean) {
    val active = viewModel.isWaveMode && (viewModel.playerIsPlaying || viewModel.playerIsPaused)
    val playing = active && viewModel.playerIsPlaying
    val shape = RoundedCornerShape(if (retro) 5.dp else 22.dp)
    val cover = if (active) rememberCoverBitmap(viewModel.activeWaveTrack?.effectiveCoverUri ?: viewModel.playerCoverUri, 400) else null
    BoxWithConstraints(modifier.clip(shape).background(if (retro) Color(0xff20252b) else Color(0xff584397))
        .clickable(onClick = themes), contentAlignment = Alignment.Center) {
        if (cover != null) Image(cover, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.44f)))
        val tall = maxHeight > 120.dp
        val wide = maxWidth > 158.dp
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val size = viewModel.homeOrder.size("wave")
            val showThemes = size.width != 6 || size.height != 1
            if (showThemes) {
                Text("МОЯ ВОЛНА", Modifier.background(Color.Black.copy(alpha = 0.48f), RoundedCornerShape(50))
                    .padding(horizontal = 8.dp, vertical = 3.dp), color = Color.White,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
            } else Text("Моя волна", color = Color.White, style = MaterialTheme.typography.titleSmall)
            if (tall || (wide && showThemes)) Text(viewModel.currentWaveTitle ?: "Персональная",
                Modifier.padding(horizontal = 8.dp), color = Color.White, maxLines = if (tall) 2 else 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            if (active && tall) Text(viewModel.activeWaveTrack?.title.orEmpty(), Modifier.padding(8.dp),
                color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            @Composable fun themesButton() {
                Text("Все темы", Modifier.clip(RoundedCornerShape(50)).clickable(onClick = themes)
                    .background(Color.White.copy(alpha = 0.2f)).padding(horizontal = 9.dp, vertical = 7.dp),
                    color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showThemes && !tall) themesButton()
                IconButton(onClick = { if (active) viewModel.togglePlayPauseWave() else viewModel.selectWaveTheme() }) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (playing) "Пауза" else "Включить волну", tint = Color.White)
                }
                if (active && wide && (tall || this@BoxWithConstraints.maxWidth >= 190.dp)) IconButton(onClick = { viewModel.playNextWaveTrack() }) {
                    Icon(Icons.Filled.SkipNext, "Следующий трек", tint = Color.White)
                }
            }
            if (showThemes && tall) themesButton()
        }
    }
}
