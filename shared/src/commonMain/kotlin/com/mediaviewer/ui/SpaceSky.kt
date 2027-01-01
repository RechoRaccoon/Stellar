package com.mediaviewer.ui

import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import com.mediaviewer.ui.theme.ThemeInk
import com.mediaviewer.ui.theme.themeShade
import com.mediaviewer.util.ThemeStore
import com.mediaviewer.util.UiToggles
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The app-wide page background: a flat, dimmed version of the page's own
 * color (the profile color on the Hub, profiles, DMs, the composer…) with a
 * field of tiny, realistic stars over it (see [StarField]: three layers
 * drifting at different speeds, a few with diffraction spikes, some
 * twinkling) and the occasional shooting star.
 *
 * Performance notes (this sits behind almost every page):
 *  - It's a leaf with its own graphics layer, so the per-tick redraw only
 *    re-records this one small display list (a rect, dots and a few
 *    star sprites), never the
 *    page on top of it. Pages that record their background into a
 *    [GlassBackdrop] just reference this layer, so the glass above blurs
 *    the stars without the page itself being re-recorded.
 *  - Twinkling is slow, so the sky only ticks ~20×/s; it switches to every
 *    frame only while a shooting star is actually crossing it.
 *  - The star layout is generated once per size and cached.
 *  - [SpaceSkyControl.paused] freezes every sky (VRM mode sets it).
 *  - Settings → "Starry Background" turns the stars off entirely, leaving
 *    just the dim color.
 *  - On the web the sky is drawn once and holds still (no twinkling or
 *    shooting stars): see [LiteGlass].
 */
object SpaceSkyControl {
    /** True while VRM mode is open: every sky stops ticking. */
    var paused by mutableStateOf(false)
    /** Whether the sky moves: v2's does where glass is live. v3's, and v4's,
     *  which is v3's background with the theme engine on it, holds still. */
    val moving: Boolean get() = LiteGlass.LIVE && !UiToggles.v3Ui
}

/** How much of the page color the background keeps (0 = black). */
const val SPACE_BACKGROUND_DIM = 0.26f

/** A page's own background color. (v3 has one amount of it, everywhere.) */
fun dimSpaceColor(c: Color, dim: Float = SPACE_BACKGROUND_DIM): Color =
    if (UiToggles.v3Ui) v3SpaceColor(c) else dimmed(c, dim)

private fun dimmed(c: Color, dim: Float) = Color(red = c.red * dim, green = c.green * dim, blue = c.blue * dim, alpha = 1f)

/** v3: every page's background, its color so dark that nothing filled with
 *  the color itself blends into it. (Where there's no color, it's black.) */
fun v3SpaceColor(c: Color): Color {
    if (c == Color.Black) return c
    ThemeStore.current.page?.let { return themeShade(c, it) }
    return dimmed(v3Fill(c), 0.30f)
}

/** The sky's stars, still, as one picture the size of the window: what every
 *  fixed sky (see SpaceSky's fixed) draws its part of. Made once for a size. */
internal object StillStars {
    private var picture: androidx.compose.ui.graphics.ImageBitmap? = null
    private var key = 0L
    fun of(scope: androidx.compose.ui.graphics.drawscope.DrawScope, w: Int, h: Int): androidx.compose.ui.graphics.ImageBitmap? {
        if (w <= 0 || h <= 0) return null
        val k = (w.toLong() shl 32) or h.toLong()
        if (k == key) picture?.let { return it }
        val img = androidx.compose.ui.graphics.ImageBitmap(w, h)
        val field = Size(w.toFloat(), h.toFloat())
        val stars = StarField.build(field, scope.density, SKY_SEED)
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
            androidx.compose.ui.unit.Density(scope.density, scope.fontScale), androidx.compose.ui.unit.LayoutDirection.Ltr,
            androidx.compose.ui.graphics.Canvas(img), field
        ) { drawStarField(stars, 0f, SKY_DRIFT_DP, twinkle = false, field = field) }
        picture = img; key = k
        return img
    }
}

// Fixed seed: the same sky everywhere, so moving between pages feels like
// looking at one continuous night sky rather than a new random one.
private const val SKY_SEED = 0x5747_11A3L

/** One clock for every sky, so the drifting layers stand in the same
 *  place on every page (one continuous night sky). */
internal object SkyClock {
    private val t0 = com.mediaviewer.platform.nanoTime()
    fun now(): Float = ((com.mediaviewer.platform.nanoTime() - t0) / 1_000_000L).toFloat() / 1000f
}

/** One surface's shooting-star schedule. Positions are normalised (0..1)
 *  so the clock can advance it without knowing the surface's size. */
private class ShootingStars(seed: Long) {
    private val rnd = Random(seed)
    var nextStart = 3f + rnd.nextFloat() * 9f
    var start = -1f
    var duration = 0f
    var x0 = 0f; var y0 = 0f
    /** Travel, in dp, over the whole streak. */
    var travelDp = 0f
    var tailDp = 0f
    var dirX = 0f; var dirY = 0f

    fun advance(t: Float) {
        if (start >= 0f && t <= start + duration) return
        if (t >= nextStart) {
            start = t
            duration = 0.55f + rnd.nextFloat() * 0.45f
            x0 = 0.1f + rnd.nextFloat() * 0.8f
            y0 = 0.04f + rnd.nextFloat() * 0.5f
            val angle = (15f + rnd.nextFloat() * 25f) * (PI.toFloat() / 180f)
            val sign = if (rnd.nextBoolean()) 1f else -1f
            dirX = cos(angle) * sign; dirY = sin(angle)
            travelDp = 220f + rnd.nextFloat() * 220f
            tailDp = 70f + rnd.nextFloat() * 80f
            nextStart = start + duration + 7f + rnd.nextFloat() * 17f
        } else start = -1f
    }

    fun activeOrImminent(t: Float) = (start >= 0f && t <= start + duration) || t >= nextStart - 0.05f
}

/** [bottomColor]: a second color the background fades into toward the
 *  bottom (a DM thread: theirs at the top, yours at the bottom). */
/**
 * Where a shooting star mustn't show: the glass panels, buttons and bubbles
 * (they're see-through, so a star passing behind one read as crossing in
 * front of the UI). Plain bounds in root coordinates, read only while a
 * star is crossing, so registering them costs a map write per move.
 */
internal object SkyOccluders {
    val rects = HashMap<Any, androidx.compose.ui.geometry.Rect>()
}

fun Modifier.skyOccluder(): Modifier = composed {
    if (!SpaceSkyControl.moving || !UiToggles.starryBackground) return@composed this
    val key = remember { Any() }
    androidx.compose.runtime.DisposableEffect(key) { onDispose { SkyOccluders.rects.remove(key) } }
    this.onGloballyPositioned { SkyOccluders.rects[key] = it.boundsInRoot() }
}

@Composable
fun SpaceSky(color: Color, modifier: Modifier = Modifier, dim: Float = SPACE_BACKGROUND_DIM, bottomColor: Color? = null,
    /** Its stars stay where they are on the screen as it moves (a post in a
     *  list, each with its own color): the sky shows through it, instead of
     *  the same stars riding along on every post. */
    fixed: Boolean = false) {
    val theme = ThemeStore.current
    val base = remember(color, dim, UiToggles.v3Ui, theme.fill, theme.page) { dimSpaceColor(color, dim) }
    val baseBottom = remember(bottomColor, dim, UiToggles.v3Ui, theme.fill, theme.page) { bottomColor?.let { dimSpaceColor(it, dim) } }
    if (ThemeInk.on) androidx.compose.runtime.SideEffect { ThemeInk.page = base }
    if (ThemeBackground.replacesStars(theme)) {
        LaunchedEffect(theme.id, theme.background) { ThemeBackground.play(theme) }
        val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
        // (Its own layer, like the stars: a new frame draws only this again.
        // As tall as the window whatever the keyboard leaves of the page.)
        Box(modifier.clipToBounds().graphicsLayer { }.drawBehind {
            if (baseBottom != null) drawRect(Brush.verticalGradient(listOf(base, baseBottom))) else drawRect(base)
            ThemeBackground.frame?.let { with(ThemeBackground) { draw(it, theme.tiled, theme.strength, Size(size.width, maxOf(size.height, window.height.toFloat()))) } }
        })
        return
    }
    if (!UiToggles.starryBackground || com.mediaviewer.util.LocalData.batterySaverActive) {
        Box(if (baseBottom != null) modifier.background(Brush.verticalGradient(listOf(base, baseBottom))) else modifier.background(base))
        return
    }
    // Fixed (a post in a list, each with its own color): one still picture of
    // the stars for all of them, made once, each drawing its part. Each drawing
    // the whole moving sky, again on every tick and every step of a scroll,
    // each with a clock of its own, made long lists slow.
    if (fixed) {
        val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
        val at = remember { floatArrayOf(0f, 0f) }
        val moved = remember { androidx.compose.runtime.mutableIntStateOf(0) }
        val fill = baseBottom?.let { Brush.verticalGradient(listOf(base, it)) }
        Box(
            modifier.clipToBounds()
                .onGloballyPositioned { val p = it.positionInRoot(); if (p.x != at[0] || p.y != at[1]) { at[0] = p.x; at[1] = p.y; moved.intValue++ } }
                .drawBehind {
                    if (fill != null) drawRect(fill) else drawRect(base)
                    moved.intValue
                    StillStars.of(this, window.width, window.height)?.let { drawImage(it, topLeft = Offset(-at[0], -at[1])) }
                }
        )
        return
    }
    val shooting = remember { ShootingStars(com.mediaviewer.platform.nanoTime()) }
    val time = remember { mutableFloatStateOf(0f) }
    val sky = remember { mutableFloatStateOf(SkyClock.now()) }
    // (Web: the stars hold still — a sky that ticks makes the browser
    // redraw the whole app many times a second. See LiteGlass.)
    if (SpaceSkyControl.moving) LaunchedEffect(shooting) {
        val t0 = com.mediaviewer.platform.nanoTime()
        while (true) {
            if (SpaceSkyControl.paused) { delay(400); continue }
            val t = (com.mediaviewer.platform.nanoTime() - t0) / 1_000_000_000f
            shooting.advance(t)
            sky.floatValue = SkyClock.now()
            // Settings → Starry Background → Frame Rate Cap. At 120 a
            // passing shooting star follows the display every frame;
            // otherwise the sky redraws on a fixed timer so an idle screen
            // can drop to its lower refresh rate.
            val cap = UiToggles.starFrameRate.coerceIn(15, 120)
            if (cap >= 120 && shooting.activeOrImminent(t)) withFrameNanos { }
            else delay((1000L / cap).coerceAtLeast(8L))
            time.floatValue = (com.mediaviewer.platform.nanoTime() - t0) / 1_000_000_000f
        }
    }
    val origin = remember { floatArrayOf(0f, 0f) }
    val tallest = remember { floatArrayOf(0f, 0f) }
    val windowSize = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val window = windowSize.height
    // (Fixed: drawn again as it moves, the stars held where they were.)
    val moved = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    Box(
        modifier
            .clipToBounds()
            .onGloballyPositioned { val p = it.positionInRoot(); if (fixed && (p.x != origin[0] || p.y != origin[1])) moved.intValue++; origin[0] = p.x; origin[1] = p.y }
            // Own layer: see the performance notes above.
            .graphicsLayer { }
            .drawWithCache {
                // (As tall as the whole window, whatever part of it this page has: the
                // page gets shorter, or taller by the dock, as the keyboard comes up, and the stars
                // were laid out again for every step of it, moving and
                // squeezing together.)
                if (tallest[0] != size.width) { tallest[0] = size.width; tallest[1] = 0f }
                tallest[1] = maxOf(tallest[1], size.height, window.toFloat())
                val field = if (fixed) Size(windowSize.width.toFloat(), window.toFloat()) else Size(size.width, tallest[1])
                val stars = StarField.build(field, density, SKY_SEED)
                val fill = baseBottom?.let { Brush.verticalGradient(listOf(base, it)) }
                onDrawBehind {
                    if (fill != null) drawRect(fill) else drawRect(base)
                    // (Web: still — no drift, no twinkle. See LiteGlass.)
                    if (fixed) moved.intValue
                    translate(if (fixed) -origin[0] else 0f, if (fixed) -origin[1] else 0f) {
                        if (SpaceSkyControl.moving) drawStarField(stars, sky.floatValue, SKY_DRIFT_DP, field = field)
                        else drawStarField(stars, 0f, SKY_DRIFT_DP, twinkle = false, field = field)
                    }
                    drawShootingStar(shooting, time.floatValue, Offset(origin[0], origin[1]))
                }
            }
    )
}

private fun DrawScope.drawShootingStar(s: ShootingStars, t: Float, origin: Offset) {
    if (s.start < 0f) return
    val p = (t - s.start) / s.duration
    if (p < 0f || p > 1f) return
    // Only over open sky: cut out every glass panel on top of this sky.
    val cut = androidx.compose.ui.graphics.Path()
    for (r in SkyOccluders.rects.values) {
        val local = r.translate(-origin.x, -origin.y)
        if (local.overlaps(androidx.compose.ui.geometry.Rect(Offset.Zero, size))) cut.addRect(local)
    }
    if (cut.isEmpty) drawMeteor(s, p)
    else clipPath(cut, androidx.compose.ui.graphics.ClipOp.Difference) { drawMeteor(s, p) }
}

private fun DrawScope.drawMeteor(s: ShootingStars, p: Float) {
    val envelope = sqrt(sin(PI.toFloat() * p).coerceAtLeast(0f))
    val travel = s.travelDp * density
    val head = Offset(s.x0 * size.width + s.dirX * travel * p, s.y0 * size.height + s.dirY * travel * p)
    // The tail grows in, then shrinks as the meteor burns out.
    val tailLen = s.tailDp * density * (0.35f + 0.65f * envelope)
    val tail = Offset(head.x - s.dirX * tailLen, head.y - s.dirY * tailLen)
    drawLine(
        brush = Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0f), Color(0xFFE6EEFF).copy(alpha = 0.55f * envelope), Color.White.copy(alpha = 0.95f * envelope)),
            start = tail, end = head
        ),
        start = tail, end = head, strokeWidth = 1.3f * density, cap = StrokeCap.Round
    )
    drawCircle(Color.White.copy(alpha = 0.25f * envelope), radius = 3.2f * density, center = head)
    drawCircle(Color.White.copy(alpha = envelope), radius = 1.1f * density, center = head)
}
