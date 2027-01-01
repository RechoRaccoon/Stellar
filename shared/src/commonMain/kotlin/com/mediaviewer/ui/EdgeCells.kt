package com.mediaviewer.ui

import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import coil3.compose.AsyncImage
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.DimGray
import kotlin.math.roundToInt

/**
 * v3's tabs and filters: a row of cells from one edge of the screen to the
 * other, sharing the lines between them. The picked one is filled, the rest
 * are black with an outline. They share out the width; more than fit in it
 * scroll.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EdgeCells(
    labels: List<String>, selected: Int, tint: Color, height: Dp = 38.dp,
    icons: List<String?>? = null, trailing: List<ImageVector?>? = null,
    /** Supporters only (shimmering), and not possible here (gray). */
    locked: Int = -1, disabled: Int = -1,
    onHold: ((Int) -> Unit)? = null,
    /** All of them in sight, always: it doesn't scroll, and the cells give up
     *  their own room first. */
    fit: Boolean = false,
    /** The ones that drop down a list, drawn by themselves (see [DropCell]). */
    drops: Map<Int, @Composable () -> Unit> = emptyMap(),
    /** One more after them, that drops down a list (see [SortCell]). */
    end: (@Composable () -> Unit)? = null,
    onSelect: (Int) -> Unit
) {
    val tap = rememberHapticTap()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = constraints.maxWidth
        // The one that's picked is always in sight.
        val scroll = rememberScrollState()
        val pickedAt = remember { mutableStateOf<IntRange?>(null) }
        if (!fit) LaunchedEffect(selected, pickedAt.value == null) {
            val at = pickedAt.value ?: return@LaunchedEffect
            if (at.first < scroll.value) scroll.animateScrollTo(at.first, motion())
            else if (at.last > scroll.value + room) scroll.animateScrollTo(at.last - room, motion())
        }
        Layout(
            modifier = if (fit) Modifier else Modifier.horizontalScroll(scroll),
            content = {
                labels.forEachIndexed { i, label ->
                    drops[i]?.let { it(); return@forEachIndexed }
                    val on = i == selected
                    val fill by animateColorAsState(v3Cell(on, tint), motion(), label = "edgeCell")
                    Row(
                        Modifier.then(if (on) Modifier.onPlaced { val x = it.positionInParent().x.toInt(); pickedAt.value = x..x + it.size.width } else Modifier)
                            .background(fill).border(1.dp, v3Fill(tint))
                            .then(
                                if (i == disabled) Modifier.grayedOut()
                                else Modifier.combinedClickable(onLongClick = onHold?.let { hold -> { tap(); hold(i) } }) { tap(); onSelect(i) }
                            )
                            .padding(horizontal = if (fit) 0.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                    ) {
                        icons?.getOrNull(i)?.let {
                            AsyncImage(
                                model = it, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(18.dp).clip(com.mediaviewer.ui.theme.RoundedCornerShape(6.dp))
                            )
                        }
                        Text(
                            label, color = Color.White, fontSize = 13.sp, maxLines = 1, softWrap = false,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.supporterShine(i == locked)
                        )
                        trailing?.getOrNull(i)?.let { Box { Icon(it, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp)) } }
                    }
                }
                end?.invoke()
            }
        ) { cells, _ ->
            val tall = height.roundToPx()
            // (Two outlines next to each other are one line.)
            val line = 1.dp.roundToPx()
            val widths = cells.map { it.maxIntrinsicWidth(tall) }.let { own ->
                // (Too much even so, in a long language: each a little less.)
                val room = room + line * (cells.size - 1)
                if (fit && own.sum() > room) own.map { it * room / own.sum() } else own
            }
            val left = (room - (widths.sum() - line * (cells.size - 1))).coerceAtLeast(0)
            val placed = cells.mapIndexed { i, cell ->
                // (What doesn't divide goes to the first ones, a pixel each.)
                val more = left / cells.size + if (i < left % cells.size) 1 else 0
                cell.measure(Constraints.fixed(widths[i] + more, tall))
            }
            layout(placed.sumOf { it.width } - line * (cells.size - 1).coerceAtLeast(0), tall) {
                var x = 0
                placed.forEach { it.place(x, 0); x += it.width - line }
            }
        }
    }
}

/** What a Sort cell drops down: its choices, and which one it is now. */
class SortChoices(val options: List<Pair<String, ImageVector>>, val selected: Int, val onPick: (Int) -> Unit)

/** What the newest first is called in one list or another. */
private val NEWEST = setOf("Newest", "Most recently uploaded")

/** Newest first in the menu. The sort numbers themselves stay as they were. */
internal fun sortMenu(options: List<Pair<String, ImageVector>>, selected: Int, onPick: (Int) -> Unit): SortChoices {
    val newest = options.indexOfFirst { it.first in NEWEST }
    if (newest <= 0) return SortChoices(options, selected, onPick)
    val order = listOf(newest) + options.indices.filter { it != newest }
    return SortChoices(order.map { options[it] }, order.indexOf(selected).coerceAtLeast(0)) { onPick(order[it]) }
}

/** The same order, as indices into [options], for a v2 bubble list. */
internal fun sortMenuOrder(options: List<Pair<String, ImageVector>>): List<Int> {
    val newest = options.indexOfFirst { it.first in NEWEST }
    if (newest <= 0) return options.indices.toList()
    return listOf(newest) + options.indices.filter { it != newest }
}

/** The last cell of a row of filters: Sort, with its choices in a list that
 *  drops down from it. */
@Composable
internal fun SortCell(choices: SortChoices, tint: Color, chip: Boolean = false) = DropCell("Sort", choices, tint, chip = chip)

/** A cell with [choices] in a list that drops down from it. Filled while
 *  it's [on]. Until then a tap only picks it, if there's an [onPick]. */
@Composable
internal fun DropCell(
    label: String, choices: SortChoices, tint: Color, on: Boolean = false,
    /** The list starts where the cell does, instead of ending there. */
    fromStart: Boolean = false,
    /** A chip, as a profile's filters are drawn (see ProfileSubFilterRow),
     *  not a cell from edge to edge. */
    chip: Boolean = false,
    onPick: (() -> Unit)? = null
) {
    val tap = rememberHapticTap()
    var open by remember { mutableStateOf(false) }
    val showing = remember { MutableTransitionState(false) }
    showing.targetState = open
    val turn by animateFloatAsState(if (open) 180f else 0f, motion(), label = "sortArrow")
    val fill by animateColorAsState(v3Cell(open || on, tint), motion(), label = "sortCell")
    // (Under the cell, one end of it at the cell's. A tap outside closes it,
    // and on the cell itself that's the only one that counts.)
    val place = remember(fromStart) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                IntOffset((if (fromStart) anchorBounds.left else anchorBounds.right - popupContentSize.width).coerceAtLeast(0), anchorBounds.bottom - 1)
        }
    }
    Box {
        val press = Modifier.clickable { tap(); if (onPick != null && !on) onPick() else open = !open }
        if (chip) Row(
            Modifier.height(FILTER_CHIP_HEIGHT)
                .glassPanel(true, tint = if (on || open) tint else tint.copy(alpha = 0.4f), shape = RoundedCornerShape(12.dp))
                .then(press).padding(start = 9.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = if (on || open) Color.White else DimGray, fontSize = 11.sp, maxLines = 1, softWrap = false, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = if (on || open) Color.White else DimGray, modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = turn })
        }
        else Row(
            Modifier.fillMaxSize().background(fill).border(1.dp, v3Fill(tint)).then(press),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
        ) {
            Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1, softWrap = false, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = turn })
        }
        if (showing.currentState || showing.targetState) Popup(place, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
            // (v4: glass, its choices coming out one by one.)
            if (com.mediaviewer.util.UiToggles.v4Ui) AnimatedVisibility(
                showing, enter = fadeIn(motion()) + androidx.compose.animation.scaleIn(motion(), initialScale = 0.92f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (fromStart) 0f else 1f, 0f)),
                exit = fadeOut(motion()) + androidx.compose.animation.scaleOut(motion(), targetScale = 0.92f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (fromStart) 0f else 1f, 0f))
            ) {
                DropList(choices.options.map { (label, icon) -> DropItem(label, icon) }, choices.selected, tint) { i -> open = false; if (i != choices.selected) choices.onPick(i) }
            }
            else AnimatedVisibility(
                showing, enter = expandVertically(motion(), Alignment.Top) + fadeIn(motion()), exit = shrinkVertically(motion(), Alignment.Top) + fadeOut(motion())
            ) {
                Column(Modifier.width(IntrinsicSize.Max).v3Surface(tint).border(1.dp, v3Fill(tint))) {
                    choices.options.forEachIndexed { i, (label, icon) ->
                        Row(
                            Modifier.fillMaxWidth().height(44.dp).background(if (i == choices.selected) v3Fill(tint) else v3Bar(tint))
                                .border(0.5.dp, v3Fill(tint)).clickable { tap(); open = false; if (i != choices.selected) choices.onPick(i) }
                                .padding(start = 14.dp, end = 18.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Text(label, color = Color.White, fontSize = 14.sp, maxLines = 1, softWrap = false, fontWeight = if (i == choices.selected) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
    }
}

/** One choice of a [DropList]. [dim]: there, but it can't do anything here. */
internal class DropItem(val label: String, val icon: ImageVector?, val dim: Boolean = false)

/**
 * v4's dropdown: a small glass panel with the one corner, its choices coming
 * out one after another from the top, a haptic tick with each, the picked
 * one ([selected]) filled with the color as a picked tab is.
 */
@Composable
internal fun DropList(items: List<DropItem>, selected: Int?, tint: Color, onPick: (Int) -> Unit) {
    val tap = rememberHapticTap()
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.width(IntrinsicSize.Max).popupPanel(tint, shape).padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items.forEachIndexed { i, item ->
            val out = remember { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(i * 28L)
                runCatching { view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CLOCK_TICK) }
                out.animateTo(1f, Motion.burst())
            }
            val on = i == selected
            val ink = Color.White.copy(alpha = if (item.dim) 0.4f else 1f)
            Row(
                Modifier.fillMaxWidth().height(36.dp)
                    .graphicsLayer {
                        val p = out.value
                        alpha = p.coerceIn(0f, 1f)
                        translationY = (1f - p) * -8.dp.toPx()
                        val sc = 0.9f + 0.1f * p
                        scaleX = sc; scaleY = sc
                    }
                    .clip(RoundedCornerShape(9.dp))
                    .then(if (on) Modifier.background(v3Cell(true, tint)) else Modifier)
                    .clickable { tap(); onPick(i) }
                    .padding(start = 10.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (item.icon != null) Icon(item.icon, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
                Text(item.label, color = ink, fontSize = 13.sp, maxLines = 1, softWrap = false, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

/**
 * A page whose tabs and filters ([header]) are a part of it, though each of
 * them shows a list of its own: scrolling the list scrolls them away first,
 * and they're back once it's at its top again.
 */
@Composable
internal fun ScrolledHeader(
    /** Where it is, 0 or less: kept by the caller, so it can be put back. */
    away: MutableFloatState, modifier: Modifier = Modifier, header: @Composable () -> Unit, content: @Composable () -> Unit
) {
    val tall = remember { intArrayOf(0) }
    val slowing = androidx.compose.animation.rememberSplineBasedDecay<Float>()
    val follow = remember(away, slowing) {
        object : NestedScrollConnection {
            /** Counts the touches: a new one stops what the last one threw. */
            private var touch = 0
            fun move(by: Float): Offset {
                val was = away.floatValue
                away.floatValue = (was + by).coerceIn(-tall[0].toFloat(), 0f)
                return Offset(0f, away.floatValue - was)
            }
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) touch++
                return if (available.y < 0f) move(available.y) else Offset.Zero
            }
            // (What the list has no more use for: it's at its top.)
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (available.y > 0f) move(available.y) else Offset.Zero
            // (Thrown up: the list stops dead at its own top and hands on the speed
            // it still had. Not taken, the tabs stayed away and the page seemed to
            // stop just short of its top.)
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (available.y <= 0f || away.floatValue >= 0f) return Velocity.Zero
                val mine = touch
                var last = 0f
                var left = available.y
                AnimationState(initialValue = 0f, initialVelocity = available.y).animateDecay(slowing) {
                    if (touch != mine) { cancelAnimation(); return@animateDecay }
                    val by = value - last
                    last = value
                    left = velocity
                    if (by - move(by).y > 0.5f) cancelAnimation()
                }
                return Velocity(0f, available.y - left)
            }
        }
    }
    Layout(
        modifier = modifier.clipToBounds().nestedScroll(follow),
        content = { Box { header() }; Box { content() } }
    ) { (top, list), constraints ->
        val head = top.measure(constraints.copy(minHeight = 0))
        tall[0] = head.height
        // (As tall as the page whether they're there or not, so it isn't laid
        // out again while they leave.)
        val body = list.measure(constraints.copy(minHeight = constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val y = away.floatValue.coerceIn(-head.height.toFloat(), 0f).roundToInt()
            body.place(0, head.height + y)
            head.place(0, y)
        }
    }
}
