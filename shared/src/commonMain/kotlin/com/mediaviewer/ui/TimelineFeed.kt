package com.mediaviewer.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.model.MediaItem
import com.mediaviewer.model.QuotedPost
import com.mediaviewer.ui.theme.CircularProgressIndicator
import com.mediaviewer.ui.theme.DimGray
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.background
import com.mediaviewer.util.rememberHapticTap

/*
 * v4: a profile's Timeline sub-tab. Its posts one under the other, the way
 * Bluesky lists them (social-app's PostFeedItem): the picture of whoever
 * posted it at the start, then their name, handle and how long ago, the
 * words, the pictures and the buttons under it all. Each post is the bars'
 * shade, see-through, with a line in its author's color under it.
 * (Not the Timeline mode, which shows one post at a time.)
 */

/** How big a poster's picture is, and the room beside it. */
private val AVATAR = 42.dp
private val AVATAR_GAP = 10.dp
/** Words longer than this many lines are cut short in the list. */
private const val MAX_LINES = 25

/** What a post's buttons in the Timeline sub-tab do, to the post they're on
 *  (set by LocalOverlayHost, see LocalOverlays.timelineActions). */
class TimelineFeedActions(
    val like: (MediaItem) -> Unit, val repost: (MediaItem) -> Unit, val quote: (MediaItem) -> Unit,
    val save: (MediaItem) -> Unit, val share: (MediaItem) -> Unit, val download: (MediaItem) -> Unit,
    val addToList: (MediaItem) -> Unit, val report: (MediaItem) -> Unit, val block: (MediaItem) -> Unit,
    val delete: (MediaItem) -> Unit, val selfDid: () -> String,
    val openProfile: (com.mediaviewer.model.AuthorInfo) -> Unit = {},
    /** Show more (true) or less like this, and whether the feed can be told. */
    val moreLike: (MediaItem, Boolean) -> Unit = { _, _ -> }, val feedback: () -> Boolean = { false },
    /** Follows (or unfollows) the post's author. */
    val follow: (MediaItem) -> Unit = {}
)

internal fun LazyListScope.postsTimelineRows(
    items: List<MediaItem>, loading: Boolean, tint: Color,
    onTapItem: (List<MediaItem>, Int) -> Unit, onLoadMore: () -> Unit,
    /** Landscape: no wider than this, the rest beside them empty. */
    wide: Boolean = false
) {
    itemsIndexed(items, key = { i, item -> "timeline_${item.id}_$i" }) { i, item ->
        if (!loading && i >= items.size - 4) LaunchedEffect(i, items.size) { onLoadMore() }
        // (Whoever they're by, asked for together: a repost's poster isn't one
        // whose color anything else had asked for, so it stayed black.)
        if (i == 0) LaunchedEffect(items) { ProfileColorStore.learnBanners(items.map { it.author.did to it.author.avatarUrl }) }
        if (wide) Box(Modifier.fillMaxWidth()) {
            Box(Modifier.widthIn(max = com.mediaviewer.util.UiToggles.timelineWidthDp.dp)) { TimelineFeedPost(item, tint, onOpen = { onTapItem(items, i) }) }
        } else TimelineFeedPost(item, tint, onOpen = { onTapItem(items, i) })
    }
    if (loading && items.isNotEmpty()) item(key = "timeline_loading_more") {
        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TimelineFeedPost(item: MediaItem, pageTint: Color, onOpen: () -> Unit) {
    val tap = rememberHapticTap()
    val author = item.author
    // (Their own color, on a post of theirs in somebody else's Likes.)
    val tint = if (author.did.isNotBlank()) rememberAuthorProfileTint(author.did, author.avatarUrl) else pageTint
    val fill = v3Fill(tint)
    // (The profile being edited: out of reach.)
    val edited = LocalPageEdited.current
    // (Behind it, its author's own page: their shade and stars, in place of
    // the page's, as their profile has them. Then the line in their color.)
    // (Not under v4's dock, though: its glass is over your own page, so their
    // shade stops at its top and yours goes on under it.)
    val dockTop = with(androidx.compose.ui.platform.LocalDensity.current) {
        val room = dockRoom().toPx()
        if (room <= 0f) Float.MAX_VALUE else androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height - room
    }
    // (Watched while it's drawn: scrolled, the cut moves with it.)
    val rowTop = androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxWidth().then(if (dockTop == Float.MAX_VALUE) Modifier else Modifier.onGloballyPositioned { rowTop.floatValue = it.positionInRoot().y })) {
    SpaceSky(tint, fixed = !com.mediaviewer.ui.theme.Motion.still, modifier = Modifier.matchParentSize().drawWithContent {
        val stop = dockTop - rowTop.floatValue
        if (stop >= size.height) drawContent()
        else if (stop > 0f) clipRect(0f, 0f, size.width, stop) { this@drawWithContent.drawContent() }
    })
    Column(
        Modifier.fillMaxWidth()
            .offWhileEdited(edited)
            // (All of it grows out of a stack's card, from where its first
            // picture, or its words, is: see StackFlight.WHOLE_ROWS.)
            .then(if (StackFlight.WHOLE_ROWS) Modifier.flightTile(item.id, opensPost = false, whole = true, focus = { row ->
                StackFlight.onPage.firstOrNull { it.id == item.id && !it.whole && it.picture() == 0 }?.at?.takeIf { it.isAttached }?.let { row.localBoundingBoxOf(it) }
            }) else Modifier)
            // (Held, it opens too: as soon as it's held, with no ripple
            // spreading over it first.)
            .combinedClickable(interactionSource = null, indication = null, onLongClick = { tap(); onOpen() }) { tap(); onOpen() }
            .padding(start = PROFILE_EDGE + 6.dp, end = PROFILE_EDGE + 9.dp, top = 8.dp)
    ) {
        // Who reposted it, over the post (as Bluesky's reason line).
        item.sentByAuthor?.takeIf { item.sentByIsRepost }?.let { by ->
            Row(Modifier.padding(start = AVATAR + AVATAR_GAP, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Repeat, contentDescription = null, tint = DimGray, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reposted by", color = DimGray, fontSize = 12.sp, maxLines = 1)
                Spacer(Modifier.width(4.dp))
                PlainText(by.displayName.ifBlank { by.handle }, color = DimGray, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // (Their picture or name: their profile.)
        val toProfile = Modifier.clickable(enabled = author.did.isNotBlank() && !edited) { tap(); LocalOverlays.timelineActions?.openProfile?.invoke(author) }
        Row {
            Box(Modifier.size(AVATAR)) {
                if (author.avatarUrl != null) IconPicture(author.did, author.avatarUrl, Modifier.size(AVATAR).clip(iconShape(author.did)).then(toProfile))
                else Box(Modifier.size(AVATAR).clip(iconShape(author.did)).background(Color.Black).then(toProfile))
                // Someone you don't follow: a small plus at the picture's corner
                // follows them. (Its own 26dp to tap, over the picture's corner
                // and past it; the rest of the picture still opens the profile.)
                val act = LocalOverlays.timelineActions
                if (act != null && !author.isFollowing && author.did.isNotBlank() && author.did != act.selfDid() && !edited) Box(
                    Modifier.align(Alignment.BottomEnd).offset(8.dp, 8.dp).size(26.dp)
                        .clickable(interactionSource = null, indication = null) { tap(); act.follow(item) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.size(17.dp).clip(com.mediaviewer.ui.theme.TrueCircleShape).background(fill)
                            .border(1.5.dp, v3Bar(tint), com.mediaviewer.ui.theme.TrueCircleShape),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.Add, contentDescription = com.mediaviewer.i18n.tr("Follow"), tint = Color.White, modifier = Modifier.size(12.dp)) }
                }
            }
            Spacer(Modifier.width(AVATAR_GAP))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NameAndHandle(Modifier.weight(1f, fill = false).then(toProfile), gap = 4.dp) {
                        PlainText(author.displayName.ifBlank { author.handle }, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (author.handle.isNotBlank()) PlainText("@${author.handle}", color = DimGray, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val ago = item.createdAt?.let { com.mediaviewer.util.formatRelativeTime(it) }.orEmpty()
                    if (ago.isNotEmpty()) PlainText(" · $ago", color = DimGray, fontSize = 15.sp, maxLines = 1)
                }
                // (A post of only words doesn't fly: its words here aren't laid
                // out as its card in the Timeline is, so on the way they had to
                // be filled in behind, and it flashed. It opens as a page does.)
                // (A stack's card still lands on them: opening a stack, every
                // post on screen flies to its place.)
                val wordsLand = item.isTextOnly && item.quoted == null
                if (item.text.isNotBlank()) DmMessageText(
                    item.text, item.facets, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp,
                    modifier = Modifier.padding(top = 2.dp).then(if (wordsLand) Modifier.flightTile(item.id, words = true, opensPost = false) else Modifier),
                    maxLines = MAX_LINES, overflow = TextOverflow.Ellipsis, links = fill
                )
                TimelineFeedMedia(item, fill)
                item.quoted?.let { TimelineFeedQuote(it, fill) }
                TimelineFeedButtons(item, tint, onReply = onOpen)
            }
        }
    }
    }
    // (The line in their color, between this post and the next.)
    Box(Modifier.fillMaxWidth().height(1.dp).background(fill))
}

/** A post's pictures as Bluesky lays them out: one at its own shape (within
 *  reason), two side by side, three as one tall and two stacked, four in a
 *  square. Each has the one corner and a line in the color around it. */
@Composable
private fun TimelineFeedMedia(item: MediaItem, fill: Color) {
    if (item.isTextOnly || item.quoted != null && item.mediaGroup.isEmpty()) return
    val pictures = item.mediaGroup.map { it.thumbUrl.ifBlank { it.mediaUrl } }.filter { it.isNotBlank() }
        .ifEmpty { listOf(item.thumbUrl.ifBlank { item.mediaUrl }).filter { it.isNotBlank() } }
    if (pictures.isEmpty()) return
    val gap = 4.dp
    val shape = RoundedCornerShape(12.dp)
    // (Opened, each of its pictures flies to its own place in the Timeline, as
    // a tile of Media does: see StackFlight.)
    // (Each picture flies to its own place: StackFlight matches them by number.)
    @Composable
    fun Picture(url: String, modifier: Modifier) = Box(
        // (Nothing behind it: a picture that's see-through shows the page, as it does everywhere else.)
        modifier.flightTile(item.id, corner = 12.dp) { pictures.indexOf(url).coerceAtLeast(0) }.clip(shape)
    ) {
        SoonPicture(url)
        if (item.isVideo) Box(Modifier.align(Alignment.Center).size(44.dp).clip(com.mediaviewer.ui.theme.CircleShape).background(fill), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
    }
    Box(Modifier.padding(top = 8.dp, bottom = 2.dp).fillMaxWidth()) {
        when (pictures.size) {
            1 -> {
                // (A tall one no taller than 4:5, as Bluesky has it.)
                val ratio = (item.mediaGroup.firstOrNull()?.aspectRatio ?: item.aspectRatio ?: 1f).coerceIn(0.8f, 2f)
                Picture(pictures[0], Modifier.fillMaxWidth().aspectRatio(ratio))
            }
            2 -> Row(Modifier.fillMaxWidth().aspectRatio(2f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                pictures.take(2).forEach { Picture(it, Modifier.weight(1f).fillMaxHeight()) }
            }
            3 -> Row(Modifier.fillMaxWidth().aspectRatio(1.5f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Picture(pictures[0], Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Picture(pictures[1], Modifier.weight(1f).fillMaxWidth())
                    Picture(pictures[2], Modifier.weight(1f).fillMaxWidth())
                }
            }
            // 5 or more (Bluesky's gallery posts): a row of them to swipe
            // through, as Bluesky has it: 200dp tall (260 on a bigger screen),
            // each as wide as its shape, held between 2:3 and 3:2, 8dp apart.
            in 5..Int.MAX_VALUE -> {
                val tall = if (com.mediaviewer.ui.compat.rememberScreenSizeDp().width >= 600) 260.dp else 200.dp
                // (Out to both edges of the screen, the first one starting
                // where the words do, so none is cut off short of them.)
                val left = PROFILE_EDGE + 6.dp + AVATAR + AVATAR_GAP
                val right = PROFILE_EDGE + 9.dp
                Row(
                    Modifier.fillMaxWidth().layout { m, c ->
                        val l = left.roundToPx(); val r = right.roundToPx()
                        val p = m.measure(c.copy(minWidth = c.maxWidth + l + r, maxWidth = c.maxWidth + l + r))
                        layout(c.maxWidth, p.height) { p.place(-l, 0) }
                    }.horizontalScroll(rememberScrollState()).padding(start = left, end = right),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pictures.forEachIndexed { i, url ->
                        val ratio = (item.mediaGroup.getOrNull(i)?.aspectRatio ?: 1f).takeIf { it.isFinite() && it > 0f }?.coerceIn(2f / 3f, 1.5f) ?: 1f
                        Picture(url, Modifier.height(tall).width(tall * ratio))
                    }
                }
            }
            else -> Column(Modifier.fillMaxWidth().aspectRatio(1.5f), verticalArrangement = Arrangement.spacedBy(gap)) {
                for (row in 0..1) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Picture(pictures[row * 2], Modifier.weight(1f).fillMaxHeight())
                    Picture(pictures[row * 2 + 1], Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

/** The post a quote quotes: black, with a line in the color around it. */
@Composable
private fun TimelineFeedQuote(quoted: QuotedPost, fill: Color) {
    val shape = RoundedCornerShape(12.dp)
    // (Filled with its own poster's color, not black.)
    val theirs = if (quoted.author.did.isNotBlank()) v3Fill(rememberAuthorProfileTint(quoted.author.did, quoted.author.avatarUrl)) else fill
    Column(
        Modifier.padding(top = 8.dp, bottom = 2.dp).fillMaxWidth().clip(shape).background(theirs).padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconPicture(quoted.author.did, quoted.author.avatarUrl, Modifier.size(18.dp).clip(iconShape(quoted.author.did)).background(Color.Black))
            Spacer(Modifier.width(6.dp))
            NameAndHandle(gap = 4.dp) {
                PlainText(quoted.author.displayName.ifBlank { quoted.author.handle }, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (quoted.author.handle.isNotBlank()) PlainText("@${quoted.author.handle}", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (quoted.text.isNotBlank()) PlainText(quoted.text, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        val picture = quoted.thumbUrl.ifBlank { quoted.mediaUrl }
        if (picture.isNotBlank()) Box(Modifier.padding(top = 8.dp).fillMaxWidth().aspectRatio((quoted.aspectRatio ?: 1.5f).coerceIn(0.75f, 2f)).clip(shape)) {
            SoonPicture(picture)
        }
    }
}

/** Bluesky's row: Reply, Repost and Like at the start (320dp at most
 *  between them), Save, Share and More at the end, with Stellar's own icons.
 *  What's on is in the color on a white cell. Repost held: Quote. */
@Composable
private fun TimelineFeedButtons(item: MediaItem, tint: Color, onReply: () -> Unit) {
    val act = LocalOverlays.timelineActions
    val blocked = item.authorBlocksViewer
    Row(Modifier.padding(top = 4.dp, bottom = 4.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).widthIn(max = 320.dp)) {
            TimelineFeedButton(Icons.Outlined.ChatBubbleOutline, "Reply", item.replyCount, false, tint, Modifier.weight(1f)) {
                // (Opened with its comments up and the box ready.)
                LocalOverlays.commentOnOpen = item.id
                onReply()
            }
            // (Each with the move its button has in the Timeline: see PostButtonIcon.)
            TimelineFeedButton(
                Icons.Default.Repeat, "Repost", item.repostCount, item.isReposted || item.isQuoteReposted, tint, Modifier.weight(1f), enabled = !blocked,
                onLongClick = { act?.quote?.invoke(item) }, move = ButtonMove.TURN
            ) { act?.repost?.invoke(item) }
            TimelineFeedButton(Icons.Outlined.FavoriteBorder, "Like", item.likeCount, item.isLiked, tint, Modifier.weight(1f), enabled = !blocked, move = ButtonMove.SPIN, onIcon = Icons.Filled.Favorite) { act?.like?.invoke(item) }
        }
        TimelineFeedButton(Icons.Outlined.BookmarkBorder, "Save", 0, item.isBookmarked, tint, move = ButtonMove.RISE, onIcon = Icons.Filled.Bookmark) { act?.save?.invoke(item) }
        TimelineFeedButton(Icons.Default.Send, "Share", 0, false, tint, move = ButtonMove.FLIP) { act?.share?.invoke(item) }
        TimelineFeedMore(item, tint, act)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TimelineFeedButton(
    icon: ImageVector, label: String, count: Int, on: Boolean, tint: Color, modifier: Modifier = Modifier,
    enabled: Boolean = true, onLongClick: (() -> Unit)? = null,
    /** Its move when pressed, as the Timeline's own button has it (null: none). */
    move: ButtonMove? = null, onIcon: ImageVector = icon,
    onClick: () -> Unit
) {
    val tap = rememberHapticTap()
    var presses by remember { mutableStateOf(0) }
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp))
                .combinedClickable(enabled = enabled, onLongClick = onLongClick?.let { { tap(); it() } }) { tap(); if (move == ButtonMove.FLIP) presses++; onClick() }
                .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (move != null) {
                // (The Timeline's own icon and move, drawn at this row's size.)
                Box(Modifier.size(24.dp).graphicsLayer { scaleX = 24f / 28f; scaleY = 24f / 28f }.wrapContentSize(unbounded = true)) {
                    Box(Modifier.size(28.dp)) {
                        PostButtonIcon(move, icon, on, v3Fill(tint), label, LocalOverlays.reducedAnimations, onIcon, presses)
                    }
                }
            } else Box((if (on) Modifier.v3LitCell(tint) else Modifier).padding(3.dp)) {
                Icon(icon, contentDescription = com.mediaviewer.i18n.tr(label), tint = if (on) v3LitIcon(tint) else Color.White, modifier = Modifier.size(18.dp))
            }
            if (count > 0) {
                Spacer(Modifier.width(4.dp))
                PlainText(compactNumber(count), color = DimGray, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

/** More: what Stellar's More has for a post, in a list that drops down from
 *  it (as Sort's does). */
@Composable
private fun TimelineFeedMore(item: MediaItem, tint: Color, act: TimelineFeedActions?) {
    val tap = rememberHapticTap()
    var open by remember { mutableStateOf(false) }
    // (Delete is two taps, as in the Timeline's More: the first asks.)
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(open) { if (!open) confirmDelete = false }
    val own = act != null && item.author.did == act.selfDid()
    // (Label, icon, keeps the list open, what it does.)
    val choices = buildList<Pair<Triple<String, ImageVector, Boolean>, () -> Unit>> {
        // (First, as in the Timeline's More. Dimmed where the feed can't be
        // told, and it says so.)
        add(Triple("Show more like this", Icons.Default.ThumbUp, false) to { act?.moreLike?.invoke(item, true); Unit })
        add(Triple("Show less like this", Icons.Default.ThumbDown, false) to { act?.moreLike?.invoke(item, false); Unit })
        add(Triple("Download", Icons.Default.Download, false) to { act?.download?.invoke(item); Unit })
        if (!own) {
            add(Triple("Add To", Icons.Filled.PlaylistAdd, false) to { act?.addToList?.invoke(item); Unit })
            add(Triple("Report", Icons.Default.Flag, false) to { act?.report?.invoke(item); Unit })
            add(Triple("Block", Icons.Default.Block, false) to { act?.block?.invoke(item); Unit })
        } else add(Triple(if (confirmDelete) "Tap again to delete" else "Delete", if (confirmDelete) Icons.Default.DeleteForever else Icons.Default.Delete, !confirmDelete) to {
            if (confirmDelete) act?.delete?.invoke(item) else confirmDelete = true
        })
    }
    val place = remember {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize) =
                androidx.compose.ui.unit.IntOffset((anchorBounds.right - popupContentSize.width).coerceAtLeast(0),
                    if (anchorBounds.bottom + popupContentSize.height <= windowSize.height) anchorBounds.bottom else (anchorBounds.top - popupContentSize.height).coerceAtLeast(0))
        }
    }
    Box {
        TimelineFeedButton(Icons.Default.Menu, "More", 0, open, tint) { open = !open }
        if (open) androidx.compose.ui.window.Popup(place, onDismissRequest = { open = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
            val canTellHere = act?.feedback?.invoke() == true
            // (v4's dropdown: glass, its choices coming out one by one.)
            if (com.mediaviewer.util.UiToggles.v4Ui) DropList(
                choices.map { (what, _) -> DropItem(what.first, what.second, dim = !canTellHere && (what.first == "Show more like this" || what.first == "Show less like this")) }, null, tint
            ) { i -> val (what, run) = choices[i]; if (!what.third) open = false; run() }
            else Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max).v3Surface(tint).border(1.dp, v3Fill(tint))) {
                val canTell = act?.feedback?.invoke() == true
                choices.forEach { (what, run) ->
                    val (label, icon, stays) = what
                    val dim = !canTell && (label == "Show more like this" || label == "Show less like this")
                    Row(
                        Modifier.fillMaxWidth().height(44.dp).background(v3Bar(tint)).border(0.5.dp, v3Fill(tint))
                            .clickable { tap(); if (!stays) open = false; run() }.padding(start = 14.dp, end = 18.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = if (dim) 0.4f else 1f), modifier = Modifier.size(18.dp))
                        Text(label, color = Color.White.copy(alpha = if (dim) 0.4f else 1f), fontSize = 14.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** 1234 as "1.2K", as Bluesky writes its counts. */
private fun compactNumber(n: Int): String = when {
    n >= 1_000_000 -> "${n / 100_000 / 10.0}M".replace(".0M", "M")
    n >= 1_000 -> "${n / 100 / 10.0}K".replace(".0K", "K")
    else -> n.toString()
}
