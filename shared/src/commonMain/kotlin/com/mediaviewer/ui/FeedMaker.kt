package com.mediaviewer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Tv
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.model.BskyList
import com.mediaviewer.model.MediaItem
import com.mediaviewer.ui.compat.platformNavBarSpace
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.LocalData
import com.mediaviewer.util.LocalFeed
import com.mediaviewer.util.LocalFeedSource
import com.mediaviewer.util.rememberHapticTap
import kotlinx.coroutines.delay

/** What the feed maker needs to look things up. */
internal class FeedMakerLookups(
    val people: suspend (String) -> List<AuthorInfo>,
    /** Someone already in the feed, for their picture. */
    val person: suspend (String) -> AuthorInfo?,
    val tags: (String, (List<String>) -> Unit) -> Unit,
    val list: (String, (LocalFeedSource?, String?) -> Unit) -> Unit,
    /** The feed's first few posts, as it is right now. */
    val preview: suspend (LocalFeed) -> List<MediaItem>,
    /** An e621 account is connected: its tags and posts can be in a feed. */
    val e621: () -> Boolean = { false },
    /** The artists there you follow. */
    val artists: () -> List<String> = { emptyList() }
)

/** Something posts can come from, to be tapped. */
private class Pick(val source: LocalFeedSource, val name: String, val detail: String, val icon: ImageVector, val picture: String? = null)

/**
 * v3's Feed Builder, a page of its own that never scrolls. At the top the
 * feed as the stack it will be; under it, all together at the bottom: its
 * name, one search for everything posts can come from (people, hashtags,
 * tags, lists) with two rows of them in sight, what it shows and in what
 * order. How it's laid out follows what it shows (LocalFeed.videoLayout).
 *
 * What only v2 has (how a row looks, polls, blogs, reviews, livestreams) isn't here,
 * and stays as it was in a feed made there.
 */
@Composable
internal fun FeedMaker(
    initial: LocalFeed, myLists: List<BskyList>, tint: Color, selfDid: String, lookups: FeedMakerLookups,
    /** For your profile: everyone sees it, so only public folders. */
    onlyPublic: Boolean,
    onLoadLists: () -> Unit, onSave: (LocalFeed) -> Unit, onDelete: () -> Unit, onClose: () -> Unit
) {
    val tap = rememberHapticTap()
    val fill = v3Fill(tint)
    var feed by remember { mutableStateOf(initial) }
    var typed by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Pick>>(emptyList()) }
    var posts by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val faces = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(Unit) { onLoadLists() }
    com.mediaviewer.ui.compat.BackHandler { if (typed.isNotBlank()) typed = "" else onClose() }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val search = remember { FocusRequester() }
    val names = remember { mutableStateMapOf<String, String>() }

    fun same(a: LocalFeedSource, b: LocalFeedSource): Boolean = a.kind == b.kind && a.value == b.value ||
        // (One folder, private then or public now.)
        a.kind.endsWith("older") && b.kind.endsWith("older") && a.value.substringAfterLast('/') == b.value.substringAfterLast('/')
    fun has(source: LocalFeedSource) = feed.sources.any { same(it, source) }
    fun toggle(pick: Pick) {
        pick.picture?.let { faces[pick.source.value] = it }
        feed = if (has(pick.source)) feed.copy(sources = feed.sources.filterNot { same(it, pick.source) }) else feed.copy(sources = feed.sources + pick.source)
        if (typed.isNotBlank()) { typed = ""; focus.clearFocus() }
    }

    // ── What there is to pick ──
    val yours = remember(myLists, LocalData.bookmarkFolders, onlyPublic, selfDid) {
        myLists.map { Pick(LocalFeedSource("list", it.uri, it.name), it.name, "List", Icons.AutoMirrored.Filled.List, it.avatar) } +
            LocalData.bookmarkFolders.filter { !onlyPublic || it.public }.map { f ->
                // (A public one by its public address, so anyone shown this
                // feed sees its posts too.)
                val source = if (f.public && selfDid.isNotBlank()) LocalFeedSource("publicFolder", "$selfDid/${f.id}", f.name) else LocalFeedSource("folder", f.id, f.name)
                Pick(source, f.name, "Folder", Icons.Default.Bookmark)
            } +
            (if (lookups.e621()) lookups.artists() else emptyList()).map(::e621Pick)
    }
    LaunchedEffect(typed, yours) {
        val q = typed.trim()
        if (q.isEmpty()) { found = emptyList(); return@LaunchedEffect }
        delay(180)
        if ("/lists/" in q || q.startsWith("at://")) {
            lookups.list(q) { source, _ -> if (typed.trim() == q) found = listOfNotNull(source?.let { Pick(it, it.label, "List", Icons.AutoMirrored.Filled.List) }) }
            return@LaunchedEffect
        }
        // A post of e621's, by its link.
        val art = Regex("e(?:621|926)\\.net/posts/(\\d+)").find(q)?.groupValues?.get(1)
        if (art != null) {
            found = if (lookups.e621()) listOf(Pick(LocalFeedSource("e621", "id:$art", "#$art"), "#$art", "e621", Icons.Default.Pets)) else emptyList()
            return@LaunchedEffect
        }
        val e621 = if (!lookups.e621() || q.startsWith("@") || q.startsWith("#")) null else e621Tags(q).let(::e621Pick)
        val word = q.removePrefix("#").filter { it.isLetterOrDigit() || it == '_' }
        val hashtag = if (word.isEmpty() || q.startsWith("@")) null else Pick(LocalFeedSource("hashtag", word, "#$word"), "#$word", "Hashtag", Icons.Default.Tag)
        val mine = yours.filter { it.name.contains(q, ignoreCase = true) }
        var people = emptyList<Pick>()
        var tags = emptyList<Pick>()
        fun show() { if (typed.trim() == q) found = if (q.startsWith("#")) listOfNotNull(hashtag) + tags else mine + people.take(2) + listOfNotNull(e621, hashtag) + people.drop(2).take(4) + tags }
        if (!q.startsWith("@")) lookups.tags(q.removePrefix("#")) { ideas ->
            tags = ideas.take(5).map { Pick(LocalFeedSource("tag", it, it.replace('_', ' ')), it.replace('_', ' '), "Tag", Icons.Default.LocalOffer) }
            show()
        }
        if (!q.startsWith("#")) people = lookups.people(q.removePrefix("@")).map {
            Pick(LocalFeedSource("account", it.did, "@" + it.handle), it.displayName.ifBlank { it.handle }, "@" + it.handle, Icons.Default.Person, it.avatarUrl)
        }
        show()
    }
    // (Pictures of the people a feed being edited already has.)
    LaunchedEffect(Unit) {
        initial.sources.filter { it.kind == "account" }.forEach { s ->
            lookups.person(s.value)?.let { who -> who.avatarUrl?.let { faces[s.value] = it }; names[s.value] = "@" + who.handle }
        }
    }
    // The stack follows every change, once it's been left alone for a moment.
    var reading by remember { mutableStateOf(false) }
    LaunchedEffect(feed.copy(name = "")) {
        if (feed.sources.isEmpty()) { posts = emptyList(); reading = false; return@LaunchedEffect }
        reading = true
        delay(350)
        posts = lookups.preview(feed)
        reading = false
    }

    Box(Modifier.fillMaxSize().background(Color.Black).blockClicksBehind()) { SpaceSky(tint, Modifier.fillMaxSize()) }
    val typing = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > WindowInsets.platformNavBarSpace.getBottom(androidx.compose.ui.platform.LocalDensity.current)
    Column(
        Modifier.fillMaxSize()
            .padding(top = rememberTopCutoutClearance()).imePadding()
    ) {
        // ── Its name (and delete) ──
        @Composable
        fun Name() = Row(Modifier.fillMaxWidth().height(48.dp).background(v3Bar(tint)).border(1.dp, fill), verticalAlignment = Alignment.CenterVertically) {
            Field(
                feed.name, { feed = feed.copy(name = it.take(40)) }, "Name", Modifier.weight(1f).padding(horizontal = 14.dp),
                bold = true, capitals = KeyboardCapitalization.Words
            ) { focus.clearFocus() }
            if (initial.id.isNotBlank()) {
                Line(tint)
                val key = remember { Any() }
                Box(
                    Modifier.fillMaxHeight().reallyTarget(key).clickable { tap(); ReallyPrompt.tap(key) { onDelete() } }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (ReallyPrompt.isArmed(key)) Text("Really?", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    else Icon(Icons.Default.Delete, contentDescription = tr("Delete"), tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
        }
        // ── What it's made of: rows with their whole names, a tap puts one in or takes
        // it out. Typing swaps them for what's found, right there. ──
        @Composable
        fun Search() = Row(
            Modifier.fillMaxWidth().offset(y = (-1).dp).height(44.dp).background(v3Bar(tint)).border(1.dp, fill)
                .clickable(interactionSource = null, indication = null) { search.requestFocus() }.padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Field(typed, { typed = it }, "People, hashtags, lists", Modifier.weight(1f).padding(start = 10.dp), focus = search) { found.firstOrNull()?.let(::toggle) }
            if (typed.isNotEmpty()) BarButton(Icons.Default.Close, "Clear") { typed = "" }
        }
        val chosen = feed.sources.map { source ->
            Pick(
                source, names[source.value] ?: source.label.ifBlank { source.value }, "", iconOf(source),
                faces[source.value] ?: yours.firstOrNull { same(it.source, source) }?.picture
            )
        }
        val tiles = (if (typed.isNotBlank()) found else chosen + yours.filterNot { has(it.source) }).distinctBy { it.source.kind + it.source.value }
        @Composable
        fun Tiles() {
            val row = androidx.compose.foundation.lazy.rememberLazyListState()
            // (What was just found, or picked, is at the top.)
            LaunchedEffect(typed, found, feed.sources.size) { row.scrollToItem(0) }
            // (Two of them at a time; the rest scroll in the same place.)
            androidx.compose.foundation.lazy.LazyColumn(
                Modifier.fillMaxWidth().height(SOURCE_ROW * 2 - 1.dp).offset(y = (-1).dp), state = row,
                verticalArrangement = Arrangement.spacedBy((-1).dp)
            ) {
                items(tiles, key = { it.source.kind + it.source.value }) { pick ->
                    SourceRow(pick, has(pick.source), tint, Modifier.animateItem(placementSpec = motion())) { toggle(pick) }
                }
            }
        }
        // ── The feed itself, as the stack it'll be ──
        @Composable
        fun Preview(modifier: Modifier) = androidx.compose.foundation.layout.BoxWithConstraints(modifier.padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
            val shown by animateFloatAsState(if (reading) 0.45f else 1f, motion(), label = "makerPreview")
            StackPicture(postCards(posts, true), tint, Modifier.graphicsLayer { alpha = shown }.size(minOf(maxHeight, maxWidth * 0.62f)))
        }
        @Composable
        fun Kinds() {
            val kinds = listOf(
                Kind("Text", Icons.AutoMirrored.Filled.Notes, feed.textPosts) { copy(textPosts = !textPosts) },
                Kind("Images", Icons.Default.Image, feed.images) { copy(images = !images) },
                Kind("Quotes", Icons.Default.FormatQuote, feed.quotes) { copy(quotes = !quotes) },
                Kind("Tall Videos", Icons.Default.Smartphone, feed.verticalVideos) { copy(verticalVideos = !verticalVideos) },
                Kind("Wide Videos", Icons.Default.Tv, feed.horizontalVideos) { copy(horizontalVideos = !horizontalVideos) },
                Kind("Reposts", Icons.Default.Repeat, feed.reposts) { copy(reposts = !reposts) }
            )
            kinds.chunked(3).forEach { line ->
                Row(Modifier.fillMaxWidth().padding(bottom = 1.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    line.forEach { kind -> KindCell(kind.name, kind.icon, kind.on, tint) { feed = kind.flip(feed) } }
                }
            }
        }
        @Composable
        fun Order() = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            ORDERS.forEach { (id, label, icon) -> KindCell(label, icon, feed.sort == id, tint) { feed = feed.copy(sort = id) } }
        }
        // (Everything fits: the page itself never scrolls. The stack gives way,
        // and while something's typed so does all that's under the tiles, so
        // they stand on the keyboard.)
        if (rememberLandscape()) Row(Modifier.weight(1f).fillMaxWidth()) {
            Preview(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
                Name(); Search(); Tiles()
                if (!typing) { Kinds(); Order(); Spacer(Modifier.height(1.dp)) }
            }
        } else {
            Preview(Modifier.weight(1f).fillMaxWidth())
            Name()
            Search()
            Tiles()
            if (!typing) {
                Kinds()
                Spacer(Modifier.height(10.dp))
                Order()
                Spacer(Modifier.height(10.dp))
            }
        }
        if (typing) return@Column
        // ── In the dock's place, and as tall as it is, the phone's own bar
        // included. (Only a line at its top: the screen's own round corners
        // would cut an outline.) ──
        val ready = feed.sources.isNotEmpty() && (feed.textPosts || feed.images || feed.verticalVideos || feed.horizontalVideos || feed.reposts || feed.quotes || feed.blogs || feed.reviews || feed.livestreams)
        val bar by animateColorAsState(if (ready) fill else v3Bar(tint), motion(), label = "makerSave")
        val phoneBar = with(androidx.compose.ui.platform.LocalDensity.current) { WindowInsets.platformNavBarSpace.getBottom(this).toDp() }
        Box(
            Modifier.fillMaxWidth().height(Dock.HEIGHT + phoneBar).background(bar)
                .drawBehind { drawRect(fill, size = Size(size.width, 1.dp.toPx())) }
                .clickable(enabled = ready) {
                    tap()
                    onSave(feed.copy(name = feed.name.trim().ifBlank { feed.sources.first().label.ifBlank { "My Feed" } }.take(40)))
                },
            contentAlignment = Alignment.Center
        ) {
            Text(if (initial.id.isBlank()) "Create" else "Save", color = Color.White.copy(alpha = if (ready) 1f else 0.4f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }
    Box(Modifier.padding(top = rememberTopCutoutClearance(), start = 12.dp)) {
        ProfileBackBubble(liquidGlass = true, tint = tint, backdrop = null, onClick = onClose)
    }
}

/** How tall a source's row is. */
private val SOURCE_ROW = 43.dp

private val ORDERS = listOf(
    Triple("recent", "Newest", Icons.Default.Schedule), Triple("oldest", "Oldest", Icons.Default.History),
    Triple("likes", "Likes", Icons.Default.Favorite), Triple("reposts", "Reposts", Icons.Default.Repeat),
    Triple("replies", "Replies", Icons.Default.ChatBubble)
)

private class Kind(val name: String, val icon: ImageVector, val on: Boolean, val flip: LocalFeed.() -> LocalFeed)

/** Filled when it's picked, black when not. */
@Composable
private fun Modifier.cell(on: Boolean, tint: Color): Modifier {
    val color by animateColorAsState(if (on) v3Fill(tint) else v3Bar(tint), motion(), label = "makerCell")
    return this.background(color).border(1.dp, v3Fill(tint))
}

@Composable
private fun RowScope.KindCell(name: String, icon: ImageVector, on: Boolean, tint: Color, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Column(
        Modifier.weight(1f).height(54.dp).cell(on, tint).clickable { tap(); onClick() },
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text(name, color = Color.White, fontSize = 11.sp, maxLines = 1)
    }
}

/** What's typed as e621's tags: words are one tag ("red panda"), unless it's
 *  written the way e621 does it (-tag, rating:s, two_words more). */
private fun e621Tags(typed: String): String {
    val words = typed.trim().lowercase().split(Regex("\\s+"))
    return words.joinToString(if (words.any { '_' in it || ':' in it || it.startsWith("-") || it.startsWith("~") }) " " else "_")
}

private fun e621Pick(tags: String): Pick {
    val name = tags.replace('_', ' ')
    return Pick(LocalFeedSource("e621", tags, name), name, "e621", Icons.Default.Pets)
}

private fun iconOf(source: LocalFeedSource): ImageVector = when (source.kind) {
    "account" -> Icons.Default.Person
    "hashtag" -> Icons.Default.Tag
    "tag" -> Icons.Default.LocalOffer
    "list" -> Icons.AutoMirrored.Filled.List
    "e621" -> Icons.Default.Pets
    else -> Icons.Default.Bookmark
}

/** Something posts can come from: filled once it's in the feed. */
@Composable
private fun SourceRow(pick: Pick, on: Boolean, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Row(
        modifier.fillMaxWidth().height(SOURCE_ROW).cell(on, tint).clickable { tap(); onClick() }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SourcePicture(pick.source, pick.picture, pick.icon, Modifier.size(30.dp))
        // The name first, whole; whose or what it is has whatever room is left.
        androidx.compose.ui.layout.Layout({
            com.mediaviewer.ui.theme.PlainText(pick.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (pick.detail.isNotBlank()) Text(pick.detail, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }, Modifier.weight(1f)) { parts, room ->
            val loose = room.copy(minWidth = 0, minHeight = 0)
            val name = parts[0].measure(loose)
            val left = room.maxWidth - name.width - 10.dp.roundToPx()
            val detail = parts.getOrNull(1)?.takeIf { left >= 32.dp.roundToPx() }?.measure(loose.copy(maxWidth = left))
            val height = maxOf(name.height, detail?.height ?: 0)
            layout(room.maxWidth, height) {
                name.placeRelative(0, (height - name.height) / 2)
                detail?.placeRelative(room.maxWidth - detail.width, (height - detail.height) / 2)
            }
        }
        if (on) Icon(Icons.Default.Close, contentDescription = tr("Remove"), tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SourcePicture(source: LocalFeedSource, picture: String?, icon: ImageVector, modifier: Modifier) {
    val shape = if (source.kind == "account") iconShape(source.value) else RoundedCornerShape(12.dp)
    if (source.kind == "account" && !picture.isNullOrBlank()) IconPicture(source.value, picture, modifier.clip(shape))
    else if (!picture.isNullOrBlank()) AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.clip(shape))
    else if (source.kind == "e621") Box(modifier, contentAlignment = Alignment.Center) {
        com.mediaviewer.ui.theme.PlainText("e621", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
    else Box(modifier, contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Box(Modifier.fillMaxHeight().width(48.dp).clickable { tap(); onClick() }, contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = tr(label), tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Line(tint: Color) = Box(Modifier.fillMaxHeight().width(1.dp).background(v3Fill(tint)))

@Composable
private fun Field(
    value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier,
    bold: Boolean = false, capitals: KeyboardCapitalization = KeyboardCapitalization.None,
    focus: FocusRequester? = null, onDone: () -> Unit
) {
    val size = if (bold) 17.sp else 15.sp
    val weight = if (bold) FontWeight.Bold else FontWeight.Normal
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = size, fontWeight = weight, fontFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(capitalization = capitals, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
        )
        if (value.isEmpty()) Text(hint, color = Color.White.copy(alpha = 0.5f), fontSize = size, fontWeight = weight, maxLines = 1)
    }
}
