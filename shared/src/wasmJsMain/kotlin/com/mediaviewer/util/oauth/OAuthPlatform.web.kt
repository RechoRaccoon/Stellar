package com.mediaviewer.util.oauth

/**
 * The web: this page itself goes to the server's sign-in page, and the
 * server sends it back here (https://rechoraccoon.github.io/Stellar/?code=…),
 * where [checkPageForCallback] picks it up as the app starts.
 */
actual object OAuthPlatform {
    actual val clientId: String = AtprotoOAuth.CLIENT_ID_WEB

    actual fun redirectUri(): String = AtprotoOAuth.SITE

    actual fun open(url: String) = goTo(url)

    /** Called once at startup: a sign-in coming back is handed on, and the
     *  address is cleaned so a reload doesn't try it again. */
    fun checkPageForCallback() {
        val href = currentHref()
        if (AtprotoOAuth.isCallback(href)) {
            replaceAddress(href.substringBefore('?').substringBefore('#'))
            OAuthCallbacks.deliver(href)
        }
    }
}

private fun goTo(url: String): Unit = js("{ window.location.assign(url); }")
private fun currentHref(): String = js("window.location.href")
private fun replaceAddress(url: String): Unit = js("{ window.history.replaceState(null, '', url); }")
