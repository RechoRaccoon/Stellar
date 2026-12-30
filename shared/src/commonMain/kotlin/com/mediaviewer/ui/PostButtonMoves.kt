package com.mediaviewer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.mediaviewer.ui.compat.HapticFeedbackConstants
import com.mediaviewer.ui.compat.rememberPlatformView
import com.mediaviewer.ui.theme.LocalIconAlwaysLit
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.ui.theme.RoundedCornerShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** How a button of a post in v3's Timeline plays when it's pressed. Taking
 *  it back plays the other way around, without the fireworks. */
internal enum class ButtonMove {
    /** Like: turns over once like a coin, with a few sparks. */
    SPIN,
    /** Repost: goes all the way around, its arrows leaving trails. */
    TURN,
    /** Save: the old one leaves through the top, the new one lands from below. */
    RISE,
    /** Download, Downvote: the old one falls out through the bottom, the new one falls in
     *  from the top. Never up, not even to settle. */
    FALL,
    /** Share: flips over forwards as it takes off, and comes back down. */
    FLIP
}

/** Fast, a bit past the end, and back. */
private fun past(x: Float, by: Float = 1.9f): Float { val t = x - 1f; return 1f + (by + 1f) * t * t * t + by * t * t }
private fun out(x: Float): Float = 1f - (1f - x).pow(3)
/** Slow, fast, slow. */
private fun ease(x: Float): Float = x * x * (3f - 2f * x)
/** Where [x] is between [from] and [to], from 0 to 1. */
private fun part(x: Float, from: Float, to: Float): Float = ((x - from) / (to - from)).coerceIn(0f, 1f)
/** Up to 1 and back down. */
private fun hump(x: Float): Float = sin(x * PI.toFloat())

/**
 * The icon in one of those buttons: white, and [lit] on a white cell once
 * it's [on] (the cell moves with it: it's what was pressed). It plays
 * whenever [on] changes (also from a double tap or the shortcuts wheel), or
 * when [presses] goes up, for one that has nothing to turn on. While what it
 * opened is [open] it's [openIcon] instead.
 */
@Composable
internal fun PostButtonIcon(
    move: ButtonMove, off: ImageVector, on: Boolean, lit: Color, label: String,
    still: Boolean, onIcon: ImageVector = off, presses: Int = 0, open: Boolean = false, openIcon: ImageVector? = null,
    onPlaying: (Boolean) -> Unit = {}
) {
    val play = remember { Animatable(1f) }
    // What the last play ended on: until the next one has started, that's
    // still what shows (or the new icon would flash first).
    var shown by remember { mutableStateOf(on) }
    var played by remember { mutableStateOf(presses) }
    val view = rememberPlatformView()
    LaunchedEffect(on, presses) {
        if (shown == on && played == presses) return@LaunchedEffect
        play.snapTo(if (still) 1f else 0f)
        shown = on; played = presses
        if (still) return@LaunchedEffect
        // (A second, lighter tick as it lands.)
        launch { delay(LANDS); runCatching { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } }
        onPlaying(true)
        play.animateTo(1f, Motion.asGiven(LASTS, LinearEasing))
        onPlaying(false)
    }
    val waiting = shown != on || played != presses
    fun at() = if (waiting) 0f else play.value
    val back = !on && move != ButtonMove.FLIP
    val swap by animateFloatAsState(if (open) 1f else 0f, Motion.burst(), label = "buttonOpen")

    CompositionLocalProvider(LocalIconAlwaysLit provides true) { Box(
        Modifier.fillMaxSize().drawBehind { val p = at(); if (p > 0f && p < 1f && !back) fireworks(move, p) }
            .then(if (move == ButtonMove.RISE || move == ButtonMove.FALL) Modifier.clipToBounds() else Modifier),
        contentAlignment = Alignment.Center
    ) {
        val size = Modifier.size(26.dp)
        // (As big either way, so the cell is all that's added.)
        fun Modifier.cell(lit: Boolean) = if (lit) this.background(Color.White, RoundedCornerShape(12.dp)).size(28.dp).padding(3.dp) else this.size(28.dp).padding(1.dp)
        fun GraphicsLayerScope.closed() { rotationZ += swap * 90f; alpha *= (1f - swap * 1.4f).coerceIn(0f, 1f) }
        // What it was…
        if (waiting || play.isRunning) Icon(
            if (on) off else onIcon, contentDescription = null, tint = if (on || move == ButtonMove.FLIP) Color.White else lit,
            modifier = Modifier.graphicsLayer { leave(move, at(), back); closed() }.cell(!on && move != ButtonMove.FLIP)
        )
        // …and what it is.
        Icon(
            if (on) onIcon else off, contentDescription = com.mediaviewer.i18n.tr(label), tint = if (on) lit else Color.White,
            modifier = Modifier.graphicsLayer { arrive(move, at(), back); closed() }.cell(on)
        )
        if (openIcon != null) Icon(
            openIcon, contentDescription = null, tint = Color.White,
            modifier = size.graphicsLayer { rotationZ = (swap - 1f) * 90f; alpha = (swap * 1.4f - 0.4f).coerceIn(0f, 1f) }
        )
    } }
}

private const val LASTS = 560
/** Share opens something over itself: as much of its flip as is worth seeing first. */
internal const val FLIP_SEEN = 260L
private const val LANDS = 230L
/** When the old icon becomes the new one, for a move that does it in place. */
private const val CHANGES = 0.14f
/** (Like's is edge on to you just then.) */
private fun changes(move: ButtonMove) = if (move == ButtonMove.SPIN) 0.31f else CHANGES

private fun GraphicsLayerScope.leave(move: ButtonMove, p: Float, back: Boolean) {
    when (move) {
        ButtonMove.RISE -> {
            val up = if (back) 1f else -1f
            val q = part(p, 0f, 0.3f)
            // Save crouches first, then shoots off, stretched by its speed.
            translationY = if (up > 0f) up * 40.dp.toPx() * out(q)
            else up * 40.dp.toPx() * (q * q * 1.25f - q * 0.25f)
            scaleY = 1f + 0.35f * q; scaleX = 1f - 0.2f * q
            alpha = if (p >= 0.3f) 0f else 1f
        }
        ButtonMove.FALL -> {
            val q = part(p, 0f, 0.3f)
            translationY = 40.dp.toPx() * q * q
            alpha = if (p >= 0.3f) 0f else 1f
        }
        else -> { inPlace(move, p, back); alpha = if (p < changes(move)) 1f else 0f }
    }
}

private fun GraphicsLayerScope.arrive(move: ButtonMove, p: Float, back: Boolean) {
    when (move) {
        ButtonMove.RISE -> {
            val up = if (back) 1f else -1f
            val q = part(p, 0.16f, 0.72f)
            // Save lands from below and overshoots a little. Taken back, it
            // stops at rest.
            translationY = if (up > 0f) 40.dp.toPx() * (1f - out(q))
            else -up * 40.dp.toPx() * (1f - past(q, 2.4f))
            // Squashed as it lands, then itself again.
            val land = hump(part(p, 0.45f, 0.95f))
            scaleY = 1f - 0.2f * land; scaleX = 1f + 0.16f * land
            alpha = if (p < 0.16f) 0f else 1f
        }
        ButtonMove.FALL -> {
            translationY = -40.dp.toPx() * (1f - out(part(p, 0.16f, 0.72f)))
            alpha = if (p < 0.16f) 0f else 1f
        }
        else -> { inPlace(move, p, back); alpha = if (p < changes(move)) 0f else 1f }
    }
}

private fun GraphicsLayerScope.inPlace(move: ButtonMove, p: Float, back: Boolean) {
    // (Far enough away that an icon turning towards you doesn't bulge.)
    cameraDistance = 12f * density
    val way = if (back) -1f else 1f
    when (move) {
        ButtonMove.SPIN -> {
            // Half a turn each way it goes: the heart it was turns its edge to
            // you, and the one it is now turns on from there. (It's small:
            // more turns than that were only a flicker.)
            val turned = ease(part(p, 0f, 0.62f))
            rotationY = way * 180f * if (turned < 0.5f) turned else turned - 1f
            // A little smaller edge on, then one soft pop.
            val s = 1f - 0.12f * hump(turned) + (if (back) 0f else 0.16f) * hump(part(p, 0.4f, 0.95f))
            scaleX = s; scaleY = s
        }
        ButtonMove.TURN -> {
            rotationZ = way * 360f * past(p, 1.4f)
            val s = 1f - 0.22f * hump(part(p, 0f, 0.35f)) + 0.2f * hump(part(p, 0.3f, 0.9f))
            scaleX = s; scaleY = s
        }
        else -> {
            rotationX = -360f * past(p, 1.2f)
            val air = hump(part(p, 0f, 0.8f))
            translationY = -7.dp.toPx() * air
            translationX = 4.dp.toPx() * air
            val s = 1f + 0.18f * air
            scaleX = s; scaleY = s
        }
    }
}

/** What flies around the icon meanwhile: white, as the button is in the color. */
private fun DrawScope.fireworks(move: ButtonMove, p: Float) {
    val lit = Color.White
    when (move) {
        ButtonMove.SPIN -> {
            val q = part(p, 0.31f, 1f)
            if (q <= 0f || q >= 1f) return
            // Sparks, once it's turned over. (The ring and
            // the big heart are the Like Animation's.)
            repeat(6) { i ->
                val angle = (i / 6f) * 2f * PI.toFloat() - PI.toFloat() / 2f
                val far = (13f + 8f * out(q)).dp.toPx()
                drawCircle(
                    lit, radius = 1.6f.dp.toPx() * (1f - q * q),
                    center = center + Offset(cos(angle), sin(angle)) * far, alpha = 1f - q * q
                )
            }
        }
        ButtonMove.TURN -> {
            val r = 17.dp.toPx()
            val turned = 360f * past(p, 1.4f)
            val tail = 110f * hump(part(p, 0f, 0.8f))
            // One behind each arrow.
            for (half in 0..1) drawArc(
                lit, startAngle = turned + half * 180f - tail, sweepAngle = tail, useCenter = false,
                topLeft = center - Offset(r, r), size = Size(r * 2f, r * 2f),
                style = Stroke(2.dp.toPx(), cap = StrokeCap.Round), alpha = 1f - p
            )
        }
        ButtonMove.RISE, ButtonMove.FALL -> {
            // Lines rushing past on both sides, the way it goes.
            val up = if (move == ButtonMove.RISE) -1f else 1f
            val q = part(p, 0f, 0.6f)
            if (q >= 1f) return
            for (i in 0..3) {
                val x = center.x + (if (i % 2 == 0) -1f else 1f) * (if (i < 2) 15f else 19f).dp.toPx()
                val y = center.y - up * (if (i < 2) 14f else 4f).dp.toPx() + up * 30.dp.toPx() * out(q)
                drawLine(lit, Offset(x, y), Offset(x, y - up * 9.dp.toPx() * hump(q)), 1.5.dp.toPx(), StrokeCap.Round, alpha = 1f - q)
            }
        }
        ButtonMove.FLIP -> {
            // Its wind, left behind.
            val q = part(p, 0.05f, 0.7f)
            if (q <= 0f || q >= 1f) return
            for (i in -1..1) {
                val y = center.y + i * 7.dp.toPx()
                val x = center.x - (10f + 8f * out(q)).dp.toPx()
                drawLine(lit, Offset(x, y), Offset(x - (if (i == 0) 9f else 5f).dp.toPx() * hump(q), y), 1.5.dp.toPx(), StrokeCap.Round, alpha = 1f - q)
            }
        }
    }
}
