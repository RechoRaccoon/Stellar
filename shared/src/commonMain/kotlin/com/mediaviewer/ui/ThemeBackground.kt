package com.mediaviewer.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.mediaviewer.ui.theme.FramePictures
import com.mediaviewer.ui.theme.imageBitmapOf
import com.mediaviewer.util.AppTheme
import com.mediaviewer.util.GifDecoder
import com.mediaviewer.util.GifInfo
import com.mediaviewer.util.LocalData
import com.mediaviewer.util.ThemeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The background of the theme the app is wearing, drawn by every page's
 * [SpaceSky] over the page's own color (which shows through wherever the
 * picture is see-through).
 *
 * There's one of it however many pages are on screen, and nothing runs when
 * none is: whichever of them came first plays it, and the rest just draw the
 * same frame. A short loop is kept decoded; a longer one is decoded as it
 * plays, a frame at a time, so it never holds more than the one it's showing.
 */
internal object ThemeBackground {
    /** The frame that's showing, and whose it is. */
    var frame by mutableStateOf<ImageBitmap?>(null)
        private set
    private var shown = ""
    private val playing = Mutex()
    /** A short loop's frames, by whose they are. */
    private var kept: Pair<String, List<Pair<ImageBitmap, Long>>>? = null

    /** All frames of a loop with no more pixels than this are kept (4 bytes each). */
    private const val KEPT_PIXELS = 5_000_000L

    /** (On the web it holds still: one that moves has the browser redraw the
     *  whole app every time. In Performance Mode too.) */
    private val MOVES get() = com.mediaviewer.platform.currentPlatform != com.mediaviewer.platform.PlatformKind.WEB &&
        !com.mediaviewer.util.UiToggles.performanceModeAtStart

    /** The theme's own background is there instead of the stars. */
    fun replacesStars(theme: AppTheme = ThemeStore.current): Boolean = theme.background.isNotBlank()

    /** Plays it for as long as this isn't cancelled. */
    suspend fun play(theme: AppTheme) = playing.withLock {
        val key = theme.id + "/" + theme.background
        if (shown != key) { frame = null; shown = "" }
        if (kept?.first != key) kept = null
        val bytes = ThemeStore.backgroundOf(theme)
        if (bytes == null) awaitCancellation()
        val moving = GifInfo.isAnimated(bytes) && MOVES && !LocalData.batterySaverActive
        if (!moving) {
            if (shown != key) frame = withContext(Dispatchers.Default) { runCatching { bytes.decodeToImageBitmap() }.getOrNull() }
            shown = key
            awaitCancellation()
        }
        val (w, h) = GifInfo.size(bytes)
        if (w.toLong() * h * GifInfo.frameCount(bytes) <= KEPT_PIXELS) {
            val frames = kept?.takeIf { it.first == key }?.second ?: withContext(Dispatchers.Default) {
                ArrayList<Pair<ImageBitmap, Long>>().also { all ->
                    runCatching { GifDecoder.decode(bytes, background = 0) { px, fw, fh, ms -> all += imageBitmapOf(px, fw, fh) to ms } }
                }
            }
            if (frames.isEmpty()) awaitCancellation()
            kept = key to frames
            while (true) for ((picture, ms) in frames) show(picture, key, ms)
        }
        val pictures = FramePictures()
        while (true) {
            val frames = GifDecoder.frames(bytes, background = 0).iterator()
            var any = false
            while (true) {
                val (picture, ms) = withContext(Dispatchers.Default) {
                    runCatching { if (frames.hasNext()) frames.next().let { pictures.next(it.canvas, it.width, it.height) to it.delayMs } else null }.getOrNull()
                } ?: break
                any = true
                show(picture, key, ms)
            }
            if (!any) awaitCancellation()
        }
    }

    private suspend fun show(picture: ImageBitmap, key: String, ms: Long) {
        while (SpaceSkyControl.paused) delay(400)
        // (Waits for a frame of the app's own, so it stops with it when the
        // app isn't on screen. Changed in it, not after it: that would take a
        // second one.)
        withFrameNanos { frame = picture }
        shown = key
        delay(ms)
    }

    /** Draws it over a [field] as big as the whole window. */
    fun DrawScope.draw(picture: ImageBitmap, tiled: Boolean, strength: Float, field: Size) {
        if (tiled) {
            // (Never blown up past what it was drawn for: a wide window shows
            // more of the pattern, not a bigger one.)
            val w = (picture.width * density * TILE_SCALE).roundToInt().coerceAtLeast(8)
            val h = (picture.height * density * TILE_SCALE).roundToInt().coerceAtLeast(8)
            for (y in 0 until size.height.toInt() step h) for (x in 0 until size.width.toInt() step w)
                drawImage(picture, dstOffset = IntOffset(x, y), dstSize = IntSize(w, h), alpha = strength, filterQuality = FilterQuality.Medium)
            return
        }
        val s = max(field.width / picture.width, field.height / picture.height)
        val w = picture.width * s; val h = picture.height * s
        drawImage(
            picture, dstOffset = IntOffset(((field.width - w) / 2).roundToInt(), ((field.height - h) / 2).roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt()), alpha = strength, filterQuality = FilterQuality.Medium
        )
    }

    /** How big a pattern's own pixel is, in dp. */
    const val TILE_SCALE = 2f / 3f
}
