package com.mediaviewer.ui

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.mediaviewer.ui.theme.RoundedCornerShape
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

/** The same color, darker: a choice that isn't the picked one (a tab, a
 *  filter chip), beside the picked one's full [v3Fill]. */
fun v3Quiet(tint: Color): Color = lerp(Color.Black, v3Fill(tint), 0.42f)

/** The solid surface everything on a v3 page is made of. A faint [tint] (how
 *  v2 draws the choices that aren't picked) is the darker [v3Quiet]. */
fun Modifier.v3Panel(tint: Color, shape: Shape): Modifier =
    this.clip(shape).background(if (tint.alpha <= 0.55f) v3Quiet(tint) else v3Fill(tint))

/** One cell of joined choices (filters, a page's switcher): v2 lightens the
 *  picked one, v3 fills it and leaves the others dark. */
fun cellFill(on: Boolean, tint: Color, v2On: Color): Color =
    if (UiToggles.v3Ui) (if (on) v3Fill(tint) else v3Quiet(tint)) else if (on) v2On else Color.Transparent

/*
 * Icons that light up when they're on (liked, saved, reposted…). On v3's
 * solid bars the color itself wouldn't show, so the icon is in the color on
 * a white cell instead. Give both the icon's own tint: white means off.
 */
private fun lit(tint: Color) = UiToggles.v3Ui && tint.copy(alpha = 1f) != Color.White
fun Modifier.v3LitCell(tint: Color): Modifier = if (lit(tint)) this.background(Color.White, RoundedCornerShape(12.dp)) else this
fun v3LitIcon(tint: Color): Color = if (lit(tint)) v3Fill(tint) else tint

/** [tint]'s solid fill in v3, [v2]'s gradient otherwise: for the few places
 *  that paint a gradient of their own. */
fun solidOr(tint: Color, v2: () -> Brush): Brush = if (UiToggles.v3Ui) SolidColor(v3Fill(tint)) else v2()
