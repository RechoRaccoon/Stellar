package com.mediaviewer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import com.mediaviewer.ui.theme.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.PostTags
import com.mediaviewer.util.rememberHapticTap

/** A tag on the page. [was]: what it said before it was edited. */
private class PageTag(val was: String) {
    var text by mutableStateOf(TextFieldValue(was, TextRange(was.length)))
}

/** A category on the page. Its changes are kept in here until they're saved. */
private class PageCategory(val id: String, name: String, tags: List<String>) {
    val was = name
    var name by mutableStateOf(name)
    val tags = mutableStateListOf<PageTag>().apply { addAll(tags.map(::PageTag)) }
}

private const val LABELS = "labels"

/** The tag being typed, for what's suggested for it: its text, its cell
 *  on screen, and what a picked one does. */
private class TagTyping {
    var text by mutableStateOf("")
        private set
    var cell by mutableStateOf<State<Rect>?>(null)
        private set
    var pick: (String) -> Unit = {}
        private set
    private var who: Any? = null

    fun here(who: Any, text: String, cell: State<Rect>, pick: (String) -> Unit) { this.who = who; this.text = text; this.cell = cell; this.pick = pick }
    // (Its cell is kept: the page is still getting brighter around it.)
    fun left(who: Any) { if (this.who === who) { this.who = null; text = ""; pick = {} } }
}

/** Where a cell is on screen. */
private fun Modifier.placedIn(at: androidx.compose.runtime.MutableState<Rect>): Modifier =
    onGloballyPositioned { at.value = Rect(it.positionInRoot(), it.size.toSize()) }

/**
 * After Next, on a post with media: the tags it gets (PostTags), all of them
 * there to be tapped, and Bluesky's own labels. Edit, at
 * the bottom right, turns the tags and their categories into fields.
 */
@Composable
internal fun TagsPage(
    tint: Color, picked: Set<String>, onPicked: (Set<String>) -> Unit,
    /** The post's own tags couldn't be read, so they can't be changed. */
    locked: Boolean,
    adult: AdultContentLabel?, graphic: Boolean, onAdult: (AdultContentLabel) -> Unit, onGraphic: () -> Unit,
    /** How many it takes before it can be posted. */
    least: Int,
    postLabel: String, posting: Boolean, onBack: () -> Unit, onPost: () -> Unit
) {
    val myTags = tr("My Tags")
    val focusManager = LocalFocusManager.current
    var asked by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var discarding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    /** The category just made, which is being named. */
    var naming by remember { mutableStateOf<String?>(null) }
    fun read() = PostTags.categories.map { PageCategory(it.id, it.name.ifEmpty { myTags }, it.tags) }
    val shown = remember { mutableStateListOf<PageCategory>().apply { addAll(read()) } }
    // (A post being edited may have some this device doesn't know.)
    val others = remember { picked - PostTags.categories.flatMap { it.tags }.toSet() }

    /** The page as it'd be kept: emptied tags are gone, and so are categories
     *  with neither a name nor a tag. */
    fun result() = shown.mapNotNull { c ->
        val tags = c.tags.map { PostTags.clean(it.text.text) }.filter { it.isNotEmpty() }.distinct()
        // (A name can't be left out of one that has tags: it keeps its old one.)
        val name = c.name.trim().ifEmpty { c.was }
        if (c.name.isBlank() && tags.isEmpty()) null else PostTags.Category(c.id, if (name == myTags) "" else name, tags)
    }
    fun reload() { shown.clear(); shown.addAll(read()) }
    fun save() {
        focusManager.clearFocus()
        // What was picked for this post goes along with its button.
        val renamed = shown.flatMap { it.tags }.filter { it.was in picked }.associate { it.was to PostTags.clean(it.text.text) }
        PostTags.save(result())
        onPicked(picked.map { renamed[it] ?: it }.filter { it.isNotEmpty() }.toSet())
        editing = false; naming = null
        reload()
    }
    fun leave() { focusManager.clearFocus(); editing = false; naming = null; discarding = false; reload() }
    fun back() { if (!editing) onBack() else if (result() == PostTags.categories) leave() else { focusManager.clearFocus(); discarding = true } }
    com.mediaviewer.ui.compat.BackHandler(enabled = editing) { if (discarding) discarding = false else back() }

    fun flip(tag: String) = onPicked(if (tag in picked) picked - tag else picked + tag)

    val list = rememberLazyListState()
    val sort = rememberDragSort(list, vertical = true).also { it.uneven = true }
    LaunchedEffect(naming) { if (naming != null) list.animateScrollToItem((shown.size - 1).coerceAtLeast(0)) }
    // (Everything there's nothing to edit about steps back.)
    val rest by animateFloatAsState(if (editing) 0.4f else 1f, motion(), label = "tagsRest")

    val typing = remember { TagTyping() }
    var ideas by remember { mutableStateOf(false) }
    var corner by remember { mutableStateOf(Offset.Zero) }

    Column(Modifier.fillMaxSize().imePadding()) {
    Column(
        Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { corner = it.positionInRoot() }
            .dimmedForIdeas(ideas, CELL) { typing.cell?.value?.translate(-corner) }
    ) {
        // (Until there are enough, the button says how many there are.)
        val enough = picked.size >= least
        CreateHeader(tint, ::back, if (enough) postLabel else "${picked.size}/$least", ready = enough && !editing, busy = posting, onGo = onPost, title = "Tags")
        Box(
            Modifier.weight(1f).fillMaxWidth()
                // A tap beside what's being typed is the end of it.
                .clickable(interactionSource = null, indication = null) { focusManager.clearFocus() }
        ) {
            LazyColumn(
                state = list, contentPadding = PaddingValues(bottom = TIMELINE_BAR * 2 + 20.dp),
                modifier = Modifier.fillMaxSize().landscapeReadable().dragSort(
                    sort, canMove = { editing && it != LABELS },
                    onMove = { a, b ->
                        val from = shown.indexOfFirst { it.id == a }; val to = shown.indexOfFirst { it.id == b }
                        if (from >= 0 && to >= 0) shown.add(to, shown.removeAt(from))
                    }, onDone = {}
                )
            ) {
                if (!locked) items(shown, key = { it.id }) { category ->
                    TagCategory(
                        category, tint, editing, sort, named = naming == category.id, onNamed = { if (naming == category.id) naming = null },
                        modifier = Modifier.dragSorted(sort, category.id, Modifier.animateItem(fadeInSpec = motion(), placementSpec = motion(), fadeOutSpec = motion()))
                    ) {
                        category.tags.forEach { tag ->
                            androidx.compose.runtime.key(tag) {
                                if (editing) TagField(tag, tag.was in picked, tint, typing) { if (tag.text.text.isBlank()) category.tags.remove(tag) }
                                else TagCell(tag.was, tag.was in picked, tint, onHold = {
                                    asked = tag.was to { category.tags.remove(tag); onPicked(picked - tag.was); PostTags.save(result()) }
                                }) { flip(tag.was) }
                            }
                        }
                        if (!editing && category === shown.firstOrNull()) others.forEach { tag -> TagCell(tag, tag in picked, tint) { flip(tag) } }
                        AddTagCell(tint, typing) { tag ->
                            if (category.tags.none { it.text.text == tag }) category.tags.add(PageTag(tag))
                            if (!editing) { PostTags.save(result()); onPicked(picked + tag) }
                        }
                    }
                }
                item(key = LABELS) {
                    Column(Modifier.animateItem(fadeInSpec = null, placementSpec = motion(), fadeOutSpec = null).fillMaxWidth().graphicsLayer { alpha = rest }.padding(horizontal = 12.dp).padding(top = 22.dp)) {
                        Text("Labels", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))
                        Tags {
                            AdultContentLabel.entries.forEach { TagCell(tr(it.title), it == adult, tint, enabled = !editing) { onAdult(it) } }
                            TagCell(tr("Graphic Media"), graphic, tint, enabled = !editing) { onGraphic() }
                        }
                    }
                }
            }
            if (!locked) Box(Modifier.align(Alignment.BottomEnd)) {
                FlippingButtons(
                    front = listOf(TimelineButton(ButtonMove.FLIP, Icons.Default.Edit, "Edit") { focusManager.clearFocus(); editing = true }),
                    back = listOf(BubbleAction("New Category", icon = Icons.Default.Add, keepOpen = true) {
                        focusManager.clearFocus()
                        val id = com.mediaviewer.platform.randomUuidString()
                        shown.add(PageCategory(id, "", emptyList()))
                        naming = id
                    }),
                    open = editing, onClose = ::save, tint = tint, still = LocalOverlays.reducedAnimations, solid = true,
                    close = BubbleAction("Save", icon = Icons.Default.Check) {}
                )
            }
        }
    }
    // (Right on the keyboard. Only those a post's own record can have as they are.)
    TagIdeas(typing.text, tint, fits = { PostTags.clean(it.tag) == it.tag }, onShown = { ideas = it }) { typing.pick(it.tag) }
    }
    asked?.let { (tag, remove) ->
        ConfirmPopup(
            title = tr("Remove") + " \"$tag\"?", message = "", confirmLabel = "Remove", liquidGlass = false, tint = tint, backdrop = null,
            onConfirm = { asked = null; remove() }, onDismiss = { asked = null }
        )
    }
    if (discarding) ConfirmPopup(
        title = "Discard changes?", message = "", confirmLabel = "Discard", liquidGlass = false, tint = tint, backdrop = null,
        onConfirm = ::leave, onDismiss = { discarding = false }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tags(cells: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { cells() }

/** Its name (with a handle to move it by, and to type in, while editing) and
 *  its [cells]. [named]: it was just made, so its name is typed right away. */
@Composable
private fun TagCategory(
    category: PageCategory, tint: Color, editing: Boolean, sort: DragSort, named: Boolean, onNamed: () -> Unit,
    modifier: Modifier, cells: @Composable () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val focus = remember { FocusRequester() }
    val style = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    LaunchedEffect(named) { if (named) { repeat(2) { androidx.compose.runtime.withFrameNanos { } }; runCatching { focus.requestFocus() }; onNamed() } }
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 22.dp)) {
        Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(
                editing, enter = expandHorizontally(motion()) + fadeIn(motion()), exit = shrinkHorizontally(motion()) + fadeOut(motion())
            ) {
                Icon(Icons.Default.DragIndicator, contentDescription = null, tint = Color.White, modifier = Modifier.dragHandle(sort).padding(end = 6.dp).size(24.dp))
            }
            Box(Modifier.weight(1f)) {
                if (editing) NameField(
                    category.name, { category.name = it.take(40) }, style, enabled = true,
                    modifier = Modifier.focusRequester(focus), keys = KeyboardActions(onDone = { focusManager.clearFocus() })
                )
                else com.mediaviewer.ui.theme.PlainText(category.name, style = LocalTextStyle.current.merge(style), maxLines = 1)
            }
        }
        Tags(cells)
    }
}

private val CELL = RoundedCornerShape(12.dp)
private val CELL_HEIGHT = 44.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TagCell(tag: String, on: Boolean, tint: Color, enabled: Boolean = true, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val fill by animateColorAsState(if (on) v3Fill(tint) else v3Bar(tint), motion(), label = "tag")
    Box(
        Modifier.height(CELL_HEIGHT).clip(CELL).background(fill).border(1.dp, v3Fill(tint), CELL)
            .combinedClickable(enabled = enabled, onLongClick = onHold?.let { { tap(); it() } }) { tap(); onClick() }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        // (As it's written in the post's record, in every language.)
        com.mediaviewer.ui.theme.PlainText(tag, color = Color.White, fontSize = 15.sp, maxLines = 1, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** A tag to type in, looking just like it does otherwise. [onLeft]: no longer
 *  being typed in. */
@Composable
private fun TagField(tag: PageTag, on: Boolean, tint: Color, typing: TagTyping, onLeft: () -> Unit) {
    val focusManager = LocalFocusManager.current
    val at = remember { mutableStateOf(Rect.Zero) }
    Box(
        Modifier.placedIn(at).height(CELL_HEIGHT).clip(CELL).background(if (on) v3Fill(tint) else v3Bar(tint)).border(1.dp, v3Fill(tint), CELL),
        contentAlignment = Alignment.Center
    ) {
        TagInput(
            tag.text, { tag.text = it }, bold = on, mark = true, typing = typing, cell = at,
            // (Nothing's suggested for one that's only been tapped.)
            asking = tag.text.text != tag.was,
            // (In this order: a field that's left says once more what was in it.)
            onPick = { focusManager.clearFocus(); tag.text = TextFieldValue(it, TextRange(it.length)) }, onLeft = onLeft
        )
    }
}

/** A +, which becomes the tag being typed, right where it is: as wide as the
 *  + was, and wider with every letter. Enter or a tap beside it adds it. */
@Composable
private fun AddTagCell(tint: Color, ideas: TagTyping, onAdd: (String) -> Unit) {
    val focusManager = LocalFocusManager.current
    val at = remember { mutableStateOf(Rect.Zero) }
    val tap = rememberHapticTap()
    var typing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(TextFieldValue("")) }
    val focus = remember { FocusRequester() }
    val fill by animateColorAsState(if (typing) v3Bar(tint) else v3Fill(tint), motion(), label = "addTag")
    fun done() {
        if (!typing) return
        typing = false
        val tag = PostTags.clean(text.text)
        text = TextFieldValue("")
        if (tag.isNotEmpty()) onAdd(tag)
    }
    LaunchedEffect(typing) { if (typing) { androidx.compose.runtime.withFrameNanos { }; runCatching { focus.requestFocus() } } }
    Box(
        Modifier.placedIn(at).height(CELL_HEIGHT).widthIn(min = CELL_HEIGHT).clip(CELL).background(fill).border(1.dp, v3Fill(tint), CELL)
            .clickable(enabled = !typing) { tap(); typing = true },
        contentAlignment = Alignment.Center
    ) {
        if (!typing) Icon(Icons.Default.Add, contentDescription = tr("Add Tag"), tint = Color.White, modifier = Modifier.size(22.dp))
        else TagInput(
            text, { text = it }, bold = false, mark = false, modifier = Modifier.focusRequester(focus), typing = ideas, cell = at,
            onPick = { typing = false; focusManager.clearFocus(); text = TextFieldValue(""); onAdd(it) }, onLeft = ::done
        )
    }
}

/** The text of a tag, exactly as wide as what's typed. */
@Composable
private fun TagInput(
    value: TextFieldValue, onValue: (TextFieldValue) -> Unit, bold: Boolean, mark: Boolean, modifier: Modifier = Modifier,
    typing: TagTyping, cell: State<Rect>, asking: Boolean = true, onPick: (String) -> Unit, onLeft: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val left by androidx.compose.runtime.rememberUpdatedState(onLeft)
    var focused by remember { mutableStateOf(false) }
    val me = remember { Any() }
    val picked by androidx.compose.runtime.rememberUpdatedState(onPick)
    LaunchedEffect(focused, value.text, asking) {
        if (focused) typing.here(me, if (asking) value.text else "", cell) { picked(it) } else typing.left(me)
    }
    DisposableEffect(Unit) { onDispose { typing.left(me) } }
    var laidOut by remember { mutableStateOf<TextLayoutResult?>(null) }
    val style = LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal))
    val measurer = rememberTextMeasurer()
    val wide = with(LocalDensity.current) { remember(value.text, style) { measurer.measure(value.text, style, maxLines = 1, softWrap = false).size.width }.toDp() }
    BasicTextField(
        value, onValueChange = { v ->
            val line = PostTags.asTyped(v.text)
            if (line.length <= PostTags.MAX_LENGTH) onValue(v.copy(text = line))
        },
        singleLine = true, cursorBrush = SolidColor(Color.White), textStyle = style, onTextLayout = { laidOut = it },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        // (Room for the mark after the last letter.)
        modifier = modifier.padding(horizontal = 14.dp).width((wide + 4.dp).coerceAtLeast(16.dp)).onFocusChanged {
            if (focused && !it.isFocused) left()
            focused = it.isFocused
        },
        decorationBox = { field -> Box(if (mark) Modifier.typingMark(laidOut, !focused) else Modifier) { field() } }
    )
}
