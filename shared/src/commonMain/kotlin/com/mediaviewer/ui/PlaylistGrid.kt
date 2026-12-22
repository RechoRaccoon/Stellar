package com.mediaviewer.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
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
    WIDE(0.94f, 0.527f, 3.5f, 0.0165f, 0.3235f)
}

/** One card of a stack: what [id] names on the page the stack opens is where
 *  it goes then (see [StackFlight]). */
internal class StackCard(val id: String, val content: @Composable BoxScope.() -> Unit)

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
    /** Its cards aren't posts: opening it only says something. */
    val notice: Boolean = false,
    val onOpen: () -> Unit
)

/** v3's profile: its stacks, [columns] to a line. */
internal fun LazyListScope.stackGrid(
    stacks: List<ProfileStack>, columns: Int, tint: Color,
    /** A + after the last one, which makes another. */
    onAdd: (() -> Unit)? = null
) {
    // (It's in the room the last line has left, or on a line of its own.)
    val lines = stacks.chunked(columns).let { if (onAdd == null) it else if (it.isNotEmpty() && it.last().size < columns) it.dropLast(1) + listOf(it.last() + ADD) else it + listOf(listOf(ADD)) }
    lines.forEachIndexed { i, line ->
        item(key = "stacks:" + line.joinToString(",") { it.key }) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = PROFILE_EDGE).padding(top = if (i == 0) 0.dp else 14.dp, bottom = if (onAdd != null && i == lines.lastIndex) 14.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                line.forEach { stack ->
                    androidx.compose.runtime.key(stack.key) {
                        if (stack === ADD) AddStack(tint, alone = line.size == 1, Modifier.weight(1f)) { onAdd?.invoke() } else StackButton(stack, tint, Modifier.weight(1f))
                    }
                }
                if (line.singleOrNull() !== ADD) repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private val ADD = ProfileStack("add", "", StackShape.SQUARE, emptyList(), loading = false, failed = false) {}

/** Makes a new feed: as big as the dock's own buttons are tall, in the middle
 *  of the place the next stack will have ([alone]: of the line). */
@Composable
internal fun AddStack(tint: Color, alone: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(12.dp)
    Box(modifier.then(if (alone) Modifier.fillMaxWidth() else Modifier.aspectRatio(1f)), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(Dock.HEIGHT).clip(shape).background(v3Fill(tint)).clickable { tap(); onClick() },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Default.Add, contentDescription = tr("Create Feed"), tint = Color.White, modifier = Modifier.size(28.dp)) }
    }
}

/** A profile's playlists as stacks of their newest posts. */
internal fun playlistStacks(
    feeds: List<LocalFeed>, liquidGlass: Boolean,
    stateOf: (LocalFeed) -> MainViewModel.HubListState?,
    onLoad: (LocalFeed) -> Unit, onEdit: ((LocalFeed) -> Unit)? = null, onOpen: (LocalFeed) -> Unit
): List<ProfileStack> = feeds.filterNot { builtFeedHidden(it, stateOf(it)) && LocalOverlays.missesE621?.invoke(it) != true }.map { feed ->
    val state = stateOf(feed)
    val posts = state?.posts.orEmpty()
    val needsE621 = posts.isEmpty() && LocalOverlays.missesE621?.invoke(feed) == true
    ProfileStack(
        key = feed.id, name = feed.name.ifBlank { "Feed" }, shape = StackShape.SQUARE,
        cards = if (needsE621) e621Cards() else postCards(posts.sortedByDescending { (it.repostedAt ?: it.createdAt).orEmpty() }, liquidGlass),
        loading = !needsE621 && (state == null || (state.loading && posts.isEmpty())), failed = state?.failed == true, notice = needsE621,
        // (One left out while it's empty is read by [HiddenPlaylists].)
        load = { if (!feed.hideWhenEmpty) BuiltFeedLoading(feed, state) { onLoad(feed) } },
        onRetry = { onLoad(feed) }, onEdit = onEdit?.let { edit -> { edit(feed) } }, onOpen = { onOpen(feed) }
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
internal fun StackButton(stack: ProfileStack, tint: Color, modifier: Modifier, held: () -> Boolean = { false }) {
    stack.load()
    val tap = rememberHapticTap()
    val empty = stack.cards.isEmpty()
    // (Your profile being edited: they aren't part of that.)
    val edited = LocalPageEdited.current
    val edit = stack.onEdit?.takeIf { edited }
    val off = edited && edit == null
    val shown by androidx.compose.animation.core.animateFloatAsState(if (stack.loading && !stack.named) 0f else if (off) 0.3f else 1f, com.mediaviewer.ui.theme.motion(), label = "stackShown")
    // (Let go of after being held: that wasn't a tap.)
    fun tapped() { if (held()) return; tap(); if (edit != null) edit() else if (stack.notice) stack.onOpen() else if (empty) stack.onRetry() else StackFlight.open(stack.key, stack.cards.map { it.id }, tint, stack.onOpen) }
    // (Not clipped: the last card's corner may reach into the gap beside it.)
    Column(
        modifier.graphicsLayer { alpha = shown }.clickable(interactionSource = null, indication = null, enabled = !off && (edit != null || !stack.loading && (!empty || stack.failed))) { tapped() }
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val front = Modifier.align(Alignment.BottomStart).fillMaxWidth(stack.shape.width).fillMaxHeight(stack.shape.height)
            when {
                // (Nothing in its place while it loads: it's there once it is.)
                stack.loading -> {}
                empty -> Box(front.v3Panel(tint.copy(alpha = 0f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Text(
                        if (stack.failed) "Try Again" else "Nothing here yet",
                        color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp)
                    )
                }
                else -> for (depth in stack.cards.indices.reversed()) {
                    // (Known by its post: one that only moves back keeps its picture.)
                    androidx.compose.runtime.key(stack.cards[depth].id) { StackedCard(stack, depth, tint, front) }
                }
            }
            if (edit != null) Box(front, contentAlignment = Alignment.Center) {
                Box(Modifier.size(48.dp).v3Panel(tint, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Edit, contentDescription = tr("Edit"), tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
            // (Over the cards: a tap anywhere on them is a tap on the button.)
            Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, enabled = !empty && !off) { tapped() })
        }
        Text(
            stack.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)
        )
    }
}

/** Just the cards, of posts not in any feed yet; an empty outline without. */
@Composable
internal fun StackPicture(cards: List<StackCard>, tint: Color, modifier: Modifier) {
    val stack = ProfileStack("picture", "", StackShape.SQUARE, cards, loading = false, failed = false) {}
    Box(modifier) {
        val front = Modifier.align(Alignment.BottomStart).fillMaxWidth(stack.shape.width).fillMaxHeight(stack.shape.height)
        if (cards.isEmpty()) for (depth in STACKED - 1 downTo 0) Box(
            front.graphicsLayer {
                rotationZ = stack.shape.lean * depth
                translationX = size.width * stack.shape.right * depth
                translationY = -size.height * stack.shape.up * depth
            }.clip(RoundedCornerShape(12.dp)).background(Color.Black).border(1.5.dp, v3Fill(tint), RoundedCornerShape(12.dp))
        ) else for (depth in cards.indices.reversed()) StackedCard(stack, depth, tint, front)
    }
}

@Composable
private fun StackedCard(stack: ProfileStack, depth: Int, tint: Color, modifier: Modifier) {
    val lie = stack.shape
    val card = stack.cards[depth]
    val shape = RoundedCornerShape(12.dp)
    val corner = with(LocalDensity.current) { 10.5.dp.toPx() }
    Box(
        modifier
            .graphicsLayer {
                rotationZ = lie.lean * depth
                translationX = size.width * lie.right * depth
                translationY = -size.height * lie.up * depth
            }
            // (On its way back here: not even its outline is, yet.)
            .drawWithContent { if (StackFlight.lands(stack.key, card.id)) clipRect(0f, 0f, 0f, 0f) { this@drawWithContent.drawContent() } else drawContent() }
            .clip(shape).background(Color.Black)
            .border(1.5.dp, v3Fill(tint), shape).padding(1.5.dp).clip(shape)
            .flightCard(stack.key, card.id, corner, lie.lean * depth),
        content = card.content
    )
}
