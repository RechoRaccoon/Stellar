package com.mediaviewer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.compat.platformNavBarSpace
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.ui.theme.tween
import com.mediaviewer.util.rememberHapticTap
import kotlin.math.abs
import kotlinx.coroutines.launch

/** What the menu on your own profile opens, top to bottom. */
enum class ProfileMenuItem(val label: String, val icon: ImageVector) {
    SETTINGS("Settings", Icons.Default.Settings),
    SAVED("Saved Posts", Icons.Default.Bookmark),
    HISTORY("History", Icons.Default.History),
    ARCHIVED("Archived", Icons.Default.Inventory2),
    SHARE("Share profile", Icons.Default.Send),
    QR("QR Code", Icons.Default.QrCode2),
    ADD_TO("Add To", Icons.Default.PlaylistAdd),
    NOTE("Profile Note", Icons.Default.StickyNote2),
    // (With Bluesky's own mark in place of an icon.)
    BLUESKY("View on Bluesky", Icons.Default.Info),
    PDSLS("View on PDSls", Icons.Default.Storage),
    SUPPORT("Support Recho", Icons.Default.Favorite),
    ABOUT("About", Icons.Default.Info)
}

/** A row of the menu. */
class ProfileMenuRow(
    val label: String, val icon: ImageVector? = null,
    /** Drawn in the icon's place, for the ones that have none. */
    val mark: (@Composable (Modifier) -> Unit)? = null,
    val onPick: () -> Unit
)

/** How far the menu is in: 0 is away, 1 is all the way. The app beside it is
 *  pushed by as much (see [pushedByProfileMenu]). */
private val slide = Animatable(0f)
private var menuWidth by mutableIntStateOf(0)

/** One of its pages has been opened over it (see PageSlide). */
internal suspend fun closeProfileMenuAtOnce() {
    LocalOverlays.profileMenuOpen = false
    slide.snapTo(0f)
}

/** …and has been left again: the menu is there as it was. */
internal suspend fun openProfileMenuAtOnce() {
    LocalOverlays.profileMenuOpen = true
    slide.snapTo(1f)
}

/** The app itself, dock and all, moving over for the menu. Read only while
 *  drawing, so nothing is composed or measured again for each frame. */
fun Modifier.pushedByProfileMenu(): Modifier = graphicsLayer { translationX = -slide.value * menuWidth }

/**
 * v3: a profile's menu (your pages on your own, what can be done with the
 * account on someone else's), a black panel as tall as the screen that
 * comes in from the right and pushes the app out of its way. It leaves with
 * a tap beside it, a pull to the right (it follows the finger), or Back.
 *
 * [ready]: a profile is showing. The menu is composed then, not when it's
 * asked for, so its first frame is already moving.
 */
@Composable
fun ProfileMenu(
    open: Boolean, ready: Boolean, tint: Color, rows: List<ProfileMenuRow>, onClose: () -> Unit, modifier: Modifier = Modifier
) {
    var letGo by remember { mutableIntStateOf(0) }
    LaunchedEffect(open, letGo) { slide.animateTo(if (open) 1f else 0f, tween(Motion.LARGE)) }
    com.mediaviewer.ui.compat.BackHandler(enabled = open, onBack = onClose)
    val showing by remember { derivedStateOf { slide.value > 0f } }
    if (!ready && !open && !showing) return

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val pull = rememberDraggableState { dx ->
        if (menuWidth > 0) scope.launch { slide.snapTo((slide.value - dx / menuWidth).coerceIn(0f, 1f)) }
    }
    val pulled = Modifier.draggable(pull, Orientation.Horizontal, onDragStopped = { velocity ->
        val flung = abs(velocity) > with(density) { 300.dp.toPx() }
        if (if (flung) velocity > 0f else slide.value < 0.5f) onClose() else letGo++
    })
    // (Away, it's kept but not placed: not drawn, and not in reach.)
    Box(modifier.fillMaxSize().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { if (showing) placeable.place(0, 0) }
    }) {
        Box(
            Modifier.fillMaxSize().then(pulled).drawBehind { drawRect(Color.Black, alpha = 0.6f * slide.value) }
                .clickable(interactionSource = null, indication = null, onClick = onClose)
        )
        val tap = rememberHapticTap()
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().widthIn(max = 480.dp).fillMaxWidth(0.85f)
                .onSizeChanged { menuWidth = it.width }
                .graphicsLayer { translationX = (1f - slide.value) * size.width }
                .background(Color.Black)
                .drawBehind { drawRect(v3Fill(tint), size = Size(1.dp.toPx(), size.height)) }
                // (Taps between the rows stop here.)
                .clickable(interactionSource = null, indication = null) {}
                .then(pulled)
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.platformNavBarSpace)
                .padding(top = rememberTopCutoutClearance() + 8.dp, bottom = 8.dp)
        ) {
            rows.forEach { item ->
                Row(
                    Modifier.fillMaxWidth().height(52.dp).clickable { tap(); item.onPick() }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.icon != null) Icon(item.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                    else item.mark?.invoke(Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(item.label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}
