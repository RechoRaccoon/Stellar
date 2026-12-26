package com.mediaviewer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Torso-up furry holding a phone for a selfie: v3 Create's VRM Cam icon.
 *  Filled, on the same 24dp grid as the Post and Blog icons beside it. */
val VrmCamIcon: ImageVector by lazy {
    ImageVector.Builder("VrmCam", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            // Left ear.
            moveTo(6.1f, 7.6f)
            lineTo(4.0f, 2.4f)
            curveTo(3.8f, 1.9f, 4.4f, 1.6f, 4.8f, 2.0f)
            lineTo(8.4f, 5.6f)
            close()
            // Right ear.
            moveTo(12.0f, 5.5f)
            lineTo(14.8f, 1.9f)
            curveTo(15.2f, 1.5f, 15.8f, 1.8f, 15.6f, 2.3f)
            lineTo(14.2f, 7.4f)
            close()
            // Head, snout and torso as one silhouette.
            moveTo(10.0f, 5.2f)
            curveTo(13.3f, 5.2f, 15.6f, 7.5f, 15.6f, 10.3f)
            curveTo(15.6f, 11.7f, 15.0f, 12.8f, 14.1f, 13.6f)
            lineTo(14.6f, 14.5f)
            curveTo(16.6f, 14.8f, 18.0f, 16.2f, 18.2f, 18.2f)
            lineTo(18.4f, 21.2f)
            curveTo(18.4f, 21.8f, 17.9f, 22.2f, 17.3f, 22.2f)
            lineTo(3.5f, 22.2f)
            curveTo(2.9f, 22.2f, 2.4f, 21.8f, 2.4f, 21.2f)
            lineTo(2.6f, 18.2f)
            curveTo(2.8f, 16.2f, 4.2f, 14.8f, 6.2f, 14.5f)
            lineTo(6.6f, 13.5f)
            curveTo(5.5f, 12.7f, 4.8f, 11.5f, 4.8f, 10.3f)
            curveTo(4.8f, 7.5f, 6.9f, 5.2f, 10.0f, 5.2f)
            close()
            // Eyes.
            moveTo(8.0f, 9.6f)
            curveTo(8.0f, 9.1f, 8.4f, 8.7f, 8.9f, 8.7f)
            curveTo(9.4f, 8.7f, 9.8f, 9.1f, 9.8f, 9.6f)
            curveTo(9.8f, 10.1f, 9.4f, 10.5f, 8.9f, 10.5f)
            curveTo(8.4f, 10.5f, 8.0f, 10.1f, 8.0f, 9.6f)
            close()
            moveTo(11.0f, 9.6f)
            curveTo(11.0f, 9.1f, 11.4f, 8.7f, 11.9f, 8.7f)
            curveTo(12.4f, 8.7f, 12.8f, 9.1f, 12.8f, 9.6f)
            curveTo(12.8f, 10.1f, 12.4f, 10.5f, 11.9f, 10.5f)
            curveTo(11.4f, 10.5f, 11.0f, 10.1f, 11.0f, 9.6f)
            close()
            // Nose.
            moveTo(9.7f, 11.6f)
            curveTo(9.7f, 11.2f, 10.1f, 10.9f, 10.5f, 10.9f)
            curveTo(10.9f, 10.9f, 11.3f, 11.2f, 11.3f, 11.6f)
            curveTo(11.3f, 12.0f, 10.9f, 12.3f, 10.5f, 12.3f)
            curveTo(10.1f, 12.3f, 9.7f, 12.0f, 9.7f, 11.6f)
            close()
        }
        // Arm up to the phone.
        path(fill = SolidColor(Color.Black)) {
            moveTo(14.4f, 14.8f)
            curveTo(15.6f, 14.4f, 16.6f, 13.4f, 17.2f, 12.0f)
            lineTo(18.6f, 12.6f)
            curveTo(17.8f, 14.6f, 16.4f, 16.0f, 14.8f, 16.6f)
            close()
        }
        // Phone, held up for the selfie.
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            moveTo(17.4f, 3.2f)
            lineTo(21.4f, 3.2f)
            curveTo(22.0f, 3.2f, 22.4f, 3.6f, 22.4f, 4.2f)
            lineTo(22.4f, 12.0f)
            curveTo(22.4f, 12.6f, 22.0f, 13.0f, 21.4f, 13.0f)
            lineTo(17.4f, 13.0f)
            curveTo(16.8f, 13.0f, 16.4f, 12.6f, 16.4f, 12.0f)
            lineTo(16.4f, 4.2f)
            curveTo(16.4f, 3.6f, 16.8f, 3.2f, 17.4f, 3.2f)
            close()
            moveTo(17.6f, 4.6f)
            lineTo(21.2f, 4.6f)
            lineTo(21.2f, 11.2f)
            lineTo(17.6f, 11.2f)
            close()
        }
    }.build()
}
