package com.mediaviewer.ui.theme

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape as FoundationCircleShape
import androidx.compose.foundation.shape.RoundedCornerShape as FoundationRoundedCornerShape

/*
 * Every rounded corner in Stellar comes from here (the app imports these
 * instead of Compose's own): normally they're exactly Compose's
 * RoundedCornerShape and CircleShape; with Settings → UI Customization →
 * Squared-Off Corners on, every one of them is square — except profile
 * icons and the camera notch bubble, which stay round (see AvatarShape).
 *
 * v3 UI: every corner asked for, whatever its size (a circle included),
 * becomes the same one — the Launchpad buttons' (see [V3Corner]). A corner
 * asked to be square (0) stays square.
 */

typealias RoundedCornerShape = FoundationRoundedCornerShape

private val Square = FoundationRoundedCornerShape(0)
private val squared: Boolean get() = com.mediaviewer.util.UiToggles.squareCorners
private val v3: Boolean get() = com.mediaviewer.util.UiToggles.v3Ui

/** v3's one corner: 12dp, as on a 36dp-tall Launchpad button, and in the
 *  same proportion (a third of the shorter side) on anything smaller, so
 *  small things don't turn into circles. */
private object V3Corner : CornerSize {
    override fun toPx(shapeSize: Size, density: Density): Float =
        minOf(with(density) { 12.dp.toPx() }, shapeSize.minDimension / 3f)
}
private val V3 = FoundationRoundedCornerShape(V3Corner)
private val SquareCorner = CornerSize(0)
private fun v3Corners(topStart: Boolean, topEnd: Boolean, bottomEnd: Boolean, bottomStart: Boolean): RoundedCornerShape =
    FoundationRoundedCornerShape(
        topStart = if (topStart) V3Corner else SquareCorner, topEnd = if (topEnd) V3Corner else SquareCorner,
        bottomEnd = if (bottomEnd) V3Corner else SquareCorner, bottomStart = if (bottomStart) V3Corner else SquareCorner
    )

fun RoundedCornerShape(corner: CornerSize): RoundedCornerShape = if (squared) Square else if (v3) V3 else FoundationRoundedCornerShape(corner)
fun RoundedCornerShape(size: Dp): RoundedCornerShape = if (squared || size.value <= 0f) Square else if (v3) V3 else FoundationRoundedCornerShape(size)
fun RoundedCornerShape(size: Float): RoundedCornerShape = if (squared || size <= 0f) Square else if (v3) V3 else FoundationRoundedCornerShape(size)
fun RoundedCornerShape(percent: Int): RoundedCornerShape = if (squared || percent <= 0) Square else if (v3) V3 else FoundationRoundedCornerShape(percent)
fun RoundedCornerShape(topStart: Dp = 0.dp, topEnd: Dp = 0.dp, bottomEnd: Dp = 0.dp, bottomStart: Dp = 0.dp): RoundedCornerShape =
    if (squared) Square else if (v3) v3Corners(topStart > 0.dp, topEnd > 0.dp, bottomEnd > 0.dp, bottomStart > 0.dp)
    else FoundationRoundedCornerShape(topStart = topStart, topEnd = topEnd, bottomEnd = bottomEnd, bottomStart = bottomStart)
fun RoundedCornerShape(topStart: Float = 0f, topEnd: Float = 0f, bottomEnd: Float = 0f, bottomStart: Float = 0f): RoundedCornerShape =
    if (squared) Square else if (v3) v3Corners(topStart > 0f, topEnd > 0f, bottomEnd > 0f, bottomStart > 0f)
    else FoundationRoundedCornerShape(topStart = topStart, topEnd = topEnd, bottomEnd = bottomEnd, bottomStart = bottomStart)
fun RoundedCornerShape(topStartPercent: Int = 0, topEndPercent: Int = 0, bottomEndPercent: Int = 0, bottomStartPercent: Int = 0): RoundedCornerShape =
    if (squared) Square else if (v3) v3Corners(topStartPercent > 0, topEndPercent > 0, bottomEndPercent > 0, bottomStartPercent > 0)
    else FoundationRoundedCornerShape(
        topStartPercent = topStartPercent, topEndPercent = topEndPercent, bottomEndPercent = bottomEndPercent, bottomStartPercent = bottomStartPercent
    )

/** What's inside an outline [inset] thick drawn along the one corner: as
 *  much less round, so its corners lie against the outline's. */
fun insideOutline(inset: Dp): RoundedCornerShape = if (squared) Square else FoundationRoundedCornerShape(object : CornerSize {
    override fun toPx(shapeSize: Size, density: Density): Float = with(density) {
        val outer = if (v3) minOf(12.dp.toPx(), (shapeSize.minDimension + inset.toPx() * 2) / 3f) else 12.dp.toPx()
        (outer - inset.toPx()).coerceAtLeast(0f)
    }
})

/** A circle — or, with Squared-Off Corners on, a square; in v3, the one corner. */
val CircleShape: RoundedCornerShape get() = if (squared) Square else if (v3) V3 else FoundationCircleShape

/** Always a true circle, even with Squared-Off Corners on: profile icons (unless the
 *  profile chose a square one — see profileIconShape) and the camera
 *  notch bubble. */
val AvatarShape: RoundedCornerShape = FoundationCircleShape
val TrueCircleShape: RoundedCornerShape = FoundationCircleShape

/** A profile's own Square Profile Icon: a slightly rounded square, or
 *  fully square with Squared-Off Corners on. */
val SquareIconShape: RoundedCornerShape get() =
    if (com.mediaviewer.util.UiToggles.squareCorners) Square else if (v3) V3 else FoundationRoundedCornerShape(percent = 24)
