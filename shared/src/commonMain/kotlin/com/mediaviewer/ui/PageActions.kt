package com.mediaviewer.ui

import androidx.compose.animation.core.animateFloatAsState
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.spring
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.ui.compat.navBarSpace
import androidx.compose.foundation.layout.windowInsetsPadding

/** One thing that can be done on a page. [on]: lit, like a liked post. */
internal class PageAction(
    val icon: ImageVector, val label: String, val on: Boolean = false, val onIcon: ImageVector = icon,
    val move: ButtonMove = ButtonMove.FLIP, val onClick: () -> Unit
)

/**
 * v3: a page's own buttons, a column at its bottom right corner, the first on
 * top: the same ones a post has in the Timeline. [words]: with their names
 * beside the icons, all as wide as the longest.
 */
@Composable
internal fun PageActions(
    actions: List<PageAction>, tint: Color, modifier: Modifier = Modifier, words: Boolean = false,
    /** Only their names, no icons (one that's on: white, its name in the color). */
    textOnly: Boolean = false
) {
    val tap = rememberHapticTap()
    val fill = v3Fill(tint)
    // (A black line around them: what they lie on can be filled with the same color.)
    Column(
        modifier
            // (v4: the page runs on behind the dock, so they're lifted onto it.)
            .then(if (LocalDockBehind.current) Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.navBarSpace) else Modifier)
            .v3Surface(tint, shape = RoundedCornerShape(topStart = 13.dp)).padding(start = 1.dp, top = 1.dp)
            .then(if (words || textOnly) Modifier.width(IntrinsicSize.Max) else Modifier),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        actions.forEachIndexed { i, action ->
            androidx.compose.runtime.key(action.label) {
                val press = remember { MutableInteractionSource() }
                val pressed by press.collectIsPressedAsState()
                val scale by animateFloatAsState(if (pressed) 0.86f else 1f, spring(), label = "pageAction")
                var presses by remember { mutableStateOf(0) }
                val shape = if (i == 0) RoundedCornerShape(topStart = 12.dp) else RectangleShape
                if (textOnly) {
                    Box(
                        Modifier.fillMaxWidth().height(TIMELINE_BAR).v3Surface(tint, filled = true, shape = shape)
                            .then(if (action.on) Modifier.background(Color.White, shape) else Modifier)
                            .clickable(interactionSource = press, indication = null) { tap(); action.onClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(action.label, color = if (action.on) fill else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.padding(horizontal = 16.dp))
                    }
                    return@key
                }
                Box(
                    (if (words) Modifier.fillMaxWidth() else Modifier.width(48.dp)).height(TIMELINE_BAR).v3Surface(tint, filled = true, shape = shape)
                        .clickable(interactionSource = press, indication = null) { tap(); if (action.move == ButtonMove.FLIP) presses++; action.onClick() },
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.padding(end = if (words) 16.dp else 0.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (words) Icon(action.icon, contentDescription = null, tint = Color.White, modifier = Modifier.padding(horizontal = 12.dp).size(24.dp))
                        else Box(Modifier.size(48.dp, TIMELINE_BAR)) {
                            PostButtonIcon(action.move, action.icon, action.on, fill, action.label, LocalOverlays.reducedAnimations, action.onIcon, presses)
                        }
                        if (words) Text(action.label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}
