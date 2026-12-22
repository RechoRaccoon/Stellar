package com.mediaviewer.ui

import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateValueAsState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.mediaviewer.ui.theme.motion
import kotlin.math.roundToInt

/**
 * v3's profile: its stacks, all in one grid, so one that comes or goes only
 * moves the others over, and each keeps what it shows. While the profile is
 * being edited they're dragged into any order ([sort]), like Home's, and
 * there's a + where the next one would be.
 */
internal class StackBoard {
    lateinit var sort: DragSort
    /** The order they're being dragged into, until it's saved. */
    var dragged by mutableStateOf<List<String>?>(null)
    /** Keeps an order, given as the stacks' keys. */
    var save: (List<String>) -> Unit = {}

    internal var shown by mutableStateOf<List<String>>(emptyList())
    internal var columns by mutableStateOf(2)
    /** Where the grid is on the screen, and how big a stack is and how far
     *  the next one starts. */
    internal var origin by mutableStateOf(Offset.Zero)
    internal var cell by mutableStateOf(Size.Zero)
    internal var step by mutableStateOf(Offset.Zero)

    internal fun spot(i: Int) = Offset((i % columns).toFloat(), (i / columns).toFloat())
    internal fun places(): List<Pair<Any, Rect>> = shown.mapIndexed { i, key ->
        val at = spot(i)
        key to Rect(origin - sort.origin + Offset(at.x * step.x, at.y * step.y), cell)
    }
    fun move(from: Any, to: Any) {
        val order = shown.toMutableList()
        val at = order.indexOf(to)
        if (at >= 0 && order.remove(from)) { order.add(at, from as String); dragged = order; shown = order }
    }
}

internal val LocalStackBoard = androidx.compose.runtime.staticCompositionLocalOf { StackBoard() }

@Composable
internal fun rememberStackBoard(state: LazyListState): StackBoard {
    val scope = rememberCoroutineScope()
    return remember(state, scope) {
        StackBoard().also { board ->
            board.sort = DragSort(
                vertical = true, places = board::places,
                viewport = { state.layoutInfo.viewportSize.let { Size(it.width.toFloat(), it.height.toFloat()) } },
                scrollBy = { state.scrollBy(it) }, stayPut = {}, scope = scope
            )
        }
    }
}

/** How far below the screen a stack starts to load. */
private const val AHEAD = 1.0f

/** [stacks], in their order, on [board]. */
@Composable
internal fun StackBoardGrid(board: StackBoard, stacks: List<ProfileStack>, columns: Int, tint: Color, onAdd: (() -> Unit)?) {
    val byKey = stacks.associateBy { it.key }
    val order = (board.dragged ?: stacks.map { it.key }).filter { it in byKey }.let { known -> known + (byKey.keys - known.toSet()) }
    if (board.shown != order) board.shown = order
    if (board.columns != columns) board.columns = columns
    val spots = remember { HashMap<String, State<Offset>>() }
    val alone = order.size % columns == 0
    Layout(
        modifier = Modifier.fillMaxWidth().padding(horizontal = PROFILE_EDGE).padding(bottom = 14.dp)
            .onGloballyPositioned { board.origin = it.positionInRoot() },
        content = {
            order.forEach { id ->
                key(id) {
                    val stack = byKey.getValue(id)
                    spots[id] = animateValueAsState(board.spot(order.indexOf(id)), Offset.VectorConverter, motion(), label = "stackSpot")
                    StackButton(stack, tint, Modifier.dragSorted(board.sort, id, Modifier), held = { board.sort.held != null }, near = { near(board, order.indexOf(id)) })
                }
            }
            if (onAdd != null) key("add") {
                spots["add"] = animateValueAsState(board.spot(order.size), Offset.VectorConverter, motion(), label = "stackSpot")
                Box { AddStack(tint, alone, Modifier.fillMaxWidth(), onAdd) }
            }
        }
    ) { children, constraints ->
        val across = 12.dp.roundToPx()
        val down = 14.dp.roundToPx()
        val width = (constraints.maxWidth - across * (columns - 1)) / columns
        val placed = children.mapIndexed { i, child ->
            child.measure(Constraints.fixedWidth(if (i == order.size && alone) constraints.maxWidth else width))
        }
        val height = placed.take(order.size).maxOfOrNull { it.height } ?: 0
        val step = Offset((width + across).toFloat(), (height + down).toFloat())
        val lines = (order.size + columns - 1) / columns
        val add = placed.getOrNull(order.size)
        layout(constraints.maxWidth, (lines * (height + down) - down).coerceAtLeast(0) + if (add != null && alone) add.height + down else 0) {
            board.cell = Size(width.toFloat(), height.toFloat())
            board.step = step
            placed.forEachIndexed { i, child ->
                val id = order.getOrNull(i)
                // (The one in hand is moved by the hand: its place is where it'd land.)
                val at = if (id != null && (board.sort.held == id || board.sort.landing == id)) board.spot(i) else spots[id ?: "add"]?.value ?: board.spot(i)
                child.place((at.x * step.x).roundToInt(), (at.y * step.y).roundToInt())
            }
        }
    }
}

/** Whether the stack in place [i] is on the screen, or soon will be. */
private fun near(board: StackBoard, i: Int): Boolean {
    val screen = board.sort.screen().height
    if (board.step == Offset.Zero || screen <= 0f) return i < board.columns * 3
    return board.origin.y + board.spot(i).y * board.step.y < screen * (1f + AHEAD)
}
