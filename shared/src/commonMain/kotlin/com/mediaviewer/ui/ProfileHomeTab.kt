package com.mediaviewer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.DimGray
import com.mediaviewer.util.LocalFeed
import com.mediaviewer.util.ProfileHome
import com.mediaviewer.viewmodel.MainViewModel
import kotlinx.coroutines.launch

/** A profile's Posts → Home view (see ProfileHome), by account. */
object ProfileHomeTab {
    /** Whether Home is the one showing (missing = not chosen yet: a
     *  profile with a Home tab opens on it). */
    val showing = mutableStateMapOf<String, Boolean>()
    /** Your own Home tab while it's being customized (Customize ↔ Done,
     *  beside the Home filter). */
    val customizing = mutableStateMapOf<String, Boolean>()
}

/** What a profile always shows. */
private val ALWAYS_SHOWN = setOf("posts", "reposts", "likes")

/** Asked before a feed goes: by its name, if it has one. */
internal fun deleteFeedTitle(name: String): String = if (name.isBlank()) "Delete this feed?" else "Delete \"$name\"?"

/** v4 Home: asked before a feed leaves your feeds (any feed), by its name. */
internal fun removeFeedTitle(name: String): String = if (name.isBlank()) "Remove this feed?" else "Remove \"$name\"?"

private fun openHomeBuilder(feed: LocalFeed) {
    LocalOverlays.feedBuilderForHome = true
    LocalOverlays.feedBuilder = feed
}

/** A Home tab's row names, as its Home Settings say. */
internal fun homeHeaderStyle(did: String): RowHeaderStyle =
    (ProfileHome.headers[did] ?: ProfileHome.Header()).let { RowHeaderStyle(it.align, it.divider, it.lines) }

/**
 * Posts → Home: the profile's own feed rows, each filled like a Hub feed
 * row, their names as the profile's Home Settings say. Your own, while
 * customizing, is the same editor as Customize Hub: Home Layout (drag the
 * rows, edit them, Create) and Home Settings. Every change is saved as
 * it's made — they're public records, so a folder can't be a
 * row's source.
 */
internal fun LazyListScope.profileHomeRows(
    did: String, feeds: List<LocalFeed>, own: Boolean,
    rows: Map<String, MainViewModel.HubListState>,
    liquidGlass: Boolean, tint: Color,
    onOpenPost: (String, Int) -> Unit,
    onSeeAll: (String) -> Unit = {},
    // Landscape only, like the Hub: the rows are drawn at the Home Size.
    rowScaled: Boolean = false,
    /** v3: how many stacks to a line. */
    columns: Int = 2,
    /** v3: the profile's own stacks (posts, likes…), before the playlists. */
    kinds: List<ProfileStack> = emptyList(),
    /** v3: your own profile is being edited. */
    editing: Boolean = false
) {
    val v3 = com.mediaviewer.util.UiToggles.v3Ui
    val customizing = own && ProfileHomeTab.customizing[did] == true
    if (customizing) {
        item(key = "home_customize") {
            // (Edged like the profile's tabs and bio.)
            Column(Modifier.fillMaxWidth().padding(horizontal = PROFILE_EDGE)) {
                LayoutSectionDivider(if (v3) "Playlists" else "Home Layout", tint)
                LayoutRowsList(
                    items = feeds.map { feed -> LayoutRowItem(feed.id, feed.name.ifBlank { "Feed" }, onEdit = { openHomeBuilder(feed) }) },
                    liveIds = { ProfileHome.byAccount[did].orEmpty().map { it.id } },
                    onMove = { from, to -> ProfileHome.moveTo(from, to) },
                    liquidGlass = liquidGlass, tint = tint, backdrop = null
                )
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.Center) {
                    LayoutPillButton("Create", liquidGlass, tint, null, { openHomeBuilder(LocalFeed()) })
                }
                // (v3's playlists have no headers to set.)
                if (!v3) LayoutSectionDivider("Home Settings", tint)
                if (!v3) HeaderStyleSettings(
                    style = homeHeaderStyle(did),
                    onChange = { s -> ProfileHome.setHeader(ProfileHome.Header(s.align, s.divider, s.lines)) },
                    liquidGlass = liquidGlass, tint = tint, backdrop = null
                )
            }
        }
        return
    }
    if (!v3 && feeds.isEmpty() && ProfileHome.failed[did] == true) {
        item(key = "home_failed") {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Couldn't load the Home tab", color = DimGray, fontSize = 13.sp)
                // (Why, while this is being tracked down.)
                ProfileHome.errors[did]?.takeIf { it.isNotBlank() }?.let { why ->
                    Text(why, color = DimGray.copy(alpha = 0.7f), fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
                }
                Box(Modifier.padding(top = 10.dp)) {
                    LayoutPillButton("Try Again", liquidGlass, tint, null, { scope.launch { ProfileHome.load(did, fresh = true) } })
                }
            }
        }
        return
    }
    // Rows set to Hide When Empty that have nothing to show don't count:
    // the first one that does gets the first row's spacing, and a tab with
    // only empty ones says so like an empty tab does.
    val firstShown = feeds.indexOfFirst { !builtFeedHidden(it, rows["home:$did:${it.id}"]) }
    val allEmpty = feeds.isNotEmpty() && feeds.all { it.hideWhenEmpty && builtFeedKnownEmpty(it, rows["home:$did:${it.id}"]) }
    // (Your own empty Home tab shows nothing at all: Create only appears
    // once Customize is tapped, in the Home Layout above.)
    if (!v3 && (feeds.isEmpty() || allEmpty) && !own) item(key = "home_empty") {
        Text(
            "Nothing here yet",
            color = DimGray, fontSize = 13.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 24.dp)
        )
    }
    val style = homeHeaderStyle(did)
    // v3: playlist buttons, two across. (A feed of only blogs, reviews or
    // livestreams has no posts to stack or to open, so it stays a row,
    // under them.)
    if (v3) {
        val stateOf = { feed: LocalFeed -> rows["home:$did:${feed.id}"] }
        val load = { feed: LocalFeed -> LocalOverlays.loadFeedRow?.invoke("home:$did:${feed.id}", feed, false); Unit }
        val away = if (own) com.mediaviewer.util.LocalData.hiddenStacks else emptyList()
        val awayIds = away.map { it.id }.toSet()
        // (What you've hidden is only there while you're editing.)
        val playlists = feeds.filter { it.showsPosts && it.id !in awayIds } + if (editing) away.map { it.feed } else emptyList()
        val off = ProfileHome.hiddenKinds[did].orEmpty()
        item(key = "playlists_hidden") { HiddenPlaylists(playlists, stateOf, load) }
        item(key = "stacks") {
            val board = LocalStackBoard.current
            /** Its name in the profile's order. */
            fun kindOf(key: String) = key.removePrefix("kind_").lowercase()
            val lists = playlistStacks(
                playlists, liquidGlass, stateOf, load, onEdit = if (own) ::openHomeBuilder else null,
                onRemove = if (editing) ({ feed ->
                    LocalOverlays.confirm = ConfirmRequest(deleteFeedTitle(feed.name), "", "Delete", tint) { ProfileHome.delete(feed.id) }
                }) else null,
                onHide = if (editing) ({ feed -> if (feed.id in awayIds) ProfileHome.unhide(feed.id) else ProfileHome.hide(feed.id, board.shown.indexOf(feed.id).coerceAtLeast(0)) }) else null,
                hidden = awayIds
            ) { onSeeAll("home:$did:${it.id}") }
            val ownKinds = kinds.filter { editing || kindOf(it.key) !in off }.map { stack ->
                val kind = kindOf(stack.key)
                if (!editing || kind in ALWAYS_SHOWN) stack
                else ProfileStack(stack.key, stack.name, stack.shape, stack.cards, stack.loading, stack.failed, onHide = { ProfileHome.showKind(kind, kind in off) }, hidden = kind in off, onOpen = stack.onOpen)
            }
            val all = ownKinds + lists
            fun nameOf(key: String) = if (key.startsWith("kind_")) kindOf(key) else key
            val byName = all.associateBy { nameOf(it.key) }
            board.save = { keys -> ProfileHome.arrange(keys.map(::nameOf)) }
            val dividers = ProfileHome.dividers[did].orEmpty()
            StackBoardGrid(
                board, ProfileHome.arranged(did, all.map { nameOf(it.key) } + dividers.map { it.id }).map { byName[it]?.key ?: it }, all, dividers, columns, tint,
                // (Your profile being edited: that's where playlists are made.)
                onAdd = if (editing) ({ openHomeBuilder(LocalFeed()) }) else null,
                onAddDivider = if (editing) ({ keys -> ProfileHome.addDivider(keys.map(::nameOf)) }) else null
            )
        }
    }
    feeds.forEachIndexed { index, feed ->
        if (v3 && feed.showsPosts) return@forEachIndexed
        val key = "home:$did:${feed.id}"
        item(key = key) {
            Column(
                Modifier.fillMaxWidth().then(
                    if (rowScaled) Modifier.drawnAtScaleWrapped { com.mediaviewer.util.UiToggles.homeScale }
                    else Modifier
                )
            ) {
                BuiltFeedRow(
                    feed = feed, title = feed.name.ifBlank { "Feed" }, state = rows[key],
                    liquidGlass = liquidGlass, tint = tint, headerStyle = style,
                    onLoad = { LocalOverlays.loadFeedRow?.invoke(key, feed, false) },
                    onLoadMore = { LocalOverlays.loadFeedRow?.invoke(key, feed, true) },
                    onOpenPost = { i -> onOpenPost(key, i) },
                    onSeeAll = { onSeeAll(key) },
                    onOpenProfile = { a -> LocalOverlays.openProfile?.invoke(a) },
                    // (Lined up with the profile's tabs and bio.)
                    // (First row only: no header top spacing, so the
                    // gap below the sub-tabs matches All's.)
                    headerTop = if (index == firstShown) 0.dp else null,
                    headerEdge = PROFILE_EDGE,
                    listEdge = PROFILE_EDGE
                )
            }
        }
    }
}
