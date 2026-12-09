package com.mediaviewer.ui

import androidx.compose.ui.graphics.graphicsLayer
import com.mediaviewer.platform.PlatformUri as Uri

import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.compat.rememberLauncherForActivityResult
import com.mediaviewer.ui.compat.PickVisualMediaRequest
import com.mediaviewer.ui.compat.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.DimGray
import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import com.mediaviewer.i18n.Text
import com.mediaviewer.model.ProfileLinkDraft
import com.mediaviewer.model.MAX_PROFILE_LINKS
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.model.ProfileData
import com.mediaviewer.util.rememberHapticTap
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.toArgb

/**
 * Item 19: the profile page's edit popup, centered over the (blurred)
 * profile. Rows:
 *  1. avatar (left) and banner (right), side by side, same height — tap
 *     either to pick a new picture from your photos;
 *  2. the whole bio;
 *  3. display name and handle.
 * Every text is editable in place (tap it and type). Close / Save at the
 * bottom; Save uploads whatever changed and closes on success.
 */
@Composable
fun EditProfileDialog(
    author: AuthorInfo,
    profile: ProfileData?,
    tint: Color,
    liquidGlass: Boolean,
    /** The page's live glass backdrop, for glass popups opened from here. */
    backdrop: GlassBackdrop? = null,
    /** The profile's links for the Links section, or null when unknown
     *  (the section is hidden then, so a save can't wipe them). */
    initialLinks: List<ProfileLinkDraft>? = null,
    onDismiss: () -> Unit,
    onSave: (displayName: String, bio: String, handle: String, avatar: Uri?, banner: Uri?, links: List<ProfileLinkDraft>?, onDone: (String?) -> Unit) -> Unit
) {
    val tap = rememberHapticTap()
    var displayName by remember { mutableStateOf(author.displayName) }
    var bio by remember { mutableStateOf(profile?.description.orEmpty()) }
    var handle by remember { mutableStateOf(author.handle) }
    var newAvatar by remember { mutableStateOf<Uri?>(null) }
    var newBanner by remember { mutableStateOf<Uri?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var links by remember { mutableStateOf(initialLinks) }
    /** The link form: which list entry is being edited (null = adding). */
    var linkFormIndex by remember { mutableStateOf<Int?>(null) }
    var linkFormOpen by remember { mutableStateOf(false) }
    /** Drag state for the Links row (the Hub feed row's system): the row
     *  reads it, and the lifted ghost below renders from it. */
    val linkDrag = remember { LinkDragState() }
    BackHandler(enabled = !saving, onBack = onDismiss)

    // ── Supporter customizations (one record: icon shape, effect, colors) ──
    val supporter = com.mediaviewer.util.Supporter.active
    val savedStyle = remember { com.mediaviewer.util.ProfileStyles.peek(author.did) ?: com.mediaviewer.util.ProfileStyle() }
    var style by remember { mutableStateOf(savedStyle) }
    // The color the profile has without one picked (from its picture and
    // banner together): what the picker starts from.
    val autoColor = rememberProfileTint(profile?.bannerUrl, author.avatarUrl)
    var colorPicker by remember { mutableStateOf(false) }
    var effectMenu by remember { mutableStateOf(false) }

    val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) newAvatar = uri }
    val pickBanner = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) newBanner = uri }
    val imagesOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    // Video icon and banner (the "Video" tab above the banner): picked,
    // cropped in VideoCropDialog, and only the cropped copy is uploaded
    // to your PDS — when you Save.
    var videoSlots by remember { mutableStateOf(false) }
    var newIconVideo by remember { mutableStateOf<com.mediaviewer.platform.PlatformUri?>(null) }
    var newBannerVideo by remember { mutableStateOf<com.mediaviewer.platform.PlatformUri?>(null) }
    /** A picked video waiting in the crop popup: (video, for the icon?). */
    var cropping by remember { mutableStateOf<Pair<com.mediaviewer.platform.PlatformUri, Boolean>?>(null) }
    var pickingIcon by remember { mutableStateOf(false) }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) cropping = uri to pickingIcon }
    val videosOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)

    val fieldColor = Color.White.copy(alpha = 0.07f)
    val shape = RoundedCornerShape(24.dp)

    // Only Close (or Back) closes it: a stray tap outside would lose
    // unsaved edits — but the scrim still swallows the tap, so it never
    // reaches the profile page behind the dialog.
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { linkDrag.rootOrigin = it.positionInRoot() }
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null
            ) { }
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.padding(horizontal = 18.dp).widthIn(max = 440.dp).fillMaxWidth()
                .popupPanel(tint, shape)
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null
                ) {}
                // As tall as everything in it (it used to stop at 640dp
                // and scroll). It only scrolls when the screen itself has
                // no room left — the keyboard open, or landscape.
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {

            // Row 1: avatar | banner, same height. Above the banner's
            // top-right corner, "Default" / "Video" switch which pair you're
            // setting: the picture icon and banner, or the video ones
            // (what the profile shows doesn't change by switching).
            // The banner's own shape (width / height), read as it loads:
            // the row's height follows it so both previews show their whole
            // picture, uncropped, with nothing around it.
            var bannerShape by remember { mutableStateOf(3f) }
            // (Square at the top right, where the tabs above meet it.)
            val bannerSlotShape = RoundedCornerShape(topStart = 16.dp, topEnd = 0.dp, bottomEnd = 16.dp, bottomStart = 16.dp)
            // The title, with the Default / Animated tabs in the room already
            // under it, sitting on the banner's corner (no extra height).
            Box(Modifier.fillMaxWidth().height(36.dp)) {
                Text("Edit Profile", color = Babyfur.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.TopStart))
                Row(Modifier.align(Alignment.BottomEnd)) {
                // Two joined tabs: square where they meet, and the right
                // one's right edge running straight down into the banner.
                @Composable
                fun SlotTab(label: String, selected: Boolean, left: Boolean, onClick: () -> Unit) {
                    val tabShape = if (left) RoundedCornerShape(topStart = 10.dp) else RoundedCornerShape(topEnd = 10.dp)
                    Box(
                        Modifier.height(24.dp).clip(tabShape)
                            .background(if (selected) tint.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f))
                            .clickable(enabled = !saving) { tap(); onClick() }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label, color = if (selected) Color.White else Color.White.copy(alpha = 0.7f), fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = if (!left) Modifier.supporterShine(!supporter) else Modifier
                        )
                    }
                }
                SlotTab("Default", !videoSlots, left = true) { videoSlots = false }
                SlotTab("Animated", videoSlots, left = false) { if (supporter) videoSlots = true else { onDismiss(); com.mediaviewer.util.Supporter.openPage() } }
            }
            }
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Icon (rowH square) + 10dp + banner (rowH tall, rowH × shape wide)
            // = the whole width.
            val a = (if (videoSlots) com.mediaviewer.ui.BANNER_VIDEO_ASPECT else bannerShape).coerceIn(1f, 6f)
            val rowH = ((maxWidth - 10.dp) / (1f + a)).coerceAtMost(160.dp)
            Row(Modifier.fillMaxWidth().height(rowH), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // (Square straight away when the supporter option below is on.)
                val iconShape = if (supporter && style.squareIcon) com.mediaviewer.ui.theme.SquareIconShape else com.mediaviewer.ui.theme.AvatarShape
                if (!videoSlots) {
                    Box(
                        Modifier.size(rowH).clip(iconShape).background(fieldColor)
                            .border(1.dp, tint.copy(0.5f), iconShape)
                            .clickable(enabled = !saving) { tap(); pickAvatar.launch(imagesOnly) },
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = newAvatar ?: author.avatarUrl, contentDescription = "Avatar",
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                        )
                        // (Only an empty slot says what it's for.)
                        if (newAvatar == null && author.avatarUrl == null) EditPictureBadge()
                    }
                    Box(
                        Modifier.weight(1f).height(rowH).clip(bannerSlotShape).background(
                            Brush.linearGradient(listOf(tint.copy(0.55f), Color.Black))
                        ).border(1.dp, tint.copy(0.5f), bannerSlotShape)
                            .clickable(enabled = !saving) { tap(); pickBanner.launch(imagesOnly) },
                        contentAlignment = Alignment.Center
                    ) {
                        val bannerModel: Any? = newBanner ?: profile?.bannerUrl
                        if (bannerModel != null) {
                            // The whole banner, as the profile shows it: the
                            // slot is its own shape, so it fills it exactly.
                            AsyncImage(
                                model = bannerModel, contentDescription = "Banner", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                                onSuccess = { st ->
                                    val sz = st.painter.intrinsicSize
                                    if (sz.width > 0f && sz.height > 0f && sz.width.isFinite() && sz.height.isFinite()) bannerShape = sz.width / sz.height
                                }
                            )
                        } else EditPictureBadge()
                    }
                } else {
                    @Composable
                    fun VideoSlot(
                        modifier: Modifier, shape: androidx.compose.ui.graphics.Shape, cornerPercent: Int,
                        picked: com.mediaviewer.platform.PlatformUri?, saved: com.mediaviewer.util.BannerVideo?,
                        onPick: () -> Unit, onRemove: () -> Unit,
                        /** The whole video, fitted (the banner); false fills the slot (the icon). */
                        fit: Boolean = false
                    ) {
                        Box(
                            modifier.clip(shape).background(fieldColor).border(1.dp, tint.copy(0.5f), shape)
                                .clickable(enabled = !saving) { tap(); onPick() },
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                picked != null -> LoopingVideoPreview(picked, Modifier.fillMaxSize(), fill = !fit, cornerPercent = cornerPercent)
                                saved != null -> ProfileBannerVideo(author.did, saved.cid, Modifier.fillMaxSize(), cornerPercent = cornerPercent, fill = !fit)
                            }
                            if (picked == null && saved == null) {
                                ToyIcon(Icons.Default.Videocam, contentDescription = "Pick a video", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(24.dp))
                            } else {
                                // Take the video off.
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.6f))
                                        .clickable(enabled = !saving) { tap(); onRemove() },
                                    contentAlignment = Alignment.Center
                                ) { ToyIcon(Icons.Default.Close, contentDescription = "Remove video", tint = Babyfur.ink, modifier = Modifier.size(14.dp)) }
                            }
                        }
                    }
                    VideoSlot(
                        Modifier.size(rowH), iconShape, if (supporter && style.squareIcon) (if (com.mediaviewer.util.UiToggles.squareCorners) 0 else 24) else 50,
                        newIconVideo, style.iconVideo,
                        onPick = { pickingIcon = true; pickVideo.launch(videosOnly) },
                        onRemove = { newIconVideo = null; style = style.copy(iconVideo = null) }
                    )
                    VideoSlot(
                        Modifier.weight(1f).height(rowH), bannerSlotShape, 0,
                        newBannerVideo, style.bannerVideo,
                        onPick = { pickingIcon = false; pickVideo.launch(videosOnly) },
                        onRemove = { newBannerVideo = null; style = style.copy(bannerVideo = null) },
                        fit = true
                    )
                }
            }
            }
            Spacer(Modifier.height(12.dp))

            // Row 2: display name + handle.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    EditField(value = displayName, onValue = { displayName = it.take(64) }, label = "Display name", tint = tint, enabled = !saving)
                }
                Box(Modifier.weight(1f)) {
                    EditField(
                        value = handle, onValue = { handle = it.trim().removePrefix("@") }, label = "Handle", tint = tint,
                        keyboardType = KeyboardType.Uri, prefix = "@", enabled = !saving
                    )
                }
            }
            if (!handle.equals(author.handle, ignoreCase = true)) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Changing your handle needs a handle your account can use (e.g. another name.bsky.social, or a domain you've verified).",
                    color = Babyfur.ink.copy(0.5f), fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(10.dp))

            // Row 3: bio.
            EditField(
                value = bio, onValue = { bio = it.take(256) }, label = "Bio", tint = tint,
                singleLine = false, minHeight = 96.dp, counter = "${bio.length}/256", enabled = !saving
            )
            // Links, under the bio, in the same container language as the
            // supporter options below: background + border, header inside.
            // Hidden when the profile's links are unknown (null), so saving
            // can't wipe links it never saw.
            val currentLinks = links
            if (currentLinks != null) {
                Spacer(Modifier.height(10.dp))
                val linksShape = RoundedCornerShape(14.dp)
                Column(
                    Modifier.fillMaxWidth().clip(linksShape).background(Color.White.copy(alpha = 0.07f))
                        .border(1.dp, tint.copy(alpha = 0.4f), linksShape)
                ) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("LINKS", color = lerp(tint, Color.White, 0.45f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                            modifier = Modifier.weight(1f))
                        Text("${currentLinks.size}/$MAX_PROFILE_LINKS", color = Babyfur.ink.copy(0.4f), fontSize = 10.sp)
                    }
                    HorizontalDivider(color = Babyfur.ink.copy(alpha = 0.08f))
                    LinksEditorRow(
                        links = currentLinks, tint = tint, liquidGlass = liquidGlass, enabled = !saving,
                        onChange = { links = it },
                        onEdit = { index -> linkFormIndex = index; linkFormOpen = true },
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                        drag = linkDrag
                    )
                }
            }
            // Supporter options. Everyone sees them (in the supporter pink
            // until you are one); tapping one then opens the Support page.
            Spacer(Modifier.height(12.dp))
            val optionsShape = RoundedCornerShape(14.dp)
            fun gate(action: () -> Unit) {
                tap()
                if (supporter) action() else { onDismiss(); com.mediaviewer.util.Supporter.openPage() }
            }
            Column(
                Modifier.fillMaxWidth().clip(optionsShape).background(Color.White.copy(alpha = 0.07f))
                    .border(1.dp, (if (supporter) tint else SupporterPink).copy(alpha = 0.4f), optionsShape)
            ) {
                @Composable
                fun OptionRow(label: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(enabled = !saving, onClick = onClick)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            label, color = Babyfur.ink, fontSize = 14.sp,
                            modifier = Modifier.weight(1f).supporterShine(!supporter)
                        )
                        trailing()
                    }
                }
                OptionRow("Square Profile Icon", { gate { style = style.copy(squareIcon = !style.squareIcon) } }) {
                    Box(Modifier.supporterShine(!supporter, recolor = false)) {
                        Switch(
                            checked = supporter && style.squareIcon,
                            onCheckedChange = { gate { style = style.copy(squareIcon = it) } },
                            enabled = !saving,
                            modifier = Modifier.size(width = 36.dp, height = 22.dp).scale(0.7f),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = if (supporter) lerp(tint, Color.White, 0.25f) else SupporterPink,
                                uncheckedThumbColor = Color.White.copy(alpha = 0.6f), uncheckedTrackColor = Color.White.copy(alpha = 0.1f)
                            )
                        )
                    }
                }
                HorizontalDivider(color = Babyfur.ink.copy(alpha = 0.08f))
                OptionRow("Profile Effect", { gate { effectMenu = true } }) {
                    Box {
                        Text(
                            com.mediaviewer.util.ProfileStyles.effectLabel(style.effect),
                            color = lerp(tint, Color.White, 0.55f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.supporterShine(!supporter)
                        )
                        DropdownMenu(expanded = effectMenu, onDismissRequest = { effectMenu = false }) {
                            com.mediaviewer.util.ProfileStyles.EFFECTS.forEach { (id, label) ->
                                DropdownMenuItem(
                                    text = { Text(label, fontWeight = if (id == style.effect) FontWeight.SemiBold else FontWeight.Normal) },
                                    onClick = { style = style.copy(effect = id); effectMenu = false }
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = Babyfur.ink.copy(alpha = 0.08f))
                val picked = style.colorA != null
                val shown = style.colorA?.let { Color(it) } ?: autoColor
                // One color: tap the row to pick it; the reset at its far
                // right goes back to the profile's own (always there, dimmed
                // and off while it already is).
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(enabled = !saving) { gate { colorPicker = true } }
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Profile Color", color = Babyfur.ink, fontSize = 14.sp,
                        modifier = Modifier.weight(1f).supporterShine(!supporter)
                    )
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(shown)
                            .border(1.5.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                    )
                    // A text button like Settings' (Copy / Show / Regenerate),
                    // right beside the color.
                    Box(
                        Modifier.padding(start = 8.dp).clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = if (picked) 0.12f else 0.05f))
                            .clickable(enabled = picked && !saving) { gate { style = style.copy(colorA = null, colorB = null) } }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Reset", color = if (picked) Color.White else DimGray,
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
                        )
                    }
                }
            }
            if (colorPicker) {
                ColorWheelDialog(
                    initial = style.colorA?.let { Color(it) } ?: autoColor,
                    title = "Profile Color",
                    onDismiss = { colorPicker = false },
                    onPick = { c ->
                        // (Saved in both of the record's color slots, so
                        // versions that still read two show the same one.)
                        style = style.copy(colorA = c.toArgb(), colorB = c.toArgb())
                        colorPicker = false
                    }
                )
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(23.dp))
                        .border(1.dp, tint.copy(0.6f), RoundedCornerShape(23.dp))
                        .clickable(enabled = !saving) { tap(); onDismiss() },
                    contentAlignment = Alignment.Center
                ) { Text("Close", color = Babyfur.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                Box(
                    Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(23.dp))
                        .background(lerp(tint, Color.Black, 0.12f))
                        .clickable(enabled = !saving) {
                            tap(); saving = true; error = null
                            onSave(displayName.trim(), bio, handle, newAvatar, newBanner, links) { err ->
                                val saveStyle = com.mediaviewer.util.ProfileStyles.saver
                                val upload = com.mediaviewer.util.ProfileStyles.bannerUploader
                                fun saveRecord(toSave: com.mediaviewer.util.ProfileStyle) {
                                    if (saveStyle == null || toSave == savedStyle) { saving = false; onDismiss(); return }
                                    // The customizations: one more small record.
                                    saveStyle(toSave) { styleErr ->
                                        saving = false
                                        if (styleErr == null) onDismiss() else error = styleErr
                                    }
                                }
                                if (err != null || !supporter) {
                                    saving = false
                                    if (err == null) onDismiss() else error = err
                                } else if (upload != null && (newIconVideo != null || newBannerVideo != null)) {
                                    // The cropped videos, one after the other, then the record.
                                    fun uploadBanner() {
                                        val banner = newBannerVideo ?: return saveRecord(style)
                                        upload(banner) { blob, upErr ->
                                            if (blob == null) { saving = false; error = upErr ?: "Upload failed" }
                                            else { newBannerVideo = null; style = style.copy(bannerVideo = blob); saveRecord(style) }
                                        }
                                    }
                                    val icon = newIconVideo
                                    if (icon == null) uploadBanner()
                                    else upload(icon) { blob, upErr ->
                                        if (blob == null) { saving = false; error = upErr ?: "Upload failed" }
                                        else { newIconVideo = null; style = style.copy(iconVideo = blob); uploadBanner() }
                                    }
                                } else saveRecord(style)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (saving) CircularProgressIndicator(color = Babyfur.ink, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    else Text("Save", color = Babyfur.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        cropping?.let { (video, forIcon) ->
            VideoCropDialog(
                uri = video, aspect = if (forIcon) 1f else BANNER_VIDEO_ASPECT, round = forIcon,
                maxWidth = if (forIcon) ICON_VIDEO_SIDE else BANNER_VIDEO_WIDTH,
                maxHeight = if (forIcon) ICON_VIDEO_SIDE else (BANNER_VIDEO_WIDTH / BANNER_VIDEO_ASPECT).toInt(),
                tint = tint, liquidGlass = liquidGlass,
                onCropped = { cropped -> if (forIcon) newIconVideo = cropped else newBannerVideo = cropped; cropping = null },
                onDismiss = { cropping = null }
            )
        }
        if (linkFormOpen) {
            val formLinks = links.orEmpty()
            val formIndex = linkFormIndex
            LinkFormPopup(
                editing = formIndex?.let { formLinks.getOrNull(it) },
                existingUrls = formLinks.filterIndexed { i, _ -> i != formIndex }.map { it.url },
                tint = tint,
                liquidGlass = liquidGlass, backdrop = backdrop,
                onDismiss = { linkFormOpen = false },
                onSave = { saved ->
                    links = if (formIndex != null) {
                        formLinks.mapIndexed { i, draft -> if (i == formIndex) saved else draft }
                    } else {
                        formLinks + saved
                    }
                    linkFormOpen = false
                },
                onRemove = if (formIndex != null) {
                    { links = formLinks.filterIndexed { i, _ -> i != formIndex }; linkFormOpen = false }
                } else null
            )
        }
        // The held link pill, floating above the panel while it is dragged
        // (the Hub feed row's ghost, same system as the row above).
        if (linkDrag.active) {
            linkDrag.link?.let { held ->
                Box(Modifier.fillMaxSize().zIndex(30f), contentAlignment = Alignment.TopStart) {
                    LinkDragGhost(linkDrag, held, tint, liquidGlass)
                }
            }
        }
    }
}

@Composable
private fun EditPictureBadge() {
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
        contentAlignment = Alignment.Center
    ) { ToyIcon(Icons.Default.AddPhotoAlternate, contentDescription = "Change picture", tint = Babyfur.ink, modifier = Modifier.size(17.dp)) }
}

@Composable
fun EditField(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    tint: Color,
    singleLine: Boolean = true,
    minHeight: androidx.compose.ui.unit.Dp = 0.dp,
    counter: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    prefix: String? = null,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, tint.copy(alpha = 0.3f), shape).padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label.uppercase(), color = tint.let { lerp(it, Color.White, 0.45f) }, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
            if (counter != null) Text(counter, color = Babyfur.ink.copy(0.4f), fontSize = 10.sp)
        }
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Top) {
            // Same text style as the field itself, so the prefix ("@") sits
            // on the handle's own baseline instead of dropping below it.
            if (prefix != null) Text(prefix, style = TextStyle(color = Babyfur.ink.copy(0.5f), fontSize = 14.sp, lineHeight = 19.sp))
            val themeFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily
            val fieldStyle = TextStyle(color = Babyfur.ink, fontSize = 14.sp, lineHeight = 19.sp).let { if (it.fontFamily == null) it.copy(fontFamily = themeFamily) else it }
            BasicTextField(
                value = value, onValueChange = onValue, singleLine = singleLine, enabled = enabled,
                textStyle = fieldStyle,
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(
                    keyboardType = keyboardType,
                    capitalization = if (keyboardType == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
                    imeAction = if (singleLine) ImeAction.Done else ImeAction.Default
                ),
                modifier = Modifier.weight(1f).heightIn(min = minHeight)
            )
        }
    }
}
