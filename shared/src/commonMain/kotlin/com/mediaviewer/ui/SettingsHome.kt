package com.mediaviewer.ui

import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.AvatarShape
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.util.UiToggles
import com.mediaviewer.util.rememberHapticTap

/** v3: the pages Settings is made of. (v2 has it all under one another, in
 *  sections that fold.) */
internal enum class SettingsGroup(val title: String, val icon: ImageVector) {
    APPEARANCE("Appearance", Icons.Default.Palette),
    ANIMATIONS("Animations", Icons.Default.AutoAwesome),
    POSTS("Posts", Icons.Default.Photo),
    NOTIFICATIONS("Notifications", Icons.Default.Notifications),
    ACCOUNTS("Accounts", Icons.Default.Group),
    MUSIC("Music", Icons.Default.MusicNote),
    TAGGING("Tagging", Icons.AutoMirrored.Filled.Label),
    DOWNLOADS("Downloads", Icons.Default.Download),
    DATA("Data", Icons.Default.Cloud),
    GENERAL("General", Icons.Default.Tune),
    ABOUT("About", Icons.Default.Info),
    SUPPORT("Support Recho", Icons.Default.Favorite),
    DEV("Dev Tools", Icons.Default.Code)
}

/** Which of them is open (null: the one they're all on). */
internal object SettingsPages {
    var open by mutableStateOf<SettingsGroup?>(null)
    /** Settings is on screen, which has no dock. */
    var showing by mutableStateOf(false)
    /** Accounts was opened to add one: its field is open, ready to type in. */
    var addAccount by mutableStateOf(false)

    /** How far down that one is, to come back to. */
    var scroll = ScrollState(0)
        private set

    fun go(group: SettingsGroup?) = PageSlide.go(forward = group != null) { open = group }

    fun leave() { showing = false; open = null; addAccount = false; scroll = ScrollState(0) }
}

/** The page that's being drawn; null in v2, which draws all of them. */
internal val LocalSettingsGroup = compositionLocalOf<SettingsGroup?> { null }

/** A setting that's on [group]'s page. */
@Composable
internal fun On(group: SettingsGroup, content: @Composable () -> Unit) {
    val page = LocalSettingsGroup.current
    if (page == null || page == group) content()
}

/** Back, and the page's name level with it. */
@Composable
internal fun SettingsHeader(title: String, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ProfileBackBubble(liquidGlass, tint, backdrop, onClick = onBack)
        Text(
            title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            // (Held for 10 seconds, it brings up the Dev Tools, as v2's tab does.)
            modifier = Modifier.weight(1f).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val released = withTimeoutOrNull(10_000L) {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                        }
                        true
                    }
                    if (released == null && !UiToggles.v4Ui) UiToggles.updateDevToolsUnlocked(!UiToggles.devToolsUnlocked)
                }
            }
        )
    }
}

/** What Settings opens on: your account, and a button for each page. */
@Composable
internal fun SettingsHome(name: String, handle: String, avatarUrl: String?, tint: Color) {
    val tap = rememberHapticTap()
    val wide = rememberLandscape()
    Column(Modifier.fillMaxSize().verticalScroll(SettingsPages.scroll), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        if (handle.isNotBlank()) Row(
            Modifier.fillMaxWidth().v3Surface(tint, filled = true).clickable { tap(); SettingsPages.go(SettingsGroup.ACCOUNTS) }.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconPicture(com.mediaviewer.util.Supporter.selfDid, avatarUrl, Modifier.size(52.dp).clip(iconShape(com.mediaviewer.util.Supporter.selfDid)).background(Color.Black))
            Column(Modifier.weight(1f)) {
                com.mediaviewer.ui.theme.PlainText(name.ifBlank { handle }, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                com.mediaviewer.ui.theme.PlainText("@$handle", color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val across = if (wide) 5 else 2
        // About and Support have the row at the bottom, and Dev Tools goes below it,
        // as tall as your account at the top.
        val last = listOf(SettingsGroup.ABOUT, SettingsGroup.SUPPORT)
        ((SettingsGroup.entries - last - SettingsGroup.DEV).chunked(across) + listOf(last)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                row.forEach { group ->
                    Column(
                        Modifier.weight(1f).height(112.dp).v3Surface(tint, filled = true).clickable { tap(); SettingsPages.go(group) }.padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Icon(group.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(38.dp))
                        Text(group.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        // (Moderation is only there for who has something to do in it.)
        if (handle.isNotBlank()) {
            LaunchedEffect(handle) { com.mediaviewer.util.Moderation.learnMe() }
            Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                WideTile("Transparency", Icons.Default.Visibility, tint, Modifier.weight(1f)) { ModPages.go(ModPage.Transparency) }
                if (com.mediaviewer.util.Moderation.let { it.staff || it.me?.invite != null }) WideTile("Moderation", Icons.Default.Shield, tint, Modifier.weight(1f)) { ModPages.go(ModPage.Admin) }
            }
        }
        // (v4: the owner's only, nothing to unlock.)
        if (if (UiToggles.v4Ui) com.mediaviewer.util.Moderation.role == "owner" else UiToggles.devToolsUnlocked) WideTile(SettingsGroup.DEV.title, SettingsGroup.DEV.icon, tint, Modifier.fillMaxWidth()) { SettingsPages.go(SettingsGroup.DEV) }
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

/** One of the lower buttons under the tiles, as tall as your account. */
@Composable
private fun WideTile(title: String, icon: ImageVector, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Row(
        modifier.height(76.dp).v3Surface(tint, filled = true).clickable { tap(); onClick() }.padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A picture for each setting, by its name. */
internal fun settingIcon(name: String): ImageVector? = when (name) {
    "NSFW Posts" -> Icons.Default.VisibilityOff
    "Haptics" -> Icons.Default.Vibration
    "Interact with Timeline using volume buttons" -> Icons.Default.VolumeUp
    "DM Notifications" -> Icons.Default.Chat
    "Inbox Notifications" -> Icons.Default.Mail
    "Translate Post Text" -> Icons.Default.Translate
    "Performance Mode" -> Icons.Default.Speed
    "Hide Text Only Posts" -> Icons.Default.SpeakerNotesOff
    "Show \"Add To\" After Following" -> Icons.Default.PlaylistAdd
    "Browser Search Engine" -> Icons.Default.Search
    "Open Bluesky Links in Stellar" -> Icons.Default.Link
    "Language" -> Icons.Default.Language
    "UI Version" -> Icons.Default.Smartphone
    "Glass Blur" -> Icons.Default.BlurOn
    "Themes" -> Icons.Default.Palette
    "Override App Colors" -> Icons.Default.FormatPaint
    "Like Animation" -> Icons.Default.Favorite
    "Audio Visualizer" -> Icons.Default.GraphicEq
    "Hide Post Stats" -> Icons.Default.BarChart
    "Hide Post Date" -> Icons.Default.CalendarToday
    "App Font" -> Icons.Default.TextFields
    "Starry Background" -> Icons.Default.Star
    "Loading Animation" -> Icons.Default.HourglassEmpty
    "Squared-Off Corners" -> Icons.Default.CropSquare
    "Reduced Animations" -> Icons.Default.MotionPhotosOff
    "Pictures" -> Icons.Default.GridView
    "Text Posts" -> Icons.Default.Article
    "Tag Datasets" -> Icons.Default.Storage
    "Show AI Tag Result" -> Icons.Default.AutoAwesome
    "Download On-Device Tagging Model" -> Icons.Default.Memory
    "Blocked Accounts" -> Icons.Default.Block
    "Scan Following for Blogs/Reviews", "Scanning Who You Follow…" -> Icons.Default.PersonSearch
    "Auto-Download New Likes and Saves" -> Icons.Default.Bolt
    "Download All Liked AT Protocol Media" -> Icons.Default.FavoriteBorder
    "Download Custom Emojis" -> Icons.Default.EmojiEmotions
    "Convert Legacy Stellar Emoji to Moji.blue" -> Icons.Default.Autorenew
    "Export App Data" -> Icons.Default.Upload
    "Import App Data" -> Icons.Default.FileDownload
    "Import AI Tag Dataset" -> Icons.Default.FileDownload
    "Check for Updates" -> Icons.Default.SystemUpdate
    "Version" -> Icons.Default.Info
    "Frame Rate Cap" -> Icons.Default.ShutterSpeed
    "Sound Source" -> Icons.Default.Headphones
    "Private Data Sync" -> Icons.Default.Sync
    "Enable Private Data Encryption" -> Icons.Default.Lock
    "e621" -> Icons.Default.Pets
    "Add additional AT Protocol account" -> Icons.Default.PersonAdd
    else -> null
}

/** One thing to pick: all of it on screen, each [picture] over its name. The
 *  picked one is lit. [across]: how many go side by side. */
@Composable
internal fun <T> SettingChoice(
    options: List<T>, picked: T, tint: Color, onPick: (T) -> Unit, across: Int = options.size, name: @Composable (T, Color) -> Unit,
    picture: (@Composable (T, Color) -> Unit)? = null
) {
    val tap = rememberHapticTap()
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.chunked(across).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { option ->
                    val on = option == picked
                    val ink = if (on) v3Fill(tint) else Color.White
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(if (on) v3Picked(tint) else v3Bar(tint))
                            .clickable { if (!on) { tap(); onPick(option) } }
                            .padding(horizontal = 6.dp, vertical = if (picture != null) 12.dp else 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                    ) {
                        picture?.invoke(option, ink)
                        name(option, ink)
                    }
                }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun ChoiceName(text: String, ink: Color, family: FontFamily? = null) {
    Text(text, color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = family, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
}
