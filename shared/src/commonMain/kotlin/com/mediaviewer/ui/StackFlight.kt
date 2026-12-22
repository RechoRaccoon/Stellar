package com.mediaviewer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.mediaviewer.ui.theme.Motion
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * v3: how a stack opens. Its cards move to their places on the page it opens
 * while the rest of the screen fades from one page to the other, and move
 * back onto the stack when that page is left.
 *
 * The stacks and the pages they open are all over the app, so (like
 * [PageSlide]) it's done over the whole of it: a picture of the old screen
 * fades out over the new page, and the cards fly on top. Both ends of each
 * card's way are where the real things are ([flightTile], [flightCard]),
 * which aren't drawn themselves until it lands.
 */
object StackFlight {
    /** One end of a card's way. */
    internal class End(val layer: GraphicsLayer, val corner: Float, val lean: Float, val words: Boolean) {
        var at: LayoutCoordinates? = null
        fun place(): Place? = at?.takeIf { it.isAttached && it.size.width > 0 && it.size.height > 0 }?.let {
            val size = Size(it.size.width.toFloat(), it.size.height.toFloat())
            Place(it.localToRoot(Offset(size.width / 2, size.height / 2)), size, corner, lean)
        }
    }
    internal class Place(val center: Offset, val size: Size, val corner: Float, val lean: Float)
    internal class Card(val id: String, val picture: ImageBitmap, val from: Place, val to: Place, val end: End, val opens: Boolean, val words: Boolean)
    internal class Request(val open: Boolean, val change: () -> Unit)

    /** The stack that's open (or was last): its key, and its cards, front
     *  one first. Only these have an end on the page it opens. */
    private var stack: String? = null
    internal var cards: List<String> = emptyList()
        private set

    internal var tint = Color.White
        private set

    internal val onStack = HashMap<String, End>()
    internal val onPage = HashMap<String, End>()

    internal var request by mutableStateOf<Request?>(null)
    internal var before by mutableStateOf<ImageBitmap?>(null)
    /** Where the old screen's picture shows the cards that are leaving it. */
    internal var left by mutableStateOf<List<Place>>(emptyList())
    internal var flying by mutableStateOf<List<Card>>(emptyList())
    /** The cards that are on their way, so aren't drawn where they'll be. */
    internal var hidden by mutableStateOf<Set<String>>(emptySet())
    internal var moved by mutableFloatStateOf(1f)
    var running by mutableStateOf(false)
        internal set

    internal fun cardKey(stack: String, id: String) = "$stack|$id"
    /** Whether that card is on its way back onto its stack. */
    internal fun lands(stack: String, id: String) = id in hidden && onStack[cardKey(stack, id)].let { end -> end != null && flying.any { it.end === end } }
    internal fun stackEnd(id: String): End? = stack?.let { onStack[cardKey(it, id)] }

    /** [change] opens [stack], which shows [cards]. */
    internal fun open(stack: String, cards: List<String>, tint: Color, change: () -> Unit) {
        if (running || request != null) { change(); return }
        this.stack = stack
        this.cards = cards
        this.tint = tint
        go(true, change)
    }

    /** [change] goes back to where the open stack is. */
    fun back(change: () -> Unit) {
        if (running || request != null) { change(); return }
        go(false, change)
    }

    /** Set while pages are being left all at once ([atOnce]). */
    internal var skipped = false
        private set

    /** What [leave] goes back from just goes (the dock's buttons). */
    internal fun atOnce(leave: () -> Unit) {
        skipped = true
        try { leave() } finally { skipped = false }
    }

    private fun go(open: Boolean, change: () -> Unit) {
        if (!com.mediaviewer.util.UiToggles.v3Ui || LocalOverlays.reducedAnimations || skipped || PageSlide.running) change()
        else request = Request(open, change)
    }
}

/** False inside a stack's own cards: they're drawn with the same tiles as
 *  the page, but aren't on it. */
internal val LocalFlightTiles = staticCompositionLocalOf { true }

/** A thing on a page: where the card of the open stack with this [id] lands.
 *  [words]: it's text, which the two pages don't lay out the same way. */
internal fun Modifier.flightTile(id: String, words: Boolean = false): Modifier = composed {
    // (Read once: which cards those are only changes with the page.)
    if (!com.mediaviewer.util.UiToggles.v3Ui || !LocalFlightTiles.current || !remember(id) { id in StackFlight.cards }) return@composed Modifier
    flightEnd(id, id, StackFlight.onPage, corner = 0f, lean = 0f, words)
}

/** A stack's card: where it leaves from, and comes back to. */
internal fun Modifier.flightCard(stack: String, id: String, corner: Float, lean: Float): Modifier = composed {
    flightEnd(StackFlight.cardKey(stack, id), id, StackFlight.onStack, corner, lean)
}

@Composable
private fun flightEnd(key: String, id: String, ends: HashMap<String, StackFlight.End>, corner: Float, lean: Float, words: Boolean = false): Modifier {
    val layer = rememberGraphicsLayer()
    val end = remember(key, layer, corner, lean, words) { StackFlight.End(layer, corner, lean, words) }
    DisposableEffect(end) {
        ends[key] = end
        onDispose { if (ends[key] === end) ends.remove(key) }
    }
    return Modifier.onGloballyPositioned { end.at = it }.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        if (id !in StackFlight.hidden || StackFlight.flying.none { it.end === end }) drawLayer(layer)
    }
}

/** As far as one frame may take the cards, however long it was. */
private const val LONGEST_STEP = 24_000_000L

/** Goes in the same box as the app, over it. */
@Composable
fun StackFlightHost() {
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val request = StackFlight.request
    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        var changed = false
        try {
            val f = StackFlight
            val sources = f.cards.mapNotNull { id ->
                val end = (if (request.open) f.stackEnd(id) else f.onPage[id]) ?: return@mapNotNull null
                val place = end.place() ?: return@mapNotNull null
                Triple(id, end, place)
            }
            // Both at once: neither may keep the tap waiting.
            val (before, pictures) = coroutineScope {
                val screen = async { runCatching { view.captureScreen() }.getOrNull() }
                val cards = sources.map { (_, end, _) -> async { runCatching { end.layer.toImageBitmap() }.getOrNull() } }
                screen.await() to cards.map { it.await() }
            }
            f.running = true
            if (before != null) {
                f.left = sources.map { it.third }
                f.before = before
                f.moved = 0f
            }
            changed = true
            request.change()
            if (before == null) return@LaunchedEffect
            // The new page is composed, laid out and drawn once, under the
            // old one's picture, before anything moves. (A page that's slow
            // to show the cards gets a moment more.)
            fun landing(id: String) = if (request.open) f.onPage[id] else f.stackEnd(id)
            var frames = 0
            while (frames < 2 || (frames < 8 && sources.any { landing(it.first)?.place() == null })) { withFrameNanos { }; frames++ }
            f.flying = sources.mapIndexedNotNull { i, (id, was, from) ->
                val end = landing(id) ?: return@mapIndexedNotNull null
                StackFlight.Card(id, pictures[i] ?: return@mapIndexedNotNull null, from, end.place() ?: return@mapIndexedNotNull null, end, request.open, words = end.words || was.words)
            }
            f.hidden = f.flying.mapTo(HashSet()) { it.id }
            // By hand: the page behind is still filling in, and a frame that
            // took long would otherwise skip that much of the way.
            val whole = Motion.FLIGHT * 1_000_000L
            var played = 0L
            var last = withFrameNanos { it }
            while (played < whole) {
                val now = withFrameNanos { it }
                played += (now - last).coerceAtMost(LONGEST_STEP)
                last = now
                f.moved = Motion.GLIDE.transform((played.toFloat() / whole).coerceAtMost(1f))
            }
        } finally {
            if (!changed) request.change()
            StackFlight.flying.forEach { it.end.layer.alpha = 1f }
            StackFlight.hidden = emptySet()
            StackFlight.flying = emptyList()
            StackFlight.left = emptyList()
            StackFlight.before = null
            StackFlight.running = false
            StackFlight.request = null
        }
    }
    val picture = StackFlight.before ?: return
    val origin = remember { arrayOf(Offset.Zero) }
    Box(
        Modifier.zIndex(12f).fillMaxSize().onGloballyPositioned { origin[0] = it.positionInRoot() }
            .clickable(interactionSource = null, indication = null) {}
    ) {
        // The old page. (Drawn as one thing, or the places its cards left
        // would show through each other as it fades.)
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = (1f - 1.5f * StackFlight.moved).coerceAtLeast(0f); compositingStrategy = CompositingStrategy.Offscreen }
                .drawBehind {
                    drawImage(picture, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                    // (Not before they're drawn on top of it.)
                    if (StackFlight.flying.isNotEmpty()) StackFlight.left.forEach { p ->
                        val edge = 2.dp.toPx()
                        placed(p.center - origin[0], p.size, p.lean) {
                            drawRoundRect(Color.Black, Offset(-edge, -edge), Size(p.size.width + 2 * edge, p.size.height + 2 * edge), CornerRadius(p.corner + edge))
                        }
                    }
                }
        )
        // The cards, the front one on top, behind the dock like the pages.
        Box(
            Modifier.fillMaxSize().aboveDock().clipToBounds().drawBehind {
                val t = StackFlight.moved
                StackFlight.flying.asReversed().forEach { fly(it, t, origin[0], v3Fill(StackFlight.tint)) }
            }
        )
    }
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Draws in the coordinates of something [size] big, turned about its middle. */
private fun DrawScope.placed(center: Offset, size: Size, lean: Float, draw: DrawScope.() -> Unit) = withTransform({
    rotate(lean, center)
    translate(center.x - size.width / 2, center.y - size.height / 2)
}) { draw() }

/** One card, [t] of the way: cropped to its shape there, and turning from
 *  the way one page draws it into the way the other does. */
private fun DrawScope.fly(card: StackFlight.Card, t: Float, origin: Offset, line: Color) {
    val a = card.from
    // (Where it is now: the page may still be filling in around it.)
    val b = card.end.place() ?: card.to
    val size = Size(mix(a.size.width, b.size.width, t), mix(a.size.height, b.size.height, t))
    val corner = mix(a.corner, b.corner, t)
    // (Only a stack's card has an outline.)
    val outline = mix(if (a.corner > 0f) 1f else 0f, if (b.corner > 0f) 1f else 0f, t)
    placed(Offset(mix(a.center.x, b.center.x, t), mix(a.center.y, b.center.y, t)) - origin, size, mix(a.lean, b.lean, t)) {
        val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(corner))) }
        clipPath(shape) {
            drawRect(Color.Black, size = size)
            // The stack has the middle of the picture the page has all of.
            // So the page's fills the card and the stack's fits inside it:
            // that way the two lie exactly on each other, and nothing is
            // seen of one turning into the other.
            val own = Size(card.picture.width.toFloat(), card.picture.height.toFloat())
            val landing = card.end.layer
            val there = Size(landing.size.width.toFloat(), landing.size.height.toFloat())
            val turned = ((t - 0.25f) / 0.5f).coerceIn(0f, 1f)
            // (Words are laid out anew: all of them, one fading into the other.)
            if (card.words) {
                landing.alpha = turned
                scaled(size, own, fill = false) { drawImage(card.picture, alpha = 1f - turned) }
                scaled(size, there, fill = false) { drawLayer(landing) }
            } else if (card.opens) {
                scaled(size, there, fill = true) { drawLayer(landing) }
                scaled(size, own, fill = false) { drawImage(card.picture, alpha = 1f - turned) }
            } else {
                scaled(size, own, fill = true) { drawImage(card.picture) }
                landing.alpha = turned
                scaled(size, there, fill = false) { drawLayer(landing) }
            }
        }
        val width = 1.5.dp.toPx()
        if (outline > 0f) drawRoundRect(
            line, Offset(-width / 2, -width / 2), Size(size.width + width, size.height + width),
            CornerRadius(corner + width / 2), Stroke(width), alpha = outline
        )
    }
}

/** Something [own] big, made to [fill] [size], or to fit in it, centered. */
private fun DrawScope.scaled(size: Size, own: Size, fill: Boolean, draw: DrawScope.() -> Unit) {
    if (own.width <= 0f || own.height <= 0f) return
    val x = size.width / own.width
    val y = size.height / own.height
    val scale = if (fill) max(x, y) else min(x, y)
    withTransform({
        translate((size.width - own.width * scale) / 2, (size.height - own.height * scale) / 2)
        scale(scale, scale, Offset.Zero)
    }) { draw() }
}
