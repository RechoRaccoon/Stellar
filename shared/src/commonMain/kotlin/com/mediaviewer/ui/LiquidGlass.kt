package com.mediaviewer.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.setOutline
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.mediaviewer.util.UiToggles

/*
 * v4's glass (UiToggles.v4Ui).
 *
 * v2's glass drew the whole recorded page again for every panel, magnified,
 * blurred it with a big radius, laid three more see-through layers over it,
 * and wrote each panel's place on screen into state every frame, so a page
 * being scrolled was composed again for every panel on it. That's what made
 * it slow.
 *
 * Here a panel over something ([liquidGlass]) is one layer, with one effect:
 * what's under it (blurred a little, if [LiquidGlass.blur] asks), then one small shader that bends it at the
 * edges like a lens, parts its colors a little there, tints it, lifts its
 * colors and draws a line of light along the top. The shader is made once
 * for the whole app. Where the panel is, is read while it's drawn, never kept
 * in state. The blur itself is the platform's own (Android's and Skia's
 * shrink the picture before blurring it, so a soft blur costs little).
 *
 * A panel lying on a plain page ([glassSheen]) has nothing under it worth
 * bending: it's the wash of its color with v2's outline and that line of
 * light, and draws no picture at all.
 *
 * Where the shader can't run (Android before 13, the web, Performance Mode)
 * the same panel is frosted instead: blurred and tinted, not bent.
 */
object LiquidGlass {
    /** The shader, AGSL and SkSL alike (AGSL is a part of SkSL). */
    const val SHADER = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float edge;
uniform float strength;
uniform float4 tint;
uniform float dim;
uniform float edges;
uniform float light;
float sd(float2 p, float2 b, float r) { float2 q = abs(p) - b + r; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; }
float dot2(float2 v) { return dot(v, v); }
// (A heart, its tip at the bottom: Inigo Quilez's.)
float sdHeart(float2 p) {
    p.x = abs(p.x);
    if (p.y + p.x > 1.0) return sqrt(dot2(p - float2(0.25, 0.75))) - 0.35355;
    return sqrt(min(dot2(p - float2(0.0, 1.0)), dot2(p - 0.5 * max(p.x + p.y, 0.0)))) * sign(p.x - p.y);
}
// (The like heart, 30: [edge] is its size, [radius] how much of its face is
// turned toward you, in pixels from its middle.)
float heartAt(float2 xy) {
    float2 c = size * 0.5;
    float2 q = float2((xy.x - c.x) / (edge * radius), (c.y - xy.y) / edge + 0.55);
    return sdHeart(q) * edge;
}
half4 main(float2 xy) {
    if (edges > 29.5) {
        float hd = heartAt(xy);
        float a = clamp(0.5 - hd, 0.0, 1.0);
        if (a <= 0.0) return half4(0.0);
        float2 hn = normalize(float2(heartAt(xy + float2(1.0, 0.0)) - heartAt(xy - float2(1.0, 0.0)),
                                     heartAt(xy + float2(0.0, 1.0)) - heartAt(xy - float2(0.0, 1.0))) + 0.00001);
        // Thick glass: bent most at its edges, a little all through.
        float ht = clamp(1.0 + hd / (edge * 0.55), 0.0, 1.0);
        float2 hoff = -hn * (ht * ht * strength) - (xy - size * 0.5) * 0.12;
        half3 hc = half3(content.eval(xy + hoff * 1.12).r, content.eval(xy + hoff).g, content.eval(xy + hoff * 0.88).b);
        half hl = dot(hc, half3(0.299, 0.587, 0.114));
        hc = mix(half3(hl), hc, 1.2) * half(dim);
        hc = mix(hc, half3(tint.rgb), half(tint.a));
        // Lit along its top left, deeper along its bottom right.
        float hband = smoothstep(edge * 0.16, 0.0, -hd);
        hc += half3(hband * max(-hn.y * 0.8 - hn.x * 0.4, 0.0) * 0.7);
        hc *= half(1.0 - hband * max(hn.y, 0.0) * 0.35);
        // And a shine on its upper left lobe, where the light is.
        float2 shine = (xy - size * 0.5) / edge - float2(-0.28 * radius, -0.38);
        hc += half3(smoothstep(0.16, 0.0, length(float2(shine.x / max(radius, 0.2), shine.y))) * 0.35);
        return half4(hc * half(a), half(a));
    }
    float2 c = size * 0.5;
    float2 p = xy - c;
    float d = sd(p, c, radius);
    float2 n = normalize(float2(sd(p + float2(1.0, 0.0), c, radius) - sd(p - float2(1.0, 0.0), c, radius),
                                sd(p + float2(0.0, 1.0), c, radius) - sd(p - float2(0.0, 1.0), c, radius)) + 0.00001);
    // (A column of buttons at the screen's edge, 10 and up: only the edges
    // it says bend, 1 its left and 2 its top. Its right is the screen's
    // edge, and where two meet is one piece of glass, not two.)
    if (edges > 9.5) {
        float m = edges - 10.0;
        bool bl = mod(m, 2.0) > 0.5;
        bool bt = mod(floor(m / 2.0), 2.0) > 0.5;
        float best = 1.0e9;
        n = float2(0.0, -1.0);
        if (bl && xy.x < best) { best = xy.x; n = float2(-1.0, 0.0); }
        if (bt && xy.y < best) { best = xy.y; n = float2(0.0, -1.0); }
        d = -best;
        // (Its one rounded corner, where both bend, along the curve.)
        if (bl && bt && radius > 0.0 && xy.x < radius && xy.y < radius) {
            float2 v = xy - float2(radius, radius);
            d = length(v) - radius;
            n = normalize(v + 0.00001);
        }
    }
    // (From one side of the screen to the other, its sides aren't glass's
    // edges: only its top (1, the dock), or its top and bottom (2).)
    else if (edges > 0.5) {
        if (edges < 1.5 || xy.y < c.y) { d = -xy.y; n = float2(0.0, -1.0); }
        else { d = xy.y - size.y; n = float2(0.0, 1.0); }
    }
    float t = clamp(1.0 + d / edge, 0.0, 1.0);
    float2 off = -n * (t * t * t * strength);
    half3 col = half3(content.eval(xy + off * 1.1).r, content.eval(xy + off).g, content.eval(xy + off * 0.9).b);
    half l = dot(col, half3(0.299, 0.587, 0.114));
    col = mix(half3(l), col, 1.15) * half(dim);
    col = mix(col, half3(tint.rgb), half(tint.a));
    float rim = smoothstep(edge * 0.3, 0.0, -d) * max(-n.y * light, 0.0);
    col += half3(rim * 0.45);
    return half4(col, 1.0);
}
"""

    /** How soft what's under it is: 0 is clear glass, which only bends and
     *  tints it, and costs the least by far (the blur is nearly all of what
     *  glass costs to draw). */
    val blur: androidx.compose.ui.unit.Dp get() = blurOverride ?: UiToggles.GLASS_BLURS[UiToggles.glassBlur].dp
    /** (For measuring: a blur in place of the setting's.) */
    var blurOverride by androidx.compose.runtime.mutableStateOf<androidx.compose.ui.unit.Dp?>(null)
    /** How far in from the edge it bends, and how far. */
    val EDGE = 18.dp
    val BEND = 20.dp
    /** How much of the color is laid over it, and how much darker it is, so
     *  white words on it can always be read. */
    const val TINT = 0.22f
    const val DIM = 0.78f

    /** How much of it is drawn: 2 bent, 1 frosted (blurred, not bent), 0 only
     *  its sheen. (For measuring what each costs.) */
    var quality by androidx.compose.runtime.mutableIntStateOf(2)

    /** Bent glass (the shader) can run here. */
    val bends: Boolean get() = quality >= 2 && LiteGlass.LIVE && liquidShaderSupported()

    /** Counted by the benchmark: glass layers drawn since it last looked. */
    var drawn = 0

    /** The backdrops being recorded right now. Glass inside one of them can't
     *  show it (it would be drawing itself), so it's frosted instead. */
    internal val recording = HashSet<androidx.compose.ui.graphics.layer.GraphicsLayer>()

    /** How many times each backdrop has been recorded (v4): glass reads it
     *  while it's drawn, so it's drawn again whenever what's under it is.
     *  Glass that wasn't drawn along with its backdrop (the comments, over a
     *  post) showed whatever was there the first time, or nothing, and never
     *  changed. */
    private val versions = HashMap<androidx.compose.ui.graphics.layer.GraphicsLayer, androidx.compose.runtime.MutableIntState>()

    internal fun versionOf(layer: androidx.compose.ui.graphics.layer.GraphicsLayer): androidx.compose.runtime.MutableIntState =
        versions.getOrPut(layer) {
            // (Those of pages that are gone go with them.)
            if (versions.size > 48) versions.keys.filter { it.isReleased }.forEach { versions.remove(it) }
            androidx.compose.runtime.mutableIntStateOf(0)
        }

    /** [layer] was just recorded again. */
    internal fun recorded(layer: androidx.compose.ui.graphics.layer.GraphicsLayer) {
        val state = versions[layer] ?: return
        // (Glass drawing this backdrop again has it recorded again once more,
        // with nothing new in it: that echo isn't passed on, or the two set
        // each other off on every frame for as long as the page was open, and
        // the phone worked the whole time. Something that really moves is
        // still passed on, every other frame at worst.)
        if (layer in echoes) { echoes -= layer; return }
        echoes += layer
        state.intValue++
    }
    private val echoes = HashSet<androidx.compose.ui.graphics.layer.GraphicsLayer>()

    /** The backdrops a piece of glass has been drawn inside of (while they
     *  were being recorded): it's part of those pages, drawn again with them,
     *  so it mustn't also be drawn again *because* they were recorded. Doing
     *  both, the two set each other off on every frame for as long as the
     *  page was open, and the phone worked the whole time. */
    internal class Nesting { val in_ = HashSet<androidx.compose.ui.graphics.layer.GraphicsLayer>() }
}

/** Which edges of a glass panel bend what's under them. One from one side of
 *  the screen to the other has no sides of its own. */
enum class GlassEdges(internal val code: Float) {
    ALL(0f),
    /** Only its top: it lies along the screen's bottom (the dock). */
    TOP(1f),
    /** Its top and bottom (a bar across the screen). */
    TOP_AND_BOTTOM(2f),
    /** None at all: it goes on from another panel of glass just above it
     *  (the room under a message box, down to the screen's bottom). */
    NONE(10f),
    /** One of a column of buttons at the screen's right edge: only its left. */
    COLUMN(11f),
    /** The top one of them: its left and its top (and the corner between). */
    COLUMN_TOP(13f),
    /** Not a panel: the like heart, glass all through (see LikeHeart). */
    HEART(30f);

    /** From one side of the screen to the other: a bar, with no sides of its own. */
    internal val across: Boolean get() = this == TOP || this == TOP_AND_BOTTOM
}

/** Where the line of light along a glass panel's edge is: where it meets
 *  the page, never where it meets the screen's own edge (a bar at the top
 *  has it at its bottom) or another panel (a column of buttons has it only
 *  on the top one). */
enum class GlassLight(internal val code: Float) {
    TOP(1f), BOTTOM(-1f), NONE(0f)
}

/** Which panels below have their light where: the default, unless they're
 *  told otherwise (see [GlassLight]). */
val LocalGlassLight = androidx.compose.runtime.staticCompositionLocalOf { GlassLight.TOP }

/** A panel whose place on screen is worked out by whoever lays it out (a
 *  button turning around on itself, whose own place goes wherever the turn
 *  takes it): glass under it shows what's at this place instead. */
val LocalGlassAt = androidx.compose.runtime.staticCompositionLocalOf<(() -> Offset)?> { null }

/** The shader's effect, for a layer [width] × [height] with [corner] corners.
 *  [blur] is the soft blur under it, in pixels. Null where it can't run. */
internal expect fun liquidGlassEffect(
    width: Float, height: Float, corner: Float, edge: Float, bend: Float,
    tint: Color, tintAlpha: Float, dim: Float, blur: Float, edges: GlassEdges, light: GlassLight = GlassLight.TOP
): RenderEffect?

/** Whether [liquidGlassEffect] can be made on this device. */
internal expect fun liquidShaderSupported(): Boolean

/**
 * v4's glass over something: what's in [backdrop] under it, bent, tinted and
 * lit (see [LiquidGlass]). The lens follows [shape]'s corner (v4's shapes
 * are square or have the one corner). [edges]: which of its edges bend.
 */
fun Modifier.liquidGlass(
    backdrop: GlassBackdrop, tint: Color, shape: Shape = RectangleShape, edges: GlassEdges = GlassEdges.ALL,
    /** Clear as a soap bubble: no tint and nothing made darker, only bent. */
    clear: Boolean = false
): Modifier = composed {
    // (Where it is, read while drawing: kept in state, a page being scrolled
    // was composed again for every panel on it, every frame.)
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val bends = LiquidGlass.bends
    val light = LocalGlassLight.current
    val moved = rememberMoved()
    val nesting = remember { LiquidGlass.Nesting() }
    this.onPlaced { place[0] = it }.noteMoves(moved)
        .graphicsLayer {
            LiquidGlass.drawn++
            val blur = LiquidGlass.blur.toPx()
            val corner = (shape.createOutline(size, androidx.compose.ui.unit.LayoutDirection.Ltr, this) as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
            renderEffect = if (bends) liquidGlassEffect(
                size.width, size.height, corner, LiquidGlass.EDGE.toPx(), LiquidGlass.BEND.toPx(),
                tint, if (clear) 0f else LiquidGlass.TINT, if (clear) 1f else LiquidGlass.DIM, blur, edges, light
            ) else if (LiteGlass.LIVE && LiquidGlass.quality >= 1) androidx.compose.ui.graphics.BlurEffect(maxOf(blur, 2.dp.toPx()) * 3f, maxOf(blur, 2.dp.toPx()) * 3f, androidx.compose.ui.graphics.TileMode.Clamp)
            else null
            this.shape = shape
            clip = true
        }
        .drawBehind {
            // (Drawn again when it's moved without anything else changing:
            // sliding in, it kept what was under where it started.)
            moved.intValue
            val at = place[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
            val delta = at - backdrop.originInRoot()
            val inside = backdrop.layer in LiquidGlass.recording
            // (Drawn again whenever its backdrop is: not from inside it, which
            // would record it again, and again.)
            if (inside) nesting.in_ += backdrop.layer
            if (!inside && com.mediaviewer.util.UiToggles.v4Ui && backdrop.layer !in nesting.in_) LiquidGlass.versionOf(backdrop.layer).intValue
            // (Only what's under it: the rest of the page, drawn too, was blurred
            // along with it.)
            if (!inside) clipRect { translate(-delta.x, -delta.y) { if (!backdrop.layer.isReleased) drawLayer(backdrop.layer) } }
            // (Frosted, where it can't bend: the shader's tint and dimming by hand.)
            if ((!bends || inside) && !clear) {
                drawRect(Color.Black.copy(alpha = 1f - LiquidGlass.DIM))
                drawRect(tint.copy(alpha = LiquidGlass.TINT))
            }
        }
}

@androidx.compose.runtime.Composable
private fun rememberMoved() = remember { androidx.compose.runtime.mutableIntStateOf(0) }

/** Counts up whenever it's somewhere else on the screen (read while drawing:
 *  only its drawing is done again, nothing is composed). */
private fun Modifier.noteMoves(moved: androidx.compose.runtime.MutableIntState): Modifier = composed {
    val last = remember { arrayOf(Offset.Unspecified) }
    this.onGloballyPositioned { val at = it.positionInRoot(); if (at != last[0]) { last[0] = at; moved.intValue++ } }
}

/** A bar across the screen ([GlassEdges.across]): no outline at its sides
 *  or along the screen's edge, only along the edge where it meets the page
 *  ([light]: the line of light there too, unless the shader [bends] and draws
 *  its own). */
fun Modifier.glassBarRim(tint: Color, shape: Shape, light: GlassLight, bends: Boolean): Modifier =
    if (light == GlassLight.NONE) this else this.drawWithContent {
        drawContent()
        val outline = shape.createOutline(size, layoutDirection, this)
        val line = 1.dp.toPx()
        // (Its corner there too, if it has one: 12dp, as v3's.)
        val band = maxOf(12.dp.toPx(), line * 2)
        val top = if (light == GlassLight.TOP) 0f else size.height - band
        clipRect(0f, top, size.width, top + band) {
            drawOutline(outline, tint.copy(alpha = 0.85f), style = Stroke(line))
            if (!bends) glassLightLine(outline, line, light)
        }
    }

/** v2's outline in [tint] and a line of light along the top, on what's see-through already. */
fun Modifier.glassRim(tint: Color, shape: Shape, light: GlassLight = GlassLight.TOP): Modifier =
    this.drawWithContent {
        drawContent()
        val outline = shape.createOutline(size, layoutDirection, this)
        val line = 1.dp.toPx()
        drawOutline(outline, tint.copy(alpha = 0.85f), style = Stroke(line))
        glassLightLine(outline, line, light)
    }

/** The line of light along the [light] edge of [outline], gone by its middle. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.glassLightLine(outline: Outline, line: Float, light: GlassLight) {
    if (light == GlassLight.NONE) return
    val brush = if (light == GlassLight.TOP) Brush.verticalGradient(0f to Color.White.copy(alpha = 0.35f), 0.5f to Color.Transparent)
        else Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.White.copy(alpha = 0.35f))
    drawOutline(outline, brush, style = Stroke(line))
}

/**
 * v4's glass on a plain page: the wash of [tint] with v2's outline, and a
 * line of light along its top. Nothing under it is drawn again.
 */
fun Modifier.glassSheen(tint: Color, shape: Shape, rim: Boolean = true, light: GlassLight = GlassLight.TOP): Modifier =
    this.drawWithContent {
        val outline = shape.createOutline(size, layoutDirection, this)
        drawOutline(outline, Brush.verticalGradient(listOf(tint.copy(alpha = tint.alpha * 0.30f), tint.copy(alpha = tint.alpha * 0.14f))))
        if (rim) {
            val line = 1.dp.toPx()
            drawOutline(outline, tint.copy(alpha = 0.85f * tint.alpha.coerceAtLeast(0.6f)), style = Stroke(line))
            // (The light: brightest along the top, gone by the middle.)
            glassLightLine(outline, line, light)
        }
        drawContent()
    }

/** v4: the picture under what lies over it, for [v3Glass] and [v3BarGlass]
 *  there to bend (the Timeline's post, under its bars and buttons, and under
 *  the comments). None: they're v3's see-through fill. */
val LocalGlassUnder = androidx.compose.runtime.staticCompositionLocalOf<GlassBackdrop?> { null }

/**
 * [liquidGlass] as a modifier on the panel itself: the glass is drawn into a
 * layer of its own under the panel's content, so its words and icons are
 * never bent, and nothing has to be moved into a box of its own for it.
 */
fun Modifier.liquidGlassBehind(backdrop: GlassBackdrop, tint: Color, shape: Shape = RectangleShape, edges: GlassEdges = GlassEdges.ALL): Modifier = composed {
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val bends = LiquidGlass.bends
    val light = LocalGlassLight.current
    val givenAt = LocalGlassAt.current
    val moved = rememberMoved()
    val nesting = remember { LiquidGlass.Nesting() }
    this.onPlaced { place[0] = it }.noteMoves(moved).drawWithCache {
        val glass = obtainGraphicsLayer()
        val outline = shape.createOutline(size, layoutDirection, this)
        // (The lens has one corner for all four: the biggest one the shape has.)
        val corner = (outline as? Outline.Rounded)?.roundRect?.let {
            maxOf(it.topLeftCornerRadius.x, it.topRightCornerRadius.x, it.bottomLeftCornerRadius.x, it.bottomRightCornerRadius.x)
        } ?: 0f
        onDrawWithContent {
            // (A post on its way in or out: what it samples isn't drawn where it
            // is meanwhile (it's flying), so glass there showed nothing, dark
            // and solid. Till it lands, it's clear, the flying picture behind it.)
            // (A post on its way in or out isn't drawn where it is meanwhile:
            // the glass bends the flying cards instead, as they are each frame.)
            // (Read, so it's drawn again as a flight starts, on each of its frames,
            // and as it ends: drawn once before it, with the post it bends not
            // drawn meanwhile, the Timeline's bars stayed solid till it landed.)
            val flyingNow = StackFlight.flying.isNotEmpty()
            if (flyingNow) StackFlight.moved
            // (Any glass, not only what's marked as over the post: the text box,
            // the buttons and "Edited" weren't, and went dark while it opened.
            // The cards are only where they are, so elsewhere it's the page.)
            val flight = StackFlight.flightBackdrop?.takeIf { flyingNow && StackFlight.inCards == 0 && !it.layer.isReleased }
            // (The page under it first, then the flying cards over that: the
            // cards alone were nothing where none was flying, the top bar
            // above all, and it went dark and solid.)
            val under = backdrop
            LiquidGlass.drawn++
            moved.intValue
            val blur = LiquidGlass.blur.toPx()
            glass.renderEffect = if (bends) liquidGlassEffect(
                size.width, size.height, corner, LiquidGlass.EDGE.toPx(), LiquidGlass.BEND.toPx(),
                tint, LiquidGlass.TINT, LiquidGlass.DIM, blur, edges, light
            ) else if (LiteGlass.LIVE && LiquidGlass.quality >= 1) androidx.compose.ui.graphics.BlurEffect(maxOf(blur, 2.dp.toPx()) * 3f, maxOf(blur, 2.dp.toPx()) * 3f, androidx.compose.ui.graphics.TileMode.Clamp)
            else null
            glass.setOutline(outline)
            glass.clip = true
            val at = givenAt?.invoke() ?: place[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
            val delta = at - under.originInRoot()
            val inside = under.layer in LiquidGlass.recording
            // (Drawn again whenever its backdrop is: see LiquidGlass.versionOf.)
            if (inside) nesting.in_ += under.layer
            if (!inside && under.layer !in nesting.in_) LiquidGlass.versionOf(under.layer).intValue
            glass.record {
                if (!inside) clipRect { translate(-delta.x, -delta.y) { if (!under.layer.isReleased) drawLayer(under.layer) } }
                if (flight != null) {
                    val d = at - flight.originInRoot()
                    clipRect { translate(-d.x, -d.y) { drawLayer(flight.layer) } }
                }
                if (!bends || inside) {
                    drawRect(Color.Black.copy(alpha = 1f - LiquidGlass.DIM))
                    drawRect(tint.copy(alpha = LiquidGlass.TINT))
                }
            }
            drawLayer(glass)
            drawContent()
        }
    }
}
