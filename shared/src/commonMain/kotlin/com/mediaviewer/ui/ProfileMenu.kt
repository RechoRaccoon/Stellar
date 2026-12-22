package com.mediaviewer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.compat.platformNavBarSpace
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.ui.theme.tween
import com.mediaviewer.util.rememberHapticTap

/** What the menu on your own profile opens, top to bottom. */
enum class ProfileMenuItem(val label: String, val icon: ImageVector) {
    SETTINGS("Settings", Icons.Default.Settings),
    SAVED("Saved Posts", Icons.Default.Bookmark),
    HISTORY("History", Icons.Default.History),
    ARCHIVED("Archived", Icons.Default.Inventory2),
    MESSAGES("Direct Messages", Icons.Default.Chat),
    COMMUNITIES("Communities", Icons.Default.Groups),
    SHARE("Share profile", Icons.Default.Send),
    QR("QR Code", Icons.Default.QrCode2),
    SUPPORT("Support Recho", Icons.Default.Favorite),
    ABOUT("About", Icons.Default.Info)
}

/**
 * v3: your own profile's menu, a black panel as tall as the screen that
 * comes in from the right over everything (the dock too). It leaves with a
 * tap beside it, a swipe to the right, or Back.
 */
@Composable
fun ProfileMenu(open: Boolean, tint: Color, onClose: () -> Unit, onPick: (ProfileMenuItem) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        com.mediaviewer.ui.compat.BackHandler(enabled = open, onBack = onClose)
        AnimatedVisibility(open, enter = fadeIn(tween(Motion.LARGE)), exit = fadeOut(tween(Motion.LARGE))) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
                    .clickable(interactionSource = null, indication = null, onClick = onClose)
            )
        }
        AnimatedVisibility(
            open, modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(tween(Motion.LARGE)) { it }, exit = slideOutHorizontally(tween(Motion.LARGE)) { it }
        ) {
            val tap = rememberHapticTap()
            Column(
                Modifier.fillMaxHeight().fillMaxWidth(0.78f).widthIn(max = 340.dp).background(Color.Black)
                    .drawBehind { drawRect(v3Fill(tint), size = Size(1.dp.toPx(), size.height)) }
                    // (Taps between the rows stop here.)
                    .clickable(interactionSource = null, indication = null) {}
                    .pointerInput(Unit) {
                        var pulled = 0f
                        detectHorizontalDragGestures(onDragStart = { pulled = 0f }) { change, dx ->
                            change.consume()
                            pulled += dx
                            if (pulled > 48.dp.toPx()) { pulled = Float.NEGATIVE_INFINITY; onClose() }
                        }
                    }
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.platformNavBarSpace)
                    .padding(top = rememberTopCutoutClearance() + 8.dp, bottom = 8.dp)
            ) {
                ProfileMenuItem.entries.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().height(52.dp).clickable { tap(); onClose(); onPick(item) }.padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(item.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(item.label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}
