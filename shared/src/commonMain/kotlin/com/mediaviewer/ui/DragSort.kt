package com.mediaviewer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.ui.theme.spring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * v3's one way of dragging things into another order, for any row, list or
 * grid: hold a thing and it lifts off the page and follows the finger; the
 * others slide out of its way as it passes over them; let go and it bounces
 * into its place. Near an edge the page scrolls along. Dropped on [trash]
 * (if the page has one) it shrinks into it and is gone.
 *
 * The list itself listens ([dragSort]), not the things in it: those are
 * moved, and redrawn, while the finger is still down.
 */
internal class DragSort(
    private val vertical: Boolean,
    /** What's on screen now, in the list's own coordinates. */
    private val places: () -> List<Pair<Any, Rect>>,
    private val viewport: () -> Size,
    private val scrollBy: suspend (Float) -> Float,
    /** (A list keeps its first thing at the top, so it would scroll away
     *  after that one being moved.) */
    private val stayPut: () -> Unit,
    private val scope: CoroutineScope
) {
    /** The thing being held. */
    var held by mutableStateOf<Any?>(null)
        private set
    /** Let go of, and on its way into its place (or the trash). */
    var landing by mutableStateOf<Any?>(null)
        private set
    var overTrash by mutableStateOf(false)
        private set
    /** Where the thing would be drawn: its top left corner. */
    private var at by mutableStateOf(Offset.Zero)
    private var finger = Offset.Zero
    internal val settle = Animatable(Offset.Zero, Offset.VectorConverter)
    internal val sink = Animatable(1f)

    /** Where the trash is, and the list, both on the whole screen. */
    var trash: Rect? = null
    internal var origin = Offset.Zero

    /** The page draws the thing in hand itself, over everything it has (see
     *  [DragOverlay]): in its list it would go behind the trash. */
    var overlaid = false
    internal class Loose(val key: Any, val picture: GraphicsLayer, val pose: (Size) -> Pose)
    internal class Pose(val by: Offset, val scale: Float, val alpha: Float)
    internal var loose by mutableStateOf<Loose?>(null)
    internal fun placeNow(key: Any): Rect? = placeOf(key)

    /** Things of different heights, in a list: the one in hand changes places
     *  once its edge is past the other's middle (by its own middle, a small
     *  one over a tall one would keep trading places with it). */
    var uneven = false

    /** A page with its own rules for where a thing goes: it's told where
     *  it's held. True: it moved it. False: it stays. Null: as always. */
    var place: ((Any, Rect) -> Boolean?)? = null

    internal var canMove: (Any) -> Boolean = { true }
    internal var onMove: (Any, Any) -> Unit = { _, _ -> }
    internal var onDone: () -> Unit = {}
    internal var onTrash: (Any) -> Unit = {}
    internal var tick: () -> Unit = {}

    internal fun screen(): Size = viewport()

    private fun placeOf(key: Any): Rect? = places().firstOrNull { it.first == key }?.second

    internal fun start(p: Offset) {
        val (key, place) = places().firstOrNull { p in it.second } ?: return
        if (!canMove(key)) return
        landing = null
        finger = p
        at = place.topLeft
        overTrash = false
        held = key
        tick()
    }

    internal fun drag(by: Offset) {
        if (held == null) return
        finger += by
        at += by
        check()
    }

    /** Whether it's come over another thing (or the trash). */
    internal fun check() {
        val key = held ?: return
        val inTrash = trash?.let { t -> Rect(t.left - t.width * 0.4f, t.top - t.height * 0.7f, t.right + t.width * 0.4f, t.bottom + t.height * 3).contains(origin + finger) } == true
        if (inTrash != overTrash) { overTrash = inTrash; tick() }
        if (inTrash) return
        val own = placeOf(key) ?: return
        when (place?.invoke(key, Rect(at, own.size))) { true -> { stayPut(); tick(); return }; false -> return; null -> Unit }
        // (By its middle, not by the finger: that's what the eye goes by.)
        val middle = at + Offset(own.width / 2, own.height / 2)
        if (!uneven && middle in own) return
        val over = if (uneven) places().filter { (k, r) ->
            k != key && canMove(k) && (if (r.top > own.top) at.y + own.height > r.center.y else at.y < r.center.y)
        }.minByOrNull { (_, r) -> kotlin.math.abs(r.top - own.top) } ?: return
        else places().firstOrNull { (k, r) ->
            // (Its middle part only, or two things of different sizes would
            // keep trading places back and forth.)
            k != key && canMove(k) && middle in Rect(r.left + r.width * 0.2f, r.top + r.height * 0.2f, r.right - r.width * 0.2f, r.bottom - r.height * 0.2f)
        } ?: return
        stayPut()
        onMove(key, over.first)
        tick()
    }

    internal suspend fun followEdges(edge: Float) {
        while (held != null) {
            withFrameNanos { }
            if (overTrash) continue
            val size = viewport()
            val end = if (vertical) size.height else size.width
            val pos = if (vertical) finger.y else finger.x
            val into = when {
                pos < edge -> (pos - edge) / edge
                pos > end - edge -> (pos - (end - edge)) / edge
                else -> continue
            }.coerceIn(-1f, 1f)
            if (scrollBy(into * edge * 0.16f) != 0f) check()
        }
    }

    internal fun drop() {
        val key = held ?: return
        val gone = overTrash
        held = null
        landing = key
        scope.launch {
            try {
                if (gone) {
                    tick()
                    sink.animateTo(0f, com.mediaviewer.ui.theme.tween(Motion.STANDARD))
                    onTrash(key)
                    // (Not drawn again before the list has let go of it.)
                    repeat(3) { withFrameNanos { } }
                } else {
                    onDone()
                    val home = placeOf(key)?.topLeft ?: at
                    settle.snapTo(at - home)
                    settle.animateTo(Offset.Zero, spring())
                }
            } finally {
                if (landing == key) landing = null
                overTrash = false
                sink.snapTo(1f)
                settle.snapTo(Offset.Zero)
            }
        }
    }

    /** From where the finger holds [key], [size] big, to the trash's middle. */
    internal fun toTrash(key: Any, size: Size): Offset? {
        val place = placeOf(key) ?: return null
        val bin = trash ?: return null
        return bin.center - origin - (place.topLeft + shift(key) + Offset(size.width / 2, size.height / 2))
    }

    /** How far from its own place [key] is drawn. */
    internal fun shift(key: Any): Offset = when (key) {
        held -> placeOf(key)?.let { at - it.topLeft } ?: Offset.Zero
        landing -> if (overTrash) placeOf(key)?.let { at - it.topLeft } ?: Offset.Zero else settle.value
        else -> Offset.Zero
    }
}

@Composable
internal fun rememberDragSort(state: LazyListState, vertical: Boolean): DragSort {
    val scope = rememberCoroutineScope()
    return remember(state, scope) {
        DragSort(
            vertical,
            places = {
                state.layoutInfo.let { info ->
                    info.visibleItemsInfo.map {
                        // (An item's offset counts from after the list's own padding.)
                        val along = (it.offset + info.beforeContentPadding).toFloat()
                        it.key to if (vertical) Rect(0f, along, info.viewportSize.width.toFloat(), along + it.size)
                        else Rect(along, 0f, along + it.size, info.viewportSize.height.toFloat())
                    }
                }
            },
            viewport = { state.layoutInfo.viewportSize.let { Size(it.width.toFloat(), it.height.toFloat()) } },
            scrollBy = { state.scrollBy(it) },
            stayPut = { state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) }, scope
        )
    }
}

@Composable
internal fun rememberDragSort(state: LazyGridState): DragSort {
    val scope = rememberCoroutineScope()
    return remember(state, scope) {
        DragSort(
            vertical = true,
            places = {
                state.layoutInfo.let { info ->
                    info.visibleItemsInfo.map {
                        it.key to Rect(Offset(it.offset.x.toFloat(), (it.offset.y + info.beforeContentPadding).toFloat()), Size(it.size.width.toFloat(), it.size.height.toFloat()))
                    }
                }
            },
            viewport = { state.layoutInfo.viewportSize.let { Size(it.width.toFloat(), it.height.toFloat()) } },
            scrollBy = { state.scrollBy(it) },
            stayPut = { state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) }, scope
        )
    }
}

/** On the list whose things [sort] moves. [onMove] puts the first one where
 *  the second one is; [onDone] is the moment to save. */
@Composable
internal fun Modifier.dragSort(
    sort: DragSort, canMove: (Any) -> Boolean = { true }, onMove: (Any, Any) -> Unit, onDone: () -> Unit, onTrash: (Any) -> Unit = {}
): Modifier {
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val can by rememberUpdatedState(canMove)
    val move by rememberUpdatedState(onMove)
    val done by rememberUpdatedState(onDone)
    val remove by rememberUpdatedState(onTrash)
    remember(sort) {
        sort.canMove = { can(it) }; sort.onMove = { a, b -> move(a, b) }; sort.onDone = { done() }; sort.onTrash = { remove(it) }
        sort.tick = { runCatching { view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CLOCK_TICK) } }
        sort
    }
    val edge = with(LocalDensity.current) { 72.dp.toPx() }
    LaunchedEffect(sort, sort.held != null) { if (sort.held != null) sort.followEdges(edge) }
    return this.onGloballyPositioned { sort.origin = it.positionInRoot() }.pointerInput(sort) {
        detectDragGesturesAfterLongPress(
            onDragStart = { sort.start(it) },
            onDragEnd = { sort.drop() },
            onDragCancel = { sort.drop() },
            onDrag = { change, by -> if (sort.held != null) { change.consume(); sort.drag(by) } }
        )
    }
}

/** On a thing's own handle, on a list that has [dragSort]: it lifts at once,
 *  without being held first. */
@Composable
internal fun Modifier.dragHandle(sort: DragSort): Modifier {
    val at = remember { arrayOf(Offset.Zero) }
    return this.onGloballyPositioned { at[0] = it.positionInRoot() }.pointerInput(sort) {
        detectDragGestures(
            onDragStart = { sort.start(at[0] - sort.origin + it) },
            onDragEnd = { sort.drop() },
            onDragCancel = { sort.drop() },
            onDrag = { change, by -> if (sort.held != null) { change.consume(); sort.drag(by) } }
        )
    }
}

/** On each thing [sort] can move. [slide] is the list's own animateItem,
 *  which the one in hand goes without. */
@Composable
internal fun Modifier.dragSorted(sort: DragSort, key: Any, slide: Modifier): Modifier {
    val held = sort.held == key
    val loose = held || sort.landing == key
    val lift by animateFloatAsState(if (held) 1.08f else 1f, Motion.bounce(), label = "dragLift")
    // Over the trash it's pulled into it, down to nothing in the middle of
    // the icon, and comes back out to the finger when it's taken away again.
    val sucked by animateFloatAsState(if (loose && sort.overTrash) 1f else 0f, Motion.bounce(0.25f), label = "dragSucked")
    val pose = { size: Size ->
        val by = if (loose) sort.shift(key) else Offset.Zero
        val into = if (loose) sort.toTrash(key, size) else null
        val p = if (into == null) 0f else sucked.coerceIn(0f, 1f)
        val sink = if (loose) sort.sink.value else 1f
        DragSort.Pose(by + (into ?: Offset.Zero) * p, lift * (1f - 0.94f * p) * sink, sink)
    }
    val over = if (loose && sort.overlaid) {
        val picture = rememberGraphicsLayer()
        DisposableEffect(key) {
            sort.loose = DragSort.Loose(key, picture, pose)
            onDispose { if (sort.loose?.key == key) sort.loose = null }
        }
        Modifier.drawWithContent {
            picture.record { this@drawWithContent.drawContent() }
            if (sort.loose?.key != key) drawLayer(picture)
        }
    } else Modifier
    return this.then(if (loose) Modifier else slide).zIndex(if (loose) 1f else 0f).graphicsLayer {
        val now = pose(size)
        translationX = now.by.x
        translationY = now.by.y
        scaleX = now.scale
        scaleY = now.scale
        alpha = now.alpha
    }.then(over)
}

/** Last on a page whose [sort] is [DragSort.overlaid]: what's in hand, in
 *  front of all of it. As big as the list, and where it is. */
@Composable
internal fun DragOverlay(sort: DragSort, modifier: Modifier) {
    // (Where the list is, from where this is: they're not always in the same
    // place. Drawn as if they were, a feed held in Home's rows jumped up
    // above the finger.)
    val mine = remember { floatArrayOf(0f, 0f) }
    Spacer(modifier.onGloballyPositioned { val p = it.positionInRoot(); mine[0] = p.x; mine[1] = p.y }.drawBehind {
    val loose = sort.loose ?: return@drawBehind
    val place = sort.placeNow(loose.key) ?: return@drawBehind
    val now = loose.pose(place.size)
    loose.picture.alpha = now.alpha
    translate(sort.origin.x - mine[0] + place.left + now.by.x, sort.origin.y - mine[1] + place.top + now.by.y) {
        scale(now.scale, now.scale, Offset(place.width / 2, place.height / 2)) { drawLayer(loose.picture) }
    }
    })
}
