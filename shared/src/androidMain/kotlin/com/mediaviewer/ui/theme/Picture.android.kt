package com.mediaviewer.ui.theme

import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import java.io.ByteArrayOutputStream
import java.io.File

actual fun imageBitmapOf(pixels: IntArray, width: Int, height: Int): ImageBitmap =
    Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()

actual fun encodePng(bitmap: ImageBitmap): ByteArray =
    ByteArrayOutputStream().also { bitmap.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

// (Android reads fonts from files only, so it's put in one for as long as that takes.)
actual fun fontFamilyOf(id: String, bytes: ByteArray): FontFamily {
    val file = File.createTempFile("theme-font", ".ttf")
    try {
        file.writeBytes(bytes)
        return FontFamily(requireNotNull(Typeface.Builder(file).build()))
    } finally { file.delete() }
}

actual class FramePictures {
    private val turns = arrayOfNulls<Bitmap>(3)
    private val shown = arrayOfNulls<ImageBitmap>(3)
    private var at = 0

    actual fun next(pixels: IntArray, width: Int, height: Int): ImageBitmap {
        at = (at + 1) % turns.size
        val bitmap = turns[at]?.takeIf { it.width == width && it.height == height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { turns[at] = it; shown[at] = it.asImageBitmap() }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return shown[at]!!
    }
}
