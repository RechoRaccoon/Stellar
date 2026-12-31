package com.mediaviewer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import com.mediaviewer.ui.theme.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.mediaviewer.ui.theme.CircleShape
import com.mediaviewer.ui.theme.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.ui.theme.OffBlack
import com.mediaviewer.util.rememberHapticTap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
// (awaitPointerEvent is the awaitEachGesture scope's own member, as in
// the comment box — not an import.)
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Hosts one of the post popups (Share To, Quote Repost, Add To): fades and
 * gently scales in over the post while the post's own UI fades away (see
 * MainFeedScreen's popupOpen), and plays the same thing in reverse when it
 * closes — the last [target] is kept on screen while it fades out.
 */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun <T : Any> FadingPopupHost(
    target: T?,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    // Plain (non-state) holder: remembers what to keep drawing while the
    // popup fades out after its target has already gone null.
    val holder = remember { arrayOfNulls<Any>(1) }
    if (target != null) holder[0] = target
    // The whole popup (its full-screen dimming too) only fades; the sheet
    // itself scales and slides in (see PopupSheetSurface). Scaling and
    // sliding everything showed the dimming as a big square moving in on a
    // wide window.
    AnimatedVisibility(
        visible = target != null,
        enter = fadeIn(tween(240)),
        exit = fadeOut(tween(190)),
        modifier = modifier.fillMaxSize()
    ) {
        val progress = transition.animateFloat(
            transitionSpec = {
                if (targetState == androidx.compose.animation.EnterExitState.Visible) tween(300, easing = FastOutSlowInEasing)
                else tween(220, easing = FastOutSlowInEasing)
            },
            label = "popupSheet"
        ) { if (it == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
        @Suppress("UNCHECKED_CAST")
        val shown = (target ?: holder[0]) as T?
        if (shown != null) {
            androidx.compose.runtime.CompositionLocalProvider(LocalPopupProgress provides { progress.value }) { content(shown) }
        }
    }
}

/** How far a popup sheet is in (0 = away, 1 = all the way): read while
 *  drawing, so only the sheet moves (see FadingPopupHost). */
val LocalPopupProgress = androidx.compose.runtime.staticCompositionLocalOf<() -> Float> { { 1f } }

/**
 * The one rule every popup follows. Over the Timeline (a post on screen,
 * nothing else open) a popup is live-blurred glass in the post's own color,
 * blurring the post under it. Everywhere else (the Hub, profiles, Explore,
 * Saved Posts, Search…) it's a filled panel: the "New chat" look, a soft
 * gradient of its color with a gradient rim, and its buttons a brighter
 * fill of the same color. Neither dims the screen: the app behind is
 * already blurred while a popup's open.
 */
object PopupStyle {
    /** True while the Timeline is what's on screen (set by AppRoot). */
    var timeline by androidx.compose.runtime.mutableStateOf(false)

    /** Whether a popup is drawn as glass right now. */
    fun glass(liquidGlass: Boolean): Boolean = liquidGlass && timeline && !com.mediaviewer.util.UiToggles.v3Ui

    /** The filled panel's base color for [tint]. */
    fun panel(tint: Color): Color = lerp(Color(0xFF101014), tint, 0.16f)
}

/** The filled popup panel (see [PopupStyle]): "New chat"'s gradient and rim. */
fun Modifier.popupPanel(tint: Color, shape: Shape): Modifier {
    // (v3 UI: black like the pages, outlined in the color so its edge shows
    // over them; its buttons are the solid color.)
    // (v4: glass, dark enough under it that its words always read, with
    // v2's outline and a line of light along its top.)
    if (com.mediaviewer.util.UiToggles.v4Ui) return this.clip(shape).background(v3Bar(tint).copy(alpha = 0.82f)).glassSheen(v3Fill(tint), shape)
    if (com.mediaviewer.util.UiToggles.v3Ui) return this.clip(shape).v3Surface(tint).border(1.dp, v3Fill(tint), shape)
    val panel = PopupStyle.panel(tint)
    return this.clip(shape)
        .background(Brush.verticalGradient(listOf(lerp(panel, tint, 0.12f).copy(alpha = 0.97f), panel.copy(alpha = 0.97f))))
        .border(1.2.dp, Brush.linearGradient(listOf(wash(tint, 0.9f), Color.White.copy(alpha = 0.25f), wash(tint, 0.6f))), shape)
}

/** A button on a filled popup: a brighter fill of the popup's color, a
 *  little lighter at the top, with a soft rim ([strong] = the main action). */
fun Modifier.popupButtonFill(tint: Color, shape: Shape, strong: Boolean = false): Modifier {
    if (com.mediaviewer.util.UiToggles.v3Ui) return this.v3Panel(tint, shape)
    val base = lerp(PopupStyle.panel(tint), tint, if (strong) 0.55f else 0.32f)
    return this.clip(shape)
        .background(Brush.verticalGradient(listOf(shade(base, Color.White, 0.08f), base)))
        .border(1.dp, shade(tint, Color.White, 0.35f, if (strong) 0.85f else 0.5f), shape)
}

/** A popup sheet's surface: glass over the Timeline, the filled panel
 *  everywhere else (see [PopupStyle]). */
@Composable
fun PopupSheetSurface(
    liquidGlass: Boolean,
    tint: Color,
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val absorb = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
    // Scales up a little and rises into place as its popup opens.
    val progress = LocalPopupProgress.current
    val moving = Modifier.graphicsLayer {
        val p = progress()
        val s = 0.94f + 0.06f * p
        scaleX = s; scaleY = s
        translationY = (1f - p) * size.height / 14f
    }
    val sheet = moving.then(modifier)
    if (PopupStyle.glass(liquidGlass)) {
        LiquidGlassSurface(modifier = sheet.then(absorb), shape = shape, tint = tint, backdrop = backdrop, content = content)
    } else if (com.mediaviewer.util.UiToggles.v4Ui) {
        // (v4: glass, bending the page under it where that's given, over a
        // little of a page's dark shade so what lies on it reads.)
        if (backdrop != null && LiteGlass.LIVE) Box(sheet.clip(shape).then(absorb)) {
            Box(Modifier.matchParentSize().liquidGlass(backdrop, glassTint(tint), shape))
            Box(Modifier.matchParentSize().background(v3SpaceColor(tint).copy(alpha = 0.45f)).glassSheen(v3Fill(tint), shape))
            content()
        } else Box(sheet.popupPanel(tint, shape).then(absorb), content = content)
    } else {
        // (v3: a sheet has things of its own lying on it, black like on any
        // page, so it has a page's dark shade. A small popup is just black.)
        Box(
            (if (com.mediaviewer.util.UiToggles.v3Ui) sheet.clip(shape).background(v3SpaceColor(tint)).border(1.dp, v3Fill(tint), shape) else sheet.popupPanel(tint, shape)).then(absorb),
            content = content
        )
    }
}

/** A soft, rounded dark backing behind text sitting on a popup's glass, so
 *  titles, names and handles stay readable over any post color. */
fun Modifier.popupTextShadow(shape: Shape = RoundedCornerShape(12.dp), tint: Color = Color.Black): Modifier =
    this.clip(shape).background(if (com.mediaviewer.util.UiToggles.v3Ui) v3Bar(tint) else Color.Black.copy(alpha = 0.32f))

/** The popup's title row: a plain round X on the left, the title centered
 *  on its own dimmed backing. */
@Composable
fun PopupSheetHeader(
    title: String,
    liquidGlass: Boolean,
    tint: Color,
    backdrop: GlassBackdrop?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    /** A character counter at the right end of the row (e.g. "12/300"),
     *  over the message field's right edge. */
    counter: String? = null,
    counterOver: Boolean = false,
    /** A delete button at the top right, mirroring the X (two taps:
     *  the trash icon, then "Really?"). */
    onDelete: (() -> Unit)? = null,
    /** A clipboard button at the top right, mirroring the X. */
    onCopy: (() -> Unit)? = null
) {
    Box(modifier.fillMaxWidth().padding(start = 10.dp, end = if (onDelete != null || onCopy != null) 10.dp else 16.dp, top = 10.dp, bottom = 4.dp)) {
        if (onCopy != null) PopupCopyBubble(onCopy, Modifier.align(Alignment.CenterEnd))
        if (onDelete != null) PopupDeleteBubble("popup:$title", onDelete, Modifier.align(Alignment.CenterEnd))
        if (counter != null) {
            Text(
                counter, color = if (counterOver) Color(0xFFFF6B8A) else Color.White.copy(alpha = 0.55f),
                fontSize = 11.sp, maxLines = 1, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)
            )
        }
        Row(
            Modifier.align(Alignment.Center).padding(horizontal = 44.dp)
                .then(if (com.mediaviewer.util.UiToggles.v3Ui) Modifier else Modifier.popupTextShadow()).padding(horizontal = 14.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 1
            )
            if (subtitle != null) {
                Spacer(Modifier.size(6.dp))
                Text(subtitle, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
        PopupCloseBubble(liquidGlass, tint, backdrop, onClose, Modifier.align(Alignment.CenterStart))
    }
}

/** Round clipboard button, the X's twin on the right of a popup's header. */
@Composable
fun PopupCopyBubble(onCopy: () -> Unit, modifier: Modifier = Modifier, tint: Color = Color.Black) {
    val tap = rememberHapticTap()
    Box(
        modifier.size(34.dp).clip(CircleShape)
            .popupCell(tint, CircleShape) { background(Color.Black.copy(alpha = 0.34f)).border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape) }
            .clickable { tap(); onCopy() },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.ContentPaste, contentDescription = "Copy link", tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

/** Round X that closes a popup — a plain dark bubble with a white X (not
 *  tinted), the same everywhere. */
@Composable
fun PopupCloseBubble(
    liquidGlass: Boolean,
    tint: Color,
    backdrop: GlassBackdrop?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tap = rememberHapticTap()
    Box(
        modifier.size(34.dp).clip(CircleShape)
            .popupCell(tint, CircleShape) { background(Color.Black.copy(alpha = 0.34f)).border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape) }
            .clickable { tap(); onClose() },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

/**
 * The message box shared by Share with and Quote Repost: the post's
 * thumbnail, a text field that grows as you type (up to [maxLines]), an
 * optional character counter inside on the right, and the send button.
 */
@Composable
fun PopupMessageBox(
    thumbUrl: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    tint: Color,
    canSend: Boolean,
    sending: Boolean,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    counter: String? = null,
    counterOver: Boolean = false,
    maxLines: Int = 5,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    /** A picture to show instead of [thumbUrl] (e.g. a local file). */
    thumbModel: Any? = null,
    sendIcon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Default.Send,
    sendDescription: String = "Send",
    /** The composer's @mention autocomplete (ghost suggestion, swipe or Tab
     *  to accept), for popups where people tag others — the quote repost
     *  popup. Off elsewhere (alt text, reports, DM shares). */
    mentionAutocomplete: Boolean = false,
    /** Custom emoji for the quote repost and Share with popups (opt-in,
     *  like [mentionAutocomplete]): the star button before the thumbnail.
     *  The menu itself is rendered by the caller below the popup,
     *  where the keyboard was — never inside the popup. Off elsewhere. */
    emojiStore: com.mediaviewer.util.EmojiStore? = null,
    selfDid: String = "",
    selfAvatarUrl: String? = null,
    emojiPanelOpen: Boolean = false,
    onEmojiPanelChange: (Boolean) -> Unit = {},
    emojiTabEditing: Boolean = false,
    onEmojiTabEditingChange: (Boolean) -> Unit = {},
    /** Called once with the caret-aware emoji inserter, so a caller that
     *  renders the menu outside this popup can still insert at the caret
     *  (the field state lives here). */
    onInsertEmojiAvailable: ((com.mediaviewer.util.EmojiEntry) -> Unit) -> Unit = {},
    liquidGlass: Boolean = false
) {
    val tap = rememberHapticTap()
    // The autocomplete branch's field, hoisted so the emoji menu (below the
    // row) can insert at its caret.
    var popupField by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value))
    }
    if (popupField.text != value) popupField = androidx.compose.ui.text.input.TextFieldValue(
        value, androidx.compose.ui.text.TextRange(value.length)
    )
    var popupFieldLayout by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null)
    }
    // The emoji button: keyboard -> menu -> back to the keyboard.
    val popupKeyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val popupFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun toggleEmojiPanel() {
        if (emojiPanelOpen) {
            onEmojiPanelChange(false); onEmojiTabEditingChange(false)
            focusRequester?.requestFocus()
            popupKeyboard?.show()
        } else {
            onEmojiPanelChange(true)
            popupFocusManager.clearFocus()
            popupKeyboard?.hide()
        }
    }
    fun insertEmoji(entry: com.mediaviewer.util.EmojiEntry) {
        val token = emojiStore?.charFor(entry)?.toString() ?: return
        val t = popupField
        val start = t.selection.min.coerceIn(0, t.text.length)
        val end = t.selection.max.coerceIn(start, t.text.length)
        val next = t.text.substring(0, start) + token + t.text.substring(end)
        popupField = androidx.compose.ui.text.input.TextFieldValue(next, androidx.compose.ui.text.TextRange(start + token.length))
        onValueChange(next)
    }
    // Hand the inserter to the caller once (it reads the field's current
    // state on every call, so one registration stays correct). The
    // caller's menu inserts through it, at the caret, exactly as the
    // menu did when it lived inside this popup.
    androidx.compose.runtime.LaunchedEffect(Unit) { onInsertEmojiAvailable(::insertEmoji) }
    // Back closes the menu first, not the popup (registered after the
    // popup's own BackHandler, so it wins while the menu is up).
    BackHandler(enabled = emojiPanelOpen) { onEmojiPanelChange(false); onEmojiTabEditingChange(false) }
    // The counter sits above the send button, its right edge level with the
    // field's, so the text gets the whole width and never re-wraps as the
    // count grows a digit.
    Column(modifier.fillMaxWidth()) {
    if (counter != null) {
        Text(
            counter, color = if (counterOver) Color(0xFFFF6B8A) else Color.White.copy(alpha = 0.55f),
            fontSize = 11.sp, maxLines = 1,
            modifier = Modifier.align(Alignment.End).padding(end = 12.dp, bottom = 4.dp)
        )
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .popupFieldWell(tint, RoundedCornerShape(25.dp))
            .padding(start = 7.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        if (emojiStore != null) {
            // The emoji button, mirroring the send button: the same 38dp
            // circle, to the left of the post preview (which it pushes right).
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(shade(tint, Color.White, 0.12f, 0.95f))
                    .clickable { tap(); toggleEmojiPanel() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Star, contentDescription = "Emoji", tint = Color.White, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(8.dp))
        }
        if (thumbModel != null || thumbUrl.isNotBlank()) {
            coil3.compose.AsyncImage(
                model = thumbModel ?: thumbUrl, contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
            )
            Spacer(Modifier.width(10.dp))
        } else Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f).heightIn(min = 38.dp), contentAlignment = Alignment.CenterStart) {
            // Same font note as the composer's GrowingTextField: an explicit
            // style drops the theme's family, so carry it over — otherwise
            // typed text here renders in the system font.
            val themeFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily
            val fieldStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp, lineHeight = 19.sp)
                .copy(fontFamily = themeFamily)
            if (!mentionAutocomplete) {
                BasicTextField(
                    value = value, onValueChange = onValueChange,
                    textStyle = fieldStyle,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                    maxLines = maxLines,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences
                    ),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                )
            } else {
                // @mention autocomplete, as in the composer and the comment
                // box: the rest of the likely handle shows dimmed after the
                // caret; a swipe right across the box, or Tab, fills it in.
                // A TextFieldValue field (not the plain String one) so the
                // caret is visible to the ghost logic.
                // (The field itself is hoisted above the row, so the emoji
                // menu below it can insert at its caret.)
                var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                val mention = androidx.compose.runtime.remember(popupField.text, popupField.selection) { mentionTokenAt(popupField) }
                var guess by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
                androidx.compose.runtime.LaunchedEffect(mention?.second, focused) {
                    val typed = mention?.second
                    if (typed == null || !focused) { guess = null; return@LaunchedEffect }
                    if (guess?.startsWith(typed.lowercase()) != true) guess = null
                    kotlinx.coroutines.delay(120)
                    guess = com.mediaviewer.util.MentionSuggest.complete(typed)
                }
                val ghost = mention?.let { m ->
                    guess?.takeIf { it.startsWith(m.second.lowercase()) && it.length > m.second.length }?.drop(m.second.length)
                }
                fun acceptGhost(): Boolean {
                    val m = mentionTokenAt(popupField) ?: return false
                    val g = guess?.takeIf { it.startsWith(m.second.lowercase()) } ?: return false
                    val start = m.first + 1
                    val tail = popupField.text.substring(popupField.selection.end)
                    val insert = if (tail.firstOrNull()?.isWhitespace() == true) g else "$g "
                    val text = popupField.text.substring(0, start) + insert + tail
                    guess = null
                    popupField = androidx.compose.ui.text.input.TextFieldValue(
                        text, androidx.compose.ui.text.TextRange(start + insert.length + if (insert == g) 1 else 0)
                    )
                    onValueChange(text)
                    return true
                }
                // Custom emoji, as in the comment box: each token shows as a
                // blank slot with its picture overlaid (below); the mention
                // ghost wraps that transformation, so the two compose instead
                // of fighting. (While a ghost shows, the overlay bails — its
                // length check fails — and the pictures come back when the
                // ghost clears.)
                val baseTransformation = androidx.compose.runtime.remember(emojiStore, emojiStore?.state) {
                    if (emojiStore != null) emojiVisualTransformation(emojiStore)
                    else androidx.compose.ui.text.input.VisualTransformation.None
                }
                val transformation = if (ghost == null) baseTransformation
                    else androidx.compose.runtime.remember(ghost, popupField.selection.end, baseTransformation) {
                        ghostTransformation(baseTransformation, popupField.selection.end, ghost)
                    }
                Box(Modifier.fillMaxWidth()) {
                BasicTextField(
                    value = popupField, onValueChange = { popupField = it; onValueChange(it.text) },
                    visualTransformation = transformation,
                    textStyle = fieldStyle,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                    maxLines = maxLines,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences
                    ),
                    onTextLayout = { popupFieldLayout = it },
                    // No padding on the field itself: the overlay below
                    // shares this Box, so any padding here would shift
                    // the pictures up from the text by that much.
                    modifier = Modifier.fillMaxWidth()
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                        .onFocusChanged { focused = it.isFocused }
                        .onPreviewKeyEvent { e ->
                            e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                                e.key == androidx.compose.ui.input.key.Key.Tab && ghost != null && acceptGhost()
                        }
                        .pointerInput(ghost != null) {
                            if (ghost == null) return@pointerInput
                            // A swipe right fills the handle in. Watched before
                            // the field's own gestures (they'd take the drag for
                            // moving the caret), and only taken once it's clearly
                            // a sideways swipe.
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                                )
                                while (true) {
                                    val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!c.pressed) break
                                    val dx = c.position.x - down.position.x
                                    val dy = c.position.y - down.position.y
                                    if (dx > 24.dp.toPx() && kotlin.math.abs(dy) < dx) {
                                        if (acceptGhost()) ev.changes.forEach { it.consume() }
                                        break
                                    }
                                }
                            }
                        }
                )
                if (emojiStore != null) EmojiFieldOverlay(popupField.text, popupFieldLayout, emojiStore)
                }
            }
            if (value.isEmpty()) Text(
                placeholder, color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(shade(tint, Color.White, 0.12f, if (canSend) 0.95f else 0.3f))
                .clickable(enabled = canSend && !sending) { tap(); onSend() },
            contentAlignment = Alignment.Center
        ) {
            if (sending) com.mediaviewer.ui.theme.CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            else Icon(sendIcon, contentDescription = sendDescription, tint = Color.White.copy(alpha = if (canSend) 1f else 0.5f), modifier = Modifier.size(19.dp))
        }
    }
    }
}

/** A text field's rounded well inside a popup, in the same style as the
 *  app's other inputs (dark well, colored rim). */
fun Modifier.popupFieldWell(tint: Color, shape: Shape = RoundedCornerShape(22.dp)): Modifier =
    this.clip(shape)
        .popupCell(tint, shape) { background(Color.Black.copy(alpha = 0.28f)).border(1.dp, shade(tint, Color.White, 0.25f, 0.7f), shape) }
