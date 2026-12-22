package com.mediaviewer.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The stars every space background draws (the page sky, the login page,
 * the Space loading animation, VRM's scene cards): three layers — far,
 * middle, near — that drift at different speeds, which is what reads as
 * depth (parallax).
 *
 * Most stars are pin-pricks; a few have the four-point diffraction spikes
 * real bright stars show in a photo (the brightest also a fainter
 * diagonal pair). The spiky ones are small bitmaps drawn once per screen
 * density ([StarSprites]) and then stamped, so a frame costs one image
 * draw per spiky star instead of a handful of gradient paths.
 */
internal class StarField(
    /** 0..1 across, 0..1 down. */
    val x: FloatArray, val y: FloatArray,
    /** Pin-prick radius in px (spiky stars: the sprite's scale). */
    val r: FloatArray,
    val alpha: FloatArray,
    /** Index into [STAR_TINTS]. */
    val tint: IntArray,
    /** 0 = pin-prick, 1 = small spiky, 2 = bright spiky. */
    val kind: IntArray,
    /** 0 = far, 1 = middle, 2 = near. */
    val layer: IntArray,
    /** 0 = steady; otherwise twinkle depth (0..1). */
    val twinkleDepth: FloatArray, val twinkleSpeed: FloatArray, val twinklePhase: FloatArray
) {
    val count get() = x.size

    companion object {
        /** [perDp2]: one star per this many square dp (fewer on big screens
         *  would look sparse; more costs draw time). */
        fun build(size: Size, density: Float, seed: Long, perDp2: Float = 1700f, maxStars: Int = 750): StarField {
            val rnd = kotlin.random.Random(seed)
            val areaDp = (size.width / density) * (size.height / density)
            val n = (areaDp / perDp2).toInt().coerceIn(40, maxStars)
            val x = FloatArray(n); val y = FloatArray(n); val r = FloatArray(n); val a = FloatArray(n)
            val tint = IntArray(n); val kind = IntArray(n); val layer = IntArray(n)
            val td = FloatArray(n); val ts = FloatArray(n); val tp = FloatArray(n)
            for (i in 0 until n) {
                x[i] = rnd.nextFloat(); y[i] = rnd.nextFloat()
                val roll = rnd.nextFloat()
                kind[i] = when { roll < 0.018f -> 2; roll < 0.085f -> 1; else -> 0 }
                // The far layer has the most (and faintest) stars, the near
                // one the fewest; every spiky star is near or middle.
                layer[i] = when {
                    kind[i] == 2 -> 2
                    kind[i] == 1 -> if (rnd.nextFloat() < 0.5f) 2 else 1
                    else -> { val l = rnd.nextFloat(); if (l < 0.62f) 0 else if (l < 0.9f) 1 else 2 }
                }
                val s = rnd.nextFloat()
                r[i] = when (kind[i]) {
                    0 -> (0.22f + 0.1f * layer[i] + 0.38f * s * s * s) * density
                    1 -> 0.75f + 0.35f * s
                    else -> 0.8f + 0.3f * s
                }
                a[i] = when (kind[i]) {
                    0 -> (0.18f + 0.12f * layer[i]) + 0.6f * rnd.nextFloat().pow(1.8f)
                    else -> 0.7f + 0.3f * rnd.nextFloat()
                }
                val c = rnd.nextFloat()
                tint[i] = when { c < 0.66f -> 0; c < 0.86f -> 1; c < 0.97f -> 2; else -> 3 }
                if (rnd.nextFloat() < 0.32f) {
                    td[i] = 0.3f + 0.5f * rnd.nextFloat()
                    ts[i] = (0.25f + 0.9f * rnd.nextFloat()) * 2f * PI.toFloat()
                    tp[i] = rnd.nextFloat() * 2f * PI.toFloat()
                }
            }
            return StarField(x, y, r, a, tint, kind, layer, td, ts, tp)
        }
    }
}

/** White, blue-white, warm, and a rare red giant. */
internal val STAR_TINTS = arrayOf(
    Color(0xFFFFFFFF), Color(0xFFD6E4FF), Color(0xFFFFEBCC), Color(0xFFFFC9B0)
)

/** Drift per layer, dp per second (far, middle, near): the page sky's. */
internal val SKY_DRIFT_DP = floatArrayOf(0.35f, 0.9f, 1.8f)

/**
 * Draws [f] at time [t] (seconds). [driftDp] moves each layer to the
 * right at its own speed (wrapping around); [twinkle] false holds every
 * star at its steady brightness.
 */
internal fun DrawScope.drawStarField(f: StarField, t: Float, driftDp: FloatArray, twinkle: Boolean = true, field: Size = size) {
    val sprites = StarSprites.forDensity(density)
    val w = field.width; val h = field.height
    // A margin as wide as the biggest sprite, so a star wraps off one edge
    // before it appears at the other.
    val margin = sprites.maxHalf
    val span = w + margin * 2f
    for (i in 0 until f.count) {
        var a = f.alpha[i]
        val depth = f.twinkleDepth[i]
        var wave = 0f
        if (twinkle && depth > 0f) {
            // Two slightly detuned waves read as atmospheric scintillation
            // rather than a mechanical blink.
            wave = 0.5f + 0.35f * sin(t * f.twinkleSpeed[i] + f.twinklePhase[i]) +
                0.15f * sin(t * f.twinkleSpeed[i] * 2.3f + f.twinklePhase[i] * 1.7f)
            a *= (1f - depth * wave).coerceIn(0.05f, 1f)
        }
        val shift = driftDp[f.layer[i]] * density * t
        var px = (f.x[i] * span + shift) % span
        if (px < 0f) px += span
        px -= margin
        val py = f.y[i] * h
        val c = STAR_TINTS[f.tint[i]]
        when (val k = f.kind[i]) {
            0 -> drawCircle(c.copy(alpha = a), radius = f.r[i], center = Offset(px, py))
            else -> {
                val img = sprites.image(k, f.tint[i])
                // Twinkling spiky stars also flare a little.
                val scale = f.r[i] * (1f + 0.12f * (1f - depth * wave))
                val dw = (img.width * scale).roundToInt()
                val dh = (img.height * scale).roundToInt()
                drawImage(
                    img,
                    dstOffset = IntOffset((px - dw / 2f).roundToInt(), (py - dh / 2f).roundToInt()),
                    dstSize = IntSize(dw, dh),
                    alpha = a.coerceIn(0f, 1f)
                )
            }
        }
    }
}

/** The spiky stars' bitmaps, drawn once per density. */
internal class StarSprites private constructor(density: Float) {
    private val small = Array(STAR_TINTS.size) { draw(density, STAR_TINTS[it], spikeDp = 3.4f, bright = false) }
    private val bright = Array(STAR_TINTS.size) { draw(density, STAR_TINTS[it], spikeDp = 7.5f, bright = true) }
    /** Half the biggest sprite's width (scaled up to the largest draw). */
    val maxHalf = bright[0].width * 0.7f

    fun image(kind: Int, tint: Int): ImageBitmap = if (kind == 2) bright[tint] else small[tint]

    companion object {
        private var cached: StarSprites? = null
        private var cachedDensity = 0f

        fun forDensity(density: Float): StarSprites {
            val c = cached
            if (c != null && cachedDensity == density) return c
            return StarSprites(density).also { cached = it; cachedDensity = density }
        }

        private fun draw(density: Float, color: Color, spikeDp: Float, bright: Boolean): ImageBitmap {
            val len = spikeDp * density
            val px = ceil(len * 2f + 2f).toInt()
            val img = ImageBitmap(px, px)
            val c = Offset(px / 2f, px / 2f)
            CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, Canvas(img), Size(px.toFloat(), px.toFloat())) {
                // A soft glow round the core.
                drawCircle(
                    Brush.radialGradient(listOf(color.copy(alpha = if (bright) 0.4f else 0.28f), color.copy(alpha = 0f)), center = c, radius = len * 0.42f),
                    radius = len * 0.42f, center = c
                )
                // Diffraction spikes: thin wedges fading out to their tips.
                fun spike(angle: Float, length: Float, halfWidth: Float, strength: Float) {
                    val dx = cos(angle); val dy = sin(angle)
                    val tip = Offset(c.x + dx * length, c.y + dy * length)
                    val path = Path().apply {
                        moveTo(c.x - dy * halfWidth, c.y + dx * halfWidth)
                        lineTo(tip.x, tip.y)
                        lineTo(c.x + dy * halfWidth, c.y - dx * halfWidth)
                        close()
                    }
                    drawPath(path, Brush.linearGradient(listOf(color.copy(alpha = strength), color.copy(alpha = 0f)), start = c, end = tip))
                }
                val half = (if (bright) 0.55f else 0.4f) * density
                for (q in 0 until 4) spike(q * PI.toFloat() / 2f, len, half, 0.95f)
                if (bright) for (q in 0 until 4) spike(PI.toFloat() / 4f + q * PI.toFloat() / 2f, len * 0.42f, half * 0.6f, 0.45f)
                // The core: white-hot in the middle, the star's color round it.
                val core = (if (bright) 1.35f else 0.95f) * density
                drawCircle(
                    Brush.radialGradient(listOf(Color.White, color, color.copy(alpha = 0f)), center = c, radius = core),
                    radius = core, center = c
                )
            }
            return img
        }
    }
}
