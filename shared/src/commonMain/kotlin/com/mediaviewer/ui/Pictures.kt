package com.mediaviewer.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.mediaviewer.util.UiToggles
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What to give an AsyncImage in v3 for the picture at [url]: shown somewhere
 * else already, at whatever size, it's there from the first frame, and only
 * gets sharper. (A picture is kept at the size it was drawn at. Somewhere
 * bigger it's read from the disk again, and until then there was nothing: a
 * stack's posts went black for a moment as they landed on their page.)
 */
@Composable
internal fun pictureAt(url: String?): Any? {
    if (!UiToggles.v3Ui || url.isNullOrBlank()) return url
    val context = LocalPlatformContext.current
    return remember(url, context) { ImageRequest.Builder(context).data(url).placeholderMemoryCacheKey(url).build() }
}

/** Bluesky's own tiny square of a post's picture (128 pixels across, a few
 *  KB instead of 50 to 100), null for a picture that isn't theirs. */
private fun tinyPicture(url: String): String? =
    if ("cdn.bsky.app/img/feed_" !in url) null
    else url.replace("/img/feed_thumbnail/", "/img/avatar_thumbnail/").replace("/img/feed_fullsize/", "/img/avatar_thumbnail/")

/** The tiny ones of [items], fetched before they're needed: what's scrolled or
 *  swiped to is then never black, however fast. */
internal fun fetchTiny(context: coil3.PlatformContext, items: List<com.mediaviewer.model.MediaItem>) {
    val loader = coil3.SingletonImageLoader.get(context)
    items.flatMap { item -> item.mediaGroup.map { it.thumbUrl }.ifEmpty { listOf(item.thumbUrl) } }.mapNotNull(::tinyPicture).distinct()
        .forEach { loader.enqueue(ImageRequest.Builder(context).data(it).build()) }
}

/** Reads the picture at [url] ahead for a card or a tile: as big as those get
 *  (half the width of a phone), not as big as the picture is. Whole, a
 *  homescreen of stacks filled most of the memory pictures have. */
internal fun tileRequest(context: coil3.PlatformContext, url: String): ImageRequest =
    ImageRequest.Builder(context).data(url).size(com.mediaviewer.util.ImageSizeCap.maxSide / 4).scale(coil3.size.Scale.FILL)
        // (Never made bigger than it is.)
        .precision(coil3.size.Precision.INEXACT).build()

/** Fetches the picture at [url] onto the device without unpacking it: it's
 *  there in an instant when it's needed, and takes no memory until then. (A
 *  full-size picture takes 10 MB or more unpacked, and a few of them pushed
 *  everything else out, to be read again on the way back.) */
internal fun fetchOnly(context: coil3.PlatformContext, url: String) {
    coil3.SingletonImageLoader.get(context).enqueue(
        ImageRequest.Builder(context).data(url)
            .memoryCachePolicy(coil3.request.CachePolicy.DISABLED)
            .decoderFactory { _, _, _ -> coil3.decode.Decoder { coil3.decode.DecodeResult(coil3.ColorImage(), isSampled = false) } }
            .build()
    )
}

/** Reads the first picture of each of [items], so what shows them can swap to
 *  them at once. (Not for long: a slow one comes in where it's shown.) */
internal suspend fun loadPictures(context: coil3.PlatformContext, items: List<com.mediaviewer.model.MediaItem>) {
    if (!UiToggles.v3Ui) return
    val loader = coil3.SingletonImageLoader.get(context)
    withTimeoutOrNull(8_000) {
        items.mapNotNull { item ->
            val first = item.mediaGroup.firstOrNull()
            (first?.thumbUrl?.ifBlank { first.mediaUrl } ?: item.thumbUrl.ifBlank { item.mediaUrl }).takeIf { it.isNotBlank() }
        }.map { url -> async { loader.execute(tileRequest(context, url)) } }.awaitAll()
    }
}

/** The picture at [url] filling its place, with its tiny one there until it's
 *  loaded (v3). */
@Composable
internal fun SoonPicture(url: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val context = LocalPlatformContext.current
    var there by remember(url) {
        mutableStateOf(!UiToggles.v3Ui || coil3.SingletonImageLoader.get(context).memoryCache?.get(coil3.memory.MemoryCache.Key(url)) != null)
    }
    if (!there) TinyPicture(url, modifier)
    AsyncImage(model = pictureAt(url), contentDescription = null, contentScale = ContentScale.Crop, onSuccess = { there = true }, modifier = modifier)
}

/** The tiny one of [url], cut the way a stack's square card cuts it: there at
 *  once, under the real one while that's still on its way. */
@Composable
internal fun TinyPicture(url: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val tiny = remember(url) { tinyPicture(url) } ?: return
    AsyncImage(model = tiny, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}
