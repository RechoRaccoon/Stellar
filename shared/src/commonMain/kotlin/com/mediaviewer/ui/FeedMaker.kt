package com.mediaviewer.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.tagging.TagAliases
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.background
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.FeedQuery
import com.mediaviewer.util.LocalFeed
import com.mediaviewer.util.TagNames
import com.mediaviewer.util.rememberHapticTap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the feed creator needs to look people up. */
internal class FeedMakerLookups(
    /** Who that might be, while it's typed. */
    val people: suspend (String) -> List<AuthorInfo>,
    /** Someone already in the feed: their handle may be another by now. */
    val person: suspend (String) -> AuthorInfo?,
    /** Whose handle it is. */
    val did: suspend (String) -> String?
)

private val WITHOUT = Color(0xFFFF6B8A)

/**
 * v3's feed creator: a popup with the feed's name and one box for the tags
 * and people it's of (see [FeedQuery] for what can be typed). Right under the
 * box is what the word being typed could be. A plain word is a tag: people it
 * could be too are one line of their own under the tags, never among them. A
 * word with an "@" is someone, and then there are only people.
 *
 * The box stays where it is while that comes and goes: with the keyboard up the
 * popup hangs from the top, and only its bottom moves.
 */
@Composable
internal fun FeedMaker(
    initial: LocalFeed, tint: Color, lookups: FeedMakerLookups,
    onSave: (LocalFeed) -> Unit, onDelete: () -> Unit, onClose: () -> Unit
) {
    val tap = rememberHapticTap()
    val scope = rememberCoroutineScope()
    val keys = LocalFocusManager.current
    val box = remember { FocusRequester() }
    val isNew = initial.id.isBlank()
    val was = remember { FeedQuery.written(initial.sources) }
    // Whose handle is whose, so far: a feed keeps the person, not the handle.
    val dids = remember { HashMap<String, String>().apply { FeedQuery.handles(initial.sources).forEach { (did, handle) -> put(handle, did) } } }
    var name by remember { mutableStateOf(initial.name) }
    var text by remember {
        val start = shownAs(was.words, dids)
        mutableStateOf(TextFieldValue(start, TextRange(start.length)))
    }
    /** What was in it before and can't be typed (a list, a hashtag, a folder). */
    var rest by remember { mutableStateOf(was.rest) }
    var missing by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    com.mediaviewer.ui.compat.BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        if (isNew) { delay(120); runCatching { box.requestFocus() } }
        for (word in FeedQuery.words(was.words)) {
            val did = TagAliases.accountDid(word.text) ?: continue
            val now = lookups.person(did)?.handle?.lowercase()?.takeIf { it.isNotBlank() } ?: continue
            val before = "@" + (dids.entries.firstOrNull { it.value == did }?.key ?: did)
            dids[now] = did
            if (before != "@$now" && before in text.text) text = text.text.replace(before, "@$now").let { TextFieldValue(it, TextRange(it.length)) }
        }
    }

    // ── The word that's being typed ──
    val at = wordAt(text)
    val word = FeedQuery.word(text.text.substring(at.start, at.end).lowercase())
    fun put(new: String, done: Boolean) {
        val before = text.text.substring(0, at.start); val after = text.text.substring(at.end)
        val gap = if (done && !after.startsWith(" ")) " " else ""
        text = TextFieldValue(before + new + gap + after, TextRange(before.length + new.length + if (done) 1 else 0))
        missing = null
    }
    fun pick(who: AuthorInfo) { val handle = who.handle.lowercase(); dids[handle] = who.did; put((word.mark?.toString() ?: "") + "@" + handle, done = true) }

    var people by remember { mutableStateOf<Pair<String, List<AuthorInfo>>>("" to emptyList()) }
    val who = word.text.removePrefix("@")
    LaunchedEffect(who, word.person) {
        // (A plain word is a tag first: nobody's looked for until it has a few letters.)
        if (who.length < (if (word.person) 1 else 3) || who in dids) return@LaunchedEffect
        delay(if (word.person) 140 else 320)
        people = who to lookups.people(who)
    }
    val could = people.second.takeIf { who.isNotEmpty() && who !in dids && who.startsWith(people.first) }.orEmpty().filter { who in it.handle.lowercase() || word.person || who in it.displayName.lowercase().replace(' ', '_') }

    val words = FeedQuery.words(text.text)
    val ready = !busy && (FeedQuery.finds(words) || words.isEmpty() && rest.isNotEmpty())
    fun save() {
        if (!ready) return
        busy = true
        scope.launch {
            val kept = ArrayList<String>()
            for (w in words) {
                val mark = w.mark?.toString() ?: ""
                if (!w.person) { kept += mark + w.text; continue }
                val handle = w.text.removePrefix("@")
                val did = dids[handle] ?: (if (handle.startsWith("did:")) handle else lookups.did(handle) ?: (if ('.' in handle) null else lookups.did("$handle.bsky.social")))
                if (did != null) { dids[handle] = did; kept += mark + TagAliases.ACCOUNT_PREFIX + did }
                // (A tag can have a dot in it too.)
                else if (!w.text.startsWith("@") && TagNames.official(w.text) != null) kept += mark + w.text
                else { missing = handle; busy = false; return@launch }
            }
            val shown = words.joinToString(" ") { w -> if (w.person && !w.text.startsWith("@") && w.text in dids) (w.mark?.toString() ?: "") + "@" + w.text else w.toString() }
            val sources = listOfNotNull(FeedQuery.toSource(kept.joinToString(" "), shown)) + rest
            if (sources.isEmpty()) { busy = false; return@launch }
            val made = if (isNew) initial.copy(quotes = true) else initial
            onSave(made.copy(name = name.trim().ifBlank { shown.ifBlank { rest.first().label.ifBlank { tr("My Feed") } } }.take(40), sources = sources))
        }
    }

    val density = LocalDensity.current
    val typing = WindowInsets.ime.getBottom(density) > 0
    val up by animateFloatAsState(if (typing) -1f else 0f, motion(), label = "feedMakerPlace")
    Box(
        Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { if (typing) keys.clearFocus() else if (text.text.isBlank() && name.isBlank()) onClose() }
            .imePadding().padding(top = rememberTopCutoutClearance() + 8.dp, bottom = 8.dp, start = 14.dp, end = 14.dp),
        contentAlignment = BiasAlignment(0f, up)
    ) {
        PopupSheetSurface(liquidGlass = false, tint = tint, backdrop = null, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth()) {
                PopupSheetHeader(if (isNew) "New Feed" else "Edit Feed", false, tint, null, onClose, onDelete = if (isNew) null else onDelete)
                Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 14.dp)) {
                    LocalTextField(name, { name = it.take(40) }, "Feed name", tint, capitalization = KeyboardCapitalization.Words)
                    Spacer(Modifier.height(10.dp))
                    // ── The box ──
                    val shape = RoundedCornerShape(12.dp)
                    val style = TextStyle(color = Color.White, fontSize = 16.sp, lineHeight = 23.sp, fontFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily)
                    val marks = remember(tint) { marked(lerp(tint, Color.White, 0.55f)) }
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 68.dp, max = 116.dp).popupFieldWell(tint, shape)
                            .clickable(interactionSource = null, indication = null) { box.requestFocus() }.padding(horizontal = 14.dp, vertical = 11.dp)
                    ) {
                        BasicTextField(
                            value = text,
                            onValueChange = { new -> missing = null; text = if ('\n' in new.text) new.copy(text = new.text.replace('\n', ' ')) else new },
                            textStyle = style, cursorBrush = SolidColor(Color.White), visualTransformation = marks,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { keys.clearFocus() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(box)
                        )
                        if (text.text.isEmpty()) PlainText("wolf -cat ~dog ~bear @user", color = Color.White.copy(alpha = 0.45f), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // (Most keyboards have "~" two pages in. They're for the word being typed.)
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        @Composable
                        fun Mark(sign: Char, label: String, on: Boolean, onTap: () -> Unit) = Row(
                            Modifier.weight(1f).height(36.dp).clip(shape).popupCell(tint, shape, on) { this }.clickable { tap(); onTap(); runCatching { box.requestFocus() } },
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlainText(sign.toString(), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1)
                        }
                        fun flip(mark: Char) = put((if (word.mark == mark) "" else mark.toString()) + word.text, done = false)
                        Mark('-', "Without", word.mark == '-') { flip('-') }
                        Mark('~', "Either", word.mark == '~') { flip('~') }
                        Mark('@', "User", word.text.startsWith("@")) { put((word.mark?.toString() ?: "") + if (word.text.startsWith("@")) word.text.drop(1) else "@" + word.text, done = false) }
                    }
                    // ── What it could be ──
                    Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).animateContentSize(motion())) {
                        if (word.person) could.take(4).takeIf { it.isNotEmpty() }?.let { found ->
                            Column(Modifier.padding(top = 10.dp).clip(shape).border(1.dp, v3Fill(tint), shape)) { found.forEach { PersonRow(it, tint) { tap(); pick(it) } } }
                        } else if (word.text.isNotEmpty()) {
                            var tags by remember { mutableStateOf(false) }
                            Column(Modifier.padding(top = if (tags) 10.dp else 0.dp).clip(shape).then(if (tags) Modifier.border(1.dp, v3Fill(tint), shape) else Modifier)) {
                                TagIdeas(word.text, tint, most = 4, onShown = { tags = it }) { put((word.mark?.toString() ?: "") + it.tag, done = true) }
                            }
                            if (could.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                could.take(6).forEach { person ->
                                    Row(
                                        Modifier.height(34.dp).clip(shape).popupCell(tint, shape) { this }.clickable { tap(); pick(person) }.padding(start = 5.dp, end = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconPicture(person.did, person.avatarUrl, Modifier.size(24.dp).clip(iconShape(person.did)))
                                        PlainText("@" + person.handle.removeSuffix(".bsky.social"), color = Color.White, fontSize = 13.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                        if (rest.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rest.forEach { source ->
                                Row(
                                    Modifier.height(34.dp).clip(shape).popupCell(tint, shape, true) { this }.clickable { tap(); rest = rest - source }.padding(horizontal = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
                                ) {
                                    PlainText(source.label.ifBlank { source.value }, color = Color.White, fontSize = 13.sp, maxLines = 1)
                                    Icon(Icons.Default.Close, contentDescription = tr("Remove"), tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                    missing?.let { Text("Couldn't find @$it", color = WITHOUT, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
                    Spacer(Modifier.height(12.dp))
                    LocalPillButton(if (isNew) "Create Feed" else "Save", false, tint, ::save, Modifier.fillMaxWidth(), enabled = ready, height = 44.dp)
                }
            }
        }
    }
}

/** Kept words the way they're typed: people by their handle. */
private fun shownAs(kept: String, dids: Map<String, String>): String = FeedQuery.words(kept).joinToString(" ") { w ->
    val did = TagAliases.accountDid(w.text) ?: return@joinToString w.toString()
    (w.mark?.toString() ?: "") + "@" + (dids.entries.firstOrNull { it.value == did }?.key ?: did)
}.let { if (it.isEmpty()) it else "$it " }

/** Where the word the cursor is in starts and ends. */
private fun wordAt(text: TextFieldValue): TextRange {
    val at = text.selection.end.coerceIn(0, text.text.length)
    val start = text.text.lastIndexOf(' ', at - 1) + 1
    val end = text.text.indexOf(' ', at).let { if (it < 0) text.text.length else it }
    return TextRange(minOf(start, end), end)
}

/** What's left out is red, either-of-them in [either], people bold. */
private fun marked(either: Color) = VisualTransformation { typed ->
    TransformedText(
        buildAnnotatedString {
            append(typed.text)
            Regex("\\S+").findAll(typed.text).forEach { m ->
                val w = FeedQuery.word(m.value.lowercase())
                val color = when (w.mark) { '-' -> WITHOUT; '~' -> either; else -> Color.Unspecified }
                addStyle(SpanStyle(color = color, fontWeight = if (w.person) FontWeight.Bold else null), m.range.first, m.range.last + 1)
            }
        },
        OffsetMapping.Identity
    )
}

@Composable
private fun PersonRow(who: AuthorInfo, tint: Color, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(48.dp).background(v3Bar(tint)).clickable(onClick = onClick).padding(horizontal = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically
) {
    IconPicture(who.did, who.avatarUrl, Modifier.size(32.dp).clip(iconShape(who.did)))
    Column(Modifier.weight(1f)) {
        if (who.displayName.isNotBlank()) PlainText(who.displayName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        PlainText("@" + who.handle, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
