package com.mediaviewer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Poll
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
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
    val preview: suspend (LocalFeed) -> List<MediaItem>
)

/** Something posts can come from, to be tapped. */
private class Pick(val source: LocalFeedSource, val name: String, val detail: String, val icon: ImageVector, val picture: String? = null)

/**
 * v3's Feed Builder, a page of its own: the feed as the stack it will be,
 * its order beside it, what it's made of under that, then what it shows.
 * Where posts come from is one search for everything (people, hashtags, tags,
 * lists), with your own lists and folders there before anything's typed.
 *
 * What only v2 has (how a row looks, blogs, reviews, livestreams) isn't here,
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
            }
    }
    LaunchedEffect(typed, yours) {
        val q = typed.trim()
        if (q.isEmpty()) { found = emptyList(); return@LaunchedEffect }
        delay(180)
        if ("/lists/" in q || q.startsWith("at://")) {
            lookups.list(q) { source, _ -> if (typed.trim() == q) found = listOfNotNull(source?.let { Pick(it, it.label, "List", Icons.AutoMirrored.Filled.List) }) }
            return@LaunchedEffect
        }
        val word = q.removePrefix("#").filter { it.isLetterOrDigit() || it == '_' }
        val hashtag = if (word.isEmpty() || q.startsWith("@")) null else Pick(LocalFeedSource("hashtag", word, "#$word"), "#$word", "Hashtag", Icons.Default.Tag)
        val mine = yours.filter { it.name.contains(q, ignoreCase = true) }
        var people = emptyList<Pick>()
        var tags = emptyList<Pick>()
        fun show() { if (typed.trim() == q) found = if (q.startsWith("#")) listOfNotNull(hashtag) + tags else mine + people.take(6) + listOfNotNull(hashtag) + tags }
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
    Column(
        Modifier.fillMaxSize()
            .padding(top = rememberTopCutoutClearance())
    ) {
        // ── Close, its name, delete ──
        Row(Modifier.fillMaxWidth().height(48.dp).background(Color.Black).border(1.dp, fill), verticalAlignment = Alignment.CenterVertically) {
            BarButton(Icons.Default.Close, "Close") { onClose() }
            Line(tint)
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
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            // ── The feed itself, and its order ──
            if (typed.isBlank()) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).offset(y = (-1).dp), verticalAlignment = Alignment.CenterVertically) {
                val shown by animateFloatAsState(if (reading) 0.45f else 1f, motion(), label = "makerPreview")
                Box(Modifier.weight(1f).padding(start = PROFILE_EDGE, end = 18.dp, top = 16.dp, bottom = 12.dp).graphicsLayer { alpha = shown }) {
                    StackPicture(postCards(posts, true), tint, Modifier.fillMaxWidth().aspectRatio(1f))
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy((-1).dp)) {
                    ORDERS.forEach { (id, label, icon) ->
                        val on = feed.sort == id
                        Row(
                            Modifier.fillMaxWidth().weight(1f).height(40.dp).cell(on, tint).clickable { tap(); feed = feed.copy(sort = id) }.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Text(label, color = Color.White, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                        }
                    }
                }
            }
            // ── Where its posts come from ──
            Row(
                Modifier.fillMaxWidth().offset(y = (-1).dp).height(48.dp).background(Color.Black).border(1.dp, fill)
                    .clickable(interactionSource = null, indication = null) { search.requestFocus() }.padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Field(typed, { typed = it }, "People, hashtags, lists", Modifier.weight(1f).padding(start = 10.dp), focus = search) { found.firstOrNull()?.let(::toggle) }
                if (typed.isNotEmpty()) BarButton(Icons.Default.Close, "Clear") { typed = "" }
            }
            if (typed.isNotBlank()) {
                found.distinctBy { it.source.kind + it.source.value }.forEach { pick -> androidx.compose.runtime.key(pick.source.kind + pick.source.value) { PickLine(pick, has(pick.source), tint) { toggle(pick) } } }
                return@Column
            }
            if (feed.sources.isNotEmpty()) com.mediaviewer.ui.compat.LazyRow(
                contentPadding = PaddingValues(0.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                items(feed.sources, key = { it.kind + it.value }) { source ->
                    Chosen(source, names[source.value] ?: source.label.ifBlank { source.value }, faces[source.value] ?: yours.firstOrNull { same(it.source, source) }?.picture, tint) { feed = feed.copy(sources = feed.sources - source) }
                }
            }
            yours.filterNot { has(it.source) }.forEach { pick -> androidx.compose.runtime.key(pick.source.value) { PickLine(pick, false, tint) { toggle(pick) } } }

            // ── What it shows ──
            Spacer(Modifier.height(14.dp))
            val kinds = listOf(
                Kind("Text Posts", Icons.AutoMirrored.Filled.Notes, feed.textPosts) { copy(textPosts = !textPosts) },
                Kind("Images", Icons.Default.Image, feed.images) { copy(images = !images) },
                Kind("Tall Videos", Icons.Default.Smartphone, feed.verticalVideos) { copy(verticalVideos = !verticalVideos) },
                Kind("Wide Videos", Icons.Default.Tv, feed.horizontalVideos) { copy(horizontalVideos = !horizontalVideos) },
                Kind("Polls", Icons.Default.Poll, feed.polls) { copy(polls = !polls) },
                Kind("Reposts", Icons.Default.Repeat, feed.reposts) { copy(reposts = !reposts) },
                Kind("Quotes", Icons.Default.FormatQuote, feed.quotes) { copy(quotes = !quotes) }
            )
            listOf(kinds.take(4), kinds.drop(4)).forEach { line ->
                Row(Modifier.fillMaxWidth().padding(bottom = 1.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    line.forEach { kind -> KindCell(kind, tint) { feed = kind.flip(feed) } }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
        // ── In the dock's place ──
        val ready = feed.sources.isNotEmpty() && (feed.showsPosts || feed.blogs || feed.reviews || feed.livestreams)
        val bar by animateColorAsState(if (ready) fill else Color.Black, motion(), label = "makerSave")
        Box(
            Modifier.fillMaxWidth().background(bar).border(1.dp, fill)
                .clickable(enabled = ready) {
                    tap()
                    onSave(feed.copy(name = feed.name.trim().ifBlank { feed.sources.first().label.ifBlank { "My Feed" } }.take(40)))
                }
                .windowInsetsPadding(WindowInsets.platformNavBarSpace).height(Dock.HEIGHT),
            contentAlignment = Alignment.Center
        ) {
            Text(if (initial.id.isBlank()) "Create" else "Save", color = Color.White.copy(alpha = if (ready) 1f else 0.4f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private val ORDERS = listOf(
    Triple("recent", "Most Recent", Icons.Default.Schedule), Triple("oldest", "Oldest First", Icons.Default.History),
    Triple("likes", "Most Liked", Icons.Default.Favorite), Triple("reposts", "Most Reposted", Icons.Default.Repeat),
    Triple("replies", "Most Replies", Icons.Default.ChatBubble)
)

private class Kind(val name: String, val icon: ImageVector, val on: Boolean, val flip: LocalFeed.() -> LocalFeed)

/** Filled when it's picked, black when not. */
@Composable
private fun Modifier.cell(on: Boolean, tint: Color): Modifier {
    val color by animateColorAsState(if (on) v3Fill(tint) else Color.Black, motion(), label = "makerCell")
    return this.background(color).border(1.dp, v3Fill(tint))
}

@Composable
private fun RowScope.KindCell(kind: Kind, tint: Color, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Column(
        Modifier.weight(1f).height(72.dp).cell(kind.on, tint).clickable { tap(); onClick() },
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(kind.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        Text(kind.name, color = Color.White, fontSize = 12.sp, maxLines = 1)
    }
}

/** A line to tap: a person, a list, a tag… */
@Composable
private fun PickLine(pick: Pick, on: Boolean, tint: Color, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Row(
        Modifier.fillMaxWidth().height(52.dp).cell(on, tint).clickable { tap(); onClick() }.padding(start = 10.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SourcePicture(pick.source, pick.picture, pick.icon, Modifier.size(34.dp))
        androidx.compose.material3.Text(pick.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(pick.detail, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(if (on) Icons.Default.Check else Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/** One that's in the feed: tapped, it's out again. */
@Composable
private fun Chosen(source: LocalFeedSource, name: String, picture: String?, tint: Color, onRemove: () -> Unit) {
    val tap = rememberHapticTap()
    val icon = when (source.kind) {
        "account" -> Icons.Default.Person
        "hashtag" -> Icons.Default.Tag
        "tag" -> Icons.Default.LocalOffer
        "list" -> Icons.AutoMirrored.Filled.List
        else -> Icons.Default.Bookmark
    }
    Box(Modifier.width(92.dp).height(92.dp).cell(true, tint).clickable { tap(); onRemove() }) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
        ) {
            SourcePicture(source, picture, icon, Modifier.size(44.dp))
            androidx.compose.material3.Text(
                name, color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.Default.Close, contentDescription = tr("Remove"), tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(14.dp))
    }
}

@Composable
private fun SourcePicture(source: LocalFeedSource, picture: String?, icon: ImageVector, modifier: Modifier) {
    val shape = if (source.kind == "account") com.mediaviewer.ui.theme.AvatarShape else RoundedCornerShape(12.dp)
    if (!picture.isNullOrBlank()) AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.clip(shape))
    else Box(modifier, contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp)) }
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
