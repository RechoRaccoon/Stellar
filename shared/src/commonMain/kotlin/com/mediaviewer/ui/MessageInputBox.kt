package com.mediaviewer.ui

import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Star
import com.mediaviewer.ui.theme.CircularProgressIndicator
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.util.rememberHapticTap

/** The input box's height with one line of text (and each button's). */
internal val MESSAGE_BOX_HEIGHT = 46.dp

/**
 * The one message box DMs, Communities and comments share: a single wide,
 * rounded-square box cut into segments by gaps. Media on the left; the text;
 * then emoji, GIF and Send on the right. A button whose action is null isn't
 * shown (DMs can't carry media).
 *
 * The buttons sit on the bottom line, so a message growing to a few lines
 * keeps them where the thumb is. [field] is the text itself, placed in the
 * space between the buttons, centered on the first line's height.
 */
/** v4: the box is on a bar that's the dock's look already, running down to
 *  the screen's edge (the Tags page's): nothing of its own under it. */
internal val LocalBareInput = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
internal fun MessageInputBox(
    liquidGlass: Boolean,
    tint: Color,
    backdrop: GlassBackdrop?,
    canSend: Boolean,
    sending: Boolean,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    onMedia: (() -> Unit)? = null,
    mediaEnabled: Boolean = true,
    onEmoji: (() -> Unit)? = null,
    onGif: (() -> Unit)? = null,
    gifEnabled: Boolean = true,
    /** A fixed height (one line), for a field that never grows. */
    singleLine: Boolean = false,
    /** What Send is, where it's something else (v3's Status). */
    sendIcon: ImageVector = Icons.AutoMirrored.Filled.Send, sendLabel: String = "Send",
    /** v3: Send is its name on a filled cell, not an icon (the posting page). */
    sendNamed: Boolean = false,
    field: @Composable BoxScope.() -> Unit
) {
    val tap = rememberHapticTap()
    if (com.mediaviewer.util.UiToggles.v3Ui) {
        DockInput(tint, backdrop, canSend, sending, onSend, modifier, onMedia, mediaEnabled, onEmoji, onGif, gifEnabled, singleLine, sendIcon, sendLabel, sendNamed, field)
        return
    }

    // The box is cut into segments by real gaps: media | the text | emoji |
    // GIF | Send. The outer ends keep the box's rounded corners; the cut
    // edges are only slightly rounded, so it still reads as one box.
    val gap = 4.dp
    val outer = 14.dp
    val cut = 4.dp
    val hasMedia = onMedia != null

    @Composable
    fun Segment(width: Dp?, first: Boolean, last: Boolean, rowScope: androidx.compose.foundation.layout.RowScope, content: @Composable BoxScope.() -> Unit) {
        val shape = RoundedCornerShape(
            topStart = if (first) outer else cut, bottomStart = if (first) outer else cut,
            topEnd = if (last) outer else cut, bottomEnd = if (last) outer else cut
        )
        val size = with(rowScope) {
            // (Buttons take the text's height, so every segment is the same
            // height: a line of text in the app's font is a little taller
            // than the buttons alone were.)
            if (width != null) Modifier.width(width).fillMaxHeight().heightIn(min = MESSAGE_BOX_HEIGHT)
            else Modifier.weight(1f).then(if (singleLine) Modifier.height(MESSAGE_BOX_HEIGHT) else Modifier.heightIn(min = MESSAGE_BOX_HEIGHT))
        }
        MessageBoxSurface(size, liquidGlass, tint, backdrop, shape) {
            Box(Modifier.fillMaxWidth().then(if (width != null) Modifier.fillMaxHeight() else Modifier), contentAlignment = if (width != null) Alignment.BottomCenter else Alignment.CenterStart, content = content)
        }
    }

    @Composable
    fun Button(rowScope: androidx.compose.foundation.layout.RowScope, icon: ImageVector, label: String, enabled: Boolean, iconSize: Dp, first: Boolean, onClick: () -> Unit) {
        Segment(46.dp, first = first, last = false, rowScope = rowScope) {
            // (The icon stays on the bottom line while the message grows.)
            Box(Modifier.fillMaxSize().clickable(enabled = enabled) { tap(); onClick() }, contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().height(MESSAGE_BOX_HEIGHT), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = label, tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(iconSize))
                }
            }
        }
    }

    Row(
        modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        val row = this
        if (onMedia != null) Button(row, Icons.Default.Image, "Add media", mediaEnabled, 20.dp, first = true, onClick = onMedia)
        Segment(null, first = !hasMedia, last = false, rowScope = row, content = field)
        if (onEmoji != null) Button(row, Icons.Default.Star, "Emoji", true, 20.dp, first = false, onClick = onEmoji)
        // The GIF glyph is mostly empty space inside its box, so it's drawn
        // larger to read at the same size as its neighbors.
        if (onGif != null) Button(row, Icons.Default.Gif, "GIF", gifEnabled, 32.dp, first = false, onClick = onGif)
        Segment(46.dp, first = false, last = true, rowScope = row) {
            Box(Modifier.fillMaxSize().clickable(enabled = canSend && !sending) { tap(); onSend() }, contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().height(MESSAGE_BOX_HEIGHT), contentAlignment = Alignment.Center) {
                    if (sending) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 1.5.dp)
                    else Icon(
                        Icons.AutoMirrored.Filled.Send, contentDescription = "Send",
                        tint = Color.White.copy(alpha = if (canSend) 1f else 0.5f), modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * v3's: the dock itself, with what's being typed and plain icons in place of
 * its buttons. As black, as tall and under the same line as the dock is, and
 * growing upward for a message of a few lines. See [DockGivesWay].
 */
@Composable
private fun DockInput(
    tint: Color, backdrop: GlassBackdrop?, canSend: Boolean, sending: Boolean, onSend: () -> Unit, modifier: Modifier,
    onMedia: (() -> Unit)?, mediaEnabled: Boolean, onEmoji: (() -> Unit)?, onGif: (() -> Unit)?, gifEnabled: Boolean,
    singleLine: Boolean, sendIcon: ImageVector, sendLabel: String, sendNamed: Boolean, field: @Composable BoxScope.() -> Unit
) {
    val tap = rememberHapticTap()
    val line = v3Fill(tint)

    @Composable
    fun Key(icon: ImageVector, label: String, enabled: Boolean, size: Dp, onClick: () -> Unit) =
        Box(Modifier.width(46.dp).height(Dock.HEIGHT).clickable(interactionSource = null, indication = null, enabled = enabled) { tap(); onClick() }, contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(size))
        }

    // v4: glass, as the dock is: on a bar that's glass already (the
    // comments'), nothing of its own; over what it can show, bent glass.
    val surface = when {
        !com.mediaviewer.util.UiToggles.v4Ui -> Modifier.v3Surface(tint)
        LocalBareInput.current -> Modifier
        LocalGlassUnder.current != null -> Modifier
        backdrop != null && LiteGlass.LIVE -> Modifier.liquidGlassBehind(backdrop, glassTint(tint), edges = GlassEdges.TOP).glassRim(line, androidx.compose.ui.graphics.RectangleShape)
        else -> Modifier.v3Surface(tint)
    }
    Row(
        modifier.fillMaxWidth().then(surface).drawBehind { drawRect(line, size = Size(size.width, 1.dp.toPx())) },
        verticalAlignment = Alignment.Bottom
    ) {
        if (onMedia != null) Key(Icons.Default.Image, "Add media", mediaEnabled, 24.dp, onMedia)
        Box(
            Modifier.weight(1f).then(if (singleLine) Modifier.height(Dock.HEIGHT) else Modifier.heightIn(min = Dock.HEIGHT)),
            contentAlignment = Alignment.CenterStart, content = field
        )
        if (onEmoji != null) Key(Icons.Default.Star, "Emoji", true, 24.dp, onEmoji)
        // (Mostly empty space inside its box, so it's drawn larger.)
        if (onGif != null) Key(Icons.Default.Gif, "GIF", gifEnabled, 36.dp, onGif)
        if (sending) Box(Modifier.width(46.dp).height(Dock.HEIGHT), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 1.5.dp)
        } else if (sendNamed) Box(
            Modifier.widthIn(min = 64.dp).height(Dock.HEIGHT).background(if (canSend) line else Color.Transparent)
                .clickable(enabled = canSend) { tap(); onSend() }.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            com.mediaviewer.i18n.Text(
                sendLabel, color = Color.White.copy(alpha = if (canSend) 1f else 0.4f), fontSize = 15.sp, maxLines = 1,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
            )
        } else Key(sendIcon, sendLabel, canSend, 22.dp, onSend)
    }
}

/** The message box's own background and shape, for anything that should
 *  look like it (the GIF picker's search bar). */
@Composable
internal fun MessageBoxSurface(
    modifier: Modifier, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(14.dp),
    content: @Composable () -> Unit
) {
    if (liquidGlass) LiquidGlassSurface(modifier, shape = shape, tint = tint, backdrop = backdrop) { content() }
    else Box(modifier.clip(shape).background(Color.White.copy(alpha = 0.08f))) { content() }
}

/** A GIF picker link with its size added the way Bluesky's own GIF links
 *  carry it (?hh=…&ww=…), so it shows at its shape before it loads. */
internal fun gifLinkWithSize(url: String, width: Int, height: Int): String {
    if (width <= 0 || height <= 0) return url
    return url + (if ('?' in url) "&" else "?") + "hh=$height&ww=$width"
}

/** A message that's only a GIF's link (a .gif or .webp, as the GIF picker
 *  sends): the link, and its width and height when the link carries them. */
internal fun gifOnlyLink(text: String): Triple<String, Int, Int>? {
    val t = text.trim()
    if (!t.startsWith("https://") || t.any { it.isWhitespace() }) return null
    val path = t.substringBefore('?').substringBefore('#').lowercase()
    // (Or a file on a PDS: how an uploaded GIF is sent from Favorites.)
    if (!path.endsWith(".gif") && !path.endsWith(".webp") && !path.endsWith("/xrpc/com.atproto.sync.getblob")) return null
    val w = Regex("[?&]ww=(\\d+)").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val h = Regex("[?&]hh=(\\d+)").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    return Triple(t, w, h)
}

/** The GIF picker the message boxes share (Communities', from Colibri),
 *  set once by the app root so DMs and comments reach it without it being
 *  passed down through every screen. */
internal object MessageGifs {
    // (State, so screens drawn before the root sets it pick it up.)
    var controller by androidx.compose.runtime.mutableStateOf<com.mediaviewer.viewmodel.CommunitiesController?>(null)
    var signIn: () -> Unit = {}
    var postComment: (String, com.mediaviewer.repository.ColibriGif, com.mediaviewer.model.CommentItem?) -> Unit = { _, _, _ -> }
}
