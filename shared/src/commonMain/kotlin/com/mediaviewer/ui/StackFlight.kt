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
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import com.mediaviewer.ui.compat.platformNavBarSpace
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.mediaviewer.ui.theme.Motion
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * v3: how a stack opens, and a post in a grid. The stack's cards, and every
 * other post the page shows, move to their places on it while the rest of the
 * screen fades from one page to the other, and back onto the stack when that
 * page is left. A tapped post grows from its place in the grid into its place
 * in the Timeline the same way, each of its pictures into its own.
 *
 * The stacks and the pages they open are all over the app, so (like
 * [PageSlide]) it's done over the whole of it: a picture of the old screen
 * fades out over the new page, and the cards fly on top. Both ends of each
 * card's way are where the real things are ([flightTile], [flightCard],
 * [flightPart]), which aren't drawn themselves until it lands.
 */
object StackFlight {
    /**
     * Opening a stack into the Timeline sub-tab (and going back to it): the
     * whole post, its name, words and buttons too, grows out of the card's
     * picture, instead of only its picture flying. False: only the picture,
     * as it was before.
     */
    const val WHOLE_ROWS = false

    /** One end of a card's way: a thing that's on the screen. */
    internal class End(
        val id: String, val layer: GraphicsLayer, val corner: Float, val lean: Float, val words: Boolean,
        /** Which page it's on ([LocalFlightPage]). */
        val page: String = "",
        /** Which of the post's pictures it is, or is showing. */
        val picture: () -> Int = { 0 },
        /** The shape of what's in the middle of it, if that isn't all of it. */
        val aspect: () -> Float? = { null },
        /** It's a video, which can't be drawn a second time. */
        val still: Boolean = false,
        /** Its picture fills its box, cut to it (a cell of several), whatever
         *  shape the picture is: so the box is where it lands, known or not. */
        val fills: Boolean = false,
        /** Whether there's something to see there yet. */
        val ready: () -> Boolean = { true },
        /** It's a row, and this is the part of it the stack's card is (a cover). */
        val focus: ((LayoutCoordinates) -> Rect?)? = null,
        /** What's behind its words. */
        val fill: () -> Color = { Color.Black },
        /** It's a circle, however big it is. */
        val round: Boolean = false,
        /** It has an outline, like a stack's cards. */
        val lined: Boolean = corner > 0f,
        /** A post opened from here flies from it. False: only a stack's
         *  cards land on it (a Timeline post's words, which aren't laid out
         *  as its card in the Timeline is). */
        val opensPost: Boolean = true,
        /** It's all of a Timeline sub-tab's post, which grows out of the
         *  stack's card (see [WHOLE_ROWS]). */
        val whole: Boolean = false
    ) {
        var at: LayoutCoordinates? = null
        /** [focus], as a share of all of it. */
        fun share(): Rect? = at?.takeIf { it.isAttached && it.size.width > 0 && it.size.height > 0 }?.let { row ->
            focus?.invoke(row)?.takeIf { it.width > 0f && it.height > 0f }?.let {
                Rect(it.left / row.size.width, it.top / row.size.height, it.right / row.size.width, it.bottom / row.size.height)
            }
        }
        /** On its way, so not drawn where it is. */
        var away by mutableStateOf(false)
        /** The part of it that moves, in its own coordinates. */
        fun part(of: Size): Rect {
            val a = aspect()?.takeIf { it.isFinite() && it > 0f } ?: return Rect(Offset.Zero, of)
            val w = min(of.width, of.height * a)
            val h = w / a
            return Rect(Offset((of.width - w) / 2, (of.height - h) / 2), Size(w, h))
        }
        fun place(): Place? = at?.takeIf { it.isAttached && it.size.width > 0 && it.size.height > 0 }?.let {
            val part = part(Size(it.size.width.toFloat(), it.size.height.toFloat()))
            Place(it.localToRoot(part.center), part.size, if (round) part.size.minDimension / 2 else corner, lean, lined)
        }
        /** What can be seen of it. */
        fun seen(): Rect? = at?.takeIf { it.isAttached }?.boundsInRoot()?.takeIf { it.width > 1f && it.height > 1f }
    }
    internal class Place(val center: Offset, val size: Size, val corner: Float, val lean: Float, val lined: Boolean = corner > 0f)
    /** Something on its way. [picture]: what it was (its part [cut]), null if
     *  it wasn't on the old page. [end]: what it becomes, null if it only goes
     *  behind the stack. */
    internal class Card(val picture: ImageBitmap?, val cut: Rect?, val from: Place, val to: Place, val end: End?, val opens: Boolean, val words: Boolean, val still: Boolean,
        /** Which share of the row it comes out of, or goes back into, is the card (see [End.share]). */
        val cover: Rect? = null,
        /** What was behind its words on the old page (see [End.fill]). */
        val fill: Color = Color.Black)
    internal class Request(val kind: Kind, val key: String, val change: () -> Unit)
    internal enum class Kind { OPEN_STACK, CLOSE_STACK, OPEN_POST, CLOSE_POST, RELAYOUT }

    /** A stack that's open: its cards, front one first. By the page it opened,
     *  as each of the dock's tabs can have one. */
    internal class Opened(val stack: String, val cards: List<String>, val tint: Color)
    internal val opened = HashMap<String, Opened>()
    internal var opening: Opened? = null

    internal var tint = Color.White

    internal val onStack = HashMap<String, End>()
    /** In the order they came: the newest page's are last. */
    internal val onPage = LinkedHashSet<End>()
    internal val onPost = LinkedHashSet<End>()

    /** What lies over an open post: its bars and buttons. It flies behind them. */
    internal class Over(val layer: GraphicsLayer) {
        var at: LayoutCoordinates? = null
        /** What it looked like when the post was left: it's gone by then. */
        var picture: ImageBitmap? = null
        var spot: Pair<Offset, Float>? = null
        /** Where it is, and how much bigger it's drawn there. */
        fun place(): Pair<Offset, Float>? = at?.takeIf { it.isAttached && it.size.width > 0 }?.let {
            val corner = it.localToRoot(Offset.Zero)
            corner to (it.localToRoot(Offset(it.size.width.toFloat(), 0f)).x - corner.x) / it.size.width
        }
    }
    internal val over = LinkedHashSet<Over>()
    /** Those a post is flying behind now. */
    internal var above by mutableStateOf<List<Over>>(emptyList())
    internal var leavesPost = false

    internal var request by mutableStateOf<Request?>(null)
    internal var before by mutableStateOf<ImageBitmap?>(null)
    /** Where the old screen's picture shows the cards that are leaving it. */
    internal var left by mutableStateOf<List<Place>>(emptyList())
    /** Front one first. */
    internal var flying by mutableStateOf<List<Card>>(emptyList())
    internal var moved by mutableFloatStateOf(1f)
    var running by mutableStateOf(false)
        internal set
    /** The cards on their way, as they're drawn this frame: what glass over
     *  them (the Timeline's bars) bends meanwhile, the post itself not being
     *  drawn where it is till it lands. */
    internal var flightBackdrop: GlassBackdrop? = null
    /** Above 0 while something a card is drawn from is being recorded: glass
     *  in it mustn't bend the cards (they'd each hold the other, forever). */
    internal var inCards = 0
    /** Above 0 while what lies over a post ([flightOver]) is drawn: only that
     *  glass bends the cards, never any that's part of one. */
    internal var inOver = 0

    internal fun cardKey(stack: String, id: String) = "$stack|$id"
    /** Whether that card is on its way back onto its stack. */
    internal fun lands(stack: String, id: String) = onStack[cardKey(stack, id)]?.away == true
    /** The profile waits, not drawn, behind a post opened from it. */
    internal var profileHidden = false
    internal fun shown(end: End) = !(profileHidden && end.page == PROFILE) && end.place() != null
    // (Where a post shows each of its pictures, its first.)
    internal fun tile(id: String): End? = onPage.filter { it.id == id && shown(it) && !inRow(it) }.let { all -> all.firstOrNull { it.picture() == 0 } ?: all.lastOrNull() }
    /** Every place the post [id] is on the page: one for each of its pictures
     *  where they're all shown (the Timeline sub-tab), or just the one. */
    internal fun tiles(id: String): List<End> = onPage.filter { it.id == id && shown(it) }
    /** A part of a post that goes as all of it does ([End.whole]). */
    internal fun inRow(end: End) = WHOLE_ROWS && !end.whole && onPage.any { it.whole && it.id == end.id && it.page == end.page }
    /** Where each of a masonry's tiles is, also one that's too far off to be
     *  drawn (so it's no [End]). Only Search's, which looks for one there. */
    internal val far = HashMap<String, LayoutCoordinates>()
    /** Where the post [id] is on the page, on the screen or off it. */
    internal fun spot(id: String): Rect? = tile(id)?.place()?.let { Rect(it.center - Offset(it.size.width / 2, it.size.height / 2), it.size) }
        ?: far[id]?.takeIf { it.isAttached }?.let { Rect(it.localToRoot(Offset.Zero), Size(it.size.width.toFloat(), it.size.height.toFloat())) }
    internal fun parts(id: String): List<End> = onPost.filter { it.id == id && it.place() != null }

    /** [change] opens [stack], which shows [cards]. */
    internal fun open(stack: String, cards: List<String>, tint: Color, change: () -> Unit) {
        if (running || request != null) { change(); return }
        opening = Opened(stack, cards, tint)
        go(Kind.OPEN_STACK, "", change)
    }

    /** [change] goes back from [page] to where its stack is. */
    fun back(page: String, change: () -> Unit) = go(Kind.CLOSE_STACK, page, change)

    /** [change] opens the post [id], tapped in a grid. */
    fun openPost(id: String, change: () -> Unit) = go(Kind.OPEN_POST, id, change)

    /** [change] goes back from the post [id] to the grid it's in. */
    fun closePost(id: String, change: () -> Unit) = go(Kind.CLOSE_POST, id, change)

    /** [change] lays the page [page] out another way (Timeline or Media):
     *  every post on the screen flies from where it is to where it is then. */
    fun relayout(page: String, change: () -> Unit) = go(Kind.RELAYOUT, page, change)

    /** Set while pages are being left all at once ([atOnce]). */
    internal var skipped = false
        private set

    /** What [leave] goes back from just goes (the dock's buttons). */
    internal fun atOnce(leave: () -> Unit) {
        val was = skipped
        skipped = true
        try { leave() } finally { skipped = was }
    }

    private fun go(kind: Kind, key: String, change: () -> Unit) {
        // (Not on the web: each takes a picture of the whole screen.)
        // (v4: a feed opens, closes and swaps its layout at once; only a post
        // flies to the Timeline and back.)
        if (running || request != null || !com.mediaviewer.util.UiToggles.v3Ui || LocalOverlays.reducedAnimations || skipped || PageSlide.running || com.mediaviewer.ui.theme.Motion.still ||
            (com.mediaviewer.util.UiToggles.v4Ui && kind != Kind.OPEN_POST && kind != Kind.CLOSE_POST)) change()
        else request = Request(kind, key, change)
    }

    const val GRID = "grid"
    const val PROFILE = "profile"
}

/** False inside a stack's own cards: they're drawn with the same tiles as
 *  the page, but aren't on it. */
internal val LocalFlightTiles = staticCompositionLocalOf { true }

/** Which page the tiles are on. */
internal val LocalFlightPage = staticCompositionLocalOf { "" }

/** A thing on a page, known by its [id]: where a stack's card lands, or a
 *  post leaves from. [words]: it's text, which the two don't lay out the same
 *  way. [picture]: which of the post's pictures it's showing. [focus]: a row the
 *  card is only a part of (where, in the row): all of the row grows out of it.
 *  [icon]: it's a profile icon of that shape, all the way. */
internal fun Modifier.flightTile(id: String, words: Boolean = false, focus: ((LayoutCoordinates) -> Rect?)? = null, icon: Shape? = null, opensPost: Boolean = true,
    /** The corner it's drawn with, so it flies from (and back to) that one. */
    corner: Dp = 0.dp, whole: Boolean = false, picture: () -> Int = { 0 }): Modifier = composed {
    if (!com.mediaviewer.util.UiToggles.v3Ui || !LocalFlightTiles.current) return@composed Modifier
    val layer = rememberGraphicsLayer()
    val page = LocalFlightPage.current
    val part by rememberUpdatedState(focus)
    val row = focus != null
    val round = icon == com.mediaviewer.ui.theme.AvatarShape
    val corner = if (round || com.mediaviewer.util.UiToggles.squareCorners) 0f else with(LocalDensity.current) { (if (icon == null) corner else 12.dp).toPx() }
    val end = remember(id, layer, words, page, row, round, corner, opensPost, whole) {
        StackFlight.End(id, layer, corner, 0f, words, page, picture, focus = if (row) ({ part?.invoke(it) }) else null, round = round, lined = false, opensPost = opensPost, whole = whole)
    }
    DisposableEffect(end) { StackFlight.onPage.add(end); onDispose { StackFlight.onPage.remove(end) } }
    drawnUnlessAway(end)
}

/** A stack's card: where it leaves from, and comes back to. */
internal fun Modifier.flightCard(stack: String, id: String, corner: Float, lean: Float, round: Boolean = false): Modifier = composed {
    val layer = rememberGraphicsLayer()
    val key = StackFlight.cardKey(stack, id)
    val end = remember(key, layer, corner, lean, round) { StackFlight.End(id, layer, corner, lean, words = false, round = round) }
    DisposableEffect(end) {
        StackFlight.onStack[key] = end
        onDispose { if (StackFlight.onStack[key] === end) StackFlight.onStack.remove(key) }
    }
    drawnUnlessAway(end)
}

/** A picture (its [number]) of the post [id], or the card its text is on,
 *  open in the Timeline: only that, never the empty space around it. See [StackFlight.End] for the rest. */
internal fun Modifier.flightPart(
    id: String, number: Int = 0, words: Boolean = false, corner: Dp = 0.dp, still: Boolean = false, aspect: Float? = null,
    /** See [StackFlight.End.fills]. */
    fills: Boolean = false,
    /** What's behind its [words]. */
    fill: Color = Color.Black, ready: () -> Boolean = { true }
): Modifier = composed {
    if (!com.mediaviewer.util.UiToggles.v3Ui) return@composed Modifier
    val layer = rememberGraphicsLayer()
    val shape by rememberUpdatedState(aspect)
    val loaded by rememberUpdatedState(ready)
    val back by rememberUpdatedState(fill)
    val round = with(LocalDensity.current) { corner.toPx() }
    val end = remember(id, number, layer, words, round, still, fills) {
        StackFlight.End(id, layer, round, 0f, words, picture = { number }, aspect = { shape }, still = still, fills = fills, ready = { loaded() }, fill = { back },
            // (A picture keeps its corner without an outline.)
            lined = words && round > 0f)
    }
    DisposableEffect(end) { StackFlight.onPost.add(end); onDispose { StackFlight.onPost.remove(end) } }
    drawnUnlessAway(end)
}

/** On what lies over a post in the Timeline (see [StackFlight.Over]). */
internal fun Modifier.flightOver(): Modifier = composed {
    if (!com.mediaviewer.util.UiToggles.v3Ui) return@composed Modifier
    val layer = rememberGraphicsLayer()
    val over = remember(layer) { StackFlight.Over(layer) }
    DisposableEffect(over) { StackFlight.over.add(over); onDispose { StackFlight.over.remove(over) } }
    Modifier.onGloballyPositioned { over.at = it }.drawWithContent {
        StackFlight.inOver++
        try { layer.record { this@drawWithContent.drawContent() } } finally { StackFlight.inOver-- }
        drawLayer(layer)
    }
}

private fun drawnUnlessAway(end: StackFlight.End): Modifier = Modifier.onGloballyPositioned { end.at = it }.drawWithContent {
    if (end.still) { if (!end.away) drawContent(); return@drawWithContent }
    StackFlight.inCards++
    try { end.layer.record { this@drawWithContent.drawContent() } } finally { StackFlight.inCards-- }
    if (!end.away) drawLayer(end.layer)
}

/** As far as one frame may take the cards, however long it was. */
private const val LONGEST_STEP = 24_000_000L

/** How long a post's picture may take to load once it has landed, before the
 *  one from the grid lets go. */
private const val LONGEST_WAIT = 1_200_000_000L

/** Something that's leaving the old page. */
private class Leaving(val end: StackFlight.End, val place: StackFlight.Place, val picture: ImageBitmap?, val cut: Rect?, val cover: Rect? = end.share())

/** Goes in the same box as the app, over it. */
@Composable
fun StackFlightHost() {
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val request = StackFlight.request
    val screen = remember { arrayOf(Rect.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { screen[0] = Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat())) })
    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        val f = StackFlight
        var changed = false
        try {
            val kind = request.kind
            val stack = when (kind) {
                StackFlight.Kind.OPEN_STACK -> f.opening
                StackFlight.Kind.CLOSE_STACK -> f.opened[request.key]
                else -> null
            }
            if (stack != null) f.tint = stack.tint
            val leaving = when (kind) {
                StackFlight.Kind.OPEN_STACK -> stack?.cards.orEmpty().mapNotNull { f.onStack[f.cardKey(stack!!.stack, it)] }
                StackFlight.Kind.CLOSE_STACK -> stack?.cards.orEmpty().mapNotNull { f.tile(it) }
                // (Every picture of it, where the page shows them all.)
                StackFlight.Kind.OPEN_POST -> f.tiles(request.key).filter { it.opensPost }
                StackFlight.Kind.CLOSE_POST -> f.parts(request.key)
                StackFlight.Kind.RELAYOUT -> f.onPage.filter { it.page == request.key && !it.whole && f.shown(it) && it.seen()?.overlaps(screen[0]) == true }
            }.filter { it.place() != null }
            // Both at once: neither may keep the tap waiting.
            val tools = if (kind != StackFlight.Kind.CLOSE_POST) emptyList() else f.over.filter { o ->
                o.at?.takeIf { it.isAttached }?.boundsInRoot()?.overlaps(screen[0]) == true
            }
            val (before, sources) = coroutineScope {
                tools.forEach { o ->
                    o.spot = o.place()
                    launch { o.picture = runCatching { o.layer.toImageBitmap() }.getOrNull() }
                }
                // (Only closing a stack cuts the other posts out of the old
                // screen's picture; otherwise it just fades, and a smaller one,
                // quicker to take, doesn't hold the start up as long.)
                val whole = async { runCatching { if (kind == StackFlight.Kind.CLOSE_STACK) view.captureScreen() else view.captureScreenForFade() ?: view.captureScreen() }.getOrNull() }
                val cards = leaving.map { end ->
                    async {
                        val picture = if (end.still) null else runCatching { end.layer.toImageBitmap() }.getOrNull()
                        end.place()?.let { place -> Leaving(end, place, picture, picture?.let { end.part(Size(it.width.toFloat(), it.height.toFloat())) }) }
                    }
                }
                whole.await() to cards.mapNotNull { it.await() }
            }
            // Leaving a stack's page, everything else it shows goes back
            // behind the stack too. (Out of the screen's own picture: that's
            // one, not one for each of them.)
            // (Also when the stack's own posts are scrolled off it: all on the
            // screen go back into it all the same.)
            val others = if (kind != StackFlight.Kind.CLOSE_STACK || before == null || stack == null) emptyList() else {
                val scale = before.width / screen[0].width.coerceAtLeast(1f)
                f.onPage.filter { it.page == request.key && it.id !in stack!!.cards && !f.inRow(it) }.mapNotNull { end ->
                    val seen = end.seen()?.intersect(screen[0])?.takeIf { it.width > 1f && it.height > 1f } ?: return@mapNotNull null
                    val cut = seen.translate(-screen[0].topLeft).let { Rect(it.left * scale, it.top * scale, it.right * scale, it.bottom * scale) }
                    // (Of a row that's half off the screen, only what's seen: its cover is that much off it.)
                    val all = end.place()
                    val cover = if (all == null) null else end.share()?.let { c ->
                        val x = all.center.x - all.size.width / 2 - seen.left; val y = all.center.y - all.size.height / 2 - seen.top
                        Rect(
                            (c.left * all.size.width + x) / seen.width, (c.top * all.size.height + y) / seen.height,
                            (c.right * all.size.width + x) / seen.width, (c.bottom * all.size.height + y) / seen.height
                        )
                    }
                    Leaving(end, StackFlight.Place(seen.center, seen.size, 0f, 0f), before, cut, cover)
                }
            }
            f.running = true
            if (before != null) {
                f.left = (sources + others).map { it.place }
                f.before = before
                f.moved = 0f
            }
            changed = true
            request.change()
            if (before == null) return@LaunchedEffect
            // The new page is composed, laid out and drawn once, under the
            // old one's picture, before anything moves. (A page that's slow
            // to show the cards gets a moment more.)
            fun landings(): List<Pair<Leaving?, StackFlight.End>> = when (kind) {
                // Each to where the same picture of the same post is now. A post
                // showing more of its pictures there than here: the others come
                // out of the one it showed; fewer: the others go into it.
                StackFlight.Kind.RELAYOUT -> {
                    val out = ArrayList<Pair<Leaving?, StackFlight.End>>()
                    val gone = sources.mapTo(HashSet()) { it.end }
                    val targets = f.onPage.filter { it !in gone && !it.whole && it.page == request.key && it.place() != null }.groupBy { it.id }
                    sources.groupBy { it.end.id }.forEach { (id, from) ->
                        val to = targets[id] ?: return@forEach
                        to.forEach { t ->
                            out += (from.firstOrNull { it.end.picture() == t.picture() } ?: from.first().let { Leaving(it.end, it.place, null, null) }) to t
                        }
                        from.filter { s -> to.none { it.picture() == s.end.picture() } }.forEach { out += it to to.first() }
                    }
                    out
                }
                StackFlight.Kind.OPEN_STACK -> sources.mapNotNull { s -> f.tile(s.end.id)?.let { s to it } }
                StackFlight.Kind.CLOSE_STACK -> sources.mapNotNull { s -> f.onStack[f.cardKey(stack!!.stack, s.end.id)]?.takeIf { it.place() != null }?.let { s to it } }
                // The picture the tile was showing goes to its own place, the
                // others come out from behind it.
                StackFlight.Kind.OPEN_POST -> f.parts(request.key).sortedBy { it.picture() }.let { parts ->
                    val source = sources.firstOrNull() ?: return@let emptyList()
                    // (Each picture the page showed goes from its own place to its own.)
                    if (sources.size > 1) return@let parts.map { p -> sources.firstOrNull { it.end.picture() == p.picture() } to p }.sortedBy { if (it.first != null) 0 else 1 }
                    val front = parts.getOrNull(source.end.picture().coerceAtMost(parts.lastIndex))
                    (listOfNotNull(front) + parts.filter { it !== front }).map { (if (it === front) source else null) to it }
                }
                StackFlight.Kind.CLOSE_POST -> f.tiles(request.key).filter { it.opensPost }.let { tiles ->
                    // (Back to a page that shows every picture: each to its own.)
                    if (tiles.size > 1) sources.map { s -> s to (tiles.firstOrNull { it.picture() == s.end.picture() } ?: tiles.first()) }
                    else tiles.firstOrNull()?.let { tile ->
                        val showing = tile.picture().coerceAtMost(sources.maxOfOrNull { it.end.picture() } ?: 0)
                        sources.sortedBy { if (it.end.picture() == showing) -1 else it.end.picture() }.map { it to tile }
                    }.orEmpty()
                }
            }
            var frames = 0
            while (frames < 2 || (frames < 8 && landings().size < sources.size)) { withFrameNanos { }; frames++ }
            val lands = landings()
            val opens = kind == StackFlight.Kind.OPEN_STACK || kind == StackFlight.Kind.OPEN_POST || kind == StackFlight.Kind.RELAYOUT
            val cards = lands.mapIndexedNotNull { i, (was, end) ->
                val from = was ?: sources.first()
                // (The post's other pictures only go behind the one its tile shows.)
                if (i > 0 && kind == StackFlight.Kind.CLOSE_POST && f.tiles(request.key).count { it.opensPost } <= 1) return@mapIndexedNotNull StackFlight.Card(
                    from.picture, from.cut, from.place, end.place() ?: return@mapIndexedNotNull null, null, opens = false, words = false, still = false
                )
                StackFlight.Card(
                    was?.picture, was?.cut, from.place, end.place() ?: return@mapIndexedNotNull null, end, opens,
                    words = end.words || from.end.words, still = end.still || from.end.still, cover = if (opens) end.share() else from.cover, fill = from.end.fill()
                )
            }
            val behind = when (kind) {
                // Every other post the page shows comes out from behind the
                // stack. (As it is there: its shape moves, loaded or not.)
                StackFlight.Kind.OPEN_STACK -> {
                    val page = lands.firstOrNull()?.second?.page.orEmpty()
                    if (stack != null) f.opened[page] = stack
                    val back = sources.lastOrNull()?.place
                    if (back == null || lands.isEmpty()) emptyList() else {
                        val landed = lands.map { it.second }
                        f.onPage.filter { it.page == page && it !in landed && !f.inRow(it) && (it.id !in landed.map { l -> l.id }) && it.seen()?.overlaps(screen[0]) == true }.mapNotNull { end ->
                            StackFlight.Card(null, null, back, end.place() ?: return@mapNotNull null, end, opens = true, words = false, still = false, cover = end.share())
                        }
                    }
                }
                StackFlight.Kind.CLOSE_STACK -> {
                    val back = lands.lastOrNull()?.second?.place()
                        ?: stack?.cards.orEmpty().asReversed().firstNotNullOfOrNull { f.onStack[f.cardKey(stack!!.stack, it)]?.place() }
                    if (back == null) emptyList()
                    else others.map { StackFlight.Card(it.picture, it.cut, it.place, back, null, opens = false, words = false, still = false, cover = it.cover) }
                }
                else -> emptyList()
            }
            if (kind == StackFlight.Kind.CLOSE_STACK) f.opened.remove(request.key)
            f.leavesPost = kind == StackFlight.Kind.CLOSE_POST
            f.above = if (kind == StackFlight.Kind.OPEN_POST) f.over.toList() else tools
            f.flying = cards + behind
            f.flying.forEach { it.end?.away = true }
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
            // The Timeline's picture may still be loading: the grid's stays
            // where it landed until then, so there's never a black moment.
            f.before = null
            f.left = emptyList()
            val landed = cards.filter { it.opens && it.picture != null && !it.words }.mapNotNull { it.end }
            val since = last
            while (landed.any { !it.ready() && it.place() != null } && last - since < LONGEST_WAIT) last = withFrameNanos { it }
        } finally {
            if (!changed) request.change()
            f.flying.forEach { card -> card.end?.let { it.layer.alpha = 1f; it.away = false } }
            f.flying = emptyList()
            f.above.forEach { it.picture = null }
            f.above = emptyList()
            f.left = emptyList()
            f.before = null
            f.opening = null
            f.running = false
            f.request = null
        }
    }
    val picture = StackFlight.before
    if (picture == null && StackFlight.flying.isEmpty()) return
    val origin = remember { arrayOf(Offset.Zero) }
    val cardsLayer = rememberGraphicsLayer()
    DisposableEffect(cardsLayer) {
        StackFlight.flightBackdrop = GlassBackdrop(cardsLayer) { origin[0] }
        onDispose { StackFlight.flightBackdrop = null }
    }
    // (v4: the old page's picture stops at the dock. Over it, the dock was a
    // still picture of itself, not glass, till the flight was over.)
    val dockCut = if (glassDock && rememberDockEdge() == DockEdge.BOTTOM) with(androidx.compose.ui.platform.LocalDensity.current) {
        Dock.HEIGHT.toPx() + androidx.compose.foundation.layout.WindowInsets.platformNavBarSpace.getBottom(this)
    } else 0f
    Box(
        Modifier.zIndex(12f).fillMaxSize().onGloballyPositioned { origin[0] = it.positionInRoot() }
            .then(if (picture != null) Modifier.clickable(interactionSource = null, indication = null) {} else Modifier)
    ) {
        // The old page. (Drawn as one thing, or the places its cards left
        // would show through each other as it fades.)
        if (picture != null) Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = (1f - 1.5f * StackFlight.moved).coerceAtLeast(0f); compositingStrategy = CompositingStrategy.Offscreen }
                .drawBehind {
                    if (dockCut > 0f) clipRect(0f, 0f, size.width, size.height - dockCut) {
                        drawImage(picture, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                    } else drawImage(picture, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                    // (Not before they're drawn on top of it.)
                    if (StackFlight.flying.isNotEmpty()) StackFlight.left.forEach { p ->
                        val edge = if (p.lined) 2.dp.toPx() else 0f
                        // (Cut out, so the page under it shows there: black, the
                        // cards behind a stack's front one peeked out as shapes.)
                        placed(p.center - origin[0], p.size, p.lean) {
                            drawRoundRect(Color.Black, Offset(-edge, -edge), Size(p.size.width + 2 * edge, p.size.height + 2 * edge), CornerRadius(p.corner + edge), blendMode = androidx.compose.ui.graphics.BlendMode.Clear)
                        }
                    }
                }
        )
        // The cards, the front one on top, behind the dock like the pages.
        Box(
            Modifier.fillMaxSize().aboveDock().clipToBounds().drawBehind {
                val t = StackFlight.moved
                // (Into a layer of their own first: the glass over them bends it.)
                StackFlight.inCards++
                // (Its own density: handed the page's drawing scope, the two asked each
                // other for it forever.)
                try {
                    cardsLayer.record(androidx.compose.ui.unit.Density(density, fontScale), layoutDirection, IntSize(size.width.roundToInt(), size.height.roundToInt())) {
                        StackFlight.flying.asReversed().forEach { fly(it, t, origin[0], v3Fill(StackFlight.tint)) }
                    }
                } finally { StackFlight.inCards-- }
                drawLayer(cardsLayer)
                LiquidGlass.recorded(cardsLayer)
                // A post's bars and buttons again, but only where it covers
                // them: beside it they're there already, fading just as much.
                if (StackFlight.above.isEmpty() || StackFlight.flying.isEmpty()) return@drawBehind
                val covered = Path()
                StackFlight.flying.forEach { card ->
                    val b = card.end?.place() ?: card.to
                    val w = mix(card.from.size.width, b.size.width, t); val h = mix(card.from.size.height, b.size.height, t)
                    val x = mix(card.from.center.x, b.center.x, t) - origin[0].x; val y = mix(card.from.center.y, b.center.y, t) - origin[0].y
                    covered.addRect(Rect(x - w / 2, y - h / 2, x + w / 2, y + h / 2))
                }
                val seen = (1.5f * t).coerceAtMost(1f).let { if (StackFlight.leavesPost) 1f - it else it }
                fun DrawScope.put(at: Pair<Offset, Float>?, draw: DrawScope.() -> Unit) {
                    if (at != null) withTransform({ translate(at.first.x - origin[0].x, at.first.y - origin[0].y); scale(at.second, at.second, Offset.Zero) }) { draw() }
                }
                clipPath(covered) {
                    StackFlight.above.forEach { over ->
                        if (StackFlight.leavesPost) {
                            val was = over.picture ?: return@forEach
                            put(over.spot) { drawImage(was, alpha = seen) }
                        } else {
                            // (Not the layer's own alpha: it's drawn where it is, too.)
                            drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { alpha = seen })
                            put(over.place()) { drawLayer(over.layer) }
                            drawContext.canvas.restore()
                        }
                    }
                }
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
    val b = (card.end?.place() ?: card.to).let { b0 ->
        // A picture whose shape isn't known there yet (its post doesn't say,
        // and it hasn't loaded) would fly as the whole box it'll be in, black
        // round it: it's the shape it had where it left instead, fitted in.
        val unknown = card.end != null && card.end.aspect() == null && !card.words && card.cover == null && !card.end.whole && !card.end.fills
        if (!unknown || a.size.height <= 0f || b0.size.height <= 0f) b0 else {
            val r = a.size.width / a.size.height
            val w = minOf(b0.size.width, b0.size.height * r)
            StackFlight.Place(b0.center, Size(w, w / r), b0.corner, b0.lean, b0.lined)
        }
    }
    val size = Size(mix(a.size.width, b.size.width, t), mix(a.size.height, b.size.height, t))
    val corner = mix(a.corner, b.corner, t)
    // (Only a stack's card has an outline. A text post draws its own.)
    val outline = if (card.words) 0f else mix(if (a.lined) 1f else 0f, if (b.lined) 1f else 0f, t)
    placed(Offset(mix(a.center.x, b.center.x, t), mix(a.center.y, b.center.y, t)) - origin, size, mix(a.lean, b.lean, t)) {
        val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(corner))) }
        clipPath(shape) {
            if (card.cover != null) { row(card, card.cover, t, size); return@clipPath }
            val turned = ((t - 0.25f) / 0.5f).coerceIn(0f, 1f)
            // (Behind words it turns from the one's color into the other's: the
            // two aren't always the same shape, so some of it is seen beside them.)
            // (Nothing behind a picture: a see-through one showed black on its way.)
            if (card.words) drawRect(lerp(card.fill, card.end?.fill?.invoke() ?: card.fill, turned), size = size)
            // The stack has the middle of the picture the page has all of.
            // So the page's fills the card and the stack's fits inside it:
            // that way the two lie exactly on each other, and nothing is
            // seen of one turning into the other.
            val landing = card.end?.layer
            val whole = landing?.let { Size(it.size.width.toFloat(), it.size.height.toFloat()) } ?: Size.Zero
            val part = card.end?.part(whole) ?: Rect.Zero
            fun was(fill: Boolean, alpha: Float = 1f) {
                val picture = card.picture ?: return
                val cut = card.cut ?: return
                scaled(size, cut.size, fill) {
                    drawImage(
                        picture, IntOffset(cut.left.roundToInt(), cut.top.roundToInt()), IntSize(cut.width.roundToInt(), cut.height.roundToInt()),
                        dstSize = IntSize(cut.width.roundToInt(), cut.height.roundToInt()), alpha = alpha
                    )
                }
            }
            fun becomes(fill: Boolean, alpha: Float = 1f) {
                if (landing == null || card.end.still) return
                landing.alpha = alpha
                scaled(size, part.size, fill) { translate(-part.left, -part.top) { drawLayer(landing) } }
            }
            when {
                // (A video: only the grid's picture of it can be drawn.)
                card.still -> { was(fill = true); becomes(fill = true) }
                // (Words are laid out anew: all of them, one fading into the other.)
                card.words -> { was(fill = false, alpha = 1f - turned); becomes(fill = false, alpha = turned) }
                card.opens -> {
                    // (While there's nothing there yet, what it was stays.)
                    val there = card.end?.ready?.invoke() != false
                    if (!there) was(fill = true)
                    becomes(fill = true)
                    if (there) was(fill = false, alpha = 1f - turned)
                }
                else -> { was(fill = true); becomes(fill = false, alpha = turned) }
            }
        }
        val width = 1.5.dp.toPx()
        if (outline > 0f) drawRoundRect(
            line, Offset(-width / 2, -width / 2), Size(size.width + width, size.height + width),
            CornerRadius(corner + width / 2), Stroke(width), alpha = outline
        )
    }
}

/** A row on its way out of the stack's card, or back into it, as big as [size]
 *  now. Its [cover] stays right on the card the whole way, and what's beside
 *  it (its words, its color) comes out from under that as it gets wider. */
private fun DrawScope.row(card: StackFlight.Card, cover: Rect, t: Float, size: Size) {
    val whole = if (card.opens) card.end?.place()?.size ?: card.to.size else card.from.size
    val small = if (card.opens) card.from.size else card.end?.place()?.size ?: card.to.size
    // How much of a row it is: none on the stack, all of it on the page.
    val u = if (card.opens) t else 1f - t
    val own = Size(cover.width * whole.width, cover.height * whole.height)
    if (own.width <= 0f || own.height <= 0f) return
    val now = Size(mix(small.width, own.width, u), mix(small.height, own.height, u))
    val at = Offset(cover.left * whole.width * u, cover.top * whole.height * u)
    val scale = max(now.width / own.width, now.height / own.height)
    val corner = at - Offset(cover.left * whole.width, cover.top * whole.height) * scale
    fun all(from: Size, draw: DrawScope.() -> Unit) {
        if (from.width > 0f && from.height > 0f) withTransform({
            translate(corner.x, corner.y)
            scale(scale * whole.width / from.width, scale * whole.height / from.height, Offset.Zero)
        }) { draw() }
    }
    fun picture(alpha: Float, into: Size, place: Offset) {
        val picture = card.picture ?: return
        val cut = card.cut ?: return
        drawImage(
            picture, IntOffset(cut.left.roundToInt(), cut.top.roundToInt()), IntSize(cut.width.roundToInt(), cut.height.roundToInt()),
            IntOffset(place.x.roundToInt(), place.y.roundToInt()), IntSize(into.width.roundToInt(), into.height.roundToInt()), alpha = alpha
        )
    }
    val layer = card.end?.layer
    val turned = ((t - 0.35f) / 0.5f).coerceIn(0f, 1f)
    if (card.opens) {
        if (layer != null) { layer.alpha = 1f; all(Size(layer.size.width.toFloat(), layer.size.height.toFloat())) { drawLayer(layer) } }
        // (The row's own cover is smaller, and may not be there yet: the card's lies on it.)
        if (turned < 1f) picture(1f - turned, now, at)
    } else {
        card.cut?.let { all(it.size) { picture(1f, it.size, Offset.Zero) } }
        if (layer != null && turned > 0f) {
            layer.alpha = turned
            withTransform({ translate(at.x, at.y); scale(now.width / layer.size.width.coerceAtLeast(1), now.height / layer.size.height.coerceAtLeast(1), Offset.Zero) }) { drawLayer(layer) }
        }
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
