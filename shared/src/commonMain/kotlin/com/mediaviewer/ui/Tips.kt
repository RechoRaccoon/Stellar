package com.mediaviewer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import com.mediaviewer.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.SharedPreferences
import com.mediaviewer.platform.sharedPreferences
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// Tips: the first-time walkthroughs.
//
// Not popups — the whole screen dims, the parts being talked about stay lit,
// and plain text sits over the dimmed page, with a line in the profile color
// running from the text to what it's about (only ever straight across or
// straight up/down, turning sharply where it has to) and ending in a dot.
// Some steps play a small gesture animation instead. Tap anywhere moves on.
//
// Each walkthrough (a "tour", see TipTours.kt) shows once per phone, the
// first time its screen is opened; Dev Tools › Reset Tips brings them all
// back.
//
// Anything on screen can be pointed at: give it Modifier.tipAnchor("id")
// and use that id in a tour.
// ─────────────────────────────────────────────────────────────────────────────

/** Where a note's text goes. Fractions are of the screen (0…1). */
sealed class TipPlace {
    /** At ([x], [y]) on screen; [pin] says which part of the text sits on
     *  that point across: 0 = its left edge, 0.5 = its middle, 1 = its right edge. */
    data class Screen(val x: Float, val y: Float, val pin: Float = 0.5f) : TipPlace()
    /** Above [anchor], [gap] clear of it. [pin] lines the text up with the
     *  anchor: 0 = left edges, 0.5 = centres, 1 = right edges. */
    data class Above(val anchor: String, val gap: Dp = 56.dp, val pin: Float = 0.5f, val shift: Dp = 0.dp) : TipPlace()
    /** Below [anchor] (same rules as [Above]). */
    data class Below(val anchor: String, val gap: Dp = 56.dp, val pin: Float = 0.5f, val shift: Dp = 0.dp) : TipPlace()
}

/**
 * One piece of text. [anchors] are lit up and each gets a line from the
 * text. **Words in double asterisks** are drawn bold in the profile color.
 */
data class TipNote(
    val text: String,
    val place: TipPlace,
    val title: String? = null,
    val anchors: List<String> = emptyList(),
    val width: Dp = 280.dp,
    /** Null: follows the place (left / centred / right). */
    val align: TextAlign? = null
)

/** The little looping gesture pictures. */
enum class TipAnim { PINCH_EXPLORE, DOUBLE_TAP_LIKE, HOLD_WHEEL, ZOOM, THREE_FINGERS, SWIPE_SIDEWAYS, SWIPE_VERTICAL, TAP, DRAG_HOLD, HOLD_REACT, SWIPE_REPLY }

data class TipAnimSpec(
    val anim: TipAnim,
    val x: Float, val y: Float,
    val size: Dp = 120.dp,
    val caption: String? = null
)

/** One screenful of a walkthrough. */
data class TipStep(
    val notes: List<TipNote> = emptyList(),
    /** What's lit up. Empty: each note's anchors are. Given: only these
     *  are (the notes still point at their own anchors) — so a whole bar
     *  can be lit while lines point at its buttons one by one. "a+b" lights
     *  one area covering both. */
    val highlights: List<String> = emptyList(),
    val anims: List<TipAnimSpec> = emptyList()
)

class TipTour(val id: String, val steps: List<TipStep>)

/** Where the things tours point at are on screen. */
object TipAnchors {
    private val all = HashMap<String, LinkedHashMap<Any, Rect>>()
    private val live = mutableStateMapOf<String, Rect>()
    /** Only kept in Compose state while a tour is up, so scrolling a page
     *  full of anchors costs nothing the rest of the time. */
    private var publishing = false

    internal fun report(id: String, token: Any, rect: Rect) {
        val m = all.getOrPut(id) { LinkedHashMap() }
        if (m[token] == rect) return
        m.remove(token); m[token] = rect
        if (publishing) resolve(id)
    }

    internal fun drop(id: String, token: Any) {
        all[id]?.remove(token)
        if (publishing) resolve(id)
    }

    private fun resolve(id: String) {
        val r = all[id]?.values?.lastOrNull { it.width > 2f && it.height > 2f }
        if (r == null) live.remove(id) else if (live[id] != r) live[id] = r
    }

    /** Everything that can be pointed at that's on screen now (while a
     *  tour is up), so notes can keep off other buttons too. */
    internal fun onScreen(): List<Rect> = live.values.toList()

    internal fun setPublishing(on: Boolean) {
        if (on == publishing) return
        publishing = on
        if (on) all.keys.toList().forEach { resolve(it) } else live.clear()
    }

    /**
     * [id]'s bounds in root coordinates, or null when it isn't on screen.
     * "base@l,t,r,b" is a part of anchor "base", given as fractions of its
     * width and height (for a row of fixed-size buttons that isn't worth
     * anchoring one by one).
     */
    fun rect(id: String): Rect? {
        // "a+b": one area covering both (one highlight over neighbours).
        if ('+' in id) {
            val parts = id.split('+').mapNotNull { rect(it.trim()) }
            if (parts.isEmpty()) return null
            return parts.reduce { acc, r -> Rect(min(acc.left, r.left), min(acc.top, r.top), max(acc.right, r.right), max(acc.bottom, r.bottom)) }
        }
        val at = id.indexOf('@')
        if (at < 0) return live[id]
        val base = live[id.substring(0, at)] ?: return null
        val f = id.substring(at + 1).split(',').mapNotNull { it.trim().toFloatOrNull() }
        if (f.size != 4) return base
        return Rect(
            base.left + base.width * f[0], base.top + base.height * f[1],
            base.left + base.width * f[2], base.top + base.height * f[3]
        )
    }
}

/** Lets tours point at this element as [id] (null: nothing). */
fun Modifier.tipAnchor(id: String?): Modifier = if (id == null) this else composed {
    val token = remember { Any() }
    DisposableEffect(id) { onDispose { TipAnchors.drop(id, token) } }
    onGloballyPositioned { TipAnchors.report(id, token, it.boundsInRoot()) }
}

/** Which walkthroughs have been seen, and the one showing now. */
object Tips {
    private var prefs: SharedPreferences? = null
    private var seen by mutableStateOf<Set<String>>(emptySet())

    var tour by mutableStateOf<TipTour?>(null)
        private set
    var step by mutableStateOf(0)
        private set
    /** Something else (the welcome popups) is up: tours wait. */
    var blocked by mutableStateOf(false)
    /** The Hub is on its main page (not its Settings page). */
    var hubMainShowing by mutableStateOf(true)

    fun init(context: PlatformContext) {
        if (prefs != null) return
        val p = context.sharedPreferences("stellar_tips")
        prefs = p
        seen = p.getStringSet("seen", null)?.toSet() ?: emptySet()
    }

    fun isSeen(id: String): Boolean = prefs == null || id in seen

    /** Starts [id]'s walkthrough if it hasn't been seen and nothing else is
     *  showing. True if it started. */
    fun request(id: String): Boolean {
        // (v3 has none of these walkthroughs: they were written for v2's pages.)
        if (com.mediaviewer.util.UiToggles.v3Ui) return false
        if (prefs == null || blocked || tour != null || id in seen) return false
        val t = TipTours.byId(id) ?: return false
        TipAnchors.setPublishing(true)
        step = 0
        tour = t
        return true
    }

    fun next() {
        val t = tour ?: return
        if (step < t.steps.size - 1) step++ else finish()
    }

    /** Closes the current walkthrough for good. */
    fun finish() {
        val t = tour ?: return
        seen = seen + t.id
        prefs?.edit()?.putStringSet("seen", seen)?.apply()
        tour = null
        // (The anchors stop being tracked once the overlay has faded out.)
    }

    /** Dev Tools › Reset Tips: every walkthrough shows again. */
    fun reset() {
        seen = emptySet()
        prefs?.edit()?.putStringSet("seen", emptySet())?.apply()
    }

    /** Drops a walkthrough without marking it seen (v3, or leaving v2). */
    fun dismiss() {
        tour = null
        TipAnchors.setPublishing(false)
    }
}

private fun emphasize(text: String, accent: Color): AnnotatedString = buildAnnotatedString {
    val parts = com.mediaviewer.i18n.tr(text).split("**")
    parts.forEachIndexed { i, part ->
        if (i % 2 == 1) withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) { append(part) }
        else append(part)
    }
}

/**
 * Draws the walkthrough that's up, over everything. Put it last in the app's
 * root Box. [tint] is the signed-in account's profile color.
 */
@Composable
fun TipOverlay(tint: Color, modifier: Modifier = Modifier) {
    if (com.mediaviewer.util.UiToggles.v3Ui) {
        androidx.compose.runtime.SideEffect { if (Tips.tour != null) Tips.dismiss() }
        return
    }
    val tour = Tips.tour
    // Kept while fading out after the last tap.
    val shownTour = remember { arrayOfNulls<TipTour>(1) }
    val shownStep = remember { intArrayOf(0) }
    if (tour != null) { shownTour[0] = tour; shownStep[0] = Tips.step }
    val visible = remember { Animatable(0f) }
    LaunchedEffect(tour != null) {
        visible.animateTo(if (tour != null) 1f else 0f, tween(if (tour != null) 380 else 260))
        if (Tips.tour == null) TipAnchors.setPublishing(false)
    }
    val t = shownTour[0] ?: return
    if (tour == null && visible.value <= 0.001f) return
    val stepIndex = shownStep[0].coerceIn(0, t.steps.size - 1)
    val step = t.steps[stepIndex]

    val density = LocalDensity.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(Size.Zero) }
    val accent = lerp(tint, Color.White, 0.35f)
    val lineColor = lerp(tint, Color.White, 0.2f)

    // The keyboard goes away while a tip is up (it would cover the tip and
    // nothing can be typed anyway).
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(tour, Tips.step) {
        if (tour != null) {
            runCatching { focus.clearFocus(force = true) }
            keyboard?.hide()
        }
    }

    // Taps right after a step appears are ignored, so a quick double tap
    // can't skip text unread.
    var shownAt by remember { mutableStateOf(0L) }
    LaunchedEffect(t, stepIndex) { shownAt = com.mediaviewer.platform.currentTimeMillis() }
    com.mediaviewer.ui.compat.BackHandler(enabled = tour != null) { Tips.next() }

    // The step's lit-up parts fade between steps.
    val lastHoles = remember { arrayOf<List<String>>(emptyList()) }
    val holes = remember(t, stepIndex) { (step.highlights.ifEmpty { step.notes.flatMap { it.anchors } }).distinct() }
    // Worked out in the same frame the step changes (not a frame later in
    // an effect), so the old and new lit parts never blink: the outgoing
    // ones fade out as the new ones fade in, and ones both steps share
    // just stay lit.
    val previousHoles = remember(holes) { val p = lastHoles[0]; lastHoles[0] = holes; p }
    val holeFade = remember(holes) { Animatable(0f) }
    // Every note's measured place, by (step, note), for the lines and for
    // keeping "Tap to continue." clear of them.
    val noteRects = remember(t) { mutableStateMapOf<Pair<Int, Int>, Rect>() }
    LaunchedEffect(holeFade) { holeFade.animateTo(1f, tween(360, easing = FastOutSlowInEasing)) }

    Box(
        modifier.fillMaxSize()
            .graphicsLayer { alpha = visible.value }
            .onGloballyPositioned { origin = it.positionInRoot(); size = Size(it.size.width.toFloat(), it.size.height.toFloat()) }
            // Every touch stays here: a tap moves on, nothing reaches the page.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent()
                        down.changes.forEach { it.consume() }
                        val first = down.changes.firstOrNull() ?: continue
                        if (!first.pressed) continue
                        val start = first.position
                        var moved = false
                        while (true) {
                            val e = awaitPointerEvent()
                            e.changes.forEach { it.consume() }
                            val c = e.changes.firstOrNull { it.id == first.id } ?: break
                            if ((c.position - start).getDistance() > viewConfiguration.touchSlop * 2) moved = true
                            if (!c.pressed) break
                        }
                        if (!moved && com.mediaviewer.platform.currentTimeMillis() - shownAt > 450) Tips.next()
                    }
                }
            }
    ) {
        // ── Dim, with the lit parts cut out ──
        val padPx = with(density) { 6.dp.toPx() }
        val maxCorner = with(density) { 22.dp.toPx() }
        val ringPx = with(density) { 1.5.dp.toPx() }
        /** A lit area and its corner radius. Something that really runs off
         *  a side of the screen (a sideways-scrolling row of chips) is lit
         *  square, out to that edge only — never across the whole screen —
         *  so nothing is cut off by rounded corners off the screen's sides.
         *  Everything else, however close to an edge, is lit just around itself. */
        fun hole(id: String): Pair<Rect, Float>? {
            val a = TipAnchors.rect(id) ?: return null
            val left = a.left - origin.x
            val right = a.right - origin.x
            val r = Rect(left - padPx, a.top - origin.y - padPx, right + padPx, a.bottom - origin.y + padPx)
            if (size.width > size.height) {
                // Landscape: always just around it, kept on screen. Pulled in
                // from one edge, it's pulled in the same from the other, so the
                // gap around what's inside stays even on both sides.
                val inL = max(0f, padPx - r.left)
                val inR = max(0f, r.right - (size.width - padPx))
                val inT = max(0f, padPx - r.top)
                val inB = max(0f, r.bottom - (size.height - padPx))
                val dx = max(inL, inR)
                val dy = max(inT, inB)
                val c = Rect(r.left + dx, r.top + dy, r.right - dx, r.bottom - dy)
                return c to min(maxCorner, min(c.width, c.height) / 2f)
            }
            if (size.width > 0f) {
                val offLeft = left <= 1f
                val offRight = right >= size.width - 1f
                if (offLeft || offRight) {
                    return Rect(if (offLeft) 0f else r.left, r.top, if (offRight) size.width else r.right, r.bottom) to 0f
                }
            }
            return r to min(maxCorner, min(r.width, r.height) / 2f)
        }
        fun holeRect(id: String): Rect? = hole(id)?.first
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawRect(Color.Black.copy(alpha = 0.78f))
            fun cut(id: String, amount: Float) {
                val (r, corner) = hole(id) ?: return
                drawRoundRect(
                    Color.Black.copy(alpha = amount.coerceIn(0f, 1f)), topLeft = r.topLeft, size = r.size,
                    cornerRadius = CornerRadius(corner), blendMode = BlendMode.DstOut
                )
            }
            val f = holeFade.value
            previousHoles.filter { it !in holes }.forEach { cut(it, 1f - f) }
            holes.forEach { id -> cut(id, if (id in previousHoles) 1f else f) }
        }
        Canvas(Modifier.fillMaxSize()) {
            val f = holeFade.value
            holes.forEach { id ->
                val (r, corner) = hole(id) ?: return@forEach
                val alpha = 0.75f * (if (id in previousHoles) 1f else f)
                if (corner == 0f) {
                    // Out to the screen's edge: lines along its top and
                    // bottom, and down its side that's on screen.
                    val c = lineColor.copy(alpha = alpha)
                    drawLine(c, Offset(r.left, r.top), Offset(r.right, r.top), ringPx)
                    drawLine(c, Offset(r.left, r.bottom), Offset(r.right, r.bottom), ringPx)
                    if (r.left > 0f) drawLine(c, Offset(r.left, r.top), Offset(r.left, r.bottom), ringPx)
                    if (r.right < size.width) drawLine(c, Offset(r.right, r.top), Offset(r.right, r.bottom), ringPx)
                } else drawRoundRect(
                    lineColor.copy(alpha = alpha), topLeft = r.topLeft, size = r.size,
                    cornerRadius = CornerRadius(corner), style = Stroke(ringPx)
                )
            }
        }

        // ── This step's text, pictures and lines ──
        androidx.compose.animation.AnimatedContent(
            targetState = stepIndex,
            transitionSpec = {
                androidx.compose.animation.fadeIn(tween(300, delayMillis = 60))
                    .togetherWith(androidx.compose.animation.fadeOut(tween(220)))
                    .using(null)
            },
            label = "tipStep"
        ) { index ->
            val s = t.steps.getOrNull(index) ?: return@AnimatedContent
            StepContent(
                s, origin, size, accent, lineColor,
                obstacles = { holes.mapNotNull { holeRect(it) } },
                isCurrent = { Tips.tour === t && Tips.step == index },
                placed = { i, r -> noteRects[index to i] = r }, rectOf = { i -> noteRects[index to i] }
            )
        }

        // ── Tap to continue ──
        // At the bottom, unless something of this step is there: then at the
        // top, or in the middle — wherever it's clear.
        val continueW = with(density) { 170.dp.toPx() }
        val continueH = with(density) { 28.dp.toPx() }
        val busy = buildList {
            holes.forEach { id -> holeRect(id)?.let { add(it) } }
            step.notes.indices.forEach { i -> noteRects[stepIndex to i]?.let { add(it) } }
            step.anims.forEach { a ->
                val sz = with(density) { a.size.toPx() }
                val cap = if (a.caption != null) with(density) { 64.dp.toPx() } else 0f
                add(Rect(size.width * a.x - sz, size.height * a.y - sz / 2, size.width * a.x + sz, size.height * a.y + sz / 2 + cap))
            }
        }
        fun clash(fy: Float): Float {
            val y = size.height * fy
            val r = Rect(size.width / 2 - continueW / 2, y - continueH / 2, size.width / 2 + continueW / 2, y + continueH / 2)
            return busy.sumOf { b -> if (b.overlaps(r)) (b.intersect(r).width * b.intersect(r).height).toDouble() else 0.0 }.toFloat()
        }
        val continueY = listOf(0.93f, 0.085f, 0.5f, 0.72f, 0.28f).minByOrNull { fy -> clash(fy) + (if (fy == 0.93f) 0f else 0.5f) } ?: 0.93f
        val continueYAnim by androidx.compose.animation.core.animateFloatAsState(continueY, tween(300), label = "continueY")
        val pulse = rememberInfiniteTransition(label = "tipContinue")
        val glow by pulse.animateFloat(0.45f, 0.8f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glow")
        Text(
            "Tap to continue.",
            color = Color.White.copy(alpha = glow), fontSize = 13.sp, letterSpacing = 0.4.sp,
            modifier = Modifier.layout { m, c ->
                val p = m.measure(Constraints())
                layout(c.maxWidth, c.maxHeight) {
                    p.place((c.maxWidth - p.width) / 2, (c.maxHeight * continueYAnim - p.height / 2f).toInt())
                }
            }
        )
    }
}

@Composable
private fun StepContent(
    step: TipStep, origin: Offset, screen: Size, accent: Color, lineColor: Color,
    obstacles: () -> List<Rect>, isCurrent: () -> Boolean,
    placed: (Int, Rect) -> Unit, rectOf: (Int) -> Rect?
) {
    val density = LocalDensity.current
    val draw = remember(step) { Animatable(0f) }
    LaunchedEffect(step) {
        kotlinx.coroutines.delay(260)
        draw.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
    }
    val margin = with(density) { 20.dp.toPx() }
    fun anchorRect(id: String): Rect? = TipAnchors.rect(id)?.let { it.translate(-origin.x, -origin.y) }

    // A note pointing at things that aren't on screen right now is left out.
    fun shown(note: TipNote) = note.anchors.isEmpty() || note.anchors.any { TipAnchors.rect(it) != null }
    // Nothing of this step can be shown (say, the row it's about is
    // scrolled away): straight on to the next.
    LaunchedEffect(step) {
        kotlinx.coroutines.delay(350)
        if (isCurrent() && step.anims.isEmpty() && step.notes.none { shown(it) }) Tips.next()
    }

    Box(Modifier.fillMaxSize()) {
        // Lines first, under the text.
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 2.dp.toPx()
            val dot = 5.dp.toPx()
            val gap = 6.dp.toPx() + 6.dp.toPx() // the lit area's padding + a little air
            step.notes.forEachIndexed { i, note ->
                if (!shown(note)) return@forEachIndexed
                val box = rectOf(i) ?: return@forEachIndexed
                note.anchors.forEach { id ->
                    val target = anchorRect(id) ?: return@forEach
                    val path = elbowPath(box, target, gap, 12.dp.toPx()) ?: return@forEach
                    drawPartialPath(path, draw.value, lineColor, stroke, dot)
                }
            }
        }
        step.notes.forEachIndexed { i, note ->
            if (shown(note)) NoteText(
                note, i, origin, screen, margin, accent,
                // (Landscape: kept clear of the lit parts and of the notes before it.)
                avoid = { obstacles() + (0 until i).mapNotNull { rectOf(it) } }
            ) { r -> placed(i, r) }
        }
        step.anims.forEach { a ->
            TipAnimation(a, accent)
        }
    }
}

/** Draws the first [progress] of [path], with the end dot once it's there. */
private fun DrawScope.drawPartialPath(path: Path, progress: Float, color: Color, stroke: Float, dot: Float) {
    if (progress <= 0f) return
    val measure = PathMeasure()
    measure.setPath(path, false)
    val length = measure.length
    if (length <= 0f) return
    val part = Path()
    measure.getSegment(0f, length * progress, part, true)
    drawPath(part, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Miter))
    if (progress >= 0.98f) {
        val end = measure.getPosition(length)
        drawCircle(color, radius = dot, center = end)
        drawCircle(Color.Black.copy(alpha = 0.35f), radius = dot * 0.45f, center = end)
    }
}

/**
 * A line from the text box [box] to [target] using only straight-across and
 * straight-up/down runs, stopping [gap] short of the target's edge.
 */
private fun elbowPath(box: Rect, target: Rect, gap: Float, inset: Float): Path? {
    if (box.overlaps(target)) return null
    val p = Path()
    val tcx = target.center.x
    val tcy = target.center.y
    val below = target.top >= box.bottom
    val above = target.bottom <= box.top
    when {
        below || above -> {
            val startY = if (below) box.bottom + 4f else box.top - 4f
            val endY = if (below) target.top - gap else target.bottom + gap
            if (tcx in (box.left + inset)..(box.right - inset)) {
                // Straight down/up.
                p.moveTo(tcx, startY); p.lineTo(tcx, endY)
            } else {
                // Down/up, across, down/up again.
                val startX = (if (tcx < box.left) box.left + inset else box.right - inset)
                val midY = (startY + endY) / 2f
                p.moveTo(startX, startY); p.lineTo(startX, midY); p.lineTo(tcx, midY); p.lineTo(tcx, endY)
            }
        }
        else -> {
            // Beside it: across, then up/down if the heights don't meet.
            val right = target.left >= box.right
            val startX = if (right) box.right + 6f else box.left - 6f
            if (tcy in (box.top + inset / 2)..(box.bottom - inset / 2)) {
                val endX = if (right) target.left - gap else target.right + gap
                p.moveTo(startX, tcy); p.lineTo(endX, tcy)
            } else {
                val startYm = box.center.y
                val endY = if (tcy > startYm) target.top - gap else target.bottom + gap
                p.moveTo(startX, startYm); p.lineTo(tcx, startYm); p.lineTo(tcx, endY)
            }
        }
    }
    return p
}

@Composable
private fun NoteText(
    note: TipNote, index: Int, origin: Offset, screen: Size, margin: Float, accent: Color,
    avoid: () -> List<Rect>, onPlaced: (Rect) -> Unit
) {
    val density = LocalDensity.current
    // Landscape: the tours' places are laid out for a phone held upright,
    // so instead each note goes beside what it's about, where there's room.
    val sideways = screen.width > screen.height && screen.height > 0f
    val pin = when (val pl = note.place) {
        is TipPlace.Screen -> pl.pin
        is TipPlace.Above -> pl.pin
        is TipPlace.Below -> pl.pin
    }
    val align = if (sideways) TextAlign.Start else note.align ?: when {
        pin < 0.25f -> TextAlign.Start
        pin > 0.75f -> TextAlign.End
        else -> TextAlign.Center
    }
    val shadow = Shadow(Color.Black.copy(alpha = 0.9f), Offset(0f, 1f), 10f)
    Column(
        Modifier.layout { m, c ->
            val maxW = min(note.width.roundToPx(), (c.maxWidth - 2 * margin).toInt().coerceAtLeast(40))
            val p = m.measure(Constraints(maxWidth = maxW))
            val sw = c.maxWidth.toFloat(); val sh = c.maxHeight.toFloat()
            fun anchorRect(id: String): Rect? = TipAnchors.rect(id)?.translate(-origin.x, -origin.y)
            var x: Float
            var y: Float
            when (val pl = note.place) {
                is TipPlace.Screen -> {
                    x = sw * pl.x - p.width * pl.pin
                    y = sh * pl.y - p.height / 2f
                }
                is TipPlace.Above, is TipPlace.Below -> {
                    val id = if (pl is TipPlace.Above) pl.anchor else (pl as TipPlace.Below).anchor
                    val gap = (if (pl is TipPlace.Above) pl.gap else (pl as TipPlace.Below).gap).toPx()
                    val shift = (if (pl is TipPlace.Above) pl.shift else (pl as TipPlace.Below).shift).toPx()
                    val r = anchorRect(id)
                    if (r == null) {
                        x = sw / 2f - p.width / 2f; y = sh * 0.45f - p.height / 2f
                    } else {
                        x = when {
                            pin < 0.25f -> r.left + shift
                            pin > 0.75f -> r.right - p.width + shift
                            else -> r.center.x - p.width / 2f + shift
                        }
                        val wantAbove = pl is TipPlace.Above
                        val aboveY = r.top - gap - p.height
                        val belowY = r.bottom + gap
                        y = if (wantAbove) {
                            if (aboveY >= margin * 2) aboveY else belowY
                        } else {
                            if (belowY + p.height <= sh - margin * 3) belowY else aboveY
                        }
                    }
                }
            }
            val target = (note.anchors + listOfNotNull((note.place as? TipPlace.Above)?.anchor, (note.place as? TipPlace.Below)?.anchor))
                .mapNotNull { anchorRect(it) }
                .reduceOrNull { a, b -> Rect(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom)) }
            if (sideways && target != null) {
                // Right of it, left of it, below, above: the first spot that's
                // on screen and clear wins (else the least covered one).
                val gap = 34.dp.toPx()
                val cy = (target.center.y - p.height / 2f)
                val cx = (target.center.x - p.width / 2f)
                // Beside it first; then above/below — centred on it, or with
                // either edge at its middle, and stacked further out when the
                // nearer rows are taken (several notes on one bar).
                val step = p.height + 14.dp.toPx()
                val xs = listOf(cx, target.center.x - p.width + 24.dp.toPx(), target.center.x - 24.dp.toPx())
                val spots = buildList {
                    add(Offset(target.right + gap, cy)); add(Offset(target.left - gap - p.width, cy))
                    for (k in 0..3) for (x0 in xs) {
                        add(Offset(x0, target.top - gap - p.height - step * k))
                        add(Offset(x0, target.bottom + gap + step * k))
                    }
                }
                // (With some air around everything, so nothing's crammed.)
                val air = 12.dp.toPx()
                val blocked = avoid().map { it.inflate(air * 2) }
                val buttons = TipAnchors.onScreen().map { it.translate(-origin.x, -origin.y) }
                    .filter { it.width * it.height < sw * sh * 0.15f }
                fun fit(o: Offset) = Offset(
                    o.x.coerceIn(margin, max(margin, sw - margin - p.width)),
                    o.y.coerceIn(margin, max(margin, sh - margin - p.height))
                )
                fun cost(o: Offset): Float {
                    val f = fit(o)
                    val box = Rect(f.x, f.y, f.x + p.width, f.y + p.height)
                    val moved = (f - o).getDistance()
                    val covered = (blocked + target.inflate(air)).sumOf { b -> if (b.overlaps(box)) (b.intersect(box).width * b.intersect(box).height).toDouble() else 0.0 }.toFloat()
                    // Other (dimmed) buttons count too, a little less.
                    val others = buttons.sumOf { b -> if (b.overlaps(box)) (b.intersect(box).width * b.intersect(box).height).toDouble() else 0.0 }.toFloat()
                    val far = (Offset(box.center.x, box.center.y) - target.center).getDistance()
                    return covered + others * 0.5f + moved * 6f + far * 0.5f
                }
                val best = fit(spots.minByOrNull { cost(it) } ?: spots.first())
                x = best.x; y = best.y
            }
            x = x.coerceIn(margin, max(margin, sw - margin - p.width))
            y = y.coerceIn(if (sideways) margin else margin * 2, max(margin * 2, sh - (if (sideways) margin else margin * 3) - p.height))
            layout(c.maxWidth, c.maxHeight) { p.place(IntOffset(x.toInt(), y.toInt())) }
        }
    ) {
        Column(Modifier.onGloballyPositioned { coords ->
            val r = coords.boundsInRoot()
            onPlaced(r.translate(-origin.x, -origin.y))
        }) {
            val horizontal = when (align) {
                TextAlign.Start -> Alignment.Start
                TextAlign.End -> Alignment.End
                else -> Alignment.CenterHorizontally
            }
            Column(horizontalAlignment = horizontal) {
                if (note.title != null) {
                    Text(
                        note.title, color = Color.White, fontSize = if (sideways) 19.sp else 23.sp, fontWeight = FontWeight.Bold, textAlign = align,
                        style = TextStyle(shadow = shadow), lineHeight = if (sideways) 23.sp else 28.sp
                    )
                    if (note.text.isNotBlank()) Spacer(Modifier.height(6.dp))
                }
                if (note.text.isNotBlank()) Text(
                    emphasize(note.text, accent), color = Color.White.copy(alpha = 0.94f), fontSize = if (sideways) 13.sp else 15.sp,
                    lineHeight = if (sideways) 18.sp else 21.sp, textAlign = align, style = TextStyle(shadow = shadow)
                )
            }
        }
    }
}

// ── The gesture pictures ────────────────────────────────────────────────────

@Composable
private fun TipAnimation(spec: TipAnimSpec, accent: Color) {
    val clock = rememberInfiniteTransition(label = "tipAnim")
    val period = when (spec.anim) {
        TipAnim.PINCH_EXPLORE -> 2600
        TipAnim.HOLD_WHEEL -> 2800
        TipAnim.HOLD_REACT -> 2800
        TipAnim.SWIPE_REPLY -> 2400
        TipAnim.THREE_FINGERS -> 2600
        else -> 2200
    }
    val time by clock.animateFloat(0f, 1f, infiniteRepeatable(tween(period, easing = LinearEasing)), label = "t")
    val shadow = Shadow(Color.Black.copy(alpha = 0.9f), Offset(0f, 1f), 10f)
    Column(
        Modifier.layout { m, c ->
            val p = m.measure(Constraints(maxWidth = c.maxWidth))
            layout(c.maxWidth, c.maxHeight) {
                val sizePx = spec.size.roundToPx()
                val x = (c.maxWidth * spec.x - p.width / 2f).toInt().coerceIn(0, max(0, c.maxWidth - p.width))
                val y = (c.maxHeight * spec.y - sizePx / 2f).toInt().coerceIn(0, max(0, c.maxHeight - p.height))
                p.place(x, y)
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(Modifier.size(spec.size)) { drawGesture(spec.anim, time, accent) }
        if (spec.caption != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                emphasize(spec.caption, accent), color = Color.White.copy(alpha = 0.94f), fontSize = 14.sp, lineHeight = 19.sp,
                textAlign = TextAlign.Center, style = TextStyle(shadow = shadow),
                modifier = Modifier.layout { m, c ->
                    val p = m.measure(Constraints(maxWidth = min(c.maxWidth, (spec.size + 60.dp).roundToPx())))
                    layout(p.width, p.height) { p.place(0, 0) }
                }
            )
        }
    }
}

/** 0 before [a], 1 after [b], eased between. */
private fun phase(t: Float, a: Float, b: Float): Float {
    if (t <= a) return 0f
    if (t >= b) return 1f
    val x = (t - a) / (b - a)
    return x * x * (3 - 2 * x)
}

private fun DrawScope.finger(at: Offset, pressed: Float, accent: Color) {
    val r = size.minDimension * 0.085f
    drawCircle(Color.White.copy(alpha = 0.18f + 0.2f * pressed), radius = r * (1.6f - 0.3f * pressed), center = at)
    drawCircle(Color.White.copy(alpha = 0.92f), radius = r * (1f - 0.15f * pressed), center = at)
    drawCircle(accent, radius = r * (1f - 0.15f * pressed), center = at, style = Stroke(r * 0.22f))
}

private fun DrawScope.ripple(at: Offset, t: Float, accent: Color) {
    if (t <= 0f || t >= 1f) return
    drawCircle(accent.copy(alpha = (1f - t) * 0.8f), radius = size.minDimension * (0.08f + 0.22f * t), center = at, style = Stroke(2.dp.toPx()))
}

private fun DrawScope.card(center: Offset, w: Float, h: Float, accent: Color, alpha: Float = 1f) {
    drawRoundRect(
        accent.copy(alpha = 0.22f * alpha), topLeft = Offset(center.x - w / 2, center.y - h / 2), size = Size(w, h),
        cornerRadius = CornerRadius(min(w, h) * 0.12f)
    )
    drawRoundRect(
        Color.White.copy(alpha = 0.75f * alpha), topLeft = Offset(center.x - w / 2, center.y - h / 2), size = Size(w, h),
        cornerRadius = CornerRadius(min(w, h) * 0.12f), style = Stroke(1.5.dp.toPx())
    )
}

private fun DrawScope.heart(center: Offset, s: Float, color: Color) {
    val p = Path()
    p.moveTo(center.x, center.y + s * 0.35f)
    p.cubicTo(center.x - s * 0.9f, center.y - s * 0.15f, center.x - s * 0.45f, center.y - s * 0.85f, center.x, center.y - s * 0.35f)
    p.cubicTo(center.x + s * 0.45f, center.y - s * 0.85f, center.x + s * 0.9f, center.y - s * 0.15f, center.x, center.y + s * 0.35f)
    p.close()
    drawPath(p, color)
}

private fun DrawScope.drawGesture(anim: TipAnim, t: Float, accent: Color) {
    val w = size.width; val h = size.height
    val c = Offset(w / 2, h / 2)
    when (anim) {
        TipAnim.PINCH_EXPLORE -> {
            // One post splitting into a grid as two fingers pinch in.
            val pinch = phase(t, 0.12f, 0.62f)
            val fade = 1f - phase(t, 0.85f, 1f)
            val big = w * 0.62f
            val gap = w * 0.05f
            val small = (big - gap) / 2f
            // The single post fades out as the four tiles fade in.
            card(c, big, big, accent, (1f - pinch) * fade + (1f - fade))
            if (pinch > 0f) {
                val spread = small / 2f + gap / 2f
                for (i in 0..1) for (j in 0..1) {
                    val cx = c.x + (if (i == 0) -1 else 1) * spread
                    val cy = c.y + (if (j == 0) -1 else 1) * spread
                    val s = small * (0.8f + 0.2f * pinch)
                    card(Offset(cx, cy), s, s, accent, pinch * fade)
                }
            }
            val reach = w * (0.42f - 0.26f * pinch)
            val press = phase(t, 0.05f, 0.12f) * (1f - phase(t, 0.66f, 0.74f))
            if (t < 0.78f) {
                finger(Offset(c.x - reach * 0.7071f, c.y - reach * 0.7071f), press, accent)
                finger(Offset(c.x + reach * 0.7071f, c.y + reach * 0.7071f), press, accent)
            }
        }
        TipAnim.DOUBLE_TAP_LIKE -> {
            card(c, w * 0.62f, h * 0.74f, accent)
            val tap1 = phase(t, 0.10f, 0.16f) * (1f - phase(t, 0.18f, 0.22f))
            val tap2 = phase(t, 0.26f, 0.32f) * (1f - phase(t, 0.34f, 0.38f))
            ripple(c, (t - 0.16f) / 0.3f, accent)
            ripple(c, (t - 0.32f) / 0.3f, accent)
            val pop = phase(t, 0.36f, 0.48f)
            val gone = phase(t, 0.78f, 0.95f)
            if (pop > 0f) heart(Offset(c.x, c.y - h * 0.02f - h * 0.08f * gone), w * 0.2f * (0.6f + 0.55f * pop - 0.15f * pop * pop), accent.copy(alpha = 1f - gone))
            if (t < 0.5f) finger(Offset(c.x + w * 0.12f, c.y + h * 0.16f), max(tap1, tap2), accent)
        }
        TipAnim.HOLD_WHEEL -> {
            // Press and hold: a ring fills, then the shortcut wheel opens and
            // the finger slides to one of them.
            val press = phase(t, 0.05f, 0.12f) * (1f - phase(t, 0.86f, 0.92f))
            val fill = phase(t, 0.12f, 0.40f)
            val open = phase(t, 0.40f, 0.52f) * (1f - phase(t, 0.88f, 0.96f))
            val slide = phase(t, 0.56f, 0.74f)
            val radius = w * 0.3f
            if (fill > 0f && open < 0.5f) {
                drawArc(
                    accent, -90f, 360f * fill, false, topLeft = Offset(c.x - w * 0.15f, c.y - w * 0.15f),
                    size = Size(w * 0.3f, w * 0.3f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            if (open > 0f) {
                for (k in 0 until 8) {
                    val a = (k * 45f - 90f) * (PI.toFloat() / 180f)
                    val at = Offset(c.x + cos(a) * radius * open, c.y + sin(a) * radius * open)
                    val chosen = k == 1 && slide > 0.95f
                    drawCircle(if (chosen) accent else Color.White.copy(alpha = 0.25f * open), radius = w * 0.075f * open, center = at)
                    drawCircle(Color.White.copy(alpha = 0.8f * open), radius = w * 0.075f * open, center = at, style = Stroke(1.2.dp.toPx()))
                }
            }
            val a = (45f - 90f) * (PI.toFloat() / 180f)
            val at = Offset(c.x + cos(a) * radius * slide, c.y + sin(a) * radius * slide)
            if (t < 0.92f) finger(at, press, accent)
        }
        TipAnim.ZOOM -> {
            // Two fingers spreading apart: the picture grows.
            val spread = phase(t, 0.12f, 0.55f) * (1f - phase(t, 0.75f, 0.92f))
            val press = phase(t, 0.04f, 0.12f) * (1f - phase(t, 0.58f, 0.66f))
            val s = w * (0.4f + 0.36f * spread)
            card(c, s, s, accent)
            val reach = w * (0.12f + 0.24f * phase(t, 0.12f, 0.55f))
            if (t < 0.7f) {
                finger(Offset(c.x - reach * 0.7071f, c.y + reach * 0.7071f), press, accent)
                finger(Offset(c.x + reach * 0.7071f, c.y - reach * 0.7071f), press, accent)
            }
        }
        TipAnim.THREE_FINGERS -> {
            // Three fingers spread: the buttons around the post slip away.
            val spread = phase(t, 0.15f, 0.5f)
            val back = phase(t, 0.78f, 0.95f)
            val chrome = (1f - spread) + back
            card(c, w * 0.6f, h * 0.84f, accent)
            val barW = w * 0.46f
            drawRoundRect(Color.White.copy(alpha = 0.6f * chrome.coerceIn(0f, 1f)), topLeft = Offset(c.x - barW / 2, h * 0.14f), size = Size(barW, h * 0.07f), cornerRadius = CornerRadius(h * 0.035f))
            drawRoundRect(Color.White.copy(alpha = 0.6f * chrome.coerceIn(0f, 1f)), topLeft = Offset(c.x - barW / 2, h * 0.79f), size = Size(barW, h * 0.07f), cornerRadius = CornerRadius(h * 0.035f))
            val press = phase(t, 0.06f, 0.14f) * (1f - phase(t, 0.55f, 0.62f))
            if (t < 0.66f) {
                val reach = w * (0.08f + 0.22f * spread)
                for (k in 0 until 3) {
                    val a = (k * 120f - 90f) * (PI.toFloat() / 180f)
                    finger(Offset(c.x + cos(a) * reach, c.y + sin(a) * reach), press, accent)
                }
            }
        }
        TipAnim.SWIPE_SIDEWAYS, TipAnim.SWIPE_VERTICAL -> {
            val vertical = anim == TipAnim.SWIPE_VERTICAL
            // Back and forth, one direction per half.
            val half = if (t < 0.5f) 0 else 1
            val local = (t - half * 0.5f) / 0.5f
            val move = phase(local, 0.15f, 0.7f)
            val press = phase(local, 0.05f, 0.15f) * (1f - phase(local, 0.72f, 0.82f))
            val dir = if (half == 0) -1f else 1f
            val span = (if (vertical) h else w) * 0.3f
            val from = -dir * span
            val pos = from + (dir * span - from) * move
            val trail = Offset(if (vertical) c.x else c.x + from, if (vertical) c.y + from else c.y)
            val at = if (vertical) Offset(c.x, c.y + pos) else Offset(c.x + pos, c.y)
            if (press > 0.05f) drawLine(accent.copy(alpha = 0.55f * press), trail, at, strokeWidth = w * 0.07f, cap = StrokeCap.Round)
            if (local < 0.85f) finger(at, press, accent)
        }
        TipAnim.TAP -> {
            val press = phase(t, 0.15f, 0.22f) * (1f - phase(t, 0.28f, 0.34f))
            ripple(c, (t - 0.25f) / 0.45f, accent)
            finger(c, press, accent)
        }
        TipAnim.HOLD_REACT -> {
            // A message held down: the row of reactions pops up above it, one
            // is picked, and it lands on the message.
            // (The same message bubble, at the same height, as SWIPE_REPLY's,
            // so the two side by side line up.)
            val bw = w * 0.66f; val bh = h * 0.26f
            val bubble = Offset(c.x, c.y + h * 0.18f)
            val press = phase(t, 0.06f, 0.12f) * (1f - phase(t, 0.62f, 0.68f))
            val lift = phase(t, 0.12f, 0.32f) * (1f - phase(t, 0.8f, 0.9f))
            val bs = 1f + 0.05f * lift
            drawRoundRect(
                accent.copy(alpha = 0.3f), topLeft = Offset(bubble.x - bw * bs / 2, bubble.y - bh * bs / 2), size = Size(bw * bs, bh * bs),
                cornerRadius = CornerRadius(bh * 0.45f)
            )
            drawRoundRect(
                Color.White.copy(alpha = 0.75f), topLeft = Offset(bubble.x - bw * bs / 2, bubble.y - bh * bs / 2), size = Size(bw * bs, bh * bs),
                cornerRadius = CornerRadius(bh * 0.45f), style = Stroke(1.5.dp.toPx())
            )
            val open = phase(t, 0.3f, 0.42f) * (1f - phase(t, 0.66f, 0.74f))
            val pickY = bubble.y - bh * 0.5f - h * 0.2f
            if (open > 0f) {
                val pw = w * 0.86f * open; val ph = h * 0.17f
                drawRoundRect(Color.White.copy(alpha = 0.16f * open), topLeft = Offset(c.x - pw / 2, pickY - ph / 2), size = Size(pw, ph), cornerRadius = CornerRadius(ph / 2))
                for (k in 0 until 5) {
                    val x = c.x - pw / 2 + pw * (k + 0.5f) / 5f
                    val chosen = k == 1 && t > 0.56f
                    val r = ph * 0.3f * (if (chosen) 1.25f else 1f)
                    if (k == 1) heart(Offset(x, pickY), r * 1.4f, accent.copy(alpha = open))
                    else drawCircle(Color.White.copy(alpha = 0.8f * open), radius = r, center = Offset(x, pickY))
                }
            }
            // The chosen reaction under the message.
            val landed = phase(t, 0.68f, 0.78f) * (1f - phase(t, 0.92f, 1f))
            if (landed > 0f) {
                val at = Offset(bubble.x - bw * 0.3f, bubble.y + bh * 0.62f)
                drawCircle(Color.White.copy(alpha = 0.18f * landed), radius = h * 0.07f, center = at)
                heart(at, h * 0.07f * landed, accent.copy(alpha = landed))
            }
            if (t < 0.7f) finger(Offset(bubble.x + bw * 0.18f, bubble.y + bh * 0.1f), press, accent)
        }
        TipAnim.SWIPE_REPLY -> {
            // A message pulled sideways: the reply arrow appears behind it,
            // and it springs back when let go.
            val bw = w * 0.66f; val bh = h * 0.26f
            val by = c.y + h * 0.18f
            val pull = phase(t, 0.15f, 0.55f) * (1f - phase(t, 0.62f, 0.72f))
            val press = phase(t, 0.06f, 0.14f) * (1f - phase(t, 0.58f, 0.64f))
            val dx = w * 0.26f * pull
            val left = c.x - bw / 2 - w * 0.08f
            // The arrow, growing in as the bubble leaves.
            if (pull > 0.05f) {
                val ac = Offset(left + w * 0.02f, by)
                val r = h * 0.1f * pull
                drawCircle(accent.copy(alpha = 0.35f + 0.4f * pull), radius = r * 1.5f, center = ac)
                val head = Path().apply {
                    moveTo(ac.x - r * 0.7f, ac.y); lineTo(ac.x, ac.y - r * 0.6f); lineTo(ac.x, ac.y + r * 0.6f); close()
                }
                drawPath(head, Color.White.copy(alpha = pull))
                drawLine(Color.White.copy(alpha = pull), Offset(ac.x, ac.y), Offset(ac.x + r * 0.8f, ac.y), strokeWidth = r * 0.35f)
            }
            val bc = Offset(c.x - w * 0.04f + dx, by)
            drawRoundRect(accent.copy(alpha = 0.3f), topLeft = Offset(bc.x - bw / 2, bc.y - bh / 2), size = Size(bw, bh), cornerRadius = CornerRadius(bh * 0.45f))
            drawRoundRect(Color.White.copy(alpha = 0.75f), topLeft = Offset(bc.x - bw / 2, bc.y - bh / 2), size = Size(bw, bh), cornerRadius = CornerRadius(bh * 0.45f), style = Stroke(1.5.dp.toPx()))
            if (t < 0.68f) finger(Offset(bc.x - bw * 0.15f, bc.y + bh * 0.1f), press, accent)
        }
        TipAnim.DRAG_HOLD -> {
            // Hold, then drag somewhere else.
            val press = phase(t, 0.05f, 0.15f) * (1f - phase(t, 0.78f, 0.86f))
            val lift = phase(t, 0.15f, 0.32f)
            val move = phase(t, 0.32f, 0.72f)
            val from = Offset(c.x - w * 0.24f, c.y + h * 0.12f)
            val to = Offset(c.x + w * 0.24f, c.y - h * 0.12f)
            val at = Offset(from.x + (to.x - from.x) * move, from.y + (to.y - from.y) * move)
            val s = w * 0.3f * (1f + 0.12f * lift)
            card(at, s, s * 0.7f, accent)
            if (t < 0.88f) finger(Offset(at.x + s * 0.2f, at.y + s * 0.2f), press, accent)
        }
    }
}
