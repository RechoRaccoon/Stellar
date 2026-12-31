package com.mediaviewer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import com.mediaviewer.ui.theme.CircleShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import com.mediaviewer.ui.compat.rememberPlatformView
import com.mediaviewer.ui.compat.HapticFeedbackConstants

/** A little celebration a DM can set off. */
enum class DmEffect(val label: String) {
    /** Confetti on its own (a supporter profile's default). */
    CONFETTI("Confetti"),
    /** "Happy birthday": confetti with balloons flying up. */
    BIRTHDAY("Balloons"),
    SNOW("Snow"),
    FIREWORKS("Fireworks"),
    BATS("Bats"),
    /** "I love you": slowly turning hearts in the sender's colors. */
    HEARTS("Hearts"),
    RAIN("Rain"),
    /** Bubbles that float about, pop when tapped, then pop by themselves. */
    BUBBLES("Bubbles"),
    /** Paw prints walking up and to the right, in the profile's color. */
    PAWPRINTS("Paw Prints"),
    /** A shower of shooting stars. */
    STAR_SHOWER("Shooting Stars")
}

private val RAIN_WORD = Regex("""\brain(ing)?\b""")
private val BUBBLES_WORD = Regex("""\bbubbles\b""")

/** The effect [text] sets off, if it says one of the magic phrases
 *  (any capitalisation). */
fun dmEffectFor(text: String): DmEffect? {
    val t = text.lowercase()
    return when {
        t.contains("happy birthday") -> DmEffect.BIRTHDAY
        t.contains("merry christmas") -> DmEffect.SNOW
        t.contains("happy new year") -> DmEffect.FIREWORKS
        t.contains("happy halloween") -> DmEffect.BATS
        t.contains("i love you") -> DmEffect.HEARTS
        BUBBLES_WORD.containsMatchIn(t) -> DmEffect.BUBBLES
        RAIN_WORD.containsMatchIn(t) -> DmEffect.RAIN
        else -> null
    }
}

/** How long the longest effect can run, for anything that follows one. */
const val DM_EFFECT_MAX_SECONDS = 18f

/**
 * Plays [effect] once over the chat for each new [playKey]. Everything is
 * drawn from scratch with shapes and a fresh random seed each time — no
 * images, no borrowed artwork. Touches pass straight through (except onto
 * a bubble, which pops).
 *
 * [colors] tints the effects that take the sender's profile colors
 * (hearts); [backdrop] is the page behind, which bubbles blur.
 */
@Composable
fun DmEffectLayer(
    effect: DmEffect,
    playKey: Int,
    modifier: Modifier = Modifier,
    colors: List<Color> = emptyList(),
    backdrop: GlassBackdrop? = null
) {
    if (effect == DmEffect.CONFETTI) {
        // The same confetti as a supporter's profile.
        SupporterConfetti(playKey = playKey, modifier = modifier.fillMaxSize())
        return
    }
    if (effect == DmEffect.BUBBLES) {
        BubblesEffect(playKey, modifier, backdrop)
        return
    }
    // A birthday is the confetti with balloons behind it.
    if (effect == DmEffect.BIRTHDAY) SupporterConfetti(playKey = playKey, modifier = modifier.fillMaxSize())
    val duration = when (effect) {
        DmEffect.SNOW -> 11f
        DmEffect.FIREWORKS -> 5.6f
        DmEffect.BIRTHDAY -> 7.5f
        DmEffect.HEARTS -> 9f
        DmEffect.RAIN -> 8f
        DmEffect.PAWPRINTS -> 9f
        DmEffect.STAR_SHOWER -> 7f
        else -> 5.4f
    }
    var time by remember(playKey) { mutableFloatStateOf(0f) }
    var done by remember(playKey) { androidx.compose.runtime.mutableStateOf(false) }
    val seed = remember(playKey) { com.mediaviewer.platform.nanoTime() xor (playKey.toLong() shl 20) }
    // Hearts: each color's turning heart, drawn once per angle and reused.
    val heartSprites = remember(playKey) { HashMap<Color, HeartSprites>() }
    LaunchedEffect(playKey) {
        val start = withFrameNanos { it }
        while (time < duration) {
            withFrameNanos { now -> time = (now - start) / 1_000_000_000f }
        }
        done = true
    }
    if (done) return
    Canvas(modifier.fillMaxSize()) {
        when (effect) {
            DmEffect.SNOW -> drawSnow(time, seed)
            DmEffect.FIREWORKS -> drawFireworks(time, seed)
            DmEffect.BIRTHDAY -> drawBalloons(time, seed)
            DmEffect.HEARTS -> drawHearts(time, seed, colors, duration, heartSprites)
            DmEffect.RAIN -> drawRain(time, seed, duration)
            DmEffect.PAWPRINTS -> drawPawprints(time, seed, colors.firstOrNull() ?: Color.White)
            DmEffect.STAR_SHOWER -> drawStarShower(time, seed)
            else -> drawBats(time, seed)
        }
    }
}

private val PARTY_PALETTE = listOf(
    Color(0xFFFF4FA1), Color(0xFFFFD166), Color(0xFF4FC3F7), Color(0xFF7CFFB2), Color(0xFFB388FF), Color(0xFFFF8A65)
)

/** Balloons: a loose bunch rises from below the screen and off the top,
 *  each swaying on its own string. */
private fun DrawScope.drawBalloons(t: Float, seed: Long) {
    val rnd = Random(seed)
    val unit = effectUnit()
    repeat(effectCount(16)) {
        val x0 = (0.06f + rnd.nextFloat() * 0.88f) * size.width
        val delay = rnd.nextFloat() * 2.4f
        val rise = 3.6f + rnd.nextFloat() * 1.6f
        val sway = (10f + rnd.nextFloat() * 20f) * unit
        val freq = 0.8f + rnd.nextFloat() * 1.1f
        val phase = rnd.nextFloat() * 6.28f
        val r = (17f + rnd.nextFloat() * 11f) * unit
        val color = PARTY_PALETTE[rnd.nextInt(PARTY_PALETTE.size)]
        val p = (t - delay) / rise
        if (p < 0f || p > 1f) return@repeat
        val tall = r * 1.22f
        val stringLength = r * 3.2f
        val x = x0 + sin(t * freq + phase) * sway
        val y = size.height + tall + p * -(size.height + tall * 2f + stringLength)
        // Leans the way it's drifting.
        val lean = cos(t * freq + phase) * 0.12f
        val knotY = y + tall
        // The string trails below, wavering.
        val string = Path().apply {
            moveTo(x, knotY + 3f * unit)
            val steps = 6
            for (i in 1..steps) {
                val f = i / steps.toFloat()
                lineTo(x - lean * stringLength * f + sin(t * 3f + phase + f * 5f) * 2.4f * unit * f, knotY + 3f * unit + stringLength * f)
            }
        }
        drawPath(string, Color.White.copy(alpha = 0.55f), style = Stroke(width = 1f * unit))
        // The knot.
        val knot = Path().apply {
            moveTo(x, knotY - 1f * unit)
            lineTo(x - 3.2f * unit, knotY + 4f * unit)
            lineTo(x + 3.2f * unit, knotY + 4f * unit)
            close()
        }
        drawPath(knot, lerp(color, Color.Black, 0.2f))
        // The balloon: lit from the top left, darker at the bottom right.
        drawOval(
            brush = Brush.radialGradient(
                listOf(lerp(color, Color.White, 0.55f), color, lerp(color, Color.Black, 0.35f)),
                center = Offset(x - r * 0.35f, y - tall * 0.4f), radius = r * 1.9f
            ),
            topLeft = Offset(x - r, y - tall), size = Size(r * 2f, tall * 2f)
        )
        // Its shine.
        drawOval(
            Color.White.copy(alpha = 0.5f),
            topLeft = Offset(x - r * 0.62f, y - tall * 0.72f), size = Size(r * 0.34f, tall * 0.5f)
        )
    }
}

/** A heart, point down, centred on the origin and about 2 units wide. */
/** The size the effects are drawn at: made for a phone held upright (400
 *  units across), and no bigger than that on a wide tablet, desktop or
 *  browser window — there they'd otherwise grow with the window's width. */
private const val EFFECT_MAX_UNIT_DP = 1.25f
private fun DrawScope.effectUnit(): Float = minOf(size.width / 400f, density * EFFECT_MAX_UNIT_DP)
/** [n] of a phone's worth, more across a wider window (up to 2.5×) so the
 *  smaller pieces still fill it. */
private fun DrawScope.effectCount(n: Int): Int =
    (n * (size.width / (400f * effectUnit())).coerceIn(1f, 2.5f)).toInt()

private fun heartPath(): Path = Path().apply {
    moveTo(0f, 0.95f)
    cubicTo(-0.25f, 0.7f, -1.05f, 0.2f, -1.05f, -0.35f)
    cubicTo(-1.05f, -0.85f, -0.35f, -1.05f, 0f, -0.5f)
    cubicTo(0.35f, -1.05f, 1.05f, -0.85f, 1.05f, -0.35f)
    cubicTo(1.05f, 0.2f, 0.25f, 0.7f, 0f, 0.95f)
    close()
}

/** Hearts: they float up slowly, each turning about its upright axis.
 *  Each is a puffy, glossy heart with real thickness: the turn is drawn as
 *  a stack of slices from its back face to its front, so side-on it shows
 *  its rounded edge instead of vanishing. No outline; bright versions of
 *  the sender's own profile colors. */
private fun DrawScope.drawHearts(t: Float, seed: Long, colors: List<Color>, duration: Float, sprites: HashMap<Color, HeartSprites>) {
    val rnd = Random(seed)
    val unit = effectUnit()
    val palette = colors.filter { it.alpha > 0f }.ifEmpty { listOf(Color(0xFFFF4FA1), Color(0xFFFF7EB9)) }.map { brightHeart(it) }
    // The sprites are drawn at the biggest heart's size (capped), and
    // every heart is that picture scaled to its own size.
    val spriteS = (27f * unit).coerceAtMost(64f)
    repeat(effectCount(18)) { i ->
        val x0 = (0.07f + rnd.nextFloat() * 0.86f) * size.width
        val delay = rnd.nextFloat() * (duration - 5.6f).coerceAtLeast(0.5f)
        val rise = 4.6f + rnd.nextFloat() * 1.0f
        val sway = (8f + rnd.nextFloat() * 16f) * unit
        val freq = 0.5f + rnd.nextFloat() * 0.7f
        val phase = rnd.nextFloat() * 6.28f
        val s = (14f + rnd.nextFloat() * 13f) * unit
        val spinSpeed = (0.9f + rnd.nextFloat() * 0.8f) * (if (rnd.nextBoolean()) 1f else -1f)
        val base = palette[i % palette.size]
        val p = (t - delay) / rise
        if (p < 0f || p > 1f) return@repeat
        val x = x0 + sin(t * freq + phase) * sway
        val y = size.height + s * 1.2f - p * (size.height + s * 2.4f)
        val angle = t * spinSpeed + phase
        val fade = (p * 8f).coerceAtMost(1f) * ((1f - p) * 5f).coerceAtMost(1f)
        if (fade <= 0.002f) return@repeat
        val sprite = sprites.getOrPut(base) { HeartSprites(base, spriteS) }
        val image = sprite.frame(angle, this)
        val drawn = (sprite.px * s / spriteS).toInt().coerceAtLeast(1)
        drawImage(
            image,
            dstOffset = androidx.compose.ui.unit.IntOffset((x - drawn / 2f).toInt(), (y - drawn / 2f).toInt()),
            dstSize = androidx.compose.ui.unit.IntSize(drawn, drawn),
            alpha = fade,
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium
        )
    }
}

/**
 * The Hearts effect's turning heart in one color, as pictures: drawing one
 * puffy heart is dozens of stacked slices, which for 18 hearts every frame
 * was the heaviest thing on a profile. Each angle is drawn once (here,
 * [FRAMES] steps over half a turn — a heart looks the same turned half way
 * round) and then just placed, so the effect looks the same for a
 * fraction of the work.
 */
internal class HeartSprites(private val base: Color, private val s: Float) {
    /** The picture's side: room for the heart and its edge at any angle. */
    val px: Int = (s * 2.9f).toInt().coerceAtLeast(8)
    private val frames = arrayOfNulls<androidx.compose.ui.graphics.ImageBitmap>(FRAMES)
    private val heart = heartPath()

    fun frame(angle: Float, scope: DrawScope): androidx.compose.ui.graphics.ImageBitmap {
        val half = PI.toFloat()
        var a = angle % half
        if (a < 0f) a += half
        val i = ((a / half) * FRAMES).toInt().coerceIn(0, FRAMES - 1)
        frames[i]?.let { return it }
        val image = androidx.compose.ui.graphics.ImageBitmap(px, px)
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
            scope, scope.layoutDirection, androidx.compose.ui.graphics.Canvas(image), Size(px.toFloat(), px.toFloat())
        ) {
            drawHeartSlices(Offset(px / 2f, px / 2f), s, i * half / FRAMES, base, 1f, heart)
        }
        frames[i] = image
        return image
    }

    companion object {
        const val FRAMES = 40
    }
}

/** The like heart's pictures (see [HeartSprites]), kept for each color and
 *  size: every like after the first only places them. */
internal object LikeHeartSprites {
    private val cache = HashMap<Pair<Color, Int>, HeartSprites>()
    fun of(color: Color, s: Float): HeartSprites = cache.getOrPut(color to s.toInt()) {
        if (cache.size > 12) cache.clear()
        HeartSprites(color, s)
    }
}

/**
 * One puffy 3D heart (the same as the Hearts effect's), centred at [center],
 * [s] across from its middle to a side, turned [angle] radians about its
 * upright axis — the like burst on posts uses it.
 */
internal fun DrawScope.drawHeart3D(center: Offset, s: Float, angle: Float, color: Color, alpha: Float = 1f) {
    // [color] as given (the like heart passes the post's own accent).
    drawHeartSlices(center, s, angle, color, alpha, heartPath())
}

/**
 * The heart drawn as a stack of solid slices from its back face to its
 * front, so turned sideways it shows a smooth, rounded edge.
 *
 * The slices sit at most about a pixel apart (as many as the edge is
 * pixels wide), so the side reads as one solid surface rather than a row
 * of separate outlines; and every slice is drawn fully opaque, with any
 * fading applied once to the whole heart, so the slices never show
 * through each other.
 */
private fun DrawScope.drawHeartSlices(center: Offset, s: Float, angle: Float, base: Color, alpha: Float, heart: Path) {
    if (alpha <= 0.002f || s <= 0.5f) return
    val depth = 0.5f
    val facing = cos(angle)
    val side = sin(angle)
    // The face narrows as it turns, but never below a sliver.
    val faceWidth = kotlin.math.abs(facing).coerceAtLeast(0.04f)
    val edgePx = depth * s * kotlin.math.abs(side)
    val slices = (edgePx / 1.1f).toInt().coerceIn(6, 56) + 1
    val dir = if (facing >= 0f) 1f else -1f
    val layered = alpha < 0.999f
    if (layered) {
        val r = s * 1.6f
        drawContext.canvas.saveLayer(
            androidx.compose.ui.geometry.Rect(center.x - r, center.y - r, center.x + r, center.y + r),
            androidx.compose.ui.graphics.Paint().apply { this.alpha = alpha }
        )
    }
    val dark = lerp(base, Color.Black, 0.32f)
    for (k in 0 until slices) {
        val f = k / (slices - 1f)              // 0 = far face, 1 = near face
        val z = (f - 0.5f) * depth
        val bulge = 1f - 0.16f * (2f * f - 1f) * (2f * f - 1f)
        withTransform({
            translate(center.x + z * s * side * dir, center.y)
            scale(s * faceWidth * bulge, s * bulge, pivot = Offset.Zero)
        }) {
            if (k < slices - 1) {
                // The rim: darker toward the back, with a soft lit band
                // around its middle where it bulges out most.
                val band = 1f - (2f * f - 1f) * (2f * f - 1f)
                drawPath(heart, lerp(dark, base, f))
            } else {
                // The near face: the color itself, a little deeper toward
                // the lower right — no shine or highlight.
                drawPath(
                    heart,
                    Brush.radialGradient(
                        0f to base, 0.55f to base, 1f to lerp(base, Color.Black, 0.14f),
                        center = Offset(-0.38f, -0.42f), radius = 1.75f
                    )
                )
            }
        }
    }
    if (layered) drawContext.canvas.restore()
}

/**
 * A flat heart in [color], centred at [center], [s] from its middle to a
 * side, tilted [tilt] degrees: a soft glow behind, a little deeper toward
 * the lower right. No highlights.
 */
internal fun DrawScope.drawHeart2D(center: Offset, s: Float, tilt: Float, color: Color, alpha: Float = 1f) {
    if (alpha <= 0.002f || s <= 0.5f) return
    // [color] as given (the post's own accent), only shaded.
    val base = color
    val heart = heartPath()
    withTransform({
        translate(center.x, center.y)
        rotate(tilt, pivot = Offset.Zero)
        scale(s, s, pivot = Offset.Zero)
    }) {
        // Glow.
        drawCircle(
            Brush.radialGradient(listOf(base.copy(alpha = 0.45f * alpha), base.copy(alpha = 0f)), center = Offset(0f, 0.05f), radius = 1.7f),
            radius = 1.7f, center = Offset(0f, 0.05f)
        )
        drawPath(
            heart,
            Brush.radialGradient(
                0f to base, 0.55f to base, 1f to lerp(base, Color.Black, 0.18f),
                center = Offset(-0.4f, -0.45f), radius = 1.9f
            ),
            alpha = alpha
        )
    }
}

/** A color made vivid enough for a heart: its hue kept, but never dark or
 *  greyed out. */
private fun brightHeart(c: Color): Color {
    val max = maxOf(c.red, c.green, c.blue)
    if (max <= 0.02f) return Color(0xFFFF4FA1)
    // Scaled up to full brightness, then eased a little toward white.
    val k = 1f / max
    val full = Color((c.red * k).coerceIn(0f, 1f), (c.green * k).coerceIn(0f, 1f), (c.blue * k).coerceIn(0f, 1f))
    return lerp(full, Color.White, 0.14f)
}

/** Rain: streaks slanting down from the top right to the bottom left,
 *  with a small splash where each one lands. */
private fun DrawScope.drawRain(t: Float, seed: Long, duration: Float) {
    val rnd = Random(seed)
    val unit = effectUnit()
    // Builds, holds, then eases off.
    val strength = (t / 1.2f).coerceAtMost(1f) * ((duration - t) / 1.6f).coerceIn(0f, 1f)
    // How far left a drop travels for each unit it falls.
    val slant = 0.42f
    val reachX = size.height * slant
    repeat(effectCount(150)) {
        val start = rnd.nextFloat()
        val fall = 0.55f + rnd.nextFloat() * 0.4f
        val offset = rnd.nextFloat() * fall
        val length = (16f + rnd.nextFloat() * 22f) * unit
        val depth = 0.35f + rnd.nextFloat() * 0.65f
        val landing = 0.82f + rnd.nextFloat() * 0.18f
        // Each drop falls over and over, starting somewhere along the top
        // (and beyond the right edge, so the left side is rained on too).
        val p = ((t + offset) % fall) / fall
        val topX = start * (size.width + reachX)
        val y = p * size.height * landing
        val x = topX - y * slant
        val alpha = (0.2f + 0.5f * depth) * strength
        if (alpha <= 0.01f) return@repeat
        if (p < 0.94f) {
            drawLine(
                Color(0xFFCFE8FF).copy(alpha = alpha),
                Offset(x + length * slant, y - length), Offset(x, y),
                strokeWidth = (0.8f + 1.1f * depth) * unit, cap = StrokeCap.Round
            )
        } else {
            // Landed: a tiny ring opens and fades.
            val q = (p - 0.94f) / 0.06f
            val ly = size.height * landing
            val lx = topX - ly * slant
            drawOval(
                Color(0xFFCFE8FF).copy(alpha = alpha * (1f - q)),
                topLeft = Offset(lx - 7f * unit * q, ly - 2f * unit * q), size = Size(14f * unit * q, 4f * unit * q),
                style = Stroke(width = 0.9f * unit)
            )
        }
    }
}

// ── Bubbles ─────────────────────────────────────────────────────────────

private class Bubble(
    val id: Int,
    val x0: Float, val restY: Float, val radius: Float,
    val delay: Float, val rise: Float,
    val swayX: Float, val swayY: Float, val freq: Float, val phase: Float,
    /** When it pops by itself, if nobody pops it first. */
    val popsAt: Float
) {
    var poppedAt by androidx.compose.runtime.mutableStateOf(-1f)
}

/** How long a pop takes to play. */
private const val POP_SECONDS = 0.32f

/**
 * Bubbles: they rise slowly from the bottom, float about for a while, and
 * then pop one at a time. Each is a see-through bubble that blurs what's
 * behind it (when there's a [backdrop] to blur), and tapping one pops it
 * with a firm tap you can feel. Everywhere that isn't a bubble, touches
 * pass through to the chat.
 */
@Composable
private fun BubblesEffect(playKey: Int, modifier: Modifier, backdrop: GlassBackdrop?) {
    val timeState = remember(playKey) { mutableFloatStateOf(0f) }
    val doneState = remember(playKey) { androidx.compose.runtime.mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        if (w > 0f && h > 0f && !doneState.value) BubbleField(playKey, w, h, backdrop, timeState, doneState)
    }
}

/** All the bubbles of one run, in a [w]×[h] pixel area. */
@Composable
private fun BubbleField(
    playKey: Int, w: Float, h: Float, backdrop: GlassBackdrop?,
    timeState: androidx.compose.runtime.MutableFloatState,
    doneState: androidx.compose.runtime.MutableState<Boolean>
) {
    // Every pop feels the same as tapping a profile tab.
    val tap = com.mediaviewer.util.rememberHapticTap()
    var time by timeState
    var done by doneState
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val bubbles = remember(playKey, w, h, density) {
        val rnd = Random(com.mediaviewer.platform.nanoTime() xor (playKey.toLong() shl 20))
        val unit = minOf(w / 400f, density * EFFECT_MAX_UNIT_DP)
        val count = 14
        // They pop in a shuffled order, spaced out, after floating a while.
        val order = (0 until count).shuffled(rnd)
        List(count) { i ->
            Bubble(
                id = i,
                x0 = (0.1f + rnd.nextFloat() * 0.8f) * w,
                restY = (0.14f + rnd.nextFloat() * 0.6f) * h,
                radius = (20f + rnd.nextFloat() * 24f) * unit,
                delay = rnd.nextFloat() * 2.6f,
                rise = 4.2f + rnd.nextFloat() * 2.2f,
                swayX = (10f + rnd.nextFloat() * 18f) * unit,
                swayY = (6f + rnd.nextFloat() * 10f) * unit,
                freq = 0.35f + rnd.nextFloat() * 0.45f,
                phase = rnd.nextFloat() * 6.28f,
                popsAt = 10.5f + order.indexOf(i) * 0.45f
            )
        }
    }
    LaunchedEffect(playKey, bubbles) {
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { now -> time = (now - start) / 1_000_000_000f }
            var left = false
            for (b in bubbles) {
                if (b.poppedAt < 0f && time >= b.popsAt) {
                    b.poppedAt = time
                    runCatching { tap() }
                }
                if (b.poppedAt < 0f || time - b.poppedAt < POP_SECONDS) left = true
            }
            if (!left) break
        }
        done = true
    }
    for (b in bubbles) {
        androidx.compose.runtime.key(b.id) { OneBubble(b, h, backdrop, timeState) }
    }
}

@Composable
private fun OneBubble(b: Bubble, h: Float, backdrop: GlassBackdrop?, timeState: androidx.compose.runtime.MutableFloatState) {
    val tap = com.mediaviewer.util.rememberHapticTap()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val time by timeState
    val popped = b.poppedAt
    // Gone once its pop has played.
    if (popped >= 0f && time - popped >= POP_SECONDS) return
    if (time < b.delay) return
    val sizeDp = with(density) { (b.radius * 2f).toDp() }
    val place = Modifier
        .offset {
            val t = time
            // Rises, easing to a stop where it will float…
            val p = ((t - b.delay) / b.rise).coerceIn(0f, 1f)
            val e = 1f - (1f - p) * (1f - p) * (1f - p)
            val fromY = h + b.radius * 2f
            // …then drifts about that spot.
            val x = b.x0 + sin(t * b.freq + b.phase) * b.swayX
            val y = fromY + (b.restY - fromY) * e + cos(t * b.freq * 0.8f + b.phase) * b.swayY * e
            IntOffset((x - b.radius).roundToInt(), (y - b.radius).roundToInt())
        }
        .size(sizeDp)
        .graphicsLayer {
            if (popped >= 0f) {
                // The pop: it swells a little and is gone.
                val q = ((time - popped) / POP_SECONDS).coerceIn(0f, 1f)
                val s = 1f + 0.35f * q
                scaleX = s; scaleY = s; alpha = (1f - q) * (1f - q)
            } else {
                // A gentle wobble, like a real one.
                val wob = sin(time * 2.2f + b.phase) * 0.035f
                scaleX = 1f + wob; scaleY = 1f - wob
            }
        }
        .then(
            if (popped < 0f) Modifier.pointerInput(b.id) {
                detectTapGestures {
                    if (b.poppedAt < 0f) {
                        b.poppedAt = time
                        tap()
                    }
                }
            } else Modifier
        )
    if (backdrop != null && popped < 0f && com.mediaviewer.util.UiToggles.v4Ui) {
        // (v4: round, whatever the one corner is, and clear: glass that only
        // bends what's behind it, with the soap film's skin over it.)
        Box(place.clip(com.mediaviewer.ui.theme.TrueCircleShape)) {
            Box(Modifier.matchParentSize().liquidGlass(backdrop, Color.White, com.mediaviewer.ui.theme.TrueCircleShape, clear = true))
            Canvas(Modifier.matchParentSize()) { drawBubble(glass = true, popping = 0f) }
        }
    } else if (backdrop != null && popped < 0f && com.mediaviewer.util.UiToggles.glassLook) {
        // (v2's glass. v3 has none: a solid panel there; it's drawn below.)
        LiquidGlassSurface(place, shape = com.mediaviewer.ui.theme.TrueCircleShape, tint = Color.White, backdrop = backdrop) {
            Canvas(Modifier.matchParentSize()) { drawBubble(glass = true, popping = 0f) }
        }
    } else {
        Canvas(place) {
            drawBubble(glass = false, popping = if (popped >= 0f) ((time - popped) / POP_SECONDS).coerceIn(0f, 1f) else 0f)
        }
    }
}

/** One soap bubble filling the canvas: a thin bright skin with a hint of
 *  colour around the rim and two highlights. Over glass it's only the
 *  skin; without glass behind, a faint fill stands in for it. */
private fun DrawScope.drawBubble(glass: Boolean, popping: Float) {
    val r = size.minDimension / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    if (popping > 0f) {
        // Droplets fly out from where the skin was.
        repeat(9) { i ->
            val a = i / 9f * 6.2832f + 0.4f
            val d = r * (0.9f + 0.5f * popping)
            drawCircle(
                Color.White.copy(alpha = 0.8f * (1f - popping)), radius = r * 0.06f,
                center = Offset(c.x + cos(a) * d, c.y + sin(a) * d)
            )
        }
    }
    if (!glass) drawCircle(
        Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.03f), Color.White.copy(alpha = 0.07f), Color(0xFFBFE6FF).copy(alpha = 0.22f)),
            center = c, radius = r
        ),
        radius = r, center = c
    )
    // The skin: the colours of a soap film, round the edge.
    drawCircle(
        Brush.sweepGradient(
            listOf(
                Color(0xFFFFB3E6).copy(alpha = 0.75f), Color(0xFFB3E5FF).copy(alpha = 0.75f), Color(0xFFCFFFE0).copy(alpha = 0.75f),
                Color(0xFFFFF3B0).copy(alpha = 0.75f), Color(0xFFD6C2FF).copy(alpha = 0.75f), Color(0xFFFFB3E6).copy(alpha = 0.75f)
            ),
            center = c
        ),
        radius = r - r * 0.035f, center = c, style = Stroke(width = r * 0.07f)
    )
    // Inner glow just inside the skin.
    drawCircle(
        Brush.radialGradient(0.72f to Color.Transparent, 1f to Color.White.copy(alpha = 0.22f), center = c, radius = r),
        radius = r, center = c
    )
    // The window-like highlight, upper left, and its small echo opposite.
    drawArc(
        Color.White.copy(alpha = 0.75f), startAngle = 200f, sweepAngle = 55f, useCenter = false,
        topLeft = Offset(c.x - r * 0.72f, c.y - r * 0.72f), size = Size(r * 1.44f, r * 1.44f),
        style = Stroke(width = r * 0.09f, cap = StrokeCap.Round)
    )
    drawCircle(Color.White.copy(alpha = 0.7f), radius = r * 0.07f, center = Offset(c.x - r * 0.42f, c.y - r * 0.5f))
    drawArc(
        Color.White.copy(alpha = 0.3f), startAngle = 25f, sweepAngle = 40f, useCenter = false,
        topLeft = Offset(c.x - r * 0.78f, c.y - r * 0.78f), size = Size(r * 1.56f, r * 1.56f),
        style = Stroke(width = r * 0.05f, cap = StrokeCap.Round)
    )
}

/** Snow: flakes drift down slowly, a few at first, then thinning out. */
private fun DrawScope.drawSnow(t: Float, seed: Long) {
    val rnd = Random(seed)
    val unit = effectUnit()
    repeat(effectCount(80)) {
        val x0 = rnd.nextFloat()
        val delay = rnd.nextFloat() * 4.2f
        val fall = 4.5f + rnd.nextFloat() * 2.3f
        val sway = (8f + rnd.nextFloat() * 22f) * unit
        val freq = 0.5f + rnd.nextFloat() * 1.1f
        val phase = rnd.nextFloat() * 6.28f
        val r = (1.4f + rnd.nextFloat() * 2.6f) * unit
        val p = (t - delay) / fall
        if (p in 0f..1f) {
            val x = x0 * size.width + sin(t * freq + phase) * sway
            val y = -10f * unit + p * (size.height + 20f * unit)
            // Fades in at the top and out near the bottom.
            val a = (p * 6f).coerceAtMost(1f) * ((1f - p) * 5f).coerceAtMost(1f)
            drawCircle(Color.White.copy(alpha = 0.85f * a), radius = r, center = Offset(x, y))
            drawCircle(Color.White.copy(alpha = 0.18f * a), radius = r * 2.2f, center = Offset(x, y))
        }
    }
}

/** Fireworks: rockets climb from the bottom and burst into falling sparks. */
private fun DrawScope.drawFireworks(t: Float, seed: Long) {
    val rnd = Random(seed)
    val unit = effectUnit()
    val palette = listOf(
        Color(0xFFFF4FA1), Color(0xFFFFD166), Color(0xFF4FC3F7), Color(0xFF7CFFB2), Color(0xFFB388FF), Color(0xFFFF8A65)
    )
    repeat(effectCount(7)) { b ->
        val launch = b * 0.5f + rnd.nextFloat() * 0.3f
        val x = (0.14f + rnd.nextFloat() * 0.72f) * size.width
        val peak = (0.16f + rnd.nextFloat() * 0.3f) * size.height
        val color = palette[rnd.nextInt(palette.size)]
        val second = palette[rnd.nextInt(palette.size)]
        val rise = 0.75f
        val power = (95f + rnd.nextFloat() * 70f) * unit
        val sparks = 34
        // (Every spark's direction is drawn from the seed even while the
        // rocket is still climbing, so the sequence stays the same each frame.)
        val angles = FloatArray(sparks) { rnd.nextFloat() * 6.2832f }
        val speeds = FloatArray(sparks) { 0.45f + rnd.nextFloat() * 0.55f }
        val local = t - launch
        if (local < 0f) return@repeat
        if (local < rise) {
            // Climbing: eases out as it nears the top, with a short tail.
            val p = local / rise
            val e = 1f - (1f - p) * (1f - p)
            val y = size.height + (peak - size.height) * e
            drawLine(
                Color.White.copy(alpha = 0.55f), Offset(x, y + 26f * unit * (1f - p)), Offset(x, y),
                strokeWidth = 2.2f * unit
            )
            drawCircle(Color.White, radius = 2.4f * unit, center = Offset(x, y))
        } else {
            val tau = local - rise
            val life = 1.7f
            if (tau < life) {
                val fade = (1f - tau / life)
                // Fast at first, slowing with drag; gravity pulls them down.
                val reach = (1f - exp(-3.2f * tau)) / 3.2f * 3.2f
                val drop = 46f * unit * tau * tau
                for (i in 0 until sparks) {
                    val d = power * speeds[i] * reach
                    val px = x + cos(angles[i]) * d
                    val py = peak + sin(angles[i]) * d + drop
                    val c = if (i % 3 == 0) second else color
                    drawCircle(c.copy(alpha = fade), radius = (1.2f + 1.6f * fade) * unit, center = Offset(px, py))
                }
                // The flash at the moment it bursts.
                if (tau < 0.18f) drawCircle(Color.White.copy(alpha = (1f - tau / 0.18f) * 0.7f), radius = 30f * unit * (tau / 0.18f + 0.3f), center = Offset(x, peak))
            }
        }
    }
}

/** Bats: a small flock flaps across the screen, each on its own wavy path. */
private fun DrawScope.drawBats(t: Float, seed: Long) {
    val rnd = Random(seed)
    val unit = effectUnit()
    repeat(effectCount(10)) {
        val delay = rnd.nextFloat() * 1.7f
        val cross = 2.3f + rnd.nextFloat() * 1.3f
        val leftToRight = rnd.nextBoolean()
        val y0 = (0.1f + rnd.nextFloat() * 0.6f) * size.height
        val wobble = (14f + rnd.nextFloat() * 26f) * unit
        val wobbleFreq = 2f + rnd.nextFloat() * 2.5f
        val scale = (0.7f + rnd.nextFloat() * 0.9f) * unit
        val flapFreq = 9f + rnd.nextFloat() * 5f
        val phase = rnd.nextFloat() * 6.28f
        val p = (t - delay) / cross
        if (p in 0f..1f) {
            val span = size.width + 120f * unit
            val x = if (leftToRight) -60f * unit + p * span else size.width + 60f * unit - p * span
            val y = y0 + sin(t * wobbleFreq + phase) * wobble - p * 30f * unit
            // Wings beat up and down.
            val flap = sin(t * flapFreq + phase)
            drawBat(Offset(x, y), scale, flap, if (leftToRight) 1f else -1f)
        }
    }
}

private fun DrawScope.drawBat(c: Offset, s: Float, flap: Float, dir: Float) {
    val body = Color(0xFF1B1026)
    val edge = Color(0xFFB388FF).copy(alpha = 0.55f)
    val tipY = -9f * s * flap          // wing tips rise and fall
    val path = Path().apply {
        // Head and ears.
        moveTo(c.x - 3f * s, c.y - 5f * s)
        lineTo(c.x - 2.2f * s, c.y - 9f * s)
        lineTo(c.x, c.y - 6f * s)
        lineTo(c.x + 2.2f * s, c.y - 9f * s)
        lineTo(c.x + 3f * s, c.y - 5f * s)
        // Right wing: out to the tip, then the scalloped trailing edge back in.
        quadraticTo(c.x + 12f * s, c.y - 8f * s + tipY * 0.6f, c.x + 22f * s, c.y - 2f * s + tipY)
        quadraticTo(c.x + 17f * s, c.y + 1f * s + tipY * 0.6f, c.x + 14f * s, c.y + 5f * s + tipY * 0.5f)
        quadraticTo(c.x + 10f * s, c.y + 1f * s + tipY * 0.3f, c.x + 7f * s, c.y + 5f * s + tipY * 0.2f)
        quadraticTo(c.x + 4f * s, c.y + 2f * s, c.x + 2.5f * s, c.y + 6f * s)
        // Tail.
        lineTo(c.x, c.y + 8f * s)
        lineTo(c.x - 2.5f * s, c.y + 6f * s)
        // Left wing, mirrored.
        quadraticTo(c.x - 4f * s, c.y + 2f * s, c.x - 7f * s, c.y + 5f * s + tipY * 0.2f)
        quadraticTo(c.x - 10f * s, c.y + 1f * s + tipY * 0.3f, c.x - 14f * s, c.y + 5f * s + tipY * 0.5f)
        quadraticTo(c.x - 17f * s, c.y + 1f * s + tipY * 0.6f, c.x - 22f * s, c.y - 2f * s + tipY)
        quadraticTo(c.x - 12f * s, c.y - 8f * s + tipY * 0.6f, c.x - 3f * s, c.y - 5f * s)
        close()
    }
    drawPath(path, body)
    drawPath(path, edge, style = Stroke(width = 0.9f * s))
    // Two tiny eyes, looking the way it's flying.
    drawCircle(Color(0xFFFFD166), radius = 0.7f * s, center = Offset(c.x - 1.2f * s + dir * 0.4f * s, c.y - 4.6f * s))
    drawCircle(Color(0xFFFFD166), radius = 0.7f * s, center = Offset(c.x + 1.2f * s + dir * 0.4f * s, c.y - 4.6f * s))
}


// ── Paw prints ───────────────────────────────────────────────────────────

/**
 * Paw prints: five giant prints walk across the screen, from the bottom
 * left up to the top right, one at a time (left, right, left…), each
 * pressed in and then fading, in [color] (the profile's own).
 */
private fun DrawScope.drawPawprints(t: Float, seed: Long, color: Color) {
    val rnd = Random(seed)
    val prints = 5
    val shortSide = minOf(size.width, size.height)
    // Big: each print about a fifth of the screen's short side across.
    val r = shortSide * 0.075f
    val from = Offset(size.width * 0.16f, size.height * (0.84f + rnd.nextFloat() * 0.04f))
    val to = Offset(size.width * 0.84f, size.height * (0.16f - rnd.nextFloat() * 0.04f))
    val path = to - from
    val length = path.getDistance().coerceAtLeast(1f)
    val dir = path / length
    val side = Offset(-dir.y, dir.x)
    val angle = kotlin.math.atan2(dir.y, dir.x)
    val gait = r * 1.25f
    val stepEvery = 0.75f
    val fade = 4.2f
    val pad = lighten(color)
    for (i in 0 until prints) {
        val age = t - (0.2f + i * stepEvery)
        if (age < 0f) break
        if (age > fade) continue
        val left = i % 2 == 0
        val c = from + dir * (length * i / (prints - 1)) + side * (if (left) -gait else gait)
        // Pressed in (a little squash), then fading away.
        val press = if (age < 0.18f) age / 0.18f else 1f
        val alpha = (if (age < 0.18f) press else 1f - ((age - 0.18f) / (fade - 0.18f))).coerceIn(0f, 1f) * 0.8f
        drawPaw(c, angle + PI.toFloat() / 2f, r * (1.15f - 0.15f * press), pad.copy(alpha = alpha))
    }
}

/** A paw print centred at [c], toes towards [heading] + 90°. */
private fun DrawScope.drawPaw(c: Offset, heading: Float, r: Float, color: Color) {
    withTransform({
        translate(c.x, c.y)
        rotate(heading * 180f / PI.toFloat(), Offset.Zero)
    }) {
        // The main pad: a soft rounded triangle.
        val padPath = Path().apply {
            moveTo(0f, -r * 0.55f)
            cubicTo(r * 0.95f, -r * 0.6f, r * 1.25f, r * 0.75f, 0f, r * 0.85f)
            cubicTo(-r * 1.25f, r * 0.75f, -r * 0.95f, -r * 0.6f, 0f, -r * 0.55f)
            close()
        }
        drawPath(padPath, color)
        // Four toes in an arc ahead of it.
        val toes = listOf(-1.05f to -0.95f, -0.38f to -1.45f, 0.38f to -1.45f, 1.05f to -0.95f)
        for ((x, y) in toes) drawOval(color, topLeft = Offset(x * r - r * 0.3f, y * r - r * 0.38f), size = Size(r * 0.6f, r * 0.76f))
    }
}

private fun lighten(c: Color): Color = lerp(c, Color.White, 0.25f)

// ── Shooting star shower ─────────────────────────────────────────────────

/**
 * A shower of shooting stars: dozens of meteors streak down across the
 * screen from the upper right, staggered, each with a tail that grows in
 * and burns out. The web draws a third as many (see LiteGlass).
 */
private fun DrawScope.drawStarShower(t: Float, seed: Long) {
    val rnd = Random(seed)
    val unit = effectUnit()
    val n = if (LiteGlass.LIVE) effectCount(34) else 12
    // One shared radiant, like a real shower: everything comes from the same way.
    val angle = (PI.toFloat() * 0.75f) + (rnd.nextFloat() - 0.5f) * 0.2f
    val dir = Offset(cos(angle), sin(angle))
    fun smooth(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }
    repeat(n) {
        // Every star's numbers are drawn every frame, whether or not it's
        // showing yet: skipping a hidden star's draws shifted every star
        // after it, so they jumped about, popping in and out.
        val start = rnd.nextFloat() * 5.2f
        val life = 1.0f + rnd.nextFloat() * 0.8f
        val x0 = (0.15f + rnd.nextFloat() * 1.05f) * size.width
        val y0 = (-0.1f + rnd.nextFloat() * 0.55f) * size.height
        val travel = (260f + rnd.nextFloat() * 220f) * unit
        val tailBase = 60f + rnd.nextFloat() * 70f
        val warm = rnd.nextFloat() < 0.25f
        val stroke = (1.1f + rnd.nextFloat() * 0.9f) * unit
        val p = (t - start) / life
        if (p < 0f || p > 1f) return@repeat
        // Fades in over its first fifth and out over its last third, both
        // eased, so none appears or vanishes all at once.
        val envelope = smooth(p / 0.2f) * smooth((1f - p) / 0.35f)
        if (envelope <= 0.001f) return@repeat
        // (Eased along its path too: quick at first, slowing as it burns out.)
        val along = 1f - (1f - p) * (1f - p)
        val head = Offset(x0 + dir.x * travel * along, y0 + dir.y * travel * along)
        val tailLen = tailBase * unit * (0.35f + 0.65f * envelope)
        val tail = head - dir * tailLen
        val tint = if (warm) Color(0xFFFFE3B0) else Color(0xFFE6EEFF)
        drawLine(
            brush = Brush.linearGradient(listOf(Color.White.copy(alpha = 0f), tint.copy(alpha = 0.6f * envelope), Color.White.copy(alpha = envelope)), start = tail, end = head),
            start = tail, end = head, strokeWidth = stroke, cap = StrokeCap.Round
        )
        drawCircle(Color.White.copy(alpha = 0.28f * envelope), radius = 3.4f * unit, center = head)
        drawCircle(Color.White.copy(alpha = envelope), radius = 1.2f * unit, center = head)
    }
}
