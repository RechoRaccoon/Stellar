package com.mediaviewer.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mediaviewer.util.ThemeStore
import kotlin.math.min
import kotlin.math.roundToInt

/** A theme's icons are drawn this much bigger than the plain ones they take
 *  the place of, around the same middle: they're pictures, not symbols. */
private const val BIGGER = 1.3f

/** What shows if it's on in some other way (a cell behind it): its "off"
 *  picture (an outlined heart) isn't faded then. */
val LocalIconAlwaysLit = compositionLocalOf { false }

/** The theme the app is wearing has a picture of its own for [icon]. */
fun hasThemeIcon(icon: ImageVector): Boolean = ThemeStore.icons?.let { all -> ThemeStore.slot(icon.name)?.let { all.find(it) } } != null

/**
 * material3's Icon, or the theme's own picture for it. Import this one, never
 * Compose's: that's all it takes for an icon to follow the theme.
 */
@Composable
fun Icon(imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val icons = ThemeStore.icons
    val at = icons?.let { all -> ThemeStore.slot(imageVector.name)?.let { all.find(it) } }
    if (icons != null && at != null) {
        val off = (imageVector.name.startsWith("Outlined.") || imageVector.name.endsWith("Border")) && !LocalIconAlwaysLit.current
        ThemePicture(icons, at, contentDescription, modifier, tint.alpha * if (off) 0.5f else 1f)
        return
    }
    if (!ThemeInk.on) {
        androidx.compose.material3.Icon(imageVector, contentDescription, modifier, tint)
        return
    }
    // (Drawn by hand so its color can be asked for as it's drawn.)
    val ink = rememberInk()
    val painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(imageVector)
    val said = if (contentDescription == null) Modifier else Modifier.semantics { this.contentDescription = contentDescription; role = Role.Image }
    Box(modifier.size(24.dp).then(said).ink(ink).drawBehind {
        val color = ink.of(tint)
        with(painter) { draw(size, color.alpha, ColorFilter.tint(color.copy(alpha = 1f))) }
    })
}

@Composable
fun Icon(painter: Painter, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val (color, under) = fieldInk(tint)
    androidx.compose.material3.Icon(painter, contentDescription, modifier.then(under), color)
}

@Composable
fun Icon(bitmap: ImageBitmap, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val (color, under) = fieldInk(tint)
    androidx.compose.material3.Icon(bitmap, contentDescription, modifier.then(under), color)
}

@Composable
private fun ThemePicture(icons: ThemeStore.Icons, at: IntOffset, contentDescription: String?, modifier: Modifier, alpha: Float) {
    val said = if (contentDescription == null) Modifier else Modifier.semantics { this.contentDescription = contentDescription; role = Role.Image }
    Box(modifier.size(24.dp).then(said).drawBehind {
        val side = (min(size.width, size.height) * BIGGER).roundToInt()
        drawImage(
            icons.sheet, srcOffset = at, srcSize = IntSize(ThemeStore.CELL, ThemeStore.CELL),
            dstOffset = IntOffset(((size.width - side) / 2).roundToInt(), ((size.height - side) / 2).roundToInt()), dstSize = IntSize(side, side),
            alpha = alpha, filterQuality = FilterQuality.Medium
        )
    })
}
