package com.mediaviewer.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.mediaviewer.util.UiToggles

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

/** The tiny one of [url], cut the way a stack's square card cuts it: there at
 *  once, under the real one while that's still on its way. */
@Composable
internal fun TinyPicture(url: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val tiny = remember(url) { tinyPicture(url) } ?: return
    AsyncImage(model = tiny, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}
