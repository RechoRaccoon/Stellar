package com.mediaviewer.ui

import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

internal fun LazyListScope.postsTimelineRows(
    items: List<MediaItem>, loading: Boolean, tint: Color,
    onTapItem: (List<MediaItem>, Int) -> Unit, onLoadMore: () -> Unit,
    onLike: (MediaItem) -> Unit, onRepost: (MediaItem) -> Unit
) {
    itemsIndexed(items, key = { i, item -> "timeline_${item.id}_$i" }) { i, item ->
        if (!loading && i >= items.size - 4) LaunchedEffect(i, items.size) { onLoadMore() }
        TimelineFeedPost(item, tint, onOpen = { onTapItem(items, i) }, onLike = { onLike(item) }, onRepost = { onRepost(item) })
    }
    if (loading && items.isNotEmpty()) item(key = "timeline_loading_more") {
        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
        }
    }
}

@Composable
private fun TimelineFeedPost(item: MediaItem, pageTint: Color, onOpen: () -> Unit, onLike: () -> Unit, onRepost: () -> Unit) {
    val tap = rememberHapticTap()
    val author = item.author
    // (Their own color, on a post of theirs in somebody else's Likes.)
    val tint = if (author.did.isNotBlank()) rememberAuthorProfileTint(author.did, author.avatarUrl) else pageTint
    val fill = v3Fill(tint)
    Column(
        Modifier.fillMaxWidth().v3Surface(tint)
            .clickable { tap(); onOpen() }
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
        Row {
            if (author.avatarUrl != null) IconPicture(author.did, author.avatarUrl, Modifier.size(AVATAR).clip(iconShape(author.did)))
            else Box(Modifier.size(AVATAR).clip(iconShape(author.did)).background(Color.Black))
            Spacer(Modifier.width(AVATAR_GAP))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NameAndHandle(Modifier.weight(1f, fill = false), gap = 4.dp) {
                        PlainText(author.displayName.ifBlank { author.handle }, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (author.handle.isNotBlank()) PlainText("@${author.handle}", color = DimGray, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val ago = item.createdAt?.let { com.mediaviewer.util.formatRelativeTime(it) }.orEmpty()
                    if (ago.isNotEmpty()) PlainText(" · $ago", color = DimGray, fontSize = 15.sp, maxLines = 1)
                }
                if (item.text.isNotBlank()) DmMessageText(
                    item.text, item.facets, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp,
                    modifier = Modifier.padding(top = 2.dp), maxLines = MAX_LINES, overflow = TextOverflow.Ellipsis
                )
                TimelineFeedMedia(item, fill)
                item.quoted?.let { TimelineFeedQuote(it, fill) }
                TimelineFeedButtons(item, tint, onReply = onOpen, onLike = onLike, onRepost = onRepost)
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
    @Composable
    fun Picture(url: String, modifier: Modifier) = Box(modifier.clip(shape).background(Color.Black).border(1.dp, fill, shape)) {
        SoonPicture(url)
        if (item.isVideo) Box(Modifier.align(Alignment.Center).size(44.dp).clip(com.mediaviewer.ui.theme.CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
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
    Column(
        Modifier.padding(top = 8.dp, bottom = 2.dp).fillMaxWidth().clip(shape).background(v3Bar(fill)).border(1.dp, fill, shape).padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconPicture(quoted.author.did, quoted.author.avatarUrl, Modifier.size(18.dp).clip(iconShape(quoted.author.did)).background(Color.Black))
            Spacer(Modifier.width(6.dp))
            NameAndHandle(gap = 4.dp) {
                PlainText(quoted.author.displayName.ifBlank { quoted.author.handle }, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (quoted.author.handle.isNotBlank()) PlainText("@${quoted.author.handle}", color = DimGray, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (quoted.text.isNotBlank()) PlainText(quoted.text, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        val picture = quoted.thumbUrl.ifBlank { quoted.mediaUrl }
        if (picture.isNotBlank()) Box(Modifier.padding(top = 8.dp).fillMaxWidth().aspectRatio((quoted.aspectRatio ?: 1.5f).coerceIn(0.75f, 2f)).clip(shape).background(Color.Black)) {
            SoonPicture(picture)
        }
    }
}

/** Reply, Repost and Like, as wide as Bluesky has them (320dp at most).
 *  What's on is in the color on a white cell. */
@Composable
private fun TimelineFeedButtons(item: MediaItem, tint: Color, onReply: () -> Unit, onLike: () -> Unit, onRepost: () -> Unit) {
    Row(Modifier.padding(top = 4.dp, bottom = 4.dp).widthIn(max = 320.dp).fillMaxWidth()) {
        TimelineFeedButton(Icons.Outlined.ChatBubbleOutline, "Reply", item.replyCount, false, tint, Modifier.weight(1f), onReply)
        TimelineFeedButton(Icons.Default.Repeat, "Repost", item.repostCount, item.isReposted || item.isQuoteReposted, tint, Modifier.weight(1f), onRepost)
        TimelineFeedButton(if (item.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, "Like", item.likeCount, item.isLiked, tint, Modifier.weight(1f), onLike)
    }
}

@Composable
private fun TimelineFeedButton(icon: ImageVector, label: String, count: Int, on: Boolean, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable { tap(); onClick() }.padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box((if (on) Modifier.v3LitCell(tint) else Modifier).padding(3.dp)) {
                Icon(icon, contentDescription = com.mediaviewer.i18n.tr(label), tint = if (on) v3LitIcon(tint) else Color.White, modifier = Modifier.size(18.dp))
            }
            if (count > 0) {
                Spacer(Modifier.width(4.dp))
                PlainText(compactNumber(count), color = DimGray, fontSize = 13.sp, maxLines = 1)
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
