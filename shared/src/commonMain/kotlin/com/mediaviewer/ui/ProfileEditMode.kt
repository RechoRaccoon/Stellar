package com.mediaviewer.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.layout.layout
import com.mediaviewer.ui.compat.platformNavBarSpace
import androidx.compose.ui.input.pointer.pointerInput

import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Upload
import com.mediaviewer.ui.theme.CircularProgressIndicator
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.ink
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.model.ProfileData
import com.mediaviewer.model.ProfileLinkDraft
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.ui.compat.ActivityResultContracts
import com.mediaviewer.ui.compat.LocalContext
import com.mediaviewer.ui.compat.PickVisualMediaRequest
import com.mediaviewer.ui.compat.Toast
import com.mediaviewer.ui.compat.rememberLauncherForActivityResult
import com.mediaviewer.ui.theme.Motion
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.ui.theme.tween
import com.mediaviewer.util.GifPick
import com.mediaviewer.util.ProfileStyle
import com.mediaviewer.util.ProfileStyles
import com.mediaviewer.util.Supporter
import com.mediaviewer.util.rememberHapticTap
import kotlinx.coroutines.launch

/** What saves a profile's Bluesky half (see MainViewModel.updateOwnProfile). */
internal typealias SaveOwnProfile =
    (displayName: String, bio: String, handle: String, avatar: PlatformUri?, banner: PlatformUri?, links: List<ProfileLinkDraft>?, onDone: (String?) -> Unit) -> Unit

/**
 * v3's Edit Profile: not a popup but the profile itself, with its words and
 * pictures changed where they are. This is everything changed so far; it's
 * kept nowhere until [save], and shown on the page meanwhile (the style
 * through [ProfileStyles.preview], so the whole app wears it). v2 has
 * EditProfileDialog.
 */
internal class ProfileEdit(private val author: AuthorInfo, private val profile: ProfileData, val savedStyle: ProfileStyle) {
    private val savedLinks = profile.links.map { ProfileLinkDraft(url = it.url, title = it.title, uri = it.uri, iconUrl = it.icon) }

    var name by mutableStateOf(author.displayName)
    var handle by mutableStateOf(author.handle)
    var pronouns by mutableStateOf(profile.pronouns)
    var bio by mutableStateOf(TextFieldValue(profile.description, TextRange(profile.description.length)))
    var links by mutableStateOf(savedLinks)

    /** A picture, for Bluesky… */
    var avatar by mutableStateOf<PlatformUri?>(null)
    var banner by mutableStateOf<PlatformUri?>(null)
    /** …or a video (or a GIF made into one), cropped, for Stellar. */
    var iconVideo by mutableStateOf<PlatformUri?>(null)
    var bannerVideo by mutableStateOf<PlatformUri?>(null)

    private var styleNow by mutableStateOf(savedStyle)
    var style: ProfileStyle
        get() = styleNow
        set(v) { styleNow = v; ProfileStyles.preview = author.did to v }

    var saving by mutableStateOf(false)
    /** A picked file being looked at, or a GIF being made into a video:
     *  true for the icon's, false for the banner's. */
    var preparing by mutableStateOf<Boolean?>(null)
    /** A picked video waiting to be cropped, and whether it's the icon's. */
    var cropping by mutableStateOf<Pair<PlatformUri, Boolean>?>(null)
    var colorOpen by mutableStateOf(false)
    var effectOpen by mutableStateOf(false)
    var discardOpen by mutableStateOf(false)
    /** The link form: null is closed, -1 adds one. */
    var linkForm by mutableStateOf<Int?>(null)
    val linkDrag = LinkDragState()

    val busy: Boolean get() = saving || preparing != null || cropping != null
    val popupOpen: Boolean get() = effectOpen || discardOpen

    private val profileChanged: Boolean get() =
        name != author.displayName || bio.text != profile.description || handle != author.handle || links != savedLinks || avatar != null || banner != null
    val changed: Boolean get() = profileChanged || pronouns.trim() != profile.pronouns || style != savedStyle || iconVideo != null || bannerVideo != null

    /** A picture replaces a moving one; a video leaves Bluesky's picture alone. */
    fun setPicture(uri: PlatformUri, icon: Boolean) {
        if (icon) { avatar = uri; iconVideo = null; style = style.copy(iconVideo = null) }
        else { banner = uri; bannerVideo = null; style = style.copy(bannerVideo = null) }
    }
    fun setVideo(uri: PlatformUri, icon: Boolean) {
        if (icon) { avatar = null; iconVideo = uri } else { banner = null; bannerVideo = uri }
    }

    // What already went through, so trying again after a failure further on
    // doesn't upload it all a second time.
    private var sent: List<Any?>? = null
    private val uploaded = HashMap<String, com.mediaviewer.util.BannerVideo>()

    /** Saves what changed: the profile, then the videos, then the style
     *  that points at them. [onDone] only once all of it is in. */
    fun save(saveProfile: SaveOwnProfile, onDone: () -> Unit) {
        if (busy) return
        if (!changed) { onDone(); return }
        saving = true
        fun failed(why: String) { saving = false; Toast.makeText(null, why, Toast.LENGTH_LONG).show() }
        fun saveStyle() {
            val saver = ProfileStyles.saver
            if (style == savedStyle || saver == null) { saving = false; onDone() }
            else saver(style) { err -> if (err != null) failed(err) else { saving = false; onDone() } }
        }
        fun upload(video: PlatformUri?, then: () -> Unit, keep: (com.mediaviewer.util.BannerVideo) -> Unit) {
            val uploader = ProfileStyles.bannerUploader
            val done = video?.let { uploaded[it.toString()] }
            if (done != null) { keep(done); then() }
            else if (video == null || uploader == null) then()
            else uploader(video) { blob, err ->
                if (blob == null) failed(err ?: "Upload failed") else { uploaded[video.toString()] = blob; keep(blob); then() }
            }
        }
        fun saveVideos() = upload(iconVideo, then = {
            upload(bannerVideo, then = { saveStyle() }) { style = style.copy(bannerVideo = it) }
        }) { style = style.copy(iconVideo = it) }
        // (Pronouns: their own field of the Bluesky profile, written on their own.)
        fun savePronouns(then: () -> Unit) {
            val saver = ProfileStyles.pronounsSaver
            if (pronouns.trim() == profile.pronouns || saver == null) then()
            else saver(pronouns) { err -> if (err != null) failed(err) else then() }
        }
        val sending = listOf(name, bio.text, handle, links, avatar, banner)
        if (profileChanged && sent != sending) saveProfile(name.trim(), bio.text, handle, avatar, banner, links.takeIf { it != savedLinks }) { err ->
            if (err != null) failed(err) else { sent = sending; savePronouns { saveVideos() } }
        } else savePronouns { saveVideos() }
    }
}

/** What was just saved, from this device, until the page has it from the
 *  network: without it the old picture came back for a moment. */
internal class SavedPictures(edit: ProfileEdit, author: AuthorInfo, profile: ProfileData?) {
    private val avatarWas = author.avatarUrl
    private val bannerWas = profile?.bannerUrl
    private val avatar = edit.avatar
    private val banner = edit.banner
    private val iconVideo = edit.iconVideo?.let { it to edit.style.iconVideo?.cid }
    private val bannerVideo = edit.bannerVideo?.let { it to edit.style.bannerVideo?.cid }

    fun avatar(now: String?) = avatar?.takeIf { now == avatarWas }
    fun banner(now: String?) = banner?.takeIf { now == bannerWas }
    fun iconVideo(cid: String?) = iconVideo?.takeIf { it.second == cid }?.first
    fun bannerVideo(cid: String?) = bannerVideo?.takeIf { it.second == cid }?.first
}

/** True for what's on the page being edited but isn't part of it: it's
 *  dimmed and doesn't open. */
internal val LocalPageEdited = staticCompositionLocalOf { false }

/** What can't be changed while the page is edited ([edited]): dimmed, and
 *  out of reach (a tab, a post). */
internal fun Modifier.offWhileEdited(edited: Boolean): Modifier =
    if (!edited) this else this.graphicsLayer { alpha = 0.4f }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

/** Opens the photo picker, for a picture, a GIF or a video alike, and puts
 *  what's picked where it goes. Call the result with true for the icon. */
@Composable
internal fun rememberProfilePicturePicker(edit: ProfileEdit): (Boolean) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun picked(uri: PlatformUri?, icon: Boolean) {
        if (uri == null) return
        edit.preparing = icon
        scope.launch {
            val file = runCatching { GifPick.prepare(context, uri, webp = true) }.getOrNull()
            edit.preparing = null
            if (file == null) return@launch
            if (!file.isVideo) edit.setPicture(file.uri, icon)
            else if (Supporter.active) edit.cropping = file.uri to icon
            else Supporter.openPage()
        }
    }
    val pickIcon = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked(it, true) }
    val pickBanner = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked(it, false) }
    return { icon ->
        if (!edit.busy) (if (icon) pickIcon else pickBanner).launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }
}

/** Over a picture that can be changed: the color, see-through, and an
 *  upload icon. Fades in and out with [edit]. */
@Composable
internal fun BoxScope.UploadTint(edit: ProfileEdit?, icon: Boolean, tint: Color, shape: Shape? = null) {
    AnimatedVisibility(edit != null, Modifier.matchParentSize(), enter = fadeIn(motion()), exit = fadeOut(motion())) {
        Box(Modifier.fillMaxSize().then(if (shape != null) Modifier.clip(shape) else Modifier).v3Glass(tint), contentAlignment = Alignment.Center) {
            if (edit?.preparing == icon) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            else Icon(Icons.Default.Upload, contentDescription = tr("Change picture"), tint = Color.White, modifier = Modifier.size(28.dp))
        }
    }
}

/** Round or square: two small cells, the one that's on filled. */
@Composable
internal fun IconShapeToggle(edit: ProfileEdit, tint: Color) {
    val tap = rememberHapticTap()
    val square = edit.style.squareIcon
    val shape = RoundedCornerShape(12.dp)
    val label = tr("Square Profile Icon")
    Row(
        Modifier.clip(shape).v3Surface(tint).border(1.dp, v3Fill(tint), shape)
            .semantics { contentDescription = label }
            .clickable(enabled = !edit.saving) {
                tap()
                if (Supporter.active) edit.style = edit.style.copy(squareIcon = !square) else Supporter.openPage()
            }
    ) {
        listOf(false, true).forEach { cell ->
            val ink = com.mediaviewer.ui.theme.rememberInk()
            Canvas(Modifier.size(26.dp).background(cellFill(cell == square, tint, Color.Transparent)).ink(ink)) {
                val side = 11.dp.toPx()
                val at = Offset((size.width - side) / 2f, (size.height - side) / 2f)
                val line = Stroke(1.75.dp.toPx())
                drawRoundRect(ink.of(Color.White), at, Size(side, side), CornerRadius(if (cell) side / 5f else side / 2f), style = line)
            }
        }
    }
}

/** The bio as it's always drawn, to type in. Until it's tapped, a typing
 *  mark blinks slowly at its end. */
@Composable
internal fun BioField(edit: ProfileEdit, style: TextStyle, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    var laidOut by remember { mutableStateOf<TextLayoutResult?>(null) }
    BasicTextField(
        value = edit.bio,
        onValueChange = { v ->
            // (Pasting too much keeps what fits.)
            edit.bio = if (v.text.length <= BIO_MAX) v else v.copy(text = v.text.take(BIO_MAX))
        },
        enabled = !edit.saving,
        textStyle = LocalTextStyle.current.merge(style),
        cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default),
        onTextLayout = { laidOut = it },
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        decorationBox = { field ->
            Box(Modifier.typingMark(laidOut, !focused)) { field() }
        }
    )
}

/** A typing mark blinking slowly after the last letter: this can be typed in. */
@Composable
internal fun Modifier.typingMark(text: TextLayoutResult?, on: Boolean): Modifier {
    val blink = rememberInfiniteTransition(label = "typingMark")
    val shown by blink.animateFloat(
        1f, 0f, infiniteRepeatable(tween(850, easing = LinearEasing), RepeatMode.Reverse), label = "typingMark"
    )
    return this.drawWithContent {
        drawContent()
        if (on && text != null) {
            val end = text.getCursorRect(text.layoutInput.text.length)
            drawRect(Color.White.copy(alpha = shown), Offset(end.left + 1.dp.toPx(), end.top), Size(1.75.dp.toPx(), end.height))
        }
    }
}
private const val BIO_MAX = 256

/** The name or the handle, to type in where it stands. */
@Composable
internal fun NameField(
    value: String, onValue: (String) -> Unit, style: TextStyle, enabled: Boolean, prefix: String = "",
    modifier: Modifier = Modifier, keys: KeyboardActions = KeyboardActions.Default
) {
    var focused by remember { mutableStateOf(false) }
    var laidOut by remember { mutableStateOf<TextLayoutResult?>(null) }
    BasicTextField(
        value = value, onValueChange = { onValue(it.replace("\n", "")) }, singleLine = true, enabled = enabled,
        textStyle = LocalTextStyle.current.merge(style), cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(
            capitalization = if (prefix.isEmpty()) KeyboardCapitalization.Words else KeyboardCapitalization.None,
            autoCorrectEnabled = prefix.isEmpty(), imeAction = ImeAction.Done
        ),
        onTextLayout = { laidOut = it }, keyboardActions = keys,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        decorationBox = { field ->
            Row { if (prefix.isNotEmpty()) com.mediaviewer.ui.theme.PlainText(prefix, style = LocalTextStyle.current.merge(style)); Box(Modifier.typingMark(laidOut, !focused)) { field() } }
        }
    )
}

/** Your own profile's button at the top left: Edit, then a checkmark that
 *  saves. */
@Composable
internal fun EditProfileBubble(edit: ProfileEdit?, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, onEdit: () -> Unit, onSave: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = com.mediaviewer.ui.theme.CircleShape
    val base = Modifier.size(BACK_BUBBLE_SIZE).clip(shape).clickable(enabled = edit?.busy != true) { tap(); if (edit == null) onEdit() else onSave() }
    val content: @Composable () -> Unit = {
        Crossfade(if (edit == null) 0 else if (edit.saving) 2 else 1, animationSpec = motion(), label = "editButton") { look ->
            // (Saving is lit, the color on white: over the banner's own tint a
            // button in the color can't be told apart.)
            Box(Modifier.fillMaxSize().then(if (look == 0) Modifier else Modifier.background(Color.White)), contentAlignment = Alignment.Center) {
                when (look) {
                    0 -> Icon(Icons.Default.Edit, contentDescription = tr("Edit"), tint = Color.White, modifier = Modifier.size(18.dp))
                    1 -> Icon(Icons.Default.Check, contentDescription = tr("Save"), tint = v3Fill(tint), modifier = Modifier.size(22.dp))
                    else -> CircularProgressIndicator(color = v3Fill(tint), strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
    if (liquidGlass) LiquidGlassSurface(modifier = base, shape = shape, tint = tint, backdrop = backdrop, contentAlignment = Alignment.Center) { content() }
    else Box(base.v3Surface(tint, filled = true, shape = shape)) { content() }
}

/** In the dock's place while a profile is edited: its two buttons. */
@Composable
internal fun ProfileEditDock(edit: ProfileEdit, tint: Color) {
    val tap = rememberHapticTap()
    // (Down over the navigation bar's room too, as the dock is, not stopping
    // short of the bottom; the words stay in the dock's own height.)
    val below = WindowInsets.platformNavBarSpace.getBottom(androidx.compose.ui.platform.LocalDensity.current)
    Row(
        Modifier.fillMaxSize().layout { m, c ->
            val p = m.measure(c.copy(minHeight = c.minHeight + below, maxHeight = c.maxHeight + below))
            layout(c.maxWidth, c.maxHeight) { p.place(0, 0) }
        },
        horizontalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        listOf("Profile Color", "Profile Effect").forEachIndexed { i, label ->
            Box(
                Modifier.weight(1f).fillMaxHeight().dockCell(tint).clickable(enabled = !edit.busy) {
                    tap()
                    if (!Supporter.active) Supporter.openPage()
                    else if (i == 0) edit.colorOpen = true else edit.effectOpen = true
                },
                contentAlignment = Alignment.TopCenter
            ) {
                Box(Modifier.fillMaxWidth().height(Dock.HEIGHT), contentAlignment = Alignment.Center) {
                    Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** Everything that opens over the profile while it's edited. */
@Composable
internal fun ProfileEditPopups(
    edit: ProfileEdit, author: AuthorInfo, profile: ProfileData?, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    onLeave: () -> Unit
) {
    com.mediaviewer.ui.compat.BackHandler {
        when {
            edit.saving -> Unit
            edit.effectOpen -> edit.effectOpen = false
            edit.changed -> edit.discardOpen = true
            else -> onLeave()
        }
    }
    // (What the profile wears without a color picked: where the wheel starts.)
    val own = rememberProfileTint(profile?.bannerUrl, author.avatarUrl)
    // (What's picked shows on the profile and everywhere your color is while
    // it's edited; the wheel shows it as it turns. Cancel puts back what was
    // there, leaving takes it away.)
    val picked = edit.style.colorA
    LaunchedEffect(picked, edit.colorOpen) {
        if (!edit.colorOpen) { ColorPreview.did = author.did; ColorPreview.color = picked?.let { Color(it) } }
    }
    androidx.compose.runtime.DisposableEffect(author.did) { onDispose { ColorPreview.color = null; ColorPreview.did = null } }
    if (edit.colorOpen) ColorWheelDialog(
        initial = edit.style.colorA?.let { Color(it) } ?: ownSelfTint(own), title = "Profile Color",
        onChange = { ColorPreview.did = author.did; ColorPreview.color = it },
        onDismiss = { edit.colorOpen = false },
        // (Both of the record's colors, for versions that still read two.)
        onPick = { c -> edit.style = edit.style.copy(colorA = c.toArgb(), colorB = c.toArgb()); edit.colorOpen = false },
        onReset = if (edit.style.colorA == null) null else {
            { edit.style = edit.style.copy(colorA = null, colorB = null); edit.colorOpen = false }
        }
    )
    FadingPopupHost(if (edit.effectOpen) edit else null) { EffectPopup(it, liquidGlass, tint, backdrop) }
    edit.cropping?.let { (video, icon) ->
        VideoCropDialog(
            uri = video, aspect = if (icon) 1f else BANNER_VIDEO_ASPECT, round = icon,
            maxWidth = if (icon) ICON_VIDEO_SIDE else BANNER_VIDEO_WIDTH,
            maxHeight = if (icon) ICON_VIDEO_SIDE else (BANNER_VIDEO_WIDTH / BANNER_VIDEO_ASPECT).toInt(),
            tint = tint, liquidGlass = liquidGlass, square = edit.style.squareIcon,
            onCropped = { edit.setVideo(it, icon); edit.cropping = null },
            onDismiss = { edit.cropping = null }
        )
    }
    edit.linkForm?.let { at ->
        LinkFormPopup(
            editing = edit.links.getOrNull(at),
            existingUrls = edit.links.filterIndexed { i, _ -> i != at }.map { it.url },
            tint = tint, liquidGlass = liquidGlass, backdrop = backdrop,
            onDismiss = { edit.linkForm = null },
            onSave = { link ->
                edit.links = if (at < 0) edit.links + link else edit.links.mapIndexed { i, l -> if (i == at) link else l }
                edit.linkForm = null
            },
            onRemove = if (at < 0) null else { { edit.links = edit.links.filterIndexed { i, _ -> i != at }; edit.linkForm = null } }
        )
    }
    if (edit.linkDrag.active) edit.linkDrag.link?.let { LinkDragGhost(edit.linkDrag, it, tint, liquidGlass) }
    if (edit.discardOpen) ConfirmPopup(
        title = "Discard changes?", message = "", confirmLabel = "Discard",
        liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
        onConfirm = { edit.discardOpen = false; onLeave() }, onDismiss = { edit.discardOpen = false }
    )
}

/** The effects, two across, the picked one filled. Picking one plays it
 *  (the profile does that for any new one). */
@Composable
private fun EffectPopup(edit: ProfileEdit, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?) {
    val tap = rememberHapticTap()
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { edit.effectOpen = false },
        contentAlignment = Alignment.Center
    ) {
        PopupSheetSurface(liquidGlass, tint, backdrop, Modifier.padding(horizontal = 24.dp).widthIn(max = 380.dp).fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Profile Effect", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
                // ("None" has a row to itself, so the rest pair up.)
                (listOf(ProfileStyles.EFFECTS.take(1)) + ProfileStyles.EFFECTS.drop(1).chunked(2)).forEach { line ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        line.forEach { (id, label) ->
                            val on = id == edit.style.effect
                            Box(
                                Modifier.weight(1f).height(40.dp)
                                    .v3Panel(if (on) tint else tint.copy(alpha = 0f), RoundedCornerShape(12.dp))
                                    .clickable { tap(); edit.style = edit.style.copy(effect = id); edit.effectOpen = false },
                                contentAlignment = Alignment.Center
                            ) { Text(label, color = Color.White, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
}
