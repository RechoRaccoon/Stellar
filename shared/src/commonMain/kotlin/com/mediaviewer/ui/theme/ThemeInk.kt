package com.mediaviewer.ui.theme

import androidx.compose.foundation.background as composeBackground
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.traverseAncestors
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import com.mediaviewer.util.ThemeShade
import com.mediaviewer.util.ThemeStore
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Words and icons on a theme's colors.
 *
 * All of v3 is written in white, because its one shade of a color is always
 * dark enough for it. A theme's needn't be (Babyfur's is a pastel), so while
 * it has shades of its own, whatever is written looks for what it's lying on
 * (the nearest thing around it with a [background]) as it's drawn, and is
 * turned dark, in that color's own hue, where it couldn't be read. Nobody
 * making a theme, or a page, has to think about it.
 *
 * That takes [background], Text and Icon being this package's own, as
 * RoundedCornerShape and tween already are. Without such a theme they're just
 * Compose's, with nothing added.
 */
object ThemeInk {
    val on: Boolean get() = ThemeStore.current.let { it.fill != null || it.page != null || it.bar != null }

    /** The color of the page on screen (see SpaceSky), for what isn't lying on anything else. */
    internal var page by mutableStateOf<Color?>(null)

    /** Less than this and it can't be read (v3's own is never under 3.6). */
    private const val READABLE = 2.4f

    /** [color], or what to write with instead when it's on [under]. */
    fun on(under: Color, color: Color): Color {
        if (color.alpha == 0f) return color
        val a = luminance(under); val b = luminance(color)
        if ((max(a, b) + 0.05f) / (min(a, b) + 0.05f) >= READABLE) return color
        if (a < 0.2f) return Color.White.copy(alpha = color.alpha)
        val it = toLch(under)
        val hue = if (it[1] > 0.02f) it else toLch(color)
        // (Over a picture it has to be read on whatever comes through, too.)
        val seeThrough = under.alpha < 0.95f
        return fromLch(if (seeThrough) 0.2f else 0.34f, if (hue[1] > 0.02f) 0.085f else 0f, hue[2]).copy(alpha = if (seeThrough) 1f else max(color.alpha, 0.55f))
    }
}

// ── What's under it ──

private const val SURFACE = "stellar.surface"

private class SurfaceNode(color: Color) : Modifier.Node(), TraversableNode {
    override val traverseKey: Any get() = SURFACE
    // (State: what's written on it is drawn again when it changes.)
    var color by mutableStateOf(color)
}

private data class SurfaceElement(val color: Color) : ModifierNodeElement<SurfaceNode>() {
    override fun create() = SurfaceNode(color)
    override fun update(node: SurfaceNode) { node.color = color }
}

/** Says that what's inside lies on [color], for something that paints it itself. */
fun Modifier.surface(color: Color): Modifier = if (color.alpha >= 0.4f && ThemeInk.on) this.then(SurfaceElement(color)) else this

/** Compose's background. */
fun Modifier.background(color: Color, shape: Shape = RectangleShape): Modifier = this.composeBackground(color, shape).surface(color)

fun Modifier.background(brush: Brush, shape: Shape = RectangleShape, alpha: Float = 1f): Modifier =
    this.composeBackground(brush, shape, alpha).let { if (brush is SolidColor && alpha == 1f) it.surface(brush.value) else it }

/** Finds what it's lying on. */
internal class InkNode(ink: Ink) : Modifier.Node() {
    var ink: Ink = ink
        set(value) { field.node = null; field = value; if (isAttached) value.node = this }
    override fun onAttach() { ink.node = this }
    override fun onDetach() { ink.node = null }
    fun under(): Color? {
        if (!isAttached) return null
        var found: Color? = null
        traverseAncestors(SURFACE) { found = (it as SurfaceNode).color; false }
        return found
    }
}

internal data class InkElement(val ink: Ink) : ModifierNodeElement<InkNode>() {
    override fun create() = InkNode(ink)
    override fun update(node: InkNode) { node.ink = ink }
}

/** One text's or icon's: its color where it is, asked for as it's drawn. */
class Ink internal constructor() {
    internal var node: InkNode? = null
    internal fun under(): Color? = node?.under() ?: ThemeInk.page
    fun of(color: Color): Color = under()?.let { ThemeInk.on(it, color) } ?: color
}

@Composable
fun rememberInk(): Ink = remember { Ink() }

/** Goes last on what's drawn with [ink]. */
fun Modifier.ink(ink: Ink): Modifier = this.then(InkElement(ink))

/** The color of what's typed in a field, which can only be given ahead of
 *  drawing it: found as the field is first drawn, and again when what it lies
 *  on changes. The modifier goes on the field. */
@Composable
internal fun fieldInk(wanted: Color): Pair<Color, Modifier> {
    if (!ThemeInk.on || wanted == Color.Unspecified) return wanted to Modifier
    val ink = rememberInk()
    var now by remember(wanted) { mutableStateOf(wanted) }
    return now to Modifier.ink(ink).drawBehind { ink.of(wanted).let { if (it != now) now = it } }
}

/** [text] with the colors of its own parts as they can be read on what it
 *  lies on, found as it's first drawn (see [fieldInk]). */
@Composable
private fun partsInk(text: AnnotatedString, ink: Ink): Pair<AnnotatedString, Modifier> {
    if (text.spanStyles.none { it.item.color != Color.Unspecified }) return text to Modifier
    var under by remember { mutableStateOf<Color?>(null) }
    val now = remember(text, under) {
        val on = under ?: return@remember text
        text.mapAnnotations { part ->
            val style = part.item as? SpanStyle
            if (style == null || style.color == Color.Unspecified) part
            else AnnotatedString.Range(style.copy(color = ThemeInk.on(on, style.color)), part.start, part.end, part.tag)
        }
    }
    return now to Modifier.drawBehind { ink.under().let { if (it != under) under = it } }
}

/** material3's, for something being waited for. */
@Composable
fun CircularProgressIndicator(modifier: Modifier = Modifier, color: Color = Color.White, strokeWidth: Dp = 4.dp) {
    val (now, under) = fieldInk(color)
    androidx.compose.material3.CircularProgressIndicator(modifier.then(under), now, strokeWidth)
}

// ── Text ──

/** material3's Text, for words that aren't the app's own (names, posts). */
@Composable
fun PlainText(
    text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null, fontWeight: FontWeight? = null, fontFamily: FontFamily? = null, letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null, textAlign: TextAlign? = null, lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true, maxLines: Int = Int.MAX_VALUE, minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null, style: TextStyle = LocalTextStyle.current
) {
    if (!ThemeInk.on) {
        androidx.compose.material3.Text(
            text, modifier, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration,
            textAlign, lineHeight, overflow, softWrap, maxLines, minLines, onTextLayout, style
        )
        return
    }
    val ink = rememberInk()
    val wanted = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    BasicText(
        text, modifier.ink(ink),
        style.merge(wanted, fontSize, fontWeight, fontStyle, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign ?: TextAlign.Unspecified, lineHeight = lineHeight),
        onTextLayout, overflow, softWrap, maxLines, minLines, ColorProducer { ink.of(wanted) }
    )
}

@Composable
fun PlainText(
    text: AnnotatedString, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null, fontWeight: FontWeight? = null, fontFamily: FontFamily? = null, letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null, textAlign: TextAlign? = null, lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true, maxLines: Int = Int.MAX_VALUE, minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(), onTextLayout: (TextLayoutResult) -> Unit = {}, style: TextStyle = LocalTextStyle.current
) {
    if (!ThemeInk.on) {
        androidx.compose.material3.Text(
            text, modifier, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration,
            textAlign, lineHeight, overflow, softWrap, maxLines, minLines, inlineContent, onTextLayout, style
        )
        return
    }
    val ink = rememberInk()
    val wanted = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val (parts, under) = partsInk(text, ink)
    BasicText(
        parts, modifier.ink(ink).then(under),
        style.merge(wanted, fontSize, fontWeight, fontStyle, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign ?: TextAlign.Unspecified, lineHeight = lineHeight),
        onTextLayout, overflow, softWrap, maxLines, minLines, inlineContent, ColorProducer { ink.of(wanted) }
    )
}

// ── A color's shades (OKLCH: as light and as strong as they look, whatever the hue) ──

private const val STRONGEST = 0.25f

private class Shaded(val tint: Color, val shade: ThemeShade, val color: Color)
/** The last ones worked out: a page asks for the same few again and again. */
private val shaded = arrayOfNulls<Shaded>(64)

/** [tint] as strong and as light as a theme has it, its hue kept. A gray stays gray. */
fun themeShade(tint: Color, shade: ThemeShade): Color {
    val at = (tint.hashCode() * 31 + shade.hashCode()).let { (it xor (it ushr 16)) and 63 }
    shaded[at]?.let { if (it.tint == tint && it.shade == shade) return it.color }
    return shadeOfHue(tint, shade).also { shaded[at] = Shaded(tint, shade, it) }
}

private fun shadeOfHue(tint: Color, shade: ThemeShade): Color {
    val c = toLch(tint)
    // (Its own shade again comes out the same: a color can come through here twice.)
    val color = shade.vivid * STRONGEST * (c[1] / 0.02f).coerceIn(0f, 1f)
    return fromLch(shade.light, color, c[2])
}

/** How strong and how light [color] is, as a theme says it. */
fun shadeOf(color: Color): ThemeShade = toLch(color).let { ThemeShade((it[1] / STRONGEST).coerceIn(0f, 1f), it[0].coerceIn(0f, 1f)) }

private fun linear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
private fun srgb(c: Float): Float = if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1 / 2.4f) - 0.055f
private fun luminance(c: Color): Float = 0.2126f * linear(c.red) + 0.7152f * linear(c.green) + 0.0722f * linear(c.blue)

private fun toLch(color: Color): FloatArray {
    val r = linear(color.red); val g = linear(color.green); val b = linear(color.blue)
    val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
    val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
    val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
    val x = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
    val y = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s
    return floatArrayOf(0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s, hypot(x, y), atan2(y, x))
}

private fun fromLch(light: Float, strong: Float, hue: Float): Color {
    fun at(c: Float): FloatArray {
        val x = c * cos(hue); val y = c * sin(hue)
        val l = (light + 0.3963377774f * x + 0.2158037573f * y).pow(3)
        val m = (light - 0.1055613458f * x - 0.0638541728f * y).pow(3)
        val s = (light - 0.0894841775f * x - 1.2914855480f * y).pow(3)
        return floatArrayOf(
            4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s, -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s,
            -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s
        )
    }
    // As strong as a screen can show it, this light.
    var rgb = at(strong)
    if (rgb.any { it < -0.002f || it > 1.002f }) {
        var low = 0f; var high = strong
        repeat(9) { val mid = (low + high) / 2; if (at(mid).any { it < -0.002f || it > 1.002f }) high = mid else low = mid }
        rgb = at(low)
    }
    fun ch(v: Float) = srgb(v.coerceIn(0f, 1f)).coerceIn(0f, 1f)
    return Color(ch(rgb[0]), ch(rgb[1]), ch(rgb[2]))
}
