package com.mediaviewer.ui.theme

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

actual fun imageBitmapOf(pixels: IntArray, width: Int, height: Int): ImageBitmap {
    val bytes = ByteArray(width * height * 4)
    var at = 0
    for (p in pixels) {
        bytes[at++] = (p shr 16).toByte(); bytes[at++] = (p shr 8).toByte(); bytes[at++] = p.toByte(); bytes[at++] = (p ushr 24).toByte()
    }
    return Image.makeRaster(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL), bytes, width * 4).toComposeImageBitmap()
}

actual fun encodePng(bitmap: ImageBitmap): ByteArray =
    Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes

actual fun fontFamilyOf(id: String, bytes: ByteArray): FontFamily {
    // (Asked first if it's a font at all: a broken one would only be found out by the first page drawn with it.)
    requireNotNull(FontMgr.default.makeFromData(Data.makeFromBytes(bytes)))
    return FontFamily(Font(identity = id, data = bytes))
}

actual class FramePictures {
    actual fun next(pixels: IntArray, width: Int, height: Int): ImageBitmap = imageBitmapOf(pixels, width, height)
}
