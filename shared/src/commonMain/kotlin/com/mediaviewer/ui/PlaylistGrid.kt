package com.mediaviewer.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.model.MediaItem
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.util.LocalFeed
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.MainViewModel

/** How many cards a stack shows. */
internal const val STACKED = 3

/**
 * How a stack's cards lie. Every stack takes up the same square, whatever
 * shape its cards are: square ones sit on each other, thin ones (posters)
 * are as tall and spread out sideways, wide ones (videos) are as wide and
 * spread out upward. [width] and [height] are the front card's share of the
 * square; each card behind leans [lean] degrees more and is moved by
 * [right] / [up] of its own size.
 */
internal enum class StackShape(val width: Float, val height: Float, val lean: Float, val right: Float, val up: Float) {
    // (Turned about its middle, a card's corners poke out on every side:
    // moved up and right by as much, they only show there.)
    // The front card starts at the left edge and the last one's corner ends
    // at the right one, so it's the whole stack that's in the middle, over
    // its name, not the front card (which is a little left of it: Recho
    // chose this).
    SQUARE(0.86f, 0.86f, 5f, 0.04f, 0.04f),
    TALL(0.573f, 0.86f, 5f, 0.306f, 0.042f),
    WIDE(0.94f, 0.527f, 3.5f, 0.0165f, 0.3235f),
    // (Profile icons. Most are round, and a round one has no corners to poke out:
    // those behind are further out, or there'd be next to nothing of them.)
    ICONS(0.72f, 0.72f, 5f, 0.15f, 0.15f)
}

/** One card of a stack: what [id] names on the page the stack opens is where
 *  it goes then (see [StackFlight]). */
internal class StackCard(val id: String, /** Whose icon it is, and nothing around that: it has their icon's shape. */ val icon: String? = null, val content: @Composable BoxScope.() -> Unit)

/** One stack on a profile: a playlist, or one of the profile's own kinds of
 *  things (posts, likes, reviews…). [cards] are its newest, front one first. */
internal class ProfileStack(
    val key: String, val name: String, val shape: StackShape,
    val cards: List<StackCard>,
    val loading: Boolean, val failed: Boolean,
    /** Shows its name before what's in it has loaded. */
    val named: Boolean = false,
    /** Loads what it shows, for as long as it's on the page. */
    val load: @Composable () -> Unit = {},
    val onRetry: () -> Unit = {},
    /** One you made: what a tap does while your profile is being edited. */
    val onEdit: (() -> Unit)? = null,
    /** While your profile's edited: deletes it (asking first). */
    val onRemove: (() -> Unit)? = null,
    /** …hides it from everyone else, or shows it again ([hidden]: it is). */
    val onHide: (() -> Unit)? = null,
    val hidden: Boolean = false,
    /** Its cards aren't posts: opening it only says something. */
    val notice: Boolean = false,
    /** Opens with nothing in it too. */
    val opensEmpty: Boolean = false,
    /** After its name. */
    val mark: androidx.compose.ui.graphics.vector.ImageVector? = null,
    /** Its name is being typed, right there: what it's called in the end. */
    val onNamed: ((String) -> Unit)? = null,
    val onOpen: () -> Unit
)

/** Makes a new feed: a stack like the others, but its cards are filled with
 *  the color, and the front one has a plus. */
@Composable
internal fun AddStack(tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val cards = androidx.compose.runtime.remember(tint) {
        List(STACKED) { i ->
            StackCard("add:$i") {
                Box(Modifier.fillMaxSize().v3Surface(tint, filled = true, shape = STACK_CARD_INSIDE), contentAlignment = Alignment.Center) {
                    if (i == 0) Icon(Icons.Default.Add, contentDescription = tr("Create Feed"), tint = Color.White, modifier = Modifier.size(56.dp))
                }
            }
        }
    }
    val stack = ProfileStack("add", "", StackShape.SQUARE, cards, loading = false, failed = false) {}
    Box(modifier.fillMaxWidth().aspectRatio(1f)) {
        val front = Modifier.align(Alignment.BottomStart).fillMaxWidth(stack.shape.width).fillMaxHeight(stack.shape.height)
        // (Outlined in black: that's all that tells one from the next.)
        for (depth in cards.indices) StackedCard(stack, depth, tint, front, line = v3Dark(tint))
        Box(Modifier.fillMaxSize().zIndex(1f).clickable(interactionSource = null, indication = null) { tap(); onClick() })
    }
}

/** A profile's playlists as stacks of their newest posts. */
internal fun playlistStacks(
    feeds: List<LocalFeed>, liquidGlass: Boolean,
    stateOf: (LocalFeed) -> MainViewModel.HubListState?,
    onLoad: (LocalFeed) -> Unit, onEdit: ((LocalFeed) -> Unit)? = null,
    onRemove: ((LocalFeed) -> Unit)? = null, onHide: ((LocalFeed) -> Unit)? = null, hidden: Set<String> = emptySet(),
    onOpen: (LocalFeed) -> Unit
): List<ProfileStack> = feeds.filterNot { onRemove == null && builtFeedHidden(it, stateOf(it)) && LocalOverlays.missesE621?.invoke(it) != true }.map { feed ->
    val state = stateOf(feed)
    if (feed.isProfiles) return@map ProfileStack(
        key = feed.id, name = feed.name, shape = StackShape.ICONS, cards = peopleCards(feed),
        loading = com.mediaviewer.util.People.loading(feed.people) && peopleCards(feed).isEmpty(), failed = com.mediaviewer.util.People.failed(feed.people),
        load = { BuiltFeedLoading(feed, state) { onLoad(feed) }; LoadPeople(feed) },
        onRetry = { LocalOverlays.readPeopleAgain?.invoke(feed) }, onEdit = onEdit?.let { edit -> { edit(feed) } },
        onRemove = onRemove?.let { remove -> { remove(feed) } }, onHide = onHide?.let { hide -> { hide(feed) } }, hidden = feed.id in hidden, onOpen = { onOpen(feed) }
    )
    val posts = state?.posts.orEmpty()
    val needsE621 = posts.isEmpty() && LocalOverlays.missesE621?.invoke(feed) == true
    ProfileStack(
        key = feed.id, name = feed.name, shape = StackShape.SQUARE,
        cards = if (needsE621) e621Cards() else postCards(posts, liquidGlass),
        loading = !needsE621 && (state == null || (state.loading && posts.isEmpty())), failed = state?.failed == true, notice = needsE621,
        // (One left out while it's empty is read by [HiddenPlaylists].)
        load = { if (!feed.hideWhenEmpty) BuiltFeedLoading(feed, state) { onLoad(feed) } },
        onRetry = { onLoad(feed) }, onEdit = onEdit?.let { edit -> { edit(feed) } },
        onRemove = onRemove?.let { remove -> { remove(feed) } }, onHide = onHide?.let { hide -> { hide(feed) } }, hidden = feed.id in hidden, onOpen = { onOpen(feed) }
    )
}

/** Left out while they're empty, these still have to be read to know. */
@Composable
internal fun HiddenPlaylists(feeds: List<LocalFeed>, stateOf: (LocalFeed) -> MainViewModel.HubListState?, onLoad: (LocalFeed) -> Unit) {
    feeds.filter { it.hideWhenEmpty }.forEach { feed -> androidx.compose.runtime.key(feed.id) { BuiltFeedLoading(feed, stateOf(feed)) { onLoad(feed) } } }
}

/** A feed of only e621 posts, for someone they can't be shown to: opening it
 *  says why (see MainViewModel.missesE621). */
internal fun e621Cards(): List<StackCard> = List(STACKED) { i ->
    StackCard("e621:$i") {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("e621", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** The first of [posts] as a stack's cards. */
internal fun postCards(posts: List<MediaItem>, liquidGlass: Boolean): List<StackCard> =
    posts.asSequence().distinctBy { it.postUri.ifBlank { it.id } }.take(STACKED).map { post ->
        StackCard(post.id) {
            CompositionLocalProvider(LocalPostSelectable provides false, LocalPostDividers provides false, LocalFlightTiles provides false) {
                PostResultTile(
                    item = post, filter = PostKindFilter.ALL, gridMode = 2, tint = rememberAuthorProfileTint(post.author.did, post.author.avatarUrl),
                    liquidGlass = liquidGlass, roundedGridTiles = false, onSeedSubImageIndex = { _, _ -> }, onClick = {}
                )
            }
        }
    }.toList()

/** One stack: its newest cards, those behind the front one leaning to the
 *  right, and its name underneath. */
@Composable
internal fun StackButton(
    stack: ProfileStack, tint: Color, modifier: Modifier, held: () -> Boolean = { false },
    /** Whether it's been scrolled near enough to be read. */
    near: () -> Boolean = { true },
    /** Opening a stack flies its cards to the page. Filing a post into one stays here. */
    fly: Boolean = true,
    /** Save overlay: a big check over the stack while this folder is picked. */
    picked: Boolean = false
) {
    val close = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (!close.value) androidx.compose.runtime.LaunchedEffect(Unit) { androidx.compose.runtime.snapshotFlow(near).collect { if (it) close.value = true } }
    else stack.load()
    val tap = rememberHapticTap()
    val empty = stack.cards.isEmpty()
    // (Your profile being edited: only one you made does something then.)
    val edited = LocalPageEdited.current
    val edit = stack.onEdit?.takeIf { edited }
    val off = edited && edit == null
    val shown by androidx.compose.animation.core.animateFloatAsState(if (stack.loading && !stack.named && !edited) 0f else 1f, com.mediaviewer.ui.theme.motion(), label = "stackShown")
    // (Let go of after being held: that wasn't a tap.)
    fun tapped() { if (held()) return; tap(); if (edit != null) edit() else if (stack.notice) stack.onOpen() else if (empty && !(stack.opensEmpty && !stack.failed)) stack.onRetry() else if (fly) StackFlight.open(stack.key, stack.cards.map { it.id }, tint, stack.onOpen) else stack.onOpen() }
    // (Not clipped: the last card's corner may reach into the gap beside it.)
    Column(
        modifier.graphicsLayer { alpha = shown }.clickable(interactionSource = null, indication = null, enabled = stack.onNamed == null && !off && (edit != null || !stack.loading && (!empty || stack.failed || stack.opensEmpty))) { tapped() }
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val front = Modifier.align(Alignment.BottomStart).fillMaxWidth(stack.shape.width).fillMaxHeight(stack.shape.height)
            when {
                // (Nothing in its place while it loads: it's there once it is.)
                stack.loading -> {}
                // (With nothing in it, it's still a stack, every card of it.)
                empty -> for (depth in STACKED - 1 downTo 0) Box(
                    front.graphicsLayer {
                        rotationZ = stack.shape.lean * depth
                        translationX = size.width * stack.shape.right * depth
                        translationY = -size.height * stack.shape.up * depth
                    }.clip(RoundedCornerShape(12.dp)).v3Surface(tint).border(1.5.dp, v3Fill(tint), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (depth == 0) Text(
                        if (stack.failed) "Try Again" else "Nothing here yet",
                        color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp)
                    )
                }
                // (The front one first: its picture is asked for before theirs.)
                else -> for (depth in stack.cards.indices) {
                    // (Known by its post: one that only moves back keeps its picture.)
                    androidx.compose.runtime.key(stack.cards[depth].id) { StackedCard(stack, depth, tint, front) }
                }
            }
            if (edit != null) Box(front.zIndex(1f), contentAlignment = Alignment.Center) {
                Box(Modifier.size(48.dp).v3Panel(tint, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Edit, contentDescription = tr("Edit"), tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
            // (Over the cards: a tap anywhere on them is a tap on the button. With
            // none it isn't there at all: turned off, it would still take the
            // tap, and an empty stack couldn't be edited, opened or tried again.)
            if (!empty && !off && stack.onNamed == null) Box(Modifier.fillMaxSize().zIndex(1f).clickable(interactionSource = null, indication = null) { tapped() })
            if (edited) Box(front.zIndex(2f)) {
                stack.onHide?.let { hide ->
                    StackMark(if (stack.hidden) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (stack.hidden) "Show" else "Hide", stack.hidden, tint, Modifier.align(Alignment.TopStart), hide)
                }
                stack.onRemove?.let { remove -> StackMark(Icons.Default.Close, "Delete", false, tint, Modifier.align(Alignment.TopEnd), remove) }
            }
            // (Over the cards, under the tap: the privacy mark stays by the name.)
            if (picked) Box(Modifier.fillMaxSize().zIndex(2f), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)))
                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
        ) {
            if (stack.onNamed != null) NameHere(
                stack.name, androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold), Modifier.weight(1f), onDone = stack.onNamed
            ) else Text(
                stack.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false)
            )
            stack.mark?.let { Icon(it, contentDescription = null, tint = Color.White, modifier = Modifier.padding(start = 6.dp).size(14.dp)) }
        }
    }
}

/** A button in the corner of a stack that's being edited; lit when it's on. */
@Composable
private fun StackMark(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Box(
        modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Color.White else v3Fill(tint)).clickable { tap(); onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = tr(label), tint = if (on) v3Fill(tint) else Color.White, modifier = Modifier.size(22.dp)) }
}

/** The inside of a stacked card's outline. */
internal val STACK_CARD_INSIDE: androidx.compose.ui.graphics.Shape get() = com.mediaviewer.ui.theme.insideOutline(1.5.dp)

@Composable
internal fun StackedCard(stack: ProfileStack, depth: Int, tint: Color, modifier: Modifier, line: Color = v3Fill(tint)) {
    val lie = stack.shape
    val card = stack.cards[depth]
    val shape = if (card.icon != null) iconShape(card.icon) else RoundedCornerShape(12.dp)
    // (Inside its outline: as much less round as the outline is thick, or
    // the corners of what's in it stand off the outline's.)
    val inside = if (card.icon != null) shape else STACK_CARD_INSIDE
    val round = card.icon != null && shape == com.mediaviewer.ui.theme.AvatarShape
    val corner = with(LocalDensity.current) { 10.5.dp.toPx() }
    Box(
        modifier
            .zIndex(-depth.toFloat())
            .graphicsLayer {
                rotationZ = lie.lean * depth
                translationX = size.width * lie.right * depth
                translationY = -size.height * lie.up * depth
            }
            // (On its way back here: not even its outline is, yet.)
            .drawWithContent { if (StackFlight.lands(stack.key, card.id)) clipRect(0f, 0f, 0f, 0f) { this@drawWithContent.drawContent() } else drawContent() }
            .clip(shape).v3Surface(tint)
            .border(1.5.dp, line, shape).padding(1.5.dp).clip(inside)
            .flightCard(stack.key, card.id, corner, lie.lean * depth, round),
        content = card.content
    )
}
