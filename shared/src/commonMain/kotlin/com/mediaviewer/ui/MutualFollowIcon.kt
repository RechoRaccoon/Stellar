package com.mediaviewer.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Following's person, with an infinity where HowToReg's check is: you follow
 * them and they follow you. Same 24dp filled figure as PersonAdd / HowToReg.
 */
val MutualFollowIcon: ImageVector by lazy {
    ImageVector.Builder("MutualFollow", 24.dp, 24.dp, 24f, 24f).apply {
        val fill = SolidColor(Color.Black)
        // HowToReg's head and shoulders (person on the left).
        path(fill = fill) {
            moveTo(9f, 17f)
            lineTo(12f, 14.06f)
            curveTo(11.61f, 14.02f, 11.32f, 14f, 11f, 14f)
            curveTo(8.33f, 14f, 3f, 15.34f, 3f, 18f)
            verticalLineTo(20f)
            horizontalLineTo(12f)
            lineTo(9f, 17f)
            close()
        }
        path(fill = fill) {
            moveTo(11f, 12f)
            curveTo(13.21f, 12f, 15f, 10.21f, 15f, 8f)
            reflectiveCurveTo(13.21f, 4f, 11f, 4f)
            reflectiveCurveTo(7f, 5.79f, 7f, 8f)
            reflectiveCurveTo(8.79f, 12f, 11f, 12f)
            close()
        }
        // Infinity, sitting where the check was, same weight as PersonAdd's plus.
        path(
            stroke = fill, strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(17.6f, 17.2f)
            curveTo(16.4f, 15.35f, 14.15f, 15.35f, 14.15f, 17.2f)
            curveTo(14.15f, 19.05f, 16.4f, 19.05f, 17.6f, 17.2f)
            curveTo(18.8f, 15.35f, 21.05f, 15.35f, 21.05f, 17.2f)
            curveTo(21.05f, 19.05f, 18.8f, 19.05f, 17.6f, 17.2f)
            close()
        }
    }.build()
}

/** Follow (+), Following (✓), or Mutual (∞). */
fun followGlyph(following: Boolean, mutual: Boolean): ImageVector = when {
    following && mutual -> MutualFollowIcon
    following -> Icons.Filled.HowToReg
    else -> Icons.Filled.PersonAdd
}
