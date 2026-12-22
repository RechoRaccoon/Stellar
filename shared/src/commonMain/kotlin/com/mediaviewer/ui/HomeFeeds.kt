package com.mediaviewer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mediaviewer.model.BskyFeedInfo

/** (Kept while a feed is open, so coming back is to the same spot.) */
private val homeScroll = LazyListState()

/** v3's homescreen: your feeds, each a stack of its first posts, and Search. */
@Composable
internal fun HomeFeeds(saved: List<BskyFeedInfo>, liquidGlass: Boolean, tint: Color, wide: Boolean, onOpenSearch: () -> Unit) {
    LaunchedEffect(Unit) { LocalOverlays.ensureFeeds?.invoke() }
    val flow = LocalOverlays.feedStacks
    val stacks = if (flow != null) { val s by flow.collectAsState(); s } else emptyMap()
    // Feeds built on this device follow the saved ones, as in Explore Mode.
    val feeds = (saved.map { it.uri to it.displayName } + com.mediaviewer.util.LocalData.localFeeds.map { it.uri to it.name.ifBlank { "My Feed" } })
        .distinctBy { it.first }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = homeScroll, modifier = Modifier.fillMaxSize(),
            // (The first row starts under Search.)
            contentPadding = PaddingValues(top = BACK_BUBBLE_SIZE + 8.dp, bottom = 14.dp)
        ) {
            stackGrid(
                feeds.map { (uri, name) ->
                    val state = stacks[uri]
                    val posts = state?.posts.orEmpty()
                    ProfileStack(
                        key = "feed:$uri", name = name, shape = StackShape.SQUARE,
                        // (In the feed's own order: that's what it opens to.)
                        cards = postCards(posts, liquidGlass),
                        loading = state == null || (state.loading && posts.isEmpty()), failed = state?.failed == true,
                        // (Asked again each time it comes into view; it's only
                        // read when what's there is old.)
                        load = { LaunchedEffect(uri) { LocalOverlays.loadFeedStack?.invoke(uri, false) } },
                        onRetry = { LocalOverlays.loadFeedStack?.invoke(uri, true) },
                        onOpen = { LocalOverlays.openFeedStack?.invoke(uri) }
                    )
                },
                columns = if (wide) 4 else 2, tint = tint
            )
        }
        Box(Modifier.align(Alignment.TopEnd).padding(end = 12.dp)) {
            ProfileBackBubble(liquidGlass = true, tint = tint, backdrop = null, image = Icons.Default.Search, label = "Search", onClick = onOpenSearch)
        }
    }
}
