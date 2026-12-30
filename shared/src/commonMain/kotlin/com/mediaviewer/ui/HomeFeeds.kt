package com.mediaviewer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.model.BskyFeedInfo
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.LocalData
import com.mediaviewer.util.rememberHapticTap

/** (Kept while a feed is open, so coming back is to the same spot.) */
private val homeScroll = LazyGridState()

/** v3's homescreen: Search, and your feeds, each a stack of its first posts.
 *  They're dragged into any order, or onto the trash. */
@Composable
internal fun HomeFeeds(
    saved: List<BskyFeedInfo>, liquidGlass: Boolean, tint: Color, wide: Boolean,
    onOpenSearch: () -> Unit, onRemoveFeed: (String) -> Unit
) {
    LaunchedEffect(Unit) { LocalOverlays.ensureFeeds?.invoke() }
    val flow = LocalOverlays.feedStacks
    val stacks = if (flow != null) { val s by flow.collectAsState(); s } else emptyMap()
    val names = (saved.map { it.uri to it.displayName } + LocalData.localFeeds.map { it.uri to it.name }).distinctBy { it.first }.toMap()
    // The order they're in: as last dragged, new ones after those (feeds
    // built on this device follow the saved ones, as in Explore Mode).
    // While one is held, the order it's being dragged into.
    var dragged by remember { mutableStateOf<List<String>?>(null) }
    val order = (dragged ?: LocalData.homeFeedOrder).filter { it in names }.let { known -> known + (names.keys - known.toSet()) }
    val sort = rememberDragSort(homeScroll).also { it.overlaid = true }
    fun keyOf(uri: String) = "feed:$uri"
    fun uriOf(key: Any) = (key as String).removePrefix("feed:")
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (wide) 4 else 2), state = homeScroll,
            modifier = Modifier.fillMaxSize().dragSort(
                sort, canMove = { it is String && it.startsWith("feed:") },
                onMove = { from, to ->
                    val at = order.indexOf(uriOf(to))
                    if (at >= 0) dragged = order.toMutableList().apply { remove(uriOf(from)); add(at, uriOf(from)) }
                },
                onDone = { dragged?.let(LocalData::saveHomeFeedOrder); dragged = null },
                onTrash = { key ->
                    val uri = uriOf(key)
                    dragged?.let(LocalData::saveHomeFeedOrder); dragged = null
                    val built = LocalData.localFeed(uri)
                    if (built == null) onRemoveFeed(uri)
                    // (One you built is gone for good, so that's asked first.)
                    else LocalOverlays.confirm = ConfirmRequest(deleteFeedTitle(names[uri].orEmpty()), "", "Delete", tint) { LocalData.deleteLocalFeed(built.id) }
                }
            ),
            contentPadding = PaddingValues(start = PROFILE_EDGE, end = PROFILE_EDGE, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "search", span = { GridItemSpan(maxLineSpan) }) { 
                var top by remember { mutableStateOf<Float?>(null) }
                SearchBar(tint, Modifier.reachEdges(PROFILE_EDGE).onGloballyPositioned { top = it.positionInRoot().y }) { SearchBarV3.from = top; onOpenSearch() }
            }
            items(order, key = ::keyOf) { uri -> FeedStackButton(uri, stacks[uri], names[uri].orEmpty(), liquidGlass, tint, sort) }
            item(key = "add") {
                AddStack(tint, Modifier.animateItem(placementSpec = motion())) {
                    LocalOverlays.feedBuilder = com.mediaviewer.util.LocalFeed()
                }
            }
        }
        StackTrash(sort, tint)
        DragOverlay(sort, Modifier.fillMaxSize())
    }
}

/** While one of [sort]'s things is held: the trash, right above the dock's
 *  Create, as wide as it. */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.StackTrash(sort: DragSort, tint: Color) = AnimatedVisibility(
    sort.held != null || (sort.landing != null && sort.overTrash),
    Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.2f),
    enter = slideInVertically(motion()) { it } + fadeIn(motion()), exit = slideOutVertically(motion()) { it } + fadeOut(motion())
) {
    val gulp by animateFloatAsState(if (sort.overTrash) 1.35f else 1f, Motion.bounce(), label = "trashGulp")
    val fill by animateColorAsState(if (sort.overTrash) v3Fill(tint) else v3Bar(tint), motion(), label = "trash")
    Box(
        Modifier.fillMaxWidth().height(Dock.HEIGHT).onGloballyPositioned { sort.trash = it.boundsInRoot() }
            .background(fill).border(1.dp, v3Fill(tint)),
        contentAlignment = Alignment.Center
    ) { Icon(Icons.Default.Delete, contentDescription = tr("Remove"), tint = Color.White, modifier = Modifier.size(26.dp).graphicsLayer {
        // (It swells as it swallows something.)
        scaleX = gulp; scaleY = gulp
    }) }
}

/** One feed's stack. (On its own, so that one of them being read isn't every
 *  one of them, cards and all, put together again.) */
@Composable
private fun LazyGridItemScope.FeedStackButton(uri: String, state: com.mediaviewer.viewmodel.MainViewModel.FeedStack?, name: String, liquidGlass: Boolean, tint: Color, sort: DragSort) {
    val people = LocalData.localFeed(uri)?.takeIf { it.isProfiles }
    if (people != null) {
        val cards = peopleCards(people)
        StackButton(
            ProfileStack(
                key = "feed:$uri", name = name, shape = StackShape.SQUARE, cards = cards,
                loading = cards.isEmpty() && com.mediaviewer.util.People.loading(people.people), failed = com.mediaviewer.util.People.failed(people.people), named = true,
                load = { LoadPeople(people) }, onRetry = { LocalOverlays.readPeopleAgain?.invoke(people) },
                onOpen = { LocalOverlays.openFeedStack?.invoke(uri) }
            ),
            tint, Modifier.dragSorted(sort, "feed:$uri", Modifier.animateItem(placementSpec = motion())), held = { sort.held != null }
        )
        return
    }
    val posts = state?.posts.orEmpty()
    val needsE621 = posts.isEmpty() && LocalOverlays.missesE621?.invoke(LocalData.localFeed(uri)) == true
    StackButton(
        ProfileStack(
            key = "feed:$uri", name = name, shape = StackShape.SQUARE,
            // (In the feed's own order: that's what it opens to.)
            cards = if (needsE621) e621Cards() else remember(posts, liquidGlass) { postCards(posts, liquidGlass) },
            loading = !needsE621 && (state == null || (state.loading && posts.isEmpty())), failed = state?.failed == true, named = true, notice = needsE621,
            // (Asked again each time it comes into view; it's only
            // read when what's there is old.)
            load = { LaunchedEffect(uri) { LocalOverlays.loadFeedStack?.invoke(uri, false) } },
            onRetry = { LocalOverlays.loadFeedStack?.invoke(uri, true) },
            onOpen = { LocalOverlays.openFeedStack?.invoke(uri) }
        ),
        tint, Modifier.dragSorted(sort, "feed:$uri", Modifier.animateItem(placementSpec = motion())), held = { sort.held != null }
    )
}

/** Search, as a bar of the page: black from the very top of the screen,
 *  behind the camera, to a line in the color. */
@Composable
private fun SearchBar(tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Row(
        modifier.fillMaxWidth().background(v3Bar(tint)).clickable { tap(); onClick() }
            .drawBehind { val line = 1.dp.toPx(); drawRect(v3Fill(tint), Offset(0f, size.height - line), Size(size.width, line)) }
            .padding(top = rememberTopCutoutClearance()).height(44.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text("Search", color = Color.White, fontSize = 15.sp, maxLines = 1)
    }
}

/** Out over the [edge] a list keeps at its sides, to the screen's own. */
private fun Modifier.reachEdges(edge: Dp): Modifier = layout { measurable, constraints ->
    val by = edge.roundToPx()
    val bar = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * by, maxWidth = constraints.maxWidth + 2 * by))
    layout(constraints.maxWidth, bar.height) { bar.place(-by, 0) }
}
