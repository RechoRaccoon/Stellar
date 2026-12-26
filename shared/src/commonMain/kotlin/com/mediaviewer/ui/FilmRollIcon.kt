package com.mediaviewer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** A roll of film: v3 Create's Editor icon. Filled, on the same 24dp grid
 *  as the Post and Blog icons beside it. */
val FilmRollIcon: ImageVector by lazy {
    ImageVector.Builder("FilmRoll", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            // The reel.
            moveTo(10.2f, 3.2f)
            curveTo(14.5f, 3.2f, 18.0f, 6.7f, 18.0f, 11.0f)
            curveTo(18.0f, 15.3f, 14.5f, 18.8f, 10.2f, 18.8f)
            curveTo(5.9f, 18.8f, 2.4f, 15.3f, 2.4f, 11.0f)
            curveTo(2.4f, 6.7f, 5.9f, 3.2f, 10.2f, 3.2f)
            close()
            // Hub.
            moveTo(10.2f, 9.2f)
            curveTo(11.2f, 9.2f, 12.0f, 10.0f, 12.0f, 11.0f)
            curveTo(12.0f, 12.0f, 11.2f, 12.8f, 10.2f, 12.8f)
            curveTo(9.2f, 12.8f, 8.4f, 12.0f, 8.4f, 11.0f)
            curveTo(8.4f, 10.0f, 9.2f, 9.2f, 10.2f, 9.2f)
            close()
            // Four holes around the hub.
            hole(10.2f, 6.0f)
            hole(10.2f, 16.0f)
            hole(5.2f, 11.0f)
            hole(15.2f, 11.0f)
        }
        // The strip coming off the roll.
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            moveTo(16.6f, 13.6f)
            lineTo(21.6f, 13.6f)
            curveTo(22.1f, 13.6f, 22.4f, 13.9f, 22.4f, 14.4f)
            lineTo(22.4f, 20.8f)
            curveTo(22.4f, 21.3f, 22.1f, 21.6f, 21.6f, 21.6f)
            lineTo(16.6f, 21.6f)
            curveTo(16.1f, 21.6f, 15.8f, 21.3f, 15.8f, 20.8f)
            lineTo(15.8f, 14.4f)
            curveTo(15.8f, 13.9f, 16.1f, 13.6f, 16.6f, 13.6f)
            close()
            // Sprocket holes down each side of the strip.
            sprocket(16.6f, 15.0f)
            sprocket(16.6f, 17.4f)
            sprocket(16.6f, 19.8f)
            sprocket(20.6f, 15.0f)
            sprocket(20.6f, 17.4f)
            sprocket(20.6f, 19.8f)
        }
    }.build()
}

private fun androidx.compose.ui.graphics.vector.PathBuilder.hole(cx: Float, cy: Float) {
    val r = 1.15f
    moveTo(cx + r, cy)
    arcTo(r, r, 0f, true, true, cx - r, cy)
    arcTo(r, r, 0f, true, true, cx + r, cy)
    close()
}

private fun androidx.compose.ui.graphics.vector.PathBuilder.sprocket(x: Float, y: Float) {
    moveTo(x, y)
    lineTo(x + 1.2f, y)
    lineTo(x + 1.2f, y + 1.0f)
    lineTo(x, y + 1.0f)
    close()
}
