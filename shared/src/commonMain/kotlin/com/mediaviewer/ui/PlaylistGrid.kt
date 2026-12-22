package com.mediaviewer.ui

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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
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

/** One stack on a profile: a playlist, or one of the profile's own kinds of
 *  things (posts, likes, reviews…). [cards] are its newest, front one first. */
internal class ProfileStack(
    val key: String, val name: String, val shape: StackShape,
    val cards: List<@Composable BoxScope.() -> Unit>,
    val loading: Boolean, val failed: Boolean,
    /** Loads what it shows, for as long as it's on the page. */
    val load: @Composable () -> Unit = {},
    val onRetry: () -> Unit = {}, val onOpen: () -> Unit
)

/** v3's profile: its stacks, [columns] to a line. */
internal fun LazyListScope.stackGrid(stacks: List<ProfileStack>, columns: Int, tint: Color) {
    val lines = stacks.chunked(columns)
    lines.forEachIndexed { i, line ->
        item(key = "stacks:" + line.joinToString(",") { it.key }) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = PROFILE_EDGE).padding(top = if (i == 0) 0.dp else 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                line.forEach { stack ->
                    androidx.compose.runtime.key(stack.key) { StackButton(stack, tint, Modifier.weight(1f)) }
                }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A profile's playlists as stacks of their newest posts. */
internal fun playlistStacks(
    feeds: List<LocalFeed>, liquidGlass: Boolean,
    stateOf: (LocalFeed) -> MainViewModel.HubListState?,
    onLoad: (LocalFeed) -> Unit, onOpen: (LocalFeed) -> Unit
): List<ProfileStack> = feeds.filterNot { builtFeedHidden(it, stateOf(it)) }.map { feed ->
    val state = stateOf(feed)
    val posts = state?.posts.orEmpty()
    ProfileStack(
        key = feed.id, name = feed.name.ifBlank { "Feed" }, shape = StackShape.SQUARE,
        cards = postCards(posts.sortedByDescending { (it.repostedAt ?: it.createdAt).orEmpty() }, liquidGlass),
        loading = state == null || (state.loading && posts.isEmpty()), failed = state?.failed == true,
        // (One left out while it's empty is read by [HiddenPlaylists].)
        load = { if (!feed.hideWhenEmpty) BuiltFeedLoading(feed, state) { onLoad(feed) } },
        onRetry = { onLoad(feed) }, onOpen = { onOpen(feed) }
    )
}

/** Left out while they're empty, these still have to be read to know. */
@Composable
internal fun HiddenPlaylists(feeds: List<LocalFeed>, stateOf: (LocalFeed) -> MainViewModel.HubListState?, onLoad: (LocalFeed) -> Unit) {
    feeds.filter { it.hideWhenEmpty }.forEach { feed -> androidx.compose.runtime.key(feed.id) { BuiltFeedLoading(feed, stateOf(feed)) { onLoad(feed) } } }
}

/** The first of [posts] as a stack's cards. */
internal fun postCards(posts: List<MediaItem>, liquidGlass: Boolean): List<@Composable BoxScope.() -> Unit> =
    posts.asSequence().distinctBy { it.postUri.ifBlank { it.id } }.take(STACKED).map { post ->
        val card: @Composable BoxScope.() -> Unit = {
            CompositionLocalProvider(LocalPostSelectable provides false, LocalPostDividers provides false) {
                PostResultTile(
                    item = post, filter = PostKindFilter.ALL, gridMode = 2, tint = rememberAuthorProfileTint(post.author.did, post.author.avatarUrl),
                    liquidGlass = liquidGlass, roundedGridTiles = false, onSeedSubImageIndex = { _, _ -> }, onClick = {}
                )
            }
        }
        card
    }.toList()

/** One stack: its newest cards, those behind the front one leaning to the
 *  right, and its name underneath. */
@Composable
private fun StackButton(stack: ProfileStack, tint: Color, modifier: Modifier) {
    stack.load()
    val tap = rememberHapticTap()
    val empty = stack.cards.isEmpty()
    // (Not clipped: the last card's corner may reach into the gap beside it.)
    Column(
        modifier.clickable(interactionSource = null, indication = null, enabled = !stack.loading && (!empty || stack.failed)) { tap(); if (empty) stack.onRetry() else stack.onOpen() }
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val front = Modifier.align(Alignment.BottomStart).fillMaxWidth(stack.shape.width).fillMaxHeight(stack.shape.height)
            when {
                stack.loading -> ShimmerBox(RoundedCornerShape(12.dp), front)
                empty -> Box(front.v3Panel(tint.copy(alpha = 0f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Text(
                        if (stack.failed) "Try Again" else "Nothing here yet",
                        color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp)
                    )
                }
                else -> for (depth in stack.cards.indices.reversed()) StackedCard(stack.shape, depth, tint, front, stack.cards[depth])
            }
            // (Over the cards: a tap anywhere on them is a tap on the button.)
            Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, enabled = !empty) { tap(); stack.onOpen() })
        }
        Text(
            stack.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)
        )
    }
}

@Composable
private fun StackedCard(lie: StackShape, depth: Int, tint: Color, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .graphicsLayer {
                rotationZ = lie.lean * depth
                translationX = size.width * lie.right * depth
                translationY = -size.height * lie.up * depth
            }
            .clip(shape).background(Color.Black)
            .border(1.5.dp, v3Fill(tint), shape).padding(1.5.dp).clip(shape),
        content = content
    )
}
