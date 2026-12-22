package com.mediaviewer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mediaviewer.i18n.tr
import com.mediaviewer.ui.compat.platformNavBarSpace

/** The dock's buttons, left to right. */
enum class DockTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    EXPLORE("Explore", Icons.Default.GridView),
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

    /** Set by the Hub while it's composed: opens Explore the way the Hub's
     *  own button does, on the feed picked in its Feeds row. */
    var hubExplore: (() -> Unit)? = null
}

/** True for everything laid out above the dock. The dock already covers the
 *  phone's navigation bar, so nothing there leaves room for it again (see
 *  navBarSpace). */
val LocalDockBelow = staticCompositionLocalOf { false }

/** Leaves the dock's room at the bottom. With the keyboard up the dock is
 *  behind it, so that room shrinks as the keyboard rises and a message box
 *  sits right on the keyboard, never a dock's height above it. */
@Composable
fun Modifier.aboveDock(): Modifier {
    val ime = WindowInsets.ime
    val nav = WindowInsets.platformNavBarSpace
    return this.layout { measurable, constraints ->
        val room = (Dock.HEIGHT.roundToPx() + nav.getBottom(this) - ime.getBottom(this)).coerceIn(0, constraints.maxHeight)
        val height = constraints.maxHeight - room
        val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        layout(placeable.width, constraints.maxHeight) { placeable.place(0, 0) }
    }
}

/**
 * v3's dock: always at the bottom, a plain black rectangle from edge to
 * edge, its five icons evenly spaced. Icons are white; the open tab's (and
 * one being pressed) is the profile color.
 */
@Composable
fun BottomDock(selected: DockTab?, tint: Color, inboxUnread: Int, onOpen: (DockTab) -> Unit, modifier: Modifier = Modifier) {
    // (A very dark profile color wouldn't show on the dock's black.)
    val accent = remember(tint) { if (tint.luminance() < 0.12f) lerp(tint, Color.White, 0.4f) else tint }
    Box(modifier.fillMaxWidth().background(Color.Black).windowInsetsPadding(WindowInsets.platformNavBarSpace)) {
        Row(Modifier.fillMaxWidth().height(Dock.HEIGHT)) {
            DockTab.entries.forEach { tab ->
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        // (The first-time tips point at these two on the Hub.)
                        .tipAnchor(when (tab) { DockTab.EXPLORE -> "hub.explore"; DockTab.CREATE -> "hub.post"; else -> null })
                        .selectable(tab == selected, interactionSource = interaction, indication = null, role = Role.Tab) { onOpen(tab) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        tab.icon, contentDescription = tr(tab.label),
                        tint = if (pressed || tab == selected) accent else Color.White, modifier = Modifier.size(26.dp)
                    )
                    if (tab == DockTab.INBOX) HubCountBadge(inboxUnread, tint, Modifier.offset(x = 13.dp, y = (-10).dp))
                }
            }
        }
    }
}
