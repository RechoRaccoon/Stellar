package com.mediaviewer.ui

import androidx.compose.animation.core.AnimationVector3D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.animateValueAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.ui.theme.background
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.BoardPlaces
import com.mediaviewer.util.ProfileHome
import com.mediaviewer.util.rememberHapticTap
import kotlin.math.roundToInt

/**
 * v3's profile: its stacks, all in one grid, so one that comes or goes only
 * moves the others over, and each keeps what it shows. Between them can be
 * dividers, bands of the profile's color from edge to edge with a name on them;
 * the stacks after one start on a new line (see [BoardPlaces]). While the profile is
 * being edited all of them are dragged into any order ([sort]), like Home's,
 * there's a + where the next stack would be, and a band with one at the bottom.
 */
internal class StackBoard {
    lateinit var sort: DragSort
    /** The order they're being dragged into, until it's saved. */
    var dragged by mutableStateOf<List<String>?>(null)
    /** Keeps an order, given as the stacks' keys. */
    var save: (List<String>) -> Unit = {}

    internal var shown by mutableStateOf<List<String>>(emptyList())
    /** Which of those are dividers. */
    internal var wide by mutableStateOf<Set<String>>(emptySet())
    internal var columns by mutableStateOf(2)
    /** The divider that's being named. */
    internal var naming by mutableStateOf<String?>(null)
    /** Where the grid is on the screen, and how big a stack is and how far
     *  the next one starts; the same for a divider. */
    internal var origin by mutableStateOf(Offset.Zero)
    internal var cell by mutableStateOf(Size.Zero)
    internal var step by mutableStateOf(Offset.Zero)
    internal var band by mutableStateOf(Size.Zero)
    internal var bandStep by mutableStateOf(0f)
    /** How much shorter than a line of stacks the +'s is, when it's alone on one. */
    internal var short by mutableStateOf(0f)

    private val laid by derivedStateOf { BoardPlaces(shown, { it in wide }, columns) }
    internal fun laid() = laid
    internal fun at(i: Int): Offset {
        val spot = laid.spots[i]
        val add = shown.indexOf(BoardPlaces.ADD)
        return Offset(spot.column * step.x, BoardPlaces.height(spot, step.y, bandStep) - if (add in 0 until i) short else 0f)
    }
    /** From the list's own corner to the grid's. */
    private fun off() = origin - sort.origin
    internal fun places(): List<Pair<Any, Rect>> = shown.mapIndexedNotNull { i, key ->
        if (key == BoardPlaces.ADD || i > laid.spots.lastIndex) return@mapIndexedNotNull null
        key to if (key in wide) Rect(off() + at(i) - Offset((band.width - (step.x * columns - (step.x - cell.width))) / 2, 0f), band) else Rect(off() + at(i), cell)
    }
    fun move(from: Any, to: Any) {
        val order = shown.toMutableList()
        val at = order.indexOf(to)
        if (at >= 0 && order.remove(from)) { order.add(at, from as String); put(order) }
    }
    private fun put(order: List<String>) {
        dragged = order - BoardPlaces.ADD
        shown = if (BoardPlaces.ADD in order) BoardPlaces.withAdd(order) { it in wide } else order
    }
    /** What dividers do to where a thing goes (see [BoardPlaces.moved]). */
    internal fun around(key: Any, held: Rect): Boolean? {
        if (wide.isEmpty()) return null
        val top = held.top - off().y
        val order = BoardPlaces.moved(shown, { it in wide }, columns, key as String, top, top + held.height / 2, step.y, bandStep, band.height)
        if (order != null) { put(order); return true }
        return if (key in wide || places().any { (k, r) -> k in wide && held.center.y in r.top..r.bottom }) false else null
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
            board.sort.place = board::around
        }
    }
}

/** How far below the screen a stack starts to load. */
private const val AHEAD = 1.0f

/** How tall a divider is. */
private val BAND = 40.dp

/** Over a divider that's the first thing on the board: it's as far under the
 *  links as those are under the bio's words. (Stacks lean, and have room of their own.) */
private val FIRST_BAND = 5.5.dp

/** A place on its way to another: which column, and how many lines and dividers down. */
private data class Way(val column: Float, val rows: Float, val bands: Float)
private val WAY = TwoWayConverter<Way, AnimationVector3D>({ AnimationVector3D(it.column, it.rows, it.bands) }, { Way(it.v1, it.v2, it.v3) })
private fun BoardPlaces.Spot.way() = Way(column.toFloat(), rows.toFloat(), bands.toFloat())

/** [stacks] and [dividers] on [board], the way [names] (their keys) has them. */
@Composable
internal fun StackBoardGrid(
    board: StackBoard, names: List<String>, stacks: List<ProfileStack>, dividers: List<ProfileHome.Divider>, columns: Int, tint: Color,
    /** While it's edited: makes another stack, or another divider ([names] as they are now). */
    onAdd: (() -> Unit)?, onAddDivider: ((List<String>) -> String?)? = null
) {
    val byKey = stacks.associateBy { it.key }
    val bands = dividers.associateBy { it.id }
    val there = byKey.keys + bands.keys
    // (With the + among them: it's right after the last stack, so a divider made
    // under it stays under it.)
    val order = (board.dragged ?: names).filter { it in there }.let { known -> known + (there - known.toSet()) }
        .let { all -> if (onAdd != null) BoardPlaces.withAdd(all) { it in bands } else all }
    if (board.wide != bands.keys) board.wide = bands.keys
    if (board.shown != order) board.shown = order
    if (board.columns != columns) board.columns = columns
    val laid = remember(order, columns, bands.keys) { BoardPlaces(order, { it in bands }, columns) }
    val ways = remember { HashMap<String, State<Way>>() }
    val editing = onAddDivider != null
    // (The + is on a line of its own: that line is only as tall as it is.)
    val add = order.indexOf(BoardPlaces.ADD)
    val alone = add >= 0 && laid.spots[add].column == 0
    Layout(
        modifier = Modifier.fillMaxWidth().padding(horizontal = PROFILE_EDGE).padding(top = if (order.firstOrNull() in bands) FIRST_BAND else 0.dp, bottom = 14.dp)
            .onGloballyPositioned { board.origin = it.positionInRoot() },
        content = {
            order.forEachIndexed { i, id ->
                key(id) {
                    ways[id] = animateValueAsState(laid.spots[i].way(), WAY, motion(), label = "stackSpot")
                    val stack = byKey[id]
                    if (id == BoardPlaces.ADD) Box { AddStack(tint, Modifier) { onAdd?.invoke() } }
                    else if (stack != null) StackButton(stack, tint, Modifier.dragSorted(board.sort, id, Modifier), held = { board.sort.held != null }, near = { near(board, order.indexOf(id)) })
                    else DividerBand(
                        bands.getValue(id), tint, Modifier.dragSorted(board.sort, id, Modifier), editing = editing, naming = board.naming == id,
                        onTap = { if (board.sort.held == null && board.sort.landing == null) board.naming = id },
                        onNamed = { name -> ProfileHome.nameDivider(id, name); if (board.naming == id) board.naming = null }
                    )
                }
            }
            if (onAddDivider != null) key("addDivider") {
                val tap = rememberHapticTap()
                Box(Modifier.fillMaxWidth().height(BAND).v3Surface(tint, filled = true).clickable { tap(); board.naming = onAddDivider(board.shown - BoardPlaces.ADD) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, contentDescription = tr("Add Divider"), tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }
        }
    ) { children, constraints ->
        val across = 12.dp.roundToPx()
        val down = 14.dp.roundToPx()
        val width = (constraints.maxWidth - across * (columns - 1)) / columns
        val full = constraints.maxWidth + PROFILE_EDGE.roundToPx() * 2
        val placed = children.mapIndexed { i, child ->
            val wide = i >= order.size || order[i] in bands
            child.measure(Constraints.fixedWidth(if (wide) full else width))
        }
        val height = placed.take(order.size).filterIndexed { i, _ -> order[i] in byKey }.maxOfOrNull { it.height } ?: placed.getOrNull(add)?.height ?: 0
        val band = BAND.roundToPx()
        val step = Offset((width + across).toFloat(), (height + down).toFloat())
        val bandStep = (band + down).toFloat()
        val short = if (alone) (height - placed[add].height).coerceAtLeast(0).toFloat() else 0f
        // All of it, down to under the last line.
        val lines = laid.rows * step.y + laid.bands * bandStep - short
        val last = if (onAddDivider != null) placed.last() else null
        layout(constraints.maxWidth, ((lines + if (last != null) bandStep else 0f) - down).roundToInt().coerceAtLeast(0)) {
            board.cell = Size(width.toFloat(), height.toFloat())
            board.step = step
            board.band = Size(full.toFloat(), band.toFloat())
            board.bandStep = bandStep
            board.short = short
            placed.forEachIndexed { i, child ->
                if (child === last) { child.place((constraints.maxWidth - full) / 2, lines.roundToInt()); return@forEachIndexed }
                val id = order[i]
                // (The one in hand is moved by the hand: its place is where it'd land.)
                val still = laid.spots[i].way()
                val way = if (board.sort.held == id || board.sort.landing == id) still else ways[id]?.value ?: still
                val left = if (id in bands) (constraints.maxWidth - full) / 2 else 0
                val up = if (add in 0 until i) short else 0f
                child.place(left + (way.column * step.x).roundToInt(), (way.rows * step.y + way.bands * bandStep - up).roundToInt())
            }
        }
    }
}

/** One divider. While the profile's edited, a tap names it, right there. */
@Composable
private fun DividerBand(divider: ProfileHome.Divider, tint: Color, modifier: Modifier, editing: Boolean, naming: Boolean, onTap: () -> Unit, onNamed: (String) -> Unit) {
    val tap = rememberHapticTap()
    val style = androidx.compose.material3.LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold))
    Box(
        modifier.fillMaxWidth().height(BAND).v3Surface(tint, filled = true).then(if (editing && !naming) Modifier.clickable(interactionSource = null, indication = null) { tap(); onTap() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 48.dp), contentAlignment = Alignment.Center) {
            if (naming) NameHere(divider.name, style, onDone = onNamed)
            else if (divider.name.isNotBlank()) PlainText(divider.name, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else if (editing) Text("Name", style = style, color = Color.White.copy(alpha = 0.5f), maxLines = 1)
        }
        if (editing) Box(Modifier.align(Alignment.CenterEnd).size(BAND).clickable { tap(); ProfileHome.removeDivider(divider.id) }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Close, contentDescription = tr("Delete"), tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

/** Whether the stack in place [i] is on the screen, or soon will be. */
private fun near(board: StackBoard, i: Int): Boolean {
    val screen = board.sort.screen().height
    if (board.step == Offset.Zero || screen <= 0f) return i < board.columns * 3
    if (i !in board.laid().spots.indices) return false
    return board.origin.y + board.at(i).y < screen * (1f + AHEAD)
}
