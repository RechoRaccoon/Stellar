package com.mediaviewer.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * What the sign-in page needs beyond its handle field: the Create Account
 * steps, a handle to start with and what went wrong last. The ViewModel
 * fills in the actions; the page only shows them. Signing in itself
 * happens on the account's own server's page (AT Protocol OAuth), so no
 * password is ever typed into Stellar to sign in.
 */
object LoginFlow {
    /** The handle the page starts with (an account asked to sign in again). */
    var prefillHandle by mutableStateOf("")
    /** What went wrong with the last sign-in, shown under the buttons. */
    var problem by mutableStateOf<String?>(null)

    /** Bluesky has emailed a sign-in code: the page shows a field for it. */
    var needsCode by mutableStateOf(false)
    /** What's typed in that field. */
    var code by mutableStateOf("")

    // ── Create Account ──
    /** True = Bluesky wants its human check first. */
    var needsVerification: (suspend () -> Boolean)? = null
    /** True = free, false = taken, null = couldn't tell. */
    var handleAvailable: (suspend (handle: String) -> Boolean?)? = null
    /** Makes the account; returns an error, or null once it exists (the
     *  confirmation email is sent as part of this). */
    var createAccount: (suspend (email: String, handle: String, password: String, verificationCode: String?, birthDate: String) -> String?)? = null
    var resendEmail: (suspend () -> String?)? = null
    var confirmEmail: (suspend (email: String, code: String) -> String?)? = null
    /** Opens the app on the account just made. */
    var finish: (() -> Unit)? = null

    fun reset() { needsCode = false; code = ""; problem = null; prefillHandle = "" }
}
