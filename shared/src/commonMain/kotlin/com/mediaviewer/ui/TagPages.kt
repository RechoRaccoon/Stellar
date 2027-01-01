package com.mediaviewer.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.model.MediaItem
import com.mediaviewer.network.AppView
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.compat.navBarSpace
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.background
import com.mediaviewer.util.DateText
import com.mediaviewer.util.Moderation
import com.mediaviewer.util.PostTags
import com.mediaviewer.util.TagCloud
import com.mediaviewer.util.TagNames
import com.mediaviewer.util.UiToggles
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A tag as it's read: with spaces, like words. */
private fun count(n: Int) = DateText.groupedInteger(n.toLong())

/** How tall a row of a list of tags is. */
private val TAG_ROW = 44.dp

/** A black row with a line in the color under it, like the next one. */
private fun Modifier.tagRow(tint: Color): Modifier {
    val line = v3Fill(tint)
    return this.fillMaxWidth().v3Surface(tint).drawBehind { drawRect(line, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
}

/** One of the buttons at the end of a row: lit once it's on. */
@Composable
private fun RowButton(icon: ImageVector, label: String, on: Boolean, tint: Color, number: Int? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val ink = if (on) v3Fill(tint) else Color.White.copy(alpha = if (enabled) 1f else 0.35f)
    Row(
        Modifier.width(if (number != null) VOTE_BUTTON else ROW_BUTTON).fillMaxHeight().padding(bottom = 1.dp).then(if (on) Modifier.background(Color.White) else Modifier)
            .clickable(interactionSource = null, indication = null, enabled = enabled) { tap(); onClick() },
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = tr(label), tint = ink, modifier = Modifier.size(18.dp))
        if (number != null) PlainText(count(number), color = ink, fontSize = 13.sp, maxLines = 1)
    }
}
private val ROW_BUTTON = 40.dp
private val VOTE_BUTTON = 52.dp

// ── Under a post ──

/** One tag of a post as its list has it. [from]: what added it. */
private class ShownTag(val tag: String, val from: String?, val words: List<String>, val posts: Int?, val ai: Boolean, val state: String? = null)

private const val LOW = "Not in search"
private const val REMOVED = "Removed"

private const val APPROVED = "Approved"

/** Decides on [tag] of [post] for everyone: approved, removed, or (null) up to
 *  the votes again. [names]: each one it was given. */
internal suspend fun judge(post: String, tag: String, names: List<String>, ok: Boolean?) {
    Moderation.judge(post, names, ok)
    // (Here at once, though GET /tagged can still be the old cached answer.)
    TagCloud.noteJudged(post, tag, ok)
}

/** The way to everything that was decided about this post's tags. */
@Composable
private fun HistoryRow(tint: Color, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Row(
        Modifier.tagRow(tint).height(TAG_ROW).clickable(interactionSource = null, indication = null) { tap(); onClick() }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Default.History, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text("History", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** How many like and dislike it, for whoever decides instead. */
@Composable
private fun Votes(likes: Int, dislikes: Int) = Row(
    Modifier.padding(end = 6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically
) {
    val ink = Color.White.copy(alpha = 0.72f)
    Icon(Icons.Default.ThumbUp, contentDescription = tr("Like"), tint = ink, modifier = Modifier.size(12.dp))
    PlainText(count(likes), color = ink, fontSize = 13.sp, maxLines = 1)
    Spacer(Modifier.width(3.dp))
    Icon(Icons.Default.ThumbDown, contentDescription = tr("Dislike"), tint = ink, modifier = Modifier.size(12.dp))
    PlainText(count(dislikes), color = ink, fontSize = 13.sp, maxLines = 1)
}

/** Opens the Moderate page for whoever gave [post] a tag ([words]: each name
 *  it was given), or a list of them to pick from. */
internal suspend fun moderateTag(post: String, words: List<String>) {
    val people = Moderation.addedBy(post, words).filter { it != LocalOverlays.selfDid }
    if (people.isEmpty()) error("Nobody added this tag")
    Moderation.learn(people)
    ModPages.go(people.singleOrNull()?.let { ModPage.Act(Moderation.accounts[it] ?: AuthorInfo(it, "", "", null), listOf(post), null) } ?: ModPage.Adders(people, post))
}

/** v3: a post's tags, one under the other (what only an AI found last), each with what it's worth: how many
 *  posts have it, and your vote. A tap opens the tag's own page. */
@Composable
internal fun PostTagList(item: MediaItem, tint: Color, canEdit: Boolean, modifier: Modifier = Modifier) {
    val uri = item.postUri
    val all = TagCloud.everyones[uri]
    val said = TagCloud.mine[uri]
    val localAi = TagCloud.here[uri]
    val byAi = TagCloud.onlyAi(uri)
    // (Off, what only an AI found stays off this list, implied and voted-down ones too.)
    val hidden = TagCloud.hiddenAi(uri)
    val gone = TagCloud.deleted[uri].orEmpty()
    // (What you posted it with: the AppView only has it once it's added up.)
    val posted = TagCloud.authored[uri]
    val scope = rememberCoroutineScope()
    val may = Moderation.links
    val showAi = UiToggles.aiTagResults
    val approvedNow = TagCloud.approvedOn(uri)
    val tags = remember(item.tags, all, said, posted, localAi, byAi, hidden, gone, may, showAi, approvedNow) {
        val names = all?.words.orEmpty().entries.flatMap { (name, words) -> words.map { it to name } }.toMap()
        val from = all?.from.orEmpty()
        // (What you said is there at once, though everyone else has it tomorrow.
        // AI tags too: /tagged names them in [ai], and this device's finds in [here].)
        val own = (item.tags.split(" ") + posted.orEmpty() + said?.add.orEmpty() + said?.down.orEmpty() + localAi.orEmpty() + all?.ai.orEmpty()).filter { it.isNotBlank() && it !in from }.map { names[it] ?: it }
        val approved = TagCloud.approvedOn(uri)
        val there = (all?.tags.orEmpty().filter { it !in from } + own).distinct().filter { it !in hidden && (it !in gone || said != null && it in said.add || it in approved) && it !in all?.low.orEmpty() && it !in all?.removed.orEmpty() }.sortedWith(compareBy({ it in byAi }, { it.lowercase() }))
        val added = LinkedHashMap<String, String>()
        from.forEach { (t, by) -> if (t !in there && t !in hidden && by !in gone && by !in hidden) added[t] = by }
        said?.add.orEmpty().forEach { by -> TagNames.addedBy(by).forEach { t -> if (t !in there && t !in added && t !in hidden) added[t] = names[by] ?: by } }
        there.flatMap { t -> listOf(ShownTag(t, null, all?.words?.get(t) ?: listOf(t), all?.posts?.get(t), t in byAi && t !in approved, APPROVED.takeIf { t in approved })) + added.filter { it.value == t }.keys.sorted().map { ShownTag(it, t, listOf(it), all?.posts?.get(it), t in byAi) } } +
            // (Voted down, it can still be voted back. Taken off, only who can decide on it sees it.)
            all?.low.orEmpty().filter { it !in gone && it !in hidden }.sorted().map { ShownTag(it, null, all?.words?.get(it) ?: listOf(it), null, it in byAi, LOW) } +
            all?.removed.orEmpty().filter { t -> t !in hidden && (may || said?.add.orEmpty().any { it == t || it in all?.words?.get(t).orEmpty() }) }.sorted().map { ShownTag(it, null, all?.words?.get(it) ?: listOf(it), null, false, REMOVED) }
    }
    LazyColumn(modifier.fillMaxSize()) {
        items(tags, key = { it.tag }) { t ->
            val up = said != null && t.words.any { it in said.up }
            val down = said != null && t.words.any { it in said.down }
            // (On your own post, what you posted it with is yours too.)
            val yours = said != null && t.words.any { it in said.add || it in TagCloud.authored[uri].orEmpty() }
            TagLine(t.tag, t.from != null, null, tint, posts = t.posts?.takeIf { it > 0 }, struck = down, ai = t.ai, state = t.state, onClick = { ModPages.go(ModPage.Tag(t.tag)) }) {
                // (What another tag adds goes with that one.)
                if (canEdit && t.from != null) Spacer(Modifier.width(if (may) ROW_BUTTON * 3 else VOTE_BUTTON * 2 + ROW_BUTTON))
                else if (canEdit && said != null) {
                    val names = listOf(t.tag) + (t.words - t.tag)
                    val approved = t.state == APPROVED
                    val (likes, dislikes) = TagCloud.votes(uri, t.tag, t.words)
                    if (may) {
                        // (They decide instead of voting.)
                        if (likes + dislikes > 0) Votes(likes, dislikes)
                        RowButton(Icons.Default.Check, "Approve", approved, tint) { scope.tryTo { judge(uri, t.tag, names, if (approved) null else true) } }
                        val removed = t.state == REMOVED
                        if (yours && !removed) RowButton(Icons.Default.Delete, "Delete", false, tint) { LocalOverlays.deletePostTag?.invoke(t.tag) }
                        else RowButton(Icons.Default.Delete, "Remove", removed, tint) { scope.tryTo { judge(uri, t.tag, names, if (removed) null else false) } }
                    } else if (yours) RowButton(Icons.Default.Delete, "Delete", false, tint) { LocalOverlays.deletePostTag?.invoke(t.tag) }
                    else if (!approved) {
                        RowButton(Icons.Default.ThumbUp, "Like", up, tint, likes) { LocalOverlays.votePostTag?.invoke(t.tag, if (up) null else true) }
                        RowButton(Icons.Default.ThumbDown, "Dislike", down, tint, dislikes) { LocalOverlays.votePostTag?.invoke(t.tag, if (down) null else false) }
                    }
                    // (Nobody added what only an AI found. Whoever decides already
                    // has Approve and Remove, so they don't get a Report beside them.)
                    if (may) Unit
                    else if (yours) Unit
                    else if (t.ai) Spacer(Modifier.width(ROW_BUTTON))
                    else if (Moderation.staff) RowButton(Icons.Default.Shield, "Moderate", false, tint) { scope.tryTo { moderateTag(uri, t.words) } }
                    else RowButton(Icons.Default.Flag, "Report", false, tint) { LocalOverlays.reportPostTag?.invoke(names) }
                }
            }
        }
        if (may && canEdit) item(key = " history") { HistoryRow(tint) { ModPages.go(ModPage.TagHistory(uri)) } }
    }
}

@Composable
private fun TagLine(tag: String, added: Boolean, end: String?, tint: Color, posts: Int? = null, struck: Boolean = false, ai: Boolean = false, state: String? = null, onClick: (() -> Unit)?, buttons: @Composable RowScope.() -> Unit) {
    val tap = rememberHapticTap()
    Row(
        Modifier.tagRow(tint).height(TAG_ROW).then(if (onClick != null) Modifier.clickable(interactionSource = null, indication = null) { tap(); onClick() } else Modifier),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.width(16.dp))
        if (added) { AddedMark(); Spacer(Modifier.width(6.dp)) }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            PlainText(
                tag, color = Color.White.copy(alpha = if (struck || state == LOW || state == REMOVED) 0.45f else 1f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textDecoration = if (struck) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f, fill = false)
            )
            // (Beside its name, not among the votes.)
            if (posts != null) PlainText(count(posts), color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            if (ai) AiLabel(tint, Modifier.padding(start = 8.dp))
            if (state != null) Text(state, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
        if (end != null) Text(end, color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp))
        buttons()
    }
}

/** Only an AI said so. */
@Composable
internal fun AiLabel(tint: Color, modifier: Modifier = Modifier) = Box(
    modifier.clip(RoundedCornerShape(6.dp)).background(if (UiToggles.v3Ui) v3Fill(tint) else Color.White.copy(alpha = 0.22f)).padding(horizontal = 6.dp, vertical = 1.dp),
    contentAlignment = Alignment.Center
) { PlainText("AI", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1) }

/** ↳: it's there because of another. */
@Composable
private fun AddedMark(size: Int = 16) =
    Icon(Icons.AutoMirrored.Filled.KeyboardReturn, contentDescription = null, tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(size.dp).graphicsLayer { scaleX = -1f })

/** Tags for what's being typed, out of all there are, right above where it's
 *  typed: by which other name one was found. */
@Composable
internal fun TagIdeas(
    typed: String, tint: Color, most: Int = 5,
    /** Which of them can be picked here. */
    fits: (AppView.Tag) -> Boolean = { true },
    /** Whether there are any to pick from now. */
    onShown: (Boolean) -> Unit = {}, onPick: (AppView.Tag) -> Unit
) {
    var ideas by remember { mutableStateOf<List<AppView.Tag>>(emptyList()) }
    LaunchedEffect(typed) {
        if (typed.isBlank()) { ideas = emptyList(); return@LaunchedEffect }
        delay(80)
        ideas = TagNames.suggest(typed, most).filter(fits)
    }
    val there = typed.isNotBlank() && ideas.isNotEmpty()
    val tell by androidx.compose.runtime.rememberUpdatedState(onShown)
    androidx.compose.runtime.DisposableEffect(there) { tell(there); onDispose { if (there) tell(false) } }
    if (!there) return
    val tap = rememberHapticTap()
    val word = TagCloud.clean(typed)
    val line = v3Fill(tint)
    Column(Modifier.fillMaxWidth().drawBehind { drawRect(line, size = Size(size.width, 1.dp.toPx())) }.padding(top = 1.dp)) {
        ideas.forEach { idea ->
            // (The very word, or another name of it: that's the one it will be.)
            val it = word == idea.tag || word in idea.names
            Row(
                Modifier.tagRow(tint).then(if (it) Modifier.background(line) else Modifier).clickable(interactionSource = null, indication = null) { tap(); onPick(idea) }
                    .heightIn(min = TAG_ROW).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    PlainText(idea.tag, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IdeaNote(idea, 12)
                }
                if (idea.posts > 0) PlainText(count(idea.posts), color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

/** "wolfy → wolf": another name it was found by. Linked adds stay off this list. */
@Composable
internal fun IdeaNote(idea: AppView.Tag, size: Int) {
    val other = (idea.names.firstOrNull() ?: idea.finds.firstOrNull())
    if (other != null) PlainText("${other} → ${idea.tag}", color = Color.White.copy(alpha = 0.72f), fontSize = size.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** While there are ideas over a [TagBar], everything behind them steps back:
 *  they're rows like a post's own tags, and the two read as one list. [but]: what
 *  stays as bright as it is, in [shape] (a tag that's typed right in the page). */
@Composable
internal fun Modifier.dimmedForIdeas(
    on: Boolean, shape: androidx.compose.ui.graphics.Shape = androidx.compose.ui.graphics.RectangleShape, but: () -> androidx.compose.ui.geometry.Rect? = { null }
): Modifier {
    val dark by androidx.compose.animation.core.animateFloatAsState(if (on) 0.7f else 0f, com.mediaviewer.ui.theme.motion(), label = "tagIdeas")
    return drawWithContent {
        drawContent()
        if (dark <= 0f) return@drawWithContent
        val bright = but()
        if (bright == null) { drawRect(Color.Black, alpha = dark); return@drawWithContent }
        val cut = androidx.compose.ui.graphics.Path().apply {
            addOutline(shape.createOutline(bright.size, layoutDirection, this@drawWithContent))
            translate(bright.topLeft)
        }
        clipPath(cut, androidx.compose.ui.graphics.ClipOp.Difference) { drawRect(Color.Black, alpha = dark) }
    }
}

/** Where tags are typed in v3: the dock's own place, with what they could be
 *  above it, or the ones used last while nothing is typed. [onAdd] gets each by the name it really has. */
@Composable
internal fun TagBar(
    tint: Color, sendLabel: String = "Add", named: Boolean = false, onSend: (() -> Unit)? = null,
    /** What's there already, which isn't offered again. */
    has: Collection<String> = emptyList(), onIdeas: (Boolean) -> Unit = {}, onAdd: (String) -> Unit
) {
    var typed by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    // (Several at once, with commas between them, and maybe a space after.)
    fun add(text: String) {
        val words = text.split(',').mapNotNull { TagCloud.clean(it.trim('_')) }
        if (words.isEmpty()) return
        typed = ""
        scope.launch { words.forEach { onAdd(officialOr(it)) } }
    }
    // (Asked about first, like a typed one: that's how what it also adds is known, and there at once.)
    fun addRecent(tag: String) { scope.launch { onAdd(officialOr(tag)) } }
    val recent = if (typed.isBlank()) TagCloud.recent.filter { it !in has } else emptyList()
    val v4 = UiToggles.v4Ui
    @Composable
    fun Recent(modifier: Modifier) {
        if (recent.isNotEmpty()) LazyRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = if (v4) PROFILE_EDGE else 0.dp)) {
            items(recent, key = { it }) { TagBubble(it, tint, liquidGlass = false, modifier = Modifier.widthIn(max = 280.dp)) { addRecent(it) } }
        }
    }
    Column(Modifier.fillMaxWidth()) {
    // (Over the bar, with nothing behind them.)
    Recent(Modifier.padding(bottom = 6.dp))
    Column(Modifier.fillMaxWidth().v3BarGlass(tint).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navBarSpace))) {
        TagIdeas(typed.substringAfterLast(',').trimStart('_'), tint, onShown = onIdeas) { add(typed.substringBeforeLast(',', "")); typed = ""; onAdd(it.tag) }
        val writing = typed.isNotBlank()
        // (v4: one look from the ideas down to the screen's bottom edge, as the
        // dock has: the bar's, not a second one of its own on top of it.)
        androidx.compose.runtime.CompositionLocalProvider(LocalBareInput provides v4) { MessageInputBox(
            liquidGlass = true, tint = tint, backdrop = null, canSend = writing || onSend != null, sending = false,
            onSend = { if (writing) add(typed) else onSend?.invoke() }, singleLine = true,
            sendIcon = Icons.Default.Check, sendLabel = if (writing) "Add" else sendLabel, sendNamed = named
        ) {
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (typed.isEmpty()) Text("Add tags", color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp, maxLines = 1)
                TagInput(typed, { typed = it }) { add(typed) }
            }
        } }
    }
    }
}

/** What [tag] is really called, if the AppView says so soon: otherwise it's
 *  added as it was typed. (Asked with no limit, a question that never came
 *  back meant the tag was never added at all, and nothing said so.) */
private suspend fun officialOr(tag: String): String =
    runCatching { kotlinx.coroutines.withTimeoutOrNull(3_000) { TagNames.official(tag) } }.getOrNull()?.tag ?: tag

@Composable
private fun TagInput(value: String, onValue: (String) -> Unit, onDone: () -> Unit) = BasicTextField(
    value, { onValue(PostTags.asTyped(it)) }, singleLine = true, cursorBrush = SolidColor(Color.White),
    textStyle = androidx.compose.material3.LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 15.sp)),
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions(onDone = { onDone() }), modifier = Modifier.fillMaxWidth()
)

// ── A tag's own page ──

/** What a tag is linked to, one way or the other. [mine]: this tag is the one
 *  that is, adds or finds. */
private enum class LinkSide(val title: String, val kind: String, val mine: Boolean, val icon: ImageVector) {
    NAMES("Other names", "is", false, Icons.Default.SwapHoriz),
    ADDS("Also adds", "adds", true, Icons.AutoMirrored.Filled.KeyboardReturn),
    FINDS("Shows up for", "finds", false, Icons.Default.Search),
    ADDED_BY("Added by", "adds", false, Icons.AutoMirrored.Filled.CallMerge)
}

/** A tag: a few of its posts, and everything it's linked to. Whoever may link
 *  tags does it right here. */
@Composable
internal fun TagPage(asked: String, viewModel: MainViewModel, liquidGlass: Boolean, tint: Color) {
    val scope = rememberCoroutineScope()
    var changes by remember { mutableStateOf(0) }
    val page by produceState<AppView.TagAnswer?>(null, asked, changes) { viewModel.tagPage(asked)?.let { value = it } }
    val tag = page?.tag ?: asked
    var adding by remember { mutableStateOf<LinkSide?>(null) }
    val may = Moderation.links
    LaunchedEffect(Unit) { Moderation.learnMe() }
    val posts by produceState<List<MediaItem>>(emptyList(), tag) { value = viewModel.postsTagged(tag, 12) }
    fun changed() { TagNames.forget(); changes++ }
    if (UiToggles.v3Ui) DockWears(tint)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().pageBlur(if (adding != null) 26.dp else 0.dp)) {
        ModFrame(tag, liquidGlass, tint, plain = true) {
            val tap = rememberHapticTap()
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (posts.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val each = maxWidth / 4
                    LazyRow(Modifier.fillMaxWidth().height(each)) {
                        items(posts, key = { it.postUri }) { PostSquare(it, tint, liquidGlass, each) { ModPages.leave(); viewModel.openInboxPost(it.postUri) } }
                    }
                }
                val find = { ModPages.leave(); TaggedSearchPlace.top(); viewModel.searchTagged(tag) }
                val found = page?.posts ?: 0
                val label = if (found == 1) "1 Post" else "${count(found)} Posts"
                if (UiToggles.v3Ui) Row(
                    Modifier.fillMaxWidth().height(48.dp).v3Surface(tint, filled = true).clickable { tap(); find() },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                } else LocalPillButton(label, liquidGlass, tint, find, Modifier.fillMaxWidth().padding(top = 10.dp), height = 44.dp)
                LinkSide.entries.forEach { side ->
                    val words = page?.links.orEmpty().filter { it.kind == side.kind && (if (side.mine) it.tag else it.other) == tag }
                    if (words.isEmpty() && !may) return@forEach
                    Row(Modifier.padding(start = PROFILE_EDGE, end = PROFILE_EDGE, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(side.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp).graphicsLayer { if (side == LinkSide.ADDS) scaleX = -1f })
                        Text(side.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    TagFlow(Modifier.padding(horizontal = PROFILE_EDGE)) {
                        words.forEach { link ->
                            val word = if (side.mine) link.other else link.tag
                            TagBubble(word, tint, liquidGlass, onRemove = if (!may) null else ({
                                LocalOverlays.confirm = ConfirmRequest(tr("Unlink ${word}?"), "", "Unlink", tint, destructive = false) {
                                    scope.tryTo { Moderation.unlink(link.id); changed() }.join()
                                }
                            })) { if (side.kind == "adds") ModPages.go(ModPage.Tag(word)) }
                        }
                        if (may) Box(
                            Modifier.height(36.dp).width(42.dp).clip(RoundedCornerShape(12.dp)).glassPanel(liquidGlass, tint, RoundedCornerShape(12.dp)).clickable { tap(); adding = side },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Add, contentDescription = tr("Add"), tint = Color.White, modifier = Modifier.size(20.dp)) }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        }
        adding?.let { side -> LinkPopup(tag, side, liquidGlass, tint, scope, { adding = null }) { adding = null; changed() } }
    }
}

/** Says what a link will do before it's made, in the tag's own words. */
@Composable
private fun LinkPopup(tag: String, side: LinkSide, liquidGlass: Boolean, tint: Color, scope: CoroutineScope, onDismiss: () -> Unit, onDone: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val word = TagCloud.clean(typed)
    var ideas by remember { mutableStateOf<List<AppView.Tag>>(emptyList()) }
    LaunchedEffect(word) { if (word == null) { ideas = emptyList(); return@LaunchedEffect }; delay(80); ideas = TagNames.suggest(word, 4) }
    val name = tag; val other = word
    val posts = ideas.firstOrNull { it.tag == word }?.posts ?: 0
    fun link(word: String) = scope.tryTo({ busy = it }) {
        if (side.mine) Moderation.link(side.kind, tag, word) else Moderation.link(side.kind, word, tag)
        onDone()
    }
    ConfirmPopup(
        title = when (side) {
            LinkSide.NAMES -> tr("Other name for $name"); LinkSide.ADDS -> tr("Tag that $name also adds")
            LinkSide.FINDS -> tr("Word that suggests $name"); LinkSide.ADDED_BY -> tr("Tag that also adds $name")
        },
        message = if (other == null) "" else when (side) {
            LinkSide.NAMES -> if (posts == 0) tr("Posts tagged $other will show up as $name.") else if (posts == 1) tr("1 post tagged $other will show up as $name.") else tr("${count(posts)} posts tagged $other will show up as $name.")
            LinkSide.ADDS -> tr("Posts tagged $name will have $other too.")
            LinkSide.ADDED_BY -> tr("Posts tagged $other will have $name too.")
            LinkSide.FINDS -> tr("Typing $other will suggest $name.")
        },
        confirmLabel = "Link", liquidGlass = liquidGlass, tint = tint, backdrop = null, destructive = false, busy = busy,
        input = typed, onInputChange = { typed = PostTags.asTyped(it) }, inputPlaceholder = "Tag name", confirmEnabled = word != null && word != tag,
        onConfirm = { if (word != null && word != tag) link(word) }, onDismiss = onDismiss,
        extra = if (ideas.none { it.tag != word }) null else ({
            TagFlow(Modifier.padding(top = 10.dp)) { ideas.filter { it.tag != word && it.tag != tag }.forEach { TagBubble(it.tag, tint, liquidGlass, posts = it.posts) { typed = it.tag } } }
        })
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagFlow(modifier: Modifier, content: @Composable () -> Unit) =
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }

/** A tag by itself: black, outlined in the color. In a row that scrolls sideways
 *  it needs a widest width ([modifier]): without one its name gets no room at all. */
@Composable
private fun TagBubble(tag: String, tint: Color, liquidGlass: Boolean, modifier: Modifier = Modifier, posts: Int? = null, onRemove: (() -> Unit)? = null, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.height(36.dp).clip(shape)
            // (v4: glass, as v4's chips are.)
            .then(if (UiToggles.v3Ui && !UiToggles.v4Ui) Modifier.v3Surface(tint).border(1.dp, v3Fill(tint), shape) else Modifier.glassPanel(liquidGlass || UiToggles.v4Ui, tint, shape))
            .clickable { tap(); onClick() }.padding(start = 12.dp, end = if (onRemove != null) 0.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlainText(tag, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (posts != null) PlainText(count(posts), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
        if (onRemove != null) Box(Modifier.width(32.dp).fillMaxHeight().clickable { tap(); onRemove() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Close, contentDescription = tr("Unlink"), tint = Color.White, modifier = Modifier.size(15.dp))
        }
    }
}

/** A post as a square, touching the next. */
@Composable
private fun PostSquare(item: MediaItem, tint: Color, liquidGlass: Boolean, side: androidx.compose.ui.unit.Dp, onClick: () -> Unit) =
    Box(Modifier.size(side).clip(androidx.compose.ui.graphics.RectangleShape)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalTinyTiles provides true) { HubPostTile(item, tint, liquidGlass, side, onClick) }
    }

// ── Many posts at once ──

/** v3: the tags of every picked post together: how many of them have each, and
 *  + or − for all of them. Nothing happens before Save. */
@Composable
internal fun ManyTagsPage(posts: List<MediaItem>, viewModel: MainViewModel, liquidGlass: Boolean, tint: Color) {
    var plus by remember { mutableStateOf(emptySet<String>()) }
    var minus by remember { mutableStateOf(emptySet<String>()) }
    var new by remember { mutableStateOf(emptyList<String>()) }
    val on by produceState<Map<String, Map<String, Boolean>>?>(null) { value = viewModel.tagsOfAll(posts) }
    val n = posts.size
    val counts = remember(on) { on.orEmpty().values.flatMap { it.keys }.groupingBy { it }.eachCount() }
    // (Nobody but an AI said it of any of them.)
    val byAi = remember(on) { counts.keys.filter { t -> on.orEmpty().values.none { it[t] == false } }.toSet() }
    val showAi = UiToggles.aiTagResults
    val tags = remember(counts, new, byAi, showAi, plus) { new + counts.keys.filter { it !in new && (showAi || it in plus || it !in byAi) }.sortedWith(compareBy<String> { it in byAi }.thenByDescending { counts[it] }.thenBy { it }) }
    var ideas by remember { mutableStateOf(false) }
    BackHandler { ModPages.back() }
    DockWears(tint)
    DockGivesWay(true) { reach ->
        Box(reach.fillMaxSize().background(dimSpaceColor(tint)).blockClicksBehind()) {
            SpaceSky(tint, Modifier.matchParentSize())
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxWidth().dimmedForIdeas(ideas)) {
                Spacer(Modifier.height(rememberTopCutoutClearance() + 6.dp))
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProfileBackBubble(liquidGlass, tint, null, Icons.Default.Close, "Close") { ModPages.back() }
                    Text(if (n == 1) "1 Post" else "$n Posts", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    item(key = "posts") {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            // (Up to nine all show; more of them are one row.)
                            val side = if (n > 9) maxWidth / 4 else maxWidth / 3
                            if (n > 9) LazyRow(Modifier.fillMaxWidth().height(side)) { items(posts, key = { it.id }) { PostSquare(it, tint, liquidGlass, side) {} } }
                            else Column { posts.chunked(3).forEach { row -> Row { row.forEach { PostSquare(it, tint, liquidGlass, side) {} } } } }
                        }
                    }
                    items(tags, key = { "tag$it" }) { t ->
                        val have = counts[t] ?: 0
                        TagLine(t, false, if (have == n) "all $n" else "$have of $n", tint, struck = t in minus, ai = t in byAi && t !in plus, onClick = null) {
                            // (An AI-only tag is on the post, but not as a person's: + still adds it.)
                            RowButton(Icons.Default.Add, "Add", t in plus, tint, enabled = TagCloud.canAddHuman(on.orEmpty(), t, n)) { minus -= t; plus = if (t in plus) plus - t else plus + t }
                            RowButton(Icons.Default.Remove, "Remove", t in minus, tint, enabled = have > 0) { plus -= t; minus = if (t in minus) minus - t else minus + t }
                        }
                    }
                }
                }
                val change = plus.isNotEmpty() || minus.isNotEmpty()
                TagBar(tint, sendLabel = "Save", named = true, onSend = if (!change) null else ({
                    viewModel.editTags(posts, plus.toList(), minus.toList())
                    PostSelection.clear()
                    ModPages.back()
                }), has = plus, onIdeas = { ideas = it }) { t -> if (t !in tags) new = listOf(t) + new; minus -= t; if (TagCloud.canAddHuman(on.orEmpty(), t, n)) plus += t }
            }
        }
    }
}
