package com.mediaviewer.ui

import androidx.compose.ui.draw.clip
import com.mediaviewer.ui.theme.RoundedCornerShape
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.Group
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onPlaced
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
    // v4: sections instead of stacks (see HomeSections).
    if (com.mediaviewer.util.UiToggles.v4Ui) { HomeSections(saved, tint, onOpenSearch, onRemoveFeed); return }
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
    // v4: the search bar is glass, pinned at the top over the stacks, which
    // pass behind it (recorded for it to bend, only what's under it is drawn
    // again; see LiquidGlass). Stellar's users and who's online are either
    // side of the camera above it.
    val v4 = com.mediaviewer.util.UiToggles.v4Ui
    val gridLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val gridAt = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val gridBackdrop = remember(gridLayer) { GlassBackdrop(gridLayer) { gridAt[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero } }
    val headTall = glassHeadHeight()
    Box(Modifier.fillMaxSize()) {
        // (v4: the page's sky is recorded with the stacks, so the glass bends
        // it too. It holds still there, and has a layer of its own.)
        Box(if (v4) Modifier.fillMaxSize().onPlaced { gridAt[0] = it }.recordBackdrop(gridLayer, followsGradient = false) else Modifier.fillMaxSize()) {
        if (v4) SpaceSky(tint, Modifier.matchParentSize())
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
            contentPadding = PaddingValues(start = PROFILE_EDGE, end = PROFILE_EDGE, top = if (v4) headTall + 14.dp else 0.dp, bottom = 14.dp + dockRoom()),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!v4) item(key = "search", span = { GridItemSpan(maxLineSpan) }) { 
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
        }
        if (v4) {
            var top by remember { mutableStateOf<Float?>(null) }
            GlassSearchHead(tint, gridBackdrop, Modifier.onGloballyPositioned { top = it.positionInRoot().y }) { SearchBarV3.from = top; onOpenSearch() }
        }
        StackTrash(sort, tint)
        DragOverlay(sort, Modifier.fillMaxSize())
    }
}

/** (Kept while a feed is open, so coming back is to the same spot.) */
private val homeSectionsScroll = androidx.compose.foundation.lazy.LazyListState()

/**
 * v4's homescreen: Search at the top, then sections. The first, Your Feeds: a
 * row of buttons in a profile's tab style, your pinned feeds in their order,
 * each with its cover at its start, and a plus that makes another.
 * (Nothing of a stack is read: no posts until a feed is opened.)
 */
@Composable
private fun HomeSections(saved: List<BskyFeedInfo>, tint: Color, onOpenSearch: () -> Unit, onRemoveFeed: (String) -> Unit) {
    val tap = rememberHapticTap()
    // (Home tapped while on it: from its top.)
    LaunchedEffect(Dock.homeFromTop) { if (Dock.homeFromTop > 0) homeSectionsScroll.scrollToItem(0) }
    // Your pinned Bluesky feeds and the ones you made here, in the order
    // they were last dragged into (new ones after those). Those you made
    // show their newest picture, read once a start.
    val coversFlow = LocalOverlays.feedCovers
    val covers = if (coversFlow != null) { val c by coversFlow.collectAsState(); c } else emptyMap()
    val made = LocalData.localFeeds
    LaunchedEffect(made.map { it.uri }) { made.forEach { LocalOverlays.loadFeedCover?.invoke(it.uri, false) } }
    val pinned = (saved.filter { it.pinned } + made.map { BskyFeedInfo(uri = it.uri, displayName = it.name, avatarUrl = covers[it.uri], pinned = true) })
        .distinctBy { it.uri }
        .let { all -> val order = LocalData.homeFeedOrder; all.sortedBy { f -> order.indexOf(f.uri).let { if (it < 0) Int.MAX_VALUE else it } } }
    // (While one is held, the order it's being dragged into.)
    var dragged by remember { mutableStateOf<List<String>?>(null) }
    val feeds = dragged?.mapNotNull { u -> pinned.firstOrNull { it.uri == u } } ?: pinned
    // Dragged into another order as everything is (DragSort): where each
    // button is in the rows they fill, and the one being held follows the
    // finger. The order goes to your Bluesky preferences when it's let go.
    // (Where each is, worked out from the order and their widths as the row
    // lays them out, not read back from it: read back, a move wasn't seen
    // till a frame later, and the next step of the drag undid it.)
    val widths = remember { HashMap<String, Int>() }
    val rowsSize = remember { arrayOf(androidx.compose.ui.geometry.Size.Zero) }
    val orderNow = remember { arrayOf<List<String>>(emptyList()) }
    orderNow[0] = feeds.map { it.uri }
    val gapPx = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx() }
    val tallPx = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
    fun places(): List<Pair<String, androidx.compose.ui.geometry.Rect>> {
        val room = rowsSize[0].width
        var x = 0f; var y = 0f
        return orderNow[0].mapNotNull { uri ->
            val w = widths[uri]?.toFloat() ?: return@mapNotNull null
            if (x > 0f && x + w > room) { x = 0f; y += tallPx + gapPx }
            (uri to androidx.compose.ui.geometry.Rect(x, y, x + w, y + tallPx)).also { x += w + gapPx }
        }
    }
    val sortScope = androidx.compose.runtime.rememberCoroutineScope()
    val sort = remember {
        DragSort(true, places = { places() }, viewport = { rowsSize[0] }, scrollBy = { 0f }, stayPut = {}, scope = sortScope).also { it.overlaid = true }
    }
    // (Buttons of all widths, in rows: it takes the place of whichever one
    // its middle is over, not only once it's near that one's own middle.)
    fun moveOver(from: String, to: String) {
        val order = (dragged ?: pinned.map { it.uri }).toMutableList()
        val at = order.indexOf(to)
        if (at >= 0 && from in order) { order.remove(from); order.add(at, from); dragged = order; orderNow[0] = order }
    }
    sort.place = { key, r ->
        // (Not again till they've been laid out where they are now: by where
        // they were, it went straight back.)
        val over = places().firstOrNull { it.first != key && r.center in it.second }?.first
        if (over != null && key is String) { moveOver(key, over); true } else false
    }
    val gridLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val gridAt = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val backdrop = remember(gridLayer) { GlassBackdrop(gridLayer) { gridAt[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero } }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().onPlaced { gridAt[0] = it }.recordBackdrop(gridLayer, followsGradient = false)) {
            SpaceSky(tint, Modifier.matchParentSize())
            androidx.compose.foundation.lazy.LazyColumn(
                Modifier.fillMaxSize(), state = homeSectionsScroll,
                contentPadding = PaddingValues(top = glassHeadHeight() + 14.dp, bottom = 14.dp + dockRoom())
            ) {
                item(key = "feeds") {
                    Column(Modifier.fillMaxWidth()) {
                        Text("Your Feeds", color = Color.White, fontSize = 17.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.padding(horizontal = PROFILE_EDGE))
                        // (As many rows as they take, not one that scrolls sideways.)
                        // (Laid out here, in rows, by the order as it is now: the buttons
                        // themselves stay where they are in what's composed.)
                        val gap = 8.dp
                        androidx.compose.ui.layout.Layout(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = PROFILE_EDGE, vertical = 8.dp)
                                .onGloballyPositioned { rowsSize[0] = androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()) }
                                .dragSort(
                                    sort, canMove = { it is String && it in widths },
                                    onMove = { from, to -> moveOver(from as String, to as String) },
                                    // (Dropped on the trash: out of your Bluesky feeds.)
                                    onTrash = { key ->
                                        val uri = key as String
                                        dragged?.let(LocalData::saveHomeFeedOrder); dragged = null
                                        val built = LocalData.localFeed(uri)
                                        // (Asked first, whichever it is.)
                                        val name = built?.name ?: pinned.firstOrNull { it.uri == uri }?.displayName.orEmpty()
                                        LocalOverlays.confirm = ConfirmRequest(removeFeedTitle(name), "", "Remove", tint) {
                                            if (built == null) onRemoveFeed(uri) else LocalData.deleteLocalFeed(built.id)
                                        }
                                    },
                                    onDone = {
                                        val held = sort.landing as? String
                                        val order = dragged
                                        dragged = null
                                        if (held != null && order != null) LocalData.saveHomeFeedOrder(order)
                                        if (held != null && order != null && saved.any { it.uri == held }) {
                                            // (Where it goes among all your saved feeds: after
                                            // the pinned one now before it, or before the first.)
                                            val all = saved.map { it.uri }
                                            val from = all.indexOf(held)
                                            val rest = all.filter { it != held }
                                            val ours = order.filter { u -> saved.any { it.uri == u } }
                                            val k = ours.indexOf(held)
                                            val to = if (k == 0) ours.getOrNull(1)?.let { rest.indexOf(it) } ?: 0 else rest.indexOf(ours[k - 1]) + 1
                                            if (from >= 0 && to >= 0 && from != to) LocalOverlays.moveFeed?.invoke(from, to)
                                        }
                                    }
                                ),
                            content = {
                            // (The profile's tab buttons' own look, each its own button,
                            // all one height: the cover a square at the start, to its edges.)
                            val tall = 40.dp
                            val shape = RoundedCornerShape(20.dp)
                            pinned.forEach { feed ->
                                androidx.compose.runtime.key(feed.uri) { Row(
                                    Modifier.layoutId(feed.uri)
                                        .dragSorted(sort, feed.uri, Modifier)
                                        .height(tall).glassPanel(true, tint = tint.copy(alpha = 0.4f), shape = shape).clip(shape)
                                        .clickable { tap(); LocalOverlays.openFeedStack?.invoke(feed.uri) },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.size(tall).background(Color.White.copy(alpha = 0.06f))) {
                                        feed.avatarUrl?.takeIf { it.isNotBlank() }?.let {
                                            coil3.compose.AsyncImage(model = it, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        }
                                    }
                                    com.mediaviewer.ui.theme.PlainText(feed.displayName.ifBlank { "Feed" }, color = Color.White, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 10.dp, end = 14.dp))
                                } }
                            }

                            // (A square, as tall as they are.)
                            Box(
                                Modifier.layoutId("+").size(tall).glassPanel(true, tint = tint.copy(alpha = 0.4f), shape = shape)
                                    .clickable { tap(); LocalOverlays.feedBuilder = com.mediaviewer.util.LocalFeed() },
                                contentAlignment = Alignment.Center
                            ) { Icon(androidx.compose.material.icons.Icons.Default.Add, contentDescription = com.mediaviewer.i18n.tr("New Feed"), tint = Color.White, modifier = Modifier.size(18.dp)) }
                            }
                        ) { measurables, c ->
                            val g = gap.roundToPx()
                            val loose = c.copy(minWidth = 0, minHeight = 0)
                            val byId = measurables.associate { it.layoutId as String to it.measure(loose) }
                            // (Read here, so a new order is laid out at once.)
                            val order = (dragged ?: pinned.map { it.uri }).filter { it in byId } + "+"
                            var x = 0; var y = 0; var rowH = 0
                            val at = HashMap<String, androidx.compose.ui.unit.IntOffset>()
                            order.forEach { id ->
                                val p = byId[id] ?: return@forEach
                                if (x > 0 && x + p.width > c.maxWidth) { x = 0; y += rowH + g; rowH = 0 }
                                at[id] = androidx.compose.ui.unit.IntOffset(x, y)
                                widths[id] = p.width
                                x += p.width + g; rowH = maxOf(rowH, p.height)
                            }
                            layout(c.maxWidth, y + rowH) { at.forEach { (id, o) -> byId[id]?.place(o) } }
                        }
                    }
                }
            }
        }
        var top by remember { mutableStateOf<Float?>(null) }
        GlassSearchHead(tint, backdrop, Modifier.onGloballyPositioned { top = it.positionInRoot().y }) { SearchBarV3.from = top; onOpenSearch() }
        // (While one's held: the trash above the dock, and the one in hand over it.)
        StackTrash(sort, tint)
        DragOverlay(sort, Modifier.fillMaxSize())
    }
}

/** While one of [sort]'s things is held: the trash, right above the dock's
 *  Create, as wide as it. */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.StackTrash(sort: DragSort, tint: Color) = AnimatedVisibility(
    sort.held != null || (sort.landing != null && sort.overTrash),
    // (v4: the page runs on under the dock, so it stands on the dock's top.)
    Modifier.align(Alignment.BottomCenter).padding(bottom = dockRoom()).then(if (com.mediaviewer.util.UiToggles.v4Ui) Modifier else Modifier.fillMaxWidth(0.2f)),
    enter = slideInVertically(motion()) { it } + fadeIn(motion()), exit = slideOutVertically(motion()) { it } + fadeOut(motion())
) {
    val gulp by animateFloatAsState(if (sort.overTrash) 1.35f else 1f, Motion.bounce(), label = "trashGulp")
    val fill by animateColorAsState(v3Cell(sort.overTrash, tint), motion(), label = "trash")
    // (v4: glass with the one corner, a little above the dock, filled more
    // with the color while something's over it.)
    val v4 = com.mediaviewer.util.UiToggles.v4Ui
    val shape = RoundedCornerShape(12.dp)
    // (v4: a button of glass, as tall as the dock and as wide, in the middle
    // over it: filled with the color while something's over it.)
    Box(
        (if (v4) Modifier.padding(bottom = 12.dp).size(Dock.HEIGHT) else Modifier.fillMaxWidth().height(Dock.HEIGHT)).onGloballyPositioned { sort.trash = it.boundsInRoot() }
            .then(if (v4) Modifier.glassPanel(true, tint = if (sort.overTrash) tint else tint.copy(alpha = 0.4f), shape = shape) else Modifier.background(fill).border(1.dp, v3Fill(tint))),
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
                key = "feed:$uri", name = name, shape = StackShape.ICONS, cards = cards,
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
            load = { KeepFresh(uri) { LocalOverlays.loadFeedStack?.invoke(uri, false) } },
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
        modifier.fillMaxWidth().v3Surface(tint).clickable { tap(); onClick() }
            .drawBehind { val line = 1.dp.toPx(); drawRect(v3Fill(tint), Offset(0f, size.height - line), Size(size.width, line)) }
            .padding(top = rememberTopCutoutClearance()).height(44.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text("Search", color = Color.White, fontSize = 15.sp, maxLines = 1)
    }
}

/** v4's homescreen top: one glass bar from edge to edge and from the
 *  screen's very top, with Stellar's users at its left and who's online at
 *  its right beside the camera (once the AppView has told them), and Search
 *  under them. */
@Composable
private fun GlassSearchHead(tint: Color, backdrop: GlassBackdrop, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val band = glassHeadBand()
    val fill = v3Fill(tint)
    val users = StellarCounts.users
    val online = StellarCounts.online
    // One glass bar from the screen's very top: the counts either side of the
    // camera, then Search under them.
    Box(modifier.fillMaxWidth().height(band + GLASS_SEARCH)) {
        // (Its light is along its bottom, where the stacks pass: its top is the screen's edge.)
        androidx.compose.runtime.CompositionLocalProvider(LocalGlassLight provides GlassLight.BOTTOM) {
            Box(Modifier.matchParentSize().liquidGlass(backdrop, fill, edges = GlassEdges.TOP_AND_BOTTOM))
        }
        // (A line in the color under it.)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(fill))
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(band), verticalAlignment = Alignment.CenterVertically) {
                // (There from the start, the number spinning in its place till it's in.)
                @Composable
                fun Count(n: Int?, word: String) {
                    if (n != null) com.mediaviewer.ui.theme.PlainText(grouped(n), color = Color.White, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1)
                    else com.mediaviewer.ui.theme.CircularProgressIndicator(Modifier.size(12.dp), color = Color.White, strokeWidth = 1.5.dp)
                    androidx.compose.foundation.layout.Spacer(Modifier.size(4.dp))
                    Text(word, color = Color.White, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1)
                }
                // (Each in the middle of its side, between the screen's edge and the camera.)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Group, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    androidx.compose.foundation.layout.Spacer(Modifier.size(5.dp))
                    Count(users, "users")
                }
                androidx.compose.foundation.layout.Spacer(Modifier.width(CAMERA_ROOM))
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(ONLINE_GREEN, com.mediaviewer.ui.theme.TrueCircleShape))
                    androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
                    Count(online, "online")
                }
            }
            Row(
                Modifier.fillMaxWidth().height(GLASS_SEARCH).clickable { tap(); onClick() }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Text("Search", color = Color.White, fontSize = 15.sp, maxLines = 1)
            }
        }
    }
}

private val GLASS_SEARCH = 44.dp
/** About as wide as what's in the middle of a phone's top: an iPhone's
 *  Dynamic Island (about 125 wide, with room either side), else a camera. */
private val CAMERA_ROOM: Dp get() = if (com.mediaviewer.platform.currentPlatform == com.mediaviewer.platform.PlatformKind.IOS) 140.dp else 40.dp
private val ONLINE_GREEN = Color(0xFF3DDC84)

/** The camera's row: room for the counts even where there's no camera. */
@Composable
private fun glassHeadBand(): Dp = maxOf(rememberTopCutoutClearance(), 30.dp)

@Composable
private fun glassHeadHeight(): Dp = glassHeadBand() + GLASS_SEARCH

/** 12481 → "12,481". */
internal fun grouped(n: Int): String = n.toString().reversed().chunked(3).joinToString(",").reversed()

/** How many people have used Stellar, and how many have it open now: from
 *  the AppView, null until it's said. */
object StellarCounts {
    var users by mutableStateOf<Int?>(null)
    var online by mutableStateOf<Int?>(null)
}

/** Out over the [edge] a list keeps at its sides, to the screen's own. */
private fun Modifier.reachEdges(edge: Dp): Modifier = layout { measurable, constraints ->
    val by = edge.roundToPx()
    val bar = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * by, maxWidth = constraints.maxWidth + 2 * by))
    layout(constraints.maxWidth, bar.height) { bar.place(-by, 0) }
}
