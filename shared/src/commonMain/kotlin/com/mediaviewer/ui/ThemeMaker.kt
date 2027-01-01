package com.mediaviewer.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.ui.compat.ActivityResultContracts
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.compat.Toast
import com.mediaviewer.ui.compat.platformNavBarSpace
import com.mediaviewer.ui.compat.rememberLauncherForActivityResult
import com.mediaviewer.ui.theme.Icon
import androidx.compose.material3.Icon as PlainIcon
import androidx.compose.ui.graphics.luminance
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.ThemeInk
import com.mediaviewer.ui.theme.background
import com.mediaviewer.ui.theme.shadeOf
import com.mediaviewer.ui.theme.themeShade
import com.mediaviewer.util.AppTheme
import com.mediaviewer.util.Features
import com.mediaviewer.util.ThemeDraft
import com.mediaviewer.util.ThemeShade
import com.mediaviewer.util.ThemeStore
import com.mediaviewer.util.rememberHapticTap
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The plain icon each of a theme's takes the place of, to be tapped for one. */
private val SLOT_ICONS: Map<String, Pair<String, ImageVector>> = mapOf(
    "home" to ("Home" to Icons.Default.Home), "chat" to ("DMs" to Icons.Default.Chat), "add" to ("Create" to Icons.Default.Add),
    "mail" to ("Inbox" to Icons.Default.Email), "person" to ("Profile" to Icons.Default.Person), "like" to ("Like" to Icons.Default.Favorite),
    "repeat" to ("Repost" to Icons.Default.Repeat), "save" to ("Save" to Icons.Default.Bookmark), "send" to ("Share" to Icons.AutoMirrored.Filled.Send),
    "reply" to ("Reply" to Icons.AutoMirrored.Filled.Reply), "more" to ("More" to Icons.Default.MoreVert), "menu" to ("Menu" to Icons.Default.Menu),
    "delete" to ("Delete" to Icons.Default.Delete), "download" to ("Download" to Icons.Default.Download), "block" to ("Block" to Icons.Default.Block),
    "edit" to ("Edit" to Icons.Default.Edit), "search" to ("Search" to Icons.Default.Search), "close" to ("Close" to Icons.Default.Close),
    "check" to ("Done" to Icons.Default.Check), "back" to ("Back" to Icons.AutoMirrored.Filled.ArrowBack), "settings" to ("Settings" to Icons.Default.Settings),
    "star" to ("Star" to Icons.Default.Star), "image" to ("Images" to Icons.Default.Image), "video" to ("Videos" to Icons.Default.Videocam),
    "play" to ("Play" to Icons.Default.PlayArrow), "pause" to ("Pause" to Icons.Default.Pause), "music" to ("Music" to Icons.Default.MusicNote),
    "bell" to ("Notifications" to Icons.Default.Notifications), "pin" to ("Pin" to Icons.Default.PushPin), "tag" to ("Tags" to Icons.Default.LocalOffer),
    "link" to ("Link" to Icons.Default.Link), "lock" to ("Private" to Icons.Default.Lock), "hide" to ("Hide" to Icons.Default.VisibilityOff),
    "show" to ("Show" to Icons.Default.Visibility), "time" to ("History" to Icons.Default.Schedule), "book" to ("Blogs" to Icons.AutoMirrored.Filled.MenuBook),
    "list" to ("Lists" to Icons.AutoMirrored.Filled.List), "folder" to ("Folders" to Icons.Default.Folder), "palette" to ("Appearance" to Icons.Default.Palette),
    "world" to ("Language" to Icons.Default.Public), "pets" to ("Pets" to Icons.Default.Pets), "cloud" to ("Data" to Icons.Default.Cloud),
    "grid" to ("Grid" to Icons.Default.GridView), "timeline" to ("Timeline" to Icons.Default.ViewAgenda), "refresh" to ("Refresh" to Icons.Default.Refresh),
    "addto" to ("Add To" to Icons.AutoMirrored.Filled.PlaylistAdd), "archive" to ("Archive" to Icons.Default.Inventory2), "note" to ("Notes" to Icons.Default.StickyNote2),
    "quote" to ("Quote" to Icons.Default.FormatQuote), "up" to ("Up" to Icons.Default.ArrowUpward), "down" to ("Down" to Icons.Default.ArrowDownward),
    "next" to ("Next" to Icons.AutoMirrored.Filled.ArrowForward), "right" to ("Right" to Icons.Default.ChevronRight), "left" to ("Left" to Icons.Default.ChevronLeft),
    "drop" to ("Expand" to Icons.Default.KeyboardArrowDown), "follow" to ("Follow" to Icons.Default.PersonAdd), "following" to ("Following" to Icons.Default.HowToReg), "mutual" to ("Mutual" to MutualFollowIcon),
    "group" to ("Group" to Icons.Default.Group), "person_search" to ("People" to Icons.Default.PersonSearch), "open" to ("Open" to Icons.AutoMirrored.Filled.OpenInNew),
    "sound" to ("Volume" to Icons.AutoMirrored.Filled.VolumeUp), "mute" to ("Mute" to Icons.AutoMirrored.Filled.VolumeOff), "sort" to ("Sort" to Icons.Default.SwapVert),
    "storage" to ("Storage" to Icons.Default.Storage), "halfstar" to ("Half a star" to Icons.Default.StarHalf), "qr" to ("QR Code" to Icons.Default.QrCode2),
    "info" to ("About" to Icons.Default.Info), "gif" to ("GIF" to Icons.Default.Gif), "align_left" to ("Left" to Icons.AutoMirrored.Filled.FormatAlignLeft),
    "align_center" to ("Center" to Icons.Default.FormatAlignCenter), "align_right" to ("Right" to Icons.AutoMirrored.Filled.FormatAlignRight),
    "flag" to ("Report" to Icons.Default.Flag), "calendar" to ("Calendar" to Icons.Default.CalendarMonth), "at" to ("Mention" to Icons.Default.AlternateEmail),
    "text" to ("Font" to Icons.Default.TextFields), "phone" to ("Phone" to Icons.Default.Smartphone), "shield" to ("Labels" to Icons.Default.Shield),
    "back10" to ("Back 10 seconds" to Icons.Default.Replay10), "forward10" to ("Forward 10 seconds" to Icons.Default.Forward10),
    "drag" to ("Move" to Icons.Default.DragIndicator), "copy" to ("Copy" to Icons.Default.ContentCopy), "paste" to ("Paste" to Icons.Default.ContentPaste),
    "buzz" to ("Haptics" to Icons.Default.Vibration), "translate" to ("Translate" to Icons.Default.Translate), "timer" to ("Timer" to Icons.Default.Timer),
    "thumbup" to ("Show more like this" to Icons.Default.ThumbUp), "thumbdown" to ("Show less like this" to Icons.Default.ThumbDown),
    "film" to ("Movies" to Icons.Default.Theaters), "cut" to ("Cut" to Icons.Default.ContentCut), "game" to ("Games" to Icons.Default.SportsEsports), "speed" to ("Speed" to Icons.Default.Speed),
    "nochat" to ("Hide Text Only Posts" to Icons.Default.SpeakerNotesOff), "review" to ("Reviews" to Icons.Default.RateReview),
    "media" to ("Media" to Icons.Default.PermMedia), "money" to ("Support" to Icons.Default.AttachMoney), "mic" to ("Microphone" to Icons.Default.Mic),
    "fire" to ("Streak" to Icons.Default.LocalFireDepartment), "cup" to ("Coffee" to Icons.Default.LocalCafe), "key" to ("Password" to Icons.Default.Key),
    "headphones" to ("Sound Source" to Icons.Default.Headphones), "wave" to ("Audio Visualizer" to Icons.Default.GraphicEq), "chart" to ("Stats" to Icons.Default.BarChart),
    "emoji" to ("Emoji" to Icons.Default.EmojiEmotions), "react" to ("React" to Icons.Default.AddReaction), "code" to ("Dev Tools" to Icons.Default.Code),
    "cake" to ("Birthday" to Icons.Default.Cake), "bug" to ("Bugs & Ideas" to Icons.Default.BugReport), "bolt" to ("Lightning" to Icons.Default.Bolt),
    "disc" to ("Album" to Icons.Default.Album), "calc" to ("Calculator" to Icons.Default.Calculate), "erase" to ("Backspace" to Icons.AutoMirrored.Filled.Backspace),
    "minus" to ("Remove" to Icons.Default.Remove), "verified" to ("Verified" to Icons.Default.Verified), "still" to ("Reduced Animations" to Icons.Default.MotionPhotosOff),
    "square" to ("Square" to Icons.Default.CropSquare), "update" to ("Update" to Icons.Default.SystemUpdate), "quill" to ("Quote Repost" to QuillIcon),
    "textshot" to ("Textshot" to TextshotIcon),
    "vrmcam" to ("VRM Cam" to VrmCamIcon), "editor" to ("Editor" to FilmRollIcon)
)

/**
 * Making a theme, all of it on one page that never scrolls. The app wears it
 * while it's being made, so the page is its own preview: behind everything is
 * the background, tapped to pick another; under it the name, how strong and
 * how light the profile color is on buttons, bars and pages, the font, and
 * every icon, each tapped to pick a picture for it. (See ThemeStore.draft.)
 */
@Composable
internal fun ThemeMaker(id: String, shown: Color, backdrop: GlassBackdrop?, onClose: () -> Unit) {
    val tint = ownSelfTint(shown)
    // (While it fades away it's as it was.)
    val last = remember { arrayOfNulls<ThemeDraft>(1) }
    ThemeStore.draft?.let { last[0] = it }
    val draft = last[0] ?: return
    val theme = draft.theme
    val tap = rememberHapticTap()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val fill = v3Fill(tint)
    var name by remember { mutableStateOf(theme.name) }
    val before = remember { theme }
    var saving by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val failed = tr("Couldn't read that file")

    fun change(to: AppTheme) { ThemeStore.draft = ThemeStore.draft?.copy(theme = to) }
    fun leave() { ThemeStore.draft = null; onClose() }
    fun back() { if (theme != before || name != before.name) asking = true else leave() }
    BackHandler { if (asking) asking = false else back() }

    var slot by remember { mutableStateOf("") }
    val pickIcon = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { if (!ThemeStore.setIcon(slot, uri)) Toast.makeText(null, failed, Toast.LENGTH_LONG).show() }
    }
    val pickBackground = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { if (!ThemeStore.setBackground(uri)) Toast.makeText(null, failed, Toast.LENGTH_LONG).show() }
    }

    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { if (!ThemeStore.setFont(uri)) Toast.makeText(null, failed, Toast.LENGTH_LONG).show() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).blockClicksBehind()) { SpaceSky(tint, Modifier.fillMaxSize()) }
    val density = LocalDensity.current
    val typing = WindowInsets.ime.getBottom(density) > WindowInsets.platformNavBarSpace.getBottom(density)

    @Composable
    fun Background(modifier: Modifier) = Box(modifier.clickable { tap(); pickBackground.launch("*/*") }, contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(1.dp), modifier = Modifier.height(44.dp)) {
            Cell(tint, true, Modifier.fillMaxHeight(), onClick = { pickBackground.launch("*/*") }) {
                Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Image, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Text("Background", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            if (theme.background.isNotBlank()) {
                Cell(tint, theme.tiled, Modifier.fillMaxHeight(), onClick = { change(theme.copy(tiled = !theme.tiled)) }) {
                    Text("Pattern", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp))
                }
                Cell(tint, true, Modifier.fillMaxHeight().width(44.dp), onClick = { scope.launch { ThemeStore.setBackground(null) } }) {
                    Icon(Icons.Default.Close, contentDescription = tr("Remove"), tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    @Composable
    fun Name() = Row(Modifier.fillMaxWidth().height(48.dp).background(v3Bar(tint)).border(1.dp, fill), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
            val (ink, inked) = com.mediaviewer.ui.theme.fieldInk(Color.White)
            BasicTextField(
                value = name, onValueChange = { name = it.take(30) }, singleLine = true,
                textStyle = TextStyle(color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily),
                cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().then(inked)
            )
            if (name.isEmpty()) Text("Name", color = Color.White.copy(alpha = 0.5f), fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        if (theme.id.isNotBlank()) {
            Box(Modifier.fillMaxHeight().width(1.dp).background(fill))
            val key = remember { Any() }
            Box(
                Modifier.fillMaxHeight().reallyTarget(key).clickable { tap(); ReallyPrompt.tap(key) { ThemeStore.delete(theme.id); onClose() } }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                if (ReallyPrompt.isArmed(key)) Text("Really?", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                else Icon(Icons.Default.Delete, contentDescription = tr("Delete"), tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
    }

    @Composable
    fun Colors() = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        if (theme.background.isNotBlank()) {
            val page = v3SpaceColor(tint)
            BarRow("Background", tint, null) {
                ShadeBar("Strength", theme.strength, { androidx.compose.ui.graphics.lerp(page, Color.White, it) }, Modifier.weight(1f)) { change(theme.copy(strength = it)) }
            }
        }
        ShadeRow("Buttons", theme.fill, fill, tint) { change(theme.copy(fill = it)) }
        ShadeRow("Bars", theme.bar, v3Bar(tint), tint) { change(theme.copy(bar = it)) }
        ShadeRow("Pages", theme.page, v3SpaceColor(tint), tint) { change(theme.copy(page = it)) }
        // (Written in itself, like the whole page is.)
        BarRow("Font", tint, if (theme.font.isNotBlank()) ({ scope.launch { ThemeStore.setFont(null) } }) else null) {
            Box(Modifier.weight(1f).height(30.dp).background(if (theme.font.isNotBlank()) fill else Color.Transparent).border(1.dp, fill).clickable { tap(); pickFont.launch("*/*") }, contentAlignment = Alignment.Center) {
                if (theme.font.isNotBlank()) PlainText(theme.fontName, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp))
                else Icon(Icons.Default.Add, contentDescription = tr("Import"), tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }

    // (As big as they can be with all of them on the page.)
    @Composable
    fun Icons(across: Int, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        // (Their name and how many are picked take five of the places, which fills the last line.)
        val slots = ThemeStore.SLOTS.filter { Features.themeSlotShown(it.id) }
        (List(5) { null } + slots).chunked(across).forEachIndexed { i, row ->
            val line = row.filterNotNull()
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                if (i == 0) Row(
                    Modifier.weight(5f).fillMaxHeight().background(v3Bar(tint)).border(1.dp, fill).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Icons", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    PlainText("${theme.icons.count { Features.themeSlotShown(it) }}/${slots.size}", color = Color.White, fontSize = 13.sp, maxLines = 1)
                }
                line.forEach { s ->
                    val (label, icon) = SLOT_ICONS.getValue(s.id)
                    val own = s.id in theme.icons
                    Cell(tint, own, Modifier.weight(1f).fillMaxHeight(), onClick = { slot = s.id; pickIcon.launch("image/*") }) {
                        Icon(icon, contentDescription = tr(label), tint = Color.White, modifier = Modifier.size(20.dp))
                        if (own) Box(
                            Modifier.align(Alignment.TopEnd).size(14.dp).background(Color.Black, RoundedCornerShape(12.dp))
                                .clickable {
                                    tap()
                                    LocalOverlays.confirm = ConfirmRequest("Remove this icon?", "", "Remove", tint) { scope.launch { ThemeStore.setIcon(s.id, null) } }
                                },
                            contentAlignment = Alignment.Center
                        ) { com.mediaviewer.ui.theme.Icon(Icons.Default.Close, contentDescription = tr("Remove"), tint = Color.White, modifier = Modifier.size(10.dp)) }
                    }
                }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(top = rememberTopCutoutClearance()).imePadding()) {
        if (rememberLandscape()) Row(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.weight(1f).fillMaxHeight()) { Background(Modifier.weight(1f).fillMaxWidth()); Name(); if (!typing) Colors() }
            if (!typing) Icons(12, Modifier.weight(1f).fillMaxHeight().padding(start = 1.dp))
        } else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val lines = ceil((ThemeStore.SLOTS.count { Features.themeSlotShown(it.id) } + 5) / 12f)
            // (The background keeps some of the page to itself, however short it is.)
            val rows = if (theme.background.isNotBlank()) 5 else 4
            val icons = minOf(maxWidth / 12 * lines, maxHeight - 48.dp - (BAR_ROW + 1.dp) * rows - 100.dp)
            Column(Modifier.fillMaxSize()) {
                Background(Modifier.weight(1f).fillMaxWidth())
                Name()
                if (!typing) { Colors(); Icons(12, Modifier.fillMaxWidth().height(icons).padding(top = 1.dp)) }
            }
        }
        if (typing) return@Column
        val ready = name.isNotBlank() && !saving
        val phoneBar = with(density) { WindowInsets.platformNavBarSpace.getBottom(this).toDp() }
        // (Whether it was published is kept with the saved one, which changes meanwhile.)
        val uri = ThemeStore.made.firstOrNull { it.id == theme.id }?.uri.orEmpty()
        val published = com.mediaviewer.util.ThemeCloud.mine(uri)
        fun save(then: (String) -> Unit) {
            saving = true
            scope.launch {
                if (ThemeStore.keep(name.trim())) { then(ThemeStore.selectedId); onClose() }
                else { saving = false; Toast.makeText(null, tr("Couldn't save"), Toast.LENGTH_LONG).show() }
            }
        }
        val really = remember { Any() }
        Row(Modifier.fillMaxWidth().padding(top = 1.dp).height(Dock.HEIGHT + phoneBar), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            @Composable
            fun Choice(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
                modifier.weight(1f).fillMaxHeight().background(if (on) fill else v3Bar(tint)).drawBehind { drawRect(fill, size = Size(size.width, 1.dp.toPx())) }
                    .clickable(enabled = on) { tap(); onClick() },
                contentAlignment = Alignment.Center
            ) { Text(label, color = Color.White.copy(alpha = if (on) 1f else 0.4f), fontSize = if (published) 15.sp else 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (published) Choice(if (ReallyPrompt.isArmed(really)) "Really?" else "Unpublish", !saving, Modifier.reallyTarget(really)) {
                ReallyPrompt.tap(really) { scope.launch { saving = true; com.mediaviewer.util.ThemeCloud.unpublish(uri); saving = false } }
            }
            if (published) Choice("Create Copy", !saving) { ThemeStore.copyDraft() }
            else if (com.mediaviewer.util.ThemeCloud.canPublish) Choice("Publish", ready) {
                LocalOverlays.confirm = ConfirmRequest(
                    "Publish this theme?", "Anyone can install it and download its pictures and font.", "Publish", tint, destructive = false
                ) { save { com.mediaviewer.util.ThemeCloud.publish(it) } }
            }
            // (What's in Browse is what you have: saving it changes it there too.)
            Choice(if (theme.id.isBlank()) "Create" else "Save", ready) { save { if (published) com.mediaviewer.util.ThemeCloud.publish(it) } }
        }
    }
    Box(Modifier.padding(top = rememberTopCutoutClearance(), start = 12.dp)) {
        ProfileBackBubble(liquidGlass = true, tint = tint, backdrop = null, onClick = ::back)
    }
    if (asking) ConfirmPopup(
        title = "Discard changes?", message = "", confirmLabel = "Discard", liquidGlass = true, tint = tint, backdrop = backdrop,
        onConfirm = ::leave, onDismiss = { asking = false }
    )
}

/** Filled when it's [on], black with an outline when not. */
@Composable
private fun Cell(tint: Color, on: Boolean, modifier: Modifier, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val tap = rememberHapticTap()
    val color = v3Fill(tint)
    Box(
        modifier.background(if (on) color else v3Bar(tint)).then(if (on) Modifier else Modifier.border(1.dp, color)).clickable { tap(); onClick() },
        contentAlignment = Alignment.Center, content = content
    )
}

/** One of the profile color's shades: how strong it is and how light, each a
 *  bar of what it would be. Untouched, it's [now], Stellar's own. */
@Composable
private fun ShadeRow(name: String, shade: ThemeShade?, now: Color, tint: Color, onChange: (ThemeShade?) -> Unit) {
    val at = shade ?: shadeOf(now)
    BarRow(name, tint, if (shade != null) ({ onChange(null) }) else null) {
        ShadeBar("Vividness", at.vivid, { themeShade(tint, at.copy(vivid = it)) }, Modifier.weight(1f)) { onChange(at.copy(vivid = it)) }
        Spacer(Modifier.width(10.dp))
        ShadeBar("Brightness", at.light, { themeShade(tint, at.copy(light = it)) }, Modifier.weight(1f)) { onChange(at.copy(light = it)) }
    }
}

/** A name, its bars, and Reset once there's something to reset. */
@Composable
private fun BarRow(name: String, tint: Color, onReset: (() -> Unit)?, bars: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val tap = rememberHapticTap()
    Row(Modifier.fillMaxWidth().height(BAR_ROW).background(v3Bar(tint)).border(1.dp, v3Fill(tint)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.width(100.dp))
        bars()
        Box(Modifier.fillMaxHeight().width(44.dp).clickable(enabled = onReset != null) { tap(); onReset?.invoke() }, contentAlignment = Alignment.Center) {
            if (onReset != null) Icon(Icons.Default.Replay, contentDescription = tr("Reset"), tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

private val BAR_ROW = 44.dp

@Composable
private fun ShadeBar(label: String, value: Float, color: (Float) -> Color, modifier: Modifier, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val said = tr(label)
    val stops = List(9) { color(it / 8f) }
    Box(
        modifier.fillMaxHeight().semantics { contentDescription = said }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun to(x: Float) = change((x / size.width).coerceIn(0f, 1f))
                    to(down.position.x)
                    down.consume()
                    horizontalDrag(down.id) { it.consume(); to(it.position.x) }
                }
            }
            .drawBehind {
                val tall = 22.dp.toPx(); val top = (size.height - tall) / 2
                drawRect(Brush.horizontalGradient(stops), Offset(0f, top), Size(size.width, tall))
                val w = 4.dp.toPx(); val x = (value * size.width).coerceIn(w / 2, size.width - w / 2)
                drawRect(Color.Black, Offset(x - w, top - 3.dp.toPx()), Size(w * 2, tall + 6.dp.toPx()))
                drawRect(Color.White, Offset(x - w / 2, top - 3.dp.toPx()), Size(w, tall + 6.dp.toPx()))
            }
    )
}

/** A theme in Settings. */
@Composable
internal fun ThemeCard(theme: AppTheme, shown: Color) {
    val icons by produceState<ThemeStore.Icons?>(null, theme.id, theme.sheet) { value = ThemeStore.iconsOf(theme) }
    val shape = RoundedCornerShape(12.dp)
    val tint = ownSelfTint(shown)
    ThemeLook(theme, shown, icons, Modifier.fillMaxWidth().aspectRatio(1.25f).clip(shape).border(1.dp, theme.fill?.let { themeShade(tint, it) } ?: v3PlainFill(tint), shape))
}

/** What a theme looks like: its page, with a few of its [icons] on it and on its bar. */
@Composable
private fun ThemeLook(theme: AppTheme, shown: Color, icons: ThemeStore.Icons?, modifier: Modifier) {
    val (_, page, bar) = shadesOf(theme, ownSelfTint(shown))
    Column(modifier.background(page), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("like", "save", "edit").forEach { CardIcon(icons, it, page, 18.dp) }
        }
        Row(Modifier.fillMaxWidth().height(26.dp).background(bar), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("home", "chat", "mail").forEach { CardIcon(icons, it, bar, 14.dp) }
        }
    }
}

/** What a published one looks like: its [background] with every icon it has
 *  over it ([ThemeStore.previewOf]'s one picture of them), and the dock. */
@Composable
internal fun ThemePicture(theme: AppTheme, shown: Color, icons: ThemeStore.Icons?, background: androidx.compose.ui.graphics.ImageBitmap?, modifier: Modifier) {
    val (fill, page, bar) = shadesOf(theme, ownSelfTint(shown))
    BoxWithConstraints(modifier.clipToBounds().background(page).drawBehind { if (background != null) with(ThemeBackground) { draw(background, false, theme.strength, size) } }) {
        val dock = minOf(maxWidth * 0.17f, maxHeight * 0.17f)
        if (icons != null) Box(
            Modifier.fillMaxSize().padding(bottom = dock).padding(maxWidth * 0.03f).drawBehind {
                // As big as fits, but a theme with only a few has them no bigger than six across.
                val sheet = icons.sheet
                val s = minOf(size.width / maxOf(sheet.width, icons.cell * 6), size.height / sheet.height)
                val w = sheet.width * s; val h = sheet.height * s
                drawImage(
                    sheet, dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), ((size.height - h) / 2).roundToInt()),
                    dstSize = IntSize(w.roundToInt(), h.roundToInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium
                )
            }
        )
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(dock).background(bar), verticalAlignment = Alignment.CenterVertically) {
            ThemeStore.DOCK.forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { CardIcon(icons, it, bar, dock * 0.52f) } }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = dock).fillMaxWidth().height(1.dp).background(fill))
    }
}

/** What [theme] makes of [tint]: what's filled with it, its pages, and its bars. */
private fun shadesOf(theme: AppTheme, tint: Color): Triple<Color, Color, Color> {
    val fill = theme.fill?.let { themeShade(tint, it) } ?: v3PlainFill(tint)
    return Triple(fill, theme.page?.let { themeShade(tint, it) } ?: Color(fill.red * 0.3f, fill.green * 0.3f, fill.blue * 0.3f), theme.bar?.let { themeShade(tint, it) } ?: Color.Black)
}

@Composable
private fun CardIcon(icons: ThemeStore.Icons?, slot: String, under: Color, side: androidx.compose.ui.unit.Dp) {
    val at: IntOffset? = icons?.find(slot)
    if (icons == null || at == null) {
        PlainIcon(SLOT_ICONS.getValue(slot).second, contentDescription = null, tint = if (under.luminance() > 0.4f) Color.Black else Color.White, modifier = Modifier.size(side))
        return
    }
    Box(Modifier.size(side).drawBehind {
        val big = (size.width * 1.35f).roundToInt()
        drawImage(
            icons.sheet, srcOffset = at, srcSize = IntSize(icons.cell, icons.cell),
            dstOffset = IntOffset(((size.width - big) / 2).roundToInt(), ((size.height - big) / 2).roundToInt()), dstSize = IntSize(big, big)
        )
    })
}

/** (One of your own has the name you gave it, never translated.) */
@Composable
internal fun ThemeName(theme: AppTheme?, ink: Color) {
    if (theme == null) return
    if (theme.builtIn) ChoiceName(theme.name, ink)
    else PlainText(theme.name, color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
