package com.mediaviewer.ui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * A screenshot of the app for the loading animations (Stellar's fade,
 * Shatter's glass) where the window itself can't be read back: the web,
 * where the app is one canvas the browser clears after each frame, and the
 * desktop, where a Mac asks for a permission first.
 *
 * The app page is drawn a second time, into a layer, for one frame only,
 * when a screenshot is asked for; the rest of the time nothing extra is
 * drawn. Turning that layer into a picture is the slow part in a browser
 * (it's done without the graphics card), so the fade's screenshot is taken
 * at no more than [FADE_DENSITY] pixels per dp: on a 3x phone that's a
 * quarter of the work, and it's only on screen while it fades into space.
 * Shatter's stays full size, since its pieces are in view for longer.
 */
object ComposeScreenCapture {
    /** Pixels per dp for the fade's screenshot (see above). */
    const val FADE_DENSITY = 1.5f

    internal class Request(val maxDensity: Float?) {
        val result = CompletableDeferred<ImageBitmap?>()
    }

    /** Set while a screenshot is waiting for the next frame. */
    internal var pending by mutableStateOf<Request?>(null)
    /** True while the app page draws through [captureForTransitions]. */
    internal var attached = false

    /** A frame that never comes (a hidden browser tab) mustn't hold the
     *  page up: the animation then starts without the screenshot. */
    private const val TIMEOUT_MS = 500L

    /** [maxDensity]: at most this many pixels per dp (null: full size). */
    suspend fun capture(maxDensity: Float? = null): ImageBitmap? {
        if (!attached) return null
        val request = Request(maxDensity)
        pending = request
        return try {
            withTimeoutOrNull(TIMEOUT_MS) { request.result.await() }
        } finally {
            if (pending === request) pending = null
        }
    }
}

/** Lets [ComposeScreenCapture] take a screenshot of what this draws. Costs
 *  nothing until one is asked for. */
fun Modifier.captureForTransitions(): Modifier = composed {
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        ComposeScreenCapture.attached = true
        onDispose { ComposeScreenCapture.attached = false }
    }
    // (The request this page last answered: frames drawn while its picture
    // is being made mustn't each start another.)
    val handled = remember { arrayOfNulls<ComposeScreenCapture.Request>(1) }
    this.drawWithContent {
        drawContent()
        val request = ComposeScreenCapture.pending ?: return@drawWithContent
        if (request.result.isCompleted || handled[0] === request) return@drawWithContent
        handled[0] = request
        val s = request.maxDensity?.let { (it / density).coerceAtMost(1f) } ?: 1f
        val out = IntSize((size.width * s).roundToInt().coerceAtLeast(1), (size.height * s).roundToInt().coerceAtLeast(1))
        layer.record(out) {
            scale(s, s, pivot = Offset.Zero) { this@drawWithContent.drawContent() }
        }
        scope.launch {
            request.result.complete(runCatching { layer.toImageBitmap() }.getOrNull())
        }
    }
}
