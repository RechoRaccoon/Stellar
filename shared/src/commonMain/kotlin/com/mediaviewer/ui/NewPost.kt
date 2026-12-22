package com.mediaviewer.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.mediaviewer.i18n.Text
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.model.BlogRowKind
import com.mediaviewer.model.LeafletAlign
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.ui.compat.ActivityResultContracts
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.compat.LocalContext
import com.mediaviewer.ui.compat.PickVisualMediaRequest
import com.mediaviewer.ui.compat.rememberLauncherForActivityResult
import com.mediaviewer.ui.theme.AvatarShape
import com.mediaviewer.ui.theme.DimGray
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.DraftThreadPost
import com.mediaviewer.util.EmojiCloud
import com.mediaviewer.util.EmojiEntry
import com.mediaviewer.util.EmojiStore
import com.mediaviewer.util.GifPick
import com.mediaviewer.util.LocalData
import com.mediaviewer.util.PostDraftEntry
import com.mediaviewer.util.PostTags
import com.mediaviewer.util.rememberHapticTap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * v3's Create page. First what to make, as stacks (NewPostStacks.kt), then
 * the page for it: what will be posted, as it will look, with the message box
 * in the dock's place to write it in. There are no modes. A post is whatever
 * is put in it, and one that has media goes by the Tags page (TagsPage.kt) on
 * its way out. (v2's page, with all of its modes, is ComposePostScreen.)
 */

/** One post being made: there's one, or as many as the thread has. */
internal data class PostPart(
    val id: Long,
    val text: TextFieldValue = TextFieldValue(""),
    val images: List<PlatformUri> = emptyList(),
    val video: PlatformUri? = null,
    val thumbnail: PlatformUri? = null,
    val videoAlt: String = "",
    /** Made by the one before it getting too long: what more is typed there
     *  goes on here. */
    val spill: Boolean = false
) {
    val hasMedia get() = images.isNotEmpty() || video != null
    val isEmpty get() = text.text.isBlank() && !hasMedia
}

internal enum class CreateKind { POST, BLOG }

/** What's being asked about over the page. */
private sealed interface Asking {
    data class Alt(val media: PlatformUri, val video: Boolean) : Asking
    data object Drafts : Asking
    data object SaveDraft : Asking
    data object Labels : Asking
}

@Composable
fun NewPostScreen(
    selfProfile: AuthorInfo?, dominantColor: Color, submitting: Boolean,
    initialImageUri: PlatformUri?, initialVideoUri: PlatformUri?,
    /** A blog being edited, and its labels. */
    editBlog: Pair<com.mediaviewer.model.BlogDraft, List<String>>?,
    /** False while another dock tab is in front: what's written is kept. */
    showing: Boolean,
    tagsOf: suspend (String) -> List<String>?,
    onClose: () -> Unit, onSubmit: (ComposePostDraft) -> Unit
) {
    val tint = rememberSelfTint(selfProfile?.avatarUrl, dominantColor)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tap = rememberHapticTap()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val editPost = remember { ComposerSeed.editPost }

    // ── What's being made ──
    val straightIn = editPost != null || initialImageUri != null || initialVideoUri != null
    var kind by remember { mutableStateOf(if (editBlog != null) CreateKind.BLOG else if (straightIn) CreateKind.POST else null) }
    // (Opened on one of the two there's no choice to go back to.)
    val chose = remember { kind == null }
    var tagging by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Asking?>(null) }

    var ids by remember { mutableStateOf(1L) }
    fun newId() = ++ids
    val parts = remember {
        mutableStateListOf(
            PostPart(
                id = 1L, text = (editPost?.text ?: "").let { TextFieldValue(it, TextRange(it.length)) },
                images = editPost?.imageUrls?.map { com.mediaviewer.platform.LocalPlatform.parseUri(it) } ?: listOfNotNull(initialImageUri.takeIf { initialVideoUri == null }),
                video = initialVideoUri
            )
        )
    }
    var active by remember { mutableStateOf(0) }
    var alts by remember { mutableStateOf(mapOf<PlatformUri, String>()) }
    var draftId by remember { mutableStateOf<String?>(null) }
    var savingDraft by remember { mutableStateOf(false) }

    val oldLabels = remember { editBlog?.second ?: editPost?.labels ?: emptyList() }
    var adult by remember { mutableStateOf(AdultContentLabel.entries.firstOrNull { it.value in oldLabels }) }
    var graphic by remember { mutableStateOf(GRAPHIC_MEDIA_LABEL in oldLabels) }
    var tags by remember { mutableStateOf(emptySet<String>()) }
    // (A post being edited has its tags read first, and if they can't be,
    // they're left alone.)
    var tagsKnown by remember { mutableStateOf(editPost == null) }
    LaunchedEffect(Unit) { PostTags.load(); editPost?.let { e -> tagsOf(e.postUri)?.let { tags = it.toSet(); tagsKnown = true } } }

    // A blog: its title is the first line, the rest are its rows.
    val rows = remember {
        mutableStateListOf<BlogEditorRow>().apply {
            add(BlogEditorRow(nextBlogRowId(), kind = BlogRowKind.H1, text = (editBlog?.first?.title ?: "").let { TextFieldValue(it, TextRange(it.length)) }))
            editBlog?.first?.rows?.forEach { r ->
                add(
                    BlogEditorRow(
                        id = nextBlogRowId(), kind = r.kind, text = TextFieldValue(r.text, TextRange(r.text.length)), align = r.align, imageUri = r.imageUri,
                        existingBlob = r.existingBlob, existingUrl = r.existingUrl, imageWidth = r.imageWidth, imageHeight = r.imageHeight, alt = r.alt
                    )
                )
            }
        }
    }
    var row by remember { mutableStateOf(0) }

    // A photo taken, or something shared in, while this page is open already.
    val seeded = remember { mutableSetOf<PlatformUri>().apply { initialImageUri?.let(::add); initialVideoUri?.let(::add) } }
    fun attach(images: List<PlatformUri>, video: PlatformUri?) {
        val i = active.coerceIn(0, parts.lastIndex)
        val part = parts[i]
        // (One video or up to ten pictures, never both: Bluesky's own rule.)
        parts[i] = if (video != null) part.copy(video = video, thumbnail = null, videoAlt = "", images = emptyList())
        else if (part.video != null) part
        else part.copy(images = (part.images + images).distinct().take(MAX_IMAGES))
    }
    LaunchedEffect(initialImageUri, initialVideoUri) {
        val image = initialImageUri?.takeIf { seeded.add(it) }
        val video = initialVideoUri?.takeIf { seeded.add(it) }
        if (image != null || video != null) { kind = CreateKind.POST; tagging = false; attach(listOfNotNull(image), video) }
    }

    // ── Writing ──
    val emojiStore = remember { EmojiStore.get(context) }
    LaunchedEffect(Unit) { emojiStore.load() }
    val field = remember { FocusRequester() }
    var refocus by remember { mutableStateOf(0) }
    LaunchedEffect(refocus) { if (refocus > 0) { androidx.compose.runtime.withFrameNanos { }; runCatching { field.requestFocus() }; keyboard?.show() } }

    /** What's typed past the limit goes on in a post after this one. */
    fun write(index: Int, value: TextFieldValue) {
        val part = parts.getOrNull(index) ?: return
        val chunks = greedyChunks(value.text, POST_CHAR_LIMIT)
        if (chunks.size == 1) { parts[index] = part.copy(text = value); return }
        // (An edited post stays one post.)
        if (editPost != null) { parts[index] = part.copy(text = TextFieldValue(value.text.take(POST_CHAR_LIMIT), TextRange(minOf(value.selection.end, POST_CHAR_LIMIT)))); return }
        val first = chunks[0]
        val rest = value.text.substring(first.length)
        val caret = value.selection.end
        parts[index] = part.copy(text = TextFieldValue(first, TextRange(minOf(caret, first.length))))
        val next = parts.getOrNull(index + 1)
        if (next?.spill != true) parts.add(index + 1, PostPart(newId(), spill = true))
        val goesOn = caret > first.length
        val after = rest + next?.takeIf { it.spill }?.text?.text.orEmpty()
        if (goesOn) { active = index + 1; refocus++ }
        write(index + 1, TextFieldValue(after, TextRange(if (goesOn) caret - first.length else after.length)))
        // (That may have moved on to one further along.)
        if (!goesOn) active = index
    }

    fun select(i: Int) {
        // One left empty is gone, like an empty line of a blog.
        val keep = parts.getOrNull(i)?.id ?: return
        parts.removeAll { it.id != keep && it.isEmpty }
        active = parts.indexOfFirst { it.id == keep }.coerceAtLeast(0)
        refocus++
    }

    fun selectRow(i: Int) {
        val keep = rows.getOrNull(i)?.id ?: return
        val title = rows.first().id
        rows.removeAll { it.id != keep && it.id != title && it.kind != BlogRowKind.IMAGE && it.text.text.isEmpty() }
        row = rows.indexOfFirst { it.id == keep }.coerceAtLeast(0)
        if (rows[row].kind != BlogRowKind.IMAGE) refocus++
    }

    fun writeRow(value: TextFieldValue) {
        val at = row.coerceIn(0, rows.lastIndex)
        val current = rows[at]
        val v = if (at > 0 && current.kind == BlogRowKind.TEXT) continueMarkdownList(current.text, value) else value
        val nl = v.text.indexOf('\n')
        if (nl < 0) { rows[at] = current.copy(text = if (at == 0 && v.text.length > 300) current.text else v); return }
        // Return starts the next row.
        val before = v.text.substring(0, nl)
        val after = v.text.substring(nl + 1)
        rows[at] = current.copy(text = TextFieldValue(before, TextRange(before.length)))
        rows.add(at + 1, BlogEditorRow(nextBlogRowId(), text = TextFieldValue(after, TextRange(if (after.contains('\n')) after.length else 0)), align = if (at == 0) LeafletAlign.START else current.align))
        row = at + 1
        refocus++
    }

    fun insertEmoji(entry: EmojiEntry) {
        val i = active.coerceIn(0, parts.lastIndex)
        val t = parts[i].text
        val token = emojiStore.charFor(entry).toString()
        val a = t.selection.min.coerceIn(0, t.text.length)
        val b = t.selection.max.coerceIn(a, t.text.length)
        write(i, TextFieldValue(t.text.substring(0, a) + token + t.text.substring(b), TextRange(a + token.length)))
    }

    // ── The menus under the box ──
    var emojiOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var gifOpen by remember { mutableStateOf(false) }
    var fetching by remember { mutableStateOf(false) }
    val gifs = MessageGifs.controller
    val density = LocalDensity.current
    val ime = WindowInsets.ime.getBottom(density)
    var lastIme by remember { mutableStateOf(0) }
    LaunchedEffect(ime) { if (ime > lastIme && emojiOpen && !renaming) emojiOpen = false; lastIme = ime }
    val selfDid = com.mediaviewer.util.Supporter.selfDid
    LaunchedEffect(emojiOpen, selfDid) { EmojiCloud.requestSync(emojiStore, selfDid, force = !emojiOpen) }
    fun closeMenus() { emojiOpen = false; renaming = false; gifOpen = false }
    fun toggle(gif: Boolean) {
        val opening = if (gif) !gifOpen else !emojiOpen
        closeMenus()
        if (opening) { if (gif) gifOpen = true else emojiOpen = true; focusManager.clearFocus(); keyboard?.hide() } else refocus++
    }
    val place = rememberMenuPlace(emojiOpen, renaming, gifOpen)

    fun addBlogPictures(uris: List<PlatformUri>) {
        val at = (row + 1).coerceIn(1, rows.size)
        rows.addAll(at, uris.map { BlogEditorRow(nextBlogRowId(), kind = BlogRowKind.IMAGE, imageUri = it) })
        row = at + uris.size - 1
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_IMAGES)) { picked ->
        if (picked.isNotEmpty()) scope.launch {
            if (kind == CreateKind.BLOG) { picked.filterNot { isVideoUri(context, it) }.takeIf { it.isNotEmpty() }?.let { addBlogPictures(it) }; return@launch }
            // (A GIF is made a video: Bluesky shows them as looping videos.)
            val ready = picked.map { GifPick.prepare(context, it) }
            attach(ready.map { it.uri }, ready.firstOrNull { it.isVideo }?.uri)
        }
    }
    var thumbnailFor by remember { mutableStateOf(0L) }
    val thumbnails = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val i = parts.indexOfFirst { it.id == thumbnailFor }
        if (uri != null && i >= 0 && parts[i].video != null) parts[i] = parts[i].copy(thumbnail = uri)
    }
    fun pickGif(gif: com.mediaviewer.repository.ColibriGif) {
        if (fetching) return
        fetching = true
        gifOpen = false
        scope.launch {
            val uri = if (kind == CreateKind.BLOG) gifFile(context, gif) else gifForUpload(context, gif)
            fetching = false
            if (uri == null) com.mediaviewer.ui.compat.showPlatformToast("Couldn't add that GIF")
            else if (kind == CreateKind.BLOG) addBlogPictures(listOf(uri)) else attach(emptyList(), uri)
        }
    }

    // A video starts uploading as soon as it's there, and again with a new
    // thumbnail (it's part of the video). In a thread, the last one does.
    val prepared = parts.lastOrNull { it.video != null }
    LaunchedEffect(prepared?.video, prepared?.thumbnail) {
        val video = prepared?.video
        if (video == null) { LocalOverlays.cancelVideoUpload?.invoke(); return@LaunchedEffect }
        // (A moment for a thumbnail picked right after it.)
        delay(400)
        LocalOverlays.prepareVideoUpload?.invoke(video, prepared.thumbnail)
    }

    // ── Out ──
    val blog = kind == CreateKind.BLOG
    val hasMedia = parts.any { it.hasMedia }
    val ready = if (blog) rows.first().text.text.isNotBlank() && rows.drop(1).any { it.kind == BlogRowKind.IMAGE || it.text.text.isNotBlank() }
        else parts.any { !it.isEmpty }
    val labels = listOfNotNull(adult?.value, if (graphic) GRAPHIC_MEDIA_LABEL else null)

    fun post() {
        if (!ready || submitting) return
        focusManager.clearFocus()
        val draft = if (blog) ComposePostDraft(
            mode = ComposeMode.BLOG,
            blog = com.mediaviewer.model.BlogDraft(
                title = rows.first().text.text.trim(), description = editBlog?.first?.description.orEmpty(),
                rows = rows.drop(1).filter { it.kind == BlogRowKind.IMAGE || it.text.text.isNotBlank() || editBlog != null }.map { r ->
                    com.mediaviewer.model.BlogRowDraft(
                        kind = r.kind, text = r.text.text.trimEnd(), align = r.align, imageUri = r.imageUri, existingBlob = r.existingBlob,
                        existingUrl = r.existingUrl, imageWidth = r.imageWidth, imageHeight = r.imageHeight, alt = r.alt
                    )
                },
                editingUri = editBlog?.first?.editingUri
            )
        ) else {
            val full = parts.filterNot { it.isEmpty }
            val sent = full.map { p ->
                ThreadPostDraft(
                    text = p.text.text.trimEnd(), images = p.images, video = p.video, videoThumbnailUri = p.thumbnail,
                    videoAlt = p.videoAlt.trim(), imageAlts = p.images.map { alts[it].orEmpty() }
                )
            }
            val only = full.singleOrNull()
            val tagged = if (hasMedia && tagsKnown) tags.toList() else null
            when {
                only == null -> ComposePostDraft(mode = ComposeMode.THREAD, posts = sent, tags = tagged)
                only.video != null -> ComposePostDraft(
                    mode = ComposeMode.VIDEO, posts = sent, videoUri = only.video, videoThumbnailUri = only.thumbnail,
                    videoTitle = sent[0].text, videoAlt = sent[0].videoAlt, tags = tagged
                )
                else -> ComposePostDraft(mode = ComposeMode.SINGLE, posts = sent, editingPost = editPost, tags = tagged)
            }
        }
        onSubmit(draft.copy(selfLabels = labels, fromDraftId = draftId))
    }

    fun back() {
        when {
            asking != null -> asking = null
            emojiOpen || gifOpen -> closeMenus()
            tagging -> tagging = false
            kind != null && chose -> { focusManager.clearFocus(); kind = null }
            else -> onClose()
        }
    }
    BackHandler(enabled = showing) { back() }

    fun load(d: PostDraftEntry) {
        fun uri(text: String) = com.mediaviewer.platform.LocalPlatform.parseUri(text)
        fun text(t: String) = TextFieldValue(t, TextRange(t.length))
        draftId = d.id
        adult = AdultContentLabel.entries.firstOrNull { it.value == d.adultLabel }
        graphic = d.graphicMedia
        val first = d.posts.firstOrNull()?.text.orEmpty()
        // (One saved in v2 may be of a mode there isn't here.)
        val saved = when (d.mode) {
            "VIDEO" -> listOf(PostPart(newId(), text(listOf(d.videoTitle, d.videoDescription).filter { it.isNotBlank() }.joinToString("\n\n")), video = d.videoUri?.let(::uri), thumbnail = d.videoThumbUri?.let(::uri)))
            "TEXTSHOT" -> listOf(PostPart(newId(), text(listOf(first, d.textshotPostText).filter { it.isNotBlank() }.joinToString("\n\n"))))
            "POLL" -> listOf(PostPart(newId(), text((listOf(first) + d.pollOptions).filter { it.isNotBlank() }.joinToString("\n"))))
            else -> d.posts.map { p -> PostPart(newId(), text(p.text), p.images.map(::uri), p.video?.let(::uri), p.videoThumb?.let(::uri), p.videoAlt) }
        }
        parts.clear()
        parts.addAll(saved.ifEmpty { listOf(PostPart(newId())) })
        active = 0
        // (Longer than a post, from a mode that allowed it.)
        write(0, parts[0].text)
        active = 0
        asking = null
    }
    suspend fun saveDraft() {
        fun keep(uri: PlatformUri) = com.mediaviewer.platform.LocalPlatform.importMedia(context, uri, "drafts")?.toString()
        val entry = withContext(ioDispatcher) {
            val posts = parts.filterNot { it.isEmpty }.map { p -> DraftThreadPost(p.text.text, p.images.mapNotNull(::keep), p.video?.let(::keep), p.thumbnail?.let(::keep), p.videoAlt) }
            PostDraftEntry(id = draftId ?: "", adultLabel = adult?.value, graphicMedia = graphic, mode = if (posts.size == 1 && posts[0].video == null) "SINGLE" else "THREAD", posts = posts)
        }
        LocalData.saveDraft(entry)
        com.mediaviewer.ui.compat.showPlatformToast("Saved to Drafts")
        onClose()
    }

    // ── The page ──
    Box(
        Modifier.fillMaxSize().zIndex(10.5f).background(Color.Black)
            .clickable(interactionSource = null, indication = null) { if (kind != null && !tagging) refocus++ }
    ) {
        SpaceSky(tint, Modifier.matchParentSize())
        AnimatedContent(
            if (tagging) 2 else if (kind != null) 1 else 0,
            transitionSpec = {
                // (On to the next page from the right, back to the right.)
                val way = if (targetState > initialState) 1 else -1
                (slideInHorizontally(motion()) { it * way } + fadeIn(motion())) togetherWith (slideOutHorizontally(motion()) { -it * way } + fadeOut(motion()))
            }, label = "newPost"
        ) { page ->
            when (page) {
                0 -> CreateStacks(tint) { kind = it; refocus++ }
                2 -> TagsPage(
                    tint = tint, picked = tags, onPicked = { tags = it }, locked = !tagsKnown,
                    adult = adult, graphic = graphic, onAdult = { adult = if (adult == it) null else it }, onGraphic = { graphic = !graphic },
                    postLabel = if (editPost != null) "Save" else "Post", posting = submitting, showing = showing,
                    onBack = { tagging = false }, onPost = ::post
                )
                else -> DockGivesWay(showing) { reach ->
                    Column(reach.fillMaxSize()) {
                        val scroll = rememberScrollState()
                        Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).landscapeReadable(SETTINGS_LANDSCAPE_WIDTH)
                                .padding(top = rememberTopCutoutClearance(), bottom = 14.dp)
                        ) {
                            Writer(selfProfile)
                            if (blog) BlogRows(
                                tint, rows, row, onSelect = ::selectRow,
                                onRemove = { i -> rows.removeAt(i); row = (i - 1).coerceAtLeast(0) }
                            ) else parts.forEachIndexed { i, part ->
                                key(part.id) {
                                    PostPreview(
                                        part, tint, emojiStore, on = i == active || parts.size == 1, first = i == 0, alts = alts,
                                        editable = editPost?.imagesEditable != false,
                                        onSelect = { select(i) },
                                        onChange = { p -> val at = parts.indexOfFirst { it.id == part.id }; if (at >= 0) parts[at] = p },
                                        onAlt = { uri, video -> focusManager.clearFocus(); closeMenus(); active = i; asking = Asking.Alt(uri, video) },
                                        onThumbnail = {
                                            thumbnailFor = part.id
                                            thumbnails.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        }
                                    )
                                }
                            }
                        }
                        val part = parts[active.coerceIn(0, parts.lastIndex)]
                        val here = rows[row.coerceIn(0, rows.lastIndex)]
                        ToolBar {
                            if (blog) {
                                val able = row > 0 && here.kind != BlogRowKind.IMAGE
                                listOf("Text" to BlogRowKind.TEXT, "H1" to BlogRowKind.H1, "H2" to BlogRowKind.H2, "H3" to BlogRowKind.H3).forEach { (name, k) ->
                                    ToolCell(tint, name, on = able && here.kind == k, enabled = able) { rows[row] = here.copy(kind = k) }
                                }
                                ToolCell(
                                    tint, "Change alignment", enabled = row > 0,
                                    icon = when (here.align) {
                                        LeafletAlign.START -> Icons.AutoMirrored.Filled.FormatAlignLeft
                                        LeafletAlign.CENTER -> Icons.Default.FormatAlignCenter
                                        LeafletAlign.END -> Icons.AutoMirrored.Filled.FormatAlignRight
                                    }
                                ) { rows[row] = here.copy(align = LeafletAlign.entries[(here.align.ordinal + 1) % LeafletAlign.entries.size]) }
                                ToolCell(tint, "Labels", on = labels.isNotEmpty()) { focusManager.clearFocus(); closeMenus(); asking = Asking.Labels }
                            } else {
                                if (editPost == null) {
                                    ToolCell(tint, "Drafts") {
                                        focusManager.clearFocus(); closeMenus()
                                        asking = if (parts.all { it.isEmpty }) Asking.Drafts else Asking.SaveDraft
                                    }
                                    ToolCell(tint, "Add to Thread", enabled = !part.isEmpty) {
                                        parts.add(active + 1, PostPart(newId())); active++; refocus++
                                    }
                                }
                                val used = part.text.text.length
                                ToolCell(tint, "$used/$POST_CHAR_LIMIT", enabled = false, dim = false) {}
                            }
                        }
                        val next = !blog && hasMedia
                        MessageInputBox(
                            liquidGlass = false, tint = tint, backdrop = null, canSend = ready && !fetching, sending = submitting || fetching,
                            onSend = { if (next) { focusManager.clearFocus(); closeMenus(); tagging = true } else post() },
                            sendLabel = if (next) "Next" else if (editPost != null || editBlog != null) "Save" else "Post",
                            sendNamed = true,
                            onMedia = {
                                picker.launch(PickVisualMediaRequest(if (blog) ActivityResultContracts.PickVisualMedia.ImageOnly else ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                            },
                            mediaEnabled = blog || (part.video == null && part.images.size < MAX_IMAGES && editPost?.imagesEditable != false),
                            // (A blog's text has nowhere to keep an emoji's picture.)
                            onEmoji = if (blog) null else ({ toggle(gif = false) }),
                            onGif = if (gifs == null) null else ({ toggle(gif = true) }),
                            gifEnabled = blog || (!part.hasMedia && editPost == null)
                        ) {
                            Box(Modifier.fillMaxWidth().heightIn(max = 156.dp).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 15.dp, bottom = 9.dp)) {
                                if (blog && here.kind == BlogRowKind.IMAGE) Spacer(Modifier.height(28.dp))
                                else GrowingTextField(
                                    value = if (blog) here.text else part.text,
                                    onValueChange = { v -> if (blog) writeRow(v) else write(active.coerceIn(0, parts.lastIndex), v) },
                                    placeholder = if (!blog) "What's new?" else if (row == 0) "Title" else "Write your blog…",
                                    focusRequester = field, emojiStore = if (blog) null else emojiStore,
                                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp, lineHeight = 21.sp)
                                )
                            }
                        }
                        MenuRoom(place, Modifier.background(Color.Black)) {
                            if (gifOpen && gifs != null) CommunityGifPanel(
                                gifs, height = place.height, tint = tint, floating = false, onPick = { pickGif(it) },
                                onSignInAgain = MessageGifs.signIn, liquidGlass = false
                            )
                            if (emojiOpen) EmojiPanel(
                                store = emojiStore, height = place.height, compact = renaming, liquidGlass = false, tint = tint,
                                onPickEmoji = { insertEmoji(it) }, onEditingChange = { renaming = it }, modifier = Modifier.fillMaxWidth(),
                                showAccounts = true, selfDid = selfDid, selfAvatarUrl = selfProfile?.avatarUrl
                            )
                        }
                    }
                }
            }
        }

        if (emojiOpen) PublicDataNotice(PublicDataKind.EMOJI, liquidGlass = false, tint = tint, backdrop = null)
        when (val ask = asking) {
            is Asking.Alt -> AltTextDialog(
                image = parts.firstOrNull { it.video == ask.media }?.thumbnail ?: ask.media,
                initial = if (ask.video) parts.firstOrNull { it.video == ask.media }?.videoAlt.orEmpty() else alts[ask.media].orEmpty(),
                liquidGlass = false, dominantColor = tint,
                onSave = { text ->
                    if (ask.video) parts.indexOfFirst { it.video == ask.media }.let { if (it >= 0) parts[it] = parts[it].copy(videoAlt = text.take(VIDEO_ALT_TEXT_LIMIT)) }
                    else alts = if (text.isBlank()) alts - ask.media else alts + (ask.media to text)
                    asking = null
                },
                onDismiss = { asking = null }
            )
            Asking.Drafts -> DraftsPopup(liquidGlass = false, tint = tint, backdrop = null, onPick = { load(it) }, onDismiss = { asking = null })
            Asking.SaveDraft -> ConfirmPopup(
                title = "Save as a draft?", message = "", confirmLabel = "Save Draft", liquidGlass = false, tint = tint, backdrop = null,
                destructive = false, busy = savingDraft,
                onConfirm = { if (!savingDraft) { savingDraft = true; scope.launch { try { saveDraft() } finally { savingDraft = false } } } },
                onDismiss = { asking = null }
            )
            Asking.Labels -> ContentLabelsPopup(
                adult = adult, graphic = graphic, liquidGlass = false, tint = tint,
                onAdultChange = { adult = if (adult == it) null else it }, onGraphicChange = { graphic = it }, onDismiss = { asking = null }
            )
            null -> {}
        }
    }
}

/** Who's posting, at the top of the page. */
@Composable
private fun Writer(self: AuthorInfo?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AsyncImage(
            model = self?.avatarUrl, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(40.dp).clip(AvatarShape).background(Color.Black)
        )
        NameAndHandle(Modifier.weight(1f)) {
            androidx.compose.material3.Text(self?.displayName?.ifBlank { self.handle }.orEmpty(), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            androidx.compose.material3.Text(self?.let { "@${it.handle}" }.orEmpty(), color = DimGray, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One post as it will look. A tap makes it the one being written. */
@Composable
private fun PostPreview(
    part: PostPart, tint: Color, emojiStore: EmojiStore, on: Boolean, first: Boolean, alts: Map<PlatformUri, String>, editable: Boolean,
    onSelect: () -> Unit, onChange: (PostPart) -> Unit, onAlt: (PlatformUri, Boolean) -> Unit, onThumbnail: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().graphicsLayer { alpha = if (on) 1f else 0.5f }
            .clickable(interactionSource = null, indication = null, onClick = onSelect)
    ) {
        // (One thread: a line between its posts, like between any two.)
        if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(v3Fill(tint)))
        if (part.text.text.isNotEmpty() || !part.hasMedia) Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
            val library = emojiStore.state
            val drawn = remember(emojiStore, library) { emojiVisualTransformation(emojiStore) }
            BasicTextField(
                value = part.text.text, onValueChange = {}, enabled = false, readOnly = true,
                textStyle = androidx.compose.material3.LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 17.sp, lineHeight = 24.sp)),
                visualTransformation = drawn, onTextLayout = { layout = it }, modifier = Modifier.fillMaxWidth()
            )
            EmojiFieldOverlay(part.text.text, layout, emojiStore)
        }
        if (part.images.isNotEmpty()) PostPictures(
            part.images, tint, alts, editable, onAlt = { onAlt(it, false) },
            onRemove = { gone -> onChange(part.copy(images = part.images - gone)) }, onOrder = { onChange(part.copy(images = it)) }
        )
        part.video?.let { video ->
            PostVideo(
                video, part.thumbnail, tint, hasAlt = part.videoAlt.isNotBlank(), onAlt = { onAlt(video, true) }, onThumbnail = onThumbnail,
                onRemove = { onChange(part.copy(video = null, thumbnail = null, videoAlt = "")) }
            )
        }
    }
}

/** A blog as it will look, its title first. A tap on a row writes in it. */
@Composable
private fun BlogRows(tint: Color, rows: List<BlogEditorRow>, selected: Int, onSelect: (Int) -> Unit, onRemove: (Int) -> Unit) {
    val tap = rememberHapticTap()
    rows.forEachIndexed { i, r ->
        key(r.id) {
            val on = i == selected
            val align = when (r.align) { LeafletAlign.START -> TextAlign.Start; LeafletAlign.CENTER -> TextAlign.Center; LeafletAlign.END -> TextAlign.End }
            if (r.kind == BlogRowKind.IMAGE) Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable(interactionSource = null, indication = null) { tap(); onSelect(i) }) {
                AsyncImage(model = r.imageUri ?: r.existingUrl, contentDescription = r.alt.ifBlank { null }, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                RemoveCell(tint, Modifier.align(Alignment.TopEnd)) { onRemove(i) }
            } else {
                val (size, weight) = when {
                    i == 0 -> 28 to FontWeight.Bold
                    r.kind == BlogRowKind.H1 -> 24 to FontWeight.Bold
                    r.kind == BlogRowKind.H2 -> 20 to FontWeight.Bold
                    r.kind == BlogRowKind.H3 -> 17 to FontWeight.SemiBold
                    else -> 16 to FontWeight.Normal
                }
                // (The row being written has a line at its start, so an empty
                // one is there to be seen.)
                Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).clickable(interactionSource = null, indication = null) { onSelect(i) }) {
                    Box(Modifier.padding(vertical = 5.dp).width(3.dp).fillMaxHeight().background(if (on) Color.White else Color.Transparent))
                    androidx.compose.material3.Text(
                        r.text.text, color = Color.White, fontSize = size.sp, lineHeight = (size * 1.35f).sp, fontWeight = weight, textAlign = align,
                        modifier = Modifier.weight(1f).padding(start = 11.dp, end = 14.dp, top = 5.dp, bottom = 5.dp)
                    )
                }
            }
        }
    }
}

/** The cells right above the message box. */
@Composable
private fun ToolBar(cells: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(38.dp).background(Color.Black), content = cells)

@Composable
private fun RowScope.ToolCell(
    tint: Color, name: String, on: Boolean = false, enabled: Boolean = true, icon: ImageVector? = null,
    dim: Boolean = !enabled, onClick: () -> Unit
) {
    val tap = rememberHapticTap()
    Box(
        Modifier.weight(1f).fillMaxHeight().background(if (on) v3Fill(tint) else Color.Black).border(0.5.dp, v3Fill(tint))
            .clickable(enabled = enabled) { tap(); onClick() },
        contentAlignment = Alignment.Center
    ) {
        val ink = Color.White.copy(alpha = if (dim) 0.4f else 1f)
        if (icon != null) Icon(icon, contentDescription = name, tint = ink, modifier = Modifier.size(18.dp))
        else Text(name, color = ink, fontSize = 13.sp, maxLines = 1, softWrap = false, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}
