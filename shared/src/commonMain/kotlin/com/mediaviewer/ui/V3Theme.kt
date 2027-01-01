package com.mediaviewer.ui

import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.ThemeInk
import com.mediaviewer.ui.theme.themeShade
import com.mediaviewer.util.ThemeStore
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
 *  color still shows on a black page (3:1, as a line or as text). */
private const val V3_MIN_LUMINANCE = 0.10f

private fun toLinear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
private fun toSrgb(c: Float): Float = if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1 / 2.4f) - 0.055f

/** [tint] as a solid fill under white text: the color itself, only darkened
 *  (or lifted) as far as it takes to read. Its hue never changes. A theme
 *  can have a shade of its own for everyone's color (what's written on it
 *  follows, see ThemeInk). */
fun v3Fill(tint: Color): Color {
    ThemeStore.current.fill?.let { return themeShade(tint, it) }
    return v3PlainFill(tint)
}

/** What's black in v3: the dock, bars, menus, popups, rows, posts of only
 *  words, whatever isn't picked. A theme can have a shade of [tint] there. */
fun v3Bar(tint: Color): Color = ThemeStore.current.bar?.let { themeShade(tint, it) } ?: Color.Black

/** What's black on something white. On a theme with light bars it's the
 *  page's dark shade, or it would be light on light. */
fun v3Dark(tint: Color): Color = if (ThemeStore.current.bar == null) Color.Black else v3Bar(tint).let { if (it.luminance() < 0.4f) it else v3SpaceColor(tint) }

/** A field or a cell sunk a little into what it's on. Black on black it was
 *  never seen in v3, and on a theme's light bars it would be a gray smear. */
fun sunken(alpha: Float): Color = if (ThemeStore.current.bar != null) Color.Transparent else Color.Black.copy(alpha = alpha)

/** The one that's picked of a few black cells: white, or that dark shade
 *  among light ones. */
fun v3Picked(tint: Color): Color = if (v3Bar(tint).luminance() < 0.4f) Color.White else v3Dark(tint)

/** The same without a theme. */
internal fun v3PlainFill(tint: Color): Color {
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

/*
 * There is one shade of a profile color in v3, [v3Fill]'s: nothing is a
 * lighter, darker or see-through version of it. v2 is full of those, so the
 * code that mixes them goes through these three.
 */

/** v2: [tint] mixed [amount] of the way toward white or black. */
fun shade(tint: Color, toward: Color, amount: Float, alpha: Float = 1f): Color =
    if (!UiToggles.glassLook) v3Fill(tint) else lerp(tint, toward, amount).let { if (alpha == 1f) it else it.copy(alpha = alpha) }

/** v2: words or an icon in a light version of [tint]. v3: white. */
fun shadeText(tint: Color, amount: Float, alpha: Float = 1f): Color =
    if (!UiToggles.glassLook) Color.White.copy(alpha = alpha) else lerp(tint, Color.White, amount).let { if (alpha == 1f) it else it.copy(alpha = alpha) }

/** v2: [tint], see-through. */
fun wash(tint: Color, alpha: Float): Color = if (!UiToggles.glassLook) v3Fill(tint) else tint.copy(alpha = alpha)

/** The solid surface everything on a v3 page is made of. A faint [tint] (how
 *  v2 draws the choices that aren't picked) is black, outlined in the color.
 *  (v4: v2's glass with its outline, in the same shape.) */
fun Modifier.v3Panel(tint: Color, shape: Shape): Modifier =
    if (UiToggles.v4Ui) this.glassPanel(true, tint, shape)
    else if (tint.alpha <= 0.55f) this.clip(shape).background(v3Bar(tint)).border(1.dp, v3Fill(tint), shape)
    else this.clip(shape).background(v3Fill(tint))

/*
 * See-through, in v3, is only ever [v3Glass]: over a picture that should
 * still be seen, under words that must still be read. A third of the picture
 * comes through. The little black under the color keeps a white picture
 * from washing it out, and the words on it have a soft shadow
 * ([v3GlassText]) that holds them up over anything.
 */
fun Modifier.v3Glass(tint: Color, shape: Shape = RectangleShape, edges: GlassEdges = GlassEdges.ALL): Modifier = composed {
    // (v4, over the Timeline's post: real glass, bending the post under it.)
    val under = if (UiToggles.v4Ui) LocalGlassUnder.current else null
    val light = LocalGlassLight.current
    // (Bent glass draws its own line of light, along its curves: not a
    // second, straight one over it.)
    val bends = LiquidGlass.bends
    if (under != null) this.liquidGlassBehind(under, glassTint(tint), shape, edges).then(
        if (edges.across) Modifier.glassBarRim(v3Fill(tint), shape, light, bends) else Modifier.glassRim(v3Fill(tint), shape, if (bends) GlassLight.NONE else light)
    )
    else this.background(Color.Black.copy(alpha = 0.15f), shape).background(v3Fill(tint).copy(alpha = 0.6f), shape)
        // (v4: with v2's outline, and a line of light along its top.)
        .then(if (UiToggles.v4Ui) Modifier.glassRim(v3Fill(tint), shape, light) else Modifier)
}

/** A bar of v3's ([v3Surface]: black), over the Timeline's post: in v4
 *  glass bending the post under it, [edges] being the ones that bend. */
fun Modifier.v3BarGlass(tint: Color, edges: GlassEdges = GlassEdges.TOP): Modifier = composed {
    val under = if (UiToggles.v4Ui) LocalGlassUnder.current else null
    if (under != null) this.liquidGlassBehind(under, glassTint(tint), RectangleShape, edges).then(
        if (edges.across) Modifier.glassBarRim(v3Fill(tint), RectangleShape, LocalGlassLight.current, LiquidGlass.bends)
        else Modifier.glassRim(v3Fill(tint), RectangleShape, if (LiquidGlass.bends) GlassLight.NONE else LocalGlassLight.current)
    )
    else this.v3Surface(tint)
}

/** A link in a post's words: in the post's color (v4, on glass that only
 *  has a little of it), or white where the post is filled with that color
 *  already (v3), underlined either way. */
fun linkInk(tint: Color): Color = if (UiToggles.v4Ui) v3Fill(tint) else Color.White

/** The style of words on [v3Glass]. */
@Composable
fun v3GlassText(): TextStyle = with(LocalDensity.current) {
    // (Dark words, on a theme's light color, need none.)
    if (ThemeInk.on) LocalTextStyle.current else LocalTextStyle.current.copy(shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1.dp.toPx()), 3.dp.toPx()))
}

/** What v3 paints in the color ([filled]: a button, a tile, a picked cell)
 *  or black (a bar, a menu, a popup, a row). v4's are glass: a filled one is
 *  a wash of the color with v2's outline and a line of light along its top,
 *  a black one the bars' shade, see-through, with a little of the color. */
fun Modifier.v3Surface(tint: Color, filled: Boolean = false, shape: Shape = RectangleShape): Modifier =
    if (!UiToggles.v4Ui) this.background(if (filled) v3Fill(tint) else v3Bar(tint), shape)
    else if (filled) this.clip(shape).glassSheen(v3Fill(tint), shape)
    else this.background(v3Bar(tint).copy(alpha = 0.62f), shape).background(v3Fill(tint).copy(alpha = 0.08f), shape)

/** A cell of v3's joined cells (tabs, filters, Sort): the color when it's
 *  [on], black when it isn't. v4's are glass: a wash of the color, stronger
 *  for the one that's on. */
fun v3Cell(on: Boolean, tint: Color): Color =
    if (UiToggles.v4Ui) v3Fill(tint).copy(alpha = if (on) 0.45f else 0.10f) else if (on) v3Fill(tint) else v3Bar(tint)

/** One cell of joined choices (filters, a page's switcher): v2 lightens the
 *  picked one, v3 fills it and leaves the others black. */
fun cellFill(on: Boolean, tint: Color, v2On: Color): Color =
    if (!UiToggles.glassLook) (if (on) v3Fill(tint) else v3Bar(tint)) else if (on) v2On else Color.Transparent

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

/*
 * v3's posts, wherever they're listed: touching each other and the screen's
 * edges, square, with no outline.
 */

/** A gap or corner around posts: none in v3. */
fun postGap(v2: Dp): Dp = if (UiToggles.v3Ui) 0.dp else v2

/** False where text posts aren't next to each other (a playlist's stack,
 *  whose posts have an outline of their own): no lines between them. */
val LocalPostDividers = staticCompositionLocalOf { true }

/** A text post in v3: black, with a line in its author's color under it and
 *  beside it, dividing it from the next one. (Not beside it at the screen's
 *  own edge, where there's nothing to divide.) */
fun Modifier.v3PostFill(tint: Color): Modifier = composed {
    val fill = v3Fill(tint)
    if (!LocalPostDividers.current) return@composed this.background(v3Bar(tint))
    var atEdge by remember { mutableStateOf(false) }
    // (Placed while it was being taken away, in a list going by fast, it isn't
    // attached any more, and asking where it is then crashed.)
    this.onPlaced { if (it.isAttached) atEdge = it.positionInRoot().x + it.size.width >= it.findRootCoordinates().size.width - 1 }
        .background(v3Bar(tint)).drawWithContent {
            drawContent()
            val line = 1.dp.toPx()
            drawRect(fill, topLeft = Offset(0f, size.height - line), size = Size(size.width, line))
            if (!atEdge) drawRect(fill, topLeft = Offset(size.width - line, 0f), size = Size(line, size.height))
        }
}

/** A row of a list that's one per person (the chats, the notifications):
 *  black, from edge to edge, outlined in their color. [strong]: there's
 *  something new in it. */
fun Modifier.v3ListRow(tint: Color, strong: Boolean = false): Modifier =
    // (v4: glass, its outline thicker for something new.)
    if (UiToggles.v4Ui) this.glassPanel(true, tint, RectangleShape).then(if (strong) Modifier.border(2.dp, v3Fill(tint)) else Modifier)
    else this.background(v3Bar(tint)).border(if (strong) 2.dp else 1.dp, v3Fill(tint))

/** A cell of a [PopupSheetSurface], which has the page's own dark shade:
 *  black, and filled with the color once it's picked. [v2]: its look there. */
fun Modifier.popupCell(tint: Color, shape: Shape, on: Boolean = false, v2: Modifier.() -> Modifier): Modifier =
    if (!UiToggles.v3Ui) v2()
    else if (UiToggles.v4Ui) this.glassPanel(true, if (on) tint else tint.copy(alpha = 0.4f), shape)
    else this.clip(shape).background(if (on) v3Fill(tint) else v3Bar(tint))

/** The gap between two such rows. */
val LIST_ROW_GAP = 1.dp

/** The tint for a [LiquidGlassSurface] that is a post itself (a poll, a post
 *  that's quoted; the Timeline's text posts are filled): in v3 black, outlined in the color. */
fun postCardTint(tint: Color): Color = if (UiToggles.v3Ui) tint.copy(alpha = 0f) else tint

/** Room at the end of a page for the bar standing at its bottom. v3 has none. */
fun barRoom(v2: Dp): Dp = if (UiToggles.v3Ui) 0.dp else v2
