package com.mediaviewer.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.mediaviewer.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest

/**
 * How fast the page goes by with the finger at its top or bottom, always the
 * same. Eyes can follow a moving picture up to about 30° a second; past that
 * it's a blur (Westheimer 1954, in Fujii & Morita 2020, "Visual Search Within a
 * Limited Window Area"). This is half of that, 15°, at the 32.2 cm people hold
 * a phone from their eyes (Bababekova et al. 2011): 32.2 cm × tan 15° = 86 mm,
 * which is about 540 dp. Three across, that's some four rows a second.
 */
private val PACE = 540.dp

/** How much of the page, at each end, makes it move: what Android's own
 *  Files app has for this. */
private const val EDGE = 1f / 8

/**
 * Picking posts by dragging over them (see [PostSelection]): one is held, and
 * every post from there to the one under the finger is picked, in the page's
 * order. Dragged back, they're let go of again. Held on a picked one, it
 * unpicks them the same way.
 *
 * The page listens, not the tile: the one it began on is long gone once the
 * page has moved on.
 */
internal class DragSelect(private val tick: () -> Unit) {
    /** The posts on the page, in its order. */
    var posts: List<MediaItem> = emptyList()
    var scroll: ScrollableState? = null
    var page: LayoutCoordinates? = null

    class Tile(val item: () -> MediaItem, val at: () -> LayoutCoordinates?)
    private val tiles = LinkedHashSet<Tile>()
    fun add(tile: Tile) { tiles.add(tile) }
    fun remove(tile: Tile) { tiles.remove(tile) }

    class Held(val pointer: PointerId, val from: String, val before: List<MediaItem>, val adding: Boolean)
    var held by mutableStateOf<Held?>(null)
        private set
    private var start = Offset.Zero
    private var finger = Offset.Zero
    private var to = ""
    /** It's a drag, not only a hold. */
    private var moved = false
    /** Held near an edge, the page waits until the finger goes for it. */
    private var free = false

    /** [item] was held, and was picked or ([adding] false) let go of. [before]:
     *  what was picked until then. [p]: the finger, on the [tile]. */
    fun begin(pointer: PointerId, item: MediaItem, before: List<MediaItem>, adding: Boolean, tile: LayoutCoordinates?, p: Offset) {
        val on = page?.takeIf { it.isAttached } ?: return
        if (tile == null || !tile.isAttached) return
        start = on.localPositionOf(tile, p)
        finger = start
        to = item.id
        moved = false
        free = start.y in on.size.height * EDGE..on.size.height * (1 - EDGE)
        held = Held(pointer, item.id, before, adding)
        PostSelection.dragging = true
    }

    fun move(p: Offset, slop: Float) {
        finger = p
        if (!moved && (p - start).getDistance() > slop) moved = true
        val height = page?.size?.height ?: return
        if (p.y in height * EDGE..height * (1 - EDGE) || kotlin.math.abs(p.y - start.y) > height / 2) free = true
        if (moved) pick()
    }

    fun end() {
        if (held == null) return
        held = null
        PostSelection.dragging = false
    }

    /** The tile under the finger, or else (a gap, the header, past the end) the nearest. */
    private fun under(): MediaItem? {
        val on = page?.takeIf { it.isAttached } ?: return null
        val x = finger.x.coerceIn(0f, on.size.width.toFloat())
        val y = finger.y.coerceIn(0f, on.size.height.toFloat())
        var best: Tile? = null
        var least = Float.MAX_VALUE
        for (tile in tiles) {
            val r = on.localBoundingBoxOf(tile.at()?.takeIf { it.isAttached } ?: continue, clipBounds = false)
            if (r.isEmpty) continue
            val dx = maxOf(r.left - x, 0f, x - r.right)
            val dy = maxOf(r.top - y, 0f, y - r.bottom)
            val far = dx * dx + dy * dy
            if (far < least) { least = far; best = tile }
        }
        return best?.item?.invoke()
    }

    private fun pick() {
        val h = held ?: return
        val id = under()?.id ?: return
        if (id == to) return
        val passed = passed(posts, h.from, id) { it.id } ?: return
        to = id
        PostSelection.pass(h.before, passed, h.adding)
        tick()
    }

    /** Up (-1), down (1), or not at all. */
    private fun way(slop: Float): Int {
        val height = page?.size?.height ?: return 0
        return when {
            finger.y < height * EDGE && (free || finger.y < start.y - slop) -> -1
            finger.y > height * (1 - EDGE) && (free || finger.y > start.y + slop) -> 1
            else -> 0
        }
    }

    /** The page moves for as long as the finger is at an end of it. */
    suspend fun follow(pace: Float, slop: Float) {
        var last = withFrameNanos { it }
        while (held != null) {
            val now = withFrameNanos { it }
            // (By the clock, so it's as fast on every screen. A slow frame isn't made up for.)
            val seconds = ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            val way = if (moved) way(slop) else 0
            if (way == 0) continue
            try { scroll?.scrollBy(way * pace * seconds) }
            // (Something else moved the page: on with it, unless it's over.)
            catch (e: CancellationException) { currentCoroutineContext().ensureActive() }
            pick()
        }
    }
}

/** Everything in [all] from [from] to [to], the first one first; null: one of them isn't there. */
internal fun <T> passed(all: List<T>, from: String, to: String, id: (T) -> String): List<T>? {
    val a = all.indexOfFirst { id(it) == from }
    val b = all.indexOfFirst { id(it) == to }
    return if (a < 0 || b < 0) null else if (a <= b) all.subList(a, b + 1).toList() else all.subList(b, a + 1).reversed()
}

/** The page the tiles here are on, where they can be dragged over. */
internal val LocalDragSelect = androidx.compose.runtime.staticCompositionLocalOf<DragSelect?> { null }

/** For a page that shows [posts], in this order, and scrolls with [scroll]:
 *  goes to its tiles ([LocalDragSelect]) and on its list ([dragSelects]). */
@Composable
internal fun rememberDragSelect(scroll: ScrollableState, posts: List<MediaItem>): DragSelect {
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val drag = remember { DragSelect { runCatching { view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CLOCK_TICK) } } }
    SideEffect { drag.posts = posts; drag.scroll = scroll }
    val pace = with(LocalDensity.current) { PACE.toPx() }
    val slop = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop
    // (Not read while composing: the whole page would be built again for it.)
    LaunchedEffect(drag, pace, slop) { snapshotFlow { drag.held }.collectLatest { if (it != null) drag.follow(pace, slop) } }
    DisposableEffect(drag) { onDispose { drag.end() } }
    return drag
}

/** The list itself. */
internal fun Modifier.dragSelects(drag: DragSelect): Modifier = this
    .onGloballyPositioned { drag.page = it }
    .pointerInput(drag) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val held = drag.held ?: continue
                // (All of it is this drag's: nothing scrolls, swipes or opens meanwhile.)
                e.changes.forEach { it.consume() }
                val c = e.changes.firstOrNull { it.id == held.pointer }
                if (c == null || !c.pressed) drag.end() else drag.move(c.position, viewConfiguration.touchSlop)
            }
        }
    }
