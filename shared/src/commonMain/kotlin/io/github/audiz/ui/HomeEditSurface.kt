package io.github.audiz.ui

import androidx.compose.animation.core.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

private data class Handle(val id: String, val resize: Boolean)
private class TileGrid {
    var bounds: LayoutCoordinates? = null
    var ids = emptyList<String>()
    var cells = emptyMap<Int, String>()
    var step = Offset.Zero
    var rows = 0
    var classic = false
}

private class HomeDrag {
    val grids = mutableSetOf<TileGrid>()
    val handles = mutableMapOf<Handle, LayoutCoordinates>()
    val slots = mutableMapOf<String, LayoutCoordinates>()
    var root: LayoutCoordinates? = null
    var active by mutableStateOf<Handle?>(null)
    var finger by mutableStateOf(Offset.Zero)
    var snapped by mutableStateOf(false)
    var grab = Offset.Zero
    var target by mutableStateOf<String?>(null)
    var startSize = IntSize.Zero
    var delta by mutableStateOf(Offset.Zero)
    var scrollDistance = 0f
    var lastPosition = Offset.Unspecified
    var deadZone = 0f
    fun updateTarget(order: HomeOrder) {
        val id = active?.id ?: return
        val position = finger + Offset(0f, scrollDistance)
        if (lastPosition != Offset.Unspecified && (position - lastPosition).getDistance() < deadZone) return
        val grid = grids.firstOrNull { id in it.ids && it.bounds?.isAttached == true }
        if (grid != null && grid.step.x > 0f) {
            val local = finger - grid.bounds!!.localToRoot(Offset.Zero)
            val col = (local.x / grid.step.x).toInt()
            val row = (local.y / grid.step.y).toInt()
            val cell = row * 18 + col
            if (local.x >= 0 && local.y >= 0 && col in 0..17 && row in 0..grid.rows && cell <= 1799) {
                val occupant = if (grid.classic) grid.ids.firstOrNull {
                    val slot = slots[it]
                    slot != null && slot.isAttached && slot.boundsInRoot().contains(finger)
                } else grid.cells[cell]
                if (occupant == id) return
                val size = order.size(id)
                val targetCell = if (grid.classic && occupant != null)
                    grid.cells.entries.firstOrNull { it.value == occupant }?.key ?: cell else cell
                val destination = targetCell - (targetCell % 18 + size.width - 18).coerceAtLeast(0)
                if (destination != size.cell) {
                    if (occupant != null) {
                        val ids = order.draft ?: return
                        order.move(id, ids.indexOf(occupant) - ids.indexOf(id))
                    }
                    order.resize(id, size.copy(cell = destination))
                    target = "cell$destination"
                    lastPosition = position
                }
                return
            }
        }
        val nearest = slots.entries.filter { it.value.isAttached && !it.value.boundsInRoot().isEmpty }
            .minByOrNull { (_, slot) ->
                val r = slot.boundsInRoot()
                val closest = Offset(finger.x.coerceIn(r.left, r.right), finger.y.coerceIn(r.top, r.bottom))
                (finger - closest).getDistanceSquared()
            }?.key ?: return
        target = nearest
        val ids = order.draft ?: return
        if (nearest != id) {
            order.move(id, ids.indexOf(nearest) - ids.indexOf(id))
            lastPosition = position
        }
    }
}
private val LocalDrag = staticCompositionLocalOf { HomeDrag() }

@Composable
internal fun rememberWaveDragCenter(): () -> Offset? {
    val drag = LocalDrag.current
    return remember(drag) {
        {
            if (drag.active == Handle("wave", false)) {
                drag.finger - drag.grab + Offset(drag.startSize.width / 2f, drag.startSize.height / 2f)
            } else null
        }
    }
}

@Composable
internal fun HomeEditSurface(order: HomeOrder, modifier: Modifier, content: @Composable () -> Unit) {
    val drag = remember { HomeDrag() }
    val feedback = LocalHapticFeedback.current
    val editing = order.draft != null
    if (editing) BackHandler(onBack = order::cancel)
    val gestures = if (!editing) Modifier.pointerInput(order, editing) {
        detectTapGestures(onLongPress = {
            feedback.performHapticFeedback(HapticFeedbackType.LongPress)
            order.begin()
        })
    } else Modifier.onGloballyPositioned { drag.root = it }
        .pointerInput(order, editing) {
            awaitEachGesture {
                val down = awaitFirstDown(false, PointerEventPass.Initial)
                val root = drag.root ?: return@awaitEachGesture
                val start = root.localToRoot(down.position)
                val hit = drag.handles.filterValues { it.isAttached && it.boundsInRoot().contains(start) }.keys
                val handle = hit.firstOrNull { it.resize } ?: hit.firstOrNull() ?: return@awaitEachGesture
                val initial = order.size(handle.id)
                val grid = drag.grids.firstOrNull { handle.id in it.ids }
                val cells = grid?.cells.orEmpty()
                val cell = cells.entries.firstOrNull { it.value == handle.id }?.key ?: 0
                val row = cell / 18
                val column = cell % 18
                val left = column == 0
                val neighbor = cells[row * 18 + if (left) 17 else 0]?.takeIf { id ->
                    grid?.classic == false && id != handle.id &&
                        order.size(id).width + initial.width == 18 &&
                        cells.entries.firstOrNull { it.value == id }?.key?.div(18) == row &&
                        order.size(id).height == initial.height
                }
                val step = grid?.step?.x?.takeIf { it > 0 } ?: (root.size.width / 18f)
                val available = (root.size.width - down.position.x).coerceAtLeast(1f)
                val edge = 18 - column
                val snapToEdge = grid?.classic == false && edge in tileWidths && edge > initial.width
                val growStep = if (snapToEdge) step else
                    (available / (18 - initial.width).coerceAtLeast(1)).coerceIn(5.dp.toPx(), step)
                val slot = drag.slots[handle.id] ?: return@awaitEachGesture
                drag.grab = start - slot.localToRoot(Offset.Zero)
                val interrupted = if (handle.resize) false else withTimeoutOrNull(400L) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!pointer.pressed || event.changes.size > 1 ||
                            (pointer.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    }
                    true
                }
                if (interrupted == true) return@awaitEachGesture
                order.beginGesture()
                drag.finger = start
                drag.active = handle
                drag.lastPosition = Offset.Unspecified
                drag.scrollDistance = 0f
                drag.deadZone = 12.dp.toPx()
                drag.delta = Offset.Zero
                drag.startSize = slot.size
                feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                var completed = false
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        val point = root.localToRoot(change.position)
                        val delta = point - start
                        if (!change.pressed) {
                            if (drag.active != null) {
                                change.consume()
                                feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            completed = true
                            break
                        }
                        change.consume()
                        drag.finger = point
                        if (handle.resize) {
                            drag.delta = delta
                            fun dimension(distance: Float, start: Int, current: Int, step: Float): Int {
                                val raw = start + distance / step
                                if (kotlin.math.abs(raw - current) < 0.58f) return current
                                return raw.roundToInt().coerceIn(1, 3)
                            }
                            val current = order.size(handle.id)
                            val raw = initial.width + delta.x / (if (delta.x > 0) growStep else step)
                            val nearest = tileWidths.minBy { kotlin.math.abs(raw - it) }
                            val width = when {
                                snapToEdge && raw >= edge - 0.55f -> edge
                                kotlin.math.abs(raw - nearest) + 0.18f < kotlin.math.abs(raw - current.width) -> nearest
                                else -> current.width
                            }
                            val next = initial.copy(
                                width = width,
                                height = dimension(delta.y, initial.height, current.height, 100.dp.toPx())
                            )
                            if (width != current.width || next.height != current.height) {
                                order.previewResize(handle.id, next, neighbor, row, left)
                                val full = width == 18 || width == edge || neighbor != null
                                val snap = full && !drag.snapped && width != initial.width
                                drag.snapped = full
                                feedback.performHapticFeedback(if (snap) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
                            }
                        } else {
                            val previous = drag.target
                            drag.updateTarget(order)
                            if (drag.target != null && previous != drag.target && drag.target != handle.id)
                                feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                } finally {
                    order.finishGesture(completed)
                    drag.snapped = false
                    drag.active = null
                    drag.target = null
                }
            }
        }
    CompositionLocalProvider(LocalDrag provides drag) {
        Box(modifier.fillMaxSize().then(gestures)) {
            content()
            val handle = drag.active
            if (handle != null) {
                val density = LocalDensity.current
                val origin = drag.root?.localToRoot(Offset.Zero) ?: Offset.Zero
                val delta = if (handle.resize) drag.delta else Offset.Zero
                val position = drag.finger - drag.grab - origin - delta
                val shape = RoundedCornerShape(16.dp)
                Box(Modifier.offset { IntOffset(position.x.roundToInt(), position.y.roundToInt()) }
                    .size(with(density) { (drag.startSize.width + delta.x).toDp().coerceAtLeast(48.dp) },
                        with(density) { (drag.startSize.height + delta.y).toDp().coerceAtLeast(44.dp) })
                    .graphicsLayer {
                        if (!handle.resize) {
                            scaleX = 1.04f
                            scaleY = 1.04f
                            shadowElevation = 12.dp.toPx()
                            this.shape = shape
                        }
                    }
                    .border(2.dp, MaterialTheme.colorScheme.primary, shape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = if (handle.resize) 0.12f else 0.88f), shape),
                    contentAlignment = Alignment.Center) {
                    if (!handle.resize) Text((homeTiles + homeSections).getValue(handle.id))
                    else {
                        val span = order.size(handle.id)
                        Text("${when (span.width) { 8 -> "1⅓"; 9 -> "1½"; 10 -> "1⅔"; else -> (span.width / 6).toString() }} × ${span.height}", Modifier.align(Alignment.TopCenter)
                            .padding(top = 6.dp).background(MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.inverseOnSurface)
                    }
                }
            }
        }
    }
}

@Composable
internal fun HomeDragScroll(order: HomeOrder, scroll: ScrollableState, topInset: Dp, bottomInset: Dp) {
    val drag = LocalDrag.current
    val density = LocalDensity.current
    LaunchedEffect(drag.active, scroll, density, topInset, bottomInset) {
        if (drag.active?.resize != false) return@LaunchedEffect
        val edge = with(density) { 56.dp.toPx() }
        var previous = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            val elapsed = (now - previous).coerceIn(0, 40)
            previous = now
            val bounds = drag.root?.boundsInRoot() ?: continue
            val top = bounds.top + with(density) { topInset.toPx() }
            val bottom = bounds.bottom - with(density) { bottomInset.toPx() }
            val y = drag.finger.y
            val speed = when {
                y < top + edge -> -(top + edge - y) / edge
                y > bottom - edge -> (y - bottom + edge) / edge
                else -> 0f
            }
            if (speed != 0f) {
                drag.scrollDistance += scroll.scrollBy(speed.coerceIn(-1f, 1f) * elapsed * density.density * 0.6f)
                drag.updateTarget(order)
            }
        }
    }
}

private fun Modifier.homeHandle(id: String, resize: Boolean = false): Modifier = composed {
    val drag = LocalDrag.current
    val handle = remember(id, resize) { Handle(id, resize) }
    DisposableEffect(handle) { onDispose { drag.handles.remove(handle) } }
    onGloballyPositioned { drag.handles[handle] = it }
}

@Composable
internal fun HomeEditItem(id: String, order: HomeOrder, modifier: Modifier = Modifier,
                          content: @Composable () -> Unit) {
    if (order.draft == null || id == "pair") {
        Box(modifier) { content() }
        return
    }
    val tile = id in homeTiles
    val name = (if (tile) homeTiles else homeSections).getValue(id)
    val drag = LocalDrag.current
    val picked = drag.active?.id == id
    val transition = rememberInfiniteTransition(label = "homeEdit")
    val angle by transition.animateFloat(-0.4f, 0.4f, infiniteRepeatable(
        tween(230), RepeatMode.Reverse, StartOffset(id.hashCode().ushr(1) % 440, StartOffsetType.FastForward)
    ), label = "tilt")
    val fade = remember { Animatable(0f) }
    LaunchedEffect(id) { fade.animateTo(1f, tween(160)) }
    val highlighted = drag.target == id && !picked
    val scale by animateFloatAsState(if (picked) 1.04f else 1f, label = "homeLift")
    val color = MaterialTheme.colorScheme.primary
    DisposableEffect(id) { onDispose { drag.slots.remove(id) } }
    Box(modifier.zIndex(if (picked) 2f else 0f).onGloballyPositioned { drag.slots[id] = it }) {
        Box(Modifier.graphicsLayer {
            rotationZ = if (picked) 0f else angle
            scaleX = scale
            scaleY = scale
            alpha = if (picked && drag.active?.resize == false) 0.45f else 1f
        }) {
            val move = Modifier.semantics {
                contentDescription = "Перетащить $name"
                customActions = listOf(CustomAccessibilityAction("Переместить раньше") { order.move(id, -1); true },
                    CustomAccessibilityAction("Переместить позже") { order.move(id, 1); true })
            }
            Box {
                content()
                if (id != "quick") {
                    val cover = if (tile) Modifier.homeHandle(id).then(move) else Modifier
                    Box(Modifier.matchParentSize().then(cover).pointerInput(id) {
                        awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() }
                    })
                }
                Box(Modifier.matchParentSize().border(if (highlighted || picked) 2.dp else 1.dp,
            color.copy(alpha = if (highlighted || picked) 0.9f else 0.3f), RoundedCornerShape(16.dp)))
            if (!tile) Row(Modifier.align(Alignment.TopEnd).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)).height(40.dp).homeHandle(id).then(move)
                .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                HideHomeButton(order, id, name)
                Icon(Icons.Filled.DragHandle, null)
                Spacer(Modifier.width(8.dp))
            }
                if (tile) {
                    Box(Modifier.offset((-14).dp, (-14).dp).graphicsLayer { alpha = fade.value }) { HideHomeButton(order, id, name) }
                    Box(Modifier.align(Alignment.BottomEnd).graphicsLayer { alpha = fade.value }.size(44.dp).homeHandle(id, true)
                        .semantics {
                            contentDescription = "Изменить размер: $name"
                            customActions = listOf(
                                CustomAccessibilityAction("Изменить ширину") { order.resize(id, order.size(id).copy(width = tileWidths[(tileWidths.indexOf(order.size(id).width) + 1) % tileWidths.size])); true },
                                CustomAccessibilityAction("Изменить высоту") { order.resize(id, order.size(id).copy(height = order.size(id).height % 3 + 1)); true })
                        }.padding(7.dp).drawBehind {
                            val radius = 16.dp.toPx()
                            drawArc(color, 0f, 90f, false, Offset(size.width - 2*radius, size.height - 2*radius),
                                Size(2*radius, 2*radius), style = Stroke(6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                        })
                    }
            }
        }
    }
}

@Composable
private fun HideHomeButton(order: HomeOrder, id: String, name: String) {
    IconButton(onClick = { order.hide(id) }, modifier = Modifier.size(36.dp)) {
        Icon(Icons.Filled.Remove, "Убрать: $name", Modifier.size(22.dp)
            .background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(50)), tint = androidx.compose.ui.graphics.Color.DarkGray)
    }
}

@Composable
internal fun HomeTileGrid(order: HomeOrder, ids: List<String>, wideScreen: Boolean,
                          tile: @Composable (String, Boolean, Modifier) -> Unit) {
    val drag = LocalDrag.current
    val grid = remember { TileGrid() }
    DisposableEffect(grid, drag) {
        drag.grids.add(grid)
        onDispose { drag.grids.remove(grid) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().onGloballyPositioned { grid.bounds = it }) {
        val columns = 18
        val gap = 8.dp
        val unit = (maxWidth - gap * (columns - 1)) / columns
        val classic = ids == homeTiles.keys.toList() && ids.all {
            order.size(it) == defaultTileSize(it)
        }
        val occupied = mutableMapOf<Int, String>()
        val placements = mutableMapOf<String, Int>()
        var rows = 0
        for (id in ids.sortedBy { if (it == drag.active?.id && order.size(it).cell >= 0) 0 else if (order.size(it).cell >= 0) 1 else 2 }) {
            val (span, height, anchor) = order.size(id)
            fun fits(cell: Int): Boolean = cell % columns + span <= columns &&
                (0 until height).all { y -> (0 until span).all { x -> cell + y * columns + x !in occupied } }
            var cursor = if (anchor < 0) 0 else anchor - (anchor % columns + span - columns).coerceAtLeast(0)
            while (!fits(cursor)) cursor++
            placements[id] = cursor
            for (y in 0 until height) for (x in 0 until span) occupied[cursor + y * columns + x] = id
            rows = maxOf(rows, cursor / columns + height)
        }
        val step = with(LocalDensity.current) { Offset((unit + gap).toPx(), 100.dp.toPx()) }
        SideEffect {
            grid.classic = classic
            grid.step = step
            grid.ids = ids
            grid.rows = rows
            grid.cells = occupied
        }
        if (drag.active?.id in ids && drag.active?.resize == false) {
            val dot = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
            Canvas(Modifier.fillMaxWidth().height(100.dp * (rows + 1))) {
                for (cell in 0 until (rows + 1) * columns) if (cell !in occupied) {
                    drawCircle(dot, 3.dp.toPx(), Offset((cell % columns + 0.5f) * step.x, (cell / columns + 0.5f) * step.y))
                }
            }
        }
        if (drag.snapped && drag.active?.id in ids) {
            val tint = MaterialTheme.colorScheme.primary
            val active = drag.active?.id
            val row = (placements[active] ?: 0) / columns
            val height = active?.let { order.size(it).height } ?: 1
            Box(Modifier.align(Alignment.TopEnd).offset(y = 100.dp * row)
                .width(4.dp).height(100.dp * height - gap).zIndex(4f)
                .background(tint, RoundedCornerShape(2.dp)))
        }
        if (classic) {
            val spacing = 12.dp
            val top = if (wideScreen) 210.dp else 216.dp
            val half = (top - spacing) / 2
            val hero = if (wideScreen) (maxWidth - spacing * 2) * (1.42f / 3.54f) else (maxWidth - spacing) * (1.22f / 2.22f)
            val middle = if (wideScreen) (maxWidth - spacing * 2) / 3.54f else maxWidth - hero - spacing
            val right = maxWidth - hero - middle - spacing * 2
            val bottomCell = (maxWidth - 20.dp) / 3
            ids.forEachIndexed { index, id ->
                val x = when {
                    index == 0 -> 0.dp
                    index <= 2 -> hero + spacing
                    !wideScreen -> (bottomCell + 10.dp) * (index - 3)
                    else -> hero + middle + spacing * 2 + if (index == 4) (right + 10.dp) / 2 else 0.dp
                }
                val y = when {
                    index == 2 || (wideScreen && index == 5) -> half + spacing
                    !wideScreen && index >= 3 -> top + spacing
                    else -> 0.dp
                }
                val w = when {
                    index == 0 -> hero
                    index <= 2 -> middle
                    !wideScreen -> bottomCell
                    index == 5 -> right
                    else -> (right - 10.dp) / 2
                }
                val h = if (index == 0) top else if (!wideScreen && index >= 3) 92.dp else half
                key(id) { HomeEditItem(id, order, Modifier.offset(x, y).size(w, h)) {
                    tile(id, index >= 3 && !(wideScreen && index == 5), Modifier.fillMaxSize())
                } }
            }
            Spacer(Modifier.height(if (wideScreen) top else top + spacing + 92.dp))
            return@BoxWithConstraints
        }
        for (id in ids) {
            val (span, height) = order.size(id)
            val cursor = placements.getValue(id)
            val row = cursor / columns
            val column = cursor % columns
            key(id) {
                val x by animateDpAsState((unit + gap) * column, label = "tileX")
                val y by animateDpAsState(100.dp * row, label = "tileY")
                val width by animateDpAsState(unit * span + gap * (span - 1), label = "tileWidth")
                val tileHeight by animateDpAsState(100.dp * height - gap, label = "tileHeight")
                HomeEditItem(id, order, Modifier.offset(x, y).width(width).height(tileHeight)) {
                    tile(id, span == 6, Modifier.fillMaxSize())
                }
            }
        }
        Spacer(Modifier.height((100.dp * rows - gap).coerceAtLeast(0.dp)))
    }
}
