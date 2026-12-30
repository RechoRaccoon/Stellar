package com.mediaviewer.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.mediaviewer.model.MediaItem
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.util.rememberHapticTap

/**
 * Selection mode on the post grids (Explore, profiles): press and hold a
 * post, or right-click it, and it's picked — washed and outlined in your
 * own profile color, with its number — and from then on a tap picks or
 * drops posts instead of opening them. Held and dragged, it picks every post
 * it passes (see [DragSelect]). The order they were picked in is
 * kept, and every action on them ([SelectionBarButtons]) goes in that order.
 * Dropping the last one (or the bar's X, or Back) ends it.
 */
object PostSelection {
    /** The picked posts, in the order they were picked (Compose state). */
    val selected = mutableStateListOf<MediaItem>()

    // (Its own state: who only asks this isn't told of every single pick.)
    val active: Boolean by androidx.compose.runtime.derivedStateOf { selected.isNotEmpty() }

    /** Posts are being dragged over (see [DragSelect]): the page's own swipes wait. */
    internal var dragging = false

    /** What a drag has [passed], on top of what was picked [before] it (or, not [adding], taken from that). */
    internal fun pass(before: List<MediaItem>, passed: List<MediaItem>, adding: Boolean) {
        val ids = (if (adding) before else passed).mapTo(HashSet()) { it.id }
        val next = if (adding) before + passed.filter { ids.add(it.id) } else before.filter { it.id !in ids }
        selected.clear(); selected.addAll(next)
        if (next.isEmpty()) moreMenuOpen = false
    }

    /** 1 for the first one picked, 2 for the next…; 0 = not picked. */
    fun orderOf(item: MediaItem): Int = selected.indexOfFirst { it.id == item.id } + 1

    fun toggle(item: MediaItem) {
        val i = selected.indexOfFirst { it.id == item.id }
        if (i >= 0) selected.removeAt(i) else selected.add(item)
        // Untoggling the last pick ends selection — the menu must not
        // outlive it and float over the reverted bar.
        if (selected.isEmpty()) moreMenuOpen = false
    }

    fun clear() { selected.clear(); moreMenuOpen = false }

    /** Selection mode's More menu (see SelectionBarButtons): open, and
     *  the More button's bounds in root coordinates, for
     *  BubbleActionStack's anchor. */
    var moreMenuOpen by mutableStateOf(false)
    var moreAnchor by mutableStateOf<Pair<Offset, IntSize>?>(null)

    /** The touch the outermost selectable tile under it took (see
     *  postSelectable): held only while that touch lasts. */
    internal var claimed: androidx.compose.ui.input.pointer.PointerId? = null

    /** Saved Posts, with a folder open: a post held until it's picked and
     *  then moved is dragged instead — this hears where it is (in root
     *  coordinates) as it moves. Null where posts can't be reordered. */
    var reorder: ((MediaItem, Offset) -> Unit)? = null
}

/** Whether post tiles here can be picked: profile pages, Saved Posts,
 *  and Search's Tagged page (not the Hub, Explore, or Search's other
 *  tabs). */
val LocalPostSelectable = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * A post tile, watched for selection mode (see [PostSelection]): press and
 * hold, or a right-click, picks it; while picking, a tap picks or drops it
 * instead of opening it (the tile's own tap never sees it). Otherwise the
 * tile's own taps, swipes and holds are left alone. Draws the picked look —
 * your color over the whole tile, its thumbnail included, in the tile's
 * own [shape] (rounded or square, as Settings has it), outlined, with its
 * number — on top. Does nothing where tiles can't be picked
 * ([LocalPostSelectable]).
 */
fun Modifier.postSelectable(item: MediaItem, shape: Shape = RectangleShape): Modifier = composed {
    if (!LocalPostSelectable.current) return@composed this
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val order = PostSelection.orderOf(item)
    // (Only a picked one has a color and a number: every tile that scrolled in
    // looked yours up and got something to measure text with, for nothing.)
    val self = if (order > 0) rememberSelfTint(null, NeutralGlassTint) else NeutralGlassTint
    val tint = if (com.mediaviewer.util.UiToggles.v3Ui) self else lerp(self, Color.White, 0.2f)
    val measurer = if (order > 0) rememberTextMeasurer() else null
    val latest by androidx.compose.runtime.rememberUpdatedState(item)
    // (Where the tile is, to tell a drag where the finger is on screen.)
    val coords = androidx.compose.runtime.remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val drag = LocalDragSelect.current
    val dragNow by androidx.compose.runtime.rememberUpdatedState(drag)
    androidx.compose.runtime.DisposableEffect(drag) {
        val tile = DragSelect.Tile({ latest }, { coords[0] })
        drag?.add(tile)
        onDispose { drag?.remove(tile) }
    }
    fun pick() {
        runCatching { view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.LONG_PRESS) }
        PostSelection.toggle(latest)
    }
    this
        .onGloballyPositioned { coords[0] = it }
        .pointerInput(Unit) {
            awaitEachGesture {
                // The first press of the touch, kept with the event it
                // arrived in: which mouse button it was is read from THAT
                // event below. (It used to be read from the scope's
                // current event after a plain wait for the press — which
                // has moved on to a later event of the gesture by then,
                // so a right click's buttons were never seen and it never
                // picked, while holding the left button, which re-reads
                // each event as it comes, worked.)
                var downEvent: androidx.compose.ui.input.pointer.PointerEvent? = null
                var found: androidx.compose.ui.input.pointer.PointerInputChange? = null
                while (found == null) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val c = ev.changes.firstOrNull { it.changedToDownIgnoreConsumed() }
                    if (c != null) { downEvent = ev; found = c }
                }
                val down = found!!
                val firstEvent = downEvent!!
                // (A tile inside another selectable one: only the outer one acts.)
                if (PostSelection.claimed == down.id) return@awaitEachGesture
                PostSelection.claimed = down.id
                // (The claim is this touch's alone, and is given back when
                // the touch ends: a pointer's id is reused (a mouse is always
                // the same id), so keeping it forever stopped every later
                // long-press and right-click from ever picking again.)
                try {
                    // A right click, or Ctrl / Shift / ⌘ + click: picks (or unpicks)
                    // straight away, no holding.
                    val mods = firstEvent.keyboardModifiers
                    if (firstEvent.buttons.isSecondaryPressed || mods.isCtrlPressed || mods.isShiftPressed || mods.isMetaPressed) {
                        firstEvent.changes.forEach { it.consume() }
                        pick()
                        return@awaitEachGesture
                    }
                    val selecting = PostSelection.active
                    var moved = false
                    var up: androidx.compose.ui.input.pointer.PointerInputChange? = null
                    // Where each finger touched down: a second finger resting
                    // (or tapping fast beside this one) is no reason to give up
                    // on this tap — only a finger that actually travels is.
                    // (Any second finger used to count as "moved" and drop
                    // the touch, which left the tile's own tap free to open
                    // the post in the middle of picking.)
                    val starts = HashMap<androidx.compose.ui.input.pointer.PointerId, Offset>()
                    starts[down.id] = down.position
                    val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            for (ch in ev.changes) {
                                if (!ch.pressed) continue
                                val start = starts.getOrPut(ch.id) { ch.position }
                                if ((ch.position - start).getDistance() > viewConfiguration.touchSlop) moved = true
                            }
                            if (moved) break
                            val c = ev.changes.firstOrNull { it.id == down.id }
                            if (c == null) break
                            if (!c.pressed) { up = c; break }
                        }
                    } == null
                    if (moved) return@awaitEachGesture
                    if (held) {
                        // Saved Posts: held from outside selection mode, picking
                        // it and then moving drags it to a new place instead.
                        val reorder = PostSelection.reorder.takeIf { !selecting }
                        val before = PostSelection.selected.toList()
                        pick()
                        // Moved from here on, it picks what it passes: the page takes it.
                        if (reorder == null) dragNow?.begin(down.id, latest, before, PostSelection.orderOf(latest) > 0, coords[0], down.position)
                        var dragging = false
                        // The rest of this touch is selection's: the tile doesn't open.
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            ev.changes.forEach { it.consume() }
                            val c = ev.changes.firstOrNull { it.id == down.id }
                            if (c == null || !c.pressed) break
                            if (reorder != null && (dragging || (c.position - down.position).getDistance() > viewConfiguration.touchSlop)) {
                                // (A drag, not a pick: the post goes back to unpicked.)
                                if (!dragging) { dragging = true; PostSelection.clear() }
                                coords[0]?.takeIf { it.isAttached }?.let { reorder(latest, it.localToRoot(c.position)) }
                            }
                        }
                    } else if (selecting || PostSelection.active) {
                        // (Still picking when this touch ends — even if the last
                        // pick was dropped meanwhile — a tap never opens.)
                        up?.let { it.consume(); if (selecting) PostSelection.toggle(latest) }
                    }
                } finally {
                    if (PostSelection.claimed == down.id) PostSelection.claimed = null
                }
            }
        }
        .drawWithContent {
            drawContent()
            if (order > 0 && measurer != null) {
                // Over everything the tile draws (its picture too), in its own shape.
                val outline = shape.createOutline(size, layoutDirection, this)
                // (v3: the outline and number alone, or the wash is a shade of its own.)
                val v3 = com.mediaviewer.util.UiToggles.v3Ui
                val ink = if (v3) v3Fill(tint) else tint
                if (!v3) drawOutline(outline, tint.copy(alpha = 0.32f))
                val w = 3.dp.toPx()
                val inner = shape.createOutline(androidx.compose.ui.geometry.Size(size.width - w, size.height - w), layoutDirection, this)
                translate(w / 2, w / 2) { drawOutline(inner, ink, style = Stroke(w)) }
                // Its number, in a badge at the top right.
                val r = 11.dp.toPx()
                val c = Offset(size.width - r - 7.dp.toPx(), r + 7.dp.toPx())
                if (v3) drawRoundRect(ink, Offset(c.x - r, c.y - r), androidx.compose.ui.geometry.Size(2 * r, 2 * r), androidx.compose.ui.geometry.CornerRadius(2 * r / 3))
                else drawCircle(tint, radius = r, center = c)
                val label = measurer.measure(order.toString(), TextStyle(color = if (v3) com.mediaviewer.ui.theme.ThemeInk.on(ink, Color.White) else Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold))
                drawText(label, topLeft = Offset(c.x - label.size.width / 2f, c.y - label.size.height / 2f))
            }
        }
}

/** What selection mode's buttons do (set by LocalOverlayHost, which has the
 *  ViewModel): each is the app's own action, run on every picked post in
 *  the order they were picked. */
class SelectionActions(
    val selfDid: String,
    val onSave: (List<MediaItem>) -> Unit,
    val onDownload: (List<MediaItem>, Boolean) -> Unit,
    val onShare: (List<MediaItem>) -> Unit,
    val onTag: (List<MediaItem>) -> Unit,
    val onArchive: (List<MediaItem>) -> Unit,
    val onDelete: (List<MediaItem>) -> Unit
)

/**
 * Selection mode's buttons, in place of an interaction bar's own (the bar
 * itself stays — same pill, same place): Save, Download, Download as GIF,
 * Tag and Share, with the very icons the post's own bar uses, and — when
 * every picked post is yours — a More button opening the post's More menu
 * (Archive, Delete) over the bar, exactly as the Timeline's More button
 * does. The count and Cancel are at the top of the page instead (see
 * [SelectionCountBubble]).
 */
@Composable
fun SelectionBarButtons(iconSize: androidx.compose.ui.unit.Dp = 20.dp) {
    val actions = LocalOverlays.selection ?: return
    com.mediaviewer.ui.compat.BackHandler(onBack = { PostSelection.clear() })
    val tap = rememberHapticTap()
    val picked = PostSelection.selected.toList()
    val allMine = actions.selfDid.isNotBlank() && picked.all { it.author.did == actions.selfDid && it.postUri.isNotBlank() }
    @Composable
    fun Btn(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
        Box(
            modifier.then(Modifier.size(width = 40.dp, height = 44.dp).clip(CircleShape).clickable { tap(); onClick() }),
            contentAlignment = Alignment.Center
        ) { content() }
    }
    Btn("Save", { actions.onSave(picked) }) {
        Icon(Icons.Outlined.BookmarkBorder, contentDescription = "Save", tint = Color.White, modifier = Modifier.size(iconSize))
    }
    Btn("Download", { actions.onDownload(picked, false); PostSelection.clear() }) {
        Icon(Icons.Default.Download, contentDescription = "Download", tint = Color.White, modifier = Modifier.size(iconSize))
    }
    Btn("Download as GIF", { actions.onDownload(picked, true); PostSelection.clear() }) {
        com.mediaviewer.i18n.Text("GIF", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
    Btn("Tag", { actions.onTag(picked) }) {
        Icon(Icons.Filled.LocalOffer, contentDescription = "Tag", tint = Color.White, modifier = Modifier.size(iconSize))
    }
    Btn("Share", { actions.onShare(picked) }) {
        Icon(Icons.Default.Send, contentDescription = "Share", tint = Color.White, modifier = Modifier.size(iconSize))
    }
    if (allMine) {
        Btn(
            "More",
            { PostSelection.moreMenuOpen = !PostSelection.moreMenuOpen },
            Modifier.onGloballyPositioned { PostSelection.moreAnchor = it.positionInRoot() to it.size }
        ) {
            Icon(
                if (PostSelection.moreMenuOpen) Icons.Default.Close else Icons.Default.Menu,
                contentDescription = "More", tint = Color.White, modifier = Modifier.size(iconSize)
            )
        }
    }
    moderating(picked, actions.selfDid)?.let { page ->
        Btn("Moderate", { PostSelection.clear(); ModPages.go(page) }) {
            Icon(Icons.Filled.Shield, contentDescription = "Moderate", tint = Color.White, modifier = Modifier.size(iconSize))
        }
    }
}

/**
 * v3: what to do with the picked posts, in the dock's place. First what a
 * post's own column has, in its order, then the downloads, then what can only
 * be done to your own, Delete last of all.
 */
@Composable
internal fun SelectionDock(tint: Color, turn: () -> Float) {
    val actions = LocalOverlays.selection ?: return
    if (PostSelection.active) com.mediaviewer.ui.compat.BackHandler(onBack = { PostSelection.clear() })
    val tap = rememberHapticTap()
    // (Still the last ones while it fades back into the dock.)
    val last = remember { arrayOf<List<MediaItem>>(emptyList()) }
    if (PostSelection.active) last[0] = PostSelection.selected.toList()
    val picked = last[0]
    val allMine = actions.selfDid.isNotBlank() && picked.all { it.author.did == actions.selfDid && it.postUri.isNotBlank() }
    val keys = buildList<Triple<String, ImageVector?, () -> Unit>> {
        add(Triple("Save", Icons.Outlined.BookmarkBorder) { actions.onSave(picked) })
        add(Triple("Share", Icons.Default.Send) { actions.onShare(picked) })
        add(Triple("Tag", Icons.Filled.LocalOffer) { actions.onTag(picked) })
        add(Triple("Download", Icons.Default.Download) { actions.onDownload(picked, false); PostSelection.clear() })
        add(Triple("GIF", null) { actions.onDownload(picked, true); PostSelection.clear() })
        if (allMine) {
            add(Triple("Archive", Icons.Default.Inventory2) { actions.onArchive(picked) })
            add(Triple("Delete", Icons.Default.Delete) { actions.onDelete(picked) })
        }
        moderating(picked, actions.selfDid)?.let { page -> add(Triple("Moderate", Icons.Filled.Shield) { PostSelection.clear(); ModPages.go(page) }) }
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        keys.forEach { (label, icon, act) ->
            Box(
                Modifier.weight(1f).fillMaxHeight().background(tint).clickable(enabled = PostSelection.active) { tap(); act() },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.graphicsLayer { rotationZ = turn() }) {
                    if (icon != null) Icon(icon, contentDescription = com.mediaviewer.i18n.tr(label), tint = Color.White, modifier = Modifier.size(24.dp))
                    else com.mediaviewer.i18n.Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Selection mode's count, where the page's Follow / Edit button sits: the
 *  same pill, saying how many are picked. */
@Composable
fun SelectionCountBubble(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?) {
    val shape = RoundedCornerShape(50)
    // (v3: as tall as the Cancel it's level with.)
    val tall = if (com.mediaviewer.util.UiToggles.v3Ui) 38.dp else 30.dp
    val n = PostSelection.selected.size
    val content: @Composable () -> Unit = {
        Box(Modifier.height(tall).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            com.mediaviewer.i18n.Text("$n Selected", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
    if (liquidGlass) LiquidGlassSurface(modifier = Modifier.height(tall), shape = shape, tint = tint, backdrop = backdrop) { content() }
    else Box(Modifier.height(tall).clip(shape).background(Color.White.copy(0.14f))) { content() }
}

/** Selection mode's Cancel, where the page's Back button sits: the same
 *  round button, with an X. */
@Composable
fun SelectionCancelBubble(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, size: androidx.compose.ui.unit.Dp = 38.dp) {
    val tap = rememberHapticTap()
    val base = Modifier.size(size).clip(CircleShape).clickable { tap(); PostSelection.clear() }
    val icon: @Composable () -> Unit = {
        Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Color.White, modifier = Modifier.size(18.dp))
    }
    if (liquidGlass) LiquidGlassSurface(modifier = base, shape = CircleShape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.Center) { icon() }
    else Box(base.background(Color.Black.copy(0.6f)), contentAlignment = Alignment.Center) { icon() }
}
