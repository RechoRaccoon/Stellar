package com.mediaviewer.ui.theme

import androidx.compose.ui.graphics.ImageBitmap

/** A picture from its pixels (ARGB, row by row; see-through ones too). */
expect fun imageBitmapOf(pixels: IntArray, width: Int, height: Int): ImageBitmap

/** [bitmap] as a PNG file. */
expect fun encodePng(bitmap: ImageBitmap): ByteArray
