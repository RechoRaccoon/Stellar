package com.mediaviewer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.mediaviewer.ui.compat.HapticFeedbackConstants
import com.mediaviewer.i18n.tr
import com.mediaviewer.ui.theme.AvatarShape
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.ui.theme.tween
import com.mediaviewer.util.StoredBskyAccount
import kotlinx.coroutines.delay

/** How long the dock's Profile is held before it's about other accounts. */
private const val HOLD_MS = 300L
/** From one account's middle to the next one's, and to the first from the dock's icon. */
private val STEP = 58.dp
private val FIRST = 62.dp
private val ICON = 44.dp
/** The plus at the top of them, among the accounts' DIDs. */
private const val ADD = "+"

/**
 * Holding the dock's Profile switches accounts: they shoot up out of your icon, to slide onto the one to open and
 * let go. Let go anywhere else and they go back in. The plus above them adds
 * another account.
 */
class AccountFan {
    var open by mutableStateOf(false)
        internal set
    /** The one the finger is on. */
    internal var on by mutableStateOf<String?>(null)
    /** The one being switched to: it's already in the dock. */
    var switchingTo by mutableStateOf<StoredBskyAccount?>(null)
}

/** On the dock's Profile button. */
fun Modifier.accountFan(fan: AccountFan, others: List<StoredBskyAccount>, onAdd: () -> Unit, onSwitch: (StoredBskyAccount) -> Unit): Modifier = composed {
    val accounts by rememberUpdatedState(others)
    val switchTo by rememberUpdatedState(onSwitch)
    val add by rememberUpdatedState(onAdd)
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    fun buzz(kind: Int) { runCatching { view.performHapticFeedback(kind) } }
    pointerInput(fan) {
        fun pick(account: StoredBskyAccount) {
            buzz(HapticFeedbackConstants.CONFIRM)
            fan.switchingTo = account
            switchTo(account)
        }
        awaitEachGesture {
            // (Before the button itself, so holding isn't a tap as well.)
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (fan.switchingTo != null) return@awaitEachGesture
            val letGo = withTimeoutOrNull(HOLD_MS) {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                    if (c == null || !c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (letGo != null) return@awaitEachGesture
            val list = accounts
            val spots = list.map { it.did } + ADD
            buzz(HapticFeedbackConstants.LONG_PRESS)
            fan.on = null
            fan.open = true
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val c = event.changes.firstOrNull { it.id == down.id } ?: break
                    event.changes.forEach { it.consume() }
                    val up = size.height / 2f - c.position.y
                    val i = kotlin.math.floor((up - FIRST.toPx()) / STEP.toPx() + 0.5f).toInt()
                    val beside = kotlin.math.abs(c.position.x - size.width / 2f) > STEP.toPx() * 1.2f
                    val at = if (beside) null else spots.getOrNull(i)
                    if (at != fan.on) {
                        fan.on = at
                        if (at != null) buzz(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                    if (!c.pressed) {
                        if (fan.on == ADD) { buzz(HapticFeedbackConstants.CONFIRM); add() }
                        else list.firstOrNull { it.did == fan.on }?.let(::pick)
                        break
                    }
                }
            } finally {
                fan.open = false
            }
        }
    }
}

/** The accounts themselves, behind your own icon, and the plus above them.
 *  [upright] keeps them so on a phone on its side. */
@Composable
internal fun BoxScope.AccountFanIcons(fan: AccountFan, others: List<StoredBskyAccount>, accent: () -> Color, upright: () -> Float) {
    others.forEachIndexed { i, account ->
        key(account.did) {
            FanSpot(fan, account.did, i, others.size, upright) { on ->
                val shape = profileIconShape(account.did)
                Box(Modifier.fillMaxSize().background(if (on) Color.White else accent(), shape).padding(2.dp).background(Color.Black, shape).padding(2.dp)) {
                    ProfileIconImage(account.did, account.avatarUrl, shape, ICON, Modifier.fillMaxSize())
                }
            }
        }
    }
    key(ADD) {
        FanSpot(fan, ADD, others.size, others.size, upright) { on ->
            Box(Modifier.fillMaxSize().background(if (on) Color.White else accent(), AvatarShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Add, contentDescription = tr("Add"), tint = if (on) accent() else Color.White, modifier = Modifier.size(26.dp))
            }
        }
    }
}

/** One of the places above your icon, [i] from the bottom of [last] + 1. */
@Composable
private fun BoxScope.FanSpot(fan: AccountFan, id: String, i: Int, last: Int, upright: () -> Float, content: @Composable (on: Boolean) -> Unit) {
    val out = remember { Animatable(0f) }
    LaunchedEffect(fan.open) {
        if (fan.open) {
            // One just after the other, the nearest first.
            delay((i * 18L).coerceAtMost(72))
            out.animateTo(1f, Motion.burst())
        } else if (out.value != 0f) {
            delay(((last - i) * 12L).coerceAtMost(40))
            out.animateTo(0f, tween(Motion.STANDARD))
        }
    }
    if (fan.open || out.value > 0f) {
        val on = fan.on == id
        val swell by animateFloatAsState(if (on) 1.28f else 1f, Motion.burst(), label = "fanSwell")
        Box(
            Modifier.align(Alignment.Center).requiredSize(ICON).graphicsLayer {
                val p = out.value
                translationY = -(FIRST + STEP * i).toPx() * p
                val s = (0.5f + 0.5f * p) * swell
                scaleX = s; scaleY = s
                rotationZ = upright()
                alpha = (p * 4f).coerceIn(0f, 1f)
            }
        ) { content(on) }
    }
}
