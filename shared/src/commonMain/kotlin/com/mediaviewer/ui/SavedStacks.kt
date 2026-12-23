package com.mediaviewer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.LocalData

/** What the stacks here are called among the homescreen's: this alone is the
 *  bookmarks, with a folder's id after it that folder. */
internal const val SAVED_STACK = "saved:"

/** (Kept while one is open, so coming back is to the same spot.) */
private val savedScroll = LazyGridState()

/** v3's Saved Posts: Bluesky's own bookmarks and each folder, as stacks. */
@Composable
internal fun SavedStacksPage(liquidGlass: Boolean, tint: Color, onBack: () -> Unit) {
    val flow = LocalOverlays.feedStacks
    val stacks = if (flow != null) { val s by flow.collectAsState(); s } else emptyMap()
    val wide = rememberLandscapeWidthDp() > 0
    val folders = LocalData.bookmarkFolders
    val pull = rememberPullRefresh(on = true, refreshing = LocalOverlays.shownRefreshing) { LocalOverlays.refreshShown?.invoke() }
    Box(Modifier.fillMaxSize()) {
        SpaceSky(tint, Modifier.matchParentSize())
        PullRefreshMark(pull, Modifier.align(Alignment.TopCenter))
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (wide) 4 else 2), state = savedScroll,
            modifier = Modifier.fillMaxSize().pullRefresh(pull).pulledDown(pull),
            contentPadding = PaddingValues(start = PROFILE_EDGE, end = PROFILE_EDGE, top = rememberTopCutoutClearance(), bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().height(BACK_BUBBLE_SIZE), contentAlignment = Alignment.Center) {
                    Text("Saved Posts", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            items(listOf(null) + folders, key = { SAVED_STACK + it?.id.orEmpty() }) { folder ->
                val uri = SAVED_STACK + folder?.id.orEmpty()
                val state = stacks[uri]
                val posts = state?.posts.orEmpty()
                StackButton(
                    ProfileStack(
                        key = uri, name = folder?.name ?: "Bookmarks", shape = StackShape.SQUARE,
                        cards = postCards(posts, liquidGlass),
                        loading = state == null || (state.loading && posts.isEmpty()), failed = state?.failed == true && posts.isEmpty(),
                        named = true, opensEmpty = true,
                        mark = folder?.let { if (it.public) Icons.Default.Public else Icons.Default.Lock },
                        // (Read again whenever the page is opened: posts are
                        // saved and filed all over the app.)
                        load = { LaunchedEffect(uri, folder?.posts) { LocalOverlays.loadFeedStack?.invoke(uri, true) } },
                        onRetry = { LocalOverlays.loadFeedStack?.invoke(uri, true) },
                        onOpen = { LocalOverlays.openSavedStack?.invoke(folder?.id) }
                    ),
                    tint, Modifier.animateItem(placementSpec = motion())
                )
            }
        }
        Box(Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = rememberTopCutoutClearance())) {
            ProfileBackBubble(liquidGlass, tint, backdrop = null, onClick = onBack)
        }
    }
}
