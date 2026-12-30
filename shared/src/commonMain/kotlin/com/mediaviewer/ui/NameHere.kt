package com.mediaviewer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import com.mediaviewer.i18n.Text
import kotlinx.coroutines.delay

/**
 * A name being typed right where it's shown (a divider's, a folder's): put it
 * in the name's place, looking the same, and the keyboard comes up by itself.
 * [onDone] gets what it's called once, when that's over: Done on the keyboard, the
 * keyboard put away, or the whole thing gone.
 */
@Composable
internal fun NameHere(
    value: String, style: TextStyle, modifier: Modifier = Modifier, hint: String = "Name", max: Int = 60,
    /** Each letter, for a page that shows it somewhere else too. */
    onValue: (String) -> Unit = {}, onDone: (String) -> Unit
) {
    var text by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val focus = remember { FocusRequester() }
    val keys = LocalSoftwareKeyboardController.current
    val manager = LocalFocusManager.current
    val done by rememberUpdatedState(onDone)
    val over = remember { arrayOf(false) }
    fun finish() { if (!over[0]) { over[0] = true; done(text.text.trim()) } }
    DisposableEffect(Unit) { onDispose { finish() } }
    LaunchedEffect(Unit) {
        // (Not before it has its place.)
        delay(30)
        runCatching { focus.requestFocus() }
        keys?.show()
    }
    val up = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val wasUp = remember { arrayOf(false) }
    LaunchedEffect(up) { if (up) wasUp[0] = true else if (wasUp[0]) { manager.clearFocus(); finish() } }
    val here = remember { arrayOf(false) }
    BasicTextField(
        value = text,
        onValueChange = { new -> if (new.text.length <= max) { text = new.copy(text = new.text.replace('\n', ' ')); onValue(text.text) } },
        singleLine = true, textStyle = LocalTextStyle.current.merge(style).merge(TextStyle(textAlign = TextAlign.Center)), cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { manager.clearFocus(); finish() }),
        modifier = modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { if (it.isFocused) here[0] = true else if (here[0]) finish() },
        decorationBox = { field ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (text.text.isEmpty()) Text(hint, style = LocalTextStyle.current.merge(style), color = Color.White.copy(alpha = 0.5f), maxLines = 1)
                field()
            }
        }
    )
}
