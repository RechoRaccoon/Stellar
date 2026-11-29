package com.mediaviewer.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale

/** An animated GIF from [url], looping (Android: Coil's GIF decoder; iOS:
 *  Skia's own decoder, frame by frame). */
@Composable
expect fun AnimatedGifImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
)

/** An animated GIF from bytes [load] hands over (a custom emoji's own
 *  file), looping. [key] names those bytes (for the cache): the same key,
 *  the same picture. Shows nothing until it's ready. */
@Composable
expect fun AnimatedGifBytes(
    key: String,
    load: suspend () -> ByteArray?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit
)

/**
 * Decoded GIF frames kept for this session, held to a budget of pixels
 * rather than a count: six big GIFs used to be allowed to stay (up to
 * hundreds of MB of frames), long after they'd scrolled away. The newest
 * entry always stays, even alone over budget, so what's on screen plays.
 */
internal class GifFrameCache(private val maxPixels: Long, private val maxEntries: Int) {
    private val map = LinkedHashMap<String, List<Pair<androidx.compose.ui.graphics.ImageBitmap, Int>>>()
    private var pixels = 0L

    init { com.mediaviewer.util.MemoryPressure.register { clear() } }

    private fun cost(frames: List<Pair<androidx.compose.ui.graphics.ImageBitmap, Int>>): Long =
        frames.sumOf { it.first.width.toLong() * it.first.height }

    operator fun get(key: String): List<Pair<androidx.compose.ui.graphics.ImageBitmap, Int>>? =
        com.mediaviewer.platform.synchronizedCompat(this) {
            val v = map.remove(key) ?: return@synchronizedCompat null
            map[key] = v
            v
        }

    operator fun set(key: String, frames: List<Pair<androidx.compose.ui.graphics.ImageBitmap, Int>>) {
        com.mediaviewer.platform.synchronizedCompat(this) {
            map.remove(key)?.let { pixels -= cost(it) }
            map[key] = frames
            pixels += cost(frames)
            while (map.size > 1 && (pixels > maxPixels || map.size > maxEntries)) {
                val oldest = map.keys.first()
                map.remove(oldest)?.let { pixels -= cost(it) }
            }
        }
    }

    fun clear() = com.mediaviewer.platform.synchronizedCompat(this) { map.clear(); pixels = 0L }
}
