package io.github.audiz.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.audiz.loadAppConfig
import io.github.audiz.saveAppConfig

internal val homeSections = linkedMapOf("resume" to "Продолжить воспроизведение", "personal" to "Для вас", "local" to "Мои папки и плейлисты")
internal val homeTiles = linkedMapOf("wave" to "Моя волна", "downloads" to "Скачанное", "likes" to "Мне нравится", "library" to "Медиатека", "history" to "История", "devices" to "Устройства")

internal class HomeOrder {
    private val defaults = homeTiles.keys + homeSections.keys
    private val stored = loadAppConfig("homeLayoutOrder").orEmpty().split(',')
    var saved by mutableStateOf(normalize(stored))
        private set
    var draft by mutableStateOf<List<String>?>(null)
        private set
    private fun normalize(ids: List<String>): List<String> {
        val expanded = if ("quick" in ids) ids.filter { it in homeSections || it == "wave" || it == "quick" }
            .flatMap { if (it == "quick") ids.filter { tile -> tile in homeTiles && tile != "wave" } else listOf(it) }
        else ids
        return (expanded.filter { it in defaults } + defaults).distinct()
    }
    private fun readFlags(prefix: String) = stored.filter { it.startsWith(prefix) }
        .map { it.removePrefix(prefix) }.filter { it in defaults }.toSet()

    private val legacyWave = if ("bento2" in stored) emptySet() else setOf("wave")
    private val widths = readFlags("wide=") + legacyWave
    private val heights = readFlags("tall=") + legacyWave
    private val initialSizes = homeTiles.keys.associateWith { id ->
        TileSize(if (id in widths) 12 else defaultWidth(id), if (id in heights) 2 else 1)
    }.toMutableMap().apply {
        for (entry in stored) {
            val parts = entry.split(':')
            if (parts.size != 4 || parts[0] !in homeTiles) continue
            val w = parts[1].toIntOrNull() ?: continue
            val h = parts[2].toIntOrNull() ?: continue
            val cell = parts[3].toIntOrNull() ?: continue
            if (h !in 1..3) continue
            if ("bento4" in stored) {
                if (w in tileWidths && cell in -1..1799) put(parts[0], TileSize(w, h, cell))
            } else if ("bento3" in stored) {
                if (w * 2 in tileWidths && cell in -1..899) put(parts[0], TileSize(w * 2, h, if (cell < 0) -1 else cell * 2))
            } else if (w in 1..3 && cell in -1..299) {
                put(parts[0], TileSize(w * 6, h, if (cell < 0) -1 else cell * 6))
            }
        }
    }
    init {
        if ("bento3" !in stored && initialSizes.all { (id, value) ->
                value == (if (id == "wave") TileSize(12, 2) else TileSize()) || value == defaultTileSize(id)
            }) homeTiles.keys.forEach { initialSizes[it] = defaultTileSize(it) }
    }
    private data class Snapshot(val ids: List<String>, val sizes: Map<String, TileSize>, val hidden: Set<String>)
    private var baseline = Snapshot(saved, initialSizes, readFlags("hide=") +
        if ("hide=quick" in stored) homeTiles.keys - "wave" else emptySet())
    private var sizes by mutableStateOf(baseline.sizes)
    var hidden by mutableStateOf(baseline.hidden)
        private set
    private val past = mutableStateListOf<Snapshot>()
    private val future = mutableStateListOf<Snapshot>()
    private var gesture: Snapshot? = null
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    fun size(id: String) = sizes[id] ?: TileSize()
    private fun snapshot() = Snapshot(draft ?: saved, sizes, hidden)
    val changed get() = snapshot() != baseline
    private fun applySnapshot(state: Snapshot) {
        draft = state.ids
        sizes = state.sizes
        hidden = state.hidden
    }
    fun beginGesture() { gesture = snapshot() }
    fun finishGesture(completed: Boolean) {
        val old = gesture ?: return
        gesture = null
        if (!completed) {
            if (draft != null) applySnapshot(old)
        } else if (old != snapshot()) {
            past.add(old)
            future.clear()
        }
    }
    private fun change(action: () -> Unit) {
        if (draft == null) return
        val discrete = gesture == null
        if (discrete) beginGesture()
        action()
        if (discrete) finishGesture(true)
    }
    fun undo() {
        if (!canUndo || gesture != null) return
        future.add(snapshot())
        applySnapshot(past.removeAt(past.lastIndex))
    }
    fun redo() {
        if (!canRedo || gesture != null) return
        past.add(snapshot())
        applySnapshot(future.removeAt(future.lastIndex))
    }
    fun hide(id: String) = change { hidden = hidden + id }
    fun restore(id: String) = change { hidden = hidden - id }
    fun previewResize(id: String, next: TileSize, neighbor: String?, row: Int, left: Boolean) {
        val original = gesture?.sizes ?: return
        sizes = original
        if (next == original[id]) return
        if (neighbor == null || next.width == original[id]?.width) {
            resize(id, next)
            return
        }
        val other = original.getValue(neighbor)
        val remaining = 18 - next.width
        val origin = row * 18
        val moved = if (remaining < 6) other.copy(width = 6, cell = origin + next.height * 18)
            else other.copy(width = remaining, cell = origin + if (left) next.width else 0)
        resize(id, next.copy(cell = origin + if (left) 0 else remaining))
        resize(neighbor, moved)
    }

    fun resize(id: String, value: TileSize) = change {
        if (value.cell < 0) {
            sizes = sizes + (id to value)
            return@change
        }
        val anchor = value.cell - (value.cell % 18 + value.width - 18).coerceAtLeast(0)
        val visible = draft.orEmpty().filterNot { it in hidden }
        val index = visible.indexOf(id)
        if (index < 0) return@change
        val group = visible.take(index).takeLastWhile { it in homeTiles } +
            visible.drop(index).takeWhile { it in homeTiles }
        val x = anchor % 18
        val y = anchor / 18
        sizes = sizes.mapValues { (key, old) ->
            when {
                key == id -> value.copy(cell = anchor)
                key !in group || old.cell < 0 -> old
                old.cell % 18 < x + value.width && old.cell % 18 + old.width > x &&
                    old.cell / 18 < y + value.height && old.cell / 18 + old.height > y -> old.copy(cell = -1)
                else -> old
            }
        }
    }
    fun begin() {
        past.clear()
        future.clear()
        applySnapshot(baseline)
    }
    fun cancel() {
        gesture = null
        applySnapshot(baseline)
        draft = null
    }
    fun reset() = change {
        hidden = emptySet()
        sizes = homeTiles.keys.associateWith { defaultTileSize(it) }
        draft = defaults.toList()
    }
    fun save() {
        val ids = draft ?: return
        if (changed) {
            val dimensions = sizes.map { (id, size) -> "$id:${size.width}:${size.height}:${size.cell}" }
            saveAppConfig("homeLayoutOrder", (ids + "bento2" + "bento3" + "bento4" + dimensions + hidden.map { "hide=$it" }).joinToString(","))
            saved = ids
            baseline = snapshot()
        }
        cancel()
    }
    fun move(id: String, delta: Int) = change {
        val list = draft.orEmpty().toMutableList()
        val from = list.indexOf(id)
        val to = from + delta
        if (from >= 0 && to in list.indices && from != to) {
            val other = list[to]
            if (id in homeTiles) {
                val destination = size(other).cell
                sizes = sizes + (id to size(id).copy(cell = destination))
                if (other in homeTiles) sizes = sizes + (other to size(other).copy(cell = -1))
            }
            list.add(to, list.removeAt(from))
            draft = list
        }
    }
}

// One standard tile spans six of eighteen grid tracks.
internal val tileWidths = listOf(6, 8, 9, 10, 12, 18)
private fun defaultWidth(id: String) = if (id == "downloads" || id == "likes") 8 else 6
internal fun defaultTileSize(id: String) = if (id == "wave") TileSize(12, 2) else TileSize(defaultWidth(id))
internal data class TileSize(val width: Int = 6, val height: Int = 1, val cell: Int = -1)

@Composable
internal fun HomeOrderActions(order: HomeOrder) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        IconButton(onClick = order::undo, enabled = order.canUndo) { Icon(Icons.Filled.Undo, "Отменить действие") }
        IconButton(onClick = order::redo, enabled = order.canRedo) { Icon(Icons.Filled.Redo, "Повторить действие") }
        for ((label, action) in listOf("Отменить" to order::cancel, "Готово" to order::save)) {
            val enabled = label == "Готово" || order.changed
            Box(Modifier.heightIn(min = 44.dp)
                .liquidGlassOpticalSurface(16.dp, variant = LiquidGlassVariant.OPTICAL_GLASS, isDarkTheme = isAppThemeDark())
                .clickable(enabled = enabled, role = Role.Button, onClick = action)
                .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f))
            }
        }
    }
}


@Composable
internal fun HomeAddMenu(order: HomeOrder) {
    if (order.draft == null || order.hidden.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("Добавить на Главную") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((id, title) in homeSections + homeTiles) if (id in order.hidden) {
                DropdownMenuItem(text = { Text(title) }, onClick = { order.restore(id); open = false })
            }
        }
    }
}
