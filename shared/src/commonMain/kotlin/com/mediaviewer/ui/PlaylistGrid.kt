package com.mediaviewer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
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

/** How much of a playlist button the front post takes up: the rest is the
 *  room the ones behind it lean into, up and to the right. */
private const val FRONT = 0.86f
/** How far each post leans more than the one in front of it. */
private const val LEAN = 5f
private const val STACKED = 3

/** v3's Home tab: a profile's feeds as playlist buttons, [columns] to a line. */
internal fun LazyListScope.playlistGrid(
    feeds: List<LocalFeed>, columns: Int, align: Int, tint: Color, liquidGlass: Boolean,
    stateOf: (LocalFeed) -> MainViewModel.HubListState?,
    onLoad: (LocalFeed) -> Unit, onOpen: (LocalFeed) -> Unit
) {
    // (Left out while they're empty, these still have to be read to know.)
    item(key = "playlists_hidden") {
        feeds.filter { it.hideWhenEmpty }.forEach { feed -> androidx.compose.runtime.key(feed.id) { BuiltFeedLoading(feed, stateOf(feed)) { onLoad(feed) } } }
    }
    val lines = feeds.filterNot { builtFeedHidden(it, stateOf(it)) }.chunked(columns)
    lines.forEachIndexed { i, line ->
        item(key = "playlists:" + line.joinToString(",") { it.id }) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = PROFILE_EDGE).padding(top = if (i == 0) 0.dp else 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                line.forEach { feed ->
                    androidx.compose.runtime.key(feed.id) {
                        PlaylistButton(feed, stateOf(feed), align, tint, liquidGlass, { onLoad(feed) }, { onOpen(feed) }, Modifier.weight(1f))
                    }
                }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** One playlist: its newest posts as a stack, those behind the front one
 *  leaning to the right, and its name underneath. */
@Composable
private fun PlaylistButton(
    feed: LocalFeed, state: MainViewModel.HubListState?, align: Int, tint: Color, liquidGlass: Boolean,
    onLoad: () -> Unit, onOpen: () -> Unit, modifier: Modifier
) {
    if (!feed.hideWhenEmpty) BuiltFeedLoading(feed, state, onLoad)
    val tap = rememberHapticTap()
    val posts = state?.posts.orEmpty()
    val newest = remember(posts) { posts.sortedByDescending { (it.repostedAt ?: it.createdAt).orEmpty() }.distinctBy { it.postUri.ifBlank { it.id } }.take(STACKED) }
    val loading = state == null || (state.loading && posts.isEmpty())
    Column(
        modifier.clip(RoundedCornerShape(12.dp))
            .clickable(enabled = !loading && (newest.isNotEmpty() || state?.failed == true)) { tap(); if (newest.isEmpty()) onLoad() else onOpen() }
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            when {
                loading -> ShimmerBox(RoundedCornerShape(12.dp), Modifier.align(Alignment.BottomStart).fillMaxSize(FRONT))
                newest.isEmpty() -> Box(
                    Modifier.align(Alignment.BottomStart).fillMaxSize(FRONT).v3Panel(tint.copy(alpha = 0f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (state?.failed == true) "Try Again" else "Nothing here yet",
                        color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp)
                    )
                }
                else -> for (depth in newest.indices.reversed()) StackedPost(newest[depth], depth, liquidGlass, Modifier.align(Alignment.BottomStart))
            }
            // (Over the posts: a tap anywhere on them is a tap on the button.)
            Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, enabled = newest.isNotEmpty()) { tap(); onOpen() })
        }
        Text(
            feed.name.ifBlank { "Feed" }, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = when (align) { 0 -> TextAlign.Start; 2 -> TextAlign.End; else -> TextAlign.Center },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)
        )
    }
}

@Composable
private fun StackedPost(post: MediaItem, depth: Int, liquidGlass: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.fillMaxSize(FRONT)
            .graphicsLayer {
                // (Turned about its middle, a post's corners poke out on every
                // side: moved up and right by as much, they only show there.)
                rotationZ = LEAN * depth
                translationX = size.width * 0.04f * depth
                translationY = -size.height * 0.04f * depth
            }
            .clip(shape).background(Color.Black)
            // (A black edge keeps two dark pictures apart.)
            .border(1.5.dp, Color.Black, shape).padding(1.5.dp).clip(shape)
    ) {
        CompositionLocalProvider(LocalPostSelectable provides false) {
            PostResultTile(
                item = post, filter = PostKindFilter.ALL, gridMode = 2, tint = rememberAuthorProfileTint(post.author.did, post.author.avatarUrl),
                liquidGlass = liquidGlass, roundedGridTiles = false, onSeedSubImageIndex = { _, _ -> }, onClick = {}
            )
        }
    }
}
