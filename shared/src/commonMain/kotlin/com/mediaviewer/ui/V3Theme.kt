package com.mediaviewer.ui

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import com.mediaviewer.util.UiToggles
import kotlin.math.pow

/*
 * v3 UI's colors (UiToggles.v3Ui; the rules are in CLAUDE.md): pages are
 * plain black, and what sits on them is the solid profile color — no
 * gradient, blur, see-through tint or rim. The shared surfaces
 * (LiquidGlassSurface, glassPanel, popupButtonFill, textPostFill, …) draw
 * this themselves in v3, so a screen built from them needs nothing extra.
 */

/** White text on the fill has at least this contrast (WCAG's for large and
 *  bold text and icons is 3). */
private const val V3_CONTRAST = 3.6f
/** Never darker than this (relative luminance), so a near-black profile
 *  color still shows as a button on a black page. */
private const val V3_MIN_LUMINANCE = 0.03f

private fun toLinear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
private fun toSrgb(c: Float): Float = if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1 / 2.4f) - 0.055f

/** [tint] as a solid fill under white text: the color itself, only darkened
 *  (or lifted) as far as it takes to read. Its hue never changes. */
fun v3Fill(tint: Color): Color {
    val r = toLinear(tint.red); val g = toLinear(tint.green); val b = toLinear(tint.blue)
    val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
    val max = 1.05f / V3_CONTRAST - 0.05f
    if (l < 0.002f) return Color(0xFF2E2E33)
    val k = when {
        l > max -> max / l
        l < V3_MIN_LUMINANCE -> V3_MIN_LUMINANCE / l
        else -> return tint.copy(alpha = 1f)
    }
    fun ch(c: Float) = toSrgb((c * k).coerceIn(0f, 1f)).coerceIn(0f, 1f)
    return Color(ch(r), ch(g), ch(b), 1f)
}

/** The solid surface everything on a v3 page is made of. */
fun Modifier.v3Panel(tint: Color, shape: Shape): Modifier = this.clip(shape).background(v3Fill(tint))

/** [tint]'s solid fill in v3, [v2]'s gradient otherwise: for the few places
 *  that paint a gradient of their own. */
fun solidOr(tint: Color, v2: () -> Brush): Brush = if (UiToggles.v3Ui) SolidColor(v3Fill(tint)) else v2()
