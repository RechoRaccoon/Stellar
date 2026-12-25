package com.mediaviewer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Viewfinder corners around three lines of text: the composer's Textshot icon. */
val TextshotIcon: ImageVector by lazy {
    ImageVector.Builder("Textshot", 24.dp, 24.dp, 24f, 24f).apply {
        val stroke = SolidColor(Color.Black)
        fun corner(draw: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) = path(
            stroke = stroke, strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            pathBuilder = draw
        )
        // Four rounded screenshot-frame brackets.
        corner {
            moveTo(3f, 8f)
            lineTo(3f, 5f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
            lineTo(8f, 3f)
        }
        corner {
            moveTo(16f, 3f)
            lineTo(19f, 3f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
            lineTo(21f, 8f)
        }
        corner {
            moveTo(21f, 16f)
            lineTo(21f, 19f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
            lineTo(16f, 21f)
        }
        corner {
            moveTo(8f, 21f)
            lineTo(5f, 21f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
            lineTo(3f, 16f)
        }
        // Three centered lines: two full, the last a little shorter.
        fun line(y: Float, end: Float) = path(
            stroke = stroke, strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(7.5f, y)
            lineTo(end, y)
        }
        line(8.5f, 16.5f)
        line(12f, 16.5f)
        line(15.5f, 13f)
    }.build()
}
