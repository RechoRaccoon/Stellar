package com.mediaviewer.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import com.mediaviewer.ui.compat.rememberPlatformView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * "Shooting Star" loading animation (Settings → Loading Animation).
 *
 *  1. [start]: the page you were on stays (a screenshot, as with Stellar)
 *     while a thick, rounded star in Stellar's pink shoots across it from
 *     a random edge. The trail behind it opens up like a tear in space,
 *     with rippling edges, shock-wave rings and sparks, until it covers
 *     the screen: deep violet with stars streaming the way it flew.
 *  2. While the page loads, the trail keeps flowing (a breathing pink
 *     line where the star went, sparks drifting along it).
 *  3. [finish]: the trail dissolves along the way the star went, shedding
 *     sparks, into the loaded page.
 *
 * Nothing stops dead: every part is a function of one clock, eased in and
 * out, and the reveal starts from wherever the flow is.
 */
class ShootingStarController(private val scope: CoroutineScope) {
    var phase by mutableStateOf(PixelPhase.HIDDEN)
        private set

    /** True while anything is drawn (sparks outlive the phase a little). */
    internal var visible by mutableStateOf(false)
        private set
    internal var image by mutableStateOf<ImageBitmap?>(null)
        private set
    internal var fromBlack = false
        private set
    /** This flight's direction and line (fresh each [start]). */
    internal var flight by mutableStateOf(Flight(0f, 0f, 0L))
        private set
    internal var startMs by mutableLongStateOf(0L)
        private set
    /** When the reveal began (0 = not yet). */
    internal var revealMs by mutableLongStateOf(0L)
        private set

    internal var view: com.mediaviewer.ui.compat.PlatformView? = null

    private val mutex = Mutex()
    private var dropImage: Job? = null
    private var linger: Job? = null

    suspend fun start(fromBlack: Boolean = false) = mutex.withLock {
        if (visible && phase == PixelPhase.LOADING) return@withLock
        linger?.cancel(); linger = null
        dropImage?.cancel(); dropImage = null
        phase = PixelPhase.WIPE_IN
        val v = view
        image = if (fromBlack || v == null) null else runCatching { v.captureScreen() }.getOrNull()
        // (No picture of the old page: a black sky for the star to cross
        // instead of the page changing in plain view.)
        this.fromBlack = image == null
        val rnd = kotlin.random.Random(com.mediaviewer.platform.currentTimeMillis())
        flight = Flight(
            angle = (rnd.nextFloat() * 2f * PI).toFloat(),
            offset = rnd.nextFloat() * 2f - 1f,
            seed = rnd.nextLong()
        )
        revealMs = 0L
        startMs = com.mediaviewer.platform.currentTimeMillis()
        visible = true
        // Let the cover reach the screen before the caller swaps the page
        // underneath it.
        withFrameNanos { }
        withFrameNanos { }
        phase = PixelPhase.LOADING
        dropImage = scope.launch {
            // Once the trail covers everything the old page is out of
            // sight: free its picture.
            delay(COVER_MS.toLong() + 60)
            image = null
        }
    }

    suspend fun finish() = mutex.withLock {
        if (!visible || phase == PixelPhase.HIDDEN) { phase = PixelPhase.HIDDEN; return@withLock }
        // The trail has to finish covering (and be seen for a moment)
        // before it can dissolve: a fast load just plays straight through.
        val since = com.mediaviewer.platform.currentTimeMillis() - startMs
        val ready = COVER_MS + HOLD_MS
        if (since < ready) delay(ready - since)
        phase = PixelPhase.WIPE_OUT
        revealMs = com.mediaviewer.platform.currentTimeMillis()
        delay(REVEAL_MS.toLong())
        image = null
        phase = PixelPhase.HIDDEN
        // The last sparks fade over the new page (they take no touches).
        linger = scope.launch {
            delay(LINGER_MS.toLong())
            visible = false
            revealMs = 0L
        }
    }

    internal class Flight(val angle: Float, val offset: Float, val seed: Long)

    companion object {
        /** The star crosses the screen (edge to edge) in this long. */
        internal const val CROSS_MS = 520
        /** By now the trail covers every corner. */
        internal const val COVER_MS = 760
        internal const val HOLD_MS = 140L
        internal const val REVEAL_MS = 560
        internal const val LINGER_MS = 420
    }
}

@Composable
fun rememberShootingStarController(): ShootingStarController {
    val scope = rememberCoroutineScope()
    val view = rememberPlatformView()
    return remember { ShootingStarController(scope) }.also { it.view = view }
}

// ── Drawing ───────────────────────────────────────────────────────────────

private val PINK = Color(0xFFFF4FA1)
private val PINK_LIGHT = Color(0xFFFFB3D9)
private val LILAC = Color(0xFFC9A2FF)
private val DEEP = Color(0xFF0E0616)
private val SPARK_COLORS = arrayOf(PINK, PINK_LIGHT, LILAC, Color.White, PINK)
private val STREAM_DP = floatArrayOf(40f, 110f, 260f)

@Composable
fun ShootingStarOverlay(controller: ShootingStarController, modifier: Modifier = Modifier) {
    if (!controller.visible) return
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { clock.floatValue = (com.mediaviewer.platform.currentTimeMillis() - controller.startMs) / 1000f }
    }
    val img = controller.image
    Box(
        modifier
            .pointerInput(Unit) {
                // Nothing underneath is touchable while the trail is up
                // (the last sparks over the new page don't block it).
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (controller.phase == PixelPhase.HIDDEN) return@awaitEachGesture
                    down.consume()
                    do {
                        val e = awaitPointerEvent()
                        e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                }
            }
            .graphicsLayer { }
            .drawWithCache {
                val flight = controller.flight
                val scene = Scene(size, density, flight)
                val stars = StarField.build(Size(scene.diag, scene.diag), density, flight.seed xor 0x5EEDL, perDp2 = 1500f)
                val sparks = Sparks(flight.seed)
                val bodyPath = Path()
                val glowPath = Path()
                val corePath = Path()
                val starPath = bubblyStar(1f)
                val screen = Rect(0f, 0f, size.width, size.height)
                val maskPaint = Paint()
                onDrawBehind {
                    val t = clock.floatValue
                    val reveal = controller.revealMs.takeIf { it > 0L }
                        ?.let { ((com.mediaviewer.platform.currentTimeMillis() - it) / ShootingStarController.REVEAL_MS.toFloat()).coerceAtLeast(0f) }
                    // The old page (or black) until the trail has covered it.
                    if (t < ShootingStarController.COVER_MS / 1000f + 0.05f && reveal == null) {
                        if (img != null) {
                            drawImage(img, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                        } else if (controller.fromBlack) drawRect(Color.Black)
                    }
                    // The trail, in its own layer so the reveal can wipe it.
                    drawIntoCanvas { it.saveLayer(screen, maskPaint) }
                    withTransform({
                        translate(scene.a.x, scene.a.y)
                        rotate(scene.degrees, Offset.Zero)
                    }) {
                        drawTrail(scene, t, stars, bodyPath, glowPath, corePath)
                        if (reveal != null) {
                            // Dissolves from where the star came in toward
                            // where it went, with a long soft edge.
                            val soft = scene.soft
                            val front = -soft + (scene.length + 2f * soft) * easeInOut(reveal.coerceAtMost(1f))
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0f to Color.Transparent, 1f to Color.Black,
                                    startX = front - soft, endX = front
                                ),
                                topLeft = Offset(-scene.diag, -scene.diag * 2f),
                                size = Size(scene.length + scene.diag * 2f, scene.diag * 4f),
                                blendMode = BlendMode.DstIn
                            )
                        }
                    }
                    drawIntoCanvas { it.restore() }
                    // Sparks, the shock waves and the star go over everything.
                    withTransform({
                        translate(scene.a.x, scene.a.y)
                        rotate(scene.degrees, Offset.Zero)
                    }) {
                        drawRipples(scene, t, reveal)
                        drawSparks(scene, sparks, t, reveal)
                        drawHead(scene, t, starPath)
                    }
                }
            }
    )
}

/** One flight's geometry, in px: it runs along local x from [a] (off one
 *  edge) to [length] (off the other); local y is across the trail. */
private class Scene(size: Size, val density: Float, flight: ShootingStarController.Flight) {
    val diag = hypot(size.width, size.height)
    val dir = Offset(cos(flight.angle), sin(flight.angle))
    val normal = Offset(-dir.y, dir.x)
    val off = flight.offset * 0.16f * minOf(size.width, size.height)
    val margin = 70f * density
    val half = diag / 2f + abs(off) + margin
    val center = Offset(size.width / 2f, size.height / 2f) + normal * off
    val a = center - dir * half
    val length = half * 2f
    val degrees = flight.angle * 180f / PI.toFloat()
    val cross = ShootingStarController.CROSS_MS / 1000f
    val speed = length / cross
    /** Opens fast enough to cover every corner by COVER_MS. */
    val growth = diag / ((ShootingStarController.COVER_MS - ShootingStarController.CROSS_MS) / 1000f).let { it * it }
    val soft = 240f * density
    val radius = 17f * density
    /** Where the screen's middle is, along and across the trail. */
    val mid = Offset(half, -off)

    fun headX(t: Float) = (speed * t).coerceAtMost(length + radius * 4f)
    /** How long ago the star passed [x] (negative: not yet). */
    fun age(x: Float, t: Float) = t - x / speed

    /** Half the trail's width where it's [age] old, rippling. */
    fun halfWidth(age: Float, x: Float, t: Float): Float {
        if (age <= 0f) return 0f
        val start = radius * 0.55f * smooth((age / 0.05f).coerceIn(0f, 1f))
        val open = growth * age * age
        val wobble = 1f + 0.06f * sin(x / (140f * density) * 2f * PI.toFloat() - t * 9f)
        return (start + open) * wobble
    }
}

private fun smooth(x: Float) = x * x * (3f - 2f * x)
private fun easeInOut(x: Float) = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f

private const val SAMPLES = 44

/** Fills [path] with the trail's outline at [scale] of its half-width
 *  (capped at [cap]), from the tail to the head. */
private fun Scene.outline(path: Path, t: Float, scale: Float, cap: Float, extra: Float = 0f) {
    path.reset()
    val head = headX(t)
    val end = head.coerceAtMost(length)
    if (end <= 0f) return
    val ys = FloatArray(SAMPLES + 1)
    for (i in 0..SAMPLES) {
        val x = end * i / SAMPLES
        ys[i] = (halfWidth(age(x, t), x, t) * scale + extra).coerceAtMost(cap)
    }
    path.moveTo(0f, -ys[0])
    for (i in 1..SAMPLES) path.lineTo(end * i / SAMPLES, -ys[i])
    // A point at the head: the star sits on it.
    path.lineTo(head, 0f)
    for (i in SAMPLES downTo 0) path.lineTo(end * i / SAMPLES, ys[i])
    path.close()
}

/** A colour per stop along the trail, from [ageAlpha] of each stop's age. */
private fun Scene.alongTrail(t: Float, color: Color, ageAlpha: (Float) -> Float): Brush {
    val end = headX(t).coerceAtLeast(1f)
    val stops = Array(9) { i ->
        val f = i / 8f
        f to color.copy(alpha = ageAlpha(age(end * f, t)).coerceIn(0f, 1f))
    }
    return Brush.horizontalGradient(*stops, startX = 0f, endX = end)
}

private fun DrawScope.drawTrail(s: Scene, t: Float, stars: StarField, body: Path, glow: Path, core: Path) {
    val big = s.diag * 1.5f
    // Soft aura just outside the body (two widening veils).
    s.outline(glow, t, 1.18f, big, 26f * s.density)
    drawPath(glow, s.alongTrail(t, LILAC) { a -> 0.22f * exp(-a * 1.2f) })
    s.outline(glow, t, 1.08f, big, 10f * s.density)
    drawPath(glow, s.alongTrail(t, PINK) { a -> 0.35f * exp(-a * 1.5f) })
    // The body: deep space, with stars streaming the way the star flew.
    s.outline(body, t, 1f, big)
    drawPath(body, DEEP)
    clipPath(body) {
        // (Built as a square the size of the screen's diagonal around its
        // middle, so the rotated field reaches every corner.)
        translate(s.mid.x - s.diag / 2f, s.mid.y - s.diag / 2f) {
            inset(0f, 0f, size.width - s.diag, size.height - s.diag) {
                drawStarField(stars, t, STREAM_DP)
            }
        }
        // The rim: a thin bright line along the rippling edges.
        drawPath(body, s.alongTrail(t, PINK_LIGHT) { a -> 0.55f * exp(-a * 2.2f) }, style = Stroke(width = 3f * s.density))
    }
    // The nebula along the star's path: bright just behind it, then a
    // slow breathing glow that stays while the page loads.
    val breathe = 0.5f + 0.5f * sin(t * 2.4f)
    s.outline(glow, t, 0.55f, 70f * s.density + 40f * s.density * breathe)
    drawPath(glow, s.alongTrail(t, PINK) { a -> maxOf(0.6f * exp(-a * 1.8f), (0.13f + 0.06f * breathe) * smooth((a / 0.4f).coerceIn(0f, 1f))) })
    s.outline(core, t, 0.2f, 7f * s.density + 3f * s.density * breathe)
    drawPath(core, s.alongTrail(t, Color.White) { a -> maxOf(0.9f * exp(-a * 3f), 0.22f + 0.08f * breathe) })
}

/** Shock waves the star leaves behind it as it goes: rings that widen
 *  across the trail and fade, like space bending back. */
private fun DrawScope.drawRipples(s: Scene, t: Float, reveal: Float?) {
    val life = 0.65f
    val every = 0.055f
    val fade = if (reveal == null) 1f else (1f - reveal * 2f).coerceIn(0f, 1f)
    if (fade <= 0f) return
    var born = 0f
    while (born < s.cross) {
        val a = t - born
        if (a in 0f..life) {
            val p = a / life
            val r = s.radius * (0.8f + 9f * (1f - (1f - p) * (1f - p)))
            val x = s.speed * born
            drawOval(
                color = if (((born / every).toInt() and 1) == 0) PINK_LIGHT else LILAC,
                topLeft = Offset(x - r * 0.45f, -r),
                size = Size(r * 0.9f, r * 2f),
                alpha = 0.45f * (1f - p) * fade,
                style = Stroke(width = (2.6f * (1f - p) + 0.6f) * s.density)
            )
        }
        born += every
    }
}

/** Every spark, fixed per flight: when it's born, where, how it drifts. */
private class Sparks(seed: Long) {
    val n = 150
    val trail = 90 // shed by the star as it passes; the rest flow while loading / dissolve
    val born = FloatArray(n); val life = FloatArray(n)
    val y0 = FloatArray(n); val vx = FloatArray(n); val vy = FloatArray(n)
    val size = FloatArray(n); val swirl = FloatArray(n); val color = IntArray(n); val along = FloatArray(n)
    init {
        val r = kotlin.random.Random(seed)
        for (i in 0 until n) {
            born[i] = r.nextFloat()
            life[i] = 0.45f + r.nextFloat() * 0.75f
            y0[i] = (r.nextFloat() * 2f - 1f)
            vx[i] = r.nextFloat()
            vy[i] = (r.nextFloat() * 2f - 1f)
            size[i] = 0.8f + r.nextFloat() * r.nextFloat() * 2.6f
            swirl[i] = r.nextFloat() * 6.28f
            color[i] = r.nextInt(SPARK_COLORS.size)
            along[i] = r.nextFloat()
        }
    }
}

private fun DrawScope.drawSpark(x: Float, y: Float, radius: Float, color: Color, alpha: Float) {
    if (alpha <= 0.01f) return
    drawCircle(color, radius * 3.2f, Offset(x, y), alpha = alpha * 0.22f)
    drawCircle(color, radius, Offset(x, y), alpha = alpha)
}

private fun DrawScope.drawSparks(s: Scene, p: Sparks, t: Float, reveal: Float?) {
    val d = s.density
    val revealT = reveal?.let { it * ShootingStarController.REVEAL_MS / 1000f }
    for (i in 0 until p.n) {
        val c = SPARK_COLORS[p.color[i]]
        val r = p.size[i] * d
        if (i < p.trail) {
            // Shed from the star as it passes, flung out to the sides and
            // left drifting back.
            val bornAt = p.born[i] * (s.cross + 0.08f)
            val a = t - bornAt
            if (a < 0f || a > p.life[i]) continue
            val q = a / p.life[i]
            val x0 = s.speed * bornAt
            val x = x0 - (60f + 220f * p.vx[i]) * d * a
            val spread = (40f + 150f * abs(p.vy[i])) * d * (1f - (1f - q) * (1f - q))
            val y = p.y0[i] * 6f * d + (if (p.vy[i] < 0f) -spread else spread) + sin(a * 9f + p.swirl[i]) * 5f * d
            drawSpark(x, y, r, c, (1f - q) * (1f - q))
        } else if (revealT == null) {
            // While loading: sparks drift along the star's path, born and
            // fading in turn, forever.
            if (t < s.cross * 0.6f) continue
            val period = p.life[i] + 0.6f
            val local = (t - s.cross * 0.6f + p.born[i] * period) % period
            if (local > p.life[i] * 1.6f) continue
            val q = (local / (p.life[i] * 1.6f)).coerceIn(0f, 1f)
            val x = s.mid.x + (p.along[i] - 0.5f) * s.diag + (120f + 200f * p.vx[i]) * d * local
            val y = p.y0[i] * (40f + 90f * abs(p.vy[i])) * d + sin(local * 3f + p.swirl[i]) * 10f * d
            drawSpark(x, y, r, c, sin(q * PI.toFloat()) * 0.9f)
        } else {
            // Dissolving: sparks rise out of the trail's fading edge and
            // carry on the way the star went.
            val bornAt = p.born[i] * ShootingStarController.REVEAL_MS / 1000f
            val a = revealT - bornAt
            if (a < 0f || a > p.life[i]) continue
            val q = a / p.life[i]
            val frontAt = -s.soft + (s.length + 2f * s.soft) * easeInOut((bornAt * 1000f / ShootingStarController.REVEAL_MS).coerceIn(0f, 1f))
            val x = frontAt - s.soft * 0.5f + (90f + 240f * p.vx[i]) * d * a
            val y = s.mid.y + p.y0[i] * s.diag * 0.5f + p.vy[i] * 30f * d * a
            drawSpark(x, y, r * 1.2f, c, (1f - q) * 0.95f)
        }
    }
}

/** The star itself: thick and rounded (a five-point star, its corners
 *  softened by a round stroke of the same colour), spinning as it flies,
 *  with a glow and a glossy highlight. */
private fun DrawScope.drawHead(s: Scene, t: Float, star: Path) {
    val x = s.headX(t)
    if (x > s.length + s.radius * 3f) return
    val r = s.radius
    // Glow and flare.
    drawCircle(
        Brush.radialGradient(listOf(PINK.copy(alpha = 0.55f), PINK.copy(alpha = 0f)), center = Offset(x, 0f), radius = r * 3.4f),
        r * 3.4f, Offset(x, 0f)
    )
    drawCircle(
        Brush.radialGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0f)), center = Offset(x, 0f), radius = r * 7f),
        r * 7f, Offset(x, 0f)
    )
    withTransform({
        translate(x, 0f)
        rotate(t * 420f, Offset.Zero)
        scale(r, r, Offset.Zero)
    }) {
        drawPath(star, PINK)
        drawPath(star, PINK, style = Stroke(width = 0.5f, join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawPath(star, Color.White.copy(alpha = 0.35f), style = Stroke(width = 0.12f, join = StrokeJoin.Round))
    }
    // The gloss stays up-left on screen however the star turns.
    val up = Offset(-0.32f, -0.38f)
    val a = -s.degrees * PI.toFloat() / 180f
    val g = Offset(up.x * cos(a) - up.y * sin(a), up.x * sin(a) + up.y * cos(a)) * r
    drawCircle(Color.White, r * 0.22f, Offset(x + g.x, g.y), alpha = 0.6f)
}

/** A five-point star of outer radius [r] around the origin, fat in the
 *  middle (inner radius 0.58). */
private fun bubblyStar(r: Float): Path = Path().apply {
    val inner = r * 0.58f
    for (i in 0 until 10) {
        val rad = if (i % 2 == 0) r * 0.78f else inner * 0.78f
        val ang = -PI.toFloat() / 2f + i * PI.toFloat() / 5f
        val px = cos(ang) * rad; val py = sin(ang) * rad
        if (i == 0) moveTo(px, py) else lineTo(px, py)
    }
    close()
}
