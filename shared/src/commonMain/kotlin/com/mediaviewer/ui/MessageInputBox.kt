package com.mediaviewer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.util.rememberHapticTap

/** The input box's height with one line of text (and each button's). */
internal val MESSAGE_BOX_HEIGHT = 46.dp

/**
 * The one message box DMs, Communities and comments share: a single wide,
 * rounded-square box holding everything. Media on the left; the text; then
 * emoji, GIF and Send on the right, each button set apart by a thin straight
 * line. A button whose action is null isn't shown (DMs can't carry media).
 *
 * The buttons sit on the bottom line, so a message growing to a few lines
 * keeps them where the thumb is. [field] is the text itself, placed in the
 * space between the buttons, centered on the first line's height.
 */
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
    field: @Composable BoxScope.() -> Unit
) {
    val tap = rememberHapticTap()

    @Composable
    fun Divider() {
        Box(Modifier.height(MESSAGE_BOX_HEIGHT), contentAlignment = Alignment.Center) {
            Box(Modifier.width(1.dp).height(22.dp).background(Color.White.copy(alpha = 0.18f)))
        }
    }

    @Composable
    fun Button(icon: ImageVector, label: String, enabled: Boolean, iconSize: Dp, onClick: () -> Unit) {
        Box(
            Modifier.width(42.dp).height(MESSAGE_BOX_HEIGHT).clickable(enabled = enabled) { tap(); onClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = Color.White.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(iconSize))
        }
    }

    @Composable
    fun Content() {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            if (onMedia != null) {
                Button(Icons.Default.Image, "Add media", mediaEnabled, 20.dp, onMedia)
                Divider()
            }
            Box(
                Modifier.weight(1f)
                    .then(if (singleLine) Modifier.height(MESSAGE_BOX_HEIGHT) else Modifier.heightIn(min = MESSAGE_BOX_HEIGHT)),
                contentAlignment = Alignment.CenterStart,
                content = field
            )
            if (onEmoji != null) {
                Divider()
                Button(Icons.Default.Star, "Emoji", true, 20.dp, onEmoji)
            }
            if (onGif != null) {
                Divider()
                // The GIF glyph is mostly empty space inside its box, so it's
                // drawn larger to read at the same size as its neighbors.
                Button(Icons.Default.Gif, "GIF", gifEnabled, 32.dp, onGif)
            }
            Divider()
            Box(
                Modifier.width(42.dp).height(MESSAGE_BOX_HEIGHT).clickable(enabled = canSend && !sending) { tap(); onSend() },
                contentAlignment = Alignment.Center
            ) {
                if (sending) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 1.5.dp)
                else Icon(
                    Icons.AutoMirrored.Filled.Send, contentDescription = "Send",
                    tint = Color.White.copy(alpha = if (canSend) 1f else 0.5f), modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    MessageBoxSurface(modifier.fillMaxWidth().heightIn(min = MESSAGE_BOX_HEIGHT), liquidGlass, tint, backdrop) { Content() }
}

/** The message box's own background and shape, for anything that should
 *  look like it (the GIF picker's search bar). */
@Composable
internal fun MessageBoxSurface(
    modifier: Modifier, liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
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
    if (!path.endsWith(".gif") && !path.endsWith(".webp")) return null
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
