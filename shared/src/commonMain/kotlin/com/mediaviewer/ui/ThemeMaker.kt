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
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.ThemeInk
import com.mediaviewer.ui.theme.background
import com.mediaviewer.ui.theme.shadeOf
import com.mediaviewer.ui.theme.themeShade
import com.mediaviewer.util.AppTheme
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
    "grid" to ("Grid" to Icons.Default.GridView), "refresh" to ("Refresh" to Icons.Default.Refresh)
)

/**
 * Making a theme, all of it on one page that never scrolls. The app wears it
 * while it's being made, so the page is its own preview: behind everything is
 * the background, tapped to pick another; under it the name, how strong and
 * how light the profile color is on buttons and on pages, and every icon,
 * each tapped to pick a picture for it. (See ThemeStore.draft.)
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
    fun Name() = Row(Modifier.fillMaxWidth().height(48.dp).background(Color.Black).border(1.dp, fill), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
            BasicTextField(
                value = name, onValueChange = { name = it.take(30) }, singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth()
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
        ShadeRow("Pages", theme.page, v3SpaceColor(tint), tint) { change(theme.copy(page = it)) }
    }

    // (As big as they can be with all of them on the page.)
    @Composable
    fun Icons(across: Int, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        // (Their name and how many are picked take four of the places, which fills the last line.)
        (List(4) { null } + ThemeStore.SLOTS).chunked(across).forEachIndexed { i, row ->
            val line = row.filterNotNull()
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                if (i == 0) Row(
                    Modifier.weight(4f).fillMaxHeight().background(Color.Black).border(1.dp, fill).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Icons", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    PlainText("${theme.icons.size}/${ThemeStore.SLOTS.size}", color = Color.White, fontSize = 13.sp, maxLines = 1)
                }
                line.forEach { s ->
                    val (label, icon) = SLOT_ICONS.getValue(s.id)
                    val own = s.id in theme.icons
                    Cell(tint, own, Modifier.weight(1f).fillMaxHeight(), onClick = { slot = s.id; pickIcon.launch("image/*") }) {
                        Icon(icon, contentDescription = tr(label), tint = Color.White, modifier = Modifier.size(24.dp))
                        if (own) Box(
                            Modifier.align(Alignment.TopEnd).size(18.dp).background(Color.Black, RoundedCornerShape(12.dp))
                                .clickable { tap(); scope.launch { ThemeStore.setIcon(s.id, null) } },
                            contentAlignment = Alignment.Center
                        ) { androidx.compose.material3.Icon(Icons.Default.Close, contentDescription = tr("Remove"), tint = Color.White, modifier = Modifier.size(12.dp)) }
                    }
                }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(top = rememberTopCutoutClearance()).imePadding()) {
        if (rememberLandscape()) Row(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.weight(1f).fillMaxHeight()) { Background(Modifier.weight(1f).fillMaxWidth()); Name(); if (!typing) Colors() }
            if (!typing) Icons(8, Modifier.weight(1f).fillMaxHeight().padding(start = 1.dp))
        } else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val lines = ceil((ThemeStore.SLOTS.size + 4) / 8f)
            // (The background keeps some of the page to itself, however short it is.)
            val rows = if (theme.background.isNotBlank()) 3 else 2
            val icons = minOf(maxWidth / 8 * lines, maxHeight - 48.dp - (BAR_ROW + 1.dp) * rows - 100.dp)
            Column(Modifier.fillMaxSize()) {
                Background(Modifier.weight(1f).fillMaxWidth())
                Name()
                if (!typing) { Colors(); Icons(8, Modifier.fillMaxWidth().height(icons).padding(top = 1.dp)) }
            }
        }
        if (typing) return@Column
        val ready = name.isNotBlank() && !saving
        val phoneBar = with(density) { WindowInsets.platformNavBarSpace.getBottom(this).toDp() }
        Box(
            Modifier.fillMaxWidth().padding(top = 1.dp).height(Dock.HEIGHT + phoneBar).background(if (ready) fill else Color.Black)
                .drawBehind { drawRect(fill, size = Size(size.width, 1.dp.toPx())) }
                .clickable(enabled = ready) {
                    tap()
                    saving = true
                    scope.launch {
                        if (ThemeStore.keep(name.trim())) onClose()
                        else { saving = false; Toast.makeText(null, tr("Couldn't save"), Toast.LENGTH_LONG).show() }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Text(if (theme.id.isBlank()) "Create" else "Save", color = Color.White.copy(alpha = if (ready) 1f else 0.4f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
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
        modifier.background(if (on) color else Color.Black).then(if (on) Modifier else Modifier.border(1.dp, color)).clickable { tap(); onClick() },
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
    Row(Modifier.fillMaxWidth().height(BAR_ROW).background(Color.Black).border(1.dp, v3Fill(tint)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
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

/** A theme in Settings: its page, with a button and a few of its icons on it. */
@Composable
internal fun ThemeCard(theme: AppTheme, shown: Color) {
    val tint = ownSelfTint(shown)
    val fill = theme.fill?.let { themeShade(tint, it) } ?: v3PlainFill(tint)
    val page = theme.page?.let { themeShade(tint, it) } ?: Color(fill.red * 0.3f, fill.green * 0.3f, fill.blue * 0.3f)
    val icons by produceState<ThemeStore.Icons?>(null, theme.id, theme.sheet) { value = ThemeStore.iconsOf(theme) }
    Column(
        Modifier.fillMaxWidth().aspectRatio(1.25f).clip(RoundedCornerShape(12.dp)).background(page).border(1.dp, fill, RoundedCornerShape(12.dp)),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("like", "save", "edit").forEach { CardIcon(icons, it, page) }
        }
        Row(Modifier.fillMaxWidth().height(26.dp).background(fill), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("home", "chat", "mail").forEach { CardIcon(icons, it, fill, small = true) }
        }
    }
}

@Composable
private fun CardIcon(icons: ThemeStore.Icons?, slot: String, under: Color, small: Boolean = false) {
    val at: IntOffset? = icons?.find(slot)
    val side = if (small) 14.dp else 18.dp
    if (icons == null || at == null) {
        androidx.compose.material3.Icon(SLOT_ICONS.getValue(slot).second, contentDescription = null, tint = ThemeInk.on(under, Color.White), modifier = Modifier.size(side))
        return
    }
    Box(Modifier.size(side).drawBehind {
        val big = (size.width * 1.35f).roundToInt()
        drawImage(
            icons.sheet, srcOffset = at, srcSize = IntSize(ThemeStore.CELL, ThemeStore.CELL),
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
