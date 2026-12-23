package com.mediaviewer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.zIndex
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.ui.theme.tween
import kotlin.math.roundToInt

/**
 * v3: how every page of the profile menu comes in, from the right, and
 * leaves again, to the right.
 *
 * Those pages are all over the app (the homescreen's settings, a grid of
 * posts, the QR page…), each with its own way of opening. So the slide is
 * the whole app's instead: a picture of the screen as it was stays where it
 * is, the page is opened behind it with nothing of its own moving, and then
 * one slides over the other.
 */
object PageSlide {
    internal class Request(val forward: Boolean, val toMenu: Boolean, val change: () -> Unit)

    internal var request by mutableStateOf<Request?>(null)
    /** The screen as it was before the change. */
    internal var before by mutableStateOf<ImageBitmap?>(null)
    internal var forward by mutableStateOf(true)
    internal val moved = Animatable(1f)

    /** Pages open and close without a motion of their own meanwhile. */
    var running by mutableStateOf(false)
        internal set

    /** [change] opens the page (or, not [forward], leaves it). [toMenu]: what
     *  it leaves to has the profile menu open, as it was left. */
    fun go(forward: Boolean, toMenu: Boolean = false, change: () -> Unit) {
        // (A second tap while one is on its way: just go there.)
        if (running || request != null) { change(); return }
        request = Request(forward, toMenu, change)
    }
}

/** The page underneath goes along this much of the way, as in the menus. */
private const val UNDER = 0.3f

/** The app itself, dock and all, on its way in over the old screen, or back
 *  out from under it. */
fun Modifier.movedByPageSlide(): Modifier = graphicsLayer {
    val left = 1f - PageSlide.moved.value
    translationX = if (PageSlide.forward) left * size.width else -UNDER * left * size.width
}

/** Goes in the same box as the app. */
@Composable
fun PageSlideHost() {
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val request = PageSlide.request
    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        var changed = false
        try {
            val before = runCatching { view.captureScreen() }.getOrNull()
            PageSlide.running = true
            if (before != null) {
                PageSlide.forward = request.forward
                PageSlide.before = before
                PageSlide.moved.snapTo(0f)
            }
            closeProfileMenuAtOnce()
            changed = true
            request.change()
            if (request.toMenu) openProfileMenuAtOnce()
            // (The new page is composed and drawn once before it moves, so
            // the slide starts smoothly.)
            repeat(3) { withFrameNanos { } }
            if (before != null) PageSlide.moved.animateTo(1f, tween(Motion.LARGE))
        } finally {
            if (!changed) request.change()
            PageSlide.moved.snapTo(1f)
            PageSlide.before = null
            PageSlide.running = false
            PageSlide.request = null
        }
    }
    val picture = PageSlide.before ?: return
    // Under the page coming in, over the one that's coming back.
    Box(
        Modifier.zIndex(if (PageSlide.forward) -1f else 12f).fillMaxSize()
            .graphicsLayer {
                val moved = PageSlide.moved.value
                translationX = if (PageSlide.forward) -UNDER * moved * size.width else moved * size.width
            }
            .background(Color.Black)
            .drawBehind {
                drawImage(picture, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                if (PageSlide.forward) drawRect(Color.Black, alpha = 0.6f * PageSlide.moved.value)
            }
            .clickable(interactionSource = null, indication = null) {}
    )
}
