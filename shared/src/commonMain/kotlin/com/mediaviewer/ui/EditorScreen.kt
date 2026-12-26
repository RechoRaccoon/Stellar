package com.mediaviewer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.theme.background

/**
 * v3's Editor, opened from Create. The page is only its shell for now —
 * Back, your color, stars — so the Editor work can fill it in without
 * changing how Create opens it.
 */
@Composable
fun EditorScreen(tint: Color, onClose: () -> Unit) {
    BackHandler { onClose() }
    Box(Modifier.fillMaxSize().zIndex(10.7f).background(Color.Black).blockClicksBehind()) {
        SpaceSky(tint, Modifier.matchParentSize())
        Box(Modifier.padding(top = rememberTopCutoutClearance(), start = 12.dp)) {
            ProfileBackBubble(liquidGlass = true, tint = tint, backdrop = null, onClick = onClose)
        }
    }
}
