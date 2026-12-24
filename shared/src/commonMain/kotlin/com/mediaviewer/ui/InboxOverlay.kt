package com.mediaviewer.ui

import com.mediaviewer.ui.theme.motion
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material.icons.filled.KeyboardArrowDown
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.theme.AvatarShape
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.ViewList
import com.mediaviewer.ui.theme.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.network.ModAction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.ui.theme.DimGray
import com.mediaviewer.ui.theme.OledBlack
import com.mediaviewer.util.isoFromMillis
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.MainViewModel

/**
 * The Hub's Inbox: your Bluesky notifications — likes, reposts, follows,
 * replies, mentions, quotes… (DMs live in the DM list instead). Grouped the
 * way Bluesky groups them ("Sam and 3 others liked your post"), each card
 * wearing the profile colors of whoever it's from, unread ones lit up. Its
 * tabs are Bluesky's, and one for what Stellar itself has to say, which is in
 * All as well.
 */
@Composable
fun InboxOverlay(
    tab: MainViewModel.InboxTab,
    onTab: (MainViewModel.InboxTab) -> Unit,
    /** That tab's. */
    items: List<MainViewModel.InboxItem>,
    loading: Boolean,
    /** There are no older ones. */
    ended: Boolean,
    liquidGlass: Boolean,
    selfAvatarUrl: String?,
    onLoadMore: () -> Unit,
    onOpenPost: (String) -> Unit,
    onOpenProfile: (AuthorInfo) -> Unit,
    onClose: () -> Unit
) {
    val tap = rememberHapticTap()
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    val profileTint = rememberSelfTint(selfAvatarUrl, NeutralGlassTint)
    BackHandler(onBack = onClose)
    // Being asked to be an admin or a trusted tagger, and what was done about
    // this account: only its own signed question to the AppView says so.
    val stellar = tab == MainViewModel.InboxTab.ALL || tab == MainViewModel.InboxTab.STELLAR
    val invite = com.mediaviewer.util.Moderation.me?.invite.takeIf { stellar }
    val notes = if (stellar) com.mediaviewer.util.Moderation.notes else emptyList()
    // (New until the Inbox is left, though it counts as seen at once.)
    var newNotes by remember { mutableStateOf(com.mediaviewer.util.Moderation.newNotes) }
    val inviteNew = remember(invite) { com.mediaviewer.util.Moderation.inviteNew }
    LaunchedEffect(Unit) { com.mediaviewer.util.Moderation.learnMe(every = 60 * 60_000L) }
    LaunchedEffect(invite, notes) {
        if (stellar) { newNotes = newNotes + com.mediaviewer.util.Moderation.newNotes; com.mediaviewer.util.Moderation.sawNotes() }
    }
    // What's new of them is at the top, the rest where its time is.
    val rows = remember(items, notes, newNotes, ended, tab) {
        val (first, rest) = notes.sortedByDescending { it.lastAt }.partition { it.id in newNotes || tab == MainViewModel.InboxTab.STELLAR }
        val waiting = rest.toMutableList()
        buildList<Any> {
            addAll(first)
            items.forEach { item ->
                val at = runCatching { com.mediaviewer.platform.parseIsoInstantMillis(item.indexedAt) / 1000 }.getOrNull()
                while (at != null && waiting.isNotEmpty() && waiting.first().lastAt >= at) add(waiting.removeAt(0))
                add(item)
            }
            if (ended) addAll(waiting)
        }
    }

    val backdropLayer = rememberGraphicsLayer()
    var backdropOrigin by remember { mutableStateOf(Offset.Zero) }
    val backdrop = remember(liquidGlass, backdropLayer) { if (liquidGlass) GlassBackdrop(backdropLayer) { backdropOrigin } else null }

    Box(Modifier.fillMaxSize().zIndex(8f).blockClicksBehind()) {
        Box(
            Modifier.fillMaxSize()
                .onGloballyPositioned { backdropOrigin = it.positionInRoot() }
                .then(
                    if (liquidGlass) Modifier.drawWithContent {
                        if (GradientGlass.recording) { backdropLayer.record { this@drawWithContent.drawContent() }; drawLayer(backdropLayer) } else drawContent()
                    } else Modifier.background(OledBlack)
                )
        ) {
            if (liquidGlass) SpaceSky(profileTint, Modifier.matchParentSize())
        }

        Column(Modifier.fillMaxSize().padding(top = rememberTopCutoutClearance())) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // (v3: the dock is how you leave it.)
                if (!v3) Box(
                    Modifier.size(32.dp)
                        .then(if (liquidGlass) Modifier.glassPanel(true, shape = CircleShape, tint = profileTint) else Modifier.clip(CircleShape).background(Color.White.copy(0.14f)))
                        .clickable { tap(); onClose() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(17.dp)) }
                Row(Modifier.weight(1f).heightIn(min = 32.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Email, contentDescription = null, tint = shadeText(profileTint, 0.55f), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Inbox", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Light)
                }
                if (!v3) Spacer(Modifier.size(32.dp))
            }
            val tabs = MainViewModel.InboxTab.entries
            val list: @Composable () -> Unit = { when {
                loading && rows.isEmpty() && invite == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 1.5.dp)
                }
                rows.isEmpty() && invite == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Nothing here yet", color = DimGray, fontSize = 13.sp)
                }
                else -> {
                    val listState = if (v3) Dock.listState("inbox:$tab") else remember(tab) { LazyListState() }
                    // Opens at the top every time: newer notifications that
                    // arrive after it opens would otherwise push the list down
                    // (a list keeps its place on the item it showed first).
                    // Once it's been touched, it's left where it's put.
                    // (v3: left partway down, it's still there.)
                    var touched by remember(tab) { mutableStateOf(v3 && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) }
                    LaunchedEffect(tab, items.firstOrNull()?.key) { if (!touched) listState.scrollToItem(0) }
                    LaunchedEffect(listState, rows.size, loading) {
                        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                            .collect { last -> if (last >= rows.size - 5) onLoadMore() }
                    }
                    // v3: the ones holding several that are opened up.
                    val opened = remember { mutableStateListOf<String>() }
                    // (Landscape: the cards in a column of a comfortable width.)
                    val side = rememberLandscapeSidePadding()
                    LazyColumn(
                        Modifier.fillMaxSize().pointerInput(Unit) {
                            awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); touched = true }
                        }, state = listState,
                        contentPadding = if (v3) PaddingValues(horizontal = side)
                            else PaddingValues(start = 12.dp + side, end = 12.dp + side, top = 12.dp, bottom = 40.dp),
                        verticalArrangement = Arrangement.spacedBy(if (v3) LIST_ROW_GAP else 8.dp)
                    ) {
                        if (invite != null) item(key = "invite") {
                            StellarRow(if (invite == "admin") "You're invited to be an admin of Stellar" else "You're invited to be a trusted member of Stellar", null, "", inviteNew, profileTint, liquidGlass) { tap(); ModPages.go(ModPage.Admin) }
                        }
                        rows.forEach { row ->
                            if (row is ModAction) {
                                item(key = "note${row.id}") {
                                    StellarRow(row.inShort(), row.outcome() ?: row.reason, ago(isoFromMillis(row.lastAt * 1000)), row.id in newNotes, profileTint, liquidGlass) { tap(); ModPages.go(ModPage.Notice(row.id)) }
                                }
                                return@forEach
                            }
                            val item = row as MainViewModel.InboxItem
                            if (!v3) {
                                item(key = item.key) {
                                    InboxCard(
                                        item, liquidGlass = liquidGlass, fallbackTint = profileTint, backdrop = backdrop,
                                        onOpenPost = { uri -> tap(); onOpenPost(uri) },
                                        onOpenProfile = { a -> tap(); onOpenProfile(a) }
                                    )
                                }
                                return@forEach
                            }
                            val open = item.key in opened
                            item(key = item.key) {
                                InboxRow(
                                    item, profileTint, open,
                                    onToggle = { tap(); if (open) opened.remove(item.key) else opened.add(item.key) },
                                    onOpenPost = { uri -> tap(); onOpenPost(uri) },
                                    onOpenProfile = { a -> tap(); onOpenProfile(a) },
                                    modifier = Modifier.animateItem(motion(), motion(), motion())
                                )
                            }
                            if (open) items(item.parts.size, key = { item.key + "#" + it }) { i ->
                                val part = item.parts[i]
                                InboxRow(
                                    item.copy(authors = listOf(part.author), indexedAt = part.indexedAt, isRead = part.isRead, snippet = "", thumbUrl = null, preview = null, parts = emptyList()),
                                    profileTint, open = false, onToggle = {},
                                    onOpenPost = { uri -> tap(); onOpenPost(uri) },
                                    onOpenProfile = { a -> tap(); onOpenProfile(a) },
                                    modifier = Modifier.animateItem(motion(), motion(), motion()), inside = true
                                )
                            }
                        }
                        if (loading) item(key = "more") {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 1.5.dp)
                            }
                        }
                    }
                }
            } }
            if (v3) {
                val away = remember { mutableFloatStateOf(0f) }
                ScrolledHeader(away, Modifier.weight(1f).fillMaxWidth(), header = {
                    EdgeCells(tabs.map { it.label }, tab.ordinal, profileTint) { onTab(tabs[it]) }
                }) { list() }
            } else {
                HorizontalDivider(color = Color.White.copy(0.08f), thickness = 0.5.dp)
                LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tabs.size) { i -> LocalChip(tabs[i].label, tabs[i] == tab, profileTint, { onTab(tabs[i]) }) }
                }
                list()
            }
        }
    }
}

/** When something last happened to it. */
private val ModAction.lastAt: Long get() = maxOf(at, appeal?.decided ?: 0, undone?.at ?: 0)

private fun reasonIcon(reason: String): Pair<ImageVector, Color> = when (reason) {
    "like", "like-via-repost" -> Icons.Default.Favorite to Color(0xFFFF4D6D)
    "repost", "repost-via-repost" -> Icons.Default.Repeat to Color(0xFF3DDC84)
    "follow" -> Icons.Default.PersonAdd to Color(0xFF5AB0FF)
    "reply" -> Icons.AutoMirrored.Filled.Reply to Color(0xFF9FA8FF)
    "mention" -> Icons.Default.AlternateEmail to Color(0xFFFFC857)
    "quote" -> Icons.Default.FormatQuote to Color(0xFFC08BFF)
    "starterpack-joined" -> Icons.Default.ViewList to Color(0xFF5AB0FF)
    "verified", "unverified" -> Icons.Default.Verified to Color(0xFF5AB0FF)
    else -> Icons.Default.NotificationsActive to Color.White
}

private fun reasonText(reason: String): String = when (reason) {
    "like" -> "liked your post"
    "like-via-repost" -> "liked your repost"
    "repost" -> "reposted your post"
    "repost-via-repost" -> "reposted your repost"
    "follow" -> "followed you"
    "reply" -> "replied to you"
    "mention" -> "mentioned you"
    "quote" -> "quoted your post"
    "starterpack-joined" -> "joined via your starter pack"
    "verified" -> "verified your account"
    "unverified" -> "removed your verification"
    "subscribed-post" -> "posted"
    "contact-match" -> "is on Bluesky"
    else -> reason
}

/** "3m", "2h", "5d", "4w" */
private fun ago(iso: String): String = runCatching {
    val secs = (com.mediaviewer.platform.currentTimeMillis() - com.mediaviewer.platform.parseIsoInstantMillis(iso)) / 1000
    when {
        secs < 60 -> "now"
        secs < 3600 -> "${secs / 60}m"
        secs < 86_400 -> "${secs / 3600}h"
        secs < 604_800 -> "${secs / 86_400}d"
        else -> "${secs / 604_800}w"
    }
}.getOrDefault("")

/** Who and what: "Sam and 3 others liked your post". */
private fun androidx.compose.ui.text.AnnotatedString.Builder.headline(item: MainViewModel.InboxItem) {
    val lead = item.authors.first()
    val others = item.authors.size - 1
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(lead.displayName.ifBlank { "@" + lead.handle }) }
    if (others > 0) append(" and $others ${if (others == 1) "other" else "others"}")
    append(" ")
    append(reasonText(item.reason))
}

/** Something of Stellar's own: an invitation, or what was done about this
 *  account ([detail]: why, or what came of it). Opens where it's answered. */
@Composable
private fun StellarRow(text: String, detail: String?, ago: String, new: Boolean, tint: Color, liquidGlass: Boolean, onClick: () -> Unit) {
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().then(
            if (v3) Modifier.v3ListRow(tint, strong = new)
            else Modifier.then(if (liquidGlass) Modifier.glassPanel(true, shape = shape, tint = tint) else Modifier.clip(shape).background(lerp(Color(0xFF16161B), tint, 0.18f)))
                .then(if (new) Modifier.border(1.2.dp, shade(tint, Color.White, 0.25f, 0.9f), shape) else Modifier)
        ).clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = if (v3) 6.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { Icon(Icons.Default.Shield, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp)) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            PlainText(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(tr(text)) }
                    if (ago.isNotEmpty()) withStyle(SpanStyle(color = DimGray, fontSize = 12.sp)) { append("\u00A0 $ago") }
                },
                color = Color.White, fontSize = 13.sp, lineHeight = 17.sp
            )
            if (detail != null) PlainText(detail, color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * v3's notification: a row from edge to edge, outlined in the color of
 * whoever it's from (thicker while it's new). Their pictures, then what
 * happened with how long ago at its end, then the post. One that holds
 * several has an arrow at its top right, which lists them under it
 * ([inside]: one of those).
 */
@Composable
private fun InboxRow(
    item: MainViewModel.InboxItem, fallbackTint: Color, open: Boolean, onToggle: () -> Unit,
    onOpenPost: (String) -> Unit, onOpenProfile: (AuthorInfo) -> Unit, modifier: Modifier = Modifier, inside: Boolean = false
) {
    val lead = item.authors.first()
    val tint = if (lead.did.isNotBlank()) rememberAuthorProfileTint(lead.did, lead.avatarUrl) else fallbackTint
    val uri = item.postUri
    val picture = if (inside) 24 else 32
    val step = 14
    Box(modifier.fillMaxWidth().v3ListRow(tint, strong = !item.isRead).clickable { if (uri != null) onOpenPost(uri) else onOpenProfile(lead) }) {
        val several = item.parts.size > 1
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (inside) 36.dp else 48.dp)
                // (What's inside starts where the pictures above it end.)
                .padding(start = if (inside) 32.dp else 12.dp, end = if (several) 40.dp else 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val shown = item.authors.take(3)
            Box(Modifier.height(picture.dp).width((picture + (shown.size - 1) * step).dp)) {
                shown.forEachIndexed { i, a ->
                    Box(
                        Modifier.zIndex(-i.toFloat()).offset(x = (i * step).dp).size(picture.dp).clip(iconShape(a.did))
                            .background(Color.Black).border(1.5.dp, Color.Black, iconShape(a.did)).clickable { onOpenProfile(a) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (a.avatarUrl != null) IconPicture(a.did, a.avatarUrl, Modifier.fillMaxSize().padding(1.dp).clip(insideFrame(iconShape(a.did), 1.dp)), contentDescription = a.displayName) else Text(a.displayName.take(1).uppercase(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    buildAnnotatedString {
                        headline(item)
                        withStyle(SpanStyle(color = DimGray, fontSize = 12.sp)) { append("\u00A0 " + ago(item.indexedAt)) }
                    },
                    color = Color.White, fontSize = 13.sp, lineHeight = 17.sp
                )
                if (item.preview == null && item.snippet.isNotBlank()) Text(
                    item.snippet, color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, lineHeight = 16.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
            val preview = item.preview
            if (preview != null && uri != null) {
                Spacer(Modifier.width(10.dp))
                // (No hold-to-select here: a tap on it always opens the post.)
                androidx.compose.runtime.CompositionLocalProvider(LocalPostSelectable provides false, LocalTinyTiles provides true) {
                    Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
                        HubPostTile(preview, tint, true, height = 48.dp, onClick = { onOpenPost(uri) })
                    }
                }
            } else if (item.thumbUrl != null) {
                Spacer(Modifier.width(10.dp))
                AsyncImage(model = item.thumbUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp))
            }
        }
        if (several) {
            val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, motion(), label = "inboxArrow")
            Box(Modifier.align(Alignment.TopEnd).size(40.dp).clickable(onClick = onToggle), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.KeyboardArrowDown, contentDescription = if (open) "Collapse" else "Expand", tint = Color.White,
                    modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = turn }
                )
            }
        }
    }
}

@Composable
private fun InboxCard(
    item: MainViewModel.InboxItem,
    liquidGlass: Boolean,
    fallbackTint: Color,
    backdrop: GlassBackdrop?,
    onOpenPost: (String) -> Unit,
    onOpenProfile: (AuthorInfo) -> Unit
) {
    val lead = item.authors.first()
    val tint = if (lead.did.isNotBlank()) rememberAuthorProfileTint(lead.did, lead.avatarUrl) else fallbackTint
    val shape = RoundedCornerShape(16.dp)
    val unread = !item.isRead
    Row(
        Modifier.fillMaxWidth()
            .then(
                if (liquidGlass) Modifier.glassPanel(true, shape = shape, tint = tint)
                else Modifier.clip(shape).background(lerp(Color(0xFF16161B), tint, 0.18f))
            )
            .then(if (unread) Modifier.border(1.2.dp, shade(tint, Color.White, 0.25f, 0.9f), shape) else Modifier)
            // The card opens the post it's about; only the avatars open
            // whoever it's from (a follow has no post, so it opens them).
            .clickable {
                val uri = item.postUri
                if (uri != null) onOpenPost(uri) else onOpenProfile(lead)
            }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            // Who: up to six overlapping avatars.
            Row(verticalAlignment = Alignment.CenterVertically) {
                val shown = item.authors.take(6)
                Box(Modifier.height(30.dp).width((30 + (shown.size - 1) * 20).dp)) {
                    shown.forEachIndexed { i, a ->
                        Box(
                            Modifier.offset(x = (i * 20).dp).size(30.dp).clip(iconShape(a.did))
                                .background(Color(0xFF1C1C22)).border(1.5.dp, Color(0xFF0E0E12), iconShape(a.did))
                                .clickable { onOpenProfile(a) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (a.avatarUrl != null) IconPicture(a.did, a.avatarUrl, Modifier.fillMaxSize().clip(iconShape(a.did)), contentDescription = a.displayName) else Text(a.displayName.take(1).uppercase(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(ago(item.indexedAt), color = DimGray, fontSize = 11.sp)
                if (unread) {
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(8.dp).clip(CircleShape).background(shade(tint, Color.White, 0.35f)))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                buildAnnotatedString { headline(item) },
                color = Color.White, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            if (item.preview == null && (item.snippet.isNotBlank() || item.thumbUrl != null)) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(sunken(0.22f)).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.snippet.isNotBlank()) {
                        Text(
                            item.snippet, color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 17.sp,
                            maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                    } else Spacer(Modifier.weight(1f))
                    if (item.thumbUrl != null) {
                        Spacer(Modifier.width(8.dp))
                        AsyncImage(
                            model = item.thumbUrl, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(46.dp).clip(RoundedCornerShape(8.dp))
                        )
                    }
                }
            }
        }
        // Likes and reposts: the post itself, at the far right.
        val preview = item.preview
        val uri = item.postUri
        if (preview != null && uri != null) {
            Spacer(Modifier.width(10.dp))
            // (No hold-to-select here: a tap on it always opens the post.)
            androidx.compose.runtime.CompositionLocalProvider(LocalPostSelectable provides false) {
                HubPostTile(preview, tint, liquidGlass, height = 64.dp, onClick = { onOpenPost(uri) })
            }
        }
    }
}
