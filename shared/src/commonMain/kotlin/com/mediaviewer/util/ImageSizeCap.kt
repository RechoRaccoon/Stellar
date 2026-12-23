package com.mediaviewer.util

import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Size

/**
 * Never decodes a picture bigger than a screen can show.
 *
 * A request with no size (every prefetch, and any picture laid out without
 * a bound on one side) is decoded by Coil at the file's full resolution: a
 * 4000×3000 photo is 48 MB of pixels, and those land in the memory cache
 * that the posts on screen draw from. A few swipes of prefetching filled
 * the cache with them, pushed everything visible out, and on the web (whose
 * memory only ever grows) eventually ran the page out of memory. Here any
 * side that's unknown or larger than [maxSide] is held to [maxSide]; the
 * picture keeps its shape and is never enlarged.
 */
object ImageSizeCap : Interceptor {
    /** Longest side any picture is decoded at. Each platform's loader sets
     *  this from its screen before the first picture loads. */
    var maxSide: Int = 2048

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val cap = maxSide
        val w = (chain.size.width as? Dimension.Pixels)?.px
        val h = (chain.size.height as? Dimension.Pixels)?.px
        if (w != null && h != null && w <= cap && h <= cap) return chain.proceed()
        val capped = Size(Dimension(minOf(w ?: cap, cap)), Dimension(minOf(h ?: cap, cap)))
        // (Asked for with a size, Coil makes a smaller picture that big, on
        // everything but Android: a 128 pixel one read ahead was blown up to
        // 26 MB, and a few of those pushed every other picture out.)
        val whole = if (chain.request.precision == Precision.INEXACT) chain
            else chain.withRequest(chain.request.newBuilder().precision(Precision.INEXACT).build())
        return whole.withSize(capped).proceed()
    }
}
