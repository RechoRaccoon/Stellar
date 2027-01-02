package com.mediaviewer.ui

import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.mediaviewer.ui.theme.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.DimGray
import com.mediaviewer.util.UiToggles
import com.mediaviewer.util.rememberHapticTap

/*
 * Landscape's side list (profiles, Explore): like a video site's, a column
 * down the left of the page — a Back button at the top, then the page's
 * main tabs and its filters as an even list of buttons, the two parts
 * split by a line in the page's color. The tab and filter rows portrait
 * shows draw themselves as these buttons while [LocalSideList] is true, so
 * the very same tabs work both ways.
 */

/** True while drawing inside a landscape side list. */
val LocalSideList = compositionLocalOf { false }

/**
 * How wide the side list is — the same on every split page, set by
 * dragging the handle on its edge (see [SideListEdge]); never more than
 * about half the window.
 */
@Composable
fun rememberSideListWidth(): Dp {
    val screen = com.mediaviewer.ui.compat.rememberScreenSizeDp()
    val max = minOf(com.mediaviewer.util.UiToggles.SIDE_LIST_MAX_DP, (screen.width * 0.45f).toInt())
        .coerceAtLeast(com.mediaviewer.util.UiToggles.SIDE_LIST_MIN_DP)
    return com.mediaviewer.util.UiToggles.sideListWidthDp.coerceIn(com.mediaviewer.util.UiToggles.SIDE_LIST_MIN_DP, max).dp
}

/**
 * v3: a profile's own side of a page split in two (its banner, icon, name, bio
 * and links): drawn at the size that makes it look as it does on a phone held
 * upright, which is what it's laid out for, however narrow the side is. It
 * stops shrinking where its words would be too small to read, and only grows
 * past its usual size on screens as tall as a tablet's.
 */
@Composable
fun ProfileSideScale(content: @Composable () -> Unit) {
    val screen = com.mediaviewer.ui.compat.rememberScreenSizeDp()
    val scale = minOf(rememberSideListWidth() / UPRIGHT_PHONE, landscapeUiBaseScale(screen.height, screen.width)).coerceAtLeast(0.66f)
    val density = androidx.compose.ui.platform.LocalDensity.current
    CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density * scale, density.fontScale), content = content
    )
}
private val UPRIGHT_PHONE = 400.dp

/** A side list's usual content width: what the landscape comments column
 *  shrinks to fit when it's narrower (see shrinkToFit). The side lists
 *  themselves no longer scale with their width (see sideListScaled). */
val SIDE_LIST_LAYOUT_WIDTH: Dp = 280.dp

/**
 * The side list's edge: a small upright pill, centred, to grab and drag
 * sideways — every split page's side list follows. While it's held, a line
 * in the page's [tint] runs the whole height of the edge (like resizing
 * split windows). Takes no room in its row: place it right after the side
 * list. A double click puts it back to its usual width.
 */
@Composable
fun SideListEdge(tint: Color, modifier: Modifier = Modifier) =
    ResizeEdge(tint, rememberSideListWidth(), com.mediaviewer.util.UiToggles.SIDE_LIST_DEFAULT_DP, com.mediaviewer.util.UiToggles::updateSideListWidth, modifier)

/** The same handle on the right edge of the Timeline sub-tab's posts in
 *  landscape: it sizes them, and the empty room beside them. */
@Composable
fun TimelineEdge(tint: Color, modifier: Modifier = Modifier) =
    ResizeEdge(tint, com.mediaviewer.util.UiToggles.timelineWidthDp.dp, com.mediaviewer.util.UiToggles.TIMELINE_DEFAULT_DP, com.mediaviewer.util.UiToggles::updateTimelineWidth, modifier)

/**
 * v4, held sideways: [content] as a column of the Timeline's width (600, as
 * Twitter's, unless dragged otherwise) in the middle of the room there is,
 * between the screen's edge and the dock. At each side is a handle, seen
 * only while a mouse is over that handle or a finger is on it; dragging
 * either one widens or narrows it at both sides at once. A double tap on
 * one puts it back.
 */
@Composable
fun CenteredTimeline(tint: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val room = maxWidth
        val width = com.mediaviewer.util.UiToggles.timelineWidthDp.dp.coerceAtMost(room)
        val density = androidx.compose.ui.platform.LocalDensity.current
        val latest by androidx.compose.runtime.rememberUpdatedState(width)
        Box(Modifier.width(width).fillMaxHeight()) {
            content()
            @Composable
            fun Handle(side: Float) {
                val grab = 28.dp
                // (Seen only while it's pointed at or held: watched, never taken.)
                var over by remember { mutableStateOf(false) }
                var held by remember { mutableStateOf(false) }
                val shown by androidx.compose.animation.core.animateFloatAsState(if (over || held) 1f else 0f, com.mediaviewer.ui.theme.motion(), label = "timelineHandle")
                Box(
                    Modifier.align(if (side < 0) Alignment.CenterStart else Alignment.CenterEnd)
                        .offset(x = grab / 2 * side).fillMaxHeight().width(grab)
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                    when (e.type) {
                                        androidx.compose.ui.input.pointer.PointerEventType.Enter -> over = true
                                        androidx.compose.ui.input.pointer.PointerEventType.Exit -> over = false
                                        else -> Unit
                                    }
                                    held = e.changes.any { it.pressed }
                                }
                            }
                        }
                        .pointerInput(side) {
                            var dragDp = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { dragging = true; dragDp = latest.value },
                                onDragEnd = { dragging = false; com.mediaviewer.util.UiToggles.updateTimelineWidth(latest.value.toInt(), true) },
                                onDragCancel = { dragging = false; com.mediaviewer.util.UiToggles.updateTimelineWidth(latest.value.toInt(), true) }
                            ) { change, dx ->
                                change.consume()
                                // (Both sides move: a handle pulled out by 10 makes it 20 wider.)
                                dragDp += 2 * side * dx / density.density
                                com.mediaviewer.util.UiToggles.updateTimelineWidth(dragDp.toInt().coerceAtMost(room.value.toInt()), false)
                            }
                        }
                        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { com.mediaviewer.util.UiToggles.updateTimelineWidth(com.mediaviewer.util.UiToggles.TIMELINE_DEFAULT_DP, true) }) }
                        .graphicsLayer { alpha = shown },
                    contentAlignment = Alignment.Center
                ) {
                    // (Over the edge, half on the column and half beside it.)
                    Box(Modifier.width(4.dp).height(56.dp).background(v3Fill(tint), RoundedCornerShape(2.dp)))
                }
            }
            Handle(-1f)
            Handle(1f)
        }
    }
}

@Composable
private fun ResizeEdge(tint: Color, width: Dp, defaultDp: Int, update: (Int, Boolean) -> Unit, modifier: Modifier) {
    var dragging by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val latestWidth by androidx.compose.runtime.rememberUpdatedState(width)
    val grab = 24.dp
    val line = shade(tint, Color.White, 0.3f)
    androidx.compose.ui.layout.Layout(
        content = {
            Box(
                Modifier.fillMaxHeight().width(grab)
                    .pointerInput(Unit) {
                        var dragDp = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { dragging = true; dragDp = latestWidth.value },
                            onDragEnd = { dragging = false; update(latestWidth.value.toInt(), true) },
                            onDragCancel = { dragging = false; update(latestWidth.value.toInt(), true) }
                        ) { change, dx ->
                            change.consume()
                            dragDp += dx / density.density
                            update(dragDp.toInt(), false)
                        }
                    }
                    // A double click (or double tap) puts it back to its usual width.
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = {
                            update(defaultDp, true)
                        })
                    },
                contentAlignment = Alignment.Center
            ) {
                if (dragging) Box(Modifier.fillMaxHeight().width(2.dp).background(line))
                Box(
                    Modifier.width(if (dragging) 7.dp else 5.dp).height(44.dp).clip(RoundedCornerShape(50))
                        .background(if (dragging) line else line.copy(alpha = 0.75f))
                )
            }
        },
        modifier = modifier.fillMaxHeight().zIndex(2f)
    ) { measurables, constraints ->
        val g = grab.roundToPx()
        val p = measurables.first().measure(androidx.compose.ui.unit.Constraints.fixed(g, constraints.maxHeight))
        layout(0, constraints.maxHeight) { p.place(-g / 2, 0) }
    }
}

/** Room beside a side list's buttons: v3's reach its edges. */
private fun sideGap(v2: Dp): Dp = if (UiToggles.v3Ui) 0.dp else v2

/** Between a side list's buttons. */
internal fun sideListGap(): Dp = if (UiToggles.v3Ui) LIST_ROW_GAP else 6.dp

/** One button in a side list: full width, its text at the left. */
@Composable
fun SideListButton(
    label: String, selected: Boolean, liquidGlass: Boolean, tint: Color,
    modifier: Modifier = Modifier,
    iconUrl: String? = null, icon: ImageVector? = null,
    /** Filters are a little smaller than the main tabs. */
    small: Boolean = false,
    /** A supporter-only button shown to someone who isn't one. */
    locked: Boolean = false,
    /** Drawn at the button's right end, its full height (choices of its own). */
    trailing: (@Composable () -> Unit)? = null,
    /** As wide as its text instead of the whole list (Back beside a title). */
    fitWidth: Boolean = false,
    onClick: () -> Unit
) {
    val tap = rememberHapticTap()
    // The Launchpad buttons' corners and rim (see SettingsGridButtonBody and
    // LiquidGlassSurface), so the side lists look like the Hub's.
    // (v3: rows from edge to edge, square.)
    val shape = if (UiToggles.v3Ui) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(12.dp)
    val ownRim = liquidGlass && !gradientGlassHere()
    val rimIntensity = LocalGlassRimIntensity.current
    val rimVibrantSecondary = LocalGlassRimVibrantSecondary.current
    // (The same size as the portrait buttons — the Launchpad's, Timeline /
    // Explore's — so a page reads the same either way round.)
    Row(
        modifier.then(if (fitWidth) Modifier else Modifier.fillMaxWidth()).heightIn(min = if (small) 36.dp else 40.dp)
            .then(if (trailing != null) Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min) else Modifier)
            .then(
                if (liquidGlass) Modifier.glassPanel(true, tint = if (selected) tint else tint.copy(alpha = 0.4f), shape = shape, rim = !ownRim)
                    .then(if (ownRim) Modifier.border(
                        1.2.dp, glassRimBrush(tint, rimIntensity, rimVibrantSecondary, edgeAlpha = 0.95f, midAlpha = 0.55f), shape
                    ) else Modifier)
                else Modifier.clip(shape).background(if (selected) Color.White.copy(0.15f) else Color.White.copy(0.06f))
            )
            .then(if (trailing != null) Modifier.clip(shape) else Modifier)
            .clickable { tap(); onClick() }
            .padding(start = 11.dp, end = if (trailing != null) 0.dp else 11.dp, top = if (trailing != null) 0.dp else 4.dp, bottom = if (trailing != null) 0.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (iconUrl != null) {
            AsyncImage(
                model = iconUrl, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(if (small) 18.dp else 20.dp).clip(CircleShape)
            )
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(if (small) 17.dp else 19.dp))
        }
        Text(
            label, color = if (selected || locked) Color.White else DimGray,
            fontSize = if (small) 13.sp else 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = (if (fitWidth) Modifier else Modifier.weight(1f)).supporterShine(locked)
        )
        if (trailing != null) trailing()
    }
}

/** The line between a side list's main tabs and its filters. */
@Composable
fun SideListDivider(tint: Color) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp).clip(RoundedCornerShape(1.dp))
            .background(shade(tint, Color.White, 0.2f, 0.75f))
    )
}

/**
 * The side list itself: [rememberSideListWidth] wide, the page's full height,
 * scrolling if it runs long, its buttons at the size pinched for them
 * ([sideListScaled]). [footer] sits at the bottom.
 */
@Composable
fun LandscapeSideList(
    tint: Color, liquidGlass: Boolean,
    backLabel: String, onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** The page's name: in the Back button's row, Back only as wide as its text. */
    title: String? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    /** False: no Back button (your own profile, left by the dock), only room
     *  for what's fixed there instead (its Edit). */
    back: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier.width(rememberSideListWidth()).fillMaxHeight().sideListScaled()
            // (6dp at the sides: the Hub's side list's edge, where its Launchpad
            // and feeds start, so the lists line up from page to page.)
            .padding(start = sideGap(6.dp), end = sideGap(6.dp), top = rememberTopCutoutClearance(), bottom = 12.dp)
    ) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(sideListGap())) {
            if (title != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SideListButton(backLabel, selected = false, liquidGlass = liquidGlass, tint = tint, icon = Icons.AutoMirrored.Filled.ArrowBack, fitWidth = true, onClick = onBack)
                Text(
                    title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
            } else if (!back) Spacer(Modifier.height(BACK_BUBBLE_SIZE))
            else SideListButton(backLabel, selected = false, liquidGlass = liquidGlass, tint = tint, icon = Icons.AutoMirrored.Filled.ArrowBack, onClick = onBack)
            Spacer(Modifier.height(4.dp))
            CompositionLocalProvider(LocalSideList provides true) { content() }
        }
        if (footer != null) {
            Spacer(Modifier.height(8.dp))
            footer()
        }
    }
}

/** Whether this profile tab lays out cards (Blogs, Reviews, Music History,
 *  Collections…) rather than posts: those have a Grid Size of their own. */
fun com.mediaviewer.viewmodel.MainViewModel.ProfileTab.usesCardGrid(): Boolean = this !in setOf(
    com.mediaviewer.viewmodel.MainViewModel.ProfileTab.POSTS,
    com.mediaviewer.viewmodel.MainViewModel.ProfileTab.REPOSTS,
    com.mediaviewer.viewmodel.MainViewModel.ProfileTab.LIKES
)

/**
 * Landscape: how many across the grids are (1 to 10). There are two sizes,
 * each saved on its own: posts (Posts, Reposts, Likes, feeds, Explore —
 * 5 at first) and, with [cards], the bigger cards (Blogs, Reviews, Music
 * History, Collections — 3 at first). Search's tabs follow the same two.
 */
@Composable
fun GridSizeSlider(tint: Color, cards: Boolean = false) {
    // While it's dragged, only the slider moves; the grid takes the new size
    // when it's let go (re-laying every tile out at each step on the way
    // was too much — on the web it ran out of memory and crashed).
    var dragged by remember(cards) { mutableStateOf<Int?>(null) }
    val saved = if (cards) com.mediaviewer.util.UiToggles.landscapeListColumns else com.mediaviewer.util.UiToggles.landscapeColumns
    fun save(n: Int) = if (cards) com.mediaviewer.util.UiToggles.updateLandscapeListColumns(n) else com.mediaviewer.util.UiToggles.updateLandscapeColumns(n)
    val columns = dragged ?: saved
    val v4 = com.mediaviewer.util.UiToggles.v4Ui
    val accent = if (v4) v3Fill(tint) else shade(tint, Color.White, 0.35f)
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Grid Size", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("$columns", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        // (Drawn here rather than Material's Slider so its track and thumb
        // follow Squared-Off Corners.)
        val min = com.mediaviewer.util.UiToggles.LANDSCAPE_MIN_COLUMNS
        val max = com.mediaviewer.util.UiToggles.LANDSCAPE_MAX_COLUMNS
        val square = com.mediaviewer.util.UiToggles.squareCorners
        val trackShape = if (v4) RoundedCornerShape(12.dp) else if (square) androidx.compose.ui.graphics.RectangleShape else androidx.compose.foundation.shape.RoundedCornerShape(50)
        val thumbShape = if (v4) RoundedCornerShape(12.dp) else if (square) androidx.compose.ui.graphics.RectangleShape else androidx.compose.foundation.shape.RoundedCornerShape(50)
        var widthPx by remember { mutableStateOf(1) }
        fun at(x: Float): Int {
            val f = (x / widthPx.coerceAtLeast(1)).coerceIn(0f, 1f)
            return kotlin.math.round(min + f * (max - min)).toInt().coerceIn(min, max)
        }
        fun commit() {
            dragged?.let { save(it) }
            dragged = null
        }
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.fillMaxWidth().height(28.dp)
                .onSizeChanged { widthPx = it.width }
                .pointerInput(cards) { detectTapGestures { save(at(it.x)) } }
                .pointerInput(cards) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = at(it.x) },
                        onDragEnd = { commit() },
                        onDragCancel = { commit() }
                    ) { change, _ -> change.consume(); dragged = at(change.position.x) }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val fraction = ((columns - min).toFloat() / (max - min).coerceAtLeast(1)).coerceIn(0f, 1f)
            val thumbW = 6.dp
            Box(Modifier.fillMaxWidth().height(10.dp).clip(trackShape).background(Color.White.copy(alpha = 0.15f)))
            Box(Modifier.fillMaxWidth(fraction).height(10.dp).clip(trackShape).background(accent))
            Box(
                Modifier.padding(start = ((maxWidth - thumbW) * fraction).coerceAtLeast(0.dp))
                    .size(width = thumbW, height = 24.dp).clip(thumbShape).background(Color.White)
            )
        }
    }
}

/** v4, sideways: [GridSizeSlider] on a card of glass at the bottom left. */
@Composable
fun GridSizeCard(tint: Color, modifier: Modifier = Modifier, cards: Boolean = false) {
    Box(
        modifier.padding(12.dp).width(220.dp).glassPanel(true, tint = tint.copy(alpha = 0.4f), shape = RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) { GridSizeSlider(tint, cards) }
}

/**
 * Landscape Hub: how big its rows are drawn ([UiToggles.hubScale]). The Hub
 * isn't a grid of set columns, so this one is smooth and has no number:
 * the rows grow and shrink as it's dragged, and the size is saved when
 * it's let go.
 */
@Composable
fun HubSizeSlider(tint: Color) {
    val accent = shade(tint, Color.White, 0.35f)
    val min = com.mediaviewer.util.UiToggles.HUB_MIN_SCALE
    val max = com.mediaviewer.util.UiToggles.HUB_MAX_SCALE
    val square = com.mediaviewer.util.UiToggles.squareCorners
    val shape = if (square) androidx.compose.ui.graphics.RectangleShape else androidx.compose.foundation.shape.RoundedCornerShape(50)
    var widthPx by remember { mutableStateOf(1) }
    // (Near the usual size it snaps onto it, so it's easy to go back to.)
    fun at(x: Float): Float {
        val v = min + (x / widthPx.coerceAtLeast(1)).coerceIn(0f, 1f) * (max - min)
        return if (kotlin.math.abs(v - 1f) <= (max - min) * 0.05f) 1f else v
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Text("Hub Size", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.fillMaxWidth().height(28.dp)
                .onSizeChanged { widthPx = it.width }
                .pointerInput(Unit) { detectTapGestures { com.mediaviewer.util.UiToggles.updateHubScale(at(it.x), save = true) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { com.mediaviewer.util.UiToggles.updateHubScale(at(it.x), save = false) },
                        onDragEnd = { com.mediaviewer.util.UiToggles.updateHubScale(com.mediaviewer.util.UiToggles.hubScale, save = true) },
                        onDragCancel = { com.mediaviewer.util.UiToggles.updateHubScale(com.mediaviewer.util.UiToggles.hubScale, save = true) }
                    ) { change, _ -> change.consume(); com.mediaviewer.util.UiToggles.updateHubScale(at(change.position.x), save = false) }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val fraction = ((com.mediaviewer.util.UiToggles.hubScale - min) / (max - min)).coerceIn(0f, 1f)
            val thumbW = 6.dp
            Box(Modifier.fillMaxWidth().height(10.dp).clip(shape).background(Color.White.copy(alpha = 0.15f)))
            Box(Modifier.fillMaxWidth(fraction).height(10.dp).clip(shape).background(accent))
            // Where the usual size is.
            val home = ((1f - min) / (max - min)).coerceIn(0f, 1f)
            Box(
                Modifier.padding(start = ((maxWidth - 2.dp) * home).coerceAtLeast(0.dp))
                    .size(width = 2.dp, height = 16.dp).background(Color.White.copy(alpha = 0.45f))
            )
            Box(
                Modifier.padding(start = ((maxWidth - thumbW) * fraction).coerceAtLeast(0.dp))
                    .size(width = thumbW, height = 24.dp).clip(shape).background(Color.White)
            )
        }
    }
}

/**
 * Landscape, on a profile's Home tab: how big its rows are drawn
 * ([UiToggles.homeScale]). Works just like the Hub Size slider — smooth,
 * saved when let go, snapping onto the usual size near it — with its own
 * saved size.
 */
@Composable
fun HomeSizeSlider(tint: Color) {
    val accent = shade(tint, Color.White, 0.35f)
    val min = com.mediaviewer.util.UiToggles.HOME_MIN_SCALE
    val max = com.mediaviewer.util.UiToggles.HOME_MAX_SCALE
    val square = com.mediaviewer.util.UiToggles.squareCorners
    val shape = if (square) androidx.compose.ui.graphics.RectangleShape else androidx.compose.foundation.shape.RoundedCornerShape(50)
    var widthPx by remember { mutableStateOf(1) }
    // (Near the usual size it snaps onto it, so it's easy to go back to.)
    fun at(x: Float): Float {
        val v = min + (x / widthPx.coerceAtLeast(1)).coerceIn(0f, 1f) * (max - min)
        return if (kotlin.math.abs(v - 1f) <= (max - min) * 0.05f) 1f else v
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Text("Home Size", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.fillMaxWidth().height(28.dp)
                .onSizeChanged { widthPx = it.width }
                .pointerInput(Unit) { detectTapGestures { com.mediaviewer.util.UiToggles.updateHomeScale(at(it.x), save = true) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { com.mediaviewer.util.UiToggles.updateHomeScale(at(it.x), save = false) },
                        onDragEnd = { com.mediaviewer.util.UiToggles.updateHomeScale(com.mediaviewer.util.UiToggles.homeScale, save = true) },
                        onDragCancel = { com.mediaviewer.util.UiToggles.updateHomeScale(com.mediaviewer.util.UiToggles.homeScale, save = true) }
                    ) { change, _ -> change.consume(); com.mediaviewer.util.UiToggles.updateHomeScale(at(change.position.x), save = false) }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val fraction = ((com.mediaviewer.util.UiToggles.homeScale - min) / (max - min)).coerceIn(0f, 1f)
            val thumbW = 6.dp
            Box(Modifier.fillMaxWidth().height(10.dp).clip(shape).background(Color.White.copy(alpha = 0.15f)))
            Box(Modifier.fillMaxWidth(fraction).height(10.dp).clip(shape).background(accent))
            // Where the usual size is.
            val home = ((1f - min) / (max - min)).coerceIn(0f, 1f)
            Box(
                Modifier.padding(start = ((maxWidth - 2.dp) * home).coerceAtLeast(0.dp))
                    .size(width = 2.dp, height = 16.dp).background(Color.White.copy(alpha = 0.45f))
            )
            Box(
                Modifier.padding(start = ((maxWidth - thumbW) * fraction).coerceAtLeast(0.dp))
                    .size(width = thumbW, height = 24.dp).clip(shape).background(Color.White)
            )
        }
    }
}

/**
 * A side list's rows that can be put in a new order: press and hold one,
 * drag it up or down (the others make way, with a haptic tick each time it
 * takes a new place) and let go. [onMove] gets where it was and where it
 * went, as indexes of [items]. Rows keep their own taps.
 *
 * [onHeld] hears which row is held (null when let go), [onPointer] where
 * the finger is (root coordinates) while it is, and [onDropOutside] gets a
 * last say when it's let go: true means it was dropped on something else
 * (a Remove bubble, say), so it isn't moved.
 */
@Composable
fun <T> ReorderableSideColumn(
    items: List<T>,
    key: (T) -> Any,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 5.dp,
    onHeld: (T?) -> Unit = {},
    onPointer: (androidx.compose.ui.geometry.Offset) -> Unit = {},
    onDropOutside: (T) -> Boolean = { false },
    /** Whether the held row may trade places with this neighbour (feeds
     *  stay within the pinned or the unpinned ones). */
    canPass: (held: T, other: T) -> Boolean = { _, _ -> true },
    row: @Composable (T) -> Unit
) {
    // Its own copy of the order, so the rows move as the held one passes
    // them and a drop doesn't jump while the saved order catches up.
    var order by remember(items) { mutableStateOf(items) }
    val latestOrder by androidx.compose.runtime.rememberUpdatedState(order)
    var held by remember { mutableStateOf<Any?>(null) }
    var heldFrom by remember { mutableStateOf(-1) }
    var offsetY by remember { mutableStateOf(0f) }
    val heights = remember { HashMap<Any, Int>() }
    val coords = remember { HashMap<Any, androidx.compose.ui.layout.LayoutCoordinates>() }
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gapPx = with(density) { spacing.toPx() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
        order.forEach { item ->
            val k = key(item)
            androidx.compose.runtime.key(k) {
                val isHeld = held == k
                val lift by androidx.compose.animation.core.animateFloatAsState(if (isHeld) 1f else 0f, com.mediaviewer.ui.theme.motion(androidx.compose.animation.core.Spring.StiffnessMedium), label = "rowLift")
                Box(
                    Modifier.fillMaxWidth()
                        .onSizeChanged { heights[k] = it.height }
                        .zIndex(if (isHeld) 2f else 0f)
                        // (The held row follows the finger, lifted a little.)
                        .graphicsLayer {
                            translationY = if (isHeld) offsetY else 0f
                            val sc = 1f + 0.03f * lift
                            scaleX = sc; scaleY = sc
                            shadowElevation = 12f * lift
                            shape = RoundedCornerShape(10.dp)
                        }
                        .onGloballyPositioned { coords[k] = it }
                        // (Restarted when the list itself changes — a feed pinned,
                        // say — so the gesture works on the new order.)
                        .pointerInput(k, items) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    held = k; offsetY = 0f
                                    heldFrom = latestOrder.indexOfFirst { key(it) == k }
                                    onHeld(item)
                                    view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.LONG_PRESS)
                                },
                                onDragEnd = {
                                    val to = latestOrder.indexOfFirst { key(it) == k }
                                    val from = heldFrom
                                    held = null; offsetY = 0f; heldFrom = -1
                                    view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.VIRTUAL_KEY)
                                    val handled = onDropOutside(item)
                                    onHeld(null)
                                    if (handled) order = items
                                    else if (from >= 0 && to >= 0 && from != to) {
                                        val original = items.indexOfFirst { key(it) == k }
                                        val target = to.coerceIn(0, items.lastIndex)
                                        if (original >= 0) onMove(original, target)
                                    }
                                },
                                onDragCancel = { order = items; held = null; offsetY = 0f; heldFrom = -1; onHeld(null) }
                            ) { change, amount ->
                                change.consume()
                                offsetY += amount.y
                                coords[k]?.takeIf { it.isAttached }?.let { onPointer(it.localToRoot(change.position)) }
                                // Past half of a neighbour: swap with it, keeping the
                                // row under the finger.
                                val list = latestOrder
                                val i = list.indexOfFirst { key(it) == k }
                                if (i < 0) return@detectDragGesturesAfterLongPress
                                val below = list.getOrNull(i + 1)
                                val above = list.getOrNull(i - 1)
                                if (below != null && canPass(item, below) && offsetY > (heights[key(below)] ?: 0) / 2f + gapPx) {
                                    order = list.toMutableList().apply { add(i + 1, removeAt(i)) }
                                    offsetY -= (heights[key(below)] ?: 0) + gapPx
                                    view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CLOCK_TICK)
                                } else if (above != null && canPass(item, above) && offsetY < -((heights[key(above)] ?: 0) / 2f + gapPx)) {
                                    order = list.toMutableList().apply { add(i - 1, removeAt(i)) }
                                    offsetY += (heights[key(above)] ?: 0) + gapPx
                                    view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CLOCK_TICK)
                                }
                            }
                        }
                ) { row(item) }
            }
        }
    }
}
