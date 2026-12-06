package com.mediaviewer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.mediaviewer.util.UiToggles
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Loading Animation → Dynamic on a profile: it opens at once (like None)
 * and its parts fade in, in order, each as soon as it's there — the icon
 * and banner, then the profile's colors, then the bio (swiped in from the
 * top), then the tabs and posts. Every stage only changes how things are
 * drawn (never their size or place), so nothing jumps; and each is a draw-
 * phase read, so the profile itself never recomposes for it.
 *
 * With any other loading type every stage starts (and stays) at 1.
 */
class ProfileReveal(active: Boolean) {
    private val start = if (active) 0f else 1f
    /** The icon, banner and the rest of the header. */
    val media = Animatable(start)
    /** The page's colors (from the plain dark sky to the profile's). */
    val colors = Animatable(start)
    /** The bio: how far down it's been revealed. */
    val bio = Animatable(start)
    /** The tabs and everything under them. */
    val rest = Animatable(start)
}

/** The open profile's reveal (read by the header's bio). */
val LocalProfileReveal = compositionLocalOf<ProfileReveal?> { null }

/** Gap between one stage starting and the next. */
private const val STAGGER_MS = 110L
/** The longest a stage waits for its data before showing anyway. */
private const val WAIT_MS = 2_500L

@Composable
fun rememberProfileReveal(did: String, profileLoaded: Boolean, postsLoaded: Boolean): ProfileReveal {
    val reveal = remember(did) { ProfileReveal(UiToggles.dynamicLoading) }
    val profileReady = rememberUpdatedState(profileLoaded)
    val postsReady = rememberUpdatedState(postsLoaded)
    LaunchedEffect(reveal) {
        if (reveal.rest.value >= 1f) return@LaunchedEffect
        launch { reveal.media.animateTo(1f, tween(240, easing = LinearOutSlowInEasing)) }
        delay(STAGGER_MS)
        withTimeoutOrNull(WAIT_MS) { snapshotFlow { profileReady.value }.first { it } }
        launch { reveal.colors.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
        delay(STAGGER_MS)
        launch { reveal.bio.animateTo(1f, tween(340, easing = FastOutSlowInEasing)) }
        delay(STAGGER_MS)
        withTimeoutOrNull(WAIT_MS) { snapshotFlow { postsReady.value }.first { it } }
        reveal.rest.animateTo(1f, tween(260, easing = LinearOutSlowInEasing))
    }
    return reveal
}

/** The page's sky, going from plain dark to the profile's colors with
 *  [ProfileReveal.colors] (its own small composable: the profile itself
 *  doesn't recompose while it does). */
@Composable
fun RevealSky(color: Color, reveal: ProfileReveal, modifier: Modifier = Modifier) {
    val p = reveal.colors.value
    SpaceSky(if (p >= 1f) color else androidx.compose.ui.graphics.lerp(Color.Black, color, p), modifier)
}

/** Fades this (the header) in with [ProfileReveal.media]. */
fun Modifier.revealMedia(reveal: ProfileReveal): Modifier =
    graphicsLayer { alpha = reveal.media.value }

/**
 * The bio's top-down swipe: what's above the moving edge is shown, with a
 * soft edge, and what's below it isn't yet.
 */
fun Modifier.revealTopDown(reveal: ProfileReveal?): Modifier {
    if (reveal == null) return this
    return graphicsLayer {
        // (An offscreen layer only while it's moving: the mask needs it.)
        compositingStrategy = if (reveal.bio.value < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        val p = reveal.bio.value
        drawContent()
        if (p >= 1f) return@drawWithContent
        val edge = 28.dp.toPx()
        val y = (size.height + edge) * p
        drawRect(
            Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = y - edge, endY = y),
            blendMode = BlendMode.DstIn
        )
    }
}

/**
 * Fades what's drawn below [fromY] (px, in this layout; the tabs' top) in
 * with [ProfileReveal.rest], leaving what's above (the header) as it is.
 */
fun Modifier.revealBelow(reveal: ProfileReveal, fromY: () -> Float): Modifier =
    graphicsLayer {
        compositingStrategy = if (reveal.rest.value < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        val a = reveal.rest.value
        if (a >= 1f) return@drawWithContent
        val top = fromY().coerceIn(0f, size.height)
        // (DstOut by (1 - a): what's there keeps a of its opacity.)
        drawRect(Color.Black.copy(alpha = 1f - a), topLeft = Offset(0f, top), size = Size(size.width, size.height - top), blendMode = BlendMode.DstOut)
    }

