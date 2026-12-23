package com.mediaviewer.ui.theme

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily

/** A picture from its pixels (ARGB, row by row; see-through ones too). */
expect fun imageBitmapOf(pixels: IntArray, width: Int, height: Int): ImageBitmap

/** [bitmap] as a PNG file. */
expect fun encodePng(bitmap: ImageBitmap): ByteArray

/** The font in a .ttf or .otf file. [id]: its own, never given to another. Fails if it isn't one. */
expect fun fontFamilyOf(id: String, bytes: ByteArray): FontFamily
