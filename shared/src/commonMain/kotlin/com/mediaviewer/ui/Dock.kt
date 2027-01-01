package com.mediaviewer.ui

import com.mediaviewer.ui.theme.tween
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.ui.theme.Motion
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import com.mediaviewer.ui.theme.background
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.hasThemeIcon
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mediaviewer.i18n.tr
import com.mediaviewer.ui.compat.platformNavBarSpace
import com.mediaviewer.ui.compat.navBarSpace
import com.mediaviewer.ui.theme.spring

/** The dock's buttons, left to right. */
enum class DockTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    DMS("DMs", Icons.Default.Chat),
    CREATE("Create", Icons.Default.Add),
    INBOX("Inbox", Icons.Default.Email),
    PROFILE("Profile", Icons.Default.Person)
}

/** What the dock shares with the pages above it. */
object Dock {
    val HEIGHT = 52.dp

    /** Bumped by the Home button: the Hub leaves its Settings and Customize
     *  Hub pages for its main one. */
    var homeRequest by mutableStateOf(0)
    /** Home tapped while on it: back to its top. */
    var homeFromTop by mutableStateOf(0)

    /** The tab that was tapped last (see MainViewModel.dockTabHere). */
    var tab by mutableStateOf(DockTab.HOME)

    /** Set by a page that has something to write down before its tab is left
     *  for another (how far it's scrolled). */
    var keepPlace: (() -> Unit)? = null

    /** Lists that a tab opens on again, still where they were. */
    private val lists = HashMap<String, androidx.compose.foundation.lazy.LazyListState>()
    fun listState(key: String) = lists.getOrPut(key) { androidx.compose.foundation.lazy.LazyListState() }

    /** Counts its buttons being tapped, for a popup that a page draws itself
     *  to close on (Edit Profile): it would cover the page being opened. */
    var taps by mutableStateOf(0)

    /** Set by the menu on your profile: the homescreen opens this one of
     *  Settings' pages. */
    internal var settingsRequest by mutableStateOf<SettingsTab?>(null)

    /** The page of your profile's menu that's open: leaving it goes back to
     *  the profile, the way it came. */
    internal var menuPage by mutableStateOf<ProfileMenuItem?>(null)

    /** Your profile while it's being edited: its two buttons take the
     *  dock's place. */
    internal var editing by mutableStateOf<ProfileEdit?>(null)

    /** The message boxes on screen that are where the dock is (see
     *  [DockGivesWay]): it's out of the way as long as there's one. */
    internal val inputs = mutableStateListOf<Any>()

    /** The colors of the pages open inside others (a blog, a review), the
     *  one on top last. See [DockWears]. */
    internal val pageTints = mutableStateListOf<Pair<Any, Color>>()

    /** The app was just opened: on Home, with nothing open yet. */
    internal fun startOver() {
        tab = DockTab.HOME
        homeRequest = 0
        menuPage = null
        settingsRequest = null
        keepPlace = null
        editing = null
    }
}

/** The dock takes this page's color for as long as it's open. */
@Composable
fun DockWears(tint: Color) {
    val page = remember { Any() }
    DisposableEffect(tint) {
        val at = Dock.pageTints.indexOfFirst { it.first === page }
        if (at >= 0) Dock.pageTints[at] = page to tint else Dock.pageTints.add(page to tint)
        onDispose { }
    }
    DisposableEffect(Unit) { onDispose { Dock.pageTints.removeAll { it.first === page } } }
}

/**
 * For a page with a message box at its foot (a chat, a channel, the comments):
 * while it's [here], the page reaches down to the screen's edge and its box is
 * where the dock was, the dock itself gone. [content] gets what makes the page
 * that tall. A page in part of a wide window keeps its box above the dock.
 */
@Composable
fun DockGivesWay(here: Boolean, content: @Composable (Modifier) -> Unit) {
    val takes = here && (LocalDockBelow.current || LocalDockBehind.current) && !rememberLandscape()
    if (takes) DisposableEffect(Unit) {
        val box = Any()
        Dock.inputs.add(box)
        onDispose { Dock.inputs.remove(box) }
    }
    val tall = Modifier.behindDock()
    val below = LocalDockBelow.current && !takes
    val behind = LocalDockBehind.current && !takes
    androidx.compose.runtime.CompositionLocalProvider(LocalDockBelow provides below, LocalDockBehind provides behind) { content(if (takes) tall else Modifier) }
}

/** True for everything laid out above the dock. The dock already covers the
 *  phone's navigation bar, so nothing there leaves room for it again (see
 *  navBarSpace). */
val LocalDockBelow = staticCompositionLocalOf { false }

/** v4: true for the pages, which run on behind the dock's glass. What
 *  leaves room at their bottom leaves the dock's too (see navBarSpace). */
val LocalDockBehind = staticCompositionLocalOf { false }

/** v4: the room a page that runs on behind the dock leaves at its end, so
 *  what's last on it can be scrolled up above the dock. 0 elsewhere. */
@Composable
fun dockRoom(): androidx.compose.ui.unit.Dp =
    if (!LocalDockBehind.current) 0.dp
    else { val density = LocalDensity.current; val room = WindowInsets.navBarSpace; with(density) { room.getBottom(density).toDp() } }

/** [barRoom], with v4's dock's room (see [dockRoom]). */
@Composable
fun listEnd(v2: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp = if (com.mediaviewer.util.UiToggles.v3Ui) dockRoom() else v2

/** A cell of what takes the dock's place (picking posts, a profile being
 *  edited): filled with [tint] in v3, glass on the dock's glass in v4. */
fun Modifier.dockCell(tint: Color): Modifier =
    if (com.mediaviewer.util.UiToggles.v4Ui) this.glassSheen(tint, androidx.compose.ui.graphics.RectangleShape) else this.background(tint)

/** What's in the dock's place (its own buttons while picking posts or
 *  editing a profile): down over the navigation bar's room too, as the dock
 *  is, instead of stopping short of the screen's bottom edge. What's in it
 *  stays in the dock's own height, at its top. */
internal fun Modifier.downToScreenEdge(): Modifier = composed {
    val below = WindowInsets.platformNavBarSpace.getBottom(androidx.compose.ui.platform.LocalDensity.current)
    this.layout { m, c ->
        val p = m.measure(c.copy(minHeight = c.minHeight + below, maxHeight = c.maxHeight + below))
        layout(c.maxWidth, c.maxHeight) { p.place(0, 0) }
    }
}

/** v4's dock is glass over the pages, where that can be drawn. */
val glassDock: Boolean get() = com.mediaviewer.util.UiToggles.v4Ui && LiteGlass.LIVE

/** The edge of the screen the dock is on: always the same edge of the phone,
 *  its bottom when it's held upright, so turned on its side that's the
 *  screen's right or left. A computer's window, a browser's or a tablet's has
 *  it at the left whenever it's wider than it is tall. */
enum class DockEdge { BOTTOM, RIGHT, LEFT }

@Composable
fun rememberDockEdge(): DockEdge {
    val turn = com.mediaviewer.ui.compat.rememberScreenTurn()
    return when {
        !rememberLandscape() -> DockEdge.BOTTOM
        turn == 1 -> DockEdge.RIGHT
        else -> DockEdge.LEFT
    }
}

/** Leaves the dock's room at the bottom. With the keyboard up the dock is
 *  behind it, so that room shrinks as the keyboard rises and a message box
 *  sits right on the keyboard, never a dock's height above it. */
@Composable
fun Modifier.aboveDock(): Modifier {
    when (rememberDockEdge()) {
        DockEdge.RIGHT -> return this.padding(end = dockSideWidth())
        DockEdge.LEFT -> return this.padding(start = dockSideWidth())
        DockEdge.BOTTOM -> {}
    }
    val ime = WindowInsets.ime
    val nav = WindowInsets.platformNavBarSpace
    return this.layout { measurable, constraints ->
        val room = (Dock.HEIGHT.roundToPx() + nav.getBottom(this) - ime.getBottom(this)).coerceIn(0, constraints.maxHeight)
        val height = constraints.maxHeight - room
        val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        layout(placeable.width, constraints.maxHeight) { placeable.place(0, 0) }
    }
}

/** How wide the dock is at the screen's side: its own height, and the room of
 *  a navigation bar that's on that side too. */
@Composable
private fun dockSideWidth(): Dp {
    val density = LocalDensity.current
    val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
    val nav = WindowInsets.platformNavBarSpace
    // (iOS keeps the same room free at both sides, for the camera: that isn't
    // a bar, and it's at the other end.)
    if (com.mediaviewer.platform.currentPlatform == com.mediaviewer.platform.PlatformKind.IOS) return Dock.HEIGHT
    return Dock.HEIGHT + with(density) { maxOf(nav.getLeft(density, dir), nav.getRight(density, dir)).toDp() }
}

/** The opposite of [aboveDock], for the picture of a Timeline post: as tall
 *  as the whole screen, running on behind the dock, so its middle is the
 *  screen's and not the middle of what the dock leaves. */
@Composable
fun Modifier.behindDock(): Modifier {
    if (!LocalDockBelow.current) return this
    val ime = WindowInsets.ime
    val nav = WindowInsets.platformNavBarSpace
    return this.layout { measurable, constraints ->
        // (Exactly what aboveDock took off, so it stays put as the keyboard comes up.)
        val room = (Dock.HEIGHT.roundToPx() + nav.getBottom(this) - ime.getBottom(this)).coerceAtLeast(0)
        val height = constraints.maxHeight + room
        val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        layout(placeable.width, constraints.maxHeight) { placeable.place(0, 0) }
    }
}

/** v3: how tall the Timeline's bars are, the poster's at the top and the text's
 *  (closed) at the bottom. A post's own box runs from the camera to the dock,
 *  behind both, so its middle is the middle of what's between them; a card
 *  that shouldn't be behind them keeps this clear at either end. */
val TIMELINE_BAR = 40.dp

/**
 * v3's dock: always at the bottom, a plain black rectangle from edge to
 * edge under a line in the profile color, its buttons evenly spaced.
 * Icons are white; the open tab's (and one being pressed) is the profile
 * color. Profile is your own profile icon, moving if yours does, outlined
 * in the color where the others would light up.
 */
@Composable
fun BottomDock(
    selected: DockTab?, tint: Color, inboxUnread: Int, dmUnread: Int, selfDid: String, selfAvatarUrl: String?,
    onOpen: (DockTab) -> Unit, modifier: Modifier = Modifier, edge: DockEdge = DockEdge.BOTTOM,
    otherAccounts: List<com.mediaviewer.util.StoredBskyAccount> = emptyList(), switching: Boolean = false,
    onSwitchAccount: (String) -> Unit = {}, onAddAccount: () -> Unit = {},
    /** v4: the pages, which run on behind it, for its glass to bend. */
    backdrop: GlassBackdrop? = null,
    /** Your own color, for what's unread in the Inbox and DMs. */
    selfTint: Color? = null
) {
    val fan = remember { AccountFan() }
    // (The app starts again as that account. If it couldn't, yours is back.)
    LaunchedEffect(switching) { if (!switching) fan.switchingTo = null }
    // The phone turned on its side: the dock stays where it is on the phone,
    // so it's laid out as always and turned with it, and only its icons come
    // round to stand upright.
    val turned = edge.degrees
    val upright = remember { Animatable(-turned) }
    val was = remember { floatArrayOf(turned) }
    LaunchedEffect(turned) {
        if (was[0] == turned) return@LaunchedEffect
        // (From how they stood on the phone a moment ago.)
        val by = turned - was[0]
        was[0] = turned
        upright.snapTo(-turned + by)
        upright.animateTo(-turned, spring())
    }
    // (Follows the page or post that's open, which may be swiped through fast.)
    // (Handed on without being read: only what's in the color is drawn again
    // as it changes, not the whole dock.)
    val accentNow = animateColorAsState(v3Fill(tint), tween(Motion.STANDARD), label = "dockTint")
    val accent by accentNow
    // (v4: glass, a wash of the color over the bars' shade, both the theme's.)
    val bar by animateColorAsState(if (com.mediaviewer.util.UiToggles.v4Ui) v3Fill(tint).copy(alpha = 0.16f).compositeOver(v3Bar(tint).copy(alpha = 0.55f)) else v3Bar(tint), tween(Motion.STANDARD), label = "dockBar")
    val barRoom = if (edge == DockEdge.BOTTOM) Modifier.windowInsetsPadding(WindowInsets.platformNavBarSpace)
        else Modifier.padding(bottom = dockSideWidth() - Dock.HEIGHT)
    val glass = backdrop != null && com.mediaviewer.util.UiToggles.v4Ui && edge == DockEdge.BOTTOM
    Box(modifier.then(if (edge == DockEdge.BOTTOM) Modifier else Modifier.turnedOnItsSide(turned)).fillMaxWidth().then(if (glass) Modifier else Modifier.background(bar))) {
    // (v4: glass, under the icons, down over the navigation bar's room too.)
    if (glass) Box(Modifier.matchParentSize().liquidGlass(backdrop!!, accent, edges = GlassEdges.TOP))
    Box(Modifier.fillMaxWidth().then(barRoom)) {
        // (Picking posts, it's what to do with them.)
        Crossfade(
            // (Its fade is drawn on a layer that ends where it does: so it reaches
            // down to the screen's edge itself, or the edit's and picking's
            // cells were cut short while they faded in, then popped to full.)
            Dock.editing ?: PostSelection.takeIf { it.active }, Modifier.fillMaxWidth().height(Dock.HEIGHT)
                .then(if (edge == DockEdge.BOTTOM) Modifier.downToScreenEdge() else Modifier)
                .drawBehind { drawRect(accent, size = Size(size.width, 1.dp.toPx())) },
            animationSpec = motion(), label = "dockEdit"
        ) { edit ->
        if (edit is ProfileEdit) ProfileEditDock(edit, accent)
        else if (edit != null) SelectionDock(accent) { upright.value }
        else Row(Modifier.fillMaxWidth().height(Dock.HEIGHT)) {
            DockTab.entries.forEach { tab ->
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        // (The first-time tips point at it on the Hub.)
                        .tipAnchor(if (tab == DockTab.CREATE) "hub.post" else null)
                        .semantics { this.selected = tab == selected }
                        .clickable(interactionSource = interaction, indication = null, role = Role.Tab) { onOpen(tab) }
                        .then(if (tab == DockTab.PROFILE) Modifier.accountFan(fan, otherAccounts, onAddAccount) { onSwitchAccount(it.did) } else Modifier),
                    contentAlignment = Alignment.Center
                ) {
                    val lit = pressed || tab == selected
                    val fanned = tab == DockTab.PROFILE && (fan.open || fan.switchingTo != null)
                    val press by animateFloatAsState(if (fanned) 1.3f else if (pressed) 0.86f else 1f, if (fanned) Motion.burst() else spring(), label = "dockPress")
                    if (tab == DockTab.PROFILE) AccountFanIcons(fan, otherAccounts, { accent }) { upright.value }
                    Box(Modifier.graphicsLayer { rotationZ = upright.value }, contentAlignment = Alignment.Center) {
                    Box(Modifier.graphicsLayer { scaleX = press; scaleY = press }) {
                    if (tab == DockTab.PROFILE) Crossfade(fan.switchingTo, animationSpec = motion(), label = "dockAccount") { to ->
                        DockProfileIcon(to?.did ?: selfDid, if (to != null) to.avatarUrl else selfAvatarUrl, if (lit || fanned) accentNow else null)
                    }
                    else DockIcon(tab, if (lit) accentNow else null)
                    }
                    val unread = when (tab) { DockTab.INBOX -> inboxUnread; DockTab.DMS -> dmUnread; else -> 0 }
                    if (tab == DockTab.INBOX || tab == DockTab.DMS) HubCountBadge(unread, tint, Modifier.offset(x = 13.dp, y = (-10).dp), color = selfTint?.let { v3Fill(it) })
                    }
                }
            }
        }
        }
    }
    }
}

/** How the dock lies on this edge, next to how it does at the bottom. */
private val DockEdge.degrees: Float get() = when (this) { DockEdge.BOTTOM -> 0f; DockEdge.RIGHT -> -90f; DockEdge.LEFT -> 90f }

/** Laid out as wide as the screen is tall, then turned, bottom edge out. */
private fun Modifier.turnedOnItsSide(degrees: Float) = layout { measurable, constraints ->
    val p = measurable.measure(androidx.compose.ui.unit.Constraints(minWidth = constraints.maxHeight, maxWidth = constraints.maxHeight, maxHeight = constraints.maxWidth))
    layout(p.height, p.width) {
        p.placeWithLayer((p.height - p.width) / 2, (p.width - p.height) / 2) { rotationZ = degrees }
    }
}

/** Its icon, in the color if it's [lit]. (A theme's own picture is in its own
 *  colors: the open tab's has the color behind it.) */
@Composable
private fun DockIcon(tab: DockTab, lit: State<Color>?) =
    Icon(tab.icon, contentDescription = tr(tab.label), tint = lit?.value ?: Color.White,
        modifier = (if (lit != null && hasThemeIcon(tab.icon)) Modifier.background(lit.value, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp) else Modifier).size(26.dp))

/** Your profile icon in the dock: its own shape, and playing if it's one of
 *  Stellar's moving ones. [ring] outlines it (the open tab, or pressed). */
@Composable
private fun DockProfileIcon(did: String, avatarUrl: String?, ringNow: State<Color>?) {
    val ring = ringNow?.value
    val shape = profileIconShape(did)
    val label = tr(DockTab.PROFILE.label)
    val base = Modifier.size(28.dp).semantics { contentDescription = label }
    if (did.isBlank() || avatarUrl == null) {
        Icon(DockTab.PROFILE.icon, contentDescription = null, tint = ring ?: Color.White, modifier = base)
        return
    }
    // (The picture stays the same size whether or not it's outlined.)
    Box(base.then(if (ring != null) Modifier.border(2.dp, ring, shape) else Modifier).padding(3.dp)) {
        // (The small moving one, like beside a post. It was a video player of
        // its own: on every page, for as long as the app was open.)
        IconPicture(did, avatarUrl, Modifier.fillMaxSize().clip(shape))
    }
}
