package com.mediaviewer.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import com.mediaviewer.ui.compat.mousePager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.model.MediaItem
import com.mediaviewer.network.ModAction
import com.mediaviewer.network.ModAppeal
import com.mediaviewer.network.ModPerson
import com.mediaviewer.network.ModReport
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.compat.navBarSpace
import com.mediaviewer.ui.compat.showPlatformToast
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.background
import com.mediaviewer.util.DateText
import com.mediaviewer.util.ModLimit
import com.mediaviewer.util.Moderation
import com.mediaviewer.util.UiToggles
import com.mediaviewer.util.formatRelativeTime
import com.mediaviewer.util.isoFromMillis
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.MainViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Transparency (what was done to whom, and why: for everyone) and the pages
 * admins work on. What isn't somebody's to see never reaches the app at all,
 * see [Moderation], so nothing here has to hide it. The pages about tags open
 * the same way.
 */
internal sealed interface ModPage {
    data object Transparency : ModPage
    data object Admin : ModPage
    /** One thing that was done about you, with the way to appeal it. */
    data class Notice(val action: Long) : ModPage
    /** Doing something about [who]. */
    data class Act(val who: AuthorInfo, val posts: List<String>, val report: Long?) : ModPage
    /** What trusted taggers and admins decided about [post]'s tags. */
    data class TagHistory(val post: String) : ModPage
    /** Everyone who gave [post] one tag, to pick whom to do something about. */
    data class Adders(val people: List<String>, val post: String) : ModPage
    /** How someone's tags did, and whether they're a trusted tagger. */
    data class Tagger(val who: AuthorInfo) : ModPage
    /** Everyone's to see (TagPages.kt): a tag, and the tags of many posts. */
    data class Tag(val tag: String) : ModPage
    data class ManyTags(val posts: List<MediaItem>) : ModPage
}

/** [posts], when they can be moderated together: all of them one other
 *  account's, on Bluesky. Null for anyone who isn't an admin. */
internal fun moderating(posts: List<MediaItem>, selfDid: String): ModPage.Act? {
    val who = posts.firstOrNull()?.author ?: return null
    if (!Moderation.staff || who.did.isBlank() || who.did == selfDid) return null
    if (posts.any { it.author.did != who.did || "/app.bsky.feed.post/" !in it.postUri }) return null
    return ModPage.Act(who, posts.map { it.postUri }.distinct(), null)
}

internal object ModPages {
    /** The open ones, the last on top. */
    private val stack = mutableStateListOf<ModPage>()
    val open: ModPage? get() = stack.lastOrNull()
    /** Came from the profile menu, and leaves back to it. */
    private var toMenu = false

    /** The tab each was left on. */
    var openTab by mutableIntStateOf(0)
    var adminTab by mutableIntStateOf(0)

    /** Goes up when something was done, for the lists to be asked for again. */
    var changes by mutableIntStateOf(0)

    fun go(page: ModPage, fromMenu: Boolean = false) = slide(forward = true) { if (stack.isEmpty()) toMenu = fromMenu; stack += page }
    fun back() = slide(forward = false, toMenu = toMenu && stack.size == 1) { stack.removeLastOrNull() }
    /** All of them, for what they opened. */
    fun leave() = stack.clear()

    private fun slide(forward: Boolean, toMenu: Boolean = false, change: () -> Unit) =
        if (UiToggles.v3Ui) PageSlide.go(forward, toMenu, change) else change()
}

/** Does [work], and says what went wrong if it did. */
internal fun CoroutineScope.tryTo(busy: (Boolean) -> Unit = {}, work: suspend () -> Unit) = launch {
    busy(true)
    try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) {
        showPlatformToast(tr(e.message ?: "Something went wrong"))
    } finally { busy(false) }
}

/** Whichever is open, over the app. */
@Composable
internal fun ModPagesHost(viewModel: MainViewModel, liquidGlass: Boolean, tint: Color, dockShown: Boolean) {
    val page = ModPages.open ?: return
    CompositionLocalProvider(LocalDockBelow provides (dockShown && rememberDockEdge() == DockEdge.BOTTOM)) {
        Box(Modifier.fillMaxSize().zIndex(10.56f).then(if (dockShown) Modifier.aboveDock() else Modifier).then(if (UiToggles.v3Ui) Modifier.movedByPageSlide() else Modifier).pageBlur(if (LocalOverlays.confirm != null) 26.dp else 0.dp)) {
            when (page) {
                ModPage.Transparency -> TransparencyPage(viewModel, liquidGlass, tint)
                ModPage.Admin -> ModerationPage(viewModel, liquidGlass, tint)
                is ModPage.Notice -> NoticePage(page.action, viewModel, liquidGlass, tint)
                is ModPage.Tag -> androidx.compose.runtime.key(page.tag) { TagPage(page.tag, viewModel, liquidGlass, tint) }
                is ModPage.ManyTags -> ManyTagsPage(page.posts, viewModel, liquidGlass, tint)
                is ModPage.TagHistory -> TagHistoryPage(page.post, liquidGlass, tint)
                is ModPage.Adders -> AddersPage(page, liquidGlass, tint)
                is ModPage.Tagger -> TaggerPage(page.who, viewModel, liquidGlass, rememberAuthorProfileTint(page.who.did, page.who.avatarUrl))
                is ModPage.Act -> ActPage(page, viewModel, liquidGlass, rememberAuthorProfileTint(page.who.did, page.who.avatarUrl))
            }
        }
    }
}

// ── What they're made of ──

@Composable
/** [plain]: the title isn't to be translated. */
internal fun ModFrame(title: String, liquidGlass: Boolean, tint: Color, plain: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    if (!UiToggles.v3Ui) { LaunchAppPage(title, tint, liquidGlass, onClose = { ModPages.back() }, content = content); return }
    BackHandler { ModPages.back() }
    Box(Modifier.fillMaxSize().background(dimSpaceColor(tint)).blockClicksBehind()) {
        SpaceSky(tint, Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navBarSpace).imePadding().landscapeReadable()) {
            Spacer(Modifier.height(rememberTopCutoutClearance() + 6.dp))
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ProfileBackBubble(liquidGlass, tint, null) { ModPages.back() }
                if (plain) PlainText(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            content()
        }
    }
}

/** Cells to pick from, [across] in a row. */
@Composable
private fun ModCells(labels: List<String>, on: (Int) -> Boolean, tint: Color, across: Int, onTap: (Int) -> Unit) {
    val tap = rememberHapticTap()
    val v3 = UiToggles.v3Ui
    val gap = if (v3) 1.dp else 8.dp
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        labels.indices.chunked(across).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { i ->
                    if (!v3) LocalChip(labels[i], on(i), tint, { onTap(i) }, Modifier.weight(1f))
                    else Box(
                        Modifier.weight(1f).height(44.dp).background(if (on(i)) v3Fill(tint) else v3Bar(tint)).border(1.dp, v3Fill(tint)).clickable { tap(); onTap(i) },
                        contentAlignment = Alignment.Center
                    ) { Text(labels[i], color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (on(i)) FontWeight.SemiBold else FontWeight.Normal) }
                }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ModTabs(labels: List<String>, selected: Int, tint: Color, onSelect: (Int) -> Unit) {
    if (UiToggles.v3Ui) EdgeCells(labels, selected, tint, onSelect = onSelect)
    else { ModCells(labels, { it == selected }, tint, labels.size, onSelect); Spacer(Modifier.height(10.dp)) }
}

/** Tabs stay in sync with a sideways swipe; each page still scrolls on its own. */
@Composable
private fun ColumnScope.ModTabPager(
    labels: List<String>, tab: Int, tint: Color, onTab: (Int) -> Unit,
    content: @Composable (Int) -> Unit
) {
    val pager = rememberPagerState(initialPage = tab.coerceIn(0, labels.lastIndex)) { labels.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { if (tab != pager.currentPage) onTab(pager.currentPage) }
    ModTabs(labels, pager.currentPage, tint) { i -> scope.launch { pager.animateScrollToPage(i) } }
    HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().mousePager(pager)) { page ->
        Box(Modifier.fillMaxSize()) { content(page) }
    }
}

private val CARD_PADDING = 12.dp

/** One thing in a list, in the color of whoever it's about. */
@Composable
private fun ModCard(tint: Color, liquidGlass: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val inside: @Composable () -> Unit = { Column(Modifier.fillMaxWidth().padding(CARD_PADDING), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }
    if (UiToggles.v3Ui) Box(Modifier.fillMaxWidth().v3ListRow(tint)) { inside() }
    else Box(Modifier.fillMaxWidth().glassPanel(liquidGlass, tint, RoundedCornerShape(20.dp))) { inside() }
}

@Composable
private fun ModList(content: LazyListScope.() -> Unit) = LazyColumn(
    Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (UiToggles.v3Ui) LIST_ROW_GAP else 10.dp), content = content
)

private fun LazyListScope.nothing(text: String) = item {
    Text(text, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
}

/** Whoever [did] is, as far as that's known by now. */
@Composable
internal fun rememberPerson(did: String): AuthorInfo {
    LaunchedEffect(did) { Moderation.learn(listOf(did)) }
    return Moderation.accounts[did] ?: AuthorInfo(did = did, handle = "", displayName = "", avatarUrl = null)
}

private fun openPerson(who: AuthorInfo) {
    if (who.handle.isBlank()) return
    ModPages.leave()
    LocalOverlays.openProfile?.invoke(who)
}

@Composable
private fun PersonLine(who: AuthorInfo, at: Long?, end: (@Composable () -> Unit)? = null, onClick: () -> Unit = { openPerson(who) }) {
    val tap = rememberHapticTap()
    Row(
        Modifier.fillMaxWidth().clickable(interactionSource = null, indication = null) { tap(); onClick() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        IconPicture(who.did, who.avatarUrl, Modifier.size(40.dp).clip(iconShape(who.did)).background(Color.Black))
        NameAndHandle(Modifier.weight(1f)) {
            PlainText(who.displayName.ifBlank { who.handle }.ifBlank { who.did }, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (who.handle.isNotBlank()) PlainText("@${who.handle}", color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (at != null) PlainText(formatRelativeTime(isoFromMillis(at * 1000)), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1)
        end?.invoke()
    }
}

/** The post it's about, if it's still there. */
@Composable
private fun PostOf(uri: String?, viewModel: MainViewModel, liquidGlass: Boolean, tint: Color) {
    if (uri == null) return
    if (isTheme(uri)) { ThemeOf(uri, tint); return }
    val post by produceState<MediaItem?>(null, uri) { value = viewModel.postForModeration(uri) }
    post?.let {
        Box(if (UiToggles.v3Ui) Modifier.border(1.dp, v3Fill(tint)).padding(1.dp) else Modifier) { HubPostTile(it, tint, liquidGlass, 120.dp) { ModPages.leave(); viewModel.openInboxPost(uri) } }
    }
}

/** The ones of them that are still there, side by side. */
@Composable
private fun PostsOf(uris: List<String>, viewModel: MainViewModel, liquidGlass: Boolean, tint: Color) {
    if (uris.size < 2) { PostOf(uris.firstOrNull(), viewModel, liquidGlass, tint); return }
    val posts by produceState(emptyList<MediaItem>(), uris) { value = viewModel.postsForModeration(uris) }
    if (posts.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(if (UiToggles.v3Ui) 0.dp else 6.dp)) {
        items(posts, key = { it.id }) { post ->
            Box(if (UiToggles.v3Ui) Modifier.border(1.dp, v3Fill(tint)).padding(1.dp) else Modifier) {
                HubPostTile(post, tint, liquidGlass, 120.dp) { ModPages.leave(); viewModel.openInboxPost(post.postUri) }
            }
        }
    }
}

private fun day(seconds: Long) = DateText.format(seconds * 1000, "MMM d, yyyy")

@Composable
private fun Line(text: String, strong: Boolean = false) =
    Text(text, color = Color.White, fontSize = if (strong) 15.sp else 13.sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal)
/** Something a person wrote. */
@Composable
private fun Words(text: String) = PlainText(text, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp)

/** What was done, why, and what came of it. */
@Composable
private fun ActionLines(action: ModAction, viewModel: MainViewModel, liquidGlass: Boolean, tint: Color) {
    PlainText(action.limits.mapNotNull { ModLimit.of(it) }.map { tr(it.done) }.joinToString(", "), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    action.until?.let { Line("Until ${day(it)}") }
    Words(action.reason)
    PostsOf(action.posts, viewModel, liquidGlass, tint)
    action.by?.let { ByLine("By", it) }
    action.appeal?.let { appeal ->
        Line(if (appeal.decided == null) "Appealed" else if (appeal.accepted == true) "Appeal Accepted" else "Appeal Declined", strong = true)
        action.appeal_text?.let { Words(it) }
        appeal.answer?.let { Words(it) }
        action.appeal_by?.let { ByLine("By", it) }
    }
    action.undone?.let { undone ->
        // (An accepted appeal has said so already.)
        if (action.appeal?.accepted != true || undone.why != action.appeal.answer) {
            Line("Undone ${day(undone.at)}", strong = true)
            undone.why?.let { Words(it) }
            action.undone_by?.let { ByLine("By", it) }
        }
    }
}

@Composable
private fun ByLine(label: String, did: String) {
    val who = rememberPerson(did)
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Line(label)
        PlainText(if (who.handle.isBlank()) did else "@${who.handle}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Where something's written. v3: flat, from edge to edge of what it's in
 *  ([inCard]: a card's own edges, past its padding), with [end] filling its end. */
@Composable
private fun ModField(
    value: String, onChange: (String) -> Unit, placeholder: String, tint: Color, singleLine: Boolean = false,
    inCard: Boolean = false, icon: ImageVector? = null, end: (@Composable () -> Unit)? = null
) {
    val focus = remember { FocusRequester() }
    // (All of it can be tapped to write, not only the line there is so far.)
    val tapped = Modifier.clickable(interactionSource = null, indication = null) { focus.requestFocus() }
    if (!UiToggles.v3Ui) {
        LocalTextField(
            value, onChange, placeholder, tint, tapped, singleLine = singleLine,
            minHeight = if (singleLine) 44.dp else 72.dp, maxHeight = if (singleLine) Dp.Unspecified else 200.dp, focusRequester = focus
        )
        return
    }
    val line = v3Fill(tint)
    Row(
        (if (inCard) Modifier.layout { measurable, constraints ->
            val past = CARD_PADDING.roundToPx()
            val placed = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * past, maxWidth = constraints.maxWidth + 2 * past))
            layout(constraints.maxWidth, placed.height) { placed.place(-past, 0) }
        } else Modifier).fillMaxWidth().v3Surface(tint).then(
            // (The card's outline is at its sides already.)
            if (inCard) Modifier.drawBehind {
                val h = 1.dp.toPx()
                drawRect(line, size = Size(size.width, h)); drawRect(line, Offset(0f, size.height - h), Size(size.width, h))
            } else Modifier.border(1.dp, line)
        ).then(tapped).height(IntrinsicSize.Min).heightIn(min = if (singleLine) 48.dp else 88.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.padding(start = 14.dp).size(20.dp))
        BasicTextField(
            value, onChange, singleLine = singleLine, cursorBrush = SolidColor(Color.White),
            textStyle = LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 15.sp, lineHeight = 20.sp)),
            modifier = Modifier.weight(1f).heightIn(max = 200.dp).padding(horizontal = CARD_PADDING, vertical = if (singleLine) 0.dp else 12.dp).focusRequester(focus)
        ) { field ->
            if (value.isEmpty()) Text(placeholder, color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            field()
        }
        end?.invoke()
    }
}

/** Words to write, and what can be done with them. */
@Composable
private fun WriteAndSend(placeholder: String, labels: List<String>, liquidGlass: Boolean, tint: Color, max: Int = 1000, send: suspend (Int, String) -> Unit) {
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ModField(text, { text = it.take(max) }, placeholder, tint, inCard = true)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, label ->
            LocalPillButton(label, liquidGlass, tint, { scope.tryTo({ busy = it }) { send(i, text.trim()) } }, Modifier.weight(1f), enabled = text.isNotBlank() && !busy)
        }
    }
}

/** "Do you agree?", and how many do. */
@Composable
private fun VoteRow(action: ModAction, mine: Boolean?, tint: Color, onVote: (Boolean?) -> Unit) {
    val tap = rememberHapticTap()
    @Composable
    fun Side(icon: ImageVector, label: String, count: Int, which: Boolean, modifier: Modifier) {
        val on = mine == which
        val v3 = UiToggles.v3Ui
        val shape = RoundedCornerShape(12.dp)
        val ink = if (on && v3) v3Fill(tint) else Color.White
        Row(
            modifier.height(38.dp).clip(shape)
                .then(if (!v3) Modifier.popupButtonFill(tint, shape, strong = on) else if (on) Modifier.background(v3Picked(tint)) else Modifier.v3Surface(tint, filled = true, shape = shape))
                .clickable { tap(); onVote(if (on) null else which) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            Icon(icon, contentDescription = label, tint = ink, modifier = Modifier.size(18.dp))
            PlainText("$count", color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    Line("Do you agree with this moderation action?")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Side(Icons.Default.ThumbUp, "Agree", action.agree, true, Modifier.weight(1f))
        Side(Icons.Default.ThumbDown, "Disagree", action.disagree, false, Modifier.weight(1f))
    }
}

/** A list of actions that's asked for a page at a time. */
private class Actions(val ask: suspend (Long?) -> Pair<List<ModAction>, Long?>) {
    val all = mutableStateListOf<ModAction>()
    var next by mutableStateOf<Long?>(null)
    var asked by mutableStateOf(false)
    var failed by mutableStateOf(false)
    private var asking = false

    suspend fun more(again: Boolean = false) {
        if (asking || !again && asked && next == null) return
        asking = true
        try {
            val (found, cursor) = ask(if (again) null else next)
            if (again) all.clear()
            all += found
            next = cursor; asked = true; failed = false
            Moderation.learn(found.flatMap { listOfNotNull(it.did, it.by, it.undone_by, it.appeal_by) })
        } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true } finally { asking = false }
    }
}

/** The lists of actions, as they last were: there at once when they're opened again. */
private val keptActions = HashMap<String, Actions>()
@Composable
private fun rememberActions(name: String, ask: suspend (Long?) -> Pair<List<ModAction>, Long?>): Actions {
    val key = "$name:${LocalOverlays.selfDid}"
    return remember(key) { keptActions.getOrPut(key) { Actions(ask) } }
}

private const val UNREACHED = "Couldn't reach Stellar"

// ── Transparency ──

@Composable
private fun TransparencyPage(viewModel: MainViewModel, liquidGlass: Boolean, tint: Color) = ModFrame("Transparency", liquidGlass, tint) {
    ModTabPager(listOf("Actions", "Tags", "Terms of Service"), ModPages.openTab, tint, { ModPages.openTab = it }) { page ->
        when (page) {
            1 -> TagsKept(liquidGlass, tint)
            2 -> ModList { items(STELLAR_TERMS) { ModCard(tint, liquidGlass) { TermsPart(it) } } }
            else -> TransparencyActions(viewModel, liquidGlass)
        }
    }
}

@Composable
private fun TransparencyActions(viewModel: MainViewModel, liquidGlass: Boolean) {
    val scope = rememberCoroutineScope()
    val list = rememberActions("public") { Moderation.remote?.actions(it) ?: (emptyList<ModAction>() to null) }
    val votes = remember { mutableStateMapOf<Long, Boolean>() }
    val asked = remember { HashSet<Long>() }
    LaunchedEffect(ModPages.changes) { list.more(again = true); Moderation.check(force = true) }
    LaunchedEffect(list.all.size) {
        val new = list.all.map { it.id }.filter { asked.add(it) }
        if (new.isNotEmpty()) try { votes += Moderation.remote?.votes(new).orEmpty() } catch (e: CancellationException) { throw e } catch (_: Exception) { asked -= new.toSet() }
    }
    fun vote(action: ModAction, how: Boolean?) {
        val was = votes[action.id]
        fun show(from: Boolean?, to: Boolean?) {
            if (to == null) votes -= action.id else votes[action.id] = to
            val at = list.all.indexOfFirst { it.id == action.id }
            if (at >= 0) list.all[at] = list.all[at].let { a ->
                fun moved(which: Boolean) = (if (to == which) 1 else 0) - (if (from == which) 1 else 0)
                a.copy(agree = a.agree + moved(true), disagree = a.disagree + moved(false))
            }
        }
        show(was, how)
        scope.tryTo { try { Moderation.vote(action.id, how) } catch (e: Exception) { show(how, was); throw e } }
    }
    val mine = Moderation.mine
    ModList {
        // What holds for you comes first, with the way to appeal it.
        items(mine, key = { "mine${it.id}" }) { action ->
            val who = rememberPerson(action.did)
            val color = rememberAuthorProfileTint(who.did, who.avatarUrl)
            ModCard(color, liquidGlass) {
                PersonLine(who, action.at)
                ActionLines(action, viewModel, liquidGlass, color)
                AppealField(action, liquidGlass, color)
            }
        }
        items(list.all.filter { a -> mine.none { it.id == a.id } }, key = { it.id }) { action ->
            val who = rememberPerson(action.did)
            val color = rememberAuthorProfileTint(who.did, who.avatarUrl)
            ModCard(color, liquidGlass) {
                PersonLine(who, action.at)
                ActionLines(action, viewModel, liquidGlass, color)
                VoteRow(action, votes[action.id], color) { vote(action, it) }
            }
        }
        if (list.next != null) item(key = "more${list.next}") { LaunchedEffect(Unit) { list.more() } }
        if (list.failed && list.all.isEmpty()) nothing(UNREACHED)
        else if (list.asked && list.all.isEmpty() && mine.isEmpty()) nothing("Nothing yet")
    }
}

/** Where what somebody tags is kept, and who can see it. */
@Composable
private fun TagsKept(liquidGlass: Boolean, tint: Color) = ModList {
    item {
        ModCard(tint, liquidGlass) {
            Line("Tags you add", strong = true)
            Line("They're saved publicly in your account, and so are your votes. Anyone can see who added them.")
        }
    }
    item {
        ModCard(tint, liquidGlass) {
            Line("AI tags", strong = true)
            Line("They're saved in a private Space in your account, for posts you like and posts you view. Stellar's server adds them to everyone's tags without keeping who they came from.")
            Line("AI tagging is off for accounts without Spaces.")
            Line("Search and a post's Tags page only show them if you turn on Show AI Tag Result in Settings.")
        }
    }
    // (What tagsOf and judge in appview/src/tags.js and born.js say.)
    item {
        ModCard(tint, liquidGlass) {
            Line("How votes work", strong = true)
            Line("Accounts have to be at least a week old to tag or vote on tags.")
            Line("A tag is on a post as soon as someone adds it, and adding it counts as a like. Every vote counts the same, whoever it's from. What only an AI found starts without a like.")
            Line("A tag with more dislikes than likes is left out of search and shown as \"Not in search\" under the post. It's back in search once it doesn't have more dislikes any more.")
            Line("Accounts on the same device share one vote on each tag of a post.")
            Line("Votes are counted once a day.")
        }
    }
    item {
        ModCard(tint, liquidGlass) {
            Line("Approved and removed tags", strong = true)
            Line("Trusted taggers, admins and the owner can approve or remove a tag on any post. An approved tag stays in search and can't be voted on. A removed tag is off the post, and nobody can add it again until one of them allows it.")
            Line("A tag added by a trusted tagger, an admin or the owner is approved as soon as it's counted.")
            Line("Admins and the owner can change any of these decisions. A trusted tagger can't change an admin's.")
            Line("Tap Delete on a tag you added to take it back.")
        }
    }
    // (What TRUST in appview/src/tags.js, "trusted" in mod.js and
    // BY_HAND in pace.js say.)
    item {
        ModCard(tint, liquidGlass) {
            Line("What trusted taggers can do", strong = true)
            Line("Link tags: give a tag another name, or make it add or suggest other tags. They can also remove any link.")
            Line("Approve or remove tags on any post.")
            Line("Tag as fast as they like, by hand, in bulk or with AI. Everyone can tag in bulk, but it counts at the normal speed below.")
        }
    }
    item {
        ModCard(tint, liquidGlass) {
            Line("Becoming a trusted tagger", strong = true)
            Line("An admin approves them after 30 days, 500 tags on 100 posts with 95% still there, and 3 other people agreeing with them. Stellar's owner can also invite anyone.")
            Line("If more than 10% of what they tag after that is voted off, they lose all of this until an admin has looked at it. An admin can also remove them, and undo their links and bulk tags.")
        }
    }
    item {
        ModCard(tint, liquidGlass) {
            Line("Tagging speed", strong = true)
            Line("There's no limit on how much you can tag. Tags added faster than about 10 posts a minute are counted later.")
        }
    }
}

@Composable
private fun NoticePage(id: Long, viewModel: MainViewModel, liquidGlass: Boolean, tint: Color) = ModFrame("Moderation", liquidGlass, tint) {
    val action = Moderation.notes.firstOrNull { it.id == id } ?: return@ModFrame
    ModList {
        item {
            ModCard(tint, liquidGlass) {
                ActionLines(action, viewModel, liquidGlass, tint)
                if (Moderation.holds(action)) AppealField(action, liquidGlass, tint)
            }
        }
    }
}

/** What was done, in a few words, and what came of it. */
internal fun ModAction.inShort() = limits.mapNotNull { ModLimit.of(it) }.joinToString(", ") { tr(it.done) }
internal fun ModAction.outcome(): String? = when {
    appeal?.accepted == true -> tr("Appeal Accepted")
    undone != null -> tr("Undone ${day(undone.at)}")
    appeal == null -> null
    else -> tr(if (appeal.decided == null) "Appealed" else "Appeal Declined")
}

/** Asking for [action] to be looked at again, unless that was done and nobody
 *  has answered yet. */
@Composable
private fun AppealField(action: ModAction, liquidGlass: Boolean, tint: Color) {
    if (action.appeal != null && action.appeal.decided == null) return
    WriteAndSend("Why should this be undone?", listOf("Appeal"), liquidGlass, tint, max = 3000) { _, text -> Moderation.appeal(action.id, text) }
}

// ── Moderation ──

@Composable
private fun ModerationPage(viewModel: MainViewModel, liquidGlass: Boolean, tint: Color) = ModFrame("Moderation", liquidGlass, tint) {
    val scope = rememberCoroutineScope()
    Moderation.me?.invite?.let { role ->
        var busy by remember { mutableStateOf(false) }
        ModCard(tint, liquidGlass) {
            Line(if (role == "admin") "You're invited to be an admin of Stellar" else "You're invited to be a trusted member of Stellar", strong = true)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LocalPillButton("Accept", liquidGlass, tint, { scope.tryTo({ busy = it }) { Moderation.join(true) } }, Modifier.weight(1f), enabled = !busy)
                LocalPillButton("Decline", liquidGlass, tint, { scope.tryTo({ busy = it }) { Moderation.join(false); ModPages.back() } }, Modifier.weight(1f), enabled = !busy)
            }
        }
    }
    if (!Moderation.staff) return@ModFrame
    ModTabPager(listOf("Reports", "Appeals", "History", "People"), ModPages.adminTab, tint, { ModPages.adminTab = it }) { page ->
        when (page) {
            0 -> ReportsTab(viewModel, liquidGlass)
            1 -> AppealsTab(viewModel, liquidGlass)
            2 -> HistoryTab(viewModel, liquidGlass)
            else -> PeopleTab(liquidGlass, tint)
        }
    }
}

/** [kept], which [ask] asks for again whenever something was done. True: it
 *  couldn't be, and says so if there's an old one to show. */
@Composable
private fun <T> rememberAsked(kept: () -> List<T>?, ask: suspend () -> Unit): Pair<List<T>?, Boolean> {
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(ModPages.changes) {
        try { ask(); failed = false } catch (e: CancellationException) { throw e } catch (e: Exception) {
            failed = true
            if (kept() != null) showPlatformToast(tr(e.message ?: UNREACHED))
        }
    }
    return kept() to failed
}

private fun <T> LazyListScope.orNothing(asked: Pair<List<T>?, Boolean>) {
    if (asked.first == null && asked.second) nothing(UNREACHED) else if (asked.first?.isEmpty() == true) nothing("Nothing yet")
}

@Composable
private fun ReportsTab(viewModel: MainViewModel, liquidGlass: Boolean) {
    val scope = rememberCoroutineScope()
    val asked = rememberAsked({ Moderation.reports }) { Moderation.askReports() }
    ModList {
        items(asked.first.orEmpty(), key = { it.id }) { report ->
            val who = rememberPerson(report.did)
            val color = rememberAuthorProfileTint(who.did, who.avatarUrl)
            var busy by remember { mutableStateOf(false) }
            ModCard(color, liquidGlass) {
                PersonLine(who, report.at)
                Words(report.text)
                PostOf(report.post, viewModel, liquidGlass, color)
                ByLine("Reported by", report.by)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LocalPillButton("Moderate", liquidGlass, color, { ModPages.go(ModPage.Act(who, listOfNotNull(report.post), report.id)) }, Modifier.weight(1f))
                    LocalPillButton("Dismiss", liquidGlass, color, { scope.tryTo({ busy = it }) { Moderation.close(report.id); Moderation.reports = Moderation.reports?.filter { it.id != report.id }; ModPages.changes++ } }, Modifier.weight(1f), enabled = !busy)
                }
            }
        }
        orNothing(asked)
    }
}

@Composable
private fun AppealsTab(viewModel: MainViewModel, liquidGlass: Boolean) {
    val asked = rememberAsked({ Moderation.appeals }) { Moderation.askAppeals() }
    ModList {
        items(asked.first.orEmpty(), key = { it.id }) { appeal ->
            val who = rememberPerson(appeal.action.did)
            val color = rememberAuthorProfileTint(who.did, who.avatarUrl)
            ModCard(color, liquidGlass) {
                PersonLine(who, appeal.action.at)
                ActionLines(appeal.action, viewModel, liquidGlass, color)
                if (appeal.yours) Line("Somebody else has to decide on this one")
                else WriteAndSend("Reason", listOf("Accept", "Decline"), liquidGlass, color) { i, text ->
                    Moderation.decide(appeal.id, accept = i == 0, answer = text)
                    Moderation.appeals = Moderation.appeals?.filter { it.id != appeal.id }
                    ModPages.changes++
                }
            }
        }
        orNothing(asked)
    }
}

@Composable
private fun HistoryTab(viewModel: MainViewModel, liquidGlass: Boolean) {
    val list = rememberActions("history") { Moderation.remote?.history(it) ?: (emptyList<ModAction>() to null) }
    LaunchedEffect(ModPages.changes) { list.more(again = true) }
    var undoing by remember { mutableStateOf<Long?>(null) }
    ModList {
        items(list.all, key = { it.id }) { action ->
            val who = rememberPerson(action.did)
            val color = rememberAuthorProfileTint(who.did, who.avatarUrl)
            ModCard(color, liquidGlass) {
                PersonLine(who, action.at)
                ActionLines(action, viewModel, liquidGlass, color)
                // (Your own is somebody else's to undo, unless you're the owner.)
                if (action.undone == null && (Moderation.role == "owner" || action.by != LocalOverlays.selfDid)) {
                    if (undoing == action.id) WriteAndSend("Reason", listOf("Undo"), liquidGlass, color) { _, text -> Moderation.undo(action.id, text); undoing = null; ModPages.changes++ }
                    else LocalPillButton("Undo", liquidGlass, color, { undoing = action.id })
                }
            }
        }
        if (list.next != null) item(key = "more${list.next}") { LaunchedEffect(Unit) { list.more() } }
        if (list.failed && list.all.isEmpty()) nothing(UNREACHED) else if (list.asked && list.all.isEmpty()) nothing("Nothing yet")
    }
}

@Composable
private fun PeopleTab(liquidGlass: Boolean, tint: Color) {
    val owner = Moderation.role == "owner"
    val asked = rememberAsked({ Moderation.people }) { Moderation.askPeople() }
    var adding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<AuthorInfo>>(emptyList()) }
    var picked by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        if (query.isBlank()) { found = emptyList(); return@LaunchedEffect }
        delay(250)
        try { found = Moderation.remote?.search(query.trim()).orEmpty() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }
    /** Shown as done at once, and taken back if it couldn't be. */
    fun give(did: String, role: String?) {
        val before = Moderation.people
        val was = before?.firstOrNull { it.did == did }
        // (Being an admin is always asked first, see "invite" in mod.js.)
        val now = role?.let { ModPerson(did, it, joined = was?.joined == true && (it != "admin" || was.role == "admin")) }
        Moderation.people = before.orEmpty().let { all -> if (now == null) all.filter { it.did != did } else if (was != null) all.map { if (it.did == did) now else it } else all + now }
        picked = null; adding = false; query = ""
        Moderation.doing.tryTo {
            try { Moderation.invite(did, role) } catch (e: Exception) { Moderation.people = before; throw e }
            ModPages.changes++
        }
    }
    @Composable
    fun Person(who: AuthorInfo, role: String?, joined: Boolean, paused: Boolean = false) {
        val color = rememberAuthorProfileTint(who.did, who.avatarUrl)
        val roles = listOf("admin", "trusted")
        ModCard(color, liquidGlass) {
            PersonLine(who, null, end = {
                if (role != null) Line(if (!joined) "Invited" else when (role) { "owner" -> "Owner"; "admin" -> "Admin"; else -> if (paused) "Paused" else "Trusted" })
            }) { if (role == "trusted") ModPages.go(ModPage.Tagger(who)) else if (owner && role != "owner") picked = who.did.takeIf { it != picked } else openPerson(who) }
            if (picked == who.did) ModCells(listOf("Admin", "Trusted") + if (role != null) listOf("Remove") else emptyList(), { roles.getOrNull(it) == role && role != null }, color, 3) { i ->
                if (roles.getOrNull(i) != role || role == null) give(who.did, roles.getOrNull(i))
            }
        }
    }
    ModList {
        if (owner) item(key = "add") {
            if (!adding) {
                if (UiToggles.v3Ui) ModCells(listOf("Add People"), { true }, tint, 1) { adding = true }
                else LocalPillButton("Add People", liquidGlass, tint, { adding = true }, Modifier.fillMaxWidth(), height = 44.dp)
            }
            else if (UiToggles.v3Ui) ModField(query, { query = it }, "Search", tint, singleLine = true, icon = Icons.Default.Search) {
                val tap = rememberHapticTap()
                Box(Modifier.size(48.dp).clickable { tap(); adding = false; query = "" }, contentAlignment = Alignment.Center) { Icon(Icons.Default.Close, contentDescription = tr("Close"), tint = Color.White, modifier = Modifier.size(20.dp)) }
            }
            else Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { ModField(query, { query = it }, "Search", tint, singleLine = true) }
                ProfileBackBubble(liquidGlass, tint, null, Icons.Default.Close, "Close") { adding = false; query = "" }
            }
        }
        val people = asked.first.orEmpty()
        if (adding) items(found.filter { f -> people.none { it.did == f.did } }, key = { "found${it.did}" }) { Person(it, null, false) }
        else {
            // Whose tags say they could be a trusted tagger.
            items(Moderation.waiting, key = { "ready$it" }) { did ->
                val who = rememberPerson(did)
                ModCard(rememberAuthorProfileTint(did, who.avatarUrl), liquidGlass) { PersonLine(who, null, end = { Line("Ready to be trusted") }) { ModPages.go(ModPage.Tagger(who)) } }
            }
            items(people, key = { it.did }) { Person(rememberPerson(it.did), it.role, it.joined, it.paused) }
        }
        if (asked.first == null && asked.second) nothing(UNREACHED)
    }
}

/** What says whether someone is a trusted tagger: how their tags did, who
 *  agreed with them, and the last things they tagged. */
@Composable
private fun TaggerPage(who: AuthorInfo, viewModel: MainViewModel, liquidGlass: Boolean, tint: Color) = ModFrame("Trusted Tagger", liquidGlass, tint) {
    val scope = rememberCoroutineScope()
    val t by produceState<com.mediaviewer.network.ModAnswer?>(null, who.did, ModPages.changes) {
        value = try { Moderation.remote?.tagger(who.did)?.also { a -> Moderation.learn(a.agreed.map { it.did }) } } catch (e: CancellationException) { throw e } catch (e: Exception) { showPlatformToast(tr(e.message ?: UNREACHED)); null }
    }
    LaunchedEffect(ModPages.changes) { try { Moderation.askPeople() } catch (e: CancellationException) { throw e } catch (_: Exception) {} }
    val people = Moderation.people.orEmpty()
    val recent by produceState<List<Pair<String, List<String>>>>(emptyList(), who.did) { value = viewModel.lastTagged(who.did) }
    val now = people.firstOrNull { it.did == who.did && it.role == "trusted" }
    var busy by remember { mutableStateOf(false) }
    val edge = if (UiToggles.v3Ui) 12.dp else 0.dp
    fun say(yes: Boolean, undo: Boolean = false) = scope.tryTo({ busy = it }) { Moderation.trust(who.did, yes, undo); ModPages.changes++; ModPages.back() }
    Box(Modifier.weight(1f)) {
        ModList {
            item { ModCard(tint, liquidGlass) { PersonLine(who, null) } }
            val a = t ?: return@ModList
            item {
                ModCard(tint, liquidGlass) {
                    val all = a.good + a.bad
                    Line(if (all == 0) "No tags yet" else "${a.good * 100 / all}% of ${DateText.groupedInteger(all.toLong())} tags still there", strong = true)
                    Line("On ${DateText.groupedInteger(a.posts.toLong())} posts")
                    a.since?.let { Line("Since ${day(it)}") }
                }
            }
            if (a.agreed.isNotEmpty()) item {
                ModCard(tint, liquidGlass) {
                    Line(if (a.agreed.size == 1) "Agreed with by 1 person" else "Agreed with by ${a.agreed.size} people", strong = true)
                    a.agreed.take(20).forEach { by -> PersonLine(rememberPerson(by.did), null, end = { Line(DateText.groupedInteger(by.tags.toLong())) }) }
                }
            }
            if (a.links.isNotEmpty()) item {
                ModCard(tint, liquidGlass) {
                    Line("Links", strong = true)
                    a.links.take(50).forEach { l -> Words("${l.tag} ${if (l.kind == "is") "=" else if (l.kind == "adds") "+" else "→"} ${l.other}") }
                }
            }
            items(recent, key = { it.first }) { (uri, tags) ->
                ModCard(tint, liquidGlass) {
                    PostOf(uri, viewModel, liquidGlass, tint)
                    Words(tags.joinToString(", "))
                }
            }
        }
    }
    Row(Modifier.padding(horizontal = edge, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (now == null) {
            LocalPillButton("Not Yet", liquidGlass, tint, { say(false) }, Modifier.weight(1f), enabled = !busy, height = 44.dp)
            LocalPillButton("Approve", liquidGlass, tint, { say(true) }, Modifier.weight(1f), enabled = !busy, height = 44.dp)
        } else {
            LocalPillButton("Remove", liquidGlass, tint, {
                LocalOverlays.confirm = ConfirmRequest("Remove @${who.handle}?", "", "Remove", tint, destructive = false) { say(false).join() }
            }, Modifier.weight(1f), enabled = !busy, height = 44.dp)
            LocalPillButton("Remove and Undo", liquidGlass, tint, {
                LocalOverlays.confirm = ConfirmRequest("Remove and Undo?", "Every link they made, and every tag they gave many posts at once, is taken back.", "Remove", tint, destructive = false) { say(false, undo = true).join() }
            }, Modifier.weight(1f), enabled = !busy, height = 44.dp)
            if (now.paused) LocalPillButton("Approve", liquidGlass, tint, { say(true) }, Modifier.weight(1f), enabled = !busy, height = 44.dp)
        }
    }
}

// ── Doing something ──

@Composable
private fun TagHistoryPage(post: String, liquidGlass: Boolean, tint: Color) = ModFrame("History", liquidGlass, tint) {
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<com.mediaviewer.network.TagDecision>?>(null) }
    LaunchedEffect(post) { scope.tryTo { all = Moderation.judged(post) } }
    ModList {
        if (all?.isEmpty() == true) nothing("Nothing here")
        items(all.orEmpty()) { d ->
            val who = rememberPerson(d.by)
            ModCard(rememberAuthorProfileTint(who.did, who.avatarUrl), liquidGlass) {
                PersonLine(who, d.at)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Line(if (d.ok == null) "Decision taken back" else if (d.ok) "Approved" else "Removed")
                    PlainText(d.tag, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun AddersPage(page: ModPage.Adders, liquidGlass: Boolean, tint: Color) = ModFrame("Added by", liquidGlass, tint) {
    ModList {
        items(page.people, key = { it }) { did ->
            val who = rememberPerson(did)
            ModCard(rememberAuthorProfileTint(who.did, who.avatarUrl), liquidGlass) { PersonLine(who, null) { ModPages.go(ModPage.Act(who, listOf(page.post), null)) } }
        }
    }
}

private const val DAY = 86_400L
/** (The AppView's own number, mod.js.) */
private const val MAX_POSTS = 100
private val LENGTHS = listOf("Indefinitely" to null, "1 Day" to DAY, "1 Week" to 7 * DAY, "1 Month" to 30 * DAY)

@Composable
private fun ActPage(page: ModPage.Act, viewModel: MainViewModel, liquidGlass: Boolean, tint: Color) = ModFrame("Moderate", liquidGlass, tint) {
    // (Only the account's id is known when it's opened from a tag.)
    val who = if (page.who.handle.isBlank()) rememberPerson(page.who.did) else page.who
    val scope = rememberCoroutineScope()
    var limits by remember { mutableStateOf(emptySet<ModLimit>()) }
    var length by remember { mutableIntStateOf(0) }
    var reason by remember { mutableStateOf("") }
    var link by remember { mutableStateOf(page.posts.joinToString("\n")) }
    var busy by remember { mutableStateOf(false) }
    // (Spaces or lines between them.)
    val links = remember(link) { link.split(Regex("\\s+")).filter { it.isNotBlank() } }
    // (What it was opened with is right: a tag of theirs is on someone else's post.)
    val posts = remember(link, who) { links.mapNotNull { l -> l.takeIf { it in page.posts } ?: postOf(l, who) }.distinct() }
    val allTheirs = links.all { it in page.posts || postOf(it, who) != null }
    val theme = isTheme(posts.singleOrNull())
    val edge = if (UiToggles.v3Ui) 12.dp else 0.dp
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ModCard(tint, liquidGlass) { PersonLine(who, null) }
        // (A ban is all of the others.)
        val choices = if (theme) listOf(ModLimit.THEME) + (ModLimit.entries - ModLimit.THEME) else ModLimit.entries - ModLimit.THEME
        ModCells(choices.map { it.label }, { choices[it] in limits }, tint, 2) { i ->
            val limit = choices[i]
            limits = when {
                limit in limits -> limits - limit
                limit == ModLimit.APP -> setOf(limit)
                else -> limits - ModLimit.APP + limit
            }
        }
        ModCells(LENGTHS.map { it.first }, { it == length }, tint, 2) { length = it }
        Column(verticalArrangement = Arrangement.spacedBy(if (UiToggles.v3Ui) 1.dp else 12.dp)) {
            ModField(reason, { reason = it.take(1000) }, "Reason", tint)
            ModField(link, { link = it }, "Link to post(s) (optional)", tint)
        }
        Column(Modifier.padding(horizontal = edge), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!allTheirs) Line("That isn't a post of theirs")
            if (posts.size > MAX_POSTS) Line("Up to $MAX_POSTS posts at once")
            PostsOf(posts, viewModel, liquidGlass, tint)
        }
    }
    // (The link isn't to one any more.)
    LaunchedEffect(theme) { if (!theme) limits = limits - ModLimit.THEME }
    val onlyTheme = limits == setOf(ModLimit.THEME)
    val ready = limits.isNotEmpty() && reason.isNotBlank() && allTheirs && posts.size <= MAX_POSTS && !busy
    LocalPillButton(if (ModLimit.APP in limits) "Ban Account" else if (onlyTheme) "Remove Theme" else "Restrict Account", liquidGlass, tint, {
        // Everyone will see it, so it's asked once more.
        LocalOverlays.confirm = ConfirmRequest(
            if (ModLimit.APP in limits) "Ban @${who.handle}?" else if (onlyTheme) "Remove this theme?" else "Restrict @${who.handle}?",
            "This is shown on the Transparency page.", if (ModLimit.APP in limits) "Ban" else if (onlyTheme) "Remove" else "Restrict", tint, destructive = false
        ) {
            scope.tryTo({ busy = it }) {
                Moderation.act(who.did, limits, reason.trim(), posts, LENGTHS[length].second?.let { currentTimeMillis() / 1000 + it }, page.report)
                ModPages.changes++
                ModPages.back()
            }.join()
        }
    }, Modifier.fillMaxWidth().padding(horizontal = edge, vertical = 12.dp), enabled = ready, height = 44.dp)
}

/** The post of [who] that [link] is (Bluesky's own links, or the post's
 *  address), as its address. */
internal fun postOf(link: String, who: AuthorInfo): String? {
    // (Or a theme's address: that's how a report of one comes.)
    if (isTheme(link) && link.startsWith("at://${who.did}/")) return link
    val (whose, key) = Regex("^(?:at://([^/]+)/app\\.bsky\\.feed\\.post/|https?://bsky\\.app/profile/([^/]+)/post/)([A-Za-z0-9._:~-]+)/?(?:[?#].*)?$").find(link.trim())
        ?.let { (it.groupValues[1] + it.groupValues[2]) to it.groupValues[3] } ?: return null
    return if (whose == who.did || whose.equals(who.handle, ignoreCase = true)) "at://${who.did}/app.bsky.feed.post/$key" else null
}

// ── Banned ──

/** All there is of the app for an account that's banned: why, until when, and
 *  the way to appeal it. In both looks. */
@Composable
internal fun BannedPage(viewModel: MainViewModel, ban: ModAction) {
    val glass by viewModel.liquidGlass.collectAsState()
    val liquidGlass = glass || UiToggles.v3Ui
    val others by viewModel.otherBskyAccounts.collectAsState()
    val self by viewModel.selfProfile.collectAsState()
    val tint = rememberSelfTint(self?.author?.avatarUrl, NeutralGlassTint)
    // (It may be undone, or over, while it's being looked at.)
    LaunchedEffect(ban.id) {
        while (true) { Moderation.check(); delay(60_000) }
    }
    Box(Modifier.fillMaxSize().background(dimSpaceColor(tint)).blockClicksBehind()) {
        SpaceSky(tint, Modifier.matchParentSize())
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navBarSpace).imePadding().landscapeReadable().verticalScroll(rememberScrollState())
                .padding(horizontal = if (UiToggles.v3Ui) 0.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(Modifier.height(rememberTopCutoutClearance() + 6.dp))
            Text("Your account is banned from Stellar", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp))
            ModCard(tint, liquidGlass) {
                ActionLines(ban, viewModel, liquidGlass, tint)
                AppealField(ban, liquidGlass, tint)
            }
            others.forEach { other ->
                val who = AuthorInfo(did = other.did, handle = other.handle, displayName = other.displayName, avatarUrl = other.avatarUrl)
                ModCard(rememberAuthorProfileTint(who.did, who.avatarUrl), liquidGlass) { PersonLine(who, null) { viewModel.switchBskyAccount(other.did) } }
            }
            LocalPillButton("Log Out", liquidGlass, tint, { viewModel.logoutBluesky() }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), height = 44.dp)
            Spacer(Modifier.height(12.dp))
        }
    }
}
