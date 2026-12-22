package com.mediaviewer.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.constrainHeight
import com.mediaviewer.ui.compat.navBarSpace
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.ui.theme.tween
import com.mediaviewer.util.UiToggles
import kotlinx.coroutines.delay

/**
 * v3: the emoji and GIF menus stand exactly where the keyboard does, as tall
 * as it is, so the message box above them never moves: not when a menu takes
 * the keyboard's place, and not when the keyboard takes it back.
 *
 * [room] is everything under the message box, whatever is in it: the
 * keyboard, a menu, or only the phone's own bar.
 */
class MenuPlace(
    val room: Dp,
    /** The menu's own height, and how far it's lifted: it stands on the
     *  keyboard while something in it is typed in. */
    val height: Dp, val lift: Dp
)

/** The keyboard's height, as it last stood still. Kept between starts, so the
 *  first menu opened is right too. Upright and on its side are two. */
object KeyboardHeight {
    @Composable
    fun current(): Dp {
        val density = LocalDensity.current
        val sideways = rememberLandscape()
        val px = WindowInsets.ime.getBottom(density)
        var kept by remember(sideways) { mutableIntStateOf(UiToggles.keyboardHeight(sideways)) }
        LaunchedEffect(px, sideways) {
            // (It passes through every smaller height on its way.)
            if (px <= 0) return@LaunchedEffect
            delay(220)
            val dp = with(density) { px.toDp() }.value.toInt()
            // (A bar of suggestions over a computer keyboard isn't one.)
            if (dp > 120 && dp != kept) { kept = dp; UiToggles.saveKeyboardHeight(sideways, dp) }
        }
        return if (kept > 0) kept.dp else if (sideways) 220.dp else 300.dp
    }
}

/**
 * [open]: a menu is. [typing]: something in it is being typed in, so it needs
 * the keyboard under it, with [above] of it showing.
 */
@Composable
fun rememberMenuPlace(open: Boolean, typing: Boolean, above: Dp): MenuPlace {
    val density = LocalDensity.current
    val tall = KeyboardHeight.current()
    val ime = with(density) { WindowInsets.ime.getBottom(density).toDp() }
    val bar = with(density) { WindowInsets.navBarSpace.getBottom(density).toDp() }
    // Its room is held until the keyboard has come all the way up behind it
    // (or isn't coming), or the box would drop down and rise again.
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(open, ime) {
        if (open) held = true
        else if (held) { if (ime < tall - 2.dp) delay(200); held = false }
    }
    val menu by animateDpAsState(if (open || held) tall else 0.dp, tween(Motion.STANDARD), label = "menuRoom")
    // (Opened over the keyboard there's nothing to slide up.)
    val steady = if (open && ime > 0.dp) tall else menu
    val lift = if (open && typing) ime else 0.dp
    val room = maxOf(steady, if (open && typing) ime + above else ime, bar)
    return MenuPlace(room, if (open && typing) maxOf(tall, ime + above) - lift else tall, lift)
}

/** The room itself, with the menu in it. */
@Composable
fun MenuRoom(place: MenuPlace, modifier: Modifier = Modifier, menu: @Composable (() -> Unit)?) {
    Box(modifier.fillMaxWidth().height(place.room).clipToBounds(), contentAlignment = Alignment.TopCenter) {
        if (menu != null) Box(Modifier.fillMaxWidth().heightFromTop(place.height)) { menu() }
    }
}

/** As tall as asked for even in less room, from its top down (what hangs out
 *  is cut off while the room is still opening). */
private fun Modifier.heightFromTop(height: Dp): Modifier = this.layout { measurable, constraints ->
    val px = height.roundToPx()
    val placeable = measurable.measure(constraints.copy(minHeight = px, maxHeight = px))
    layout(placeable.width, constraints.constrainHeight(px)) { placeable.place(0, 0) }
}

/** Whether the GIF menu's search is being typed in: the keyboard came up while
 *  it was open. (Opened over the keyboard, that one is on its way out.) */
@Composable
fun rememberTypingIn(open: Boolean): Boolean {
    val density = LocalDensity.current
    val ime = WindowInsets.ime.getBottom(density)
    var typing by remember { mutableStateOf(false) }
    var last by remember { mutableIntStateOf(0) }
    LaunchedEffect(open, ime) {
        if (!open || ime == 0) typing = false
        else if (ime > last) typing = true
        last = ime
    }
    return open && typing
}

/** How much of the GIF menu shows above the keyboard while its search is
 *  typed in. */
val GIF_MENU_ABOVE = 280.dp

/** [rememberMenuPlace] for a message box with both menus. */
@Composable
fun rememberMenuPlace(emoji: Boolean, renaming: Boolean, gif: Boolean): MenuPlace {
    val searching = rememberTypingIn(gif)
    return rememberMenuPlace(emoji || gif, if (gif) searching else renaming, if (gif) GIF_MENU_ABOVE else EmojiPanelCompactHeight)
}
