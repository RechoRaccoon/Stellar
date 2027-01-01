package com.mediaviewer.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import com.mediaviewer.util.UiToggles
import androidx.compose.animation.core.spring as coreSpring
import androidx.compose.animation.core.tween as coreTween

/*
 * How everything in Stellar moves (the rules are in CLAUDE.md). The app
 * imports its tween and spring from here instead of Compose's own, as it
 * does its rounded corners: in v3 a time asked for becomes the nearest of
 * three, on one curve, and every spring is the same one. In v2 they're
 * exactly Compose's.
 */
object Motion {
    /** Something small changes where it is: a press, a fade, an icon, a tick. */
    const val QUICK = 100
    /** Something moves or opens: a popup, a menu, a tab, a row. */
    const val STANDARD = 160
    /** Something the size of the screen: a page, a side menu, the comments. */
    const val LARGE = 220
    /** A stack's posts on their way to their places, and back: they're
     *  meant to be seen going, so it's a little longer… */
    const val FLIGHT = 280

    /** Off at full speed from the first frame, then easing into place: most
     *  of the way there in the first third. (A curve that has to pick up
     *  speed first feels heavy.) */
    val EASE: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    /** …and at full speed from the start too, but spread over the way. */
    val GLIDE: Easing = CubicBezierEasing(0.3f, 0.9f, 0.45f, 1f)

    /** What pops or follows a finger: quick, going a hair past and back. */
    const val DAMPING = 0.82f
    const val STIFFNESS = 900f

    /** For something pulled open by hand (a post's text): one swing past the
     *  end and a soft landing, as big as the pull was fast. [force] is 0 for
     *  a tap, which hardly bounces, up to 1 for a hard flick. (Any looser
     *  than that and it wobbles.) */
    fun <T> bounce(force: Float = 1f): SpringSpec<T> = coreSpring(dampingRatio = DAMPING - (DAMPING - 0.46f) * force, stiffness = 520f - 180f * force)

    /** For a button spinning around to its other side: a little too far, and
     *  back. */
    fun <T> spin(): SpringSpec<T> = coreSpring(dampingRatio = 0.58f, stiffness = 260f)

    /** For the shortcuts wheel, thrown open by a hold: out in a flash, a
     *  little too far, and back. */
    fun <T> burst(): SpringSpec<T> = coreSpring(dampingRatio = 0.55f, stiffness = 1100f)

    /** [ms] exactly as given, in v3 too: for sliding from post to post, which
     *  has its own time (the owner's rule: any faster feels rushed). */
    fun <T> asGiven(ms: Int, easing: Easing = FastOutSlowInEasing): TweenSpec<T> = coreTween(ms, easing = easing)

    /** Longer than this isn't the UI moving but something playing (a loop, a
     *  loading shimmer): it keeps its own time. */
    private const val PLAYING = 600
    /** One thing after another never waits longer than this. */
    private const val MAX_STAGGER = 40

    private val v3: Boolean get() = UiToggles.v3Ui

    /** The web: the UI doesn't animate (a browser, a phone's especially,
     *  can't draw every frame of it smoothly). What plays (a loop, a
     *  spinner) keeps its time; swiping between posts keeps its own. */
    val still: Boolean = com.mediaviewer.platform.currentPlatform == com.mediaviewer.platform.PlatformKind.WEB

    internal fun <T> tweenFor(ms: Int, delay: Int, easing: Easing): TweenSpec<T> =
        if (still && ms in 1..PLAYING && easing !== LinearEasing) coreTween(0)
        else if (!v3 || ms <= 0 || ms > PLAYING || easing === LinearEasing) coreTween(ms, delay, easing)
        else coreTween(if (ms <= 150) QUICK else if (ms <= 260 && ms != LARGE) STANDARD else LARGE, delay.coerceAtMost(MAX_STAGGER), EASE)

    internal fun <T> springFor(damping: Float, stiffness: Float, threshold: T?): SpringSpec<T> =
        if (still) coreSpring(1f, 100_000f, threshold)
        else if (v3) coreSpring(DAMPING, STIFFNESS, threshold) else coreSpring(damping, stiffness, threshold)
}

fun <T> tween(durationMillis: Int = 300, delayMillis: Int = 0, easing: Easing = FastOutSlowInEasing): TweenSpec<T> =
    Motion.tweenFor(durationMillis, delayMillis, easing)

fun <T> spring(
    dampingRatio: Float = Spring.DampingRatioNoBouncy, stiffness: Float = Spring.StiffnessMedium, visibilityThreshold: T? = null
): SpringSpec<T> = Motion.springFor(dampingRatio, stiffness, visibilityThreshold)

/** For animations that would otherwise be left on Compose's default (which
 *  v2 keeps: [v2Stiffness] is the one that kind of animation has). */
fun <T> motion(v2Stiffness: Float = Spring.StiffnessMediumLow): FiniteAnimationSpec<T> =
    if (UiToggles.v3Ui) tween(Motion.STANDARD) else coreSpring(stiffness = v2Stiffness)
