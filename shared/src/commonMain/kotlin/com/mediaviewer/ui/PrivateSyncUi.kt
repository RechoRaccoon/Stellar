package com.mediaviewer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.util.PrivateSync
import kotlinx.coroutines.launch

/**
 * The popups around private data (see PrivateSync): the key a device
 * asks for when encryption is on and it doesn't have the key yet, and
 * turning encryption on or off (the key to copy, the wait while
 * everything is rewritten, then done). Drawn by LocalOverlayHost, over
 * the blurred app like every other popup.
 */
object PrivateDataPopups {
    sealed class Step {
        /** A new key, shown to copy before anything is sealed with it. */
        class NewKey(val key: String) : Step()
        class Working(val encrypting: Boolean) : Step()
        class Done(val encrypting: Boolean, val error: String?) : Step()
    }

    var step by mutableStateOf<Step?>(null)

    /** NEEDS_KEY's "Lost it?" prompt. */
    var startingOver by mutableStateOf(false)

    /** The old vault's key prompt was put off ("Not Now") for this run;
     *  Data and Privacy still offers it. */
    var legacyPutOff by mutableStateOf(false)

    /** The move's progress popup was hidden ("Hide"): it carries on. */
    var moveHidden by mutableStateOf(false)
    /** "Not Now" on Sign In Again / the blocked move, for this run. */
    var blockedPutOff by mutableStateOf(false)
    /** Signs in again (OAuth); set by the app. */
    var signInAgain: (() -> Unit)? = null

    /** Signed in from before OAuth (an app password): private spaces need
     *  the new sign-in, so nothing syncs (or moves) until then. */
    private val oldSession: Boolean
        get() = PrivateSync.account.isNotBlank() && !com.mediaviewer.util.oauth.OAuthSessions.isOAuth(PrivateSync.account) &&
            PrivateSync.state != PrivateSync.State.READY && PrivateSync.state != PrivateSync.State.CHECKING &&
            PrivateSync.state != PrivateSync.State.OFF && signInAgain != null
    private val blocked: Boolean
        get() = !blockedPutOff && (oldSession || PrivateSync.legacyBlocked && PrivateSync.state == PrivateSync.State.UNAVAILABLE)

    private val askLegacy: Boolean
        get() = PrivateSync.state == PrivateSync.State.READY && PrivateSync.legacyWaiting &&
            !legacyPutOff && PrivateSync.legacyMove == null

    val open: Boolean
        get() = step != null || startingOver ||
            PrivateSync.state == PrivateSync.State.NEEDS_KEY ||
            (PrivateSync.legacyMove != null && (PrivateSync.legacyMove != PrivateSync.Move.MOVING || !moveHidden)) ||
            askLegacy || blocked

    /** Settings → Enable Private Data Encryption. */
    fun toggle(on: Boolean) {
        if (step != null) return
        if (on) step = Step.NewKey(PrivateSync.newSecret()) else run(null)
    }

    private fun run(secret: String?) {
        step = Step.Working(encrypting = secret != null)
        @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            val e = PrivateSync.setEncryption(secret)
            step = Step.Done(encrypting = secret != null, error = e)
        }
    }

    @Composable
    fun Host(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?) {
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        val scope = rememberCoroutineScope()
        when (val s = step) {
            is Step.NewKey -> {
                var copied by remember(s) { mutableStateOf(false) }
                ConfirmPopup(
                    title = "Your Encryption Key",
                    message = "Every device will need it. Save it somewhere safe.",
                    confirmLabel = "Encrypt",
                    liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                    destructive = false,
                    // (Encrypt waits for the copy: a key nobody kept would
                    // lock this account's other devices out for good.)
                    confirmEnabled = copied,
                    dismissOnOutsideTap = false,
                    onConfirm = { run(s.key) },
                    onDismiss = { step = null },
                    extra = {
                        SecretKeyBox(s.key)
                        Spacer(Modifier.height(10.dp))
                        val pill = RoundedCornerShape(19.dp)
                        Box(
                            Modifier.fillMaxWidth().height(38.dp).clip(pill).popupButtonFill(tint, pill)
                                .clickable {
                                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(s.key)); copied = true
                                },
                            contentAlignment = Alignment.Center
                        ) { Text(if (copied) "Copied" else "Copy Key", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                )
            }
            is Step.Working -> ConfirmPopup(
                title = if (s.encrypting) "Encrypting…" else "Decrypting…",
                message = "",
                confirmLabel = "",
                liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                destructive = false, busy = true, showCancel = false, dismissOnOutsideTap = false,
                progress = PrivateSync.progress.takeIf { it > 0f } ?: -1f,
                onConfirm = {}, onDismiss = {}
            )
            is Step.Done -> ConfirmPopup(
                title = when {
                    s.error != null -> "Couldn't Finish"
                    s.encrypting -> "Private Data Encrypted"
                    else -> "Private Data Decrypted"
                },
                message = s.error.orEmpty(),
                confirmLabel = "Got It",
                liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                destructive = false, showCancel = false, dismissOnOutsideTap = false,
                onConfirm = { step = null }, onDismiss = { step = null }
            )
            null -> if (startingOver) {
                var busy by remember { mutableStateOf(false) }
                var error by remember { mutableStateOf<String?>(null) }
                ConfirmPopup(
                    title = "Start Over?",
                    message = error ?: "This device's data replaces what's encrypted. Anything only your other devices had is lost.",
                    confirmLabel = "Start Over",
                    liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                    busy = busy, dismissOnOutsideTap = false,
                    onConfirm = {
                        busy = true; error = null
                        scope.launch {
                            val e = PrivateSync.startOver()
                            busy = false
                            if (e == null) startingOver = false else error = e
                        }
                    },
                    onDismiss = { startingOver = false }
                )
            } else if (PrivateSync.state == PrivateSync.State.NEEDS_KEY) {
                UnlockPopup(liquidGlass, tint, backdrop)
            } else when (PrivateSync.legacyMove) {
                // (It can take a while with many files: it shows, and can
                // be hidden while it carries on.)
                PrivateSync.Move.MOVING -> if (!moveHidden) ConfirmPopup(
                    title = "Updating how your data is handled",
                    message = "",
                    confirmLabel = "Hide",
                    liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                    destructive = false, showCancel = false, dismissOnOutsideTap = false,
                    // (The bar is the bytes moved so far out of all of
                    // them; under it, the files, or that it's waiting on
                    // the PDS rather than stuck.)
                    progress = PrivateSync.moveProgress,
                    progressLabel = when {
                        PrivateSync.moveWaiting -> "Waiting for your PDS"
                        else -> PrivateSync.moveFiles?.let { (done, total) -> "$done of $total files" }
                    },
                    onConfirm = { moveHidden = true }, onDismiss = { moveHidden = true }
                )
                PrivateSync.Move.MOVED, PrivateSync.Move.FAILED -> {
                    val ok = PrivateSync.legacyMove == PrivateSync.Move.MOVED
                    ConfirmPopup(
                        title = if (ok) "Private Data Moved" else "Couldn't update how your data is handled",
                        // (Says where it went and that encryption is now a
                        // choice: it was turned off by the move.)
                        message = if (ok) "Your private data is now in your AT Protocol private space, where only you can see it. For extra protection, turn on encryption in Settings."
                            else PrivateSync.legacyMoveError.orEmpty(),
                        confirmLabel = "Got It",
                        liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                        destructive = false, showCancel = false, dismissOnOutsideTap = false,
                        onConfirm = { PrivateSync.legacyMove = null }, onDismiss = { PrivateSync.legacyMove = null }
                    )
                }
                null -> if (blocked) {
                    if (oldSession) ConfirmPopup(
                        title = "Sign In Again",
                        // (Says what waits on it: nothing else would.)
                        message = "Your private data and Hub sync once you do.",
                        confirmLabel = "Sign In",
                        cancelLabel = "Not Now",
                        liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                        destructive = false, dismissOnOutsideTap = false,
                        onConfirm = { blockedPutOff = true; signInAgain?.invoke() },
                        onDismiss = { blockedPutOff = true }
                    ) else ConfirmPopup(
                        title = "Couldn't Move Your Private Data",
                        message = "Your PDS doesn't offer private spaces yet",
                        confirmLabel = "Got It",
                        liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
                        destructive = false, showCancel = false, dismissOnOutsideTap = false,
                        onConfirm = { blockedPutOff = true }, onDismiss = { blockedPutOff = true }
                    )
                } else if (askLegacy) LegacyKeyPopup(liquidGlass, tint, backdrop)
            }
        }
    }
}

/** The old (before spaces) private data is still on the PDS and this
 *  device doesn't have its key: asks for it, to move it into the space. */
@Composable
private fun LegacyKeyPopup(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?) {
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ConfirmPopup(
        title = "Move Your Old Private Data",
        // (Without this line it isn't clear which key is meant.)
        message = error ?: "Enter the Sync Key from your old private data.",
        confirmLabel = "Move",
        cancelLabel = "Not Now",
        liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
        destructive = false, busy = busy, dismissOnOutsideTap = false,
        confirmEnabled = typed.count { it.isLetterOrDigit() } >= 32,
        input = typed, onInputChange = { typed = it.uppercase().take(48); error = null },
        inputPlaceholder = "XXXX-XXXX-XXXX-…",
        onConfirm = {
            busy = true; error = null
            scope.launch {
                error = PrivateSync.importLegacy(typed)
                busy = false
                // (The move itself shows next, as its own popup.)
                if (error == null) PrivateDataPopups.legacyPutOff = true
            }
        },
        onDismiss = { PrivateDataPopups.legacyPutOff = true }
    )
}

/** Encryption is on and this device doesn't have the key: asks for it
 *  (or, lost, Start Over). The account's data stays usable here meanwhile. */
@Composable
private fun UnlockPopup(liquidGlass: Boolean, tint: Color, backdrop: GlassBackdrop?) {
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ConfirmPopup(
        title = "Enter Your Encryption Key",
        message = error ?: if (PrivateSync.keyChangedElsewhere) "Your key was changed on another device." else "",
        confirmLabel = "Unlock",
        cancelLabel = "Lost It",
        liquidGlass = liquidGlass, tint = tint, backdrop = backdrop,
        destructive = false, busy = busy, dismissOnOutsideTap = false,
        confirmEnabled = typed.count { it.isLetterOrDigit() } >= 32,
        input = typed, onInputChange = { typed = it.uppercase().take(48); error = null },
        inputPlaceholder = "XXXX-XXXX-XXXX-…",
        onConfirm = {
            busy = true; error = null
            scope.launch { error = PrivateSync.unlock(typed); busy = false }
        },
        onDismiss = { PrivateDataPopups.startingOver = true }
    )
}

/** The key in large, evenly spaced characters, two groups of four per line. */
@Composable
internal fun SecretKeyBox(key: String) {
    val groups = key.split('-')
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(0.07f)).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        groups.chunked(2).forEach { line ->
            Text(
                line.joinToString("  "), color = Color.White, fontSize = 18.sp, letterSpacing = 1.5.sp,
                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/** The key as it's typed, dashes and all, on a single line: the text
 *  shrinks to fit the width instead of wrapping. */
@Composable
internal fun SecretKeyLine(key: String) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(0.07f)).padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        // A monospace character is about 0.6 of its size wide.
        val fit = (maxWidth.value / (key.length.coerceAtLeast(1) * 0.62f)).coerceIn(8f, 16f)
        Text(
            key, color = Color.White, fontSize = fit.sp, maxLines = 1, softWrap = false,
            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold
        )
    }
}
