package com.mediaviewer.ui

import com.mediaviewer.ui.theme.background
import com.mediaviewer.ui.theme.AvatarShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import com.mediaviewer.ui.theme.CircularProgressIndicator
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.i18n.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.model.AppMode
import com.mediaviewer.model.PROFILE_FEED_HANDLE_PREFIX
import com.mediaviewer.model.isProfileFeed
import com.mediaviewer.model.isSpecialFeed
import com.mediaviewer.model.BskyFeedInfo
import com.mediaviewer.model.MediaItem
import com.mediaviewer.ui.theme.*
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.MainViewModel
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * The feed's Explore mode (the grid — pinch in on a post, or the Hub's
 * Explore button). Laid out like a profile page:
 * the feeds as a row of profile-style main tabs, the content-type sub-tabs
 * under them, the posts in the profile's own layouts (masonry / square
 * grid / text list / video lists), and the profile's interaction bar with
 * Refresh + Grid layout. Everything wears the signed-in user's own profile
 * color. Pinch out anywhere to go back to the post you were on.
 */
/**
 * Where the grid was, kept across the grid being closed (pinch out / opening
 * a post) and reopened — like a profile remembers its scroll. Saved as "which
 * post sat in the middle of the screen, and how far off-centre", so it lands
 * exactly back in place, whatever the layout.
 */
internal object GridScrollMemory {
    /** The grid's own scroll state, kept alive while the grid is closed.
     *  A staggered grid only knows which column each post sat in while
     *  its state lives; recreating it and jumping to a post re-deals the
     *  columns from that post onward, which is what flipped a post you'd
     *  tapped from one side of the grid to the other on the way back. */
    var state: LazyStaggeredGridState? = null
    var stateScope: String? = null
    var scope: String? = null
    var anchorId: String? = null
    var anchorDelta: Int = 0
    /** Where an open Profile Stack is scrolled to, and which it is. */
    var people: Pair<String, androidx.compose.foundation.lazy.grid.LazyGridState>? = null
    /** The feed post the grid was left for; if the feed has since moved to a
     *  different post, the grid centres that one instead. */
    var feedIndex: Int = -1

    /** A grid opened from its stack starts at the top, wherever it was left. */
    fun forget() { state = null; stateScope = null; scope = null; anchorId = null; people = null }

    /** The grid a dock tab was come back to with: just where it was left,
     *  whatever other grids were opened since. */
    var cameBackTo: String? = null

    /** Holds on to where the grid is now; what it answers puts it back. */
    fun keep(): () -> Unit {
        val s = state; val its = stateScope; val who = people
        return { state = s; stateScope = its; cameBackTo = its; people = who }
    }
}

private const val POST_KEY_PREFIX = "p:"
private const val GRID_HEADER_KEY = "grid_header"
/** Full-line items above the first post (the feed/content-type header). */
private const val GRID_HEADER_ITEMS = 1

/** The post nearest the viewport's middle, and how far its centre is from it. */
/** The post at the top of what's seen (the first one whose top is on the
 *  screen, else the one the top runs through), and how far its top is from
 *  the screen's. Swapping layouts keeps that one there: the middle one isn't
 *  the same post in a grid as in a list, so swapping there and back drifted. */
private fun middleAnchor(state: LazyStaggeredGridState): Pair<String, Int>? {
    val info = state.layoutInfo
    val posts = info.visibleItemsInfo.filter { (it.key as? String)?.startsWith(POST_KEY_PREFIX) == true }
    // (The first in the feed's order that's at least half on the screen: in a
    // grid of columns the highest one isn't always the first, and taking it
    // moved a little further down the feed with every swap.)
    val best = posts.filter { it.offset.y + it.size.height / 2 >= info.viewportStartOffset }.minByOrNull { it.index }
        ?: posts.minByOrNull { it.index } ?: return null
    // (Above the top too, when it's partly scrolled off: cut to nothing, it came
    // back lower by that much each swap.)
    return (best.key as String).removePrefix(POST_KEY_PREFIX) to (best.offset.y - info.viewportStartOffset)
}

/** The post across the middle of what's seen, and how far down it the middle
 *  runs (0 its top, 1 its bottom). Swapping layouts puts the same point of
 *  the same post back on the middle: so a post of another height in the other
 *  layout, swapped there and back, comes back exactly where it was. */
private fun middlePost(state: LazyStaggeredGridState): Pair<String, Float>? {
    val info = state.layoutInfo
    val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
    val posts = info.visibleItemsInfo.filter { (it.key as? String)?.startsWith(POST_KEY_PREFIX) == true }
    // (In a grid of columns two can cross it: the first in the feed's order.)
    val best = posts.filter { mid in it.offset.y until it.offset.y + it.size.height }.minByOrNull { it.index }
        ?: posts.minByOrNull { kotlin.math.abs(it.offset.y + it.size.height / 2 - mid) } ?: return null
    val f = ((mid - best.offset.y).toFloat() / best.size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
    return (best.key as String).removePrefix(POST_KEY_PREFIX) to f
}

/** Scrolls so point [fraction] of post [index] is on the middle of what's
 *  seen (gone through from the top, as [centreOn] is). */
private suspend fun middleOn(state: LazyStaggeredGridState, index: Int, fraction: Float) {
    state.scrollToItem(0)
    state.scroll {
        var guard = 0
        while (guard++ < 2000) {
            val info = state.layoutInfo
            val it = info.visibleItemsInfo.firstOrNull { v -> v.index == index }
            if (it != null) {
                val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                scrollBy(it.offset.y + fraction * it.size.height - mid)
                break
            }
            if (info.visibleItemsInfo.none { v -> v.index < index } || scrollBy(info.viewportSize.height.toFloat().coerceAtLeast(500f)) == 0f) {
                state.scrollToItem(index); break
            }
        }
    }
}

/** Scrolls so post [index]'s top sits [delta] px under the screen's top. */
private suspend fun centreOn(state: LazyStaggeredGridState, index: Int, delta: Int) {
    // Gone through from the top, all in one frame, rather than jumped to: a
    // grid of columns jumped to a post puts it in the first column and the
    // ones around it by guess, so posts changed sides with each swap. Gone
    // through, each is where the grid puts it from the start.
    state.scrollToItem(0)
    state.scroll {
        var guard = 0
        while (guard++ < 2000) {
            val info = state.layoutInfo
            val it = info.visibleItemsInfo.firstOrNull { v -> v.index == index }
            if (it != null) { scrollBy((it.offset.y - info.viewportStartOffset - delta).toFloat()); break }
            if (info.visibleItemsInfo.none { v -> v.index < index } || scrollBy(info.viewportSize.height.toFloat().coerceAtLeast(500f)) == 0f) {
                // (Past the end or not there: as before.)
                state.scrollToItem(index); break
            }
        }
    }
}

/**
 * The feed's Explore mode (the grid — pinch in on a post, or the Hub's
 * Explore button). Laid out like a profile page:
 * the feeds as a row of profile-style main tabs, the content-type sub-tabs
 * under them, the posts in the profile's own layouts (masonry / square
 * grid / text list / video lists), and the profile's interaction bar with
 * Refresh + Grid layout. Everything wears the signed-in user's own profile
 * color. Pinch out anywhere to go back to the post you were on.
 *
 * The posts are a LazyVerticalStaggeredGrid, so only on-screen tiles exist
 * (the profile's LazyColumn masonry composes every loaded tile at once,
 * which crawled with a whole feed loaded).
 */
@Composable
fun GridScreen(
    items: List<MediaItem>,
    currentIndex: Int,
    appMode: AppMode,
    availableFeeds: List<BskyFeedInfo>,
    selectedFeedUri: String?,
    authorFeedState: MainViewModel.AuthorFeedSavedState?,
    e621SearchTags: String,
    liquidGlass: Boolean = false,
    /** A Home row opened in Explore lays out by the feed creator's picked
     *  style (see openHomeRowExplore); null keeps the grid's own layout. */
    exploreFeedStyle: String? = null,
    /** The grid's Layout button drops the forced style (see onGrid below). */
    onClearExploreFeedStyle: () -> Unit = {},
    // onItemClick also reports which sub-image within that post's
    // mediaGroup was tapped, so the pager opens on it. -1 means "leave the
    // sub-image index as-is" (the pinch-out-to-return gesture).
    onItemClick: (postIndex: Int, subImageIndex: Int) -> Unit,
    onLoadMore: () -> Unit,
    onSelectFeed: (String?) -> Unit,
    onSearchE621: (String) -> Unit,
    onRefresh: () -> Unit,
    /** The signed-in user's avatar — the grid's UI wears its color. */
    selfAvatarUrl: String? = null,
    isLoading: Boolean = false,
    roundedGridTiles: Boolean = false,
    reducedAnimations: Boolean = false,
    /** Pulled down while already scrolled to the very top. */
    onSwipeDown: () -> Unit = {},
    /** Pinched in (fingers closing): leaves a feed opened from a profile. */
    onPinchIn: () -> Unit = {},
    /** The Back button at the top left (the same one profiles have). */
    onBack: (() -> Unit)? = null
) {
    val tap = rememberHapticTap()
    var localTags  by remember(e621SearchTags) { mutableStateOf(e621SearchTags) }
    val tint = rememberSelfTint(selfAvatarUrl, NeutralGlassTint)
    // v3: a stack of people has a page of its own, with nothing of a feed's.
    val people = if (com.mediaviewer.util.UiToggles.v3Ui && appMode == AppMode.BLUESKY) LocalOverlays.openPeople?.invoke() else null
    if (people != null) {
        // (One on a profile is edited there, like every stack it has.)
        PeoplePage(people, liquidGlass, tint, onBack, onEdit = if (people.save != null && authorFeedState == null) ({ LocalOverlays.feedBuilder = people.feed }) else null)
        return
    }
    // An opened feed (not a folder, list or special page) that isn't in
    // your feeds yet can be added from its own page.
    val openedFeedUri = authorFeedState?.author?.takeIf { appMode == AppMode.BLUESKY && it.isProfileFeed() }
        ?.handle?.removePrefix(PROFILE_FEED_HANDLE_PREFIX)
        ?.takeIf { it.contains("/app.bsky.feed.generator/") && availableFeeds.none { f -> f.uri == it } }
    val openedFeedName = authorFeedState?.author?.displayName.orEmpty().ifBlank { "Feed" }
    // (v4: Timeline or Media, as last picked on any page of posts.)
    var kind by remember { mutableStateOf(if (com.mediaviewer.util.UiToggles.v4Ui && com.mediaviewer.util.UiToggles.feedMedia) PostKindFilter.MEDIA else PostKindFilter.ALL) }
    val gridScreen = "feed_grid"
    // Landscape: the slider's column count, and two layouts instead of three
    // (see Landscape and effectiveGridMode).
    val wideDp = rememberLandscapeWidthDp()
    // A Home row opened in Explore lays out by the feed creator's picked
    // style; anything else keeps the grid's own layout.
    // (v3: Square Grid, picked in Settings, wins over it.)
    val squares = com.mediaviewer.util.UiToggles.v3Ui && resultsGridMode(gridScreen, PostKindFilter.ALL) == 2
    val exploreLayout = if (squares) null else when (exploreFeedStyle) {
        "tiktok" -> PostKindFilter.VERTICAL_VIDEOS to null
        "youtube" -> PostKindFilter.HORIZONTAL_VIDEOS to null
        "square" -> PostKindFilter.ALL to 2
        "natural" -> PostKindFilter.ALL to 0
        else -> null
    }
    val layoutKind = exploreLayout?.first ?: kind
    // v4: Timeline, the posts one under the other (see TimelineFeed). Not for
    // a feed of only videos, which keeps its own layout, nor sideways.
    val timeline = com.mediaviewer.util.UiToggles.v4Ui && kind == PostKindFilter.ALL && (exploreLayout == null || exploreLayout.first == PostKindFilter.ALL)
    val gridMode = effectiveGridMode(layoutKind, exploreLayout?.second ?: resultsGridMode(gridScreen, layoutKind), wideDp > 0)
    val spec = resultsLayoutSpec(layoutKind, gridMode, roundedGridTiles, wideDp)
    // Saved Posts / From Friends / History all use your own DID, so the
    // name is part of the key too — switching between them starts fresh.
    val memoryScope = "$appMode|${authorFeedState?.author?.let { it.did + "|" + it.handle + "|" + it.displayName } ?: selectedFeedUri}"
    val freshGridState = rememberLazyStaggeredGridState()
    val keptState = remember(memoryScope) {
        GridScrollMemory.state?.takeIf { GridScrollMemory.stateScope == memoryScope } != null
    }
    val gridState = remember(memoryScope) {
        GridScrollMemory.state?.takeIf { GridScrollMemory.stateScope == memoryScope }
            ?: freshGridState.also { GridScrollMemory.state = it; GridScrollMemory.stateScope = memoryScope }
    }
    val gridScope = androidx.compose.runtime.rememberCoroutineScope()
    // Shows as soon as the feed + content-type rows (the header item) have
    // scrolled off the top.
    val scrollHide = rememberScrollHide { !gridState.canScrollBackward }
    val showScrollTop by remember(gridState) { androidx.compose.runtime.derivedStateOf { gridState.firstVisibleItemIndex >= GRID_HEADER_ITEMS } }
    // Pull-down-at-top → Hub. Tracked straight off the finger (see the
    // pointerInput on the grid below) rather than from nested-scroll
    // leftovers, which the grid's own overscroll stretch could swallow:
    // once the grid is at the very top, pulling down a further ~88dp — or
    // a quick flick down of ~36dp — opens the Hub. One trigger per gesture.
    val latestOnSwipeDown by rememberUpdatedState(onSwipeDown)
    val latestOnPinchIn by rememberUpdatedState(onPinchIn)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pullThresholdPx = with(density) { 88.dp.toPx() }
    val flickThresholdPx = with(density) { 36.dp.toPx() }
    // A swipeable multi-image tile reports which image it's showing just
    // before its click lands; carried into onItemClick as the sub-image.
    val pendingSeed = remember { arrayOfNulls<Pair<String, Int>>(1) }
    val latestItems by rememberUpdatedState(items)
    val latestCurrentIndex by rememberUpdatedState(currentIndex)

    // Posts shown under the current sub-tab. Deduped by id: lazy layouts
    // crash on duplicate keys, and feeds can repeat a post.
    val matched = remember(items, kind) { items.filter { kind.matches(it) }.distinctBy { it.id } }
    // (Text posts further down: how big their words are, while nothing moves.)
    LaunchedEffect(matched, gridState) {
        if (!com.mediaviewer.util.UiToggles.v3Ui) return@LaunchedEffect
        kotlinx.coroutines.delay(700)
        fitAhead(matched.drop(gridState.firstVisibleItemIndex).take(150).filter { it.isTextOnly }.map { it.text }) { !gridState.isScrollInProgress }
    }
    val indexById = remember(matched) { HashMap<String, Int>(matched.size * 2).also { m -> matched.forEachIndexed { i, it -> m[it.id] = i } } }

    // ── Keeping its place ─────────────────────────────────────────────────
    // (a) across the grid closing and reopening (see GridScrollMemory);
    // (b) across a Grid-layout or sub-tab switch: the post in the middle
    //     before the switch is put back in the middle after it.
    var exitFeedIndex by remember { mutableIntStateOf(currentIndex) }
    var pendingAnchor by remember { mutableStateOf<Pair<String, Float>?>(null) }
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(matched.isNotEmpty()) {
        if (restored || matched.isEmpty()) return@LaunchedEffect
        restored = true
        val mem = GridScrollMemory
        val sameSpot = mem.scope == memoryScope && mem.feedIndex == currentIndex && mem.anchorId != null
        if (keptState && mem.cameBackTo == memoryScope) {
            mem.cameBackTo = null
            // (Swiped on to another post while it was open: that one, in the
            // middle. The same one: just as it was.)
            if (mem.feedIndex == currentIndex) return@LaunchedEffect
            val now = items.getOrNull(currentIndex)?.id?.let { indexById[it] } ?: return@LaunchedEffect
            middleOn(gridState, now + GRID_HEADER_ITEMS, 0.5f)
            return@LaunchedEffect
        }
        // Same grid, same post: the kept state is still exactly where it was.
        if (sameSpot && keptState) return@LaunchedEffect
        if (sameSpot) {
            val idx = indexById[mem.anchorId!!]
            if (idx != null) { centreOn(gridState, idx + GRID_HEADER_ITEMS, mem.anchorDelta); return@LaunchedEffect }
        }
        val current = items.getOrNull(currentIndex)?.id?.let { indexById[it] }
        // The first post of a feed: stay at the very top, header showing.
        // (Any other: in the middle of the screen, as it's come back to.)
        if (current != null && current > 0) middleOn(gridState, current + GRID_HEADER_ITEMS, 0.5f)
    }
    LaunchedEffect(kind, gridMode) {
        val a = pendingAnchor ?: return@LaunchedEffect
        pendingAnchor = null
        // (One this layout doesn't show, like a post of only words in Media:
        // the next one it does, not back to the top.)
        val idx = indexById[a.first] ?: items.indexOfFirst { it.id == a.first }.takeIf { it >= 0 }?.let { from ->
            items.drop(from).firstNotNullOfOrNull { indexById[it.id] }
        }
        if (idx != null) middleOn(gridState, idx + GRID_HEADER_ITEMS, a.second) else gridState.scrollToItem(0)
    }
    val dragSelect = rememberDragSelect(gridState, matched)
    // Picked posts don't outlive the page they were picked on.
    DisposableEffect(Unit) { onDispose { PostSelection.clear() } }
    // A profile's own posts (opened from it), Saved Posts, and the Explore
    // feeds can be picked; From Friends and History can't.
    val savedPostsPage = appMode == AppMode.BLUESKY && authorFeedState?.author?.let { it.isSpecialFeed() && it.displayName == "Saved Posts" } == true
    val folderTools = savedPostsPage
    // v3: a folder is renamed right in the header that says which it is.
    var namingFolder by remember(LocalOverlays.bookmarkFolderId) { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // v3: these two are pulled down to read them again, and have Sort beside
    // their filters. (Pulled down, the others close.)
    val historyPage = appMode == AppMode.BLUESKY && authorFeedState?.author?.let { it.isSpecialFeed() && it.displayName == "History" } == true
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    // (v4: an opened feed, pulled down at its top, is read again rather than
    // closed; its new posts in, it stops.)
    val feedPulls = com.mediaviewer.util.UiToggles.v4Ui && !(savedPostsPage || historyPage) && wideDp <= 0
    var feedRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(items) { feedRefreshing = false }
    LaunchedEffect(feedRefreshing) { if (feedRefreshing) { kotlinx.coroutines.delay(15_000); feedRefreshing = false } }
    val pulls = v3 && (savedPostsPage || historyPage) || feedPulls
    val pull = rememberPullRefresh(on = pulls && !PostSelection.active, refreshing = if (feedPulls) feedRefreshing else LocalOverlays.shownRefreshing) {
        if (feedPulls) { feedRefreshing = true; onRefresh() } else LocalOverlays.refreshShown?.invoke()
    }
    pull.capped = com.mediaviewer.util.UiToggles.v4Ui
    val latestPulls by rememberUpdatedState(pulls)
    // A feed somebody made: one of the homescreen's, or of a profile's. Only one
    // that can be sorted whole has Sort (see FeedOrder).
    val builtFeed = v3 && appMode == AppMode.BLUESKY && com.mediaviewer.util.LocalData.isLocalFeedUri(selectedFeedUri) &&
        authorFeedState?.author?.let { it.handle.startsWith(com.mediaviewer.model.HUB_LIST_FEED_HANDLE_PREFIX + com.mediaviewer.util.LocalData.LOCAL_FEED_PREFIX) } != false &&
        LocalOverlays.feedSortable?.invoke() == true
    // (v4 held upright: Sort is with Back and the rest at the top, in the
    // middle, where Jump to top is once it's scrolled down.)
    val topSort = com.mediaviewer.util.UiToggles.v4Ui && wideDp <= 0 && !builtFeed
    val sorts = if (!v3 || !(folderTools || historyPage || builtFeed)) null
        else sortMenu(SAVED_SORTS, if (builtFeed) LocalOverlays.feedSort else LocalOverlays.savedSort) { i ->
            if (builtFeed) LocalOverlays.setFeedSort?.invoke(i) else LocalOverlays.setSavedSort?.invoke(i)
            gridScope.launch { gridState.scrollToItem(0) }
        }
    // Explore is the feed view with no author page (authorFeedState null);
    // Saved Posts, From Friends, History, and the archive all ride on
    // pseudo-authors, so they keep their own rules above.
    // (v3: any feed opened from a profile rides on one too, and is a feed all the same.)
    val feedOfProfile = v3 && authorFeedState?.author?.handle?.let {
        it.startsWith(com.mediaviewer.model.HUB_LIST_FEED_HANDLE_PREFIX) || it.startsWith(PROFILE_FEED_HANDLE_PREFIX + "at://")
    } == true
    val selectablePage = folderTools || (appMode == AppMode.BLUESKY && feedOfProfile) || (appMode == AppMode.BLUESKY && (authorFeedState == null || authorFeedState?.author?.let { !it.isSpecialFeed() } == true))
    DisposableEffect(savedPostsPage) {
        LocalOverlays.savedPostsShowing = savedPostsPage
        onDispose { LocalOverlays.savedPostsShowing = false }
    }
    var savedSortOpen by remember { mutableStateOf(false) }
    var savedSortBounds by remember { mutableStateOf<Pair<androidx.compose.ui.geometry.Offset, androidx.compose.ui.unit.IntSize>?>(null) }
    var savedSortRoot by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    DisposableEffect(memoryScope) {
        onDispose {
            val a = middleAnchor(gridState)
            GridScrollMemory.scope = memoryScope
            GridScrollMemory.anchorId = a?.first
            GridScrollMemory.anchorDelta = a?.second ?: 0
            GridScrollMemory.feedIndex = exitFeedIndex
        }
    }

    // Paging: ask for more once the last dozen tiles come into view (the
    // old masonry asked on every composition, so it kept loading forever).
    // While the end stays in view, it keeps asking now and then (a page
    // that failed, or came back with nothing to show, used to be the last
    // one ever asked for: the grid simply stopped). Asking while a page is
    // already on its way does nothing.
    LaunchedEffect(gridState, isLoading, matched.size, items.size) {
        if (isLoading) return@LaunchedEffect
        // A sub-tab with nothing matching on the loaded pages yet: keep paging.
        if (matched.isEmpty() && items.isNotEmpty()) { keepAskingForMore(onLoadMore); return@LaunchedEffect }
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 30
        }.distinctUntilChanged().collectLatest { nearEnd -> if (nearEnd) keepAskingForMore(onLoadMore) }
    }

    // Live glass backdrop: this page's background AND its scrolling posts,
    // recorded so the interaction bar blurs whatever is really behind it.
    // The bar itself sits outside the recorded box (a glass panel must never
    // draw inside the layer it samples).
    val backdropLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    var backdropOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val backdrop = remember(liquidGlass, backdropLayer) {
        if (liquidGlass) GlassBackdrop(backdropLayer) { backdropOrigin } else null
    }

    Box(Modifier.fillMaxSize()) {
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { backdropOrigin = it.positionInRoot() }
            .drawWithContent {
                if (liquidGlass && GradientGlass.recording) backdropLayer.record { this@drawWithContent.drawContent() }
                drawContent()
            }
            .then(if (liquidGlass) Modifier else Modifier.background(OledBlack))
    ) {
        if (liquidGlass) SpaceSky(tint, Modifier.matchParentSize())
        // The feed/content-type rows are the grid's first item now, so they
        // scroll away with the posts instead of staying pinned in place.
        val topClearance = rememberTopCutoutClearance()
        // The feed row and the post-type filters: the grid's first item in
        // portrait; landscape's side list instead (see SideList).
        // (v4 has no side list: held sideways it's the page as upright, the
        // Timeline a column in the middle, see CenteredTimeline.)
        val sideways = wideDp > 0 && !com.mediaviewer.util.UiToggles.v4Ui
        val centered = wideDp > 0 && com.mediaviewer.util.UiToggles.v4Ui && timeline
        // Saved Posts, From Friends, a folder…: the page's name sits level
        // with the Back button (centered on it) instead of on a row below it.
        // (v3: a feed's too. The others are on the homescreen, not here.)
        val feedName = if (!com.mediaviewer.util.UiToggles.v3Ui || appMode != AppMode.BLUESKY) null
            else authorFeedState?.author?.let { a -> a.displayName.ifBlank { if (a.handle.startsWith(com.mediaviewer.model.HUB_LIST_FEED_HANDLE_PREFIX)) "" else "@" + a.handle } }
                // (One you made without a name has none here either.)
                ?: com.mediaviewer.util.LocalData.localFeed(selectedFeedUri)?.name
                ?: availableFeeds.firstOrNull { it.uri == selectedFeedUri }?.displayName
                ?: "Following"
        val titleBesideBack = onBack != null && !sideways &&
            (feedName != null || authorFeedState?.author?.let { appMode == AppMode.BLUESKY && it.isSpecialFeed() } == true)
        @Composable
        fun HeaderRows() {
            // ── Feeds (profile-style main tabs) / e621 tag search ─────────────
            val specialFeed = authorFeedState?.author?.takeIf { appMode == AppMode.BLUESKY && it.isSpecialFeed() }
            // (v3: Saved Posts was one of its stacks, by that one's name.)
            val savedStack = com.mediaviewer.util.UiToggles.v3Ui && specialFeed?.displayName == "Saved Posts"
            val pageName = if (savedStack) com.mediaviewer.util.LocalData.bookmarkFolders.firstOrNull { it.id == LocalOverlays.bookmarkFolderId }?.name ?: "Bookmarks"
                else feedName ?: specialFeed?.displayName
            if (pageName != null) {
                // Saved Posts / From Friends: their name, big and
                // centered, in place of the feed selector.
                if (titleBesideBack) {
                    Box(Modifier.fillMaxWidth().height(BACK_BUBBLE_SIZE).padding(horizontal = 60.dp), contentAlignment = Alignment.Center) {
                        val openFolder = LocalOverlays.bookmarkFolderId
                        if (savedStack && namingFolder && openFolder != null) NameHere(
                            pageName, androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold),
                            onDone = { com.mediaviewer.util.LocalData.renameBookmarkFolder(openFolder, it); namingFolder = false }
                        ) else Text(
                            pageName,
                            color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                } else if (!LocalSideList.current) {
                    // (In the side list it's beside Back instead.)
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                    Text(
                        pageName,
                        color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
                    )
                }
                // Saved Posts (supporters): Bookmarks (Bluesky's own,
                // always first) and a bubble per bookmark folder, like the
                // feed row — tap one to see just that folder.
                val folders = com.mediaviewer.util.LocalData.bookmarkFolders
                if (!savedStack && specialFeed?.displayName == "Saved Posts" && com.mediaviewer.util.Supporter.active && folders.isNotEmpty()) {
                    val openFolder = LocalOverlays.bookmarkFolderId
                    if (!LocalSideList.current) HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                    ProfileStyleTabRow(
                        labels = listOf("Bookmarks") + folders.map { it.name },
                        selectedIndex = folders.indexOfFirst { it.id == openFolder } + 1,
                        liquidGlass = liquidGlass, tint = tint
                    ) { i ->
                        LocalOverlays.onShowBookmarkFolder?.invoke(if (i == 0) null else folders.getOrNull(i - 1)?.id)
                    }
                }
            } else if (appMode == AppMode.BLUESKY) {
                val saved = authorFeedState
                val labels = buildList {
                    if (saved != null) add(saved.author.displayName.ifBlank { "@" + saved.author.handle })
                    availableFeeds.forEach { add(it.displayName) }
                }
                val offset = if (saved != null) 1 else 0
                val selected = if (saved != null) 0 else availableFeeds.indexOfFirst { it.uri == selectedFeedUri }.let { if (it >= 0) it + offset else -1 }
                if (!LocalSideList.current) HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                Box(Modifier.fillMaxWidth().tipAnchor("ex.feeds")) {
                // Each feed's own picture before its name, like the Hub's feed row.
                val icons = buildList {
                    if (saved != null) add(saved.author.avatarUrl)
                    availableFeeds.forEach { add(it.avatarUrl) }
                }
                ProfileStyleTabRow(labels = labels, selectedIndex = selected, liquidGlass = liquidGlass, tint = tint, icons = icons) { i ->
                    if (i >= offset) availableFeeds.getOrNull(i - offset)?.let { onSelectFeed(it.uri) }
                }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = localTags, onValueChange = { localTags = it },
                        placeholder = { Text("Search tags…", color = DimGray, fontSize = 13.sp) },
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(fontSize = 13.sp, color = Color.White),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = wash(tint, 0.6f), unfocusedBorderColor = Color.White.copy(0.1f),
                            cursorColor = Color.White, focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = Color.White, unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.weight(1f).height(54.dp)
                    )
                    Button(
                        onClick = { tap(); onSearchE621(localTags) },
                        colors = ButtonDefaults.buttonColors(containerColor = wash(tint, 0.35f), contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.height(54.dp)
                    ) { Text("Go", fontSize = 13.sp) }
                }
            }
            if (LocalSideList.current) SideListDivider(tint) else HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            // ── Content-type sub-tabs ──────────────────────────────────────
            if (items.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().tipAnchor("ex.kinds")) {
                // (v4 on a phone held upright: the layout's own button swaps
                // Timeline and Media, so only Sort is here.)
                PostKindSubTabRow(items, kind, liquidGlass, tint, sort = if (topSort) null else sorts, kinds = true) { newKind ->
                    if (com.mediaviewer.util.UiToggles.v4Ui) com.mediaviewer.util.UiToggles.updateFeedMedia(newKind.profileParent() == PostKindFilter.MEDIA)
                    if (newKind != kind) {
                        pendingAnchor = middlePost(gridState)
                        kind = newKind
                    }
                }
                // (v4: pulled down to be read again, the mark is here, in the
                // layout buttons' row under the feed's name.)
                if (pulls && com.mediaviewer.util.UiToggles.v4Ui) PullRefreshMark(pull, Modifier.align(Alignment.Center), inRow = true)
                }
                if (builtFeed) LocalOverlays.feedSortProgress?.let { n ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                        com.mediaviewer.ui.theme.CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 1.5.dp)
                        Text(if (n == 0) "Sorting posts…" else "Sorting posts… $n", color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
            // Landscape: Add Feed, under the sub filters past another divider.
            if (LocalSideList.current && openedFeedUri != null) {
                SideListDivider(tint)
                SideListButton("Add Feed", selected = false, liquidGlass = liquidGlass, tint = tint, small = true) {
                    LocalOverlays.addOpenedFeed?.invoke(openedFeedUri, openedFeedName)
                }
            }
        }
        if (pulls && !com.mediaviewer.util.UiToggles.v4Ui) PullRefreshMark(pull, Modifier.align(Alignment.TopCenter))
        MaybeCentered(centered, tint) {
        Row(Modifier.fillMaxSize().then(if (pulls) Modifier.pullRefresh(pull).pulledDown(pull) else Modifier)) {
        if (sideways) {
            LandscapeSideList(
                tint = tint, liquidGlass = liquidGlass, backLabel = "Back", onBack = onSwipeDown,
                title = feedName ?: authorFeedState?.author?.takeIf { appMode == AppMode.BLUESKY && it.isSpecialFeed() }?.displayName,
                footer = { GridSizeSlider(tint) }
            ) { HeaderRows() }
            SideListEdge(tint)
        }
        // Covered by a full-screen page: the tiles (and their pictures) go,
        // the scroll state stays — see PageCover.
        if (!PageCover.covered) LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(spec.lanes),
            state = gridState,
            contentPadding = PaddingValues(start = spec.horizontalPadding, end = spec.horizontalPadding, top = 0.dp, bottom = listEnd(96.dp)),
            horizontalArrangement = Arrangement.spacedBy(spec.spacing),
            verticalItemSpacing = spec.spacing,
            modifier = Modifier
                .then(if (scrollHide != null) Modifier.nestedScroll(scrollHide) else Modifier)
                // (Landscape, the Timeline: as wide as picked, the rest empty.)
                .then(if (sideways && timeline) Modifier.width(com.mediaviewer.util.UiToggles.timelineWidthDp.dp.coerceAtMost((wideDp.dp - rememberSideListWidth()).coerceAtLeast(300.dp))) else Modifier.weight(1f)).fillMaxHeight()
                .dragSelects(dragSelect)
                // Pinch OUT (fingers spreading apart) — the opposite of
                // the pinch-in that opened the grid — goes back to the
                // post you were on. Watched at the Initial pass and only
                // consumed once it fires, so one-finger scrolling is
                // untouched.
                .pointerInput(gridState) {
                    awaitEachGesture {
                        var startDist = -1f
                        // Pull-to-Hub: where the finger was when the grid
                        // was (or became) scrolled all the way up.
                        var pullBaseY = Float.NaN
                        var lastY = 0f
                        var lastT = 0L
                        var velocity = 0f   // px per ms, + = downward
                        var multiTouch = false
                        var pullFired = false
                        // Same rule as the Hub's swipe into the feed: only a
                        // swipe that STARTS with the grid already scrolled
                        // all the way up goes back to the Hub — scrolling up
                        // to the top never overshoots into it; it takes a
                        // second swipe.
                        var armed: Boolean? = null
                        // A sideways swipe (the folder or feed row scrolling)
                        // never closes the grid, whatever it drifts down by.
                        var startX = Float.NaN
                        var startY = Float.NaN
                        var sideways = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (armed == null) armed = !gridState.canScrollBackward && !latestPulls
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                // Released: a quick flick down at the top counts too.
                                if (armed == true && !pullFired && !multiTouch && !pullBaseY.isNaN() &&
                                    lastY - pullBaseY >= flickThresholdPx && velocity > 0.9f
                                ) {
                                    latestOnSwipeDown()
                                }
                                break
                            }
                            // (Dragging over posts to pick them: it's neither a pull nor a pinch.)
                            if (PostSelection.dragging) { armed = false; startDist = -1f; continue }
                            if (pressed.size == 1 && !multiTouch) {
                                val ch = pressed[0]
                                val y = ch.position.y
                                if (startX.isNaN()) { startX = ch.position.x; startY = y }
                                val dx = kotlin.math.abs(ch.position.x - startX)
                                val dy = kotlin.math.abs(y - startY)
                                if (!sideways && dx > viewConfiguration.touchSlop && dx > dy) sideways = true
                                if (sideways) armed = false
                                val t = ch.uptimeMillis
                                if (lastT != 0L && t > lastT) {
                                    val v = (y - lastY) / (t - lastT)
                                    velocity = velocity * 0.4f + v * 0.6f
                                }
                                lastY = y; lastT = t
                                if (armed == true && !gridState.canScrollBackward) {
                                    if (pullBaseY.isNaN() || y < pullBaseY) pullBaseY = y
                                    if (!pullFired && y - pullBaseY >= pullThresholdPx) {
                                        pullFired = true
                                        latestOnSwipeDown()
                                    }
                                } else {
                                    pullBaseY = Float.NaN
                                }
                            }
                            if (pressed.size < 2) { startDist = -1f; continue }
                            multiTouch = true
                            val dist = (pressed[0].position - pressed[1].position).getDistance()
                            if (startDist < 0f) { startDist = dist; continue }
                            pressed.forEach { it.consume() }
                            if (dist > startDist * 1.4f) {
                                exitFeedIndex = latestCurrentIndex
                                onItemClick(latestCurrentIndex, -1)
                                break
                            }
                            if (dist < startDist * 0.7f) {
                                latestOnPinchIn()
                                break
                            }
                        }
                    }
                }
        ) {
            item(key = GRID_HEADER_KEY, span = StaggeredGridItemSpan.FullLine, contentType = "grid_header") {
                // Undo the grid's side padding so the tab rows run edge to edge.
                Column(Modifier.fillMaxWidth().layout { measurable, constraints ->
                    val extra = (spec.horizontalPadding * 2).roundToPx()
                    val placeable = measurable.measure(constraints.copy(
                        minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra
                    ))
                    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
                }) {
                    // (Room for the fixed Back button above the first row.)
                    Spacer(Modifier.height(topClearance + if (onBack != null && !titleBesideBack && wideDp <= 0) 44.dp else 0.dp))
                    if (!sideways) HeaderRows()
                    Spacer(Modifier.height(postGap(4.dp)))
                }
            }
            if (items.isEmpty()) {
                if (isLoading && com.mediaviewer.util.UiToggles.v3Ui && authorFeedState?.author?.let { it.isSpecialFeed() && it.displayName == "From Friends" } == true) {
                    // (The first time, every chat has to be read.)
                    item(key = "grid_loading", span = StaggeredGridItemSpan.FullLine) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 160.dp), contentAlignment = Alignment.Center) {
                            Text("Loading From Friends feed…", color = DimGray, fontSize = 13.sp)
                        }
                    }
                } else if (isLoading) {
                    // A feed that's still loading (e.g. one just switched to)
                    // shows placeholder tiles instead of the previous
                    // feed's posts.
                    items(count = 18, key = { i -> "grid_placeholder_$i" }, contentType = { "grid_placeholder" }) { i ->
                        GridPlaceholderTile(i, spec.lanes, tint, !com.mediaviewer.util.UiToggles.v3Ui && (roundedGridTiles || gridMode != 2))
                    }
                } else {
                    item(key = "grid_empty", span = StaggeredGridItemSpan.FullLine) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 160.dp), contentAlignment = Alignment.Center) {
                            Text("Nothing here yet", color = DimGray, fontSize = 13.sp)
                        }
                    }
                }
            }
            if (timeline) items(
                count = matched.size, key = { i -> POST_KEY_PREFIX + matched[i].id }, span = { StaggeredGridItemSpan.FullLine }, contentType = { "timeline" }
            ) { i ->
                val item = matched[i]
                // (Flies into the Timeline as a tile does: see StackFlight.)
                androidx.compose.runtime.CompositionLocalProvider(LocalFlightPage provides StackFlight.GRID) {
                    TimelineFeedPost(item, tint) {
                        if (PostSelection.active) { PostSelection.toggle(item); return@TimelineFeedPost }
                        val idx = latestItems.indexOfFirst { it.id == item.id }
                        if (idx >= 0) { exitFeedIndex = idx; onItemClick(idx, 0) }
                    }
                }
            } else items(
                count = matched.size,
                key = { i -> POST_KEY_PREFIX + matched[i].id },
                // (A tile scrolled away is made into the next one that comes in, so
                // text goes into text and a set of pictures into another set:
                // anything else is taken apart and built from nothing.)
                contentType = { i ->
                    val item = matched[i]
                    (gridMode * 10 + layoutKind.ordinal) * 10 + when { item.isTextOnly -> 0; item.mediaGroup.size > 1 -> 1; item.isVideo -> 2; else -> 3 }
                }
            ) { i ->
                val item = matched[i]
                val tile: @Composable () -> Unit = {
                    // (Only profile pages, Saved Posts, and Explore can be picked.)
                    androidx.compose.runtime.CompositionLocalProvider(LocalPostSelectable provides selectablePage, LocalDragSelect provides dragSelect, LocalFlightPage provides StackFlight.GRID) {
                    PostResultTile(
                        item = item, filter = layoutKind, gridMode = gridMode, tint = tint,
                        liquidGlass = liquidGlass, roundedGridTiles = roundedGridTiles,
                        onSeedSubImageIndex = { id, page -> pendingSeed[0] = id to page },
                        videoCards = wideDp > 0,
                        onClick = {
                            // (Picking posts: a tap anywhere else on a tile picks it too.)
                            if (PostSelection.active) { PostSelection.toggle(item); return@PostResultTile }
                            val idx = latestItems.indexOfFirst { it.id == item.id }
                            if (idx >= 0) {
                                val seed = pendingSeed[0]?.takeIf { it.first == item.id }?.second ?: 0
                                pendingSeed[0] = null
                                exitFeedIndex = idx
                                onItemClick(idx, seed)
                            }
                        }
                    )
                    }
                }
                // From Friends: who sent it, and what they said, on the tile.
                // A quote repost shows its quoter and their words the same way.
                val sender = item.sentByAuthor?.takeIf { !item.sentByIsRepost || item.sentByMessage.isNotBlank() }
                if (sender != null) SentByTileOverlay(sender, item.sentByMessage, tint, liquidGlass, tile) else tile()
            }
            if (isLoading && items.isNotEmpty()) {
                item(key = "grid_loading_more", span = StaggeredGridItemSpan.FullLine) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
                    }
                }
            }
        }
        if (sideways && timeline && !PageCover.covered) { TimelineEdge(tint); Spacer(Modifier.weight(1f)) }
        } // Row (side list + grid)
        }
    }
        // (Picking posts: the same bar shows selection's buttons.)
        ResultsInteractionBar(
            liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
            refreshing = isLoading, animateRefresh = !reducedAnimations,
            onRefresh = onRefresh,
            // (A folder laid out as videos has no other layouts to switch to.)
            filter = layoutKind, gridMode = gridMode,
            onGrid = {
                pendingAnchor = middlePost(gridState)
                // (A forced style would hide the cycle otherwise: drop it
                // first, so the button visibly changes the layout.)
                onClearExploreFeedStyle()
                cycleResultsGridMode(gridScreen, layoutKind, landscape = wideDp > 0)
            },
            modifier = Modifier.align(Alignment.BottomCenter).padding(start = if (wideDp > 0) rememberSideListWidth() else 0.dp),
            refreshAnchor = "ex.refresh", gridAnchor = "ex.layout",
            // Saved Posts (or your folder): Sort (as on profiles), then — with
            // a folder open — Edit, for its name and delete.
            trailing = if (!folderTools) null else ({
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).onGloballyPositioned { savedSortBounds = it.positionInRoot() to it.size }
                            .clip(CircleShape).clickable { tap(); savedSortOpen = !savedSortOpen },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (savedSortOpen) Icons.Default.Close else Icons.Filled.SwapVert,
                            contentDescription = if (savedSortOpen) "Close" else "Sort",
                            tint = v3LitIcon(if (LocalOverlays.savedSort != 4 && !savedSortOpen) vividAccent(tint) else Color.White),
                            modifier = Modifier.v3LitCell(if (LocalOverlays.savedSort != 4 && !savedSortOpen) vividAccent(tint) else Color.White).size(20.dp)
                        )
                    }
                    val openFolder = com.mediaviewer.util.LocalData.bookmarkFolders.firstOrNull { it.id == LocalOverlays.bookmarkFolderId }
                    if (openFolder != null) Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable { tap(); LocalOverlays.editFolder = openFolder.id },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit folder", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            })
        )
        // Saved Posts › Sort: the profile's own options, in its bubbles.
        if (folderTools) Box(Modifier.fillMaxSize().onGloballyPositioned { savedSortRoot = it.positionInRoot() }) {
            val bounds = savedSortBounds
            val origin = savedSortRoot
            if (bounds != null && origin != null) {
                val accent = vividAccent(tint)
                val options = SAVED_SORTS
                BubbleActionStack(
                    visible = savedSortOpen,
                    anchorOriginRoot = bounds.first,
                    anchorSize = bounds.second,
                    containerRootOrigin = origin,
                    actions = sortMenuOrder(options).map { i ->
                        val (label, icon) = options[i]
                        BubbleAction(label, icon = icon, iconTint = if (i == LocalOverlays.savedSort) accent else null) {
                            if (i != LocalOverlays.savedSort) {
                                LocalOverlays.setSavedSort?.invoke(i)
                                gridScope.launch { gridState.scrollToItem(0) }
                            }
                        }
                    },
                    liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                    onDismissRequest = { savedSortOpen = false },
                    gapAboveAnchor = 6.dp
                )
            }
        }
        // Back, fixed at the top left: the very button profiles have. While
        // picking posts it's Cancel (an X), and the count sits at the right
        // where a profile's Follow / Edit is.
        // (Landscape: Back is the side list's own, so there's only the one.)
        val floatingBack = onBack != null && wideDp <= 0
        // v4: Timeline or Media, at the far right, from where it is to the same
        // place in the other, every post on the screen flying to its spot.
        val layoutToggle = com.mediaviewer.util.UiToggles.v4Ui && exploreLayout == null && wideDp <= 0 && items.isNotEmpty() && !PostSelection.active
        fun toggleLayout() {
            val next = if (kind == PostKindFilter.MEDIA) PostKindFilter.ALL else PostKindFilter.MEDIA
            com.mediaviewer.util.UiToggles.updateFeedMedia(next == PostKindFilter.MEDIA)
            StackFlight.relayout(StackFlight.GRID) { pendingAnchor = middlePost(gridState); kind = next }
        }
        // (v4: Back, Jump to top and the layout button follow the list's
        // scrolling away and back: see ScrollHide.)
        val fixedShown = true
        if (floatingBack || PostSelection.active || layoutToggle) androidx.compose.animation.AnimatedVisibility(
            fixedShown || PostSelection.active, Modifier.align(Alignment.TopStart),
            enter = androidx.compose.animation.fadeIn(com.mediaviewer.ui.theme.motion()) + androidx.compose.animation.slideInVertically(com.mediaviewer.ui.theme.motion()) { -it },
            exit = androidx.compose.animation.fadeOut(com.mediaviewer.ui.theme.motion()) + androidx.compose.animation.slideOutVertically(com.mediaviewer.ui.theme.motion()) { -it }
        ) { Row(
            Modifier.fillMaxWidth().hiddenBy(scrollHide.takeUnless { PostSelection.active })
                .padding(start = if (wideDp > 0) rememberSideListWidth() else 0.dp, top = rememberTopCutoutClearance())
                .padding(start = 12.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (PostSelection.active) SelectionCancelBubble(liquidGlass = liquidGlass, tint = tint, backdrop = backdrop)
            else if (floatingBack) ProfileBackBubble(liquidGlass = liquidGlass, tint = tint, backdrop = backdrop, onClick = onBack!!)
            Spacer(Modifier.weight(1f))
            if (PostSelection.active) SelectionCountBubble(liquidGlass = liquidGlass, tint = tint, backdrop = backdrop)
            else if (floatingBack && openedFeedUri != null) ProfileAddBubble(liquidGlass = liquidGlass, tint = tint, backdrop = backdrop) {
                LocalOverlays.addOpenedFeed?.invoke(openedFeedUri, openedFeedName)
            }
            // (v3: the folder that's open.)
            else if (floatingBack && v3 && folderTools && LocalOverlays.bookmarkFolderId != null) ProfileBackBubble(liquidGlass, tint, backdrop, image = if (namingFolder) Icons.Default.Check else Icons.Default.Edit, label = if (namingFolder) "Done" else "Edit folder") {
                if (namingFolder) focusManager.clearFocus()
                else gridScope.launch { gridState.scrollToItem(0); namingFolder = true }
            }
            // (v3: a feed you made. Holding its stack moves it instead.)
            // (v4: not beside the layout button; the feed's own Edit at the top is enough.)
            else if (floatingBack && com.mediaviewer.util.UiToggles.v3Ui && !com.mediaviewer.util.UiToggles.v4Ui && authorFeedState == null) com.mediaviewer.util.LocalData.localFeeds.firstOrNull { it.uri == selectedFeedUri }?.let { made ->
                ProfileBackBubble(liquidGlass, tint, backdrop, image = Icons.Default.Edit, label = "Edit") { LocalOverlays.feedBuilder = made }
            }
            // (The layout it's in: only once Jump to top is there, the row's
            // Timeline and Media being scrolled away by then.)
            if (layoutToggle) androidx.compose.animation.AnimatedVisibility(
                visible = showScrollTop,
                enter = androidx.compose.animation.fadeIn(com.mediaviewer.ui.theme.motion()) + androidx.compose.animation.scaleIn(com.mediaviewer.ui.theme.motion(), initialScale = 0.8f),
                exit = androidx.compose.animation.fadeOut(com.mediaviewer.ui.theme.motion()) + androidx.compose.animation.scaleOut(com.mediaviewer.ui.theme.motion(), targetScale = 0.8f)
            ) {
                Row {
                    Spacer(Modifier.width(8.dp))
                    ProfileTextBubble(liquidGlass, tint, backdrop, if (kind == PostKindFilter.MEDIA) "Media" else "Timeline") { toggleLayout() }
                }
            }
        } }
        // v4: Sort, in the middle of the top row, till Jump to top takes its place.
        if (topSort && sorts != null) RecomposesAlone {
            // (Read here only: read where the page is put together, the whole page
            // was put together again as the list went past its tabs, and it stuttered.)
            androidx.compose.animation.AnimatedVisibility(
                visible = !showScrollTop,
                modifier = Modifier.align(Alignment.TopCenter).hiddenBy(scrollHide).padding(top = rememberTopCutoutClearance()),
                enter = androidx.compose.animation.fadeIn(com.mediaviewer.ui.theme.motion()) + androidx.compose.animation.scaleIn(com.mediaviewer.ui.theme.motion(), initialScale = 0.8f),
                exit = androidx.compose.animation.fadeOut(com.mediaviewer.ui.theme.motion()) + androidx.compose.animation.scaleOut(com.mediaviewer.ui.theme.motion(), targetScale = 0.8f)
            ) {
                var sortOpen by remember { mutableStateOf(false) }
                Box {
                    ProfileBackBubble(liquidGlass, tint, backdrop, image = Icons.Default.SwapVert, label = "Sort") { sortOpen = !sortOpen }
                    if (sortOpen) androidx.compose.ui.window.Popup(
                        alignment = Alignment.TopCenter, offset = androidx.compose.ui.unit.IntOffset(0, with(androidx.compose.ui.platform.LocalDensity.current) { (BACK_BUBBLE_SIZE + 6.dp).roundToPx() }),
                        onDismissRequest = { sortOpen = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)
                    ) {
                        DropList(sorts.options.map { (label, icon) -> DropItem(label, icon) }, sorts.selected, tint) { i -> sortOpen = false; if (i != sorts.selected) sorts.onPick(i) }
                    }
                }
            }
        }
        // Back-to-top arrow, same as on profiles (glass that blurs the grid).
        RecomposesAlone {
            // (Read here only: read where the page is put together, the whole page
            // was put together again as the list went past its tabs, and it stuttered.)
            androidx.compose.animation.AnimatedVisibility(
                visible = showScrollTop && fixedShown,
                // (Level with Back: the same top, and the same size.)
                modifier = Modifier.align(Alignment.TopCenter).hiddenBy(scrollHide).padding(start = if (wideDp > 0) rememberSideListWidth() else 0.dp, top = rememberTopCutoutClearance()),
                enter = androidx.compose.animation.fadeIn(com.mediaviewer.ui.theme.motion()) + androidx.compose.animation.scaleIn(com.mediaviewer.ui.theme.motion(), initialScale = 0.8f),
                exit = androidx.compose.animation.fadeOut(com.mediaviewer.ui.theme.motion()) + androidx.compose.animation.scaleOut(com.mediaviewer.ui.theme.motion(), targetScale = 0.8f)
            ) {
                ScrollToTopGlassBubble(liquidGlass = liquidGlass, tint = tint, backdrop = backdrop) {
                    gridScope.launch {
                        if (reducedAnimations) gridState.scrollToItem(0) else gridState.animateScrollToItem(0)
                    }
                }
            }
        }
        // (v4: in front of the page, which would cover it.)
        // (v4, sideways, a grid: its size at the bottom left, where the side list had it.)
        if (wideDp > 0 && com.mediaviewer.util.UiToggles.v4Ui && !timeline) GridSizeCard(tint, Modifier.align(Alignment.BottomStart).padding(bottom = dockRoom()))
    }
}

/**
 * v4: what's fixed over a list (Back, Jump to top, the layout button) goes up
 * and away as the list is scrolled down, pixel for pixel, and comes back
 * down the same way as soon as it's scrolled up (as Twitter's does), always
 * there at its top. Only a finger's scrolling
 * counts: a list moved to keep its place (a layout swapped) doesn't.
 */
@androidx.compose.runtime.Stable
internal class ScrollHide(private val most: Float, private val dead: Float, private val atTop: () -> Boolean) : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    private var moved by androidx.compose.runtime.mutableFloatStateOf(0f)
    private var upRun = 0f
    /** How far they're pushed up: none at the list's top, however it got
     *  there (Jump to top, a fling, a layout swapped). */
    val hidden: Float get() = if (atTop()) 0f else moved
    val fraction: Float get() = (hidden / most).coerceIn(0f, 1f)
    override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
        val dy = consumed.y
        if (atTop()) moved = 0f
        if (dy < 0f) { upRun = 0f; moved = (moved - dy).coerceAtMost(most) }
        else if (dy > 0f) { upRun += dy; if (upRun > dead) moved = (moved - dy).coerceAtLeast(0f) }
        if (atTop()) { moved = 0f; upRun = 0f }
        return androidx.compose.ui.geometry.Offset.Zero
    }
    companion object { val MOST = 96.dp; val DEAD = 0.dp }
}

/** v4's [ScrollHide] for a list ([atTop]: it's at its top); null elsewhere. */
@Composable
internal fun rememberScrollHide(atTop: () -> Boolean): ScrollHide? {
    if (!com.mediaviewer.util.UiToggles.v4Ui) return null
    val density = androidx.compose.ui.platform.LocalDensity.current
    val top by androidx.compose.runtime.rememberUpdatedState(atTop)
    return remember(density) { with(density) { ScrollHide(ScrollHide.MOST.toPx(), ScrollHide.DEAD.toPx()) { top() } } }
}

/** Moves with [hide] (see [ScrollHide]); gone, it lets taps through. */
internal fun Modifier.hiddenBy(hide: ScrollHide?): Modifier = if (hide == null) this else composed {
    // (Only mostly gone does it keep taps from what's in it, and only then is
    // it there to be touched at all: always there, a row as wide as the
    // screen took every tap at its height from the buttons beside it.)
    val gone by remember(hide) { androidx.compose.runtime.derivedStateOf { hide.fraction > 0.5f } }
    this.graphicsLayer { translationY = -hide.hidden; alpha = 1f - hide.fraction }
        .then(if (!gone) Modifier else Modifier.pointerInput(hide) {
            awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() } } }
        })
}

/** What's in it is put together again on its own, when only what it reads
 *  changes, not with the whole page around it. */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.RecomposesAlone(content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) = content()

/** Saved Posts › Sort, by its number (see MainViewModel.setSavedSort). */
private val SAVED_SORTS = listOf(
    "Most liked" to Icons.Filled.Favorite,
    "Most reposted" to Icons.Filled.Repeat,
    "Most saved" to Icons.Filled.Bookmark,
    "Most comments" to Icons.Filled.ChatBubble,
    "Newest" to Icons.Filled.Schedule,
    "Oldest first" to Icons.Filled.History
)

/** A grey, softly pulsing stand-in tile while a feed loads. Heights vary a
 *  little in the masonry layouts so it reads like the real grid. */
@Composable
private fun GridPlaceholderTile(index: Int, lanes: Int, tint: Color, rounded: Boolean) {
    // (Nothing pretends to load in v3.)
    if (com.mediaviewer.util.UiToggles.v3Ui) { Box(Modifier.fillMaxWidth().height(1.dp)); return }
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "gridPlaceholder")
    val a by pulse.animateFloat(
        initialValue = 0.05f, targetValue = 0.12f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            com.mediaviewer.ui.theme.tween(900, delayMillis = (index % lanes) * 120),
            androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "gridPlaceholderAlpha"
    )
    val ratio = if (lanes >= 3) 1f else listOf(0.8f, 1.15f, 0.66f, 1f, 0.75f, 1.3f)[index % 6]
    val shape = if (rounded) RoundedCornerShape(14.dp) else RoundedCornerShape(0.dp)
    Box(
        Modifier.fillMaxWidth().aspectRatio(ratio).clip(shape)
            .drawBehind { drawRect(androidx.compose.ui.graphics.lerp(Color.White, tint, 0.35f).copy(alpha = a)) }
    )
}

/**
 * From Friends grid: a small glass bubble over the tile with the sender's
 * avatar and their message. The tile is recorded into its own layer so the
 * bubble can blur the media right behind it (real blur on Android 12+).
 */
@Composable
internal fun SentByTileOverlay(
    sender: com.mediaviewer.model.AuthorInfo,
    message: String,
    tint: Color,
    liquidGlass: Boolean,
    tile: @Composable () -> Unit
) {
    val layer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val backdrop = remember(layer) { GlassBackdrop(layer) { origin } }
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .onGloballyPositioned { origin = it.positionInRoot() }
                .drawWithContent {
                    if (LiteGlass.LIVE) { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) } else drawContent()
                }
        ) { tile() }
        val shape = RoundedCornerShape(12.dp)
        val label = message.trim().ifBlank { sender.displayName.ifBlank { "@" + sender.handle } }
        val content: @Composable BoxScope.() -> Unit = {
            Row(
                // A dark wash under the text, so it stays readable over
                // bright media. (A theme's words are already made to be read
                // on its own color, which the wash would only muddy.)
                Modifier.clip(shape).background(Color.Black.copy(alpha = if (com.mediaviewer.ui.theme.ThemeInk.on) 0f else 0.38f))
                    .padding(start = 3.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                IconPicture(sender.did, sender.avatarUrl, Modifier.size(18.dp).clip(iconShape(sender.did)).background(Color.White.copy(0.12f)), contentDescription = sender.displayName)
                Text(
                    label, color = Color.White, fontSize = 10.sp, lineHeight = 12.sp,
                    fontWeight = FontWeight.Medium, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
        val bubbleModifier = Modifier.align(Alignment.TopStart).padding(6.dp).widthIn(max = 220.dp)
        if (liquidGlass) {
            LiquidGlassSurface(bubbleModifier, shape = shape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.CenterStart, content = content)
        } else {
            Box(bubbleModifier.clip(shape).background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.CenterStart, content = content)
        }
    }
}

/** Calls [loadMore] now and again after 2, 4, 8… (at most 30) seconds,
 *  until cancelled — by more posts arriving or the end leaving the view. */
internal suspend fun keepAskingForMore(loadMore: () -> Unit) {
    var wait = 2_000L
    while (true) {
        loadMore()
        kotlinx.coroutines.delay(wait)
        wait = (wait * 2).coerceAtMost(30_000L)
    }
}

/** [content] as a column in the middle with handles at its sides ([on]), or as it is. */
@Composable
internal fun MaybeCentered(on: Boolean, tint: Color, content: @Composable () -> Unit) {
    if (on) CenteredTimeline(tint) { content() } else content()
}
