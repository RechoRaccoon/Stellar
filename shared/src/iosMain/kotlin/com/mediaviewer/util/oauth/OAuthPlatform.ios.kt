package com.mediaviewer.util.oauth

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AuthenticationServices.ASPresentationAnchor
import platform.AuthenticationServices.ASWebAuthenticationPresentationContextProvidingProtocol
import platform.AuthenticationServices.ASWebAuthenticationSession
import platform.Foundation.NSURL
import platform.darwin.NSObject

/**
 * iOS: Apple's sign-in sheet (ASWebAuthenticationSession), the standard
 * way an iPhone app signs in through a website. It shares Safari's
 * cookies (an account already signed in on bsky.app is remembered) and
 * closes itself when the server sends it back to
 * io.github.rechoraccoon:/oauth/callback.
 */
@OptIn(ExperimentalForeignApi::class)
actual object OAuthPlatform {
    actual val clientId: String = AtprotoOAuth.CLIENT_ID_NATIVE

    actual fun redirectUri(): String = AtprotoOAuth.NATIVE_REDIRECT

    // (Kept while the sheet is up: iOS doesn't hold on to it for us.)
    private var session: ASWebAuthenticationSession? = null

    private val anchor = object : NSObject(), ASWebAuthenticationPresentationContextProvidingProtocol {
        override fun presentationAnchorForWebAuthenticationSession(session: ASWebAuthenticationSession): ASPresentationAnchor =
            com.mediaviewer.ui.compat.IosScreen.keyWindow() ?: platform.UIKit.UIWindow()
    }

    actual fun open(url: String) {
        val target = NSURL.URLWithString(url) ?: return
        val s = ASWebAuthenticationSession(
            uRL = target,
            callbackURLScheme = "io.github.rechoraccoon",
            completionHandler = { callback, _ ->
                session = null
                callback?.absoluteString?.let { OAuthCallbacks.deliver(it) }
            }
        )
        s.presentationContextProvider = anchor
        s.prefersEphemeralWebBrowserSession = false
        session = s
        s.start()
    }
}
