package io.github.audiz.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

// ============================================================================
// 1. CONNECTED SHAPES & DRAW-PHASE ANIMATED CORNERS
// ============================================================================

private val ConnectedInnerCorner = CornerSize(LiquidGlassTokens.CornerInner)

/**
 * Формы связанных элементов группы: внешние углы закруглены на [outer],
 * внутренние стыки почти прямые (4.dp), благодаря чему группа читается как единый блок.
 */
@Immutable
class ConnectedShapes private constructor(outer: CornerSize) {
    val single = RoundedCornerShape(outer)

    val leading = RoundedCornerShape(
        topStart = outer,
        bottomStart = outer,
        topEnd = ConnectedInnerCorner,
        bottomEnd = ConnectedInnerCorner
    )
    val middle = RoundedCornerShape(ConnectedInnerCorner)
    val trailing = RoundedCornerShape(
        topStart = ConnectedInnerCorner,
        bottomStart = ConnectedInnerCorner,
        topEnd = outer,
        bottomEnd = outer
    )
    val top = RoundedCornerShape(
        topStart = outer,
        topEnd = outer,
        bottomStart = ConnectedInnerCorner,
        bottomEnd = ConnectedInnerCorner
    )
    val bottom = RoundedCornerShape(
        topStart = ConnectedInnerCorner,
        topEnd = ConnectedInnerCorner,
        bottomStart = outer,
        bottomEnd = outer
    )

    fun inRow(index: Int, count: Int): RoundedCornerShape = when {
        count <= 1 -> single
        index <= 0 -> leading
        index >= count - 1 -> trailing
        else -> middle
    }

    fun inColumn(index: Int, count: Int): RoundedCornerShape = when {
        count <= 1 -> single
        index <= 0 -> top
        index >= count - 1 -> bottom
        else -> middle
    }

    companion object {
        val Pill = ConnectedShapes(CornerSize(50))
        val Card = ConnectedShapes(CornerSize(LiquidGlassTokens.CardCornerRadius))
        val SmallCard = ConnectedShapes(CornerSize(14.dp))
    }
}

/**
 * Плавно интерполирует углы формы на этапе отрисовки (без рекомпозиций при смене состояния).
 * В стиле Deja Vu возвращает целевую форму мгновенно.
 */
@Composable
fun animateCornersAsState(target: CornerBasedShape): CornerBasedShape {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        return target
    }
    val corners = remember { AnimatedCorners(target) }
    LaunchedEffect(target) { corners.animateTo(target) }
    return corners.shape
}

@Stable
private class AnimatedCorners(initial: CornerBasedShape) {
    private class Leg(val from: CornerBasedShape, val to: CornerBasedShape)

    private var leg by mutableStateOf(Leg(initial, initial))
    private var progress by mutableFloatStateOf(1f)

    val shape: CornerBasedShape = initial.copy(
        topStart = Corner(CornerBasedShape::topStart),
        topEnd = Corner(CornerBasedShape::topEnd),
        bottomEnd = Corner(CornerBasedShape::bottomEnd),
        bottomStart = Corner(CornerBasedShape::bottomStart)
    )

    suspend fun animateTo(target: CornerBasedShape) {
        val current = leg
        if (target == current.to) return
        leg = Leg(current.at(progress), target)
        progress = 0f
        animate(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)
        ) { value, _ ->
            progress = value
        }
    }

    private fun Leg.at(fraction: Float): CornerBasedShape = when (fraction) {
        0f -> from
        1f -> to
        else -> to.copy(
            topStart = LerpCornerSize(from.topStart, to.topStart, fraction),
            topEnd = LerpCornerSize(from.topEnd, to.topEnd, fraction),
            bottomEnd = LerpCornerSize(from.bottomEnd, to.bottomEnd, fraction),
            bottomStart = LerpCornerSize(from.bottomStart, to.bottomStart, fraction)
        )
    }

    private inner class Corner(private val of: (CornerBasedShape) -> CornerSize) : CornerSize {
        override fun toPx(shapeSize: Size, density: Density): Float {
            val currentLeg = leg
            val end = of(currentLeg.to).toPx(shapeSize, density)
            val fraction = progress
            return if (fraction == 1f) end else lerp(of(currentLeg.from).toPx(shapeSize, density), end, fraction)
        }
    }
}

private data class LerpCornerSize(
    val start: CornerSize,
    val stop: CornerSize,
    val fraction: Float
) : CornerSize {
    override fun toPx(shapeSize: Size, density: Density): Float =
        lerp(start.toPx(shapeSize, density), stop.toPx(shapeSize, density), fraction)
}

// ============================================================================
// 2. ЕДИНАЯ СИСТЕМА ПЕРЕХОДОВ И КИНЕМАТИКИ (FLUID MOTION)
// ============================================================================

private const val SHARED_AXIS_DURATION = 260
private const val SHARED_AXIS_FADE_OUT = 80
private const val SHARED_AXIS_FADE_IN = SHARED_AXIS_DURATION - SHARED_AXIS_FADE_OUT
private const val SHARED_AXIS_Z_BELOW = 0.92f
private const val SHARED_AXIS_Z_ABOVE = 1.06f

fun sharedAxisZEnter(forward: Boolean): EnterTransition =
    scaleIn(
        animationSpec = tween(SHARED_AXIS_DURATION, easing = FastOutSlowInEasing),
        initialScale = if (forward) SHARED_AXIS_Z_BELOW else SHARED_AXIS_Z_ABOVE
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = SHARED_AXIS_FADE_IN,
            delayMillis = SHARED_AXIS_FADE_OUT,
            easing = LinearOutSlowInEasing
        )
    )

fun sharedAxisZExit(forward: Boolean): ExitTransition =
    scaleOut(
        animationSpec = tween(SHARED_AXIS_DURATION, easing = FastOutSlowInEasing),
        targetScale = if (forward) SHARED_AXIS_Z_ABOVE else SHARED_AXIS_Z_BELOW
    ) + fadeOut(
        animationSpec = tween(durationMillis = SHARED_AXIS_FADE_OUT, easing = FastOutLinearInEasing)
    )

object FluidMotion {
    fun <T> defaultTween(
        duration: Int = LiquidGlassTokens.ANIMATION_DURATION_MS,
        easing: Easing = LinearOutSlowInEasing
    ) = tween<T>(duration, easing = easing)

    fun <T> listSpring(dampingRatio: Float = 0.82f): SpringSpec<T> =
        spring(stiffness = 420f, dampingRatio = dampingRatio)

    val fadeIn = fadeIn(animationSpec = defaultTween())
    val fadeOut = fadeOut(animationSpec = defaultTween(LiquidGlassTokens.ANIMATION_DURATION_SHORT_MS))

    val dialogEnter = fadeIn(defaultTween()) + scaleIn(
        initialScale = LiquidGlassTokens.DIALOG_SCALE,
        animationSpec = defaultTween(easing = FastOutSlowInEasing)
    )
    val dialogExit = fadeOut(defaultTween(LiquidGlassTokens.ANIMATION_DURATION_SHORT_MS)) + scaleOut(
        targetScale = LiquidGlassTokens.DIALOG_SCALE,
        animationSpec = defaultTween(LiquidGlassTokens.ANIMATION_DURATION_SHORT_MS)
    )

    val expandTopFadeIn = fadeIn + expandVertically(defaultTween(), expandFrom = Alignment.Top)
    val shrinkTopFadeOut = fadeOut + shrinkVertically(defaultTween(LiquidGlassTokens.ANIMATION_DURATION_SHORT_MS), shrinkTowards = Alignment.Top)

    val pillEnter = fadeIn(defaultTween(180)) +
        scaleIn(defaultTween(180), initialScale = 0.65f) +
        expandHorizontally(defaultTween(200), clip = false)

    val pillExit = fadeOut(defaultTween(150)) +
        scaleOut(defaultTween(150), targetScale = 0.65f) +
        shrinkHorizontally(defaultTween(170), clip = false)

    val fabEnter = fadeIn + scaleIn(defaultTween(), initialScale = 0.85f) +
        slideInVertically(defaultTween()) { it / 2 }
    val fabExit = fadeOut + scaleOut(defaultTween(LiquidGlassTokens.ANIMATION_DURATION_SHORT_MS), targetScale = 0.85f) +
        slideOutVertically(defaultTween(LiquidGlassTokens.ANIMATION_DURATION_SHORT_MS)) { it / 2 }

    fun fadeThrough(duration: Int = LiquidGlassTokens.ANIMATION_DURATION_MS): AnimatedContentTransitionScope<*>.() -> ContentTransform = {
        val exitDuration = duration * 2 / 5
        fadeIn(tween(duration - exitDuration, delayMillis = exitDuration)) togetherWith fadeOut(tween(exitDuration))
    }
}

// ============================================================================
// 3. КООРДИНАЦИЯ СТРОК В LAZY-СПИСКАХ (LIST ROW RESIZING & FOLDING)
// ============================================================================

@Stable
class ListRowResizing {
    var count by mutableIntStateOf(0)
        internal set

    val isActive: Boolean get() = count > 0
}

val LocalListRowResizing = staticCompositionLocalOf<ListRowResizing?> { null }

@Composable
fun ListRowResizes(resizing: Boolean) {
    val rows = LocalListRowResizing.current ?: return
    if (resizing) {
        DisposableEffect(rows) {
            rows.count++
            onDispose { rows.count-- }
        }
    }
}

/**
 * Плавная анимация появления, скрытия и перестановки строки Lazy-списка.
 * Отключает placement-пружину, когда соседняя строка раскрывает/сворачивает внутренний блок
 * (через [ListRowFold]) или идёт активная прокрутка.
 */
@Composable
fun Modifier.animatedListItem(
    itemScope: LazyItemScope,
    allowPlacement: Boolean = true
): Modifier {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        return this
    }
    return with(itemScope) {
        val resizing = LocalListRowResizing.current?.isActive == true
        this@animatedListItem.animateItem(
            fadeInSpec = tween(LiquidGlassTokens.ANIMATION_DURATION_MS),
            fadeOutSpec = tween(LiquidGlassTokens.ANIMATION_DURATION_SHORT_MS),
            placementSpec = if (resizing || !allowPlacement) null else FluidMotion.listSpring()
        )
    }
}

/**
 * Сворачивает/разворачивает вложенный блок внутри строки Lazy-списка так, чтобы нижние строки
 * следовали точно за его краем без догоняющего зазора.
 */
@Composable
fun ListRowFold(
    visible: Boolean,
    modifier: Modifier = Modifier,
    enter: EnterTransition = FluidMotion.expandTopFadeIn,
    exit: ExitTransition = FluidMotion.shrinkTopFadeOut,
    content: @Composable AnimatedVisibilityScope.() -> Unit
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        AnimatedVisibility(
            visible = visible,
            modifier = modifier,
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            content = content
        )
        return
    }
    val state = remember { MutableTransitionState(visible) }
    state.targetState = visible
    ListRowResizes(resizing = !state.isIdle)

    AnimatedVisibility(
        visibleState = state,
        modifier = modifier,
        enter = enter,
        exit = exit,
        content = content
    )
}

/**
 * Динамический элемент в строке (например, кнопка удаления после скачивания):
 * плавно открывает/закрывает слот вместе со своим отступом [gap].
 */
@Composable
fun AnimatedRowPill(
    visible: Boolean,
    gap: Dp = 6.dp,
    content: @Composable () -> Unit
) {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    if (isDejaVu) {
        if (visible) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(modifier = Modifier.width(gap))
                content()
            }
        }
        return
    }
    AnimatedVisibility(
        visible = visible,
        enter = FluidMotion.pillEnter,
        exit = FluidMotion.pillExit
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(modifier = Modifier.width(gap))
            content()
        }
    }
}

// ============================================================================
// 4. КИНЕТИЧЕСКАЯ ГРУППА КНОПОК (BUTTON GROUP ROW)
// ============================================================================

private const val PressedWidthRatio = 0.14f

@Composable
fun rememberPressProgress(
    interactionSource: InteractionSource,
    enabled: Boolean = true
): Animatable<Float, *> {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(interactionSource, enabled) {
        if (!enabled) {
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        interactionSource.interactions.collectLatest { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    progress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 90, easing = FastOutSlowInEasing)
                    )
                }
                is PressInteraction.Release,
                is PressInteraction.Cancel -> {
                    progress.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
                    )
                }
            }
        }
    }
    return progress
}

/**
 * Горизонтальная группа кнопок равной ширины и высоты.
 * При нажатии на одну из кнопок (в стиле Liquid Glass) она плавно расширяется за счёт соседей,
 * не обрезая их минимальное содержимое.
 */
@Composable
fun ButtonGroupRow(
    modifier: Modifier = Modifier,
    spacing: Dp = LiquidGlassTokens.SegmentGap,
    content: @Composable () -> Unit
) {
    Layout(content = content, modifier = modifier.fillMaxWidth()) { measurables, constraints ->
        if (measurables.isEmpty()) return@Layout layout(constraints.maxWidth, 0) {}

        val items = measurables.map { it.parentData as? ButtonGroupItemNode }
        val spacingPx = spacing.roundToPx()
        val fixed = items.map { it?.width?.roundToPx() }
        val sharing = measurables.indices.filter { fixed[it] == null }
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else 1080
        val room = (maxW - spacingPx * (measurables.size - 1) - fixed.sumOf { it ?: 0 }).coerceAtLeast(0)

        val widths = IntArray(measurables.size) { fixed[it] ?: 0 }
        if (sharing.isNotEmpty()) {
            sharing.forEachIndexed { position, index ->
                widths[index] = room / sharing.size + if (position < room % sharing.size) 1 else 0
            }
        }

        val floor = IntArray(measurables.size) { index ->
            items[index]?.minWidth?.roundToPx()
                ?: minOf(widths[index], measurables[index].maxIntrinsicWidth(constraints.maxHeight))
        }
        val press = FloatArray(measurables.size) { (items[it]?.press?.invoke() ?: 0f).coerceAtLeast(0f) }
        widenPressed(widths, press, floor)

        val height = measurables.indices
            .maxOf { measurables[it].minIntrinsicHeight(widths[it].coerceAtLeast(1)) }
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        val placeables = measurables.mapIndexed { index, measurable ->
            measurable.measure(Constraints.fixed(widths[index].coerceAtLeast(0), height))
        }

        layout(maxW, height) {
            var x = 0
            placeables.forEach { placeable ->
                placeable.placeRelative(x, 0)
                x += placeable.width + spacingPx
            }
        }
    }
}

@Composable
fun Modifier.buttonGroupItem(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    width: Dp? = null,
    minWidth: Dp? = null
): Modifier {
    val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val press = rememberPressProgress(interactionSource, enabled = enabled && !isDejaVu)
    val amount = remember(press) { { press.value } }
    return this then ButtonGroupItemElement(amount, width, minWidth)
}

private data class ButtonGroupItemElement(
    val press: () -> Float,
    val width: Dp?,
    val minWidth: Dp?
) : ModifierNodeElement<ButtonGroupItemNode>() {
    override fun create() = ButtonGroupItemNode(press, width, minWidth)

    override fun update(node: ButtonGroupItemNode) {
        node.press = press
        node.width = width
        node.minWidth = minWidth
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "buttonGroupItem"
        properties["press"] = press()
        properties["width"] = width
        properties["minWidth"] = minWidth
    }
}

private class ButtonGroupItemNode(
    var press: () -> Float,
    var width: Dp?,
    var minWidth: Dp?
) : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any = this@ButtonGroupItemNode
}

internal fun widenPressed(widths: IntArray, press: FloatArray, floor: IntArray) {
    press.forEachIndexed { index, amount ->
        if (amount == 0f) return@forEachIndexed
        val neighbors = listOf(index - 1, index + 1).filter { it in widths.indices }
        if (neighbors.isEmpty()) return@forEachIndexed
        val wanted = (widths[index] * PressedWidthRatio * amount).roundToInt()
        neighbors.forEach { neighbor ->
            val cut = minOf(wanted / neighbors.size, (widths[neighbor] - floor[neighbor]).coerceAtLeast(0))
            widths[neighbor] -= cut
            widths[index] += cut
        }
    }
}

// ============================================================================
// 5. SCROLL-LINKED HEADER BACKDROP & HEADER BAND
// ============================================================================

internal fun ScrollableState.hiddenAtStartPx(): Float = when (this) {
    is ScrollState -> value.toFloat()
    is LazyListState -> if (firstVisibleItemIndex > 0) 10_000f else firstVisibleItemScrollOffset.toFloat()
    else -> if (canScrollBackward) 10_000f else 0f
}

@Stable
class HeaderBackdropState {
    private var source by mutableStateOf<ScrollableState?>(null)

    val scrolledPastPx: Float get() = source?.hiddenAtStartPx() ?: 0f

    val atStart: Boolean get() = source?.canScrollBackward != true

    fun track(state: ScrollableState) {
        source = state
    }

    fun release(state: ScrollableState) {
        if (source === state) source = null
    }
}

val LocalHeaderBackdrop = staticCompositionLocalOf<HeaderBackdropState?> { null }

@Composable
fun TrackHeaderBackdrop(state: ScrollableState) {
    val backdrop = LocalHeaderBackdrop.current ?: return
    DisposableEffect(backdrop, state) {
        backdrop.track(state)
        onDispose { backdrop.release(state) }
    }
}

private val HeaderBandFadeDistance = LiquidGlassTokens.SpaceMedium

/**
 * Подложка шапки диалога/экрана, проявление которой привязано напрямую к скроллу в draw-фазе
 * (alpha 0 -> 1 за ~12.dp прокрутки), без рекомпозиций при скролле и без лишней черты в покое.
 */
@Composable
fun BoxScope.HeaderBand(
    scrolledPast: () -> Float,
    shape: Shape = androidx.compose.ui.graphics.RectangleShape,
    glassColor: Color = Color(0xFF14141B).copy(alpha = 0.84f),
    hairlineColor: Color = Color.White.copy(alpha = 0.14f)
) {
    Box(
        modifier = Modifier
            .matchParentSize()
            .graphicsLayer {
                alpha = (scrolledPast() / HeaderBandFadeDistance.toPx()).coerceIn(0f, 1f)
            }
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(glassColor, glassColor.copy(alpha = (glassColor.alpha * 0.90f).coerceIn(0f, 1f)))
                ),
                shape = shape
            )
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(0.6.dp)
                .background(hairlineColor)
        )
    }
}

// ============================================================================
// 6. SINGLE-PASS FLOATING BARS LAYOUT (ZERO 1-FRAME LAG)
// ============================================================================

/**
 * Однопроходный [SubcomposeLayout] для плавающих панелей (поиск, заголовок, мини-плеер):
 * сначала измеряет [topBar] и [bottomBar], а затем передаёт их точные высоты в [content]
 * в том же кадре — без лага в 1 кадр при первом появлении и изменении размера панелей.
 */
@Composable
fun FloatingBarsLayout(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    wrapContentHeight: Boolean = false,
    content: @Composable BoxScope.(topHeight: Dp, bottomHeight: Dp) -> Unit
) {
    val currentContent = rememberUpdatedState(content)
    val contentSlot = remember(wrapContentHeight) {
        HeightKeyedContent(currentContent, wrapContentHeight)
    }
    val topSlot: @Composable () -> Unit = {
        Box(contentAlignment = Alignment.TopCenter) { topBar() }
    }
    val bottomSlot: @Composable () -> Unit = {
        Box(contentAlignment = Alignment.BottomCenter) { bottomBar() }
    }

    SubcomposeLayout(modifier) { constraints ->
        val barConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val topPlaceables = subcompose(FloatingBarsSlot.Top, topSlot).map { it.measure(barConstraints) }
        val bottomPlaceables = subcompose(FloatingBarsSlot.Bottom, bottomSlot).map { it.measure(barConstraints) }
        val topHeight = topPlaceables.maxOfOrNull { it.height } ?: 0
        val bottomHeight = bottomPlaceables.maxOfOrNull { it.height } ?: 0
        val contentPlaceables = subcompose(
            FloatingBarsSlot.Content,
            contentSlot.at(topHeight.toDp(), bottomHeight.toDp())
        ).map { it.measure(if (wrapContentHeight) constraints.copy(minHeight = 0) else constraints) }

        val height = if (wrapContentHeight) {
            (contentPlaceables.maxOfOrNull { it.height } ?: 0).coerceAtLeast(topHeight + bottomHeight)
        } else {
            constraints.maxHeight
        }

        layout(constraints.maxWidth, height) {
            contentPlaceables.forEach { it.place(0, 0) }
            topPlaceables.forEach { it.place((constraints.maxWidth - it.width) / 2, 0) }
            bottomPlaceables.forEach {
                it.place((constraints.maxWidth - it.width) / 2, height - it.height)
            }
        }
    }
}

private enum class FloatingBarsSlot { Top, Bottom, Content }

private class HeightKeyedContent(
    private val content: State<@Composable BoxScope.(Dp, Dp) -> Unit>,
    private val wrapHeight: Boolean
) {
    private var heights: Pair<Dp, Dp>? = null
    private var slot: @Composable () -> Unit = {}

    fun at(top: Dp, bottom: Dp): @Composable () -> Unit {
        val next = top to bottom
        if (heights != next) {
            heights = next
            val fill = if (wrapHeight) Modifier.fillMaxWidth() else Modifier.fillMaxSize()
            slot = { Box(fill) { content.value(this, top, bottom) } }
        }
        return slot
    }
}

// ============================================================================
// 7. КОНТРАСТ ПОВЕРХ ЦВЕТНЫХ КАРТОЧЕК (ONFILL)
// ============================================================================

@Immutable
data class ContrastContentPalette(
    val primaryContent: Color,
    val secondaryContent: Color,
    val badgeBackground: Color,
    val badgeBorder: Color,
    val useTextShadow: Boolean
)

/**
 * Выбирает тёмную или светлую палитру текста и убирает тень на светлых заливках,
 * чтобы акцентные и обложечные карточки всегда оставались читаемыми.
 */
fun resolveContrastContentPalette(backgroundColor: Color): ContrastContentPalette {
    val isLightFill = backgroundColor.luminance() > 0.45f
    return if (isLightFill) {
        ContrastContentPalette(
            primaryContent = Color(0xFF0F172A),
            secondaryContent = Color(0xFF1E293B).copy(alpha = 0.82f),
            badgeBackground = Color(0xFF0F172A).copy(alpha = 0.12f),
            badgeBorder = Color(0xFF0F172A).copy(alpha = 0.24f),
            useTextShadow = false
        )
    } else {
        ContrastContentPalette(
            primaryContent = Color.White,
            secondaryContent = Color.White.copy(alpha = 0.86f),
            badgeBackground = Color.Black.copy(alpha = 0.26f),
            badgeBorder = Color.White.copy(alpha = 0.34f),
            useTextShadow = true
        )
    }
}
