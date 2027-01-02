package com.mediaviewer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.mediaviewer.i18n.tr
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.ui.theme.spring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How far down a page stays while it's read again: clear of the mark. */
@Composable
private fun rememberHeld(): Float {
    val top = rememberTopCutoutClearance()
    return with(LocalDensity.current) { (top + 44.dp).toPx() }
}

/**
 * v3: a page pulled down past its top is read again. It follows the finger,
 * a little behind it, and waits a little way down until everything new is in.
 */
internal class PullRefresh(private val scope: CoroutineScope, private val held: Float) {
    /** How far down the page is. */
    val down = Animatable(0f)
    var on = true
    var refreshing by mutableStateOf(false)
    var onRefresh: () -> Unit = {}
    var tick: () -> Unit = {}
    /** v4: the page itself doesn't move at all, only the mark comes down
     *  (no further than where it's let go of to be read again). */
    var capped = false

    /** How far the finger went, which the page only goes a part of. */
    private var pulled = 0f
    private var touching = false
    private var far = false
    private var scrolledAt = 0L
    private var stopping: Job? = null

    private fun follow() {
        // (Slower and slower: about twice as far as it's held, at most.)
        val to = (held * 2.4f * (1f - 1f / (1f + pulled / (held * 3.4f)))).let { if (capped) it.coerceAtMost(held) else it }
        val enough = to >= held
        if (enough != far) { far = enough; if (enough && !refreshing) tick() }
        scope.launch { down.snapTo(maxOf(to, if (refreshing) held else 0f)) }
    }

    private fun pull(by: Float) { pulled = (pulled + by).coerceAtLeast(0f); follow() }

    fun release() {
        if (pulled == 0f) return
        pulled = 0f
        val go = far && !refreshing
        far = false
        if (go) { refreshing = true; onRefresh() }
        settle()
    }

    fun settle() { scope.launch { down.animateTo(if (refreshing) held else 0f, spring()) } }

    val nested = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (available.y >= 0f || pulled == 0f || source != NestedScrollSource.UserInput) return Offset.Zero
            // Pushed back up before letting go.
            val back = maxOf(available.y, -pulled)
            pull(back)
            return Offset(0f, back)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (consumed.y != 0f) scrolledAt = currentTimeMillis()
            if (!on || !touching || available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
            pull(available.y)
            return Offset(0f, available.y)
        }

        // (Thrown while it's pulled: it was let go of, it doesn't scroll.)
        override suspend fun onPreFling(available: Velocity): Velocity = if (pulled > 0f) { release(); available } else Velocity.Zero
    }

    /** A mouse's wheel (the list doesn't pass it on once it's at its top):
     *  not at the end of scrolling up to there, and it's let go of once it
     *  stops. */
    val wheel = Modifier.pointerInput(this) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Final)
                if (e.type != PointerEventType.Scroll) continue
                val turn = e.changes.firstOrNull() ?: continue
                if (turn.scrollDelta.y >= 0f || !on) continue
                if (turn.isConsumed || currentTimeMillis() - scrolledAt < 400) { scrolledAt = currentTimeMillis(); continue }
                stopping?.cancel()
                stopping = scope.launch { delay(220); release() }
                pull(-turn.scrollDelta.y * held)
            }
        }
    }

    val touch = Modifier.pointerInput(this) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            touching = true
            try { do { val e = awaitPointerEvent(PointerEventPass.Final) } while (e.changes.any { it.pressed }) }
            finally { touching = false; release() }
        }
    }
}

@Composable
internal fun rememberPullRefresh(on: Boolean, refreshing: Boolean, onRefresh: () -> Unit): PullRefresh {
    val scope = rememberCoroutineScope()
    val held = rememberHeld()
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val refresh by rememberUpdatedState(onRefresh)
    val now by rememberUpdatedState(refreshing)
    val pull = remember(held) { PullRefresh(scope, held) }
    pull.on = on
    pull.onRefresh = { refresh() }
    pull.tick = { runCatching { view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CLOCK_TICK) } }
    // (Let go of, it's refreshing at once; the page says so a moment later.)
    LaunchedEffect(pull, refreshing, pull.refreshing) {
        if (refreshing) { pull.refreshing = true; pull.settle() }
        else if (pull.refreshing) { delay(500); if (!now) { pull.refreshing = false; pull.settle() } }
    }
    return pull
}

/** On the page that's pulled. */
internal fun Modifier.pullRefresh(pull: PullRefresh): Modifier = this.then(pull.touch).then(pull.wheel).nestedScroll(pull.nested)

/** On whatever goes down with it. */
internal fun Modifier.pulledDown(pull: PullRefresh): Modifier = this.graphicsLayer { translationY = if (pull.capped) 0f else pull.down.value }

/** In the room above the page: turns as it's pulled, and on its own while
 *  the page is read. */
@Composable
internal fun PullRefreshMark(pull: PullRefresh, modifier: Modifier, inRow: Boolean = false) {
    val held = rememberHeld()
    val turn = if (pull.refreshing && !LocalOverlays.reducedAnimations) rememberInfiniteTransition(label = "refresh")
        .animateFloat(0f, 360f, infiniteRepeatable(com.mediaviewer.ui.theme.Motion.asGiven(900, LinearEasing), RepeatMode.Restart), label = "refresh") else null
    Icon(
        Icons.Default.Refresh, contentDescription = tr("Refresh"), tint = Color.White,
        modifier = modifier.then(if (inRow) Modifier else Modifier.padding(top = rememberTopCutoutClearance() + 8.dp)).size(if (inRow) 22.dp else 28.dp).graphicsLayer {
            val part = (pull.down.value / held).coerceIn(0f, 1f)
            alpha = part
            scaleX = 0.6f + 0.4f * part; scaleY = scaleX
            rotationZ = turn?.value ?: (pull.down.value / held * 270f)
        }
    )
}
