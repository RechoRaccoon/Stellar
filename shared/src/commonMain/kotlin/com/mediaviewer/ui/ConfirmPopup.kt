package com.mediaviewer.ui

import androidx.compose.animation.core.Animatable
import com.mediaviewer.ui.theme.spring
import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.CircularProgressIndicator
import com.mediaviewer.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.theme.OffBlack
import com.mediaviewer.util.rememberHapticTap

/**
 * The app's confirmation popup — the same one the composer shows for
 * "Remove this image?": centred glass in the page's color that blurs
 * whatever is behind it, popping in with a haptic, with Cancel and a
 * confirm button. Shared so every "are you sure?" in the app looks and
 * feels the same (deleting a list, Follow All, Block All …).
 *
 * Place it as the last child of a full-size Box; tapping outside, Cancel or
 * Back dismisses it.
 */
@Composable
fun ConfirmPopup(
    title: String,
    message: String,
    confirmLabel: String,
    liquidGlass: Boolean,
    tint: Color,
    backdrop: GlassBackdrop?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** An image shown above the title (what's being removed). */
    preview: Any? = null,
    cancelLabel: String = "Cancel",
    /** v2: a red confirm button (delete/remove/block). v3's is always the
     *  page's own color, the same as Cancel's. */
    destructive: Boolean = true,
    /** The confirm action is running: shows a spinner, taps are ignored. */
    busy: Boolean = false,
    /** Non-null: a one-line text field under the message (Add Tag,
     *  rename …), focused straight away; Done on the keyboard confirms. */
    input: String? = null,
    onInputChange: (String) -> Unit = {},
    inputPlaceholder: String = "",
    /** False: only the confirm button (a notice with one "Got It"). */
    showCancel: Boolean = true,
    /** Non-null: a progress bar under the message (0–1; below 0 = still
     *  starting), with [progressLabel] under it. */
    progress: Float? = null,
    progressLabel: String? = null,
    /** False: tapping outside does nothing (only the buttons close it). */
    dismissOnOutsideTap: Boolean = true,
    /** False: the confirm button is dimmed and ignores taps. */
    confirmEnabled: Boolean = true,
    /** Something of its own under the message (a key to copy…). */
    extra: (@Composable () -> Unit)? = null
) {
    BackHandler(onBack = { if (!busy) onDismiss() })
    val tap = rememberHapticTap()
    val view = com.mediaviewer.ui.compat.rememberPlatformView()
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.CONTEXT_CLICK)
        appear.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 520f))
    }
    val shape = RoundedCornerShape(22.dp)
    // Glass over the Timeline, a filled panel elsewhere (see PopupStyle).
    val glass = PopupStyle.glass(liquidGlass)
    val red = destructive && !com.mediaviewer.util.UiToggles.v3Ui
    val confirmColor = if (red) Color(0xFFE0245E) else tint
    val confirmText = if (red && glass) Color(0xFFFF6B8A) else Color.White
    // No keyboard padding here: the card is small and centred, and the
    // keyboard never reaches it, so padding for the keyboard would only
    // shove the popup up for no reason. It stays centred.
    Box(
        modifier.fillMaxSize()
            .graphicsLayer { alpha = appear.value.coerceIn(0f, 1f) }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { if (!busy && dismissOnOutsideTap) onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        val cardModifier = Modifier
            .padding(horizontal = 36.dp).widthIn(max = 360.dp).fillMaxWidth()
            .graphicsLayer {
                val sc = 0.88f + 0.12f * appear.value
                scaleX = sc; scaleY = sc
            }
            // Swallow taps on the card itself so only the scrim dismisses.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
        val content: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (preview != null) {
                    AsyncImage(
                        model = preview, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp))
                            .border(1.dp, wash(tint, 0.6f), RoundedCornerShape(12.dp))
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(message, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
                }
                if (extra != null) {
                    Spacer(Modifier.height(12.dp))
                    extra()
                }
                if (input != null) {
                    Spacer(Modifier.height(12.dp))
                    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                    val fieldShape = RoundedCornerShape(14.dp)
                    val themeFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily
                    val fieldStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 15.sp).let { if (it.fontFamily == null) it.copy(fontFamily = themeFamily) else it }
                    BasicTextField(
                        value = input, onValueChange = onInputChange, singleLine = true,
                        textStyle = fieldStyle,
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (!busy && confirmEnabled) onConfirm() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).clip(fieldShape)
                            .background(Color.White.copy(alpha = 0.08f)).border(1.dp, wash(tint, 0.5f), fieldShape)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        decorationBox = { inner ->
                            Box {
                                // Same style as the typed text (only dimmer):
                                // a bare Text() inherits LocalTextStyle's line
                                // height, which is taller than the field's, so
                                // the field shrank the moment typing replaced
                                // the placeholder.
                                if (input.isEmpty()) Text(inputPlaceholder, style = fieldStyle.copy(color = Color.White.copy(alpha = 0.35f)))
                                inner()
                            }
                        }
                    )
                }
                if (progress != null) {
                    Spacer(Modifier.height(14.dp))
                    val barShape = RoundedCornerShape(3.dp)
                    val fill by androidx.compose.animation.core.animateFloatAsState(progress.coerceIn(0f, 1f), com.mediaviewer.ui.theme.motion(androidx.compose.animation.core.Spring.StiffnessMedium), label = "popupProgress")
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(barShape).background(Color.White.copy(alpha = 0.12f))) {
                        Box(
                            Modifier.fillMaxHeight().fillMaxWidth(if (progress < 0f) 0f else fill).clip(barShape)
                                .background(shade(tint, Color.White, 0.35f))
                        )
                    }
                    if (progressLabel != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(progressLabel, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val pill = RoundedCornerShape(19.dp)
                    val cancelMod = Modifier.weight(1f).height(38.dp).clip(pill).clickable(enabled = !busy) { tap(); onDismiss() }
                    val confirmMod = Modifier.weight(1f).height(38.dp).graphicsLayer { alpha = if (confirmEnabled) 1f else 0.45f }
                        .clip(pill).clickable(enabled = !busy && confirmEnabled) {
                        view.performHapticFeedback(com.mediaviewer.ui.compat.HapticFeedbackConstants.LONG_PRESS)
                        onConfirm()
                    }
                    val confirmContent: @Composable () -> Unit = {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = confirmText, strokeWidth = 1.5.dp)
                        else Text(confirmLabel, color = confirmText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    if (glass) {
                        if (showCancel) LiquidGlassSurface(cancelMod, shape = pill, tint = tint, contentAlignment = Alignment.Center) {
                            Text(cancelLabel, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        LiquidGlassSurface(confirmMod, shape = pill, tint = confirmColor, contentAlignment = Alignment.Center) { confirmContent() }
                    } else {
                        // Filled (see PopupStyle): brighter fills of the popup's color.
                        if (showCancel) Box(cancelMod.popupButtonFill(tint, pill), contentAlignment = Alignment.Center) {
                            Text(cancelLabel, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Box(confirmMod.popupButtonFill(confirmColor, pill, strong = true), contentAlignment = Alignment.Center) { confirmContent() }
                    }
                }
            }
        }
        if (glass) {
            LiquidGlassSurface(cardModifier, shape = shape, tint = tint, backdrop = backdrop) {
                // A little extra dark behind the text, like the app's other
                // popups, so it reads over any photo.
                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.3f)))
                content()
            }
        } else {
            Box(
                cardModifier.popupPanel(tint, shape)
            ) { content() }
        }
    }
}
