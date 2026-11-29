package com.mediaviewer.ui.compat

import androidx.compose.ui.graphics.Color
import com.mediaviewer.platform.PlatformContext

/** Loads [url] through the app's image loader at [size]x[size] and returns
 *  the average of its pixels (the "dominant color" every glass surface is
 *  tinted with), or null if it can't be loaded. */
expect suspend fun sampleAverageColor(context: PlatformContext, url: String, size: Int): Color?

/** Loads [url] at [size]x[size] and returns its pixels (ARGB, row by row),
 *  or null if it can't be loaded — for picking a profile's one color. */
expect suspend fun samplePixels(context: PlatformContext, url: String, size: Int): IntArray?

/** Coil's own context for this platform (the Android Context itself on
 *  Android; Coil's singleton on iOS). */
expect val PlatformContext.coilContext: coil3.PlatformContext

/** A QR code's module grid (true = dark), no quiet zone, high error
 *  correction. ZXing on Android; [com.mediaviewer.util.QrEncoder] on iOS. */
expect fun qrModuleMatrix(content: String): Array<BooleanArray>

/**
 * A colour sample's own small picture: decoded at exactly [size] px and
 * cached under its own key. Before, a sample shared the memory-cache entry
 * of the picture itself, so it either replaced the full picture on screen
 * with a 16 px one (which then had to be decoded again) or was handed the
 * full-size picture and read every one of its millions of pixels.
 */
fun coil3.request.ImageRequest.Builder.sampleOnly(url: String, size: Int): coil3.request.ImageRequest.Builder =
    precision(coil3.size.Precision.EXACT)
        .memoryCacheKey("stellar-sample:$size:$url")
